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

package org.jkiss.dbeaver.ui.controls.resultset.plaintext;

import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.text.IFindReplaceTarget;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.custom.StyledTextPrintOptions;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.printing.PrintDialog;
import org.eclipse.swt.printing.Printer;
import org.eclipse.swt.printing.PrinterData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.ScrollBar;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.themes.ITheme;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPAdaptable;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.BaseThemeSettings;
import org.jkiss.dbeaver.ui.UIFonts;
import org.jkiss.dbeaver.ui.UIStyles;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.StyledTextFindReplaceTarget;
import org.jkiss.dbeaver.ui.controls.findandreplace.FindReplaceOverlay;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.editors.TextEditorUtils;

import java.util.*;

/**
 * Empty presentation.
 * Used when RSV has no results (initially).
 */
public class PlainTextPresentation extends AbstractPresentation implements IResultSetDisplayFormatProvider, DBPAdaptable {

    public static final int FIRST_ROW_LINE = 2;
    public static final Color COLOR_GREEN_CONTRAST = new Color(null, 23, 135, 58);

    private static final String DISABLE_CSS = "org.eclipse.e4.ui.css.disabled";

    private StyledText text;
    private DBDAttributeBinding curAttribute;
    private StyledTextFindReplaceTarget findReplaceTarget;
    public boolean activated;
    private Color curLineColor;
    private Color curLineForeground;
    private Color hoverColor;

    private int[] colWidths;
    private int startOffset;
    private StyleRange curLineRange;
    private StyleRange hoverRange;
    private int totalRows = 0;
    private String curSelection;

    @NotNull
    private FindReplaceOverlay findReplaceOverlay;

    @Override
    public void createPresentation(@NotNull final IResultSetController controller, @NotNull Composite parent) {
        super.createPresentation(controller, parent);

        UIUtils.createHorizontalLine(parent);
        text = new StyledText(parent, SWT.READ_ONLY | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
        text.setBlockSelection(true);
        text.setCursor(parent.getDisplay().getSystemCursor(SWT.CURSOR_IBEAM));
        text.setMargins(4, 4, 4, 4);
        text.setTabs(controller.getPreferenceStore().getInt(ResultSetPreferences.RESULT_TEXT_TAB_SIZE));
        text.setTabStops(null);
        text.setFont(UIUtils.getMonospaceFont());
        text.setLayoutData(new GridData(GridData.FILL_BOTH));
        text.addCaretListener(event -> onCursorChange(event.caretOffset));
        text.addMouseMoveListener(event -> updateHover(event.x, event.y));
        text.addListener(SWT.MouseExit, event -> setHoverRange(null));
        text.addListener(SWT.MouseWheel, event -> setHoverRange(null));
        text.getHorizontalBar().addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> setHoverRange(null)));
        text.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                curSelection = text.getSelectionText();
                fireSelectionChanged(new PlainTextSelectionImpl());
            }));
        // Like AbstractTextEditor, manage text colors through editor preferences rather than CSS.
        text.setData(DISABLE_CSS, Boolean.TRUE);

        final ScrollBar verticalBar = text.getVerticalBar();
        verticalBar.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                setHoverRange(null);
                if (verticalBar.getSelection() + verticalBar.getPageIncrement() >= verticalBar.getMaximum()) {
                    if (controller.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_AUTO_FETCH_NEXT_SEGMENT) &&
                        !controller.isRecordMode() &&
                        controller.isHasMoreData()) {
                        controller.readNextSegment();
                    }
                }
            }));
        findReplaceTarget = new StyledTextFindReplaceTarget(text);
        TextEditorUtils.enableHostEditorKeyBindingsSupport(controller.getSite(), text);

        applyCurrentThemeSettings();

        registerContextMenu();
        activateTextKeyBindings(controller, text);
        trackPresentationControl();

        this.findReplaceOverlay = new ResultsetFindReplaceOverlay(
            this.controller.getSite().getPart(),
            this.text,
            this.findReplaceTarget,
            this
        ) {
            @Override
            protected boolean hasSelectionBoundsConflict(@Nullable ISelection selection, @NotNull Rectangle bounds) {
                return text.getBlockSelectionBounds().intersects(bounds) || (
                    curLineRange != null && text.getTextBounds(curLineRange.start, curLineRange.start + curLineRange.length).intersects(bounds)
                );
            }
        };
        this.findReplaceOverlay.setFilterState(this.controller.getModel().getQuickFilter());
    }

    @NotNull
    @Override
    public FindReplaceOverlay getFindReplaceOverlay() {
        return this.findReplaceOverlay;
    }

    @Override
    protected void applyThemeSettings(@NotNull ITheme currentTheme) {
        text.setFont(BaseThemeSettings.instance.monospaceFont);
        text.setBackground(UIStyles.getDefaultTextBackground());
        text.setForeground(UIStyles.getDefaultTextForeground());
        curLineColor = UIStyles.getInvertedColor(text.getBackground());
        curLineForeground = UIStyles.getInvertedColor(text.getForeground());
        hoverColor = UIUtils.getSharedColor(UIUtils.blend(curLineColor.getRGB(), text.getBackground().getRGB(), 15));
        if (curLineRange != null) {
            curLineRange.foreground = curLineForeground;
            curLineRange.background = curLineColor;
        }
        if (hoverRange != null) {
            hoverRange.foreground = text.getForeground();
            hoverRange.background = hoverColor;
        }
        updateHighlightStyles();
    }

    private void updateHover(int x, int y) {
        int offset = text.getOffsetAtPoint(new Point(x, y));
        if (offset < 0 || colWidths == null) {
            setHoverRange(null);
            return;
        }
        int line = text.getLineAtOffset(offset);
        int firstRow = FIRST_ROW_LINE + (controller.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_TEXT_DELIMITER_TOP) ? 1 : 0);
        int rowCount = controller.isRecordMode() ? controller.getModel().getVisibleAttributeCount() : totalRows;
        if (line < firstRow || line >= firstRow + rowCount) {
            setHoverRange(null);
            return;
        }
        int lineOffset = text.getOffsetAtLine(line);
        int columnStart = startOffset;
        if (controller.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_TEXT_DELIMITER_LEADING)) {
            columnStart++;
        }
        for (int width : colWidths) {
            if (offset >= lineOffset + columnStart && offset < lineOffset + columnStart + width) {
                setHoverRange(new StyleRange(lineOffset + columnStart, width, text.getForeground(), hoverColor));
                return;
            }
            columnStart += width + 1;
        }
        setHoverRange(null);
    }

    private void setHoverRange(@Nullable StyleRange range) {
        if (Objects.equals(hoverRange, range)) {
            return;
        }
        hoverRange = range;
        updateHighlightStyles();
    }

    private void updateHighlightStyles() {
        List<StyleRange> ranges = new ArrayList<>(2);
        if (hoverRange != null && (curLineRange == null
            || hoverRange.start + hoverRange.length <= curLineRange.start
            || curLineRange.start + curLineRange.length <= hoverRange.start)) {
            ranges.add(hoverRange);
        }
        if (curLineRange != null) {
            ranges.add(curLineRange);
        }
        ranges.sort(Comparator.comparingInt(range -> range.start));
        text.setStyleRanges(ranges.toArray(new StyleRange[0]));
    }

    @Override
    protected void onPresentationFocus() {
        onCursorChange(text.getCaretOffset());
    }

    private void onCursorChange(int offset) {
        if (controller.getActivePresentation() != this || colWidths == null) {
            return;
        }
        ResultSetModel model = controller.getModel();
        DBPPreferenceStore prefs = controller.getPreferenceStore();
        int lineNum = text.getLineAtOffset(offset);
        int lineOffset = text.getOffsetAtLine(lineNum);
        int horizontalOffset = offset - lineOffset;

        int lineCount = text.getLineCount();

        boolean delimLeading = getController().getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_TEXT_DELIMITER_LEADING);
        boolean delimTop = prefs.getBoolean(ResultSetPreferences.RESULT_TEXT_DELIMITER_TOP);

        int rowNum = lineNum - FIRST_ROW_LINE - (delimTop ? 1 : 0) ; //First 2 lines is header + 1 if top delimiter turned on
        if (controller.isRecordMode()) {
            if (rowNum < 0) {
                rowNum = 0;
            }
            if (rowNum < model.getVisibleAttributeCount()) {
                curAttribute = model.getVisibleAttribute(rowNum);
            }
            boolean rowChanged = false;
            int colNum = getColumnAtOffset(horizontalOffset, delimLeading);
            if (colNum > 0) {
                ResultSetRow row = getRecordRow(colNum - 1);
                if (row != null && row != controller.getCurrentRow()) {
                    controller.setCurrentRow(row);
                    rowChanged = true;
                }
            }
            controller.updateEditControls();
            if (rowChanged) {
                controller.updatePanelsContent(false);
            }
        } else {
            int colNum = 0;
            int horOffsetBegin = 0, horOffsetEnd = startOffset;

            if (delimLeading) horOffsetEnd++;
            for (int i = 0; i < colWidths.length; i++) {
                horOffsetBegin = horOffsetEnd;
                horOffsetEnd += colWidths[i] + 1;
                if (horizontalOffset < horOffsetEnd) {
                    colNum = i;
                    break;
                }
            }
            if (rowNum < 0 && model.getRowCount() > 0) {
                rowNum = 0;
            }
            if (rowNum >= 0 && rowNum < model.getRowCount()) {
                controller.setCurrentRow(model.getRow(rowNum));
                curAttribute = colNum >= 0 && colNum < model.getVisibleAttributeCount() ? model.getVisibleAttribute(colNum) : null;
            }
            controller.updateEditControls();

            {
                // Highlight row
                if (colWidths.length > 0 && (curLineRange == null || curLineRange.start != lineOffset + horOffsetBegin)) {
                    curLineRange = new StyleRange(
                        lineOffset + horOffsetBegin,
                        horOffsetEnd - horOffsetBegin - 1,
                        curLineForeground,
                        curLineColor);
                    updateHighlightStyles();
                    text.redraw();
                }
            }

            if (lineNum == lineCount - 1 &&
                controller.isHasMoreData() &&
                controller.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_AUTO_FETCH_NEXT_SEGMENT)) {
                controller.readNextSegment();
            }
        }
        fireSelectionChanged(new PlainTextSelectionImpl());
    }

    @Nullable
    @Override
    public Control getControl() {
        return text;
    }

    @Override
    public void refreshData(boolean refreshMetadata, boolean append, boolean keepState) {
        if (controller.isRecordMode()) {
            printRecord();
        } else {
            printGrid(append || keepState);
        }
    }

    private void printGrid(boolean keepState) {
        StringBuilder grid = new StringBuilder(512);

        PlainTextFormatter formatter = new PlainTextFormatter(getController().getPreferenceStore());
        ResultSetModel model = controller.getModel();
        totalRows = formatter.printGrid(grid, model);
        colWidths = formatter.getColWidths();
        startOffset = formatter.getStartOffset();

        final int topIndex = text.getTopIndex();
        final int horizontalIndex = text.getHorizontalIndex();
        final int caretOffset = text.getCaretOffset();

        curLineRange = null;
        hoverRange = null;
        text.setText(grid.toString());

        if (keepState) {
            // Restore scroll and caret position
            text.setTopIndex(topIndex);
            text.setHorizontalIndex(horizontalIndex);
            text.setCaretOffset(Math.min(caretOffset, text.getCharCount()));
        }
    }


    private void printRecord() {
        PlainTextFormatter formatter = new PlainTextFormatter(getController().getPreferenceStore());
        StringBuilder grid = new StringBuilder(512);
        formatter.printRecord(grid, controller.getModel(), getRecordRows());
        colWidths = formatter.getColWidths();
        startOffset = formatter.getStartOffset();

        curLineRange = null;
        hoverRange = null;
        text.setText(grid.toString());
    }

    private int getColumnAtOffset(int horizontalOffset, boolean delimLeading) {
        if (colWidths == null || colWidths.length == 0) {
            return -1;
        }
        int columnEnd = startOffset;
        if (delimLeading) {
            columnEnd++;
        }
        for (int i = 0; i < colWidths.length; i++) {
            columnEnd += colWidths[i] + 1;
            if (horizontalOffset < columnEnd) {
                return i;
            }
        }
        return colWidths.length - 1;
    }

    @Nullable
    private ResultSetRow getRecordRow(int recordIndex) {
        ResultSetModel model = controller.getModel();
        int[] selectedRecords = controller.getSelectedRecords();
        if (recordIndex < selectedRecords.length) {
            int selectedRecord = selectedRecords[recordIndex];
            if (selectedRecord < model.getRowCount()) {
                return model.getRow(selectedRecord);
            }
        }
        return recordIndex == 0 ? controller.getCurrentRow() : null;
    }

    @NotNull
    private List<ResultSetRow> getRecordRows() {
        ResultSetModel model = controller.getModel();
        int[] selectedRecords = controller.getSelectedRecords();
        List<ResultSetRow> rows = new ArrayList<>(selectedRecords.length);
        for (int selectedRecord : selectedRecords) {
            if (selectedRecord < model.getRowCount()) {
                rows.add(model.getRow(selectedRecord));
            }
        }
        if (rows.isEmpty() && controller.getCurrentRow() != null) {
            rows.add(controller.getCurrentRow());
        }
        return rows;
    }

    @NotNull
    @Override
    public String getFontId() {
        return UIFonts.DBeaver.MONOSPACE_FONT;
    }

    @Override
    public void formatData(boolean refreshData) {
        //controller.refreshData(null);
    }

    @Override
    public void clearMetaData() {
        colWidths = null;
        curLineRange = null;
        hoverRange = null;
        totalRows = 0;
    }

    @Override
    public void updateValueView() {

    }

    @Override
    public void fillMenu(@NotNull IMenuManager menu) {
        if (text.getSelectionCount() > 0) {
            menu.add(ActionUtils.makeCommandContribution(controller.getSite(), IWorkbenchCommandConstants.EDIT_COPY));
        }
    }

    @Override
    public void changeMode(boolean recordMode) {
        text.setSelection(0);
        text.setBlockSelectionBounds(new Rectangle(0, 0, 0, 0));
        curSelection = null;
    }

    @Override
    public void scrollToRow(@NotNull RowPosition position) {
        if (controller.isRecordMode()) {
            super.scrollToRow(position);
        } else {
            int rowCount = controller.getModel().getRowCount();
            if (rowCount == 0) {
                return;
            }
            int firstRowLine = FIRST_ROW_LINE
                + (controller.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_TEXT_DELIMITER_TOP) ? 1 : 0);
            int lastRowLine = firstRowLine + rowCount - 1;
            int caretOffset = text.getCaretOffset();
            if (caretOffset < 0) caretOffset = 0;
            int lineNum = text.getLineAtOffset(caretOffset);
            int lineOffset = text.getOffsetAtLine(lineNum);
            int xOffset = caretOffset - lineOffset;
            lineNum = Math.max(firstRowLine, Math.min(lastRowLine, lineNum));
            switch (position) {
                case FIRST:
                    lineNum = firstRowLine;
                    break;
                case PREVIOUS:
                    lineNum--;
                    break;
                case NEXT:
                    lineNum++;
                    break;
                case LAST:
                    lineNum = lastRowLine;
                    break;
                case CURRENT:
                    ResultSetRow currentRow = controller.getCurrentRow();
                    if (currentRow == null) {
                        return;
                    }
                    lineNum = currentRow.getVisualNumber() + firstRowLine;
                    break;
            }
            if (lineNum < firstRowLine || lineNum > lastRowLine) {
                return;
            }
            int newOffset = text.getOffsetAtLine(lineNum);
            newOffset += Math.min(xOffset, text.getLine(lineNum).length());
            text.setCaretOffset(newOffset);
            //text.setSelection(newOffset, 0);
            text.showSelection();
        }
    }

    @Nullable
    @Override
    public DBDAttributeBinding getCurrentAttribute() {
        return curAttribute;
    }

    @NotNull
    @Override
    public Map<Transfer, Object> copySelection(@NotNull ResultSetCopySettings settings) {
        return Collections.singletonMap(
            TextTransfer.getInstance(),
            text.getSelectionText());
    }

    private static PrinterData fgPrinterData= null;

    @Override
    public void printResultSet() {
        final Shell shell = getControl().getShell();
        StyledTextPrintOptions options = new StyledTextPrintOptions();
        options.printTextFontStyle = true;
        options.printTextForeground = true;

        if (Printer.getPrinterList().length == 0) {
            UIUtils.showMessageBox(shell, ResultSetMessages.error_no_printers_title, ResultSetMessages.error_no_printers_message, SWT.ICON_ERROR);
            return;
        }

        final PrintDialog dialog = new PrintDialog(shell, SWT.PRIMARY_MODAL);
        dialog.setPrinterData(fgPrinterData);
        final PrinterData data = dialog.open();

        if (data != null) {
            final Printer printer = new Printer(data);
            final Runnable styledTextPrinter = text.print(printer, options);
            new Thread("Printing") { //$NON-NLS-1$
                public void run() {
                    styledTextPrinter.run();
                    printer.dispose();
                }
            }.start();

			/*
             * FIXME:
			 * 	Should copy the printer data to avoid threading issues,
			 *	but this is currently not possible, see http://bugs.eclipse.org/297957
			 */
            fgPrinterData = data;
            fgPrinterData.startPage = 1;
            fgPrinterData.endPage = 1;
            fgPrinterData.scope = PrinterData.ALL_PAGES;
            fgPrinterData.copyCount = 1;
        }
    }

    @Override
    protected void performHorizontalScroll(int scrollCount) {
        ScrollBar hsb = text.getHorizontalBar();
        if (hsb != null && hsb.isVisible()) {
            int curPosition = text.getHorizontalPixel();
            int pageIncrement = UIUtils.getFontHeight(text.getFont()) * 10;
            if (scrollCount > 0) {
                if (curPosition > 0) {
                    curPosition -= pageIncrement;
                }
            } else {
                curPosition += pageIncrement;
            }
            if (curPosition < 0) curPosition = 0;
            text.setHorizontalPixel(curPosition);
            //text.setHorizontalIndex();
        }
    }

    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (adapter == IFindReplaceTarget.class) {
            return adapter.cast(findReplaceTarget);
        }
        return null;
    }

    @NotNull
    @Override
    public ISelection getSelection() {
        return new PlainTextSelectionImpl();
    }

    @NotNull
    @Override
    public DBDDisplayFormat getDefaultDisplayFormat() {
        return DBDDisplayFormat.safeValueOf(controller.getPreferenceStore().getString(ResultSetPreferences.RESULT_TEXT_VALUE_FORMAT));
    }

    @Override
    public void setDefaultDisplayFormat(@NotNull DBDDisplayFormat displayFormat) {
        controller.getPreferenceStore().setValue(ResultSetPreferences.RESULT_TEXT_VALUE_FORMAT, displayFormat.name());
    }

    private class PlainTextSelectionImpl implements IResultSetSelection {

        @Nullable
        @Override
        public Object getFirstElement()
        {
            return curSelection;
        }

        @NotNull
        @Override
        public Iterator<String> iterator()
        {
            return toList().iterator();
        }

        @Override
        public int size()
        {
            return curSelection == null ? 0 : 1;
        }

        @Override
        public Object[] toArray()
        {
            return curSelection == null ?
                new Object[0] :
                new Object[] { curSelection };
        }

        @Override
        public List<String> toList()
        {
            return curSelection == null ?
                Collections.emptyList() :
                Collections.singletonList(curSelection);
        }

        @Override
        public boolean isEmpty()
        {
            return curSelection == null;
        }

        @NotNull
        @Override
        public IResultSetController getController()
        {
            return controller;
        }

        @NotNull
        @Override
        public List<DBDAttributeBinding> getSelectedAttributes() {
            if (curAttribute == null) {
                return Collections.emptyList();
            }
            return Collections.singletonList(curAttribute);
        }

        @NotNull
        @Override
        public List<ResultSetRow> getSelectedRows()
        {
            if (controller.isRecordMode()) {
                return getRecordRows();
            }
            ResultSetRow currentRow = controller.getCurrentRow();
            if (currentRow == null) {
                return Collections.emptyList();
            }
            return Collections.singletonList(currentRow);
        }

        @Override
        public DBDAttributeBinding getElementAttribute(Object element) {
            return curAttribute;
        }

        @Override
        public ResultSetRow getElementRow(Object element) {
            return getController().getCurrentRow();
        }
    }

}
