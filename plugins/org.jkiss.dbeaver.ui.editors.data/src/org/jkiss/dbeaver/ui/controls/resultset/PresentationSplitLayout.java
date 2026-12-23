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
package org.jkiss.dbeaver.ui.controls.resultset;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.swt.widgets.Sash;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.data.resultset.ResultSetPresentationLayout;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

/**
 * Keep all presentation controls under the same parent. A nested split can then be
 * rearranged without reparenting a native browser or recreating an inline editor.
 */
final class PresentationSplitLayout extends Layout {
    private static final int SASH_WIDTH = 5;
    private static final int MIN_SIZE = 48;

    private final Composite parent;
    private final Function<String, Control> getPane;
    private final Runnable onResize;
    private final List<Sash> sashes = new ArrayList<>();
    private ResultSetPresentationLayout root;

    PresentationSplitLayout(@NotNull Composite parent, @NotNull Function<String, Control> getPane, @NotNull Runnable onResize) {
        this.parent = parent;
        this.getPane = getPane;
        this.onResize = onResize;
    }

    @Nullable
    ResultSetPresentationLayout getRoot() {
        return root;
    }

    void setRoot(@Nullable ResultSetPresentationLayout root) {
        this.root = root;
        sashes.forEach(Sash::dispose);
        sashes.clear();
        if (root != null) {
            createSashes(root);
        }
        parent.layout(true, true);
    }

    private void createSashes(@NotNull ResultSetPresentationLayout group) {
        for (int i = 0; i < group.children().size(); i++) {
            if (i > 0) {
                var sash = new Sash(parent, SWT.SMOOTH | (group.horizontal() ? SWT.VERTICAL : SWT.HORIZONTAL));
                sash.addListener(SWT.Selection, event -> resize(sash, event));
                sash.addListener(SWT.MouseDoubleClick, event -> resize(sash, event));
                sashes.add(sash);
            }
            createSashes(group.children().get(i));
        }
    }

    private void resize(@NotNull Sash sash, @NotNull Event event) {
        if (event.type == SWT.MouseDoubleClick && event.button != 1) {
            return;
        }
        if (!(sash.getData() instanceof Divider divider) || divider.span <= 1) {
            return;
        }
        boolean horizontal = divider.group.horizontal();
        int minimum = Math.min(MIN_SIZE, divider.span / 2);
        int position = (horizontal ? event.x : event.y) - divider.start;
        double fraction = event.type == SWT.MouseDoubleClick ? 0.5 :
            (double) Math.clamp(position, minimum, divider.span - minimum) / divider.span;
        root = root.resize(divider.group, divider.index, fraction);
        parent.layout(false);
        event.x = sash.getLocation().x;
        event.y = sash.getLocation().y;
        onResize.run();
    }

    @Override
    @NotNull
    protected Point computeSize(@NotNull Composite composite, int widthHint, int heightHint, boolean flushCache) {
        Point size = measure(root, flushCache);
        return new Point(widthHint == SWT.DEFAULT ? size.x : widthHint, heightHint == SWT.DEFAULT ? size.y : heightHint);
    }

    @NotNull
    private Point measure(@Nullable ResultSetPresentationLayout node, boolean flushCache) {
        if (node == null || node.id() != null) {
            Control pane = getPane.apply(node == null ? null : node.id());
            return pane == null ? new Point(0, 0) : pane.computeSize(SWT.DEFAULT, SWT.DEFAULT, flushCache);
        }
        int gaps = (node.children().size() - 1) * SASH_WIDTH;
        Point size = node.horizontal() ? new Point(gaps, 0) : new Point(0, gaps);
        for (var child : node.children()) {
            Point part = measure(child, flushCache);
            size.x = node.horizontal() ? size.x + part.x : Math.max(size.x, part.x);
            size.y = node.horizontal() ? Math.max(size.y, part.y) : size.y + part.y;
        }
        return size;
    }

    @Override
    protected void layout(@NotNull Composite composite, boolean flushCache) {
        layout(root, composite.getClientArea(), sashes.iterator());
    }

    private void layout(@Nullable ResultSetPresentationLayout node, @NotNull Rectangle area, @NotNull Iterator<Sash> dividers) {
        if (node == null || node.id() != null) {
            Control pane = getPane.apply(node == null ? null : node.id());
            if (pane != null && !pane.isDisposed()) {
                pane.setBounds(area);
            }
            return;
        }

        boolean horizontal = node.horizontal();
        int count = node.children().size();
        int length = horizontal ? area.width : area.height;
        int gap = Math.min(SASH_WIDTH, length / (count - 1));
        int remaining = length - gap * (count - 1);
        int minimum = Math.min(MIN_SIZE, remaining / count);
        int offset = horizontal ? area.x : area.y;
        int previous = 0;
        double weight = node.totalWeight();
        for (int i = 0; i < count; i++) {
            var child = node.children().get(i);
            int size = i == count - 1 ? remaining : Math.clamp(
                Math.round(remaining * child.weight() / weight), minimum, remaining - minimum * (count - i - 1));
            if (i > 0) {
                Sash sash = dividers.next();
                sash.setData(new Divider(node, i - 1, offset - previous, previous + size));
                sash.setBounds(bounds(area, horizontal, offset, gap));
                offset += gap;
            }
            layout(child, bounds(area, horizontal, offset, size), dividers);
            previous = size;
            offset += size;
            remaining -= size;
            weight -= child.weight();
        }
    }

    @NotNull
    private static Rectangle bounds(@NotNull Rectangle area, boolean horizontal, int offset, int length) {
        return horizontal ? new Rectangle(offset, area.y, length, area.height) : new Rectangle(area.x, offset, area.width, length);
    }

    private record Divider(@NotNull ResultSetPresentationLayout group, int index, int start, int span) {
    }
}
