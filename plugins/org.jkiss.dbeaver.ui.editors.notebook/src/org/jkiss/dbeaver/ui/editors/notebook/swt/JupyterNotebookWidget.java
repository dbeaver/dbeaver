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
package org.jkiss.dbeaver.ui.editors.notebook.swt;

import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.dialogs.IDialogConstants;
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
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.graphics.TextLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.markdown.MarkdownParser;
import org.jkiss.dbeaver.model.markdown.MarkdownText;
import org.jkiss.dbeaver.ui.CompositeBorderPainter;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIStyles;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.StyledTextUtils.StyledTextAction;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookCell;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookHost;
import org.jkiss.dbeaver.ui.editors.notebook.NotebookTheme;
import org.jkiss.dbeaver.ui.editors.notebook.messages.NotebookMessages;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class JupyterNotebookWidget extends ScrolledComposite {
    private static final int QUOTE_INDENT = 16;
    private static final int CODE_INDENT = 12;
    private static final int CODE_PADDING = 6;
    private static final int GRIP_WIDTH = 24;
    private static final String CELL_ROW = "notebook.cellRow";
    private final NotebookHost host;
    private final Composite body;
    private final LocalResourceManager resources;
    // Each insertion row starts a group of controls. The final row (null) is the append target.
    private final Map<NotebookCell, CellRow> rows = new HashMap<>();
    private final ToolBar insertBar;
    private final ToolBar markdownActions;
    private final ToolBar codeActions;
    private ToolItem cancel;
    private CellRow plainEdit;
    private CellRow insertion;
    private CellRow hovered;
    private CellRow dragged;
    private boolean overAction;
    private Composite dropRow;
    private final Runnable finishResize = this::finishResize;
    private Control resizeAnchor;
    private boolean resizePending;
    private boolean updatePending;
    private boolean contentChanged;

    public JupyterNotebookWidget(@NotNull Composite parent, @NotNull NotebookHost host) {
        super(parent, SWT.V_SCROLL);
        this.host = host;
        setBackgroundMode(SWT.INHERIT_DEFAULT);
        setAlwaysShowScrollBars(true);
        setShowFocusedControl(true);
        getVerticalBar().setIncrement(20);
        body = new Composite(this, SWT.NONE);
        GridLayout layout = new GridLayout(2, false);
        layout.marginWidth = 2;
        layout.marginRight = 14;
        layout.horizontalSpacing = 0;
        layout.marginHeight = 12;
        layout.verticalSpacing = 4;
        body.setLayout(layout);
        resources = new LocalResourceManager(JFaceResources.getResources(), this);

        // The floating controls are excluded from the grid, so hovering never reflows the notebook.
        insertBar = createOverlay();
        addItem(NotebookCell.Kind.SQL, NotebookMessages.addSql);
        addItem(NotebookCell.Kind.MARKDOWN, NotebookMessages.addMarkdown);
        if (!host.isSqlNotebook()) {
            addItem(NotebookCell.Kind.CODE, NotebookMessages.addCode);
        }
        markdownActions = createOverlay();
        var toggle = new ToolItem(markdownActions, SWT.PUSH);
        toggle.addListener(SWT.Selection, event -> {
            if (hovered != null && hovered.toggle != null) {
                hovered.toggle.run();
            }
        });
        addDelete(markdownActions);
        codeActions = createOverlay();
        addDelete(codeActions);
        for (NotebookCell cell : host.cells()) {
            createCell(cell, false);
        }
        var append = new CellRow(null);
        if (host.cells().isEmpty()) {
            setHover(null, append);
        }
        body.addPaintListener(event -> {
            var row = dragged != null ? dragged : hovered;
            if (row != null && (dragged != null || overAction)) {
                drawOutline(event.gc, row.outline());
                if (dragged == null) {
                    // Native flat toolbars can be transparent on macOS.
                    event.gc.setBackground(body.getBackground());
                    event.gc.fillRectangle(row.actions().getBounds());
                }
            }
        });
        // Mouse events from the embedded SQL editor and result grid do not bubble up to the notebook.
        Listener hover = this::trackHover;
        getDisplay().addFilter(SWT.MouseEnter, hover);
        addDisposeListener(event -> event.display.removeFilter(SWT.MouseEnter, hover));
        setContent(body);
        NotebookTheme.onChange(this, this::refreshPreviews);
        // Eclipse CSS can apply its default StyledText background after creation.
        getDisplay().asyncExec(this::refreshPreviews);
        addListener(SWT.Resize, event -> scheduleResize());
        addDisposeListener(event -> event.display.timerExec(-1, finishResize));
        layoutCells();
    }

    private void drawOutline(@NotNull GC gc, @NotNull Rectangle bounds) {
        int arc = UIStyles.SMALL_ROUND_ARC_SIZE;
        gc.setAntialias(SWT.ON);
        gc.setForeground(tint(45));
        gc.drawRoundRectangle(bounds.x, bounds.y, bounds.width, bounds.height, arc, arc);
    }

    @NotNull
    private Control createCell(@NotNull NotebookCell cell, boolean editing) {
        var row = new CellRow(cell);
        createGrip(cell, row);
        if (cell.isSql()) {
            GridData data = new GridData(SWT.FILL, SWT.TOP, true, false);
            data.widthHint = 0;
            Control sql = host.createResult(body, cell, height -> {
                data.heightHint = height;
                // Several SQL cells can change their wrapped height during the same layout.
                scheduleUpdate(true);
            });
            data.heightHint = sql.computeSize(SWT.DEFAULT, SWT.DEFAULT).y;
            sql.setLayoutData(data);
            row.attach(sql);
            forwardWheel(sql);
            createOutputs(row, cell);
            return sql;
        }
        StyledText source = createSource(cell);
        row.attach(source);
        if (cell.isMarkdown()) {
            createMarkdown(cell, source, row, editing);
        } else {
            source.addListener(SWT.FocusIn, event -> {
                beginEdit(cell, source::setText);
                plainEdit = row;
            });
            createOutputs(row, cell);
        }
        source.addVerifyKeyListener(event -> {
            if (event.doit && event.keyCode == SWT.ESC && event.stateMask == 0) {
                event.doit = false;
                cancelEdit(cell);
            }
        });
        return source;
    }

    private void createOutputs(@NotNull CellRow row, @NotNull NotebookCell cell) {
        if (cell.outputs().isEmpty()) {
            return;
        }
        var output = new NotebookOutputView(body, cell.outputs());
        var data = new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1);
        data.horizontalIndent = GRIP_WIDTH;
        data.widthHint = 0;
        output.setLayoutData(data);
        output.setData(CELL_ROW, row);
        forwardWheel(output);
        row.output = output;
    }

    public void hideSavedOutput(@NotNull NotebookCell cell) {
        var row = rows.get(cell);
        if (row != null && row.output != null) {
            row.output.dispose();
            row.output = null;
            layoutCells();
        }
    }

    public void beginEdit(@NotNull NotebookCell cell, @NotNull Consumer<String> restore) {
        // Plain code cells have no preview toggle. Entering another editor ends their edit session.
        var row = rows.get(cell);
        if (plainEdit == row) {
            return;
        }
        if (plainEdit != null) {
            plainEdit.clearEdit();
        }
        row.original = cell.source();
        row.restore = restore;
        positionOverlays();
    }

    public void endEdit(@NotNull NotebookCell cell) {
        rows.get(cell).clearEdit();
        positionOverlays();
    }

    public void markSaved() {
        rows.forEach((cell, row) -> {
            if (row.restore != null) {
                row.original = cell.source();
            }
        });
    }

    public void cancelEdit(@NotNull NotebookCell cell) {
        var row = rows.get(cell);
        if (row == null || row.restore == null) {
            return;
        }
        keepScrollPosition(() -> {
            var restore = row.restore;
            String original = row.original;
            endEdit(cell);
            row.grip.setFocus();
            restore.accept(original);
        });
    }

    @NotNull
    private ToolBar createOverlay() {
        var bar = new ToolBar(body, SWT.FLAT);
        var data = new GridData();
        data.exclude = true;
        bar.setLayoutData(data);
        bar.setVisible(false);
        forwardWheel(bar);
        return bar;
    }

    private void addDelete(@NotNull ToolBar bar) {
        outlineOnHover(bar);
        var delete = new ToolItem(bar, SWT.PUSH);
        delete.setToolTipText(NotebookMessages.deleteCell);
        delete.setImage(DBeaverIcons.getImage(UIIcon.DELETE));
        delete.addListener(SWT.Selection, event -> {
            if (hovered != null && hovered.actions() == bar) {
                deleteCell((NotebookCell) hovered.getData());
            }
        });
    }

    private final class CellRow extends Composite {
        private Control content;
        private Canvas grip;
        private NotebookOutputView output;
        private String original;
        private Consumer<String> restore;
        private Runnable toggle;

        CellRow(@Nullable NotebookCell cell) {
            super(body, SWT.NONE);
            rows.put(cell, this);
            setData(cell);
            var data = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
            data.horizontalIndent = GRIP_WIDTH;
            data.heightHint = cell == null ? insertBar.computeSize(SWT.DEFAULT, SWT.DEFAULT).y : 12;
            setLayoutData(data);
            forwardWheel(this);
            addPaintListener(event -> {
                if (dropRow == this) {
                    var area = getClientArea();
                    event.gc.setBackground(getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION));
                    event.gc.fillRectangle(0, area.height - 3, area.width, 3);
                }
            });
        }

        @NotNull
        ToolBar actions() {
            return toggle == null ? codeActions : markdownActions;
        }

        void clearEdit() {
            if (plainEdit == this) {
                plainEdit = null;
            }
            restore = null;
            original = null;
        }

        void attach(@NotNull Control control) {
            control.setData(CELL_ROW, this);
            content = control;
        }

        @NotNull
        Rectangle outline() {
            var bounds = content.getBounds();
            int left = bounds.x - GRIP_WIDTH - 1;
            int bottom = bounds.y + Math.max(bounds.height, 24);
            if (output != null) {
                var area = output.getBounds();
                bottom = area.y + area.height;
            }
            return new Rectangle(left, bounds.y - 3, bounds.width + GRIP_WIDTH + 4, bottom - bounds.y + 5);
        }
    }

    private void outlineOnHover(@NotNull Control control) {
        control.addListener(SWT.MouseEnter, event -> {
            overAction = true;
            body.redraw();
        });
        control.addListener(SWT.MouseExit, event -> {
            overAction = false;
            body.redraw();
        });
    }

    private void trackHover(@NotNull Event event) {
        if (dragged != null || host.cells().isEmpty() || !(event.widget instanceof Control control) || !isVisible()) {
            return;
        }
        while (control != null && control != body && control.getParent() != body) {
            control = control.getParent();
        }
        if (control == insertBar || control == markdownActions || control == codeActions) {
            return;
        }
        if (control == body && hovered != null
            && hovered.outline().contains(body.toControl(getDisplay().getCursorLocation()))) {
            return;
        }
        if (control instanceof CellRow row) {
            setHover(null, row);
        } else {
            setHover(control == null ? null : (CellRow) control.getData(CELL_ROW), null);
        }
    }

    private void setHover(@Nullable CellRow cell, @Nullable CellRow target) {
        if (hovered == cell && insertion == target) {
            return;
        }
        if (hovered != null && (cell == null || hovered.actions() != cell.actions())) {
            hovered.actions().setVisible(false);
        }
        overAction = false;
        hovered = cell;
        insertion = target;
        positionOverlays();
        body.redraw();
    }

    private void positionOverlays() {
        if (cancel != null && (hovered == null || hovered.restore == null || hovered.actions() != cancel.getParent())) {
            cancel.dispose();
            cancel = null;
        }
        if (hovered != null) {
            var bounds = hovered.outline();
            var actions = hovered.actions();
            if (actions == markdownActions) {
                boolean editing = ((StyledText) hovered.content).getEditable();
                actions.getItem(0).setText(editing ? NotebookMessages.preview : NotebookMessages.edit);
            }
            if (hovered.restore != null && cancel == null) {
                cancel = new ToolItem(actions, SWT.PUSH, actions.getItemCount() - 1);
                cancel.setText(IDialogConstants.CANCEL_LABEL);
                cancel.addListener(SWT.Selection, event -> {
                    if (hovered != null) {
                        cancelEdit((NotebookCell) hovered.getData());
                    }
                });
            }
            var size = actions.computeSize(SWT.DEFAULT, SWT.DEFAULT);
            actions.setBounds(Math.max(0, bounds.x + bounds.width - size.x - 6), bounds.y - size.y / 2, size.x, size.y);
            actions.setVisible(true);
        }
        if (insertion != null) {
            var bounds = insertion.getBounds();
            var size = insertBar.computeSize(SWT.DEFAULT, SWT.DEFAULT);
            int x = Math.max(0, bounds.x + (bounds.width - size.x) / 2);
            insertBar.setBounds(x, bounds.y + (bounds.height - size.y) / 2, size.x, size.y);
        }
        insertBar.setVisible(insertion != null);
    }

    private void keepScrollPosition(@NotNull Runnable change) {
        var origin = getOrigin();
        // Restoring focus can reveal a control outside the viewport or one without bounds yet.
        setShowFocusedControl(false);
        try {
            change.run();
        } finally {
            if (!isDisposed()) {
                setShowFocusedControl(true);
                setOrigin(origin);
            }
        }
    }

    private void deleteCell(@NotNull NotebookCell cell) {
        var group = controlsOf(cell);
        keepScrollPosition(() -> {
            if (host.delete(cell)) {
                setHover(null, null);
                rows.remove(cell).clearEdit();
                group.forEach(Control::dispose);
                if (host.cells().isEmpty()) {
                    insertion = rows.get(null);
                }
                layoutCells();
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

    private void createGrip(@NotNull NotebookCell cell, @NotNull CellRow row) {
        var grip = new Canvas(body, SWT.DOUBLE_BUFFERED);
        row.grip = grip;
        var data = new GridData(GRIP_WIDTH, 24);
        data.verticalAlignment = SWT.TOP;
        grip.setLayoutData(data);
        grip.setData(CELL_ROW, row);
        outlineOnHover(grip);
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
                    start = toControl(grip.toDisplay(event.x, event.y));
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
                var point = toControl(grip.toDisplay(event.x, event.y));
                if (pointer == null) {
                    if (Math.abs(point.y - start.y) < 4) {
                        return;
                    }
                    dragged = rows.get(cell);
                    setHover(null, null);
                    grip.getDisplay().timerExec(32, autoScroll);
                }
                pointer = point;
                updateTarget();
            });
            grip.addListener(SWT.MouseUp, event -> {
                if (event.button == 1 && start != null) {
                    if (pointer != null) {
                        pointer = toControl(grip.toDisplay(event.x, event.y));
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
                        showControl(grip);
                    }
                }
            });
            grip.addListener(SWT.FocusOut, event -> finish(false));
            grip.addDisposeListener(event -> finish(false));
        }

        private void scrollAtEdge() {
            if (pointer == null || !isVisible()) {
                return;
            }
            int height = getClientArea().height;
            int step = pointer.y < 32 ? -18 : pointer.y >= height - 32 ? 18 : 0;
            if (step != 0 && getClientArea().contains(pointer)) {
                setOrigin(0, getOrigin().y + step);
                updateTarget();
            }
            grip.getDisplay().timerExec(32, autoScroll);
        }

        private void updateTarget() {
            Composite next = null;
            if (getClientArea().contains(pointer)) {
                int y = getOrigin().y + pointer.y;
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
            if (dragged != null) {
                dragged = null;
                body.redraw();
            }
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
            layoutCells();
        }
    }

    private void addItem(@NotNull NotebookCell.Kind kind, @NotNull String label) {
        var item = new ToolItem(insertBar, SWT.PUSH);
        item.setText(label);
        item.addListener(SWT.Selection, event -> {
            var row = insertion;
            if (row == null) {
                return;
            }
            var before = (NotebookCell) row.getData();
            setHover(null, null);
            int start = body.getChildren().length;
            final Control editor = createCell(host.insert(before, kind), true);
            // Move only the new controls, keeping existing editors and live result grids intact.
            Control[] children = body.getChildren();
            for (int i = start; i < children.length; i++) {
                children[i].moveAbove(row);
            }
            layoutCells();
            // The workbench can defer layout. Revealing the initial (0, 0) bounds scrolls to the top.
            body.getDisplay().asyncExec(() -> {
                if (!editor.isDisposed() && editor.isVisible()) {
                    showControl(editor);
                    editor.setFocus();
                }
            });
        });
    }

    @NotNull
    private StyledText createSource(@NotNull NotebookCell cell) {
        TextViewer viewer = new TextViewer(body, SWT.MULTI | SWT.WRAP);
        Document document = new Document(cell.source());
        viewer.setDocument(document);
        TextViewerUndoManager undo = new TextViewerUndoManager(200);
        undo.connect(viewer);
        viewer.setUndoManager(undo);
        StyledText source = viewer.getTextWidget();
        new CompositeBorderPainter(source);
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
        @NotNull CellRow row,
        boolean editing
    ) {
        StyledText preview = new StyledText(body, SWT.MULTI | SWT.WRAP | SWT.READ_ONLY);
        // Eclipse styles a read-only StyledText like an input whenever its tab is activated.
        preview.setData(CSSUtils.CSS_DISABLED, Boolean.TRUE);
        preview.setLineSpacing(3);
        preview.addPaintListener(event -> {
            if (!(preview.getData() instanceof MarkdownText markdown)) {
                return;
            }
            // Extend the native line backgrounds into the surrounding gaps without adding text to the clipboard.
            for (var block : markdown.codeBlocks()) {
                int first = preview.getLineAtOffset(block.start());
                int top = preview.getLinePixel(first);
                int bottom = preview.getLinePixel(preview.getLineAtOffset(block.end()) + 1);
                int x = preview.getLeftMargin();
                int width = preview.getClientArea().width - x - preview.getRightMargin();
                event.gc.setBackground(preview.getLineBackground(first));
                event.gc.fillRectangle(x, top - CODE_PADDING, width, CODE_PADDING);
                event.gc.fillRectangle(x, bottom, width, CODE_PADDING);
            }
            for (var table : markdown.tables()) {
                int first = preview.getLineAtOffset(table.start());
                int top = preview.getLinePixel(first);
                int bottom = preview.getLinePixel(first + table.rows().size());
                int width = preview.getClientArea().width - preview.getLeftMargin() - preview.getRightMargin();
                drawOutline(event.gc, new Rectangle(preview.getLeftMargin(), top, width - 1, bottom - top - 1));
            }
            if (!markdown.quotes().isEmpty()) {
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
        preview.setData(CELL_ROW, row);
        row.content = editing ? source : preview;
        show(source, editing);
        show(preview, !editing);
        render(preview, MarkdownParser.parse(cell.source()));
        Consumer<String> restore = original -> {
            source.setText(original);
            row.toggle.run();
        };
        if (editing) {
            beginEdit(cell, restore);
        }
        row.toggle = () -> keepScrollPosition(() -> {
            boolean edit = !source.getVisible();
            if (edit) {
                beginEdit(cell, restore);
            } else {
                endEdit(cell);
                render(preview, MarkdownParser.parse(cell.source()));
            }
            row.content = edit ? source : preview;
            show(source, edit);
            show(preview, !edit);
            // Lay out the newly included control before focus can reveal its old (0, 0) bounds.
            layoutCells();
            row.content.setFocus();
        });
    }

    private static void show(@NotNull Control control, boolean visible) {
        ((GridData) control.getLayoutData()).exclude = !visible;
        control.setVisible(visible);
    }

    private void configure(@NotNull StyledText text) {
        text.setMargins(4, CODE_PADDING, 4, CODE_PADDING);
        text.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        text.addCaretListener(event -> scheduleUpdate(false));
        forwardWheel(text);
        createContextMenu(text);
    }

    private void forwardWheel(@NotNull Control control) {
        control.addListener(SWT.MouseVerticalWheel, event -> {
            event.doit = false;
            setOrigin(0, getOrigin().y - event.count * getVerticalBar().getIncrement());
        });
    }

    static void createContextMenu(@NotNull StyledText text) {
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
        if (isDisposed()) {
            return;
        }
        for (Control child : body.getChildren()) {
            if (child instanceof StyledText preview && preview.getData() instanceof MarkdownText markdown) {
                stylePreview(preview, markdown);
            }
        }
        layoutCells();
    }

    @NotNull
    private Color tint(int percent) {
        return UIUtils.getSharedColor(UIUtils.blend(
            UIStyles.getDefaultTextForeground().getRGB(), body.getBackground().getRGB(), percent
        ));
    }

    private void render(@NotNull StyledText preview, @NotNull MarkdownText markdown) {
        preview.setData(markdown);
        preview.setText(markdown.text());
        stylePreview(preview, markdown);
    }

    private void stylePreview(@NotNull StyledText preview, @NotNull MarkdownText markdown) {
        Color background = body.getBackground();
        preview.setBackground(background);
        Color foreground = UIStyles.getDefaultTextForeground();
        preview.setForeground(UIUtils.isDark(foreground.getRGB()) == UIUtils.isDark(background.getRGB())
            ? UIStyles.getContrastColor(background) : foreground);
        preview.setMarginColor(background);
        preview.setLineBackground(0, preview.getLineCount(), background);
        Color codeBackground = tint(7);
        StyleRange[] styles = new StyleRange[markdown.spans().size()];
        int index = 0;
        for (MarkdownText.Span span : markdown.spans()) {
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
                style.background = codeBackground;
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
        for (var block : markdown.codeBlocks()) {
            int first = preview.getLineAtOffset(block.start());
            int count = preview.getLineAtOffset(block.end()) - first + 1;
            int indent = block.quoteDepth() * QUOTE_INDENT + CODE_INDENT;
            preview.setLineBackground(first, count, codeBackground);
            preview.setLineIndent(first, count, indent);
            preview.setLineWrapIndent(first, count, indent);
        }
        for (var table : markdown.tables()) {
            layoutTable(preview, table);
        }
    }

    // Measure styled cells, including proportional fonts, without splitting the selectable text into controls.
    private void layoutTable(@NotNull StyledText preview, @NotNull MarkdownText.Table table) {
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
                tabs[col] = x + (align == MarkdownText.Alignment.RIGHT ? space
                    : align == MarkdownText.Alignment.CENTER ? space / 2 : 0);
                x += widths[col] + 24;
            }
            preview.setLineTabStops(first + i, 1, tabs);
        }
        preview.setLineBackground(first, 1, tint(10));
    }

    private void scheduleResize() {
        // Restart the full reflow timer while the workbench sash is moving.
        getDisplay().timerExec(90, finishResize);
        if (!resizePending) {
            resizePending = true;
            getDisplay().timerExec(16, () -> {
                resizePending = false;
                if (!isDisposed()) {
                    resizeVisibleRows();
                }
            });
        }
    }

    private void resizeVisibleRows() {
        var area = getClientArea();
        var size = body.getSize();
        if (area.width <= 0 || area.width == size.x) {
            return;
        }
        if (size.y <= area.height * 2) {
            layoutCells(false);
            return;
        }
        // Keep whole cells together. The first visible cell may start above the viewport.
        var children = body.getChildren();
        int top = getOrigin().y;
        int start = 0;
        int end = children.length;
        for (int i = 0; i < children.length; i++) {
            if (children[i] instanceof CellRow) {
                int y = children[i].getLocation().y;
                if (start == 0 || y <= top) {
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
            positionOverlays();
        } finally {
            grid.marginTop = 0;
            skipped.forEach(data -> data.exclude = false);
        }
    }

    private void finishResize() {
        var anchor = resizeAnchor;
        resizeAnchor = null;
        if (anchor == null || anchor.isDisposed()) {
            layoutCells(false);
            return;
        }
        // Text above the viewport may wrap differently after the full reflow.
        int offset = anchor.getLocation().y - getOrigin().y;
        layoutCells(false);
        setOrigin(0, anchor.getLocation().y - offset);
    }

    private void layoutCells() {
        resizeAnchor = null;
        layoutCells(true);
    }

    private void layoutCells(boolean changed) {
        var area = getClientArea();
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
        positionOverlays();
    }

    private void scheduleUpdate(boolean changed) {
        contentChanged |= changed;
        if (updatePending) {
            return;
        }
        updatePending = true;
        getDisplay().asyncExec(() -> {
            updatePending = false;
            if (isDisposed()) {
                return;
            }
            if (contentChanged) {
                contentChanged = false;
                layoutCells();
            }
            if (getDisplay().getFocusControl() instanceof StyledText text && text.getParent() == body) {
                revealCaret(text);
            }
        });
    }

    private void revealCaret(@NotNull StyledText text) {
        Point caret = text.getLocationAtOffset(text.getCaretOffset());
        int top = text.getLocation().y + caret.y;
        int bottom = top + text.getLineHeight(text.getCaretOffset());
        int origin = getOrigin().y;
        int height = getClientArea().height;
        if (top < origin) {
            setOrigin(0, top);
        } else if (bottom > origin + height) {
            setOrigin(0, bottom - height);
        }
    }
}
