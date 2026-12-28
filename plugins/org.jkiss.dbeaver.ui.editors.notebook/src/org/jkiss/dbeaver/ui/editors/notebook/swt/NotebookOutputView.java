/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.dbeaver.ui.editors.notebook.swt;

import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookOutput;
import org.jkiss.dbeaver.ui.editors.notebook.messages.NotebookMessages;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Saved output is read-only and independent of the SQL result viewer. */
final class NotebookOutputView extends Composite {
    private static final int MAX_LINES = 24;
    private static final int MAX_IMAGE_CHARS = 12 * 1024 * 1024;
    private static final int MAX_PIXELS = 8_000_000;

    NotebookOutputView(@NotNull Composite parent, @NotNull List<NotebookOutput> outputs) {
        super(parent, SWT.NONE);
        var layout = new GridLayout();
        layout.marginWidth = layout.marginHeight = 0;
        setLayout(layout);
        var label = new Label(this, SWT.NONE);
        label.setText(NotebookMessages.savedOutput);
        for (var output : outputs) {
            Image image = output.image() == null ? null : loadImage(output.image());
            if (image == null) {
                createText(output);
            } else {
                createImage(image);
            }
        }
    }

    private void createText(@NotNull NotebookOutput output) {
        String value = output.text().isEmpty() ? NotebookMessages.unsupportedOutput : output.text();
        boolean scroll = value.lines().limit(MAX_LINES + 1).count() > MAX_LINES;
        var text = new StyledText(this, SWT.READ_ONLY | SWT.MULTI | SWT.H_SCROLL | (scroll ? SWT.V_SCROLL : SWT.NONE));
        text.setFont(JFaceResources.getTextFont());
        text.setMargins(5, 4, 5, 4);
        text.setText(value.replaceFirst("\\r?\\n$", ""));
        text.setCaret(null);
        if (output.error()) {
            text.setForeground(JFaceColors.getErrorText(getDisplay()));
        }
        text.setAlwaysShowScrollBars(false);
        var data = new GridData(SWT.FILL, SWT.TOP, true, false);
        data.widthHint = 0;
        data.heightHint = Math.min(MAX_LINES, text.getLineCount()) * text.getLineHeight() + 8;
        text.setLayoutData(data);
        JupyterNotebookWidget.createContextMenu(text);
        if (!scroll) {
            text.addListener(SWT.MouseVerticalWheel, event -> notifyListeners(SWT.MouseVerticalWheel, event));
        }
    }

    private void createImage(@NotNull Image image) {
        var canvas = new Canvas(this, SWT.DOUBLE_BUFFERED);
        canvas.addDisposeListener(event -> image.dispose());
        var bounds = image.getBounds();
        var data = new GridData(SWT.FILL, SWT.TOP, true, false);
        data.widthHint = 0;
        data.heightHint = Math.min(480, bounds.height);
        canvas.setLayoutData(data);
        canvas.addPaintListener(event -> {
            var area = canvas.getClientArea();
            double scale = Math.min((double) area.width / bounds.width, (double) area.height / bounds.height);
            if (scale > 0) {
                event.gc.drawImage(image, 0, 0, bounds.width, bounds.height, 0, 0,
                    Math.max(1, (int) (bounds.width * scale)), Math.max(1, (int) (bounds.height * scale)));
            }
        });
        canvas.addListener(SWT.MouseVerticalWheel, event -> notifyListeners(SWT.MouseVerticalWheel, event));
    }

    @Nullable
    private Image loadImage(@NotNull String data) {
        if (data.length() > MAX_IMAGE_CHARS) {
            return null;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(data.replace("\n", "").replace("\r", ""));
            // Check dimensions before allocating a native bitmap from an untrusted notebook.
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) {
                    return null;
                }
                var reader = readers.next();
                try {
                    reader.setInput(input);
                    String format = reader.getFormatName();
                    if ((!"PNG".equalsIgnoreCase(format) && !"JPEG".equalsIgnoreCase(format))
                        || (long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                        return null;
                    }
                } finally {
                    reader.dispose();
                }
            }
            return new Image(getDisplay(), new ByteArrayInputStream(bytes));
        } catch (IOException | IllegalArgumentException | SWTException e) {
            // Corrupt image data must not prevent the rest of the notebook from opening.
            return null;
        }
    }
}
