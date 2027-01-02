/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.CompositeBorderPainter;
import org.jkiss.dbeaver.ui.css.CSSUtils;

import java.util.function.IntConsumer;

/** A highlighted preview and independent results. Only the active cell hosts the shared editor. */
final class NotebookSqlCell extends Composite {
    private static final int MAX_EDITOR_LINES = 18;

    private final GridData querySize = new GridData(SWT.FILL, SWT.TOP, true, false);
    private final GridData resultSize = new GridData(SWT.FILL, SWT.TOP, true, false);
    private final StackLayout stack = new StackLayout();
    private final IntConsumer heightChanged;
    final NotebookCell cell;
    final Composite query;
    final StyledText preview;
    private boolean selecting;

    NotebookSqlCell(
        @NotNull Composite parent,
        @NotNull JupyterNotebookEditor host,
        @NotNull NotebookCell cell,
        @NotNull IntConsumer heightChanged
    ) {
        super(parent, SWT.NONE);
        this.cell = cell;
        this.heightChanged = heightChanged;
        var layout = new GridLayout();
        layout.marginWidth = layout.marginHeight = 0;
        setLayout(layout);

        query = new Composite(this, SWT.NONE);
        new CompositeBorderPainter(query);
        stack.marginWidth = stack.marginHeight = 2;
        query.setLayout(stack);
        query.setLayoutData(querySize);
        preview = new StyledText(query, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
        preview.setData(CSSUtils.CSS_DISABLED, Boolean.TRUE);
        preview.setFont(JFaceResources.getTextFont());
        // Match JFace TextViewer's 2 px left margin and SourceViewer's 1 px gaps beside the zero-width rulers.
        preview.setMargins(3, 0, 1, 0);
        preview.setTabs(4);
        preview.setText(cell.source());
        preview.addListener(SWT.MouseVerticalWheel, event -> scroll(preview, event));
        preview.addListener(SWT.Resize, event -> {
            if (stack.topControl == preview) {
                resizeQuery(preview);
            }
        });
        stack.topControl = preview;
        querySize.heightHint = editorHeight(preview);

        var results = new NotebookResult(this, host, cell, height -> {
            resultSize.heightHint = height;
            resizeCell();
        });
        results.setLayoutData(resultSize);
    }

    void onActivate(@NotNull Runnable activate) {
        // StyledText must receive the matching MouseUp to finish its native selection gesture.
        preview.addListener(SWT.MouseDown, event -> {
            if (event.button == 1) {
                selecting = true;
            }
        });
        preview.addListener(SWT.MouseUp, event -> {
            if (event.button == 1) {
                selecting = false;
                activate.run();
            }
        });
        // FocusIn can fire inside StyledText's MouseDown handler, before our listener runs.
        preview.addListener(SWT.FocusIn, event -> getDisplay().asyncExec(() -> {
            if (!preview.isDisposed() && !selecting && preview.isFocusControl() && preview.isVisible()) {
                activate.run();
            }
        }));
    }

    void show(@NotNull Control control) {
        stack.topControl = control;
        query.layout(true, true);
    }

    void scroll(@NotNull StyledText text, @NotNull Event event) {
        var bar = text.getVerticalBar();
        if (bar.getMaximum() <= bar.getThumb()) {
            event.doit = false;
            notifyListeners(SWT.MouseVerticalWheel, event);
        }
    }

    void resizeQuery(@NotNull StyledText text) {
        int height = editorHeight(text);
        if (height != querySize.heightHint) {
            querySize.heightHint = height;
            resizeCell();
        }
    }

    private int editorHeight(@NotNull StyledText text) {
        int lines = text.getLineCount();
        int height = Math.min(lines, MAX_EDITOR_LINES) * text.getLineHeight();
        if (lines < MAX_EDITOR_LINES && text.getClientArea().width > 0) {
            // Line pixels include soft wraps and are relative to the current scroll position.
            height = Math.min(text.getLinePixel(lines) - text.getLinePixel(0), MAX_EDITOR_LINES * text.getLineHeight());
        }
        return height + text.getTopMargin() + text.getBottomMargin() + 2 * stack.marginHeight;
    }

    private void resizeCell() {
        layout(true);
        heightChanged.accept(computeSize(SWT.DEFAULT, SWT.DEFAULT, true).y);
    }
}
