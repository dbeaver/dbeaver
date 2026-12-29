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

import org.eclipse.jface.dialogs.ControlEnableState;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.viewers.*;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.dialogs.FilteredTree;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBValueFormatting;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDAttributeConstraint;
import org.jkiss.dbeaver.model.data.DBDAttributeConstraintBase;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.IHelpContextIds;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIStandardLabel;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.controls.resultset.spreadsheet.SpreadsheetPresentation;
import org.jkiss.dbeaver.ui.dialogs.AbstractPopupPanel;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;
import java.util.List;

class FilterSettingsDialog extends AbstractPopupPanel {
    private static final String DIALOG_ID = "DBeaver.FilterSettingsDialog";//$NON-NLS-1$

    private final Comparator<DBDAttributeBinding> POSITION_SORTER = (o1, o2) -> {
        final DBDAttributeConstraint c1 = getBindingConstraint(o1);
        final DBDAttributeConstraint c2 = getBindingConstraint(o2);
        return c1.getVisualPosition() - c2.getVisualPosition();
    };
    private final Comparator<DBDAttributeBinding> ALPHA_SORTER = Comparator.comparing(DBDAttributeBinding::getName);

    private final ResultSetViewer resultSetViewer;
    private final List<DBDAttributeBinding> attributes;
    private TreeViewer columnsViewer;
    private ViewerColumnController<Object, Object> columnsController;
    private DBDDataFilter dataFilter;
    private Text whereText;
    private Text orderText;
    // Keep constraints in a copy because we use this list as table viewer model
    private DBDAttributeConstraint[] constraints;
    private ToolItem moveTopButton;
    private ToolItem moveUpButton;
    private ToolItem moveDownButton;
    private ToolItem moveBottomButton;
    private final Comparator<DBDAttributeBinding> activeSorter = POSITION_SORTER;
    private FilterSettingsTreeEditor treeEditor;
    private boolean showAllColumns;
    // An explicit hide can leave an already excluded column's visibility unchanged.
    private final Set<DBDAttributeConstraint> visibilityEdits = Collections.newSetFromMap(new IdentityHashMap<>());

    FilterSettingsDialog(@NotNull ResultSetViewer resultSetViewer) {
        super(resultSetViewer.getControl().getShell(), ResultSetMessages.controls_resultset_filter_title);
        setModeless(true);
        this.resultSetViewer = resultSetViewer;
        this.dataFilter = new DBDDataFilter(resultSetViewer.getModel().getDataFilter());
        this.constraints = dataFilter.getConstraints();
        Arrays.sort(this.constraints, Comparator.comparingInt(DBDAttributeConstraintBase::getVisualPosition));
        DBDAttributeBinding[] modelAttrs = resultSetViewer.getModel().getAttributes();
        this.attributes = new ArrayList<>(modelAttrs.length);
        Collections.addAll(this.attributes, modelAttrs);

    }

    @Override
    protected IDialogSettings getDialogBoundsSettings()
    {
        return UIUtils.getDialogSettings(DIALOG_ID);
    }

    @NotNull
    @Override
    protected Control createContents(@NotNull Composite parent) {
        Control contents = super.createContents(parent);
        UIUtils.setHelp(contents, IHelpContextIds.CTX_DATA_FILTER);
        ResultSetUtils.closeOnResultSetRefresh(resultSetViewer, getShell());
        return contents;
    }

    @Override
    protected Composite createDialogArea(Composite parent)
    {
        getShell().setText(ResultSetMessages.controls_resultset_filter_title);
        getShell().setImage(DBeaverIcons.getImage(UIIcon.FILTER));

        Composite composite = super.createDialogArea(parent);

        CTabFolder tabFolder = new CTabFolder(composite, SWT.NONE);
        GridData gd = new GridData(GridData.FILL_BOTH);
        gd.minimumWidth = 200;
        gd.widthHint = 400;
        tabFolder.setLayoutData(gd);

        {
            Composite columnsGroup = UIUtils.createComposite(tabFolder, 1);
            columnsGroup.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));

            new FilteredTree(columnsGroup, SWT.MULTI | SWT.FULL_SELECTION, new NamedObjectPatternFilter(), true, false) {
                @Override
                protected TreeViewer doCreateTreeViewer(Composite parent, int style) {
                    columnsViewer = new TreeViewer(parent, style);
                    columnsController = new ViewerColumnController<>(FilterSettingsDialog.class.getSimpleName(), columnsViewer);
                    return columnsViewer;
                }
            };

            columnsController.addColumn(ResultSetMessages.controls_resultset_filter_column_name, null, SWT.LEFT, true, false, new CellLabelProvider() {
                @Override
                public void update(ViewerCell cell) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) cell.getElement();
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    cell.setText(constraint.getAttribute().getName());
                    cell.setImage(DBeaverIcons.getImage(DBValueFormatting.getObjectImage(binding.getAttribute())));
                }
            });

            columnsController.addColumn("#", null, SWT.LEFT, true, false, new CellLabelProvider() {
                @Override
                public void update(ViewerCell cell) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) cell.getElement();
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    cell.setText(String.valueOf(constraint.getOriginalVisualPosition() + 1));
                }
            });

            columnsController.addBooleanColumn(ResultSetMessages.controls_resultset_filter_column_visible, null, SWT.LEFT, true, false, item -> {
                final DBDAttributeBinding binding = (DBDAttributeBinding) item;
                final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                return constraint.isVisible();
            }, new EditingSupport(columnsViewer) {
                @Override
                protected CellEditor getCellEditor(Object element) {
                    return new CustomCheckboxCellEditor(((TreeViewer) getViewer()).getTree(), true);
                }

                @Override
                protected boolean canEdit(Object element) {
                    return true;
                }

                @Override
                protected Object getValue(Object element) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) element;
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    return constraint.isVisible();
                }

                @Override
                protected void setValue(Object element, Object value) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) element;
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    constraint.setVisible((Boolean) value);
                    visibilityEdits.add(constraint);
                }
            });

            columnsController.addBooleanColumn(ResultSetMessages.controls_resultset_filter_column_pinned, null, SWT.LEFT, true, false, item -> {
                final DBDAttributeBinding binding = (DBDAttributeBinding) item;
                final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                return constraint.hasOption(DBDAttributeConstraintBase.ATTR_OPTION_PINNED);
            }, new EditingSupport(columnsViewer) {
                @Override
                protected CellEditor getCellEditor(Object element) {
                    return new CustomCheckboxCellEditor(((TreeViewer) getViewer()).getTree(), true);
                }

                @Override
                protected boolean canEdit(Object element) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) element;
                    return binding == binding.getTopParent();
                }

                @Override
                protected Object getValue(Object element) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) element;
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    return constraint.hasOption(DBDAttributeConstraintBase.ATTR_OPTION_PINNED);
                }

                @Override
                protected void setValue(Object element, Object value) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) element;
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    if (CommonUtils.getBoolean(value, false)) {
                        constraint.setOption(DBDAttributeConstraintBase.ATTR_OPTION_PINNED, SpreadsheetPresentation.getNextPinIndex(dataFilter));
                    } else {
                        constraint.removeOption(DBDAttributeConstraintBase.ATTR_OPTION_PINNED);
                    }
                }
            });

            if (resultSetViewer.getDataSource() != null && resultSetViewer.getDataSource().getInfo().supportsResultSetOrdering()) {
                columnsController.addColumn(ResultSetMessages.controls_resultset_filter_column_order, null, SWT.LEFT, true, false, new CellLabelProvider() {
                    @Override
                    public void update(ViewerCell cell) {
                        final DBDAttributeBinding binding = (DBDAttributeBinding) cell.getElement();
                        final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                        if (constraint.getOrderPosition() > 0) {
                            cell.setText(" " + constraint.getOrderPosition());
                            cell.setImage(DBeaverIcons.getImage(constraint.isOrderDescending() ? UIIcon.SORT_INCREASE : UIIcon.SORT_DECREASE));
                        } else {
                            cell.setText(null);
                            cell.setImage(null);
                        }
                    }
                });
            }

            columnsController.addColumn(ResultSetMessages.controls_resultset_filter_column_criteria, null, SWT.LEFT, true, false, new CellLabelProvider() {
                @Override
                public void update(ViewerCell cell) {
                    final DBDAttributeBinding binding = (DBDAttributeBinding) cell.getElement();
                    final DBDAttributeConstraint constraint = getBindingConstraint(binding);
                    final DBCExecutionContext executionContext = resultSetViewer.getExecutionContext();
                    if (executionContext != null) {
                        cell.setText(SQLUtils.getConstraintCondition(executionContext.getDataSource(), constraint, null, true));
                    } else {
                        cell.setText(null);
                    }
                }
            });

            columnsController.createColumns(false);

            columnsViewer.setContentProvider(new TreeContentProvider() {
                @Override
                public Object[] getChildren(Object parentElement) {
                    final List<DBDAttributeBinding> nestedBindings = ((DBDAttributeBinding) parentElement).getNestedBindings();
                    if (nestedBindings == null || nestedBindings.isEmpty()) {
                        return null;
                    }
                    final DBDAttributeBinding[] res = nestedBindings.toArray(new DBDAttributeBinding[0]);
                    Arrays.sort(res, activeSorter);
                    return res;
                }

                @Override
                public boolean hasChildren(Object element) {
                    final List<DBDAttributeBinding> nestedBindings = ((DBDAttributeBinding) element).getNestedBindings();
                    return nestedBindings != null && !nestedBindings.isEmpty();
                }
            });

            final Tree columnsTree = columnsViewer.getTree();
            gd = new GridData(GridData.FILL_BOTH);
            gd.heightHint = 300;
            columnsTree.setLayoutData(gd);
            columnsTree.setHeaderVisible(true);
            columnsTree.setLinesVisible(true);

            treeEditor = new FilterSettingsTreeEditor(columnsTree);

            {
                Composite tph = UIUtils.createComposite(columnsGroup, 1);
                tph.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
                ToolBar toolbar = new ToolBar(tph, SWT.HORIZONTAL | SWT.FLAT);
                toolbar.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
                moveTopButton = createToolItem(toolbar, ResultSetMessages.dialog_toolbar_move_to_top, UIIcon.ARROW_TOP, () -> {
                    moveSelectedItemsToEdge(false);
                });
                moveTopButton.setEnabled(false);
                moveUpButton = createToolItem(toolbar, ResultSetMessages.dialog_toolbar_move_up, UIIcon.ARROW_UP, () -> {
                    moveSelectedItemsOneStep(false);
                });
                moveUpButton.setEnabled(false);
                moveDownButton = createToolItem(toolbar, ResultSetMessages.dialog_toolbar_move_down, UIIcon.ARROW_DOWN, () -> {
                    moveSelectedItemsOneStep(true);
                });
                moveDownButton.setEnabled(false);
                moveBottomButton = createToolItem(toolbar, ResultSetMessages.dialog_toolbar_move_to_bottom, UIIcon.ARROW_BOTTOM, () -> {
                    moveSelectedItemsToEdge(true);
                });
                moveBottomButton.setEnabled(false);
                UIUtils.createToolBarSeparator(toolbar, SWT.VERTICAL);
                createToolItem(toolbar, ResultSetMessages.dialog_toolbar_sort, UIIcon.SORT, () -> {
                    attributes.sort(ALPHA_SORTER);
                    for (int i = 0; i < attributes.size(); i++) {
                        final DBDAttributeConstraint constraint = getBindingConstraint(attributes.get(i));
                        constraint.setVisualPosition(i);
                    }
                    refreshData();
                });
                UIUtils.createToolBarSeparator(toolbar, SWT.VERTICAL);
                ToolItem showAllButton = createToolItem(toolbar, ResultSetMessages.dialog_toolbar_show_all, null, () -> {
                    showAllColumns = true;
                    for (DBDAttributeConstraint constraint : constraints) {
                        constraint.setVisible(true);
                        visibilityEdits.add(constraint);
                    }
                    refreshData();
                });
                showAllButton.setImage(UIUtils.getShardImage(ISharedImages.IMG_ETOOL_DEF_PERSPECTIVE));
                ToolItem showNoneButton = createToolItem(toolbar, ResultSetMessages.dialog_toolbar_show_none, null, () -> {
                    for (DBDAttributeConstraint constraint : constraints) {
                        constraint.setVisible(false);
                        visibilityEdits.add(constraint);
                    }
                    refreshData();
                });
                showNoneButton.setImage(UIUtils.getShardImage(ISharedImages.IMG_ELCL_REMOVEALL));
                createToolItem(toolbar, ResultSetMessages.dialog_toolbar_reset, UIIcon.ARROW_RESET, () -> {
                    dataFilter.reset();
                    constraints = dataFilter.getConstraints();
                    Collections.addAll(visibilityEdits, constraints);
                    refreshData();
                    //columnsViewer.refresh();
                    orderText.setText(""); //$NON-NLS-1$
                    whereText.setText(""); //$NON-NLS-1$
                });
                columnsViewer.addSelectionChangedListener(event -> updateButtons());
            }
            CTabItem libsTab = new CTabItem(tabFolder, SWT.NONE);
            libsTab.setText(ResultSetMessages.controls_resultset_filter_group_columns);
            libsTab.setToolTipText(ResultSetMessages.controls_resultset_filter_group_columns_tooltip_text);
            libsTab.setControl(columnsGroup);
        }

        createCustomFilters(tabFolder);

        // Fill columns
        columnsViewer.setInput(attributes);
        refreshData();

        // Pack UI
        UIUtils.asyncExec(() -> {
            UIUtils.resizeShell(getShell());
            UIUtils.packColumns(columnsViewer.getTree(), true, new float[] { 0.45f, 0.05f, 0.05f, 0.05f, 0.05f, 0.35f});
        });
        //UIUtils.packColumns(filterViewer.getTable());

        if (!resultSetViewer.supportsDataFilter()) {
            Label warnLabel = new Label(composite, SWT.NONE);
            warnLabel.setText(ResultSetMessages.controls_resultset_filter_warning_custom_order_disabled);
            warnLabel.setForeground(parent.getDisplay().getSystemColor(SWT.COLOR_RED));
        }


        return parent;
    }

    private void refreshData() {
        attributes.sort(activeSorter);
        columnsViewer.refresh();
        columnsViewer.expandAll();
        updateButtons();
    }

    private void moveColumns(TreeItem curItem, int newIndex, boolean reverse)
    {

        DBDAttributeConstraint start = getBindingConstraint((DBDAttributeBinding) curItem.getData());
        DBDAttributeConstraint end = getBindingConstraint((DBDAttributeBinding) columnsViewer.getTree().getItem(newIndex).getData());
        final int startingVisualPosition = start.getVisualPosition();
        final int endingVisualPosition = end.getVisualPosition();
        int currentVisualPosition = startingVisualPosition;
        if (!reverse) {
            for (int i = startingVisualPosition - 1; i >= endingVisualPosition; i--) {
                currentVisualPosition = swapVisualPositions(currentVisualPosition, i);
            }
        } else {
            for (int i = startingVisualPosition + 1; i <= endingVisualPosition; i++) {
                currentVisualPosition = swapVisualPositions(currentVisualPosition, i);
            }
        }
        refreshData();
    }

    private int swapVisualPositions(int currentVisualPosition, int i) {
        final DBDAttributeConstraint currentConstraint = constraints[currentVisualPosition];
        currentVisualPosition = currentConstraint.getVisualPosition();
        final DBDAttributeConstraint swappingConstraint = constraints[i];
        final int swappingConstraintVisualPosition = swappingConstraint.getVisualPosition();
        currentConstraint.setVisualPosition(swappingConstraintVisualPosition);
        swappingConstraint.setVisualPosition(currentVisualPosition);
        ArrayUtils.swap(constraints, i, currentVisualPosition);
        return swappingConstraintVisualPosition;
    }

    private void createCustomFilters(CTabFolder tabFolder)
    {
        Composite filterGroup = new Composite(tabFolder, SWT.NONE);
        filterGroup.setLayoutData(new GridData(GridData.FILL_BOTH));
        filterGroup.setLayout(new GridLayout(1, false));

        UIUtils.createControlLabel(filterGroup, ResultSetMessages.controls_resultset_filter_label_where);
        whereText = new Text(filterGroup, SWT.BORDER | SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
        whereText.setLayoutData(new GridData(GridData.FILL_BOTH));
        if (dataFilter.getWhere() != null) {
            whereText.setText(dataFilter.getWhere());
        }

        UIUtils.createControlLabel(filterGroup, ResultSetMessages.controls_resultset_filter_label_orderby);
        orderText = new Text(filterGroup, SWT.BORDER | SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
        orderText.setLayoutData(new GridData(GridData.FILL_BOTH));
        if (dataFilter.getOrder() != null) {
            orderText.setText(dataFilter.getOrder());
        }

        if (!resultSetViewer.supportsDataFilter()) {
            filterGroup.setEnabled(false);
            ControlEnableState.disable(filterGroup);
        }

        CTabItem libsTab = new CTabItem(tabFolder, SWT.NONE);
        libsTab.setText(ResultSetMessages.controls_resultset_filter_group_custom);
        libsTab.setToolTipText(ResultSetMessages.controls_resultset_filter_group_custom_tooltip_text);
        libsTab.setControl(filterGroup);
    }

    @Override
    public int open()
    {
        return super.open();
    }

    @Override
    protected boolean needsButtonBar() {
        return true;
    }

    @Override
    protected void createButtonsForButtonBar(@NotNull Composite parent) {
        createButton(parent, IDialogConstants.OK_ID, UIStandardLabel.APPLY.getLabel(), true);
        createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
    }

    @Override
    protected void okPressed()
    {
        columnsViewer.applyEditorValue();
        treeEditor.okPressed();
        boolean hasVisibleColumns = false;
        for (DBDAttributeConstraint constraint : dataFilter.getConstraints()) {
            // Set correct visible position
//            constraint.setVisualPosition(this.constraints.indexOf(constraint));
            if (constraint.isVisible()) {
                hasVisibleColumns = true;
                break;
            }
        }
        if (!hasVisibleColumns) {
            UIUtils.showMessageBox(getShell(), ResultSetMessages.error_bad_filter_title,
                ResultSetMessages.controls_resultset_viewer_hide_columnss_error_text, SWT.ICON_WARNING);
            return;
        }
        if (!CommonUtils.isEmpty(orderText.getText())) {
            dataFilter.setOrder(orderText.getText());
        } else {
            dataFilter.setOrder(null);
        }
        if (!CommonUtils.isEmpty(whereText.getText())) {
            dataFilter.setWhere(whereText.getText());
        } else {
            dataFilter.setWhere(null);
        }

        boolean filtersChanged = true;
        if (dataFilter.equalFilters(resultSetViewer.getModel().getDataFilter(), true)) {
            // Only attribute visibility was changed
            filtersChanged = false;
        }
        if (showAllColumns && resultSetViewer.getActivePresentation() instanceof SpreadsheetPresentation spreadsheet) {
            spreadsheet.resetColumnFilter();
        }
        // Detach the refresh listener before applying our own filter.
        super.okPressed();
        resultSetViewer.setDataFilter(
            dataFilter,
            filtersChanged,
            visibilityEdits::contains);
    }

    private void updateButtons() {
        final Tree tree = columnsViewer.getTree();
        final TreeItem[] selection = tree.getSelection();
        final boolean moveDownEnabled = selection.length > 0 && tree.indexOf(selection[selection.length - 1]) != tree.getItemCount() - 1;
        final boolean moveUpEnabled = selection.length > 0 && tree.indexOf(selection[0]) != 0;
        boolean moveToBottomEnabled = false;
        boolean moveToTopEnabled = false;
        for (var entry : getSelectedColumnsByParent(selection).entrySet()) {
            final List<DBDAttributeBinding> columns = getOrderedColumns(entry.getKey());
            final Set<DBDAttributeBinding> selected = entry.getValue();
            moveToTopEnabled |= !selected.containsAll(columns.subList(0, selected.size()));
            moveToBottomEnabled |= !selected.containsAll(columns.subList(columns.size() - selected.size(), columns.size()));
        }
        moveBottomButton.setEnabled(moveToBottomEnabled);
        moveDownButton.setEnabled(moveDownEnabled);

        moveTopButton.setEnabled(moveToTopEnabled);
        moveUpButton.setEnabled(moveUpEnabled);
    }

    @NotNull
    private Map<TreeItem, Set<DBDAttributeBinding>> getSelectedColumnsByParent(@NotNull TreeItem[] selection) {
        final Map<TreeItem, Set<DBDAttributeBinding>> selectedColumns = new HashMap<>();
        for (TreeItem item : selection) {
            selectedColumns.computeIfAbsent(item.getParentItem(), parent -> new HashSet<>()).add((DBDAttributeBinding) item.getData());
        }
        return selectedColumns;
    }

    @NotNull
    private List<DBDAttributeBinding> getOrderedColumns(@Nullable TreeItem parent) {
        if (parent == null) {
            return attributes;
        }
        final DBDAttributeBinding binding = (DBDAttributeBinding) parent.getData();
        return CommonUtils.safeList(binding.getNestedBindings()).stream().sorted(activeSorter).toList();
    }

    private void moveSelectedItemsToEdge(boolean toBottom) {
        for (var entry : getSelectedColumnsByParent(columnsViewer.getTree().getSelection()).entrySet()) {
            List<DBDAttributeBinding> columns = getOrderedColumns(entry.getKey());
            Set<DBDAttributeBinding> selected = entry.getValue();
            // Reuse the siblings' positions so the move does not shift columns in other groups.
            int[] positions = columns.stream().mapToInt(column -> getBindingConstraint(column).getVisualPosition()).toArray();
            List<DBDAttributeBinding> reordered = new ArrayList<>(columns);
            Comparator<DBDAttributeBinding> selectedLast = Comparator.comparing(selected::contains);
            reordered.sort(toBottom ? selectedLast : selectedLast.reversed());
            for (int i = 0; i < reordered.size(); i++) {
                getBindingConstraint(reordered.get(i)).setVisualPosition(positions[i]);
            }
        }
        Arrays.sort(constraints, Comparator.comparingInt(DBDAttributeConstraintBase::getVisualPosition));
        refreshData();
    }

    private void moveSelectedItemsOneStep(boolean reverse) {
        Tree tree = columnsViewer.getTree();
        TreeItem[] selection = tree.getSelection();
        if (reverse) {
            for (int i = selection.length - 1; i >= 0; i--) {
                if (tree.indexOf(selection[i]) == tree.getItemCount() - 1) {
                    continue;
                }
                moveColumns(selection[i], tree.indexOf(selection[i]) + 1, true);
            }
        } else {
            for (TreeItem treeItem : selection) {
                if (tree.indexOf(treeItem) == 0) {
                    continue;
                }
                moveColumns(treeItem, tree.indexOf(treeItem) - 1, false);
            }
        }
    }

    @NotNull
    private DBDAttributeConstraint getBindingConstraint(DBDAttributeBinding binding) {
        for (DBDAttributeConstraint constraint : constraints) {
            if (constraint.matches(binding, true)) {
                return constraint;
            }
        }
        throw new IllegalStateException("Can't find constraint for binding " + binding);
    }

    private static ToolItem createToolItem(ToolBar toolBar, String text, DBIcon icon, final Runnable action)
    {
        ToolItem item = new ToolItem(toolBar, SWT.PUSH);
        if (icon != null) {
            item.setImage(DBeaverIcons.getImage(icon));
        }
        if (text != null) {
            //item.setText(text);
            item.setToolTipText(text);
        }
        item.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> action.run()));
        return item;
    }

    /**
     * This class was introduced exclusively to bypass the issue with
     * macos buttons not getting focus when dialog closes.
     *
     * See https://github.com/dbeaver/dbeaver/issues/10346
     * See org.jkiss.dbeaver.ui.properties.PropertyTreeViewer.saveEditorValues()
     */
    private class FilterSettingsTreeEditor extends CustomTreeEditor {
        private static final int COLUMN_ORDER_INDEX = 4;
        private static final int COLUMN_CRITERIA_INDEX = 5;

        private final Tree columnsTree;

        @Nullable
        private TreeItem lastTreeItem;

        @Nullable
        private Control lastEditor;

        public FilterSettingsTreeEditor(Tree columnsTree) {
            super(columnsTree);
            firstTraverseIndex = COLUMN_CRITERIA_INDEX;
            lastTraverseIndex = COLUMN_CRITERIA_INDEX;
            this.columnsTree = columnsTree;
        }

        @Override
        protected Control createEditor(Tree tree, int index, TreeItem item) {
            if (index == COLUMN_ORDER_INDEX) {
                toggleColumnOrder(item);
                return null;
            } else if (index == COLUMN_CRITERIA_INDEX && resultSetViewer.supportsDataFilter()) {
                Text text = new Text(columnsTree, SWT.BORDER);
                text.setText(item.getText(index));
                text.selectAll();
                lastEditor = text;
                lastTreeItem = item;
                return text;
            }
            return null;
        }

        @Override
        protected void saveEditorValue(Control control, int index, TreeItem item) {
            Text text = (Text) control;
            String criteria = text.getText().trim();
            DBDAttributeConstraint constraint = getBindingConstraint((DBDAttributeBinding) item.getData());
            if (CommonUtils.isEmpty(criteria)) {
                constraint.setCriteria(null);
            } else {
                constraint.setCriteria(criteria);
            }
            item.setText(COLUMN_CRITERIA_INDEX, criteria);
        }

        public void okPressed() {
            if (lastTreeItem != null && lastEditor != null && !lastEditor.isDisposed()) {
                saveEditorValue(lastEditor, COLUMN_CRITERIA_INDEX, lastTreeItem);
            }
        }

        private void toggleColumnOrder(TreeItem item) {
            DBDAttributeConstraint constraint = getBindingConstraint((DBDAttributeBinding) item.getData());
            if (constraint.getOrderPosition() == 0) {
                // Add new ordered column
                constraint.setOrderPosition(dataFilter.getMaxOrderingPosition() + 1);
                constraint.setOrderDescending(false);
            } else if (!constraint.isOrderDescending()) {
                constraint.setOrderDescending(true);
            } else {
                constraint.setOrderPosition(0);
                constraint.setOrderDescending(false);
            }
            columnsViewer.refresh();
        }
    }
}
