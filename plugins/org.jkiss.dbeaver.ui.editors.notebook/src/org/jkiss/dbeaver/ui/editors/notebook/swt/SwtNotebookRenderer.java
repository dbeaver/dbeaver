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

import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.resource.FontDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.TextViewer;
import org.eclipse.jface.text.TextViewerUndoManager;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ST;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.TextLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIStyles;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.StyledTextUtils.StyledTextAction;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookCell;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookHost;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookMessages;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookTheme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SwtNotebookRenderer {
    private SwtNotebookRenderer() {
    }

    @NotNull
    public static Control create(@NotNull Composite parent, @NotNull NotebookHost host) {
        return new NotebookView(parent, host).scroll;
    }

    private static final class NotebookView {
        private static final int QUOTE_INDENT = 16;
        private static final int GRIP_WIDTH = 24;
        private final NotebookHost host;
        private final ScrolledComposite scroll;
        private final Composite body;
        private final LocalResourceManager resources;
        // Each insertion row starts a group of controls. The final row (null) is the append target.
        private final Map<NotebookCell, Composite> rows = new HashMap<>();
        private ToolBar appendBar;
        private Composite dropRow;
        private final Runnable finishResize = this::finishResize;
        private Control resizeAnchor;
        private boolean resizePending;
        private boolean updatePending;
        private boolean contentChanged;

        NotebookView(@NotNull Composite parent, @NotNull NotebookHost host) {
            this.host = host;
            scroll = new ScrolledComposite(parent, SWT.V_SCROLL);
            scroll.setBackgroundMode(SWT.INHERIT_DEFAULT);
            scroll.setAlwaysShowScrollBars(true);
            scroll.setShowFocusedControl(true);
            scroll.getVerticalBar().setIncrement(20);
            body = new Composite(scroll, SWT.NONE);
            GridLayout layout = new GridLayout(2, false);
            layout.marginWidth = 2;
            layout.marginRight = 14;
            layout.horizontalSpacing = 0;
            layout.marginHeight = 12;
            layout.verticalSpacing = 2;
            body.setLayout(layout);
            resources = new LocalResourceManager(JFaceResources.getResources(), scroll);

            var sources = host.cells().stream().filter(NotebookCell::isMarkdown).map(NotebookCell::source).toList();
            var previews = MarkdownPreview.parseAll(sources).iterator();
            for (NotebookCell cell : host.cells()) {
                createCell(cell, false, cell.isMarkdown() ? previews.next() : null);
            }
            createInsertionRow(null);
            scroll.setContent(body);
            NotebookTheme.onChange(scroll, this::refreshPreviews);
            // Eclipse CSS can apply its default StyledText background after creation.
            scroll.getDisplay().asyncExec(this::refreshPreviews);
            scroll.addListener(SWT.Resize, event -> scheduleResize());
            scroll.addDisposeListener(event -> event.display.timerExec(-1, finishResize));
            layout();
        }

        @NotNull
        private Control createCell(@NotNull NotebookCell cell, boolean editing, @Nullable MarkdownPreview initial) {
            ToolItem toggle = createInsertionRow(cell);
            createGrip(cell);
            if (cell.isSql()) {
                GridData data = new GridData(SWT.FILL, SWT.TOP, true, false);
                data.widthHint = 0;
                Control sql = host.createResult(body, cell, height -> {
                    data.heightHint = height;
                    layout();
                });
                data.heightHint = sql.computeSize(SWT.DEFAULT, SWT.DEFAULT).y;
                sql.setLayoutData(data);
                forwardWheel(sql);
                return sql;
            }
            StyledText source = createSource(cell);
            if (toggle != null) {
                createMarkdown(cell, source, toggle, editing, initial);
            }
            return source;
        }

        @Nullable
        private ToolItem createInsertionRow(@Nullable NotebookCell before) {
            var row = new Composite(body, SWT.NONE);
            rows.put(before, row);
            row.setData(before);
            var data = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
            data.horizontalIndent = GRIP_WIDTH;
            row.setLayoutData(data);
            var layout = new GridLayout(before == null ? 1 : 2, false);
            layout.marginHeight = layout.marginWidth = 0;
            row.setLayout(layout);
            var bar = new ToolBar(row, SWT.FLAT);
            bar.setLayoutData(new GridData(SWT.CENTER, SWT.CENTER, true, false));
            addItem(bar, before, NotebookCell.Kind.SQL, "SQL");
            addItem(bar, before, NotebookCell.Kind.MARKDOWN, "Markdown");
            if (!host.isSqlNotebook()) {
                addItem(bar, before, NotebookCell.Kind.CODE, NotebookMessages.code);
            }
            forwardWheel(row);
            forwardWheel(bar);
            row.addPaintListener(event -> {
                if (dropRow == row) {
                    var area = row.getClientArea();
                    event.gc.setBackground(row.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION));
                    event.gc.fillRectangle(0, area.height - 3, area.width, 3);
                }
            });
            bar.setVisible(before == null && host.cells().isEmpty());
            trackHover(row, bar);
            trackHover(bar, bar);
            if (before != null) {
                var actions = new ToolBar(row, SWT.FLAT);
                final ToolItem toggle = before.isMarkdown() ? new ToolItem(actions, SWT.PUSH) : null;
                var delete = new ToolItem(actions, SWT.PUSH);
                delete.setToolTipText(NotebookMessages.deleteCell);
                delete.setImage(DBeaverIcons.getImage(UIIcon.DELETE));
                delete.addListener(SWT.Selection, event -> deleteCell(before));
                forwardWheel(actions);
                actions.setVisible(false);
                bar.addListener(SWT.Show, event -> actions.setVisible(true));
                bar.addListener(SWT.Hide, event -> actions.setVisible(false));
                trackHover(actions, bar);
                return toggle;
            }
            appendBar = bar;
            return null;
        }

        private void trackHover(@NotNull Control control, @NotNull ToolBar bar) {
            control.addListener(SWT.MouseEnter, event -> {
                if (dropRow == null) {
                    bar.setVisible(true);
                }
            });
            control.addListener(SWT.MouseExit, event -> {
                var row = bar.getParent();
                if (!host.cells().isEmpty() && !row.getClientArea().contains(row.toControl(row.getDisplay().getCursorLocation()))) {
                    bar.setVisible(false);
                }
            });
        }

        private void keepScrollPosition(@NotNull Runnable change) {
            var origin = scroll.getOrigin();
            // Restoring focus can reveal a control outside the viewport or one without bounds yet.
            scroll.setShowFocusedControl(false);
            try {
                change.run();
            } finally {
                if (!scroll.isDisposed()) {
                    scroll.setShowFocusedControl(true);
                    scroll.setOrigin(origin);
                }
            }
        }

        private void deleteCell(@NotNull NotebookCell cell) {
            var group = controlsOf(cell);
            keepScrollPosition(() -> {
                if (host.delete(cell)) {
                    rows.remove(cell);
                    group.forEach(Control::dispose);
                    if (host.cells().isEmpty()) {
                        appendBar.setVisible(true);
                    }
                    layout();
                }
            });
        }

        @NotNull
        private List<Control> controlsOf(@NotNull NotebookCell cell) {
            var cells = host.cells();
            int next = cells.indexOf(cell) + 1;
            var controls = List.of(body.getChildren());
            var end = rows.get(next == cells.size() ? null : cells.get(next));
            return controls.subList(controls.indexOf(rows.get(cell)), controls.indexOf(end));
        }

        private void createGrip(@NotNull NotebookCell cell) {
            var grip = new Canvas(body, SWT.DOUBLE_BUFFERED);
            var data = new GridData(GRIP_WIDTH, 24);
            data.verticalAlignment = SWT.TOP;
            grip.setLayoutData(data);
            grip.setToolTipText(NotebookMessages.moveCell);
            grip.setCursor(body.getDisplay().getSystemCursor(SWT.CURSOR_SIZEALL));
            grip.setDragDetect(false);
            grip.addListener(SWT.FocusIn, event -> grip.redraw());
            grip.addListener(SWT.FocusOut, event -> grip.redraw());
            grip.addListener(SWT.MouseEnter, event -> grip.redraw());
            grip.addListener(SWT.MouseExit, event -> grip.redraw());
            grip.addPaintListener(event -> {
                boolean active = grip.isFocusControl() || grip.getDisplay().getCursorControl() == grip;
                event.gc.setBackground(tint(active ? 90 : 32));
                for (int y = 5; y <= 15; y += 5) {
                    event.gc.fillOval(8, y, 3, 3);
                    event.gc.fillOval(13, y, 3, 3);
                }
            });
            forwardWheel(grip);
            new CellDrag(grip, cell);
        }

        private final class CellDrag {
            private final Canvas grip;
            private final NotebookCell cell;
            private final Runnable autoScroll = this::scrollAtEdge;
            private Point start;
            private Point pointer;

            CellDrag(@NotNull Canvas grip, @NotNull NotebookCell cell) {
                this.grip = grip;
                this.cell = cell;
                grip.addListener(SWT.MouseDown, event -> {
                    if (event.button == 1) {
                        grip.setFocus();
                        grip.setCapture(true);
                        start = scroll.toControl(grip.toDisplay(event.x, event.y));
                    }
                });
                grip.addListener(SWT.MouseMove, event -> {
                    if (start == null) {
                        return;
                    }
                    if ((event.stateMask & SWT.BUTTON1) == 0) {
                        finish(false);
                        return;
                    }
                    var point = scroll.toControl(grip.toDisplay(event.x, event.y));
                    if (pointer == null) {
                        if (Math.abs(point.y - start.y) < 4) {
                            return;
                        }
                        grip.getDisplay().timerExec(32, autoScroll);
                    }
                    pointer = point;
                    updateTarget();
                });
                grip.addListener(SWT.MouseUp, event -> {
                    if (event.button == 1 && start != null) {
                        if (pointer != null) {
                            pointer = scroll.toControl(grip.toDisplay(event.x, event.y));
                            updateTarget();
                        }
                        finish(true);
                    }
                });
                grip.addListener(SWT.Traverse, event -> {
                    if (event.detail == SWT.TRAVERSE_ESCAPE && start != null) {
                        event.doit = false;
                        finish(false);
                    }
                });
                grip.addListener(SWT.KeyDown, event -> {
                    if (event.keyCode == SWT.ESC) {
                        finish(false);
                    } else if (start == null && (event.keyCode == SWT.ARROW_UP || event.keyCode == SWT.ARROW_DOWN)) {
                        event.doit = false;
                        var cells = host.cells();
                        int index = cells.indexOf(cell) + (event.keyCode == SWT.ARROW_UP ? -1 : 2);
                        if (index >= 0 && index <= cells.size()) {
                            moveBefore(cell, rows.get(index == cells.size() ? null : cells.get(index)));
                            scroll.showControl(grip);
                        }
                    }
                });
                grip.addListener(SWT.FocusOut, event -> finish(false));
                grip.addDisposeListener(event -> finish(false));
            }

            private void scrollAtEdge() {
                if (pointer == null || !scroll.isVisible()) {
                    return;
                }
                int height = scroll.getClientArea().height;
                int step = pointer.y < 32 ? -18 : pointer.y >= height - 32 ? 18 : 0;
                if (step != 0 && scroll.getClientArea().contains(pointer)) {
                    scroll.setOrigin(0, scroll.getOrigin().y + step);
                    updateTarget();
                }
                grip.getDisplay().timerExec(32, autoScroll);
            }

            private void updateTarget() {
                Composite next = null;
                if (scroll.getClientArea().contains(pointer)) {
                    int y = scroll.getOrigin().y + pointer.y;
                    next = rows.get(null);
                    var cells = host.cells();
                    for (int i = cells.size() - 1; i >= 0; i--) {
                        var row = rows.get(cells.get(i));
                        var bounds = row.getBounds();
                        if (y > (bounds.y + bounds.height + next.getLocation().y) / 2) {
                            break;
                        }
                        next = row;
                    }
                }
                if (dropRow != next) {
                    if (dropRow != null) {
                        dropRow.redraw();
                    }
                    dropRow = next;
                    if (dropRow != null) {
                        dropRow.redraw();
                    }
                }
            }

            private void finish(boolean drop) {
                if (start == null) {
                    return;
                }
                start = pointer = null;
                grip.getDisplay().timerExec(-1, autoScroll);
                grip.setCapture(false);
                Composite target = dropRow;
                dropRow = null;
                if (target != null && !target.isDisposed()) {
                    target.redraw();
                    if (drop) {
                        moveBefore(cell, target);
                    }
                }
            }
        }

        private void moveBefore(@NotNull NotebookCell cell, @NotNull Composite target) {
            var group = controlsOf(cell);
            if (host.move(cell, (NotebookCell) target.getData())) {
                group.forEach(control -> control.moveAbove(target));
                layout();
            }
        }

        private void addItem(
            @NotNull ToolBar bar,
            @Nullable NotebookCell before,
            @NotNull NotebookCell.Kind kind,
            @NotNull String label
        ) {
            var item = new ToolItem(bar, SWT.PUSH);
            item.setText("+ " + label);
            item.addListener(SWT.Selection, event -> {
                var row = bar.getParent();
                int start = body.getChildren().length;
                final Control editor = createCell(host.insert(before, kind), true, null);
                // Move only the new controls, keeping existing editors and live result grids intact.
                Control[] children = body.getChildren();
                for (int i = start; i < children.length; i++) {
                    children[i].moveAbove(row);
                }
                bar.setVisible(false);
                layout();
                // The workbench can defer layout. Revealing the initial (0, 0) bounds scrolls to the top.
                body.getDisplay().asyncExec(() -> {
                    if (!editor.isDisposed() && editor.isVisible()) {
                        scroll.showControl(editor);
                        editor.setFocus();
                    }
                });
            });
        }

        @NotNull
        private StyledText createSource(@NotNull NotebookCell cell) {
            TextViewer viewer = new TextViewer(body, SWT.MULTI | SWT.WRAP | SWT.BORDER);
            Document document = new Document(cell.source());
            viewer.setDocument(document);
            TextViewerUndoManager undo = new TextViewerUndoManager(200);
            undo.connect(viewer);
            viewer.setUndoManager(undo);
            StyledText source = viewer.getTextWidget();
            source.setFont(JFaceResources.getTextFont());
            source.setTabs(4);
            configure(source);
            viewer.addTextListener(event -> {
                if (event.getDocumentEvent() != null) {
                    host.update(cell, document.get());
                    scheduleUpdate(true);
                }
            });
            source.addVerifyKeyListener(event -> {
                if (event.keyCode == 'z' && event.stateMask == SWT.MOD1) {
                    event.doit = false;
                    if (undo.undoable()) {
                        undo.undo();
                    }
                } else if ((event.keyCode == 'z' && event.stateMask == (SWT.MOD1 | SWT.SHIFT))
                    || (event.keyCode == 'y' && event.stateMask == SWT.MOD1)) {
                    event.doit = false;
                    if (undo.redoable()) {
                        undo.redo();
                    }
                }
            });
            return source;
        }

        private void createMarkdown(
            @NotNull NotebookCell cell,
            @NotNull StyledText source,
            @NotNull ToolItem toggle,
            boolean editing,
            @Nullable MarkdownPreview initial
        ) {
            StyledText preview = new StyledText(body, SWT.MULTI | SWT.WRAP | SWT.READ_ONLY);
            // Eclipse styles a read-only StyledText like an input whenever its tab is activated.
            preview.setData("org.eclipse.e4.ui.css.disabled", Boolean.TRUE);
            preview.setLineSpacing(3);
            preview.addPaintListener(event -> {
                if (preview.getData() instanceof MarkdownPreview markdown && !markdown.quotes().isEmpty()) {
                    event.gc.setBackground(tint(35));
                    for (var quote : markdown.quotes()) {
                        int top = preview.getLinePixel(preview.getLineAtOffset(quote.start()));
                        int bottom = preview.getLinePixel(preview.getLineAtOffset(quote.end()) + 1);
                        int x = preview.getLeftMargin() + (quote.depth() - 1) * QUOTE_INDENT;
                        event.gc.fillRectangle(x, top, 3, bottom - top);
                    }
                }
            });
            preview.setCaret(null);
            configure(preview);
            preview.addListener(SWT.MouseMove, event -> {
                int offset = preview.getOffsetAtPoint(new Point(event.x, event.y));
                StyleRange range = offset >= 0 && offset < preview.getCharCount() ? preview.getStyleRangeAtOffset(offset) : null;
                preview.setToolTipText(range != null && range.data instanceof String link ? link : null);
            });
            toggle.setText(editing ? NotebookMessages.preview : NotebookMessages.edit);
            show(source, editing);
            show(preview, !editing);
            render(preview, initial == null ? MarkdownPreview.parse(cell.source()) : initial);
            toggle.addListener(SWT.Selection, event -> keepScrollPosition(() -> {
                boolean edit = !source.getVisible();
                if (!edit) {
                    render(preview, MarkdownPreview.parse(cell.source()));
                }
                toggle.setText(edit ? NotebookMessages.preview : NotebookMessages.edit);
                show(source, edit);
                show(preview, !edit);
                // Lay out the newly included control before focus can reveal its old (0, 0) bounds.
                layout();
                (edit ? source : preview).setFocus();
            }));
        }

        private static void show(@NotNull Control control, boolean visible) {
            ((GridData) control.getLayoutData()).exclude = !visible;
            control.setVisible(visible);
        }

        private void configure(@NotNull StyledText text) {
            text.setMargins(8, 6, 8, 6);
            text.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
            text.addCaretListener(event -> scheduleUpdate(false));
            forwardWheel(text);
            createContextMenu(text);
        }

        private void forwardWheel(@NotNull Control control) {
            control.addListener(SWT.MouseVerticalWheel, event -> {
                event.doit = false;
                scroll.setOrigin(0, scroll.getOrigin().y - event.count * scroll.getVerticalBar().getIncrement());
            });
        }

        private static void createContextMenu(@NotNull StyledText text) {
            MenuManager menu = new MenuManager();
            menu.setRemoveAllWhenShown(true);
            menu.addMenuListener(manager -> {
                boolean selected = text.getSelectionCount() > 0;
                if (text.getEditable()) {
                    manager.add(new StyledTextAction(IWorkbenchCommandConstants.EDIT_CUT, selected, text, ST.CUT));
                }
                manager.add(new StyledTextAction(IWorkbenchCommandConstants.EDIT_COPY, selected, text, ST.COPY));
                if (text.getEditable()) {
                    manager.add(new StyledTextAction(IWorkbenchCommandConstants.EDIT_PASTE, true, text, ST.PASTE));
                }
                manager.add(new StyledTextAction(IWorkbenchCommandConstants.EDIT_SELECT_ALL, true, text, ST.SELECT_ALL));
            });
            text.setMenu(menu.createContextMenu(text));
            text.addDisposeListener(event -> menu.dispose());
        }

        private void refreshPreviews() {
            if (scroll.isDisposed()) {
                return;
            }
            for (Control child : body.getChildren()) {
                if (child instanceof StyledText preview && preview.getData() instanceof MarkdownPreview markdown) {
                    stylePreview(preview, markdown);
                }
            }
            layout();
        }

        @NotNull
        private Color tint(int percent) {
            return UIUtils.getSharedColor(UIUtils.blend(
                UIStyles.getDefaultTextForeground().getRGB(), body.getBackground().getRGB(), percent
            ));
        }

        private void render(@NotNull StyledText preview, @NotNull MarkdownPreview markdown) {
            preview.setData(markdown);
            preview.setText(markdown.text());
            stylePreview(preview, markdown);
        }

        private void stylePreview(@NotNull StyledText preview, @NotNull MarkdownPreview markdown) {
            Color background = body.getBackground();
            preview.setBackground(background);
            Color foreground = UIStyles.getDefaultTextForeground();
            preview.setForeground(UIUtils.isDark(foreground.getRGB()) == UIUtils.isDark(background.getRGB())
                ? UIStyles.getContrastColor(background) : foreground);
            preview.setMarginColor(background);
            preview.setLineBackground(0, preview.getLineCount(), background);
            StyleRange[] styles = new StyleRange[markdown.spans().size()];
            int index = 0;
            for (MarkdownPreview.Span span : markdown.spans()) {
                StyleRange style = new StyleRange();
                style.start = span.start();
                style.length = span.length();
                final int flags = (span.bold() ? SWT.BOLD : 0) | (span.italic() ? SWT.ITALIC : 0);
                FontDescriptor font = FontDescriptor.createFrom(span.code() ? JFaceResources.getTextFont() : preview.getFont());
                if (span.heading() > 0) {
                    font = font.increaseHeight(Math.max(0, 10 - 2 * span.heading()));
                }
                style.strikeout = span.strike();
                if (span.script() != 0) {
                    style.rise = span.script() * 4;
                    font = font.increaseHeight(-2);
                }
                style.font = resources.get(font.withStyle(flags));
                if (span.code()) {
                    style.background = tint(10);
                }
                if (span.link() != null) {
                    style.underline = true;
                    style.foreground = preview.getDisplay().getSystemColor(SWT.COLOR_LINK_FOREGROUND);
                    style.data = span.link();
                }
                styles[index++] = style;
            }
            preview.setStyleRanges(styles);
            // Nested quotes are emitted innermost first. Apply the outer indents first.
            for (var quote : markdown.quotes().reversed()) {
                int first = preview.getLineAtOffset(quote.start());
                int count = preview.getLineAtOffset(quote.end()) - first + 1;
                preview.setLineIndent(first, count, quote.depth() * QUOTE_INDENT);
                preview.setLineWrapIndent(first, count, quote.depth() * QUOTE_INDENT);
            }
            for (var table : markdown.tables()) {
                layoutTable(preview, table);
            }
        }

        // Measure styled cells, including proportional fonts, without splitting the selectable text into controls.
        private void layoutTable(@NotNull StyledText preview, @NotNull MarkdownPreview.Table table) {
            int first = preview.getLineAtOffset(table.start());
            int[] widths = new int[table.rows().getFirst().size()];
            int[][] measured = new int[table.rows().size()][widths.length];
            var layout = new TextLayout(preview.getDisplay());
            try {
                layout.setFont(preview.getFont());
                for (int i = 0; i < measured.length; i++) {
                    var row = table.rows().get(i);
                    for (int col = 0; col < row.size(); col++) {
                        var cell = row.get(col);
                        if (cell.length() > 0) {
                            layout.setText(preview.getTextRange(cell.start(), cell.length()));
                            layout.setStyle(null, 0, cell.length() - 1);
                            for (var range : preview.getStyleRanges(cell.start(), cell.length())) {
                                int start = range.start - cell.start();
                                layout.setStyle(range, start, start + range.length - 1);
                            }
                            measured[i][col] = layout.getBounds().width;
                            widths[col] = Math.max(widths[col], measured[i][col]);
                        }
                    }
                }
            } finally {
                layout.dispose();
            }
            for (int i = 0; i < measured.length; i++) {
                int x = 10;
                int[] tabs = new int[widths.length];
                for (int col = 0; col < widths.length; col++) {
                    var align = table.rows().get(i).get(col).alignment();
                    int space = widths[col] - measured[i][col];
                    tabs[col] = x + (align == MarkdownPreview.Alignment.RIGHT ? space
                        : align == MarkdownPreview.Alignment.CENTER ? space / 2 : 0);
                    x += widths[col] + 24;
                }
                preview.setLineTabStops(first + i, 1, tabs);
            }
            preview.setLineBackground(first, 1, tint(10));
        }

        private void scheduleResize() {
            // Restart the full reflow timer while the workbench sash is moving.
            scroll.getDisplay().timerExec(90, finishResize);
            if (!resizePending) {
                resizePending = true;
                scroll.getDisplay().timerExec(16, () -> {
                    resizePending = false;
                    if (!scroll.isDisposed()) {
                        resizeVisibleRows();
                    }
                });
            }
        }

        private void resizeVisibleRows() {
            var area = scroll.getClientArea();
            var size = body.getSize();
            if (area.width <= 0 || area.width == size.x) {
                return;
            }
            if (size.y <= area.height * 2) {
                layout(false);
                return;
            }
            // Keep whole cells together. The first visible cell may start above the viewport.
            var children = body.getChildren();
            int top = scroll.getOrigin().y;
            int start = 0;
            int end = children.length;
            for (int i = 0; i < children.length; i++) {
                if (children[i].getData() instanceof NotebookCell) {
                    int y = children[i].getLocation().y;
                    if (y <= top) {
                        start = i;
                    } else if (y > top + area.height * 3 / 2) {
                        end = i;
                        break;
                    }
                }
            }
            resizeAnchor = children[start];
            var grid = (GridLayout) body.getLayout();
            var skipped = new ArrayList<GridData>();
            try {
                grid.marginTop = children[start].getLocation().y - grid.marginHeight;
                for (int i = 0; i < children.length; i++) {
                    if (i < start || i >= end) {
                        var data = (GridData) children[i].getLayoutData();
                        if (!data.exclude) {
                            data.exclude = true;
                            skipped.add(data);
                        }
                    }
                }
                body.setSize(area.width, size.y);
            } finally {
                grid.marginTop = 0;
                skipped.forEach(data -> data.exclude = false);
            }
        }

        private void finishResize() {
            var anchor = resizeAnchor;
            resizeAnchor = null;
            if (anchor == null || anchor.isDisposed()) {
                layout(false);
                return;
            }
            // Text above the viewport may wrap differently after the full reflow.
            int offset = anchor.getLocation().y - scroll.getOrigin().y;
            layout(false);
            scroll.setOrigin(0, anchor.getLocation().y - offset);
        }

        private void layout() {
            resizeAnchor = null;
            layout(true);
        }

        private void layout(boolean changed) {
            var area = scroll.getClientArea();
            if (area.width <= 0) {
                return;
            }
            int height = Math.max(area.height, body.computeSize(area.width, SWT.DEFAULT, changed).y);
            var size = body.getSize();
            if (size.x != area.width || size.y != height) {
                body.setSize(area.width, height);
            } else {
                body.layout(false);
            }
        }

        private void scheduleUpdate(boolean changed) {
            contentChanged |= changed;
            if (updatePending) {
                return;
            }
            updatePending = true;
            scroll.getDisplay().asyncExec(() -> {
                updatePending = false;
                if (scroll.isDisposed()) {
                    return;
                }
                if (contentChanged) {
                    contentChanged = false;
                    layout();
                }
                if (scroll.getDisplay().getFocusControl() instanceof StyledText text && text.getParent() == body) {
                    revealCaret(text);
                }
            });
        }

        private void revealCaret(@NotNull StyledText text) {
            Point caret = text.getLocationAtOffset(text.getCaretOffset());
            int top = text.getLocation().y + caret.y;
            int bottom = top + text.getLineHeight(text.getCaretOffset());
            int origin = scroll.getOrigin().y;
            int height = scroll.getClientArea().height;
            if (top < origin) {
                scroll.setOrigin(0, top);
            } else if (bottom > origin + height) {
                scroll.setOrigin(0, bottom - height);
            }
        }
    }
}
