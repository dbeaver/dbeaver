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
package org.jkiss.dbeaver.ui.editors.data;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.viewers.SelectionChangedEvent;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.IActionBars;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.contexts.IContextActivation;
import org.eclipse.ui.contexts.IContextService;
import org.eclipse.ui.part.MultiPageEditorPart;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.data.resultset.ResultSetSaveSettings;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DataEditorFeatures;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.editors.AbstractDatabaseObjectEditor;
import org.jkiss.dbeaver.ui.editors.entity.IEntityDataEditor;
import org.jkiss.dbeaver.ui.navigator.actions.NavigatorHandlerObjectOpen;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.util.Collections;
import java.util.Map;

/**
 * AbstractDataEditor
 */
public abstract class AbstractDataEditor<OBJECT_TYPE extends DBSObject> extends AbstractDatabaseObjectEditor<OBJECT_TYPE>
    implements IResultSetContainer,IResultSetListener,IEntityDataEditor
{
    private static final Log log = Log.getLog(AbstractDataEditor.class);

    private ResultSetViewer resultSetView;
    private boolean loaded = false;
    //private boolean running = false;
    private Composite parent;
    private DBPProject project;
    private IContextActivation rscContext;
    private boolean initialFocusPending = true;

    @Override
    public void createPartControl(Composite parent)
    {
        this.parent = parent;
        // Cache project here. It may be inaccessible thru db object in case of later disconnect
        this.project = getDatabaseObject().getDataSource().getContainer().getProject();
    }

    @Override
    public void activatePart()
    {
        createResultSetView();

        if (!loaded && !isSuspendDataQuery()) {
            if (isReadyToRun()) {
                DataEditorFeatures.DATA_EDIT_OPEN.use(
                    Map.of("objectType", getDatabaseObject().getClass().getSimpleName())
                );

                resultSetView.setStatus(getDataQueryMessage());
                refreshWithFilters();
                loaded = true;
            }
        }
        rscContext = PlatformUI.getWorkbench().getService(IContextService.class).activateContext(IResultSetController.RESULTS_CONTEXT_ID);
        //resultSetView.setSelection(resultSetView.getSelection());
    }

    @Override
    public void deactivatePart()
    {
        if (rscContext != null) {
            PlatformUI.getWorkbench().getService(IContextService.class).deactivateContext(rscContext);
            rscContext = null;
        }
        // The initial focus applies only to the first opening of the editor
        initialFocusPending = false;
        super.deactivatePart();
    }


    protected abstract DBDDataFilter getEditorDataFilter();

    protected abstract boolean isSuspendDataQuery();

    protected abstract String getDataQueryMessage();

    private void createResultSetView()
    {
        if (resultSetView == null) {
            resultSetView = new ResultSetViewer(parent, getSite(), this);
            resultSetView.addListener(this);
            parent.layout();
            resultSetView.getControl().setFocus();

            // Set selection provider from resultset
            getSite().setSelectionProvider(resultSetView);
        }
    }

    @Override
    public void dispose() {
        if (resultSetView != null) {
            resultSetView.removeListener(this);
            resultSetView = null;
        }
        super.dispose();
    }

    @NotNull
    @Override
    public DBPProject getProject() {
        return project;
    }

    @Nullable
    @Override
    public ResultSetViewer getResultSetController()
    {
        return resultSetView;
    }

    @Override
    public boolean isReadyToRun()
    {
        return true;
    }

    @Override
    public void openNewContainer(DBRProgressMonitor monitor, @NotNull DBSDataContainer dataContainer, @NotNull DBDDataFilter newFilter) {
        final DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext == null) {
            log.error("Can't open new container - not execution context found");
            return;
        }

        final DBNDatabaseNode targetNode = DBWorkbench.getPlatform().getNavigatorModel().getNodeByObject(monitor, dataContainer, false);
        if (targetNode == null) {
            UIUtils.showMessageBox(null, ResultSetMessages.error_open_link_title,
                NLS.bind(ResultSetMessages.error_navigator_node_not_found, DBUtils.getObjectFullName(dataContainer, DBPEvaluationContext.UI)), SWT.ICON_ERROR);
            return;
        }

        openNewDataEditor(targetNode, newFilter);
    }

    @Override
    public IResultSetDecorator createResultSetDecorator() {
        return new QueryResultsDecorator();
    }

    public static void openNewDataEditor(DBNDatabaseNode targetNode, DBDDataFilter newFilter) {
        openNewDataEditor(targetNode, newFilter, true);
    }

    public static void openNewDataEditor(@NotNull DBNDatabaseNode targetNode, @Nullable DBDDataFilter newFilter, boolean reuseEditor) {
        UIUtils.asyncExec(() -> {
            IEditorPart entityEditor = NavigatorHandlerObjectOpen.openEntityEditor(
                targetNode,
                DatabaseDataEditor.class.getName(),
                null,
                Collections.singletonMap(DatabaseDataEditor.ATTR_DATA_FILTER, newFilter),
                UIUtils.getActiveWorkbenchWindow(),
                true,
                false,
                reuseEditor);

            if (newFilter != null && entityEditor instanceof MultiPageEditorPart) {
                Object selectedPage = ((MultiPageEditorPart) entityEditor).getSelectedPage();
                if (selectedPage instanceof IResultSetContainer) {
                    ResultSetViewer rsv = (ResultSetViewer) ((IResultSetContainer) selectedPage).getResultSetController();
                    if (rsv != null && !rsv.isRefreshInProgress() && !newFilter.equals(rsv.getModel().getDataFilter())) {
                        // Set filter directly
                        rsv.refreshWithFilter(newFilter);
                    }
                }
            }
        });
    }

    @Override
    public void setFocus()
    {
        createResultSetView();
        if (resultSetView != null && initialFocusPending && isFilterInitialFocus() && resultSetView.focusFilterPanel()) {
            refreshActions();
            return;
        }
        if (resultSetView != null && !resultSetView.getActivePresentation().getControl().isDisposed()) {
            resultSetView.getActivePresentation().getControl().setFocus();
        }

        refreshActions();
    }

    private static boolean isFilterInitialFocus() {
        return ResultSetInitialFocus.fromString(
            DBWorkbench.getPlatform().getPreferenceStore().getString(ResultSetPreferences.RESULT_SET_INITIAL_FOCUS)
        ) == ResultSetInitialFocus.FILTER;
    }

    private void refreshActions() {
        IActionBars actionBars = getEditorSite().getActionBars();
        actionBars.updateActionBars();
    }

    @Override
    public boolean isDirty()
    {
        return resultSetView != null && !resultSetView.getControl().isDisposed() && resultSetView.isDirty();
    }

    @Override
    public void doSave(IProgressMonitor monitor)
    {
        if (resultSetView != null && resultSetView.isDirty()) {
            if (!resultSetView.applyChanges(RuntimeUtils.makeMonitor(monitor), new ResultSetSaveSettings())) {
                monitor.setCanceled(true);
            }
        }
    }

    @Override
    public void handleResultSetLoad() {
        refreshActions();
    }

    @Override
    public void handleResultSetChange()
    {
        firePropertyChange(IEditorPart.PROP_DIRTY);
    }

    @Override
    public void handleResultSetSelectionChange(SelectionChangedEvent event) {
        // No actions
    }

    @Override
    public <T> T getAdapter(Class<T> adapter)
    {
        if (resultSetView != null) {
            if (adapter == IResultSetController.class || adapter == ResultSetViewer.class) {
                return adapter.cast(resultSetView);
            }
            T res = resultSetView.getAdapter(adapter);
            if (res != null) {
                return res;
            }
        }
        return null;//super.getAdapter(adapter);
    }

    @Override
    public RefreshResult refreshPart(Object source, boolean force) {
        if (force && resultSetView != null && resultSetView.hasData() && !resultSetView.isRefreshInProgress()) {
            refreshWithFilters();
            return RefreshResult.REFRESHED;
        }
        return RefreshResult.IGNORED;
    }

    private void refreshWithFilters() {
        DBDDataFilter dataFilter = getEditorDataFilter();
        if (dataFilter == null) {
            resultSetView.refresh();
        } else {
            resultSetView.refreshWithFilter(dataFilter);
        }
    }

    @Override
    public boolean isActiveTask() {
        return resultSetView.isRefreshInProgress();
    }

}
