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
package org.jkiss.dbeaver.ui.controls.resultset.panel.aggregate;

import org.eclipse.jface.action.*;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.ISelectionChangedListener;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.*;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.DBValueFormatting;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDDataFormatter;
import org.jkiss.dbeaver.model.data.DBDDataFormatterProfile;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.data.aggregate.IAggregateFunction;
import org.jkiss.dbeaver.model.impl.SimpleTypedObject;
import org.jkiss.dbeaver.model.impl.data.formatters.DefaultDataFormatter;
import org.jkiss.dbeaver.registry.formatter.DataFormatterRegistry;
import org.jkiss.dbeaver.registry.functions.AggregateFunctionDescriptor;
import org.jkiss.dbeaver.registry.functions.FunctionsRegistry;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.controls.ToolbarSeparatorContribution;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.controls.resultset.panel.ResultSetPanelBase;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.math.BigDecimal;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

/**
 * RSV value view panel
 */
public class AggregateColumnsPanel extends ResultSetPanelBase {

    private static final int MAX_PLAIN_DECIMAL_LENGTH = 10_000;

    private static final Log log = Log.getLog(AggregateColumnsPanel.class);

    public static final String PANEL_ID = "column-aggregate";

    public static final String SETTINGS_SECTION_AGGREGATE = "panel-" + PANEL_ID;
    public static final String PARAM_GROUP_BY_COLUMNS = "groupByColumns";
    public static final String PARAM_GROUP_AS_STRINGS = "groupAsStrings";

    private IResultSetPresentation presentation;
    private Tree aggregateTable;

    private boolean groupByColumns;
    private boolean aggregateAsStrings;
    //private boolean runServerQueries;

    private IDialogSettings panelSettings;

    private final List<AggregateFunctionDescriptor> enabledFunctions = new ArrayList<>();
    private boolean featureTracked;

    public AggregateColumnsPanel() {
    }

    @Override
    public Control createContents(final IResultSetPresentation presentation, Composite parent) {
        this.presentation = presentation;
        this.panelSettings = ResultSetUtils.getViewerSettings(SETTINGS_SECTION_AGGREGATE);

        loadSettings();

        this.aggregateTable = new Tree(parent, SWT.SINGLE | SWT.FULL_SELECTION);
        this.aggregateTable.setHeaderVisible(true);
        this.aggregateTable.setLinesVisible(true);
        new TreeColumn(this.aggregateTable, SWT.LEFT).setText(ResultSetMessages.aggregate_columns_function_text);
        new TreeColumn(this.aggregateTable, SWT.LEFT).setText(ResultSetMessages.aggregate_columns_value_text);

        if (this.presentation instanceof ISelectionProvider selectionProvider) {
            ISelectionChangedListener listener = event -> {
                if (presentation.getController().getVisiblePanel() == AggregateColumnsPanel.this) {
                    refresh(false);
                }
            };
            selectionProvider.addSelectionChangedListener(listener);
            aggregateTable.addDisposeListener(e -> selectionProvider.removeSelectionChangedListener(listener));
        }

        MenuManager menuMgr = new MenuManager();
        menuMgr.addMenuListener(manager -> {
            manager.add(new CopyAction());
            manager.add(new CopyAllAction());
            manager.add(new Separator());
            fillToolBar(manager);
        });

        menuMgr.setRemoveAllWhenShown(true);
        this.aggregateTable.setMenu(menuMgr.createContextMenu(this.aggregateTable));
        this.aggregateTable.addDisposeListener(e -> menuMgr.dispose());

        aggregateTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e ->
            presentation.getController().updatePanelActions()));

        return this.aggregateTable;
    }

    @Override
    public boolean isDirty() {
        return false;
    }

    private void loadSettings() {
        aggregateAsStrings = panelSettings.getBoolean(PARAM_GROUP_AS_STRINGS);
        groupByColumns = panelSettings.getBoolean(PARAM_GROUP_BY_COLUMNS);
        IDialogSettings functionsSection = panelSettings.getSection("functions");
        if (functionsSection != null) {
            final Map<AggregateFunctionDescriptor, Integer> funcIndexes = new HashMap<>();

            for (IDialogSettings funcSection : functionsSection.getSections()) {
                String funcId = funcSection.getName();
                if (!funcSection.getBoolean("enabled")) {
                    continue;
                }
                AggregateFunctionDescriptor func = FunctionsRegistry.getInstance().getFunction(funcId);
                if (func == null) {
                    log.debug("Function '" + funcId + "' not found");
                } else {
                    funcIndexes.put(func, funcSection.getInt("index"));
                    enabledFunctions.add(func);
                }
            }
            enabledFunctions.sort(Comparator.comparingInt(funcIndexes::get));
        }

        if (enabledFunctions.isEmpty()) {
            loadDefaultFunctions();
        }
    }

    private void loadDefaultFunctions() {
        for (AggregateFunctionDescriptor func : FunctionsRegistry.getInstance().getAggregateFunctions()) {
            if (func.isDefault()) {
                enabledFunctions.add(func);
            }
        }
        enabledFunctions.sort(Comparator.comparing(AggregateFunctionDescriptor::getLabel));
    }

    private void saveSettings() {
        panelSettings.put(PARAM_GROUP_BY_COLUMNS, groupByColumns);
        panelSettings.put(PARAM_GROUP_AS_STRINGS, aggregateAsStrings);
        IDialogSettings functionsSection = UIUtils.getSettingsSection(panelSettings, "functions");

        for (AggregateFunctionDescriptor func : FunctionsRegistry.getInstance().getAggregateFunctions()) {
            IDialogSettings funcSection = UIUtils.getSettingsSection(functionsSection, func.getId());
            boolean enabled = enabledFunctions.contains(func);
            funcSection.put("enabled", enabled);
            if (enabled) {
                funcSection.put("index", enabledFunctions.indexOf(func));
            } else {
                funcSection.put("index", -1);
            }
        }
    }

    @Override
    public void activatePanel() {
        refresh(false);
    }

    @Override
    public void deactivatePanel() {

    }

    @Override
    public void setFocus() {
        //aggregateTable.setFocus();
    }

    @Override
    public void refresh(boolean force) {
        aggregateTable.setRedraw(false);
        try {
            aggregateTable.removeAll();
            if (this.presentation instanceof ISelectionProvider) {
                ISelection selection = ((ISelectionProvider) presentation).getSelection();
                if (selection instanceof IResultSetSelection) {
                    aggregateSelection((IResultSetSelection)selection);
                }
            }
            UIUtils.packColumns(aggregateTable, false, null);
        } finally {
            aggregateTable.setRedraw(true);
        }
        saveSettings();
    }

    @Override
    public void contributeActions(IContributionManager manager) {
        fillToolBar(manager);
    }

    private void aggregateSelection(@NotNull IResultSetSelection selection) {
        if (!featureTracked) {
            DataEditorFeatures.RESULT_SET_PANEL_CALC.use(Map.of(
                "functions", enabledFunctions.stream()
                    .map(AggregateFunctionDescriptor::getId)
                    .collect(Collectors.joining(","))
            ));
            featureTracked = true;
        }
        ResultSetModel model = presentation.getController().getModel();
        if (groupByColumns) {
            Map<DBDAttributeBinding, List<Object>> attrValues = new LinkedHashMap<>();
            for (Object element : selection.toList()) {
                DBDAttributeBinding attr = selection.getElementAttribute(element);
                ResultSetRow row = selection.getElementRow(element);
                if (row != null) {
                    Object cellValue = model.getCellValue(attr, row);
                    List<Object> values = attrValues.computeIfAbsent(attr, k -> new ArrayList<>());
                    values.add(cellValue);
                }
            }

            for (Map.Entry<DBDAttributeBinding, List<Object>> entry : attrValues.entrySet()) {
                TreeItem attrItem = new TreeItem(aggregateTable, SWT.NONE);
                attrItem.setText(entry.getKey().getName());
                attrItem.setImage(DBeaverIcons.getImage(DBValueFormatting.getObjectImage(entry.getKey())));
                aggregateValues(attrItem, entry.getValue());
                attrItem.setExpanded(true);
            }
        } else {
            List<Object> allValues = new ArrayList<>(selection.size());
            for (Object element : selection.toList()) {
                DBDAttributeBinding attr = selection.getElementAttribute(element);
                ResultSetRow row = selection.getElementRow(element);
                if (row != null) {
                    Object cellValue = model.getCellValue(attr, row);
                    allValues.add(cellValue);
                }
            }
            aggregateValues(null, allValues);
        }
    }

    private void aggregateValues(TreeItem parentItem, Collection<Object> values) {
        List<AggregateFunctionDescriptor> functions = enabledFunctions;
        Map<IAggregateFunction, TreeItem> funcMap = new IdentityHashMap<>();
        for (AggregateFunctionDescriptor funcDesc : functions) {
            TreeItem funcItem = (parentItem == null) ?
                new TreeItem(aggregateTable, SWT.NONE) :
                new TreeItem(parentItem, SWT.NONE);
            funcItem.setData(funcDesc);
            funcItem.setText(0, funcDesc.getLabel());
            DBPImage icon = funcDesc.getIcon();
            if (icon != null) {
                funcItem.setImage(0, DBeaverIcons.getImage(icon));
            }
            try {
                IAggregateFunction func = funcDesc.createFunction();
                funcMap.put(func, funcItem);
            } catch (DBException e) {
                log.error(e);
            }
        }

        IAggregateFunction[] funcs = funcMap.keySet().toArray(new IAggregateFunction[0]);
        int[] funcCount = new int[funcs.length];
        for (Object element : values) {
            for (int i = 0; i < funcs.length; i++) {
                if (funcs[i].accumulate(element, aggregateAsStrings)) {
                    funcCount[i]++;
                }
            }
        }
        DBDFormatSettings formatSettings = presentation.getController().getModel().getFormatSettings();
        boolean useNativeFormatter = formatSettings != null && formatSettings.isUseNativeNumericFormat();
        DBDDataFormatter numberFormatter = createNumberFormatter(formatSettings);
        for (int i = 0; i < funcs.length; i++) {
            if (funcCount[i] <= 0) {
                continue;
            }
            IAggregateFunction func = funcs[i];
            Object result = func.getResult(funcCount[i]);
            if (result != null) {
                TreeItem treeItem = funcMap.get(func);
                String strValue;
                if (result instanceof BigDecimal decimal
                    && exceedsPlainDecimalLength(decimal)) {
                    strValue = decimal.toString();
                } else if (result instanceof Number number) {
                    strValue = useNativeFormatter ?
                        DBValueFormatting.convertNumberToNativeString(number, formatSettings.isUseScientificNumericFormat()) :
                        numberFormatter.formatValue(number);
                } else {
                    strValue = result.toString();
                }
                if (strValue != null) {
                    treeItem.setText(1, strValue);
                }
            }
        }
    }

    private static boolean exceedsPlainDecimalLength(@NotNull BigDecimal decimal) {
        long scale = decimal.scale();
        long precision = decimal.precision();

        long length;
        if (scale <= 0) {
            length = decimal.signum() == 0 ? 1 : precision - scale;
        } else {
            length = Math.max(precision + 1, scale + 2);
        }

        if (decimal.signum() < 0) {
            length++;
        }

        return length > MAX_PLAIN_DECIMAL_LENGTH;
    }

    @NotNull
    private DBDDataFormatter createNumberFormatter(@Nullable DBDFormatSettings formatSettings) {
        DBDDataFormatterProfile profile = formatSettings == null ?
            DataFormatterRegistry.getInstance().getGlobalProfile() :
            formatSettings.getDataFormatterProfile();
        try {
            // The max fraction digits setting is applied only when the type is not null.
            // The type has no scale because the selection may span several columns.
            return profile.createFormatter(DBDDataFormatter.TYPE_NAME_NUMBER, SimpleTypedObject.DEFAULT_TYPE);
        } catch (Exception e) {
            log.error("Can't create number formatter", e);
            return DefaultDataFormatter.INSTANCE;
        }
    }

    public void clearValue()
    {
        aggregateTable.removeAll();
    }

    private void fillToolBar(IContributionManager contributionManager) {
        ActionContributionItem item = new ActionContributionItem(new AddFunctionAction());
        item.setMode(ActionContributionItem.MODE_FORCE_TEXT);
        contributionManager.add(item);
        contributionManager.add(new RemoveFunctionAction());
        contributionManager.add(new ResetFunctionsAction());
        contributionManager.add(contributionManager instanceof IToolBarManager ? new ToolbarSeparatorContribution(true) : new Separator());
        contributionManager.add(new GroupByColumnsAction());
        contributionManager.add(new ValueTypeToggleAction());
    }

    private class GroupByColumnsAction extends Action {
        public GroupByColumnsAction() {
            super(ResultSetMessages.aggreagate_columns_group_by_column_text, IAction.AS_CHECK_BOX);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(UIIcon.GROUP_BY_ATTR));
            setChecked(groupByColumns);
        }

        @Override
        public void run() {
            groupByColumns = !groupByColumns;
            setChecked(groupByColumns);
            refresh(false);
        }
    }

    private class ValueTypeToggleAction extends Action {
        public ValueTypeToggleAction() {
            super(ResultSetMessages.aggreagate_columns_toggle_aggregation_text, IAction.AS_CHECK_BOX);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(
                aggregateAsStrings ? DBIcon.TYPE_STRING : DBIcon.TYPE_NUMBER));
            setChecked(aggregateAsStrings);
        }

        @Override
        public void run() {
            aggregateAsStrings = !aggregateAsStrings;
            setChecked(aggregateAsStrings);
            presentation.getController().updatePanelActions();
            refresh(false);
        }
    }

    private class AddFunctionAction extends Action {
        public AddFunctionAction() {
            super(UIMessages.button_add, DBeaverIcons.getImageDescriptor(UIIcon.ADD));

            setMenuCreator(new MenuCreator(widget -> createMenuManager()));
        }

        private MenuManager createMenuManager() {
            List<AggregateFunctionDescriptor> missingFunctions = new ArrayList<>();
            for (AggregateFunctionDescriptor func : FunctionsRegistry.getInstance().getAggregateFunctions()) {
                if (!enabledFunctions.contains(func)) {
                    missingFunctions.add(func);
                }
            }
            MenuManager menuManager = new MenuManager();
            if (!missingFunctions.isEmpty()) {
                for (final AggregateFunctionDescriptor func : missingFunctions) {
                    menuManager.add(new AddFunctionItemAction(func));
                }
            }
            return menuManager;
        }

        @Override
        public void run() {
            MenuManager menuManager = createMenuManager();
            if (!menuManager.isEmpty()) {
                Point location = aggregateTable.getDisplay().getCursorLocation();

                final Menu contextMenu = menuManager.createContextMenu(aggregateTable);
                contextMenu.setLocation(location);
                contextMenu.setVisible(true);

                aggregateTable.addDisposeListener(e -> menuManager.dispose());
            }
        }
    }

    private class AddFunctionItemAction extends Action {
        private final AggregateFunctionDescriptor func;

        public AddFunctionItemAction(AggregateFunctionDescriptor func) {
            super(func.getLabel(), func.getIcon() == null ? null : DBeaverIcons.getImageDescriptor(func.getIcon()));
            this.func = func;
        }

        @Override
        public void run() {
            enabledFunctions.add(func);
            refresh(false);
        }
    }

    private class RemoveFunctionAction extends Action {
        public RemoveFunctionAction() {
            super(ResultSetMessages.aggregate_columns_remove_function_text, DBeaverIcons.getImageDescriptor(UIIcon.DELETE));
        }

        @Override
        public boolean isEnabled() {
            return aggregateTable != null && !aggregateTable.isDisposed() && aggregateTable.getSelectionCount() > 0;
        }

        @Override
        public void run() {
            for (TreeItem item : aggregateTable.getSelection()) {
                AggregateFunctionDescriptor func = (AggregateFunctionDescriptor) item.getData();
                enabledFunctions.remove(func);
            }
            refresh(false);
        }
    }

    private class ResetFunctionsAction extends Action {
        public ResetFunctionsAction() {
            super(ResultSetMessages.aggregate_columns_reset_text, DBeaverIcons.getImageDescriptor(UIIcon.CANCEL));
        }

        @Override
        public void run() {
            enabledFunctions.clear();
            loadDefaultFunctions();
            refresh(false);
        }
    }

    private class CopyAction extends Action {
        public CopyAction() {
            super(ResultSetMessages.aggregate_columns_copy_value_text);
        }

        @Override
        public void run() {
            StringBuilder result = new StringBuilder();
            for (TreeItem item : aggregateTable.getSelection()) {
                if (!result.isEmpty()) result.append("\n");
                if (item.getData() instanceof AggregateFunctionDescriptor) {
                    result.append(item.getText(1));
                } else {
                    result.append(item.getText(0));
                }
            }
            UIUtils.setClipboardContents(aggregateTable.getDisplay(), TextTransfer.getInstance(), result.toString());
        }
    }

    private class CopyAllAction extends Action {
        public CopyAllAction() {
            super(ResultSetMessages.aggregate_columns_copy_all_text);
        }

        @Override
        public void run() {
            StringBuilder result = new StringBuilder();
            if (!groupByColumns) {
                for (TreeItem item : aggregateTable.getItems()) {
                    if (!result.isEmpty()) result.append("\n");
                    result.append(item.getText(0)).append("=").append(item.getText(1));
                }
            } else {
                for (TreeItem item : aggregateTable.getItems()) {
                    if (!result.isEmpty()) result.append("\n");
                    result.append(item.getText(0));
                    for (TreeItem funcItem : item.getItems()) {
                        result.append("\n\t");
                        result.append(funcItem.getText(0)).append("=").append(funcItem.getText(1));
                    }
                }
            }
            UIUtils.setClipboardContents(aggregateTable.getDisplay(), TextTransfer.getInstance(), result.toString());
        }
    }

}
