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
package org.jkiss.dbeaver.tasks.ui.sql.script;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.viewers.CheckboxTreeViewer;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnViewer;
import org.eclipse.jface.viewers.ICheckStateProvider;
import org.eclipse.jface.viewers.ILabelProvider;
import org.eclipse.jface.viewers.IToolTipProvider;
import org.eclipse.jface.viewers.ViewerFilter;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.TreeItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.navigator.*;
import org.jkiss.dbeaver.tools.sql.SQLScriptDataSourceSelection;
import org.jkiss.dbeaver.tools.transfer.ui.internal.DTUIMessages;
import org.jkiss.dbeaver.ui.controls.ViewerColumnController;
import org.jkiss.dbeaver.ui.dialogs.BaseDialog;
import org.jkiss.dbeaver.ui.navigator.INavigatorFilter;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorTree;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorTreeFilter;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorTreeFilterObjectType;
import org.jkiss.dbeaver.ui.navigator.database.load.TreeNodeSpecial;
import org.jkiss.utils.CommonUtils;

import java.util.Collection;
import java.util.List;

class SQLScriptTaskDataSourceSelectorDialog extends BaseDialog {

    private final DBNProject projectNode;
    private final SQLScriptDataSourceSelection selection = new SQLScriptDataSourceSelection();

    private DatabaseNavigatorTree dataSourceTree;

    SQLScriptTaskDataSourceSelectorDialog(@NotNull Shell parentShell, @NotNull DBNProject projectNode) {
        super(parentShell, DTUIMessages.sql_script_task_page_settings_group_connections, null);
        this.projectNode = projectNode;
    }

    @Override
    @NotNull
    protected Composite createDialogArea(@NotNull Composite parent) {
        Composite dialogArea = super.createDialogArea(parent);

        INavigatorFilter dsFilter = new DatabaseNavigatorTreeFilter() {
            @Override
            public boolean filterFolders() {
                return true;
            }
            @Override
            public boolean isLeafObject(Object object) {
                return object instanceof DBNDataSource;
            }
            @Override
            public boolean select(Object element) {
                return element instanceof DBNProject || element instanceof DBNProjectDatabases || element instanceof DBNLocalFolder || element instanceof DBNDataSource || element instanceof TreeNodeSpecial;
            }
        };

        dataSourceTree = new DatabaseNavigatorTree(
            dialogArea,
            projectNode.getDatabases(),
            SWT.SINGLE | SWT.BORDER | SWT.CHECK,
            false,
            dsFilter
        ) {
            @Override
            protected void onTreeRefresh() {
                updateSelection(null, false);
            }

            @Override
            public void setFilterShowConnected(boolean filterShowConnected) {
                super.setFilterShowConnected(filterShowConnected);
                updateSelection(null, false);
            }

            @Override
            public void setFilterObjectType(@NotNull DatabaseNavigatorTreeFilterObjectType filterObjectType) {
                super.setFilterObjectType(filterObjectType);
                updateSelection(null, false);
            }
        };
        GridData gd = new GridData(GridData.FILL_BOTH);
        gd.heightHint = 300;
        gd.widthHint = 400;
        dataSourceTree.setLayoutData(gd);
        CheckboxTreeViewer viewer = dataSourceTree.getCheckboxViewer();
        viewer.setCheckStateProvider(new ICheckStateProvider() {
            @Override
            public boolean isChecked(@NotNull Object element) {
                return element instanceof DBNNode node && selection.isChecked(node);
            }

            @Override
            public boolean isGrayed(@NotNull Object element) {
                return element instanceof DBNLocalFolder folder && selection.isGrayed(folder);
            }
        });
        viewer.addCheckStateListener(event -> {
            if (event.getElement() instanceof DBNNode node) {
                updateSelection(node, event.getChecked());
            } else {
                viewer.setChecked(event.getElement(), false);
            }
        });

        return dialogArea;
    }

    private void updateSelection(@Nullable DBNNode changed, boolean checked) {
        CheckboxTreeViewer viewer = dataSourceTree.getCheckboxViewer();
        ViewerFilter[] filters = viewer.getFilters();
        selection.update(projectNode.getDatabases().getDataSources(), changed, checked, dataSource -> {
            if (dataSource.isDisposed() || dataSource.getDataSourceContainer().isHidden() || !dataSource.getMeta().isNavigable()) {
                return false;
            }
            for (ViewerFilter filter : filters) {
                if (!filter.select(viewer, dataSource.getParentNode(), dataSource)) {
                    return false;
                }
            }
            return true;
        });
        updateCheckboxes(viewer.getTree().getItems());
        getButton(IDialogConstants.OK_ID).setEnabled(!selection.isEmpty());
    }

    // A structural refresh would discard pages loaded with "More ...".
    private void updateCheckboxes(@NotNull TreeItem[] items) {
        for (TreeItem item : items) {
            if (item.getData() instanceof DBNNode node) {
                item.setChecked(selection.isChecked(node));
                if (node instanceof DBNLocalFolder folder) {
                    item.setGrayed(selection.isGrayed(folder));
                    updateCheckboxes(item.getItems());
                }
            }
        }
    }

    @Override
    protected void okPressed() {
        updateSelection(null, false);
        if (!selection.isEmpty()) {
            super.okPressed();
        }
    }

    @NotNull
    public List<DBNDataSource> getSelectedDataSources() {
        return selection.getSelectedDataSources();
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        super.createButtonsForButtonBar(parent);
        getButton(IDialogConstants.OK_ID).setEnabled(false);
    }

    static void createScriptColumns(ColumnViewer viewer) {
        final ILabelProvider mainLabelProvider = (ILabelProvider) viewer.getLabelProvider();
        ViewerColumnController columnController = new ViewerColumnController("sqlTaskScriptViewer", viewer);
        columnController.setForceAutoSize(true);
        columnController.addColumn(ModelMessages.model_navigator_Name, DTUIMessages.sql_script_task_data_source_selection_dialog_column_description_script, SWT.LEFT, true, true, new ColumnLabelProvider() {
            @Override
            public String getText(Object element) {
                return mainLabelProvider.getText(element);
            }
            @Override
            public Image getImage(Object element) {
                return mainLabelProvider.getImage(element);
            }
            @Override
            public String getToolTipText(Object element) {
                if (mainLabelProvider instanceof IToolTipProvider) {
                    return ((IToolTipProvider) mainLabelProvider).getToolTipText(element);
                }
                return null;
            }
        });

        columnController.addColumn(ModelMessages.model_navigator_Connection, DTUIMessages.sql_script_task_data_source_selection_dialog_column_description_script_data_source, SWT.LEFT, true, true, new ColumnLabelProvider() {
            @Override
            public String getText(Object element) {
                if (element instanceof DBNResource) {
                    Collection<DBPDataSourceContainer> containers = ((DBNResource) element).getAssociatedDataSources();
                    if (!CommonUtils.isEmpty(containers)) {
                        StringBuilder text = new StringBuilder();
                        for (DBPDataSourceContainer container : containers) {
                            if (text.length() > 0) {
                                text.append(", ");
                            }
                            text.append(container.getName());
                        }
                        return text.toString();
                    }
                }
                return "";
            }

            @Override
            public Image getImage(Object element) {
                return null;
            }
        });
        columnController.createColumns(true);
    }

}
