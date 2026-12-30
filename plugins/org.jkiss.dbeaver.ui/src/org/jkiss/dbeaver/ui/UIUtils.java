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

import org.eclipse.core.commands.ParameterizedCommand;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.e4.ui.model.application.ui.menu.MHandledItem;
import org.eclipse.e4.ui.workbench.renderers.swt.HandledContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.IContributionItem;
import org.eclipse.jface.action.IContributionManager;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.commands.ActionHandler;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.PixelConverter;
import org.eclipse.jface.operation.IRunnableContext;
import org.eclipse.jface.preference.IPreferenceNode;
import org.eclipse.jface.preference.PreferenceDialog;
import org.eclipse.jface.preference.PreferenceManager;
import org.eclipse.jface.resource.ColorRegistry;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.viewers.AbstractTreeViewer;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.jface.window.IShellProvider;
import org.eclipse.jface.window.ToolTip;
import org.eclipse.jface.window.Window;
import org.eclipse.jface.wizard.IWizardContainer;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.*;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.*;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.layout.RowData;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.*;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.eclipse.ui.forms.widgets.ExpandableComposite;
import org.eclipse.ui.handlers.IHandlerActivation;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.internal.WorkbenchMessages;
import org.eclipse.ui.internal.themes.WorkbenchThemeManager;
import org.eclipse.ui.menus.CommandContributionItem;
import org.eclipse.ui.preferences.IWorkbenchPreferenceContainer;
import org.eclipse.ui.services.IServiceLocator;
import org.eclipse.ui.swt.IFocusService;
import org.eclipse.ui.themes.ITheme;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPConnectionType;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.runtime.*;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.DummyRunnableContext;
import org.jkiss.dbeaver.runtime.RunnableContextDelegate;
import org.jkiss.dbeaver.ui.contentassist.ContentAssistUtils;
import org.jkiss.dbeaver.ui.contentassist.SmartTextContentAdapter;
import org.jkiss.dbeaver.ui.contentassist.StringContentProposalProvider;
import org.jkiss.dbeaver.ui.controls.CustomSashForm;
import org.jkiss.dbeaver.ui.controls.ExpandableCompositeEx;
import org.jkiss.dbeaver.ui.controls.TitledComposite;
import org.jkiss.dbeaver.ui.dialogs.EditTextDialog;
import org.jkiss.dbeaver.ui.dialogs.MessageBoxBuilder;
import org.jkiss.dbeaver.ui.dialogs.Reply;
import org.jkiss.dbeaver.ui.internal.UIActivator;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.StringUtils;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.Charset;
import java.text.DecimalFormatSymbols;
import java.util.Arrays;
import java.util.Locale;
import java.util.SortedMap;
import java.util.function.Supplier;

/**
 * UI Utils
 */
public class UIUtils {
    private static final Log log = Log.getLog(UIUtils.class);

    private static final String INLINE_WIDGET_EDITOR_ID = "org.jkiss.dbeaver.ui.InlineWidgetEditor";

    private static final SharedTextColors SHARED_TEXT_COLORS = new SharedTextColors();
    private static final SharedFonts SHARED_FONTS = new SharedFonts();
    private static final String MAX_LONG_STRING = String.valueOf(Long.MAX_VALUE);
    private static final int COLUMN_HEADER_MARGIN = 5;
    private static final int SCROLLABLE_HOVER_WIDTH_IN_CHARS = 65;

    public static VerifyListener getIntegerVerifyListener(Locale locale) {
        final DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
        return e -> {
            for (int i = 0; i < e.text.length(); i++) {
                char ch = e.text.charAt(i);
                if (!Character.isDigit(ch) && ch != symbols.getMinusSign() && ch != symbols.getGroupingSeparator()) {
                    e.doit = false;
                    return;
                }
            }
            e.doit = true;
        };
    }

    @NotNull
    public static VerifyListener getNumberVerifyListener(@NotNull Locale locale) {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
        final char[] allowedChars = new char[] {
            symbols.getDecimalSeparator(), symbols.getGroupingSeparator(),
            symbols.getMinusSign(), symbols.getZeroDigit(), symbols.getMonetaryDecimalSeparator(), '+', '.', ','
        };
        final String exponentSeparator = symbols.getExponentSeparator();
        return e -> {
            for (int i = 0; i < e.text.length(); i++) {
                char ch = e.text.charAt(i);
                if (!Character.isDigit(ch) && !ArrayUtils.contains(allowedChars, ch) && exponentSeparator.indexOf(ch) == -1) {
                    e.doit = false;
                    return;
                }
            }
            e.doit = true;
        };
    }

    @NotNull
    public static VerifyListener getUnsignedLongOrEmptyTextVerifyListener(@NotNull Text text) {
        return e -> {
            if (e.text.isEmpty()) {
                e.doit = true;
                return;
            }
            for (int i = 0; i < e.text.length(); i++) {
                if (!Character.isDigit(e.text.charAt(i))) {
                    e.doit = false;
                    return;
                }
            }
            String newText = text.getText().substring(0, e.start) + e.text + text.getText().substring(e.end);
            if (newText.length() < MAX_LONG_STRING.length()) {
                e.doit = true;
                return;
            }
            if (newText.length() > MAX_LONG_STRING.length()) {
                e.doit = false;
                return;
            }
            e.doit = newText.compareTo(MAX_LONG_STRING) <= 0;
        };
    }

    public static void createLabelSeparator(@NotNull Composite toolBar, int style) {
        createLabelSeparator(toolBar, style, 0);
    }

    public static void createLabelSeparator(@NotNull Composite toolBar, int style, int span) {
        Canvas canvas = new Canvas(toolBar, SWT.NONE);
        GridData gd;
        if (style == SWT.HORIZONTAL) {
            gd = new GridData(GridData.FILL_HORIZONTAL);
            gd.heightHint = 1;
            gd.horizontalSpan = span;
        } else {
            gd = new GridData(GridData.FILL_VERTICAL);
            gd.widthHint = 1;
            gd.verticalSpan = span;
        }
        canvas.addPaintListener(e -> {
            e.gc.setForeground(e.display.getSystemColor(getShadowColor()));
            if (style == SWT.HORIZONTAL) {
                e.gc.drawLine(e.x, e.y, e.x + e.width, e.y);
            } else {
                e.gc.drawLine(e.x, e.y, e.x, e.y + e.height);
            }
        });
        canvas.setLayoutData(gd);
    }

    public static int getShadowColor() {
        return UIStyles.isDarkTheme() ?
            (RuntimeUtils.isMacOS() ? SWT.COLOR_WIDGET_NORMAL_SHADOW : SWT.COLOR_WIDGET_DARK_SHADOW) :
            SWT.COLOR_WIDGET_LIGHT_SHADOW;
    }

    public static void createToolBarSeparator(@NotNull ToolBar toolBar, int style) {
        Label label = new Label(toolBar, SWT.NONE);//SEPARATOR | style);
        label.setImage(DBeaverIcons.getImage((style & SWT.HORIZONTAL) == SWT.HORIZONTAL ? UIIcon.SEPARATOR_H : UIIcon.SEPARATOR_V));
        new ToolItem(toolBar, SWT.SEPARATOR).setControl(label);
    }

    public static void createLineSeparator(@NotNull Composite parent, int style) {
        if (style != SWT.HORIZONTAL && style != SWT.VERTICAL) {
            throw new IllegalArgumentException("style must be SWT.HORIZONTAL or SWT.VERTICAL");
        }
        Composite composite = new Composite(parent, SWT.NONE);
        composite.addPaintListener(e -> {
            e.gc.setBackground(Display.getDefault().getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW));
            e.gc.fillRectangle(0, 0, e.width, e.height);
        });
        GridDataFactory.fillDefaults()
            .grab(style == SWT.HORIZONTAL, style == SWT.VERTICAL)
            .hint(1, 1)
            .applyTo(composite);
    }

    @NotNull
    public static TableColumn createTableColumn(@NotNull Table table, int style, @NotNull String text) {
        TableColumn column = new TableColumn(table, style);
        column.setText(text);
        return column;
    }

    @NotNull
    public static TreeColumn createTreeColumn(@NotNull Tree tree, int style, @NotNull String text) {
        TreeColumn column = new TreeColumn(tree, style);
        column.setText(text);
        return column;
    }

    public static void executeOnResize(@NotNull Control control, @NotNull Runnable runnable) {
        control.addControlListener(new ControlAdapter() {
            @Override
            public void controlResized(ControlEvent e) {
                control.removeControlListener(this);
                runnable.run();
            }
        });
    }

    public static void packColumns(@NotNull Table table) {
        packColumns(table, false);
    }

    public static void packColumns(@NotNull Table table, boolean fit) {
        table.setRedraw(false);
        GC gc = new GC(table);
        try {
            gc.setFont(table.getFont());
            int totalWidth = 0;
            final TableColumn[] columns = table.getColumns();
            TableColumn sortColumn = table.getSortDirection() == SWT.NONE ? null : table.getSortColumn();
            for (TableColumn column : columns) {
                column.pack();
                column.setWidth(Math.max(column.getWidth(), getColumnHeaderWidth(gc, column, sortColumn == column)));
                totalWidth += column.getWidth();
            }
            final Rectangle clientArea = table.getBounds();
            if (clientArea.width > 0 && totalWidth > clientArea.width) {
                for (TableColumn column : columns) {
                    int colWidth = column.getWidth();
                    if (colWidth > totalWidth / 3) {
                        // If some columns are too big (more than 33% of total width)
                        // Then shrink them to 30%
                        column.setWidth(Math.max(totalWidth / 3, getColumnHeaderWidth(gc, column, sortColumn == column)));
                        totalWidth -= colWidth;
                        totalWidth += column.getWidth();
                    }
                }
                if (totalWidth < clientArea.width) {
                    int extraSpace = totalWidth - clientArea.width;

                    for (TableColumn tc : columns) {
                        double ratio = (double) tc.getWidth() / totalWidth;
                        int newWidth = (int) (tc.getWidth() - extraSpace * ratio);
                        int minWidth = getColumnHeaderWidth(gc, tc, sortColumn == tc);
                        if (newWidth < minWidth) {
                            newWidth = minWidth;
                        }
                        tc.setWidth(newWidth);
                    }
                }
            }
            if (fit && totalWidth < clientArea.width) {
                int sbWidth = table.getBorderWidth() * 2;
                if (table.getVerticalBar() != null) {
                    sbWidth = sbWidth + table.getVerticalBar().getSize().x;
                }
                if (columns.length > 0) {
                    int extraSpace = (clientArea.width - totalWidth - sbWidth) / columns.length - 2;
                    for (TableColumn tc : columns) {
                        tc.setWidth(Math.max(
                            tc.getWidth() + extraSpace,
                            getColumnHeaderWidth(gc, tc, sortColumn == tc)
                        ));
                    }
                }
            }
        } finally {
            gc.dispose();
            table.setRedraw(true);
        }
    }

    /**
     * Packs the table using the same fitting rules as a tree. Ratios divide spare space, and the optional
     * minimum widths (in SWT logical pixels) supplement header widths. Both arrays use column indices.
     */
    public static void packColumns(@NotNull Table table, boolean fit, @Nullable float[] ratios, @Nullable int[] minimumWidths) {
        table.setRedraw(false);
        GC gc = new GC(table);
        try {
            gc.setFont(table.getFont());
            TableColumn[] columns = table.getColumns();
            TableColumn sortColumn = table.getSortDirection() == SWT.NONE ? null : table.getSortColumn();
            int[] widths = new int[columns.length];
            int[] minimums = new int[columns.length];
            for (int i = 0; i < columns.length; i++) {
                TableColumn column = columns[i];
                column.pack();
                minimums[i] = getColumnHeaderWidth(gc, column, sortColumn == column);
                if (minimumWidths != null && i < minimumWidths.length) {
                    minimums[i] = Math.max(minimums[i], minimumWidths[i]);
                }
                widths[i] = Math.max(column.getWidth(), minimums[i]);
            }
            fitPackedColumns(widths, minimums, getColumnPackingWidth(table), fit, ratios);
            for (int i = 0; i < columns.length; i++) {
                columns[i].setWidth(widths[i]);
            }
        } finally {
            gc.dispose();
            table.setRedraw(true);
        }
    }

    public static void packColumns(@NotNull Tree tree) {
        packColumns(tree, false, null);
    }

    public static void packColumns(@NotNull Tree tree, boolean fit, @Nullable float[] ratios) {
        tree.setRedraw(false);
        GC gc = new GC(tree);
        try {
            gc.setFont(tree.getFont());
            // Check for disposed items
            // TODO: it looks like SWT error. Sometimes tree items are disposed and NPE is thrown from column.pack
            for (TreeItem item : tree.getItems()) {
                if (item.isDisposed()) {
                    return;
                }
            }
            TreeColumn[] columns = tree.getColumns();
            TreeColumn sortColumn = tree.getSortDirection() == SWT.NONE ? null : tree.getSortColumn();
            int[] widths = new int[columns.length];
            int[] minimums = new int[columns.length];
            for (int i = 0; i < columns.length; i++) {
                TreeColumn column = columns[i];
                column.pack();
                minimums[i] = getColumnHeaderWidth(gc, column, sortColumn == column);
                widths[i] = Math.max(column.getWidth(), minimums[i]);
            }
            fitPackedColumns(widths, minimums, getColumnPackingWidth(tree), fit, ratios);
            for (int i = 0; i < columns.length; i++) {
                columns[i].setWidth(widths[i]);
            }
        } finally {
            gc.dispose();
            tree.setRedraw(true);
        }
    }

    private static int getColumnPackingWidth(@NotNull Scrollable control) {
        Rectangle clientArea = control.getClientArea();
        if (clientArea.isEmpty()) {
            return 0;
        }
        if (RuntimeUtils.isMacOS() && control.getVerticalBar() != null) {
            // Cocoa can report a zero-width scrollbar during packing. Trim includes it and the control borders.
            int trimmedWidth = control.getSize().x - control.computeTrim(0, 0, 0, 0).width;
            return Math.min(clientArea.width, trimmedWidth);
        }
        return clientArea.width;
    }

    private static void fitPackedColumns(
        @NotNull int[] widths,
        @NotNull int[] minimums,
        int areaWidth,
        boolean fit,
        @Nullable float[] ratios
    ) {
        if (areaWidth <= 0 || widths.length == 0) {
            return;
        }
        int totalWidth = 0;
        for (int i = 0; i < widths.length; i++) {
            widths[i] = Math.max(minimums[i], Math.min(widths[i], areaWidth));
            totalWidth += widths[i];
        }
        if (!fit || totalWidth == areaWidth) {
            return;
        }
        if (totalWidth > areaWidth) {
            int excess = totalWidth - areaWidth;
            for (int i = 0; i < widths.length; i++) {
                double share = (double) widths[i] / totalWidth;
                widths[i] = Math.max(minimums[i], (int) (widths[i] - excess * share));
            }
        } else {
            float spare = areaWidth - totalWidth;
            boolean useRatios = ratios != null && ratios.length >= widths.length;
            for (int i = 0; i < widths.length; i++) {
                float extra = useRatios ? spare * ratios[i] : spare / widths.length - 1;
                widths[i] = Math.max(minimums[i], (int) (widths[i] + extra));
            }
        }
    }

    private static int getColumnHeaderWidth(@NotNull GC gc, @NotNull Item column, boolean sorted) {
        // Fitting columns to the viewport must leave room for header text and decorations.
        int width = gc.textExtent(column.getText(), SWT.DRAW_MNEMONIC).x + COLUMN_HEADER_MARGIN;
        Image image = column.getImage();
        if (image != null) {
            width += image.getBounds().width + COLUMN_HEADER_MARGIN;
        }
        if (sorted) {
            width += gc.getFontMetrics().getHeight();
        }
        return width;
    }

    public static void maxTableColumnsWidth(@NotNull Table table) {
        table.setRedraw(false);
        try {
            int columnCount = table.getColumnCount();
            if (columnCount > 0) {
                int totalWidth = 0;
                final TableColumn[] columns = table.getColumns();
                for (TableColumn tc : columns) {
                    tc.pack();
                    totalWidth += tc.getWidth();
                }
                final Rectangle clientArea = table.getClientArea();
                if (totalWidth < clientArea.width) {
                    int extraSpace = clientArea.width - totalWidth;
                    extraSpace /= columnCount;
                    for (TableColumn tc : columns) {
                        tc.setWidth(tc.getWidth() + extraSpace);
                    }
                }
            }
        } finally {
            table.setRedraw(true);
        }
    }

    public static int getColumnAtPos(@NotNull TableItem item, int x, int y) {
        int columnCount = item.getParent().getColumnCount();
        for (int i = 0; i < columnCount; i++) {
            Rectangle rect = item.getBounds(i);
            if (rect.contains(x, y)) {
                return i;
            }
        }
        return -1;
    }

    public static int getColumnAtPos(@NotNull TreeItem item, int x, int y) {
        int columnCount = item.getParent().getColumnCount();
        for (int i = 0; i < columnCount; i++) {
            Rectangle rect = item.getBounds(i);
            if (rect.contains(x, y)) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public static TableItem getNextTableItem(@NotNull Table table, @NotNull TableItem item) {
        TableItem[] items = table.getItems();
        for (int i = 0; i < items.length - 1; i++) {
            if (items[i] == item) {
                return items[i + 1];
            }
        }
        return null;
    }

    @Nullable
    public static TableItem getPreviousTableItem(@NotNull Table table, @NotNull TableItem item) {
        TableItem[] items = table.getItems();
        for (int i = 1; i < items.length; i++) {
            if (items[i] == item) {
                return items[i - 1];
            }
        }
        return null;
    }

    @Nullable
    public static TreeItem getNextTreeItem(@NotNull Tree tree, @NotNull TreeItem item) {
        TreeItem[] items = tree.getItems();
        for (int i = 0; i < items.length - 1; i++) {
            if (items[i] == item) {
                return items[i + 1];
            }
        }
        return null;
    }

    public static void dispose(@Nullable Widget widget) {
        if (widget != null && !widget.isDisposed()) {
            try {
                widget.dispose();
            } catch (Exception e) {
                log.debug("widget dispose error", e);
            }
        }
    }

    public static void dispose(@Nullable Resource resource) {
        if (resource != null && !resource.isDisposed()) {
            try {
                resource.dispose();
            } catch (Exception e) {
                log.debug("Resource dispose error", e);
            }
        }
    }

    public static void showMessageBox(
        @Nullable Shell shell,
        @NotNull String title,
        @NotNull String info,
        int messageType
    ) {
        DBPImage icon = null;
        if (messageType == SWT.ICON_ERROR) {
            icon = DBIcon.STATUS_ERROR;
        } else if (messageType == SWT.ICON_WARNING) {
            icon = DBIcon.STATUS_WARNING;
        } else if (messageType == SWT.ICON_QUESTION) {
            icon = DBIcon.STATUS_QUESTION;
        } else if (messageType == SWT.ICON_INFORMATION) {
            icon = DBIcon.STATUS_INFO;
        }

        Runnable messageBoxRunnable;
        if (icon != null) {
            final DBPImage finalIcon = icon;
            messageBoxRunnable = () -> MessageBoxBuilder.builder(shell != null ? shell : getActiveWorkbenchShell())
                .setTitle(title)
                .setMessage(info)
                .setReplies(Reply.OK)
                .setDefaultReply(Reply.OK)
                .setPrimaryImage(finalIcon)
                .showMessageBox();
        } else {
            //show legacy message box
            messageBoxRunnable = () -> {
                Shell activeShell = shell != null ? shell : getActiveWorkbenchShell();
                MessageBox messageBox = new MessageBox(activeShell, messageType | SWT.OK);
                messageBox.setMessage(info);
                messageBox.setText(title);
                messageBox.open();
            };
        }

        syncExec(messageBoxRunnable);
    }

    public static boolean confirmAction(@NotNull String title, @NotNull String question) {
        return confirmAction(null, title, question);
    }

    public static boolean confirmAction(@Nullable Shell shell, @NotNull String title, @NotNull String question) {
        return confirmAction(shell, title, question, DBIcon.STATUS_QUESTION);
    }

    public static boolean confirmAction(
        @Nullable Shell shell,
        @NotNull String title,
        @NotNull String message,
        @NotNull DBPImage image
    ) {
        final Reply[] reply = {null};
        syncExec(() -> reply[0] = MessageBoxBuilder.builder(shell != null ? shell : getActiveWorkbenchShell())
            .setTitle(title)
            .setMessage(message)
            .setReplies(Reply.YES, Reply.NO)
            .setDefaultReply(Reply.NO)
            .setPrimaryImage(image)
            .showMessageBox()
        );

        return reply[0] == Reply.YES;
    }

    /**
     * Confirm action with custom labels
     */
    public static boolean confirmAction(
        @Nullable Shell shell,
        @NotNull String title,
        @NotNull String message,
        @NotNull DBPImage image,
        @NotNull String[] buttons
    ) {
        final Reply[] reply = {null};
        syncExec(() -> reply[0] = MessageBoxBuilder.builder(shell != null ? shell : getActiveWorkbenchShell())
            .setTitle(title)
            .setMessage(message)
            .setLabels(buttons)
            .setDefaultReply(Reply.NO)
            .setPrimaryImage(image)
            .setDefaultFocus(buttons.length - 1)
            .showMessageBox());
        return reply[0] == Reply.OK;
    }

    public static int getFontHeight(@NotNull Control control) {
        return getFontHeight(control.getFont());
    }

    public static int getFontHeight(@NotNull Font font) {
        FontData[] fontData = font.getFontData();
        if (fontData.length == 0) {
            return 20;
        }
        return fontData[0].getHeight();
    }

    public static int getTextHeight(@NotNull Control control) {
        return getTextSize(control, "X").y;
    }

    @NotNull
    public static Point getTextSize(@NotNull Control control, @NotNull String text) {
        GC gc = new GC(control);
        try {
            return gc.textExtent(text);
        } finally {
            gc.dispose();
        }
    }

    public static Font makeBoldFont(@NotNull Font normalFont) {
        return modifyFont(normalFont, SWT.BOLD);
    }

    @NotNull
    public static Font modifyFont(@NotNull Font normalFont, int style) {
        final FontData[] data = normalFont.getFontData();
        for (FontData fd : data) {
            fd.setStyle(fd.getStyle() | style);
        }
        return new Font(normalFont.getDevice(), data);
    }


    /**
     * Modifies the size of the given font by applying the specified modifier to the current font size.
     *
     * @param normalFont the original font whose size needs to be modified.
     * @param modifier   the amount by which to modify the font size. Positive values increase the size,
     *                   and negative values decrease it.
     * @return a new {@link Font} object with the modified size.
     */
    @NotNull
    public static Font modifyFontSize(@NotNull Font normalFont, int modifier) {
        final FontData[] data = normalFont.getFontData();
        for (FontData fd : data) {
            fd.setHeight(fd.getHeight() + modifier);
        }
        return new Font(normalFont.getDevice(), data);
    }

    /**
     * Scales the font size of the provided font by the specified modifier.
     *
     * @param normalFont the original font to be scaled; must not be null
     * @param modifier the scaling factor by which the font size will be multiplied
     * @return a new Font instance with the scaled size, based on the original font
     */
    @NotNull
    public static Font scaleFontSize(@NotNull Font normalFont, double modifier) {
        FontData[] data = normalFont.getFontData();
        for (FontData fd : data) {
            fd.setHeight((int) Math.round(fd.getHeight() * modifier));
        }
        return new Font(normalFont.getDevice(), data);
    }

    @NotNull
    public static Composite createTitledComposite(
        @NotNull Composite parent,
        @NotNull String label,
        int columns
    ) {
        return createTitledComposite(parent, label, columns, GridData.HORIZONTAL_ALIGN_BEGINNING, SWT.DEFAULT);
    }

    @NotNull
    public static Composite createTitledComposite(
        @NotNull Composite parent,
        @NotNull String label,
        int columns,
        int layoutStyle
    ) {
        return createTitledComposite(parent, label, columns, layoutStyle, SWT.DEFAULT);
    }

    @NotNull
    public static Composite createTitledComposite(
        @NotNull Composite parent,
        @NotNull String label,
        int columns,
        int layoutStyle,
        int widthHint
    ) {
        return createTitledComposite(parent, label, columns, layoutStyle, widthHint, 1);
    }

    @NotNull
    public static Composite createTitledComposite(
        @NotNull Composite parent,
        @NotNull String label,
        int columns,
        int layoutStyle,
        int widthHint,
        int horizontalSpan
    ) {
        GridData gd = new GridData(layoutStyle > 0 ? layoutStyle : GridData.HORIZONTAL_ALIGN_BEGINNING);
        if (widthHint > 0) {
            gd.widthHint = widthHint;
        }
        if (horizontalSpan > 1) {
            gd.horizontalSpan = horizontalSpan;
        }

        var host = new TitledComposite(parent, SWT.NONE);
        host.setText(label);
        host.setLayoutData(gd);

        var client = new Composite(host, SWT.NONE);
        GridLayoutFactory.swtDefaults()
            .numColumns(columns)
            .applyTo(client);

        host.setClient(client);
        return client;
    }

    public static void updateTitledComposite(@NotNull Composite client, @NotNull String title) {
        if (!(client.getParent() instanceof TitledComposite titledComposite)) {
            log.error("Composite is not titled!");
            return;
        }
        titledComposite.setText(title);
    }

    @NotNull
    public static Label createControlLabel(@NotNull Composite parent, @NotNull String label) {
        return createControlLabel(parent, label, 1);
    }

    @NotNull
    public static Label createControlLabel(@NotNull Composite parent, @NotNull String label, int hSpan) {
        Label textLabel = new Label(parent, SWT.NONE);
        textLabel.setText(label + ": "); //$NON-NLS-1$
        // Vert align center. Because height of single line control may differ from label height. This makes form ugly.
        // For multiline texts we need to set vert align manually.
        GridData gd = new GridData(GridData.VERTICAL_ALIGN_CENTER /*| GridData.HORIZONTAL_ALIGN_END*/);
        gd.horizontalSpan = hSpan;
        textLabel.setLayoutData(gd);
        return textLabel;
    }

    @NotNull
    public static Label createLabel(@NotNull Composite parent, @NotNull String label) {
        return createLabel(parent, label, SWT.NONE);
    }

    @NotNull
    public static Label createLabel(@NotNull Composite parent, @NotNull String label, int style) {
        Label textLabel = new Label(parent, style);
        textLabel.setText(label);
        return textLabel;
    }

    @NotNull
    public static Label createLabel(@NotNull Composite parent, @NotNull DBPImage image) {
        Label imageLabel = new Label(parent, SWT.NONE);
        imageLabel.setImage(DBeaverIcons.getImage(image));

        return imageLabel;
    }

    @NotNull
    public static Control createInfoLabel(@NotNull Composite parent, @NotNull String text) {
        return createInfoLabel(parent, text, null);
    }

    @NotNull
    public static Control createInfoLabel(@NotNull Composite parent, @NotNull String text, @Nullable Runnable listener) {
        return createInfoLabel(parent, text, SWT.NONE, 1, listener);
    }

    @NotNull
    public static Control createInfoLabel(@NotNull Composite parent, @NotNull String text, int gridStyle, int hSpan) {
        return createInfoLabel(parent, text, gridStyle, hSpan, null);
    }

    @NotNull
    public static Control createWarningLabel(
        @NotNull Composite parent,
        @NotNull String text,
        int gridStyle,
        int hSpan
    ) {
        return createInfoLabel(parent, text, gridStyle, hSpan, null, DBeaverIcons.getImage(DBIcon.SMALL_WARNING));
    }

    @NotNull
    public static Control createInfoLabel(
        @NotNull Composite parent,
        @NotNull String text,
        int gridStyle,
        int hSpan,
        @Nullable Runnable callback
    ) {
        return createInfoLabel(parent, text, gridStyle, hSpan, callback, DBeaverIcons.getImage(DBIcon.SMALL_INFO));
    }

    @NotNull
    public static Control createInfoLabel(
        @NotNull Composite parent,
        @NotNull String text,
        int gridStyle,
        int hSpan,
        @Nullable Runnable callback,
        @NotNull Image image
    ) {
        final Control control;

        if (callback == null) {
            final CLabel label = new CLabel(parent, SWT.NONE);
            label.setImage(image);
            label.setText(text);
            control = label;
        } else {
            control = createInfoLink(parent, createHrefText(text), callback).getParent();
        }

        if (gridStyle != SWT.NONE || hSpan > 1) {
            final GridData gd = new GridData(gridStyle);
            gd.horizontalSpan = hSpan;
            control.setLayoutData(gd);
        }

        return control;
    }

    @NotNull
    private static String createHrefText(@NotNull String text) {
        return "<a href=\"#\">" + text + "</a>";
    }

    @NotNull
    public static Link createInfoLink(@NotNull Composite parent, @NotNull String text, @NotNull Runnable callback) {
        return createInfoLink(parent, text, callback, SWT.NONE, 1, SWT.DEFAULT);
    }

    @NotNull
    public static Link createInfoLink(
        @NotNull Composite parent,
        @NotNull String text,
        @NotNull Runnable callback,
        int style,
        int colsSpan,
        int widthHint
    ) {
        final Composite composite = new Composite(parent, style);
        composite.setLayout(GridLayoutFactory.fillDefaults().numColumns(2).create());
        composite.setLayoutData(GridDataFactory.fillDefaults()
            .span(colsSpan, 1)
            .hint(widthHint, SWT.DEFAULT)
            .grab(true, false).create());
        final Label imageLabel = new Label(composite, SWT.NONE);
        imageLabel.setImage(DBeaverIcons.getImage(DBIcon.SMALL_INFO));
        imageLabel.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, true));

        final Link link = new Link(composite, SWT.NONE);
        link.setText(text);
        link.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> callback.run()));
        link.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, true, true));

        return link;
    }

    public static void setInfoLinkText(@NotNull Control infoLink, @NotNull String text) {
        if (infoLink instanceof Composite comp) {
            Link link = UIUtils.getChildOfType(comp, Link.class);
            if (link != null) {
                link.setText(createHrefText(text));
            }
        }
    }

    @NotNull
    public static Text createLabelText(@NotNull Composite parent, @NotNull String label, @NotNull String value) {
        return createLabelText(parent, label, value, SWT.BORDER);
    }

    @NotNull
    public static Text createLabelText(@NotNull Composite parent, @NotNull String label, @NotNull String value, int style) {
        return createLabelText(parent, label, value, style, new GridData(GridData.FILL_HORIZONTAL));
    }

    @NotNull
    public static Text createLabelText(
        @NotNull Composite parent,
        @NotNull String label,
        @Nullable String value,
        int style,
        @Nullable Object layoutData
    ) {
        createControlLabel(parent, label);

        Text text = createText(parent, value, style);
        if (layoutData != null) {
            text.setLayoutData(layoutData);
        }

        return text;
    }

    @NotNull
    public static Text createText(@NotNull Composite parent, @Nullable String value, int style) {
        Text text = new Text(parent, style);
        fixReadonlyTextBackground(text);
        if (value != null) {
            text.setText(value);
        }
        return text;
    }

    @NotNull
    public static Text createLabelTextAdvanced(@NotNull Composite parent, @NotNull String label, @Nullable String value, int style) {
        createControlLabel(parent, label);
        Composite panel = createComposite(parent, 2);
        panel.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));

        Text text = new Text(panel, style);
        text.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        fixReadonlyTextBackground(text);
        if (value != null) {
            text.setText(value);
        }
        ToolBar editTB = new ToolBar(panel, SWT.HORIZONTAL);
        ToolItem editButton = new ToolItem(editTB, SWT.DOWN);
        //Button editButton = new Button(panel, SWT.DOWN);
        //editButton.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));
        //editButton.setText("...");
        editButton.setImage(DBeaverIcons.getImage(UIIcon.EDIT)); //$NON-NLS-1$
        editButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                String newText = EditTextDialog.editText(parent.getShell(), label, text.getText());
                if (newText != null) {
                    text.setText(newText);
                }
            }));
        editTB.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));

        return text;
    }

    @NotNull
    public static Spinner createLabelSpinner(
        @NotNull Composite parent,
        @NotNull String label,
        @Nullable String tooltip,
        int value,
        int minimum,
        int maximum
    ) {
        final Label l = createControlLabel(parent, label);
        if (tooltip != null) {
            l.setToolTipText(tooltip);
        }

        return createSpinner(parent, tooltip, value, minimum, maximum);
    }

    @NotNull
    public static Spinner createSpinner(@NotNull Composite parent, @Nullable String tooltip, int value, int minimum, int maximum) {
        Spinner spinner = new Spinner(parent, SWT.BORDER);
        spinner.setMinimum(minimum);
        spinner.setMaximum(maximum);
        spinner.setSelection(value);
        if (tooltip != null) {
            spinner.setToolTipText(tooltip);
        }

        return spinner;
    }

    @NotNull
    public static Spinner createLabelSpinner(@NotNull Composite parent, @NotNull String label, int value, int minimum, int maximum) {
        return createLabelSpinner(parent, label, null, value, minimum, maximum);
    }

    @NotNull
    public static Button createLabelCheckbox(@NotNull Composite parent, @NotNull String label, boolean checked) {
        return createLabelCheckbox(parent, label, null, checked, SWT.NONE);
    }

    @NotNull
    public static Button createLabelCheckbox(@NotNull Composite parent, @NotNull String label, @Nullable String tooltip, boolean checked) {
        return createLabelCheckbox(parent, label, tooltip, checked, SWT.NONE);
    }

    @NotNull
    public static Button createLabelCheckbox(
        @NotNull Composite parent,
        @NotNull String label,
        @Nullable String tooltip,
        boolean checked,
        int style
    ) {
        Label labelControl = createControlLabel(parent, label);
        // labelControl.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));

        final Button button = new Button(parent, SWT.CHECK | style);
        if (checked) {
            button.setSelection(true);
        }
        labelControl.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseUp(MouseEvent e) {
                if (!button.isDisposed() && button.isVisible() && button.isEnabled()) {
                    button.setSelection(!button.getSelection());
                    button.notifyListeners(SWT.Selection, new Event());
                }
            }
        });

        if (tooltip != null) {
            labelControl.setToolTipText(tooltip);
            button.setToolTipText(tooltip);
        }
        return button;
    }

    @NotNull
    public static Button createCheckbox(
        @NotNull Composite parent,
        @NotNull String label,
        @Nullable String tooltip,
        boolean checked,
        int hSpan
    ) {
        Button checkbox = createCheckbox(parent, label, checked);
        if (tooltip != null) {
            checkbox.setToolTipText(tooltip);
        }
        if (hSpan > 1) {
            GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
            gd.horizontalSpan = hSpan;
            checkbox.setLayoutData(gd);
        }
        return checkbox;
    }

    @NotNull
    public static Button createCheckbox(@NotNull Composite parent, @NotNull String label, boolean checked) {
        final Button button = new Button(parent, SWT.CHECK);
        button.setText(label);
        if (checked) {
            button.setSelection(true);
        }

        return button;
    }

    @NotNull
    public static Button createCheckbox(@NotNull Composite parent, boolean checked) {
        final Button button = new Button(parent, SWT.CHECK);
        if (checked) {
            button.setSelection(true);
        }

        return button;
    }

    @NotNull
    public static Combo createLabelCombo(@NotNull Composite parent, @NotNull String label, int style) {
        return createLabelCombo(parent, label, null, style);
    }

    @NotNull
    public static Combo createLabelCombo(@NotNull Composite parent, @NotNull String label, @Nullable String tooltip, int style) {
        Label labelControl = createControlLabel(parent, label);
        if (tooltip != null) {
            labelControl.setToolTipText(tooltip);
        }

        final Combo combo = new Combo(parent, style);
        combo.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        if (tooltip != null) {
            combo.setToolTipText(tooltip);
        }

        return combo;
    }

    public static void installScrollableHover(@NotNull Control control, @NotNull Supplier<String> textSupplier) {
        ToolTip hover = new ToolTip(control, ToolTip.NO_RECREATE, false) {
            @Override
            protected boolean shouldCreateToolTip(@NotNull Event event) {
                return !(control instanceof Combo combo && combo.getListVisible()) && super.shouldCreateToolTip(event);
            }

            @NotNull
            @Override
            protected Composite createToolTipContentArea(@NotNull Event event, @NotNull Composite parent) {
                Color background = parent.getDisplay().getSystemColor(SWT.COLOR_INFO_BACKGROUND);
                Composite content = new Composite(parent, SWT.NONE);
                content.setBackground(background);
                content.setLayout(GridLayoutFactory.swtDefaults().create());
                ScrolledComposite scroll = new ScrolledComposite(content, SWT.V_SCROLL);
                scroll.setBackground(background);
                scroll.setExpandHorizontal(true);
                scroll.setExpandVertical(true);
                Label text = new Label(scroll, SWT.WRAP);
                text.setBackground(background);
                text.setForeground(parent.getDisplay().getSystemColor(SWT.COLOR_INFO_FOREGROUND));
                text.setText(textSupplier.get());
                scroll.setContent(text);
                int width = new PixelConverter(text).convertWidthInCharsToPixels(SCROLLABLE_HOVER_WIDTH_IN_CHARS);
                int height = text.computeSize(width, SWT.DEFAULT).y;
                int maxHeight = control.getMonitor().getClientArea().height / 2;
                scroll.setMinHeight(height);
                if (height > maxHeight) {
                    width += scroll.getVerticalBar().getSize().x;
                }
                GridDataFactory.fillDefaults().hint(width, Math.min(height, maxHeight)).applyTo(scroll);
                return content;
            }

            @NotNull
            @Override
            public Point getLocation(@NotNull Point tipSize, @NotNull Event event) {
                // Place the hover flush against its control so the pointer can enter it without crossing a gap.
                Point location = control.toDisplay(control.getSize().x, 0);
                Rectangle monitorBounds = control.getMonitor().getClientArea();
                if (location.x + tipSize.x > monitorBounds.x + monitorBounds.width) {
                    location.x = control.toDisplay(0, 0).x - tipSize.x;
                }
                return location;
            }
        };
        hover.setHideDelay(0);
        hover.setHideOnMouseDown(false);
    }

    @NotNull
    public static Button createToolButton(@NotNull Composite parent, @NotNull String text, @Nullable SelectionListener selectionListener) {
        Button button = new Button(parent, SWT.PUSH);
        button.setText(text);
        button.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        if (selectionListener != null) {
            button.addSelectionListener(selectionListener);
        }
        return button;
    }

    @NotNull
    public static ToolItem createToolItem(
        @NotNull ToolBar parent,
        @Nullable String text,
        @Nullable DBPImage icon,
        @Nullable SelectionListener selectionListener
    ) {
        return createToolItem(parent, text, icon != null ? DBeaverIcons.getImage(icon) : null, selectionListener);
    }

    @NotNull
    public static ToolItem createToolItem(
        @NotNull ToolBar parent,
        @Nullable String title,
        @Nullable String text,
        @Nullable DBPImage icon,
        @Nullable SelectionListener selectionListener
    ) {
        ToolItem toolItem = createToolItem(parent, text, icon != null ? DBeaverIcons.getImage(icon) : null, selectionListener);
        if (title != null) {
            toolItem.setText(title);
        }
        return toolItem;
    }

    @NotNull
    public static ToolItem createToolItem(
        @NotNull ToolBar parent,
        @Nullable String text,
        @Nullable Image icon,
        @Nullable SelectionListener selectionListener
    ) {
        ToolItem button = new ToolItem(parent, SWT.PUSH);
        button.setToolTipText(text);
        if (icon != null) {
            button.setImage(icon);
        }
        if (selectionListener != null) {
            button.addSelectionListener(selectionListener);
        }
        return button;
    }

    public static void updateContributionItems(@NotNull IContributionManager manager) {
        for (IContributionItem item : manager.getItems()) {
            item.update();
        }
    }

    @Nullable
    public static Shell getActiveShell() {
        final Display display = Display.getCurrent();
        final Shell activeShell = display.getActiveShell();
        if (activeShell != null) {
            return activeShell;
        }
        final Shell[] shells = display.getShells();
        for (Shell shell : shells) {
            if (shell.isVisible()) {
                return shell;
            }
        }
        return shells.length > 0 ? shells[0] : null;
    }

    @Nullable
    public static Shell getShell(@Nullable IShellProvider provider) {
        return provider == null ? null : provider.getShell();
    }

    @Nullable
    public static Shell getShell(@Nullable IWorkbenchPart part) {
        return part == null ? null : getShell(part.getSite());
    }

    @Nullable
    public static Integer getTextInteger(@NotNull Text text) {
        String str = text.getText();
        str = str.trim();
        if (str.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(str);
        } catch (NumberFormatException e) {
            log.debug(e);
            return null;
        }
    }

    @Nullable
    public static IHandlerActivation registerKeyBinding(@NotNull IServiceLocator serviceLocator, @NotNull IAction action) {
        IHandlerService handlerService = serviceLocator.getService(IHandlerService.class);
        if (handlerService != null) {
            return handlerService.activateHandler(action.getActionDefinitionId(), new ActionHandler(action));
        } else {
            return null;
        }
    }

    @NotNull
    public static Composite createPlaceholder(@NotNull Composite parent, int columns) {
        return createPlaceholder(parent, columns, 0);
    }

    @NotNull
    public static Composite createComposite(@NotNull Composite parent, int columns) {
        Composite ph = new Composite(parent, SWT.NONE);
        GridLayout gl = new GridLayout(columns, false);
        gl.marginWidth = 0;
        gl.marginHeight = 0;
        ph.setLayout(gl);
        return ph;
    }

    /**
     * Creates {@link ScrolledComposite} from the {@link Composite}
     *
     * @param parent composite parent
     * @param style  composite style
     * @return ScrolledComposite
     */
    @NotNull
    public static ScrolledComposite createScrolledComposite(@NotNull Composite parent, int style) {
        ScrolledComposite scrolledComposite = new ScrolledComposite(parent, style);
        scrolledComposite.setLayout(new GridLayout(1, false));
        scrolledComposite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        return scrolledComposite;
    }

    /**
     * Configures created composite to detect resize and be appropriately sized with its contents
     *
     * @param scrolledComposite composite to configure
     * @param content           it's contents
     */
    public static void configureScrolledComposite(@NotNull ScrolledComposite scrolledComposite, @NotNull Control content) {
        scrolledComposite.setContent(content);
        scrolledComposite.setExpandHorizontal(true);
        scrolledComposite.setExpandVertical(true);
        scrolledComposite.addControlListener(ControlListener.controlResizedAdapter(e -> refreshScrolledComposite(scrolledComposite)));
        refreshScrolledComposite(scrolledComposite);
    }

    /**
     * Updates the scroll range after the content's preferred size changes, even if the viewport has not resized.
     */
    public static void refreshScrolledComposite(@NotNull ScrolledComposite scrolledComposite) {
        Control content = scrolledComposite.getContent();
        if (content == null || content.isDisposed()) {
            return;
        }
        boolean horizontalScroll = (scrolledComposite.getStyle() & SWT.H_SCROLL) != 0;
        boolean verticalScroll = (scrolledComposite.getStyle() & SWT.V_SCROLL) != 0;
        Point availableSize = scrolledComposite.getSize();
        int border = scrolledComposite.getBorderWidth() * 2;
        availableSize.x -= border;
        availableSize.y -= border;
        // Start without scrollbar trim so an existing scrollbar cannot keep wrapping content unnecessarily tall.
        // Then account for any scrollbar needed by the new content. Before initial layout, use its natural size.
        for (int pass = 0; pass < 2; pass++) {
            scrolledComposite.setMinSize(content.computeSize(
                horizontalScroll || availableSize.x <= 0 ? SWT.DEFAULT : availableSize.x,
                verticalScroll || availableSize.y <= 0 ? SWT.DEFAULT : availableSize.y,
                true
            ));
            Rectangle area = scrolledComposite.getClientArea();
            if ((horizontalScroll || availableSize.x == area.width) && (verticalScroll || availableSize.y == area.height)) {
                break;
            }
            availableSize = new Point(area.width, area.height);
        }
        scrolledComposite.layout(true, true);
    }

    /**
     * Relayouts a changed dialog form. Scrollable forms keep their window size; other forms may grow their shell.
     */
    public static void updateDialogSize(@NotNull Control control) {
        if (control.isDisposed()) {
            return;
        }
        ScrolledComposite scrolledComposite = getParentOfType(control, ScrolledComposite.class);
        if (scrolledComposite != null) {
            refreshScrolledComposite(scrolledComposite);
        } else {
            Shell shell = control.getShell();
            shell.layout(true, true);
            resizeShell(shell);
        }
    }

    @NotNull
    public static Composite createPlaceholder(@NotNull Composite parent, int columns, int spacing) {
        Composite ph = new Composite(parent, SWT.NONE);
        GridLayout gl = new GridLayout(columns, false);
        gl.verticalSpacing = spacing;
        gl.horizontalSpacing = spacing;
        gl.marginHeight = 0;
        gl.marginWidth = 0;
        ph.setLayout(gl);
        return ph;
    }

    @NotNull
    public static Composite createFormPlaceholder(@NotNull Composite parent, int columns, int hSpan) {
        Composite ph = new Composite(parent, SWT.NONE);
        GridLayout gl = new GridLayout(columns, false);
        gl.marginHeight = 0;
        gl.marginWidth = 0;
        ph.setLayout(gl);
        GridData gd = new GridData(GridData.FILL_HORIZONTAL);
        gd.horizontalSpan = hSpan;
        ph.setLayoutData(gd);
        return ph;
    }

    @NotNull
    public static Label createHorizontalLine(@NotNull Composite parent) {
        return createHorizontalLine(parent, 1, 0);
    }

    @NotNull
    public static Label createHorizontalLine(@NotNull Composite parent, int hSpan, int vIndent) {
        Label horizontalLine = new Label(parent, SWT.SEPARATOR | SWT.HORIZONTAL);
        GridData gd = new GridData(GridData.FILL, GridData.FILL, true, false, 1, 1);
        gd.horizontalSpan = hSpan;
        gd.verticalIndent = vIndent;
        horizontalLine.setLayoutData(gd);
        return horizontalLine;
    }

    @Nullable
    public static String getComboSelection(@NotNull Combo combo) {
        int selectionIndex = combo.getSelectionIndex();
        if (selectionIndex < 0) {
            return null;
        }
        return combo.getItem(selectionIndex);
    }

    public static boolean setComboSelection(@NotNull Combo combo, @Nullable String value) {
        if (value == null) {
            return false;
        }
        int count = combo.getItemCount();
        for (int i = 0; i < count; i++) {
            if (value.equals(combo.getItem(i))) {
                combo.select(i);
                return true;
            }
        }
        return false;
    }

    @NotNull
    public static Combo createEncodingCombo(@NotNull Composite parent, @Nullable String curCharset) {
        Combo encodingCombo = new Combo(parent, SWT.DROP_DOWN);
        encodingCombo.setVisibleItemCount(30);
        SortedMap<String, Charset> charsetMap = Charset.availableCharsets();
        int index = 0;
        int defIndex = -1;
        for (String csName : charsetMap.keySet()) {
            Charset charset = charsetMap.get(csName);
            encodingCombo.add(charset.displayName());
            if (curCharset != null) {
                if (charset.displayName().equalsIgnoreCase(curCharset)) {
                    defIndex = index;
                }
                if (defIndex < 0) {
                    for (String alias : charset.aliases()) {
                        if (alias.equalsIgnoreCase(curCharset)) {
                            defIndex = index;
                            break;
                        }
                    }
                }
            }
            index++;
        }
        if (defIndex >= 0) {
            encodingCombo.select(defIndex);
        } else if (curCharset != null) {
            log.warn("Charset '" + curCharset + "' is not recognized"); //$NON-NLS-1$ //$NON-NLS-2$
        }
        return encodingCombo;
    }

    @NotNull
    public static CustomSashForm createPartDivider(@Nullable IWorkbenchPart workbenchPart, @NotNull Composite parent, int style) {
        return new CustomSashForm(parent, style);
    }

    @NotNull
    public static Button createPushButton(@NotNull Composite parent, @Nullable String label, @Nullable Image image) {
        return createPushButton(parent, label, image, null);
    }

    @NotNull
    public static Button createPushButton(
        @NotNull Composite parent,
        @Nullable String label,
        @Nullable Image image,
        @Nullable SelectionListener selectionListener
    ) {
        Button button = new Button(parent, SWT.PUSH);
        if (label != null) {
            button.setText(label);
        }
        if (image != null) {
            button.setImage(image);
        }
        if (selectionListener != null) {
            button.addSelectionListener(selectionListener);
        }
        return button;
    }

    @NotNull
    public static Button createPushButton(
        @NotNull Composite parent,
        @Nullable String label,
        @Nullable String toolTip,
        @Nullable DBPImage image,
        @Nullable SelectionListener selectionListener
    ) {
        Button button = new Button(parent, SWT.PUSH | SWT.FLAT);
        if (label != null) {
            button.setText(label);
        }
        if (toolTip != null) {
            button.setToolTipText(toolTip);
        }
        if (image != null) {
            button.setImage(DBeaverIcons.getImage(image));
        }
        if (selectionListener != null) {
            button.addSelectionListener(selectionListener);
        }
        return button;
    }

    @NotNull
    public static Button createDialogButton(
        @NotNull Composite parent,
        @Nullable String label,
        @Nullable SelectionListener selectionListener
    ) {
        return createDialogButton(parent, label, null, (DBPImage) null, selectionListener);
    }

    @NotNull
    public static Button createDialogButton(
        @NotNull Composite parent,
        @Nullable String label,
        @Nullable DBPImage icon,
        @Nullable String toolTip,
        @Nullable SelectionListener selectionListener
    ) {
        return createDialogButton(parent, label, toolTip, icon, selectionListener);
    }

    @NotNull
    public static Button createDialogButton(
        @NotNull Composite parent,
        @Nullable String label,
        @Nullable String toolTip,
        @Nullable DBPImage icon,
        @Nullable SelectionListener selectionListener
    ) {
        Button button = new Button(parent, SWT.PUSH);
        if (label != null) {
            button.setText(label);
        }
        button.setFont(JFaceResources.getDialogFont());
        if (icon != null) {
            button.setImage(DBeaverIcons.getImage(icon));
        }
        if (toolTip != null) {
            button.setToolTipText(toolTip);
        }

        button.setLayoutData(getDialogButtonLayoutData(parent, button));

        if (selectionListener != null) {
            button.addSelectionListener(selectionListener);
        }
        return button;
    }

    private static Object getDialogButtonLayoutData(@NotNull Composite parent, @NotNull Button button) {
        int buttonWidth = getDialogButtonWidth(button);
        if (parent.getLayout() instanceof GridLayout) {
            GridData gridData = new GridData(GridData.HORIZONTAL_ALIGN_FILL);
            gridData.widthHint = buttonWidth;
            return gridData;
        } else if (parent.getLayout() instanceof RowLayout) {
            return new RowData(buttonWidth, SWT.DEFAULT);
        } else {
            return null;
        }
    }

    /**
     * Returns the width of the button. The width is calculated based on the button font.
     *
     * @param button the button.
     * @return the width of the button.
     */
    public static int getDialogButtonWidth(@NotNull Button button) {
        GC gc = new GC(button);
        try {
            gc.setFont(JFaceResources.getDialogFont());
            int widthHint = Dialog.convertHorizontalDLUsToPixels(gc.getFontMetrics(), IDialogConstants.BUTTON_WIDTH);
            Point minSize = button.computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
            return Math.max(widthHint, minSize.x);
        } finally {
            gc.dispose();
        }
    }

    @NotNull
    public static Button createRadioButton(
        @NotNull Composite parent,
        @Nullable String label,
        @Nullable Object data,
        @Nullable SelectionListener selectionListener
    ) {
        Button button = new Button(parent, SWT.RADIO);
        button.setText(label);
        if (selectionListener != null) {
            button.addSelectionListener(selectionListener);
        }
        if (data != null) {
            button.setData(data);
        }
        return button;
    }

    public static void setHelp(@Nullable Control control, @NotNull String pluginId, @NotNull String helpContextID) {
        if (control != null && !control.isDisposed()) {
            PlatformUI.getWorkbench().getHelpSystem().setHelp(control, pluginId + "." + helpContextID); //$NON-NLS-1$
        }
    }

    public static void setHelp(@NotNull Control control, @NotNull String helpContextID) {
        setHelp(control, UIActivator.PLUGIN_ID, helpContextID);
    }

    @NotNull
    public static String makeAnchor(@NotNull String text) {
        return "<a>" + text + "</a>"; //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Nullable
    public static <T> T findView(@NotNull IWorkbenchWindow workbenchWindow, @NotNull Class<T> viewClass) {
        IViewReference[] references = workbenchWindow.getActivePage().getViewReferences();
        for (IViewReference ref : references) {
            IViewPart view = ref.getView(false);
            if (view != null && viewClass.isAssignableFrom(view.getClass())) {
                return viewClass.cast(view);
            }
        }
        return null;
    }

    @Nullable
    public static IViewPart findView(@NotNull IWorkbenchWindow workbenchWindow, @NotNull String viewId) {
        IViewReference[] references = workbenchWindow.getActivePage().getViewReferences();
        for (IViewReference ref : references) {
            if (ref.getId().equals(viewId)) {
                return ref.getView(false);
            }
        }
        return null;
    }

    public static void setClipboardContents(@NotNull Display display, @NotNull Transfer transfer, @NotNull Object contents) {
        Clipboard clipboard = new Clipboard(display);
        clipboard.setContents(new Object[] {contents}, new Transfer[] {transfer});
        clipboard.dispose();
    }

    public static void showPreferencesFor(@Nullable Shell shell, Object element, String... defPageID) {
        PreferenceDialog propDialog;
        if (element == null) {
            propDialog = PreferencesUtil.createPreferenceDialogOn(shell, defPageID[0], defPageID, null, PreferencesUtil.OPTION_NONE);
        } else {
            propDialog = PreferencesUtil.createPropertyDialogOn(shell, element, defPageID[0], null, null, PreferencesUtil.OPTION_NONE);
        }
        if (propDialog != null) {
            propDialog.open();
        }
    }

    /**
     * Creates a new link that opens the given preference page either in the current
     * preference container, is present, or in a new modal dialog.
     * If element is specified then open property dialog for this element.
     */
    @NotNull
    public static Link createPreferenceLink(
        @NotNull Composite parent,
        @NotNull String message,
        @NotNull String pageId,
        @Nullable IWorkbenchPreferenceContainer pageContainer,
        @Nullable IAdaptable element
    ) {
        final IPreferenceNode node = findPreferenceNode(pageId);
        final Link link = new Link(parent, SWT.NONE);

        if (node == null) {
            link.setText(NLS.bind(WorkbenchMessages.PreferenceNode_NotFound, pageId));
        } else {
            final boolean canOpenHere = findPreferenceNode(pageContainer, pageId) != null;
            final String label = canOpenHere ? node.getLabelText() : NLS.bind(UIMessages.link_external_label, node.getLabelText());
            link.setText(NLS.bind(message, label));
            link.setToolTipText(canOpenHere ? null : UIMessages.link_external_tip);
            link.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                if (pageContainer != null && canOpenHere) {
                    // Open in the same dialog
                    pageContainer.openPage(pageId, element);
                } else if (element != null) {
                    UIUtils.showPreferencesFor(
                        link.getShell(),
                        element,
                        pageId);
                } else {
                    // Open in a new dialog
                    PreferencesUtil.createPreferenceDialogOn(
                        link.getShell(),
                        pageId,
                        new String[] {pageId},
                        null,
                        PreferencesUtil.OPTION_NONE
                    ).open();
                }
            }));
        }

        return link;
    }

    @Nullable
    private static IPreferenceNode findPreferenceNode(@NotNull String pageId) {
        return findPreferenceNode(PlatformUI.getWorkbench().getPreferenceManager(), pageId);
    }

    @Nullable
    private static IPreferenceNode findPreferenceNode(@Nullable IWorkbenchPreferenceContainer container, @NotNull String pageId) {
        if (container instanceof PreferenceDialog dialog) {
            return findPreferenceNode(dialog.getPreferenceManager(), pageId);
        }
        return null;
    }

    @Nullable
    private static IPreferenceNode findPreferenceNode(@NotNull PreferenceManager preferenceManager, @NotNull String pageId) {
        return preferenceManager.getElements(PreferenceManager.POST_ORDER).stream()
            .filter(next -> next.getId().equals(pageId))
            .findFirst()
            .orElse(null);
    }

    public static void addFocusTracker(IServiceLocator serviceLocator, String controlID, Control control) {
        IFocusService focusService = serviceLocator.getService(IFocusService.class);
        if (focusService == null) {
            focusService = UIUtils.getActiveWorkbenchWindow().getService(IFocusService.class);
        }
        if (focusService != null) {
            IFocusService finalFocusService = focusService;
            finalFocusService.addFocusTracker(control, controlID);

            control.addDisposeListener(e -> {
                // Unregister from focus service
                finalFocusService.removeFocusTracker(control);
            });
        } else {
            log.debug("Focus service not found in " + serviceLocator);
        }
    }

    public static void addDefaultEditActionsSupport(@NotNull IServiceLocator site, @NotNull Control control) {
        UIUtils.addFocusTracker(site, UIUtils.INLINE_WIDGET_EDITOR_ID, control);
    }


    @NotNull
    public static IDialogSettings getDialogSettings(@NotNull String dialogId) {
        IDialogSettings workbenchSettings = UIActivator.getDefault().getDialogSettings();
        return getSettingsSection(workbenchSettings, dialogId);
    }

    @NotNull
    public static IDialogSettings getSettingsSection(@NotNull IDialogSettings parent, @NotNull String sectionId) {
        IDialogSettings section = parent.getSection(sectionId);
        if (section == null) {
            section = parent.addNewSection(sectionId);
        }
        return section;
    }

    @Nullable
    public static IWorkbenchPartSite getWorkbenchPartSite(@NotNull IServiceLocator serviceLocator) {
        IWorkbenchPartSite partSite = serviceLocator.getService(IWorkbenchPartSite.class);
        if (partSite == null) {
            IWorkbenchPart activePart = serviceLocator.getService(IWorkbenchPart.class);
            if (activePart == null) {
                IWorkbenchWindow workbenchWindow = serviceLocator.getService(IWorkbenchWindow.class);
                if (workbenchWindow == null) {
                    workbenchWindow = getActiveWorkbenchWindow();
                }
                if (workbenchWindow != null) {
                    IWorkbenchPage activePage = workbenchWindow.getActivePage();
                    if (activePage != null) {
                        activePart = activePage.getActivePart();
                    }
                }
            }
            if (activePart != null) {
                partSite = activePart.getSite();
            }
        }
        return partSite;
    }

    @Nullable
    public static ISelectionProvider getSelectionProvider(@NotNull IServiceLocator serviceLocator) {
        ISelectionProvider selectionProvider = serviceLocator.getService(ISelectionProvider.class);
        if (selectionProvider != null) {
            return selectionProvider;
        }
        IWorkbenchPartSite partSite = getWorkbenchPartSite(serviceLocator);
        if (partSite == null) {
            IWorkbenchPart activePart = serviceLocator.getService(IWorkbenchPart.class);
            if (activePart == null) {
                IWorkbenchWindow activeWindow = getActiveWorkbenchWindow();
                activePart = activeWindow.getActivePage().getActivePart();
            }
            if (activePart != null) {
                partSite = activePart.getSite();
            }
        }
        if (partSite != null) {
            return partSite.getSelectionProvider();
        } else {
            return null;
        }
    }

    public static void enableWithChildren(@Nullable Control control, boolean enable) {
        if (control == null || control.isDisposed()) {
            return;
        }

        control.setEnabled(enable);
        if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                if (child instanceof Composite) {
                    enableWithChildren(child, enable);
                } else {
                    if (!child.isDisposed()) {
                        child.setEnabled(enable);
                    }
                }
            }
        }
    }

    public static boolean isUIThread() {
        return Display.getCurrent() != null;
    }

    /**
     * Determine whether this control or any of it's child has focus
     *
     * @param control control to check
     * @return true if it has focus
     */
    public static boolean hasFocus(@Nullable Control control) {
        if (control == null || control.isDisposed()) {
            return false;
        }
        Control focusControl = control.getDisplay().getFocusControl();
        if (focusControl == null) {
            return false;
        }
        for (Control fc = focusControl; fc != null; fc = fc.getParent()) {
            if (fc == control) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static CTabItem getTabItem(@NotNull CTabFolder tabFolder, @NotNull Object data) {
        for (CTabItem item : tabFolder.getItems()) {
            if (item.getData() == data) {
                return item;
            }
        }
        return null;
    }

    public static void disposeControlOnItemDispose(@NotNull CTabItem tabItem) {
        tabItem.addDisposeListener(e -> {
            final Control control = tabItem.getControl();
            if (!control.isDisposed()) {
                control.dispose();
            }
        });
    }

    @Nullable
    public static TreeItem getTreeItem(@NotNull Tree tree, @NotNull Object data) {
        for (TreeItem item : tree.getItems()) {
            if (item.getData() == data) {
                return item;
            }
            TreeItem child = getTreeItem(item, data);
            if (child != null) {
                return child;
            }
        }
        return null;
    }

    @Nullable
    private static TreeItem getTreeItem(@NotNull TreeItem parent, @NotNull Object data) {
        for (TreeItem item : parent.getItems()) {
            if (item.getData() == data) {
                return item;
            }
            TreeItem child = getTreeItem(item, data);
            if (child != null) {
                return child;
            }
        }
        return null;
    }

    public static int blend(int v1, int v2, int ratio) {
        return (ratio * v1 + (100 - ratio) * v2) / 100;
    }

    @NotNull
    public static RGB blend(@NotNull RGB c1, @NotNull RGB c2, int ratio) {
        int r = blend(c1.red, c2.red, ratio);
        int g = blend(c1.green, c2.green, ratio);
        int b = blend(c1.blue, c2.blue, ratio);
        return new RGB(r, g, b);
    }

    public static boolean isParent(@NotNull Control parent, @Nullable Control child) {
        for (Control c = child; c != null; c = c.getParent()) {
            if (c == parent) {
                return true;
            }
        }
        return false;
    }

    public static boolean isInDialog() {
        try {
            Shell activeShell = Display.getCurrent().getActiveShell();
            return activeShell != null && isInDialog(activeShell);
        } catch (Exception e) {
            // IF we are in wrong thread
            return false;
        }
    }

    public static boolean isInDialog(@NotNull Control control) {
        return control.getShell().getData() instanceof Dialog;
    }

    public static boolean isShellBlocked(@NotNull Shell shell) {
        for (Shell other : shell.getDisplay().getShells()) {
            if (!other.isVisible() || isParent(other, shell)) {
                continue;
            }
            if ((other.getStyle() & (SWT.APPLICATION_MODAL | SWT.SYSTEM_MODAL)) != 0) {
                return true;
            }
            Composite parent = other.getParent();
            if ((other.getStyle() & SWT.PRIMARY_MODAL) != 0 && parent != null && isParent(parent, shell)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isInWizard(@NotNull Control control) {
        return control.getShell().getData() instanceof IWizardContainer;
    }

    @NotNull
    public static Link createLink(@NotNull Composite parent, @NotNull String text, @NotNull SelectionListener listener) {
        Link link = new Link(parent, SWT.NONE);
        link.setText(text);
        link.addSelectionListener(listener);
        return link;
    }

    @NotNull
    public static Point drawMessageOverControl(@NotNull Control control, @NotNull PaintEvent e, @NotNull String message, int verticalOffset) {
        return drawMessageOverControl(control, e.gc, message, verticalOffset);
    }

    @NotNull
    public static Point drawMessageOverControl(@NotNull Control control, @NotNull GC gc, @NotNull String message, int verticalOffset) {
        Rectangle bounds = getControlPaintBounds(control);
        Point textSize = gc.textExtent(message);

        if (textSize.x > bounds.width) {
            double charsPerLine = (double) bounds.width / gc.getFontMetrics().getAverageCharacterWidth();

            message = StringUtils.wrap(message, (int) charsPerLine);
            textSize = gc.textExtent(message);
        }

        int y = bounds.y + verticalOffset;
        for (String line : message.split("\n")) {
            line = line.trim();
            Point ext = gc.textExtent(line);
            gc.drawText(
                line,
                (bounds.width - ext.x) / 2,
                (bounds.height - textSize.y) / 2 + y
            );
            y += ext.y;
        }

        return textSize;
    }

    @NotNull
    private static Rectangle getControlPaintBounds(@NotNull Control control) {
        Rectangle bounds;
        if (control instanceof Scrollable scrollable) {
            bounds = scrollable.getClientArea();
        } else {
            bounds = control.getBounds();
        }
        if (control instanceof Tree tree) {
            int height = tree.getHeaderHeight();
            bounds.y += height;
            bounds.height -= height;
        } else if (control instanceof Table table) {
            int height = table.getHeaderHeight();
            bounds.y += height;
            bounds.height -= height;
        }
        return bounds;
    }

    @NotNull
    public static SharedTextColors getSharedTextColors() {
        return SHARED_TEXT_COLORS;
    }

    @NotNull
    public static SharedFonts getSharedFonts() {
        return SHARED_FONTS;
    }

    public static void run(
        @NotNull IRunnableContext runnableContext,
        boolean fork,
        boolean cancelable,
        @NotNull DBRRunnableWithProgress runnableWithProgress
    )
    throws InvocationTargetException, InterruptedException {
        runnableContext.run(fork, cancelable,
            monitor -> runnableWithProgress.run(RuntimeUtils.makeMonitor(monitor))
        );
    }

    @NotNull
    public static AbstractUIJob runUIJob(@NotNull String jobName, @NotNull DBRRunnableWithProgress runnableWithProgress) {
        return runUIJob(jobName, 0, runnableWithProgress);
    }

    @NotNull
    public static AbstractUIJob runUIJob(@NotNull String jobName, int timeout, @NotNull DBRRunnableWithProgress runnableWithProgress) {
        AbstractUIJob job = new AbstractUIJob(jobName) {
            @NotNull
            @Override
            public IStatus runInUIThread(@NotNull DBRProgressMonitor monitor) {
                try {
                    runnableWithProgress.run(monitor);
                } catch (InvocationTargetException e) {
                    return GeneralUtils.makeExceptionStatus(e);
                } catch (InterruptedException e) {
                    return Status.CANCEL_STATUS;
                }
                return Status.OK_STATUS;
            }
        };
        job.setSystem(true);
        job.schedule(timeout);
        return job;
    }

    @Nullable
    public static IWorkbenchWindow findActiveWorkbenchWindow() {
        IWorkbench workbench = PlatformUI.getWorkbench();
        IWorkbenchWindow window = workbench.getActiveWorkbenchWindow();
        if (window != null) {
            return window;
        }
        IWorkbenchWindow[] windows = workbench.getWorkbenchWindows();
        if (windows.length > 0) {
            return windows[0];
        }
        return null;
    }

    @NotNull
    public static IWorkbenchWindow getActiveWorkbenchWindow() {
        IWorkbenchWindow workbenchWindow = findActiveWorkbenchWindow();
        if (workbenchWindow == null) {
            throw new IllegalStateException("No workbench window");
        }
        return workbenchWindow;
    }

    /**
     * Returns {@link IWorkbenchWindow} that contains the given control.
     *
     * @param control the SWT control (must not be null)
     * @return the corresponding {@link IWorkbenchWindow}, or {@code null} if none found
     */
    @Nullable
    public static IWorkbenchWindow findWorkbenchWindow(@NotNull Control control) {
        Shell shell = control.getShell();
        return Arrays.stream(PlatformUI.getWorkbench().getWorkbenchWindows())
            .filter(w -> w.getShell() == shell)
            .findFirst()
            .orElse(null);
    }

    @Nullable
    public static Shell getActiveWorkbenchShell() {
        if (PlatformUI.isWorkbenchRunning()) {
            IWorkbench workbench = PlatformUI.getWorkbench();
            IWorkbenchWindow window = workbench.getActiveWorkbenchWindow();
            if (window != null) {
                Shell shell = window.getShell();
                if (shell != null && shell.isVisible()) {
                    return shell;
                }
            }
        }
        return getActiveShell();
    }

    public static DBRRunnableContext getDefaultRunnableContext() {
        IWorkbench workbench = PlatformUI.getWorkbench();
        if (workbench != null && workbench.getActiveWorkbenchWindow() != null) {
            return new RunnableContextDelegate(workbench.getActiveWorkbenchWindow());
        } else {
            return (fork, cancelable, runnable) -> runnable.run(new VoidProgressMonitor());
        }
    }

    public static DBRRunnableContext getDialogRunnableContext() {
        return (fork, cancelable, runnable) -> runInProgressDialog(runnable);
    }

    /**
     * Runs task in Eclipse progress service.
     * NOTE: this call can't be canceled if it will block in IO
     */
    public static void runInProgressService(
        @NotNull DBRRunnableWithProgress runnable
    ) throws InvocationTargetException, InterruptedException {
        getDefaultRunnableContext().run(true, true, runnable);
    }

    @Nullable
    public static <T> T runWithMonitor(@NotNull DBRRunnableWithReturn<T> runnable) throws DBException {
        Object[] result = new Object[1];
        try {
            getDefaultRunnableContext().run(true, true, monitor -> {
                try {
                    result[0] = runnable.runTask(monitor);
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            if (e.getTargetException() instanceof DBException dbe) {
                throw dbe;
            } else {
                throw new DBException("Internal error", e.getTargetException());
            }
        } catch (Throwable e) {
            log.error(e);
        }
        return (T) result[0];
    }

    public static <T> T runWithDialog(@NotNull DBRRunnableWithReturn<T> runnable) throws DBException {
        IWorkbench workbench = PlatformUI.getWorkbench();
        IWorkbenchWindow workbenchWindow = workbench.getActiveWorkbenchWindow();
        if (workbenchWindow != null) {
            ProgressMonitorDialog dialog = new ProgressMonitorDialog(workbench.getActiveWorkbenchWindow().getShell());
            Object[] result = new Object[1];
            try {
                dialog.run(true, true, monitor -> {
                    try {
                        result[0] = runnable.runTask(RuntimeUtils.makeMonitor(monitor));
                    } catch (DBException e) {
                        throw new InvocationTargetException(e);
                    }
                });
            } catch (InvocationTargetException e) {
                if (e.getTargetException() instanceof DBException dbe) {
                    throw dbe;
                } else {
                    throw new DBException("Internal error", e.getTargetException());
                }
            } catch (Throwable e) {
                log.error(e);
            }
            return (T) result[0];
        } else {
            return runWithMonitor(runnable);
        }
    }

    /**
     * Runs task in Eclipse progress dialog.
     * NOTE: this call can't be canceled if it will block in IO
     */
    public static void runInProgressDialog(@NotNull DBRRunnableWithProgress runnable) throws InvocationTargetException {
        try {
            IRunnableContext runnableContext;
            IWorkbench workbench = PlatformUI.getWorkbench();
            IWorkbenchWindow workbenchWindow = workbench.getActiveWorkbenchWindow();
            if (workbenchWindow != null) {
                runnableContext = new ProgressMonitorDialog(workbench.getActiveWorkbenchWindow().getShell());
            } else {
                runnableContext = workbench.getProgressService();
            }
            runnableContext.run(true, true, monitor -> runnable.run(RuntimeUtils.makeMonitor(monitor)));
        } catch (InterruptedException e) {
            // do nothing
        }
    }

    public static void runInUI(@NotNull IRunnableContext context, @NotNull DBRRunnableWithProgress runnable) {
        try {
            PlatformUI.getWorkbench().getProgressService().runInUI(context,
                monitor -> runnable.run(RuntimeUtils.makeMonitor(monitor)), ResourcesPlugin.getWorkspace().getRoot()
            );
        } catch (InvocationTargetException e) {
            DBWorkbench.getPlatformUI().showError(null, null, e.getTargetException());
        } catch (InterruptedException e) {
            // do nothing
        }
    }

    public static void runInUI(@NotNull DBRRunnableWithProgress runnable) {
        IWorkbench workbench = PlatformUI.getWorkbench();
        IWorkbenchWindow window = workbench.getActiveWorkbenchWindow();
        IRunnableContext context = window != null ? window : DummyRunnableContext.INSTANCE;
        runInUI(context, runnable);
    }

    @NotNull
    public static Display getDisplay() {
        try {
            return PlatformUI.getWorkbench().getDisplay();
        } catch (Exception e) {
            return Display.getDefault();
        }
    }

    public static void timerExec(int milliseconds, @NotNull Runnable runnable) {
        try {
            Display display = getDisplay();
            if (!display.isDisposed()) {
                display.timerExec(milliseconds, runnable);
            }
        } catch (Exception e) {
            log.debug(e);
        }
    }

    public static void asyncExec(@NotNull Runnable runnable) {
        try {
            Display display = getDisplay();
            if (!display.isDisposed()) {
                display.asyncExec(runnable);
            }
        } catch (Exception e) {
            log.debug(e);
        }
    }

    public static void runInUIThread(@NotNull Runnable runnable) {
        if (isUIThread()) {
            runnable.run();
        } else {
            asyncExec(runnable);
        }
    }

    public static void syncExec(@NotNull Runnable runnable) {
        try {
            Display display = getDisplay();
            if (!display.isDisposed()) {
                display.syncExec(runnable);
            }
        } catch (Exception e) {
            log.debug(e);
        }
    }

    public static <T> T syncExec(@NotNull RunnableWithResult<T> runnable) {
        try {
            getDisplay().syncExec(runnable);
            return runnable.getResult();
        } catch (Exception e) {
            log.debug(e);
            return null;
        }
    }

    @Nullable
    public static Color getSharedColor(@Nullable String rgbString) {
        if (CommonUtils.isEmpty(rgbString)) {
            return null;
        }
        return SHARED_TEXT_COLORS.getColor(rgbString);
    }

    @Nullable
    public static Color getSharedColor(@Nullable RGB rgb) {
        if (rgb == null) {
            return null;
        }
        return SHARED_TEXT_COLORS.getColor(rgb);
    }

    @Nullable
    public static Color getConnectionColor(@NotNull DBPConnectionConfiguration connectionInfo) {
        String rgbString = connectionInfo.getConnectionColor();
        if (CommonUtils.isEmpty(rgbString)) {
            rgbString = UIStyles.isDarkTheme() ?
                connectionInfo.getConnectionType().getColorDark() :
                connectionInfo.getConnectionType().getColorLight();
        }
        return getConnectionColorByRGB(rgbString);
    }

    @Nullable
    public static Color getConnectionTypeColor(@NotNull DBPConnectionType connectionType) {
        // If it is dark theme then alternative color would be default one
        String rgbString = UIStyles.isDarkTheme() ?
            connectionType.getColorDark() :
            connectionType.getColorLight();
        return getConnectionColorByRGB(rgbString);
    }

    @Nullable
    public static Color getConnectionColorByRGB(@Nullable String rgbStringOrId) {
        if (CommonUtils.isEmpty(rgbStringOrId)) {
            return null;
        }
        Color connectionColor;
        if (Character.isAlphabetic(rgbStringOrId.charAt(0))) {
            // Some color constant
            RGB rgb = getCurrentTheme().getColorRegistry().getRGB(rgbStringOrId);
            connectionColor = getSharedColor(rgb);
        } else {
            connectionColor = SHARED_TEXT_COLORS.getColor(rgbStringOrId);
        }
        if (connectionColor != null &&
            connectionColor.getRed() == 255 &&
            connectionColor.getGreen() == 255 &&
            connectionColor.getBlue() == 255
        ) {
            // For white color return just null to avoid explicit color set.
            // It is important for dark themes
            connectionColor = null;
        }
        return connectionColor;
    }

    /**
     * Create centralized shell from default display
     */
    @NotNull
    public static Shell createCenteredShell(@NotNull Shell parent) {
        final Rectangle bounds = parent.getBounds();
        final int x = bounds.x + bounds.width / 2 - 120;
        final int y = bounds.y + bounds.height / 2 - 170;
        final Shell shell = new Shell(parent);
        shell.setLocation(x, y);
        return shell;
    }

    public static void centerShell(@Nullable Shell parent, @Nullable Shell shell) {
        if (parent == null || shell == null) {
            return;
        }
        Point size = shell.computeSize(SWT.DEFAULT, SWT.DEFAULT);
        final Rectangle parentBounds = parent.getBounds();
        final int x = parentBounds.x + (parentBounds.width - size.x) / 2;
        final int y = parentBounds.y + (parentBounds.height - size.y) / 2;

        shell.setLocation(x, y);
    }

    @Nullable
    public static Image getShardImage(@NotNull String id) {
        return PlatformUI.getWorkbench().getSharedImages().getImage(id);
    }

    @NotNull
    public static ImageDescriptor getShardImageDescriptor(String id) {
        return PlatformUI.getWorkbench().getSharedImages().getImageDescriptor(id);
    }

    public static void addVariablesToControl(@NotNull Control controlForTip, @NotNull String[] variables, @NotNull String toolTipPattern) {
        StringContentProposalProvider proposalProvider = new StringContentProposalProvider(Arrays
            .stream(variables)
            .map(GeneralUtils::variablePattern)
            .toArray(String[]::new));

        UIUtils.setContentProposalToolTip(controlForTip, toolTipPattern, variables);

        ContentAssistUtils.installContentProposal(controlForTip, new SmartTextContentAdapter(), proposalProvider);
    }

    public static void setContentProposalToolTip(@NotNull Control control, @NotNull String toolTip, String... variables) {
        control.setToolTipText(getSupportedVariablesTip(toolTip, variables));
    }

    @NotNull
    public static String getSupportedVariablesTip(@Nullable String toolTip, @NotNull String... variables) {
        StringBuilder varsTip = new StringBuilder();
        if (CommonUtils.isNotEmpty(toolTip)) {
            varsTip.append(toolTip).append(". ");
        }
        varsTip.append(UIMessages.pref_page_connections_tool_tip_text_allowed_variables).append(":\n");
        for (int i = 0; i < variables.length; i++) {
            String var = variables[i];
            if (i > 0) {
                varsTip.append(",\n");
            }
            varsTip.append("  ").append(GeneralUtils.variablePattern(var));
        }
        varsTip.append("."); //$NON-NLS-1$
        return varsTip.toString();
    }

    @NotNull
    public static String getSupportedVariablesTip(@NotNull String... variables) {
        return getSupportedVariablesTip(null, variables);
    }

    public static void resizeShell(@NotNull Shell shell) {
        final Point compSize = shell.computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
        resizeShell(shell, compSize);
    }

    public static void resizeShell(@NotNull Shell shell, @NotNull Point compSize) {
        final Rectangle displayArea = shell.getDisplay().getClientArea();
        final Point shellLocation = shell.getLocation();
        final Point shellSize = shell.getSize();
        boolean needsLayout = false;

        if (shellSize.x < compSize.x || shellSize.y < compSize.y) {
            shellSize.x = Math.max(shellSize.x, compSize.x);
            shellSize.y = Math.max(shellSize.y, compSize.y);
            shell.setSize(shellSize);
            needsLayout = true;
        }

        if (shellLocation.x + shellSize.x > displayArea.width || shellLocation.y + shellSize.y > displayArea.height) {
            shellLocation.x = CommonUtils.clamp(displayArea.width - shellSize.x, 0, shellLocation.x);
            shellLocation.y = CommonUtils.clamp(displayArea.height - shellSize.y, 0, shellLocation.y);
            shell.setLocation(shellLocation.x, shellLocation.y);
            needsLayout = true;
        }

        if (needsLayout) {
            shell.layout(true, true);
        }
    }

    public static void waitJobCompletion(@NotNull AbstractJob job) {
        waitJobCompletion(job, null);
    }

    public static void waitJobCompletion(@NotNull AbstractJob job, @Nullable IProgressMonitor monitor) {
        // Wait until job finished
        Display display = Display.getCurrent();
        while (!job.isFinished() && !DBWorkbench.getPlatform().isShuttingDown()) {
            if (monitor != null && monitor.isCanceled()) {
                job.cancel();
            }
            if (!display.readAndDispatch()) {
                display.sleep();
            }
        }
        display.update();
    }

    public static void fixReadonlyTextBackground(Text textField) {
        // There is still no good workaround: https://bugs.eclipse.org/bugs/show_bug.cgi?id=340889
        if (false) {
            if (RuntimeUtils.isWindows()) {
                // On Windows everything is fine
                return;
            }
            if ((textField.getStyle() & SWT.READ_ONLY) == SWT.READ_ONLY) {
                textField.setBackground(textField.getDisplay().getSystemColor(SWT.COLOR_WIDGET_HIGHLIGHT_SHADOW));
            } else {
                textField.setBackground(null);
            }
        }
    }

    @NotNull
    public static ColorRegistry getColorRegistry() {
        return getCurrentTheme().getColorRegistry();
    }

    @NotNull
    public static ITheme getCurrentTheme() {
        return WorkbenchThemeManager.getInstance().getCurrentTheme();
    }

    public static Control createEmptyLabel(Composite parent, int horizontalSpan, int verticalSpan) {
        Label emptyLabel = new Label(parent, SWT.NONE);
        GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_END);
        gd.horizontalSpan = horizontalSpan;
        gd.verticalSpan = verticalSpan;
        gd.widthHint = 0;
        emptyLabel.setLayoutData(gd);
        return emptyLabel;
    }

    public static void disposeChildControls(Composite composite) {
        for (Control child : composite.getChildren()) {
            child.dispose();
        }
    }

    //////////////////////////////////////////
    // From E4 sources

    /**
     * Returns the grey value in which the given color would be drawn in grey-scale.
     */
    public static double greyLevel(@NotNull RGB rgb) {
        if (rgb.red == rgb.green && rgb.green == rgb.blue) {
            return rgb.red;
        }
        return (0.299 * rgb.red + 0.587 * rgb.green + 0.114 * rgb.blue + 0.5);
    }

    /**
     * Returns whether the given color is dark or light depending on the colors grey-scale level.
     */
    public static boolean isDark(@NotNull RGB rgb) {
        return greyLevel(rgb) < 128;
    }

    public static void openWebBrowser(@NotNull String url) {
        url = url.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("ftp://")) {
            url = "http://" + url;
        }
        ShellUtils.launchProgram(url);
    }

    public static <T extends Control> void addEmptyTextHint(@NotNull T control, @NotNull DBRValueProvider<String, T> tipProvider) {
        control.addPaintListener(e -> {
            String tip = tipProvider.getValue(control);
            if (tip != null && isEmptyTextControl(control) && !control.isFocusControl()) {
                final GC gc = e.gc;
                final Point textSize = gc.textExtent(tip);
                final Point controlSize = control.getSize();
                int baseline = (controlSize.y - control.getBorderWidth() * 2 - textSize.y) / 2;

                gc.setForeground(getDisplay().getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW));
                gc.setFont(control.getFont());
                gc.drawText(tip, baseline, baseline, true);
                gc.setFont(null);
            }
        });
    }

    private static boolean isEmptyTextControl(@NotNull Control control) {
        return (control instanceof Text text && text.getCharCount() == 0) ||
            (control instanceof StyledText styledText && styledText.getCharCount() == 0) ||
            (control instanceof Combo combo && combo.getText().isEmpty());
    }

    public static void expandAll(@NotNull AbstractTreeViewer treeViewer) {
        Control control = treeViewer.getControl();
        control.setRedraw(false);
        try {
            // Do not use expandAll(true) as it is not supported by Eclipse versions before 2019
            treeViewer.expandAll();
        } finally {
            control.setRedraw(true);
        }
    }

    public static Font getMonospaceFont() {
        return BaseThemeSettings.instance.monospaceFont;
    }

    public static <T extends Control> T getParentOfType(@NotNull Control control, @NotNull Class<T> parentType) {
        while (control != null) {
            if (parentType.isInstance(control)) {
                return parentType.cast(control);
            }
            control = control.getParent();
        }
        return null;
    }

    public static <T extends Control> T getChildOfType(@NotNull Composite parent, @NotNull Class<T> childType) {
        for (Control child : parent.getChildren()) {
            if (childType.isInstance(child)) {
                return childType.cast(child);
            } else if (child instanceof Composite c) {
                T subChild = getChildOfType(c, childType);
                if (subChild != null) {
                    return subChild;
                }
            }
        }
        return null;
    }

    public static <T extends Control> T getChildOfTypeDeep(@NotNull Composite parent, @NotNull Class<T> childType) {
        for (Control child : parent.getChildren()) {
            if (childType.isInstance(child)) {
                return childType.cast(child);
            } else if (child instanceof Composite c) {
                T subChild = getChildOfType(c, childType);
                if (subChild != null) {
                    return subChild;
                }
            }
        }
        return null;
    }

    @NotNull
    public static Object normalizePropertyValue(@NotNull Object text) {
        if (text instanceof String) {
            return CommonUtils.toString(text).trim();
        }
        return text;
    }

    public static void setControlVisible(@NotNull Control control, boolean visible) {
        control.setVisible(visible);
        if (control.getLayoutData() instanceof GridData gd) {
            gd.exclude = !visible;
        }
    }

    public static void drawTextWithBackground(@NotNull GC gc, @NotNull String text, int x, int y) {
        Point size = gc.textExtent(text);
        int centerX = x - size.x / 2;
        int centerY = y - size.y;

        gc.setForeground(UIStyles.getDefaultTextForeground());
        gc.setBackground(UIStyles.getDefaultTextBackground());

        gc.fillRectangle(centerX - 2, centerY - 2, size.x + 4, size.y + 4);
        gc.drawText(text, centerX, centerY, true);
    }

    /**
     * Word-wraps {@code text} so that no line exceeds {@code maxWidth} pixels when measured with
     * {@code gc}. Existing newlines are preserved; words longer than the line are left intact.
     * Returns the text unchanged when {@code maxWidth} is not positive.
     */
    @NotNull
    public static String wrapText(@NotNull GC gc, @NotNull String text, int maxWidth) {
        if (maxWidth <= 0) {
            return text;
        }
        StringBuilder result = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            if (result.length() > 0) {
                result.append('\n');
            }
            StringBuilder current = new StringBuilder();
            for (String word : line.split(" ")) {
                if (current.length() == 0) {
                    current.append(word);
                } else if (gc.textExtent(current + " " + word).x <= maxWidth) {
                    current.append(' ').append(word);
                } else {
                    result.append(current).append('\n');
                    current.setLength(0);
                    current.append(word);
                }
            }
            result.append(current);
        }
        return result.toString();
    }

    /**
     * Installs a placeholder hint on a multi-line {@link Text} control. Unlike {@link Text#setMessage},
     * which is not rendered for {@link SWT#MULTI} fields on any platform, this paints the hint manually
     * while the control is empty and word-wraps it to the control's current width.
     */
    public static void installMultiLineTextHint(@NotNull Text text, @NotNull String hintText) {
        final int hintMargin = 3;
        // Repaint so stale hint pixels are cleared once text is entered (and re-painted when emptied).
        text.addModifyListener(e -> text.redraw());
        text.addPaintListener(e -> {
            if (text.getCharCount() > 0) {
                return;
            }
            e.gc.setForeground(text.getDisplay().getSystemColor(SWT.COLOR_WIDGET_DISABLED_FOREGROUND));
            int wrapWidth = text.getClientArea().width - hintMargin * 2;
            String wrapped = wrapText(e.gc, hintText, wrapWidth);
            e.gc.drawText(wrapped, hintMargin, 0, SWT.DRAW_TRANSPARENT | SWT.DRAW_DELIMITER);
        });
    }

    public static void installMacOSFocusLostSubstitution(@NotNull Widget widget, @NotNull Runnable onFocusLost) {
        if (!RuntimeUtils.isMacOS()) {
            return;
        }
        if (widget instanceof Combo || widget instanceof CCombo) {
            widget.addListener(SWT.Selection, event -> onFocusLost.run());
        } else {
            widget.addDisposeListener(e -> onFocusLost.run());
        }
    }

    @Nullable
    public static Text recreateTextControl(@Nullable Text original, int style) {
        if (original == null || original.getStyle() == style) {
            return original;
        }

        final Composite parent = original.getParent();
        final Control[] tabList = parent.getTabList();

        final Text text = new Text(parent, style);
        text.setFont(original.getFont());
        text.setText(original.getText());
        text.setLayoutData(original.getLayoutData());
        text.moveAbove(original);

        copyListeners(original, text, SWT.DefaultSelection);
        copyListeners(original, text, SWT.Modify);
        copyListeners(original, text, SWT.Verify);

        original.dispose();

        for (int i = 0; i < tabList.length; i++) {
            if (tabList[i] == original) {
                tabList[i] = text;
            }
        }

        parent.setTabList(tabList);
        parent.layout(true, true);

        return text;
    }

    private static void copyListeners(@NotNull Widget source, @NotNull Widget target, int eventType) {
        for (Listener listener : source.getListeners(eventType)) {
            target.addListener(eventType, listener);
        }
    }

    public static void applyDialogFont(@Nullable Control control) {
        if (control == null || control.isDisposed()) {
            return;
        }
        Dialog.applyDialogFont(control);
        applyDialogFontToTextControls(control);
    }

    private static void applyDialogFontToTextControls(@NotNull Control control) {
        if (control instanceof Text) {
            // JFace caches defaults by widget class, but Text defaults can differ by style (e.g. on Cocoa).
            Font originalFont = control.getFont();
            control.setFont(null);
            boolean defaultFont = Arrays.equals(originalFont.getFontData(), control.getFont().getFontData());
            control.setFont(defaultFont ? JFaceResources.getDialogFont() : originalFont);
        } else if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                applyDialogFontToTextControls(child);
            }
        }
    }

    public static void installAndUpdateMainFont(@NotNull Control control) {
        applyMainFont(control);
        BaseThemeSettings.instance.addPropertyListener(
            UIFonts.DBeaver.MAIN_FONT,
            s -> applyMainFont(control),
            control
        );
    }

    public static void applyMainFont(@Nullable Control control) {
        applyFont(control, BaseThemeSettings.instance.baseFont);
    }

    public static void applyMonospaceFont(@Nullable Control control) {
        applyFont(control, BaseThemeSettings.instance.monospaceFont);
    }

    public static void applyFont(@Nullable Control control, @NotNull Font font) {
        if (control == null || control.isDisposed()) {
            return;
        }
        control.setFont(font);

        if (control instanceof Composite composite) {
            for (Control element : composite.getChildren()) {
                applyFont(element, font);
            }
            composite.layout(true);
        }
    }

    @Nullable
    public static ToolItem findToolItemByCommandId(@NotNull ToolBarManager toolbarManager, @NotNull String commandId) {
        ToolBar toolBar = toolbarManager.getControl();
        if (toolBar == null || toolBar.isDisposed()) {
            return null;
        }
        for (ToolItem item : toolBar.getItems()) {
            Object data = item.getData();
            if (data instanceof CommandContributionItem cci) {
                ParameterizedCommand cmd = cci.getCommand();
                if (cmd != null && commandId.equals(cmd.getId())) {
                    return item;
                }
            } else if (data instanceof HandledContributionItem hci) {
                MHandledItem model = hci.getModel();
                if (model != null) {
                    ParameterizedCommand cmd = model.getWbCommand();
                    if (cmd != null && commandId.equals(cmd.getId())) {
                        return item;
                    }
                }
            }
        }
        return null;
    }

    public static void populateToolItemCommandIds(ToolBarManager toolbarManager) {
        // used for accessibility automation, see qa-auto-dbeaver
        ToolBar toolBar = toolbarManager.getControl();
        if (toolBar == null || toolBar.isDisposed()) {
            return;
        }
        for (ToolItem item : toolBar.getItems()) {
            Object data = item.getData();
            if (data instanceof CommandContributionItem cci) {
                ParameterizedCommand cmd = cci.getCommand();
                if (cmd != null) {
                    item.setData("commandId", cmd.getId());
                }
            } else if (data instanceof HandledContributionItem hci) {
                MHandledItem model = hci.getModel();
                if (model != null) {
                    ParameterizedCommand cmd = model.getWbCommand();
                    if (cmd != null) {
                        item.setData("commandId", cmd.getId());
                    }
                }
            }
        }
    }

    public static void enableDoubleBuffering(@NotNull Control control) {
        if ((control.getStyle() & SWT.DOUBLE_BUFFERED) != 0) {
            // Already enabled - no op
            return;
        }
        try {
            final Field styleField = Widget.class.getDeclaredField("style");
            if (!styleField.canAccess(control)) {
                styleField.setAccessible(true);
            }
            styleField.set(control, styleField.getInt(control) | SWT.DOUBLE_BUFFERED);
        } catch (Exception e) {
            log.error("Unable to enable double buffering", e.getCause());
        }
    }

    public static String getCatalogSchemaTerms(@Nullable DBPDataSourceContainer dataSourceContainer, boolean checkChangePossibility) {
        DBPDataSource dataSource = dataSourceContainer == null ? null : dataSourceContainer.getDataSource();
        if (dataSource != null) {
            DBPDataSourceInfo dataSourceInfo = dataSource.getInfo();
            boolean showCatalog = true;
            boolean showSchema = true;
            if (checkChangePossibility) {
                DBCExecutionContext defaultContext = DBUtils.getDefaultContext(dataSource, false);
                if (defaultContext != null) {
                    DBCExecutionContextDefaults<?, ?> contextDefaults = defaultContext.getContextDefaults();
                    if (contextDefaults != null) {
                        showCatalog = contextDefaults.getDefaultCatalog() != null || contextDefaults.supportsCatalogChange();
                        showSchema = contextDefaults.getDefaultSchema() != null || contextDefaults.supportsSchemaChange();
                    }
                }
            }

            String catalogTerm = showCatalog ? dataSourceInfo.getCatalogTerm() : null;
            String schemaTerm = showSchema ? dataSourceInfo.getSchemaTerm() : null;
            if (CommonUtils.isEmpty(catalogTerm)) {
                if (!CommonUtils.isEmpty(schemaTerm)) {
                    return schemaTerm;
                }
            } else if (CommonUtils.isEmpty(schemaTerm)) {
                return catalogTerm;
            } else {
                return catalogTerm + "/" + schemaTerm;
            }
        }
        return UIMessages.label_catalog_schema;
    }

    /**
     * Disables redraw for the control and returns a closeable object that will enable redraw when closed.
     * <p>
     * Example:
     * <pre>{@code
     *     try (DBPCloseableObject ignored = UIUtils.disableRedraw(control)) {
     *         // do something
     *     }
     * }</pre>
     *
     * @param control control to disable redraw
     * @return closeable object that will enable redraw when closed
     */
    @NotNull
    public static DBPCloseableNE disableRedraw(@NotNull Control control) {
        control.setRedraw(false);
        return () -> control.setRedraw(true);
    }

    /**
     * Checks if the window that is instance of the given class is visible in the current display.
     *
     * @param display the current display
     * @param clazz   the class of the window to check
     * @return {@code true} if a window of the given class is visible
     */
    public static boolean isWindowVisible(@NotNull Display display, @NotNull Class<? extends Window> clazz) {
        return Arrays.stream(display.getShells())
            .map(Widget::getData)
            .anyMatch(data -> data != null && clazz.isAssignableFrom(data.getClass()));
    }

    /**
     * Creates an {@link ExpandableCompositeEx} with the supplied control and expansion styles.
     *
     * @param parent         the parent
     * @param style          the control style (as expected by SWT subclass)
     * @param expansionStyle the style of the expansion widget (see {@link ExpandableComposite})
     */
    @NotNull
    public static ExpandableCompositeEx createExpandableComposite(
        @NotNull Composite parent,
        int style,
        int expansionStyle
    ) {
        return new ExpandableCompositeEx(parent, style, expansionStyle);
    }

    /**
     * Creates an expandable composite with a separator beside its heading.
     */
    @NotNull
    public static ExpandableCompositeEx createExpandableCompositeWithSeparator(
        @NotNull Composite parent,
        int style,
        int expansionStyle
    ) {
        return createExpandableComposite(parent, style | SWT.SEPARATOR, expansionStyle);
    }

    /**
     * Sets width hint for a control with GridData.
     * Creates new GridData with FILL_HORIZONTAL if not exists.
     *
     * @param widget Control to set width hint for
     * @param widthHint Desired width in pixels
     */
    public static void setWidgetWidthHint(@NotNull Control widget, int widthHint) {
        if (widget.isDisposed()) {
            return;
        }

        Composite parent = widget.getParent();
        if (parent == null || !(parent.getLayout() instanceof GridLayout)) {
            return;
        }

        Object layoutData = widget.getLayoutData();
        GridData gd;

        if (layoutData instanceof GridData gridData) {
            gd = gridData;
        } else {
            gd = new GridData(GridData.FILL_HORIZONTAL);
            widget.setLayoutData(gd);
        }

        gd.widthHint = widthHint;
    }

    public static void setDefaultTextControlWidthHint(@NotNull Control widget) {
        setWidgetWidthHint(widget, 150);
    }

}
