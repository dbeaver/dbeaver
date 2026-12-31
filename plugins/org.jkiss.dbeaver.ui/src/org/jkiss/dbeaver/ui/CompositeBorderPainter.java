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
package org.jkiss.dbeaver.ui;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.jkiss.code.NotNull;

public class CompositeBorderPainter implements PaintListener {
    private final Control control;

    public CompositeBorderPainter(@NotNull Control control) {
        this.control = control;
        this.control.addPaintListener(this);
    }

    @Override
    public void paintControl(@NotNull PaintEvent e) {
        Rectangle bounds = control.getBounds();
        int arc = UIStyles.DEFAULT_ROUND_ARC_SIZE;
        e.gc.setAntialias(SWT.ON);
        e.gc.setForeground(e.display.getSystemColor(UIUtils.getShadowColor()));
        e.gc.drawRoundRectangle(0, 0, bounds.width - 1, bounds.height - 1, arc, arc);
    }
}
