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
package org.jkiss.dbeaver.ui.controls;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.BaseThemeSettings;

/**
 * A composite with a title and an optional right-aligned control above its client.
 * <p>
 * Example usage:
 * <pre>{@code
 * TitledComposite titledComposite = new TitledComposite(parent, SWT.BORDER | SWT.SEPARATOR);
 * titledComposite.setText("Title");
 *
 * Composite client = new Composite(titledComposite, SWT.NONE);
 * // ... add controls to client composite
 *
 * titledComposite.setClient(client);
 * }</pre>
 *
 * <dl>
 * <dt><b>Styles:</b><dd>BORDER, SEPARATOR
 * </dl>
 */
public final class TitledComposite extends Composite {
    private static final int DEFAULT_CLIENT_INDENT = 7;
    static final int HEADER_SPACING = 6;

    final Label title;
    final int clientIndent;
    private Control headerControl;
    Control client;

    public TitledComposite(@NotNull Composite parent, int style) {
        this(parent, style, DEFAULT_CLIENT_INDENT);
    }

    public TitledComposite(@NotNull Composite parent, int style, int clientIndent) {
        super(parent, checkStyle(style));
        this.clientIndent = Math.max(0, clientIndent);
        super.setLayout(new TitledCompositeLayout());

        title = new Label(this, SWT.NONE);

        if (PlatformUI.isWorkbenchRunning()) {
            // If called early, the font might not be available yet
            title.setFont(BaseThemeSettings.instance.baseFontBold);
        }

        if ((getStyle() & SWT.SEPARATOR) == SWT.SEPARATOR) {
            addPaintListener(e -> paintSeparator(e.gc));
        }
    }

    @Override
    public void setLayout(@NotNull Layout layout) {
        checkWidget();
        throw new UnsupportedOperationException("TitledComposite has a fixed layout");
    }

    /**
     * Gets the title text.
     *
     * @return the title text
     */
    @NotNull
    public String getText() {
        return title.getText();
    }

    /**
     * Sets the title text.
     *
     * @param string the title text
     */
    public void setText(@NotNull String string) {
        title.setText(string);
    }

    @Nullable
    @Override
    public String getToolTipText() {
        return title.getToolTipText();
    }

    /**
     * Sets the tooltip on the header label, showing a help cursor when a tooltip is available.
     *
     * @param string the tooltip text, or {@code null} to clear it and restore the default cursor
     */
    @Override
    public void setToolTipText(@Nullable String string) {
        title.setToolTipText(string);
        title.setCursor(string == null || string.isEmpty() ? null : getDisplay().getSystemCursor(SWT.CURSOR_HELP));
    }

    @Nullable
    public Control getHeaderControl() {
        return headerControl == null || headerControl.isDisposed() ? null : headerControl;
    }

    /**
     * Places a child control, such as a toolbar, to the right of the title.
     * Replacing or clearing the control hides the previous one without disposing it.
     */
    public void setHeaderControl(@Nullable Control control) {
        checkWidget();
        if (control != null && control.getParent() != this) {
            SWT.error(SWT.ERROR_INVALID_PARENT);
        }
        Control previous = getHeaderControl();
        if (previous == control) {
            return;
        }
        if (previous != null) {
            previous.setVisible(false);
        }
        headerControl = control;
        if (control != null) {
            control.setVisible(true);
        }
        requestLayout();
    }

    /**
     * Gets the client control.
     *
     * @return the client control, or {@code null} if none is set
     */
    @Nullable
    public Control getClient() {
        return client;
    }

    /**
     * Sets the client control.
     *
     * @param client the client control, or {@code null} to unset
     */
    public void setClient(@Nullable Control client) {
        this.client = client;
    }

    private static int checkStyle(int style) {
        return style & (SWT.BORDER | SWT.SEPARATOR);
    }

    private void paintSeparator(@NotNull GC gc) {
        Rectangle label = title.getBounds();
        Control header = getHeaderControl();
        int start = label.x + label.width + HEADER_SPACING;
        int end = header == null ? getClientArea().width : header.getBounds().x - HEADER_SPACING;
        if (start < end) {
            int y = label.y + label.height / 2;
            gc.setForeground(gc.getDevice().getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW));
            gc.drawLine(start, y, end, y);
        }
    }
}
