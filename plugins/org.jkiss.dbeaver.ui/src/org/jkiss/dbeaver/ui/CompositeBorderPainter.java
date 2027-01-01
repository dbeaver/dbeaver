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
package org.jkiss.dbeaver.ui;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Path;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

public class CompositeBorderPainter implements PaintListener {
    private final Control control;

    public CompositeBorderPainter(@NotNull Control control) {
        this.control = control;
        this.control.addPaintListener(this);
    }

    @Override
    public void paintControl(@NotNull PaintEvent e) {
        Rectangle bounds = control.getBounds();
        int arc = UIStyles.SMALL_ROUND_ARC_SIZE;
        e.gc.setAntialias(SWT.ON);
        e.gc.setForeground(e.display.getSystemColor(UIUtils.getShadowColor()));
        e.gc.drawRoundRectangle(0, 0, bounds.width - 1, bounds.height - 1, arc, arc);
    }

    /**
     * Rounds an already painted corner at (x, y). Combine SWT.TOP or SWT.BOTTOM with SWT.LEFT or SWT.RIGHT.
     * The arc size is the diameter, as in {@link GC#drawRoundRectangle}.
     */
    public static void paintRoundedCorner(
        @NotNull GC gc,
        int x,
        int y,
        int corner,
        int arc,
        @NotNull Color background,
        @Nullable Color outline
    ) {
        boolean right = (corner & SWT.RIGHT) != 0;
        boolean bottom = (corner & SWT.BOTTOM) != 0;
        int arcX = right ? x - arc : x;
        int arcY = bottom ? y - arc : y;
        // Sweep from the vertical side towards the horizontal edge.
        int start = right ? 0 : 180;
        int sweep = right == bottom ? -90 : 90;
        float radius = arc / 2f;
        Color oldBackground = gc.getBackground();
        Color oldForeground = gc.getForeground();
        int oldAntialias = gc.getAntialias();
        Path path = new Path(gc.getDevice());
        try {
            // A stroked border includes the pixel at the right and bottom edges.
            int outsideX = right && outline != null ? x + 1 : x;
            int outsideY = bottom && outline != null ? y + 1 : y;
            path.moveTo(x, arcY + radius);
            path.addArc(arcX, arcY, arc, arc, start, sweep);
            path.lineTo(arcX + radius, outsideY);
            path.lineTo(outsideX, outsideY);
            path.lineTo(outsideX, arcY + radius);
            path.close();
            gc.setAntialias(SWT.ON);
            gc.setBackground(background);
            gc.fillPath(path);
            if (outline != null) {
                gc.setForeground(outline);
                gc.drawArc(arcX, arcY, arc, arc, start, sweep);
            }
        } finally {
            path.dispose();
            gc.setAntialias(oldAntialias);
            gc.setForeground(oldForeground);
            gc.setBackground(oldBackground);
        }
    }
}
