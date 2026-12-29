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
package org.jkiss.dbeaver.ui.controls.resultset.panel.references;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.ControlContribution;
import org.eclipse.jface.action.IContributionManager;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNUtils;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.virtual.DBVEntity;
import org.jkiss.dbeaver.model.virtual.DBVUtils;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CSmartCombo;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.navigator.NavigatorUtils;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;

class ReferencesResultsContainer implements IResultSetContainer {

    private static final Log log = Log.getLog(ReferencesResultsContainer.class);
    private static final String V_PROP_ACTIVE_ASSOCIATIONS = "ref-panel-associations";

    private final IResultSetController parentController;
    private final ResultSetViewer dataViewer;
    private final ControlContribution keySelector = new ReferenceSelector();
    private final ActionContributionItem openItem;
    @Nullable
    private CSmartCombo<ReferenceKey> fkCombo;

    private DBSDataContainer parentDataContainer;

    /**
     * Full name of the latest parentDataContainer. It is used for detection if the underlying data container has changed.
     * See <a href="https://github.com/dbeaver/dbeaver/issues/11201">this ticket.</a>
     *
     */
    @Nullable
    private String parentContainerFullName;

    private DBSDataContainer dataContainer;

    private List<ReferenceKey> referenceKeys = List.of();
    private ReferenceKey activeReferenceKey;

    private List<ResultSetRow> lastSelectedRows;

    ReferencesResultsContainer(@NotNull Composite parent, @NotNull IResultSetController parentController) {
        this.parentController = parentController;
        this.dataViewer = new ResultSetViewer(parent, parentController.getSite(), this);
        this.openItem = new ActionContributionItem(new Action(
            ResultSetMessages.refs_open_target, DBeaverIcons.getImageDescriptor(DBIcon.TREE_TABLE)
        ) {
            @Override
            public void run() {
                if (activeReferenceKey == null || activeReferenceKey.targetEntity == null) {
                    return;
                }
                DBSEntity target = activeReferenceKey.targetEntity;
                UIUtils.runUIJob("Open object editor", monitor -> {
                    final DBNDatabaseNode node = DBNUtils.getNodeByObject(monitor, target, true);
                    if (node != null) {
                        NavigatorUtils.openNavigatorNode(node, UIUtils.getActiveWorkbenchWindow());
                    }
                });
            }
        });
        openItem.getAction().setToolTipText(ResultSetMessages.refs_open_target_tip);
        openItem.setMode(ActionContributionItem.MODE_FORCE_TEXT);
    }

    void contributeActions(@NotNull IContributionManager manager) {
        manager.add(keySelector);
        manager.add(openItem);
    }

    private class ReferenceSelector extends ControlContribution {
        ReferenceSelector() {
            super("referenceSelector");
        }

        @NotNull
        @Override
        protected Control createControl(@NotNull Composite parent) {
            var combo = new CSmartCombo<ReferenceKey>(parent, SWT.BORDER | SWT.DROP_DOWN | SWT.READ_ONLY, new RefKeyLabelProvider());
            fkCombo = combo;
            CSSUtils.setExcludeFromStyling(combo);
            UIUtils.installAndUpdateMainFont(combo);
            fillKeysCombo();
            combo.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                activeReferenceKey = combo.getSelectedItem();
                if (activeReferenceKey == null) {
                    return;
                }
                refreshKeyValues(true);

                // Save active keys in virtual entity props
                {
                    DBVEntity vEntityOwner = DBVUtils.getVirtualEntity(parentDataContainer, true);
                    if (vEntityOwner != null) {
                        List<Map<String, Object>> activeAssociations = new ArrayList<>();
                        activeAssociations.add(activeReferenceKey.createMemo());
                        Object curActiveAssociations = vEntityOwner.getProperty(V_PROP_ACTIVE_ASSOCIATIONS);
                        if (!CommonUtils.equalObjects(curActiveAssociations, activeAssociations)) {
                            vEntityOwner.setProperty(V_PROP_ACTIVE_ASSOCIATIONS, activeAssociations);
                            vEntityOwner.persistConfiguration();
                        }
                    }
                }
            }));
            Listener resize = e -> update();
            parent.addListener(SWT.Resize, resize);
            combo.addDisposeListener(e -> parent.removeListener(SWT.Resize, resize));
            return combo;
        }

        @Override
        protected int computeWidth(@NotNull Control control) {
            ToolBar toolbar = (ToolBar) control.getParent();
            int width = toolbar.getClientArea().width;
            for (ToolItem item : toolbar.getItems()) {
                if (item.getControl() != control) {
                    width -= item.getWidth();
                }
            }
            return Math.max(1, width);
        }
    }

    public ReferenceKey getActiveReferenceKey() {
        return activeReferenceKey;
    }

    @Nullable
    @Override
    public DBPProject getProject() {
        DBSDataContainer dataContainer = getDataContainer();
        return dataContainer == null || dataContainer.getDataSource() == null ? null : dataContainer.getDataSource().getContainer().getProject();
    }

    @Nullable
    @Override
    public DBCExecutionContext getExecutionContext() {
        return DBUtils.getDefaultContext(dataContainer, false);
    }

    @Override
    public IResultSetController getResultSetController() {
        return dataViewer;
    }

    @Override
    public DBSDataContainer getDataContainer() {
        return this.dataContainer;
    }

    @Override
    public boolean isReadyToRun() {
        return true;
    }

    @Override
    public void openNewContainer(DBRProgressMonitor monitor, @NotNull DBSDataContainer dataContainer, @NotNull DBDDataFilter newFilter) {

    }

    @Override
    public IResultSetDecorator createResultSetDecorator() {
        return new ReferencesResultsDecorator(this);
    }

    @NotNull
    public Composite getControl() {
        return dataViewer.getControl();
    }

    void refreshReferences(boolean force) {
        dataViewer.resetHistory();
        DBSDataContainer newParentContainer = parentController.getDataContainer();
        if (newParentContainer != parentDataContainer || !Objects.equals(getDataContainerFullName(newParentContainer), parentContainerFullName)) {
            refreshReferenceKeyList();
        } else if (dataContainer != null) {
            refreshKeyValues(force);
        }
    }

    @Nullable
    private static String getDataContainerFullName(@Nullable DBSDataContainer dataContainer) {
        if (dataContainer == null) {
            return null;
        }
        return DBUtils.getObjectFullName(dataContainer, DBPEvaluationContext.DDL);
    }

    /**
     * Load list of referencing keys
     */
    private void refreshReferenceKeyList() {
        UIUtils.syncExec(() -> {
            activeReferenceKey = null;
            referenceKeys = List.of();
            dataViewer.clearData(false);
            fillKeysCombo();
            dataViewer.showEmptyPresentation();
        });
        List<DBDAttributeBinding> visibleAttributes = parentController.getModel().getVisibleAttributes();
        if (visibleAttributes.isEmpty()) {
            return;
        }

        parentDataContainer = parentController.getDataContainer();
        parentContainerFullName = getDataContainerFullName(parentDataContainer);
        if (parentDataContainer == null) {
            return;
        }

        Set<DBSEntity> allEntities = new LinkedHashSet<>();
        Collection<DBSEntityAttribute> entityAttributes = new HashSet<>();
        for (DBDAttributeBinding attr : visibleAttributes) {
            DBSEntityAttribute entityAttribute = attr.getEntityAttribute();
            if (entityAttribute != null) {
                entityAttributes.add(entityAttribute);
                allEntities.add(entityAttribute.getParentObject());
            }
        }
        if (allEntities.isEmpty() && parentDataContainer instanceof DBSEntity) {
            allEntities.add((DBSEntity) parentDataContainer);
        }

        List<ReferenceKeyMemo> refKeyMemos = new ArrayList<>();
        {
            DBVEntity vEntityOwner = DBVUtils.getVirtualEntity(parentDataContainer, false);
            if (vEntityOwner != null) {
                Object activeAssociations = vEntityOwner.getProperty(V_PROP_ACTIVE_ASSOCIATIONS);
                if (activeAssociations instanceof Collection<?> collection) {
                    for (Object refKeyMemoMap : collection) {
                        if (refKeyMemoMap instanceof Map map) {
                            refKeyMemos.add(new ReferenceKeyMemo(map));
                        }
                    }
                }
            }
        }

        if (!allEntities.isEmpty()) {
            DBSDataContainer source = parentDataContainer;
            new AbstractJob("Load reference keys") {
                @NotNull
                @Override
                protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                    monitor.beginTask("Load references", allEntities.size());
                    try {
                        List<ReferenceKey> refs = new ArrayList<>();
                        for (DBSEntity entity : allEntities) {
                            monitor.subTask(entity.getName());
                            if (entity instanceof DBVEntity) {
                                // Skip virtual entities
                                continue;
                            }
                            // Foreign keys
                            Collection<? extends DBSEntityAssociation> associations = DBVUtils.getAllAssociations(monitor, entity);
                            for (DBSEntityAssociation association : associations) {
                                if (!(association instanceof DBSEntityReferrer entityReferrer)) {
                                    continue;
                                }
                                List<? extends DBSEntityAttributeRef> attributeRefs = entityReferrer.getAttributeReferences(monitor);
                                if (attributeRefs == null) {
                                    continue;
                                }
                                Collection<DBSEntityAttribute> attributes = new HashSet<>();
                                for (DBSEntityAttributeRef attributeRef: attributeRefs) {
                                    DBSEntityAttribute entityAttribute = attributeRef.getAttribute();
                                    if (entityAttribute != null) {
                                        attributes.add(entityAttribute);
                                    }
                                }
                                if (!attributes.isEmpty() && entityAttributes.containsAll(attributes)) {
                                    refs.add(new ReferenceKey(
                                        monitor,
                                        false,
                                        association.getAssociatedEntity(),
                                        association,
                                        attributeRefs
                                    ));
                                }
                            }

                            // References
                            Collection<? extends DBSEntityAssociation> references = DBVUtils.getAllReferences(monitor, entity);
                            {
                                for (DBSEntityAssociation assoc : references) {
                                    if (assoc instanceof DBSEntityReferrer) {
                                        List<? extends DBSEntityAttributeRef> attrs = ((DBSEntityReferrer) assoc).getAttributeReferences(monitor);
                                        if (!CommonUtils.isEmpty(attrs)) {
                                            ReferenceKey referenceKey = new ReferenceKey(monitor, true, entity, assoc, attrs);
                                            refs.add(referenceKey);
                                        }
                                    }
                                }
                            }
                            monitor.worked(1);
                        }
                        ReferenceKey selectedKey = refs.stream()
                            .filter(key -> refKeyMemos.stream().anyMatch(key::matches))
                            .findFirst()
                            .orElse(refs.isEmpty() ? null : refs.getFirst());
                        UIUtils.syncExec(() -> {
                            if (getControl().isDisposed() || parentDataContainer != source) {
                                return;
                            }
                            referenceKeys = refs;
                            activeReferenceKey = selectedKey;
                            fillKeysCombo();
                            if (activeReferenceKey != null) {
                                refreshKeyValues(true);
                            }
                        });
                    } catch (DBException e) {
                        log.debug("Error reading references", e);
                        // Do not show errors. References or FKs may be unsupported by current database
                    } finally {
                        monitor.done();
                    }
                    return Status.OK_STATUS;
                }
            }.schedule();
        }
    }

    private void fillKeysCombo() {
        if (fkCombo == null || fkCombo.isDisposed()) {
            return;
        }
        fkCombo.removeAll();
        if (referenceKeys.isEmpty()) {
            fkCombo.addItem(null);
        }
        for (ReferenceKey key : referenceKeys) {
            fkCombo.addItem(key);
            if (key == activeReferenceKey) {
                fkCombo.select(key);
            }
        }
    }

    /**
     * Refresh data
     */
    private void refreshKeyValues(boolean force) {
        if (activeReferenceKey == null) {
            //log.error("No active reference key");
            return;
        }
        new AbstractJob("Read references") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                try {
                    DBSEntity realEntity = DBVUtils.getRealEntity(monitor, activeReferenceKey.refEntity);
                    if (!(realEntity instanceof DBSDataContainer)) {
                        log.error("Referencing entity is not a data container");
                        return Status.OK_STATUS;
                    }
                    dataContainer = (DBSDataContainer) realEntity;

                    List<ResultSetRow> selectedRows = parentController.getSelection().getSelectedRows();
                    if (!force && CommonUtils.equalObjects(lastSelectedRows, selectedRows)) {
                        return Status.OK_STATUS;
                    }
                    lastSelectedRows = selectedRows;
                    if (selectedRows.isEmpty()) {
                        UIUtils.asyncExec(() -> {
                            dataViewer.clearData(false);
                            dataViewer.showEmptyPresentation();
                        });
                    } else {
                        if (activeReferenceKey.isReference) {
                            dataViewer.navigateReference(
                                monitor,
                                parentController.getModel(),
                                activeReferenceKey.refAssociation,
                                selectedRows,
                                false);
                        } else {
                            dataViewer.navigateAssociation(
                                monitor,
                                parentController.getModel(),
                                activeReferenceKey.refAssociation,
                                selectedRows, false);

                        }
                    }
                } catch (Exception e) {
                    return GeneralUtils.makeExceptionStatus(e);
                }
                return Status.OK_STATUS;
            }
        }.schedule();
    }

    static class ReferenceKey {
        private final boolean isReference;
        private final DBSEntity refEntity;
        private final DBSEntityAssociation refAssociation;
        private final List<? extends DBSEntityAttributeRef> refAttributes;
        private DBSEntity targetEntity;

        ReferenceKey(DBRProgressMonitor monitor, boolean isReference, DBSEntity refEntity, DBSEntityAssociation refAssociation, List<? extends DBSEntityAttributeRef> refAttributes) {
            this.isReference = isReference;
            this.refEntity = refEntity;
            this.refAssociation = refAssociation;
            this.refAttributes = refAttributes;

            if (refAssociation != null) {
                if (isReference) {
                    targetEntity = refAssociation.getParentObject();
                } else {
                    DBSEntityConstraint refConstraint = refAssociation.getReferencedConstraint();
                    if (refConstraint != null) {
                        targetEntity = refConstraint.getParentObject();
                    }
                }
            }
            if (targetEntity instanceof DBVEntity entity) {
                try {
                    DBSEntity realEntity = entity.getRealEntity(monitor);
                    if (realEntity != null) {
                        targetEntity = realEntity;
                    }
                } catch (DBException e) {
                    log.error(e);
                }
            }
        }

        public boolean isReference() {
            return isReference;
        }

        boolean matches(ReferenceKeyMemo memo) {
            return isReference == memo.isReference &&
                CommonUtils.equalObjects(DBUtils.getObjectFullName(refEntity, DBPEvaluationContext.UI), memo.refEntityName) &&
                CommonUtils.equalObjects(refAssociation.getName(), memo.refAssociationName);
        }

        Map<String, Object> createMemo() {
            Map<String, Object> memo = new LinkedHashMap<>();
            memo.put("ref", isReference);
            memo.put("entity", DBUtils.getObjectFullName(refEntity, DBPEvaluationContext.UI));
            memo.put("name", refAssociation.getName());
            return memo;
        }
    }

    static class ReferenceKeyMemo {
        final boolean isReference;
        final String refEntityName;
        final String refAssociationName;

        ReferenceKeyMemo(Map<String, Object> map) {
            this.isReference = CommonUtils.toBoolean(map.get("ref"));
            this.refEntityName = CommonUtils.toString(map.get("entity"));
            this.refAssociationName = CommonUtils.toString(map.get("name"));
        }
    }

    private class RefKeyLabelProvider extends LabelProvider {

        @Override
        public Image getImage(Object element) {
            if (element == null) {
                return DBeaverIcons.getImage(DBIcon.TREE_ASSOCIATION);
            }
            ReferenceKey key = (ReferenceKey) element;
            return DBeaverIcons.getImage(
                key.isReference ? UIIcon.ARROW_LEFT_ALL : UIIcon.ARROW_RIGHT_ALL);
        }

        @Override
        public String getText(Object element) {
            if (element == null) {
                return ResultSetMessages.refs_no_refs_text;
            }
            ReferenceKey key = (ReferenceKey) element;
            String title = "";
            DBSObject targetEntity = key.targetEntity;
            if (targetEntity != null && key.refAssociation != null) {
                title = targetEntity.getName() + " (" + key.refAssociation.getName() + ")";
                if (parentController.getDataContainer() != null && parentController.getDataContainer().getDataSource() != targetEntity.getDataSource()) {
                    title += " [" + targetEntity.getDataSource().getContainer().getName() + "]";
                }
            }
            return title;
        }

    }

}
