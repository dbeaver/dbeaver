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
package org.jkiss.dbeaver.ui.controls;

import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseAdapter;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNProject;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.utils.CommonUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/**
 * ObjectContainerSelectorPanel
 */
public abstract class ObjectContainerSelectorPanel extends Composite {

    public static final int MAX_HISTORY_LENGTH = 20;

    private final DBPProject project;
    private final String selectorId;
    private final String containerTitle;
    private final String containerHint;
    private final Label containerIcon;
    private final Combo containerNameCombo;

    private final List<HistoryItem> historyItems = new ArrayList<>();
    private final ToolItem browseButton;
    private String containerHintOverride;

    private static class HistoryItem {
        private final String containerName;
        private final String containerPath;
        private final String dataSourceName;
        private DBNDatabaseNode containerNode;

        HistoryItem(String containerName, String containerPath, String dataSourceName, DBNDatabaseNode node) {
            this.containerName = containerName;
            this.containerPath = containerPath;
            this.dataSourceName = dataSourceName;
            this.containerNode = node;
        }

        public String getFullName() {
            String dsName = containerNode != null ? containerNode.getDataSourceContainer().getName() : dataSourceName;
            if (CommonUtils.equalObjects(dsName, containerName)) {
                return containerName;
            }
            return containerName + "  [" + dsName + "]";
        }

        @Override
        public String toString() {
            return getFullName();
        }

        public boolean isSameNode(DBNDatabaseNode node) {
            return containerPath.equals(node.getNodeUri());
        }
    }

    protected ObjectContainerSelectorPanel(Composite parent, DBPProject project, String selectorId, String containerTitle, String containerHint) {
        super(parent, SWT.NONE);

        this.project = project;
        this.selectorId = selectorId;
        this.containerTitle = containerTitle;
        this.containerHint = containerHint;

        GridLayout layout = new GridLayout(4, false);
        layout.marginHeight = 0;
        layout.marginWidth = 0;
        this.setLayout(layout);
        this.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        UIUtils.createControlLabel(this, containerTitle);

        containerIcon = new Label(this, SWT.NONE);
        containerIcon.setImage(DBeaverIcons.getImage(DBIcon.TYPE_UNKNOWN));

        containerNameCombo = new Combo(this, SWT.BORDER | SWT.DROP_DOWN | SWT.READ_ONLY);
        containerNameCombo.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        containerNameCombo.setText("");
        UIUtils.addEmptyTextHint(containerNameCombo, text ->
            containerHintOverride != null ? containerHintOverride : containerHint);
        containerNameCombo.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> handleContainerChange()));

        ToolBar browseToolBar = new ToolBar(this, SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
        browseButton = UIUtils.createToolItem(
            browseToolBar,
            UIMessages.browse_button_choose,
            UIMessages.browse_button_choose_tooltip,
            UIIcon.OPEN,
            SelectionListener.widgetSelectedAdapter(e -> browseContainer()));
        containerNameCombo.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseDoubleClick(MouseEvent e) {
                browseContainer();
            }
        });

        loadHistory();

        updateToolTips();
    }

    public void browseContainer() {
        if (project == null) {
            return;
        }
        DBNModel navigatorModel = project.getNavigatorModel();
        assert navigatorModel != null;
        DBNProject rootNode = navigatorModel.getRoot().getProjectNode(project);
        assert rootNode != null;
        DBNNode selectedNode = getSelectedNode();
        DBNNode node = selectContainer(rootNode.getDatabases(), selectedNode);
        if (node != null && isContainerSelectable(node)) {
            try {
                checkValidContainerNode(node);
                setSelectedNode((DBNDatabaseNode) node);
                addNodeToHistory((DBNDatabaseNode) node);
                saveHistory();
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(UIMessages.bad_container_node,
                    NLS.bind(UIMessages.bad_container_node_message, node.getName()), e);
            }
        }
        updateToolTips();
    }

    @Nullable
    protected DBNNode selectContainer(@NotNull DBNNode rootNode, @Nullable DBNNode selectedNode) {
        return DBWorkbench.getPlatformUI().selectObject(
            getShell(),
            containerHint != null ? containerHint : containerTitle,
            rootNode,
            selectedNode,
            new Class[] {DBSInstance.class, DBSObjectContainer.class},
            new Class[] {DBSObjectContainer.class},
            new Class[] {DBSSchema.class}
        );
    }

    protected boolean isContainerSelectable(@NotNull DBNNode node) {
        return true;
    }

    public void checkValidContainerNode(DBNNode node) throws DBException {
        if (node instanceof DBNDatabaseNode) {
            DBPObject nodeObject = DBUtils.getPublicObject(((DBNDatabaseNode) node).getObject());
            if (nodeObject instanceof DBSObjectContainer objectContainer) {
                try {
                    Class<?> childrenClass = objectContainer.getPrimaryChildType(null);
                    if (!DBSEntity.class.isAssignableFrom(childrenClass)) {
                        // Upper level of container
                        throw new DBException("You can select only table container (e.g. schema).");
                    }
                } catch (DBException e) {
                    throw new DBException("Error determining container elements type", e);
                }
            }
        } else {
            throw new DBException("Non-database node " + node);
        }
    }

    private HistoryItem addNodeToHistory(DBNDatabaseNode node) {
        for (HistoryItem item : historyItems) {
            if (item.isSameNode(node)) {
                item.containerNode = node;
                moveHistoryItemToBeginning(item);
                return item;
            }
        }
        HistoryItem newItem = new HistoryItem(
            node.getNodeFullName(),
            node.getNodeUri(),
            node.getDataSourceContainer().getName(),
            node
        );
        historyItems.addFirst(newItem);
        containerNameCombo.add(newItem.getFullName(), 0);
        return newItem;
    }

    private void moveHistoryItemToBeginning(HistoryItem item) {
        int itemIndex = historyItems.indexOf(item);
        historyItems.remove(item);
        historyItems.addFirst(item);

        containerNameCombo.remove(itemIndex);
        containerNameCombo.add(item.getFullName(), 0);
        containerNameCombo.select(0);
    }

    private void handleContainerChange() {
        int historyIndex = containerNameCombo.getSelectionIndex();
        if (historyIndex >= 0 && historyIndex < historyItems.size()) {
            HistoryItem historyItem = historyItems.get(historyIndex);
            if (historyItem.containerNode == null) {
                // Load node
                try {
                    UIUtils.runInProgressDialog(monitor -> {
                        try {
                            DBNModel navigatorModel = project.getNavigatorModel();
                            assert navigatorModel != null;
                            DBNNode node = navigatorModel.getNodeByPath(monitor, project, historyItem.containerPath);
                            if (node instanceof DBNDatabaseNode dbNode) {
                                historyItem.containerNode = dbNode;
                            }
                        } catch (DBException e) {
                            throw new InvocationTargetException(e);
                        }
                    });
                } catch (InvocationTargetException e) {
                    DBWorkbench.getPlatformUI().showError(
                        UIMessages.container_path_error_title,
                        NLS.bind(UIMessages.container_path_error_message, historyItem.containerPath), e.getTargetException());
                }
            }
            if (historyItem.containerNode != null) {
                if (!isContainerSelectable(historyItem.containerNode)) {
                    setContainerInfo((DBNDatabaseNode) getSelectedNode());
                    return;
                }
                setSelectedNode(historyItem.containerNode);
                moveHistoryItemToBeginning(historyItem);
            } else {
                historyItems.remove(historyIndex);
                containerNameCombo.remove(historyIndex);
            }
        }
        updateToolTips();
        //setSelectedNode(node);
    }

    private void updateToolTips() {
        DBNNode selectedNode = getSelectedNode();
        if (selectedNode instanceof DBNDatabaseNode node) {
            browseButton.setToolTipText(
                NLS.bind(
                    UIMessages.label_choose,
                    UIUtils.getCatalogSchemaTerms(node.getDataSourceContainer(), true)));
        } else {
            browseButton.setToolTipText(UIMessages.browse_button_choose_tooltip);
        }
    }

    private void loadHistory() {
        IDialogSettings historySection = UIUtils.getDialogSettings("ObjectContainerSelector");
        IDialogSettings projectSection = historySection.getSection(project.getName());
        if (projectSection != null) {
            IDialogSettings selectorSection = projectSection.getSection(selectorId);
            if (selectorSection != null) {
                for (int i = 1; i < MAX_HISTORY_LENGTH; i++) {
                    IDialogSettings itemSection = selectorSection.getSection("item" + i);
                    if (itemSection == null) {
                        break;
                    }
                    historyItems.add(new HistoryItem(
                        itemSection.get("name"),
                        itemSection.get("path"),
                        itemSection.get("data-source"),
                        null));
                }
            }
        }

        for (HistoryItem item : historyItems) {
            containerNameCombo.add(item.getFullName());
        }
    }

    private void saveHistory() {
        IDialogSettings selectorHistorySection = UIUtils.getDialogSettings("ObjectContainerSelector");
        IDialogSettings projectSection = UIUtils.getSettingsSection(selectorHistorySection, project.getName());
        IDialogSettings selectorSection = projectSection.addNewSection(selectorId);
        for (int i = 0; i < historyItems.size(); i++) {
            HistoryItem item = historyItems.get(i);
            IDialogSettings itemSection = selectorSection.addNewSection("item" + (i + 1));
            itemSection.put("name", item.containerName);
            itemSection.put("path", item.containerPath);
            itemSection.put("data-source", item.dataSourceName);
        }

    }

    public void setContainerInfo(DBNDatabaseNode node) {
        setContainerText(null);
        if (node == null) {
            containerIcon.setImage(DBeaverIcons.getImage(DBIcon.TYPE_UNKNOWN));
            containerNameCombo.select(-1);
            return;
        }
        HistoryItem item = addNodeToHistory(node);
        containerIcon.setImage(DBeaverIcons.getImage(node.getNodeIconDefault()));

        moveHistoryItemToBeginning(item);
    }

    public void setContainerText(@Nullable String text) {
        containerHintOverride = CommonUtils.isEmpty(text) ? null : text;
        if (!containerNameCombo.isDisposed()) {
            containerNameCombo.redraw();
        }
    }

    protected abstract void setSelectedNode(@NotNull DBNDatabaseNode node);

    @Nullable
    protected abstract DBNNode getSelectedNode();
}
