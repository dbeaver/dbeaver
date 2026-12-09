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
package org.jkiss.dbeaver.ui.controls.resultset.spreadsheet;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Slider;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.controls.lightgrid.GridCell;
import org.jkiss.dbeaver.ui.controls.lightgrid.GridPos;
import org.jkiss.dbeaver.ui.controls.lightgrid.LightGrid;

/**
 * Spreadsheet navigation shared by editable and analytical grids.
 * This layer has no dependency on source rows, value editors or a result-set presentation.
 */
public abstract class SpreadsheetBase extends LightGrid {
    protected SpreadsheetBase(@NotNull Composite parent, int style) {
        this(parent, style, null);
    }

    protected SpreadsheetBase(@NotNull Composite parent, int style, @Nullable Slider verticalSlider) {
        super(parent, style, verticalSlider);
    }

    protected static boolean isOddRow(int rowNumber, int batchSize) {
        return rowNumber / Math.max(1, batchSize) % 2 == 0;
    }

    /**
     * The returned position is mutable and changes when the focus cell changes.
     */
    @Nullable
    public GridPos getCursorPosition() {
        return isDisposed() ? new GridPos(-1, -1) : getFocusPos();
    }

    @Nullable
    public GridCell getCursorCell() {
        return isDisposed() ? null : getFocusCell();
    }

    public boolean shiftCursor(int columnOffset, int rowOffset, boolean keepSelection) {
        if (columnOffset == 0 && rowOffset == 0) {
            return false;
        }
        if (getColumnCount() == 0) {
            setDefaultFocusRow();
        }
        GridPos curPos = getCursorPosition();
        if (curPos == null) {
            return false;
        }
        GridPos newPos = new GridPos(curPos.col, curPos.row);
        if (rowOffset != 0) {
            newPos.row = Math.min(Math.max(curPos.row + rowOffset, 0), getItemCount() - 1);
        }
        if (columnOffset != 0) {
            newPos.col = Math.min(Math.max(curPos.col + columnOffset, 0), getColumnCount() - 1);
        }
        GridCell newCell = posToCell(newPos);
        if (newCell != null) {
            setCursor(newCell, keepSelection, true, true);
        } else if (getColumnCount() == 0 && newPos.row >= 0) {
            setRowCursor(newPos.row);
        }
        return true;
    }

    protected void setRowCursor(int row) {
        super.setFocusItem(row);
        super.showItem(row);
        super.redraw();
        notifyListeners(SWT.Selection, new Event());
    }

    protected void setCursor(@NotNull GridCell cell, boolean keepSelection, boolean showColumn, boolean notify) {
        GridPos pos = cellToPos(cell);
        if (pos.row >= 0) {
            super.setFocusItem(pos.row);
            super.showItem(pos.row);
        }
        if (pos.col >= 0) {
            super.setFocusColumn(pos.col);
            if (showColumn) {
                super.showColumn(pos.col);
            }
        }
        if (!keepSelection) {
            super.deselectAll();
        }
        super.selectCell(pos);
        if (notify) {
            Event event = new Event();
            event.data = cell;
            notifyListeners(SWT.Selection, event);
        }
    }

    public void addCursorChangeListener(@NotNull Listener listener) {
        super.addListener(SWT.Selection, listener);
    }
}
