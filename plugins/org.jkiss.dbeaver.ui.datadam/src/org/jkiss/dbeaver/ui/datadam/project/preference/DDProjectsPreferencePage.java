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
package org.jkiss.dbeaver.ui.datadam.project.preference;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.service.web.DDDamService;
import com.dbeaver.datadam.share.api.model.DDSharedProject;
import com.dbeaver.datadam.sso.api.DDPermissionIds;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.ControlEnableState;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.*;
import org.eclipse.jface.window.Window;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.app.DBPPlatformDesktop;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPProjectListener;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.LocalProjectInfo;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithResult;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CInfoLabel;
import org.jkiss.dbeaver.ui.datadam.DDAccountStatus;
import org.jkiss.dbeaver.ui.datadam.DDIntegrationPreferenceState;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIIcons;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectConflictResolver;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectEditDialog;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager.ProjectJobBatchResult;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectView;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.actions.ProjectDeletedAction;
import org.jkiss.dbeaver.ui.dialogs.StandardErrorDialog;
import org.jkiss.dbeaver.ui.preferences.AbstractPrefPage;
import org.jkiss.dbeaver.utils.PrefUtils;

import java.lang.reflect.InvocationTargetException;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

public class DDProjectsPreferencePage extends AbstractPrefPage implements IWorkbenchPreferencePage {
    private static final Log log = Log.getLog(DDProjectsPreferencePage.class);
    public static final String PAGE_ID = "org.jkiss.dbeaver.preferences.synchronization.projects";
    private static final String PLUGIN_ID = "org.jkiss.dbeaver.ui.datadam";
    private static final String PREF_SHOW_REMOTE_PROJECTS = "datadam.projects.showRemoteProjects";
    private static final int MIN_VISIBLE_ROWS = 6;
    private static final int MAX_VISIBLE_ROWS = 12;

    private final DDProjectUIManager uiManager = DDProjectUIManager.getInstance();
    private final DDProjectConflictResolver conflictResolver = new DDProjectConflictResolver(uiManager);
    private final DBDamKeyBundleService keyBundles = DBDamKeyBundleService.getInstance();
    private final DBDamSettingsStore settingsStore = DBDamSettingsStore.getInstance();
    private final DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private Composite content;
    private Composite settingsContent;
    private Control integrationHelp;
    @Nullable
    private DDIntegrationPreferenceState integrationState;
    private final Runnable integrationListener = this::updateIntegrationEnabled;
    @Nullable
    private ControlEnableState contentEnableState;
    private DDEncryptionKeysSection keysSection;
    private Button streamSyncCheck;
    private final DDAccountStatus accountStatus = DDAccountStatus.getInstance();
    private final Runnable permissionListener = this::permissionsChanged;
    private boolean streamSyncEnabled;
    @Nullable
    private Boolean pendingStreamSyncEnabled;
    @Nullable
    private Boolean pendingShowRemote;
    private Label projectsDescription;
    @Nullable
    private DBDamKeyBundleService.BundleState displayedKeys;
    private TableViewer viewer;
    @Nullable
    private Color tableForeground;
    @Nullable
    private Color tableBackground;
    private Button showRemote;
    private ToolBarManager actionsToolbar;
    private Action editAction;
    private Action syncAction;
    private Action unbindAction;
    private Button connectButton;
    private Button syncAllButton;
    private Button importAllButton;
    private ActionContributionItem unbindItem;
    private boolean operationRunning;
    @Nullable
    private AbstractJob projectRefreshJob;
    private boolean projectRefreshPending;
    private boolean loadingProjects;
    private long projectRefreshVersion;
    private final DBPProjectListener projectListener = new DBPProjectListener() {
        @Override
        public void handleProjectVisibilityChange() {
            UIUtils.asyncExec(() -> {
                if (isIntegrationEnabled() && viewer != null && !viewer.getControl().isDisposed()) {
                    projectRefreshVersion++;
                    projectRefreshPending = true;
                    scheduleProjectRefresh();
                }
            });
        }
    };
    private final DBDamSettingsStore.Listener settingsListener = settings -> UIUtils.asyncExec(() -> {
        if (streamSyncCheck != null && !streamSyncCheck.isDisposed()) {
            showStreamSyncStatus(settings);
        }
    });

    public DDProjectsPreferencePage() {
        noDefaultButton();
    }

    @Override
    public void init(@NotNull IWorkbench workbench) {
        // No workbench state to initialize.
    }

    @NotNull
    @Override
    protected Control createPreferenceContent(@NotNull Composite parent) {
        content = UIUtils.createPlaceholder(parent, 1);
        content.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        ((GridLayout) content.getLayout()).verticalSpacing = 10;
        integrationState = DDIntegrationPreferenceState.get(parent.getShell());
        integrationHelp = new CInfoLabel(
            content, DDTrackingUIMessages.projects_enable_integration, DBIcon.SMALL_INFO, 480);
        settingsContent = UIUtils.createPlaceholder(content, 1);
        settingsContent.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        projectsDescription = DDUIUtils.create(settingsContent, DDTrackingUIMessages.projects_page_description,
            DDTrackingUIMessages.projects_page_about_link, DDUIUtils.getDocumentationUrl("Shared-Projects"));
        keysSection = new DDEncryptionKeysSection(
            settingsContent, this::refreshKeys, this::reloadAfterConnection, this::keepContentDisabled, this::showError);

        streamSyncCheck = UIUtils.createCheckbox(settingsContent, DDTrackingUIMessages.projects_stream_sync_checkbox,
            DDTrackingUIMessages.projects_stream_sync_description, false, 1);
        streamSyncCheck.setEnabled(false);
        streamSyncCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            pendingStreamSyncEnabled = streamSyncCheck.getSelection();
            showStreamSyncStatus(settingsStore.getSettings());
        }));

        Composite projectsSection = UIUtils.createPlaceholder(settingsContent, 1);
        GridData projectsLayout = new GridData(SWT.FILL, SWT.FILL, true, true);
        projectsLayout.verticalIndent = 3;
        projectsSection.setLayoutData(projectsLayout);
        Composite controlsRow = UIUtils.createComposite(projectsSection, 1);
        controlsRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        showRemote = new Button(controlsRow, SWT.CHECK);
        showRemote.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, true, false));
        showRemote.setText(DDTrackingUIMessages.projects_show_remote);
        showRemote.setSelection(DBWorkbench.getPlatform().getPreferenceStore().getBoolean(PREF_SHOW_REMOTE_PROJECTS));
        showRemote.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            pendingShowRemote = showRemote.getSelection();
            viewer.refresh();
            updateTableHeight();
            updateSelectionActions();
        }));
        actionsToolbar = new ToolBarManager(SWT.FLAT | SWT.VERTICAL);
        editAction = toolbarAction(DDTrackingUIMessages.projects_edit, UIIcon.EDIT, this::editProject);
        syncAction = toolbarAction(DDTrackingUIMessages.projects_sync, DDTrackingUIIcons.PROJECT_SYNC, this::syncSelected);
        unbindAction = toolbarAction(
            DDTrackingUIMessages.projects_disconnect, DDTrackingUIIcons.PROJECT_DISCONNECT, this::unbindSelected);
        unbindItem = new ActionContributionItem(unbindAction);
        actionsToolbar.add(editAction);
        actionsToolbar.add(syncAction);
        actionsToolbar.add(unbindItem);
        Composite buttonsRow = UIUtils.createComposite(projectsSection, 3);
        buttonsRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        connectButton = UIUtils.createPushButton(buttonsRow, DDTrackingUIMessages.projects_connect, null,
            SelectionListener.widgetSelectedAdapter(e -> connectProject()));
        syncAllButton = UIUtils.createPushButton(buttonsRow, DDTrackingUIMessages.projects_sync_all, null,
            SelectionListener.widgetSelectedAdapter(e -> syncAll()));
        importAllButton = UIUtils.createPushButton(buttonsRow, DDTrackingUIMessages.projects_import_all, null,
            SelectionListener.widgetSelectedAdapter(e -> importAll()));
        importAllButton.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));

        Composite tableRow = UIUtils.createComposite(projectsSection, 2);
        tableRow.setLayoutData(new GridData(SWT.FILL, SWT.BEGINNING, true, false));
        viewer = new TableViewer(tableRow, SWT.MULTI | SWT.FULL_SELECTION | SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
        Table table = viewer.getTable();
        table.setHeaderVisible(true);
        GridData tableData = new GridData(SWT.FILL, SWT.BEGINNING, true, false);
        tableData.heightHint = table.getHeaderHeight() + MIN_VISIBLE_ROWS * table.getItemHeight()
            + 2 * table.getBorderWidth();
        table.setLayoutData(tableData);
        actionsToolbar.createControl(tableRow).setLayoutData(new GridData(SWT.BEGINNING, SWT.BEGINNING, false, false));
        viewer.setContentProvider(ArrayContentProvider.getInstance());
        viewer.addFilter(new ViewerFilter() {
            @Override
            public boolean select(@NotNull Viewer viewer, @Nullable Object parentElement, @NotNull Object element) {
                return showRemote.getSelection() || ((DDProjectView) element).localProject() != null;
            }
        });
        addNameColumn();
        addColumn(
            DDTrackingUIMessages.projects_description, 180,
            row -> row.description() == null ? "" : row.description(), null
        );
        addColumn(DDTrackingUIMessages.projects_status, 175, this::statusText, this::statusIcon);
        addColumn(
            DDTrackingUIMessages.projects_last_revision, 170,
            row -> row.lastSyncTime() == null ? "—" : dateFormatter.format(row.lastSyncTime()), null
        );
        viewer.addSelectionChangedListener(e -> updateSelectionActions());

        settingsStore.addListener(settingsListener);
        DBPPlatformDesktop.getInstance().getWorkspace().addProjectListener(projectListener);
        integrationState.addListener(integrationListener);
        accountStatus.addListener(permissionListener);
        updateIntegrationEnabled();
        return content;
    }

    @Override
    public void setVisible(boolean visible) {
        super.setVisible(visible);
        if (visible && viewer != null && !viewer.getControl().isDisposed()) {
            updateIntegrationEnabled();
            updateApplyButton();
            UIUtils.asyncExec(() -> {
                if (!viewer.getControl().isDisposed() && content.isVisible() && isIntegrationEnabled()) {
                    refreshKeys();
                }
            });
        }
    }

    @Override
    public boolean performOk() {
        if (!isIntegrationEnabled()) {
            discardPendingChanges();
            return super.performOk();
        }
        if (pendingStreamSyncEnabled != null) {
            boolean enabled = pendingStreamSyncEnabled;
            AbstractJob updateJob = DDUIUtils.createRpcJob("Update DataDam project stream sync setting",
                DDDamService.SERVICE_ID, DDDamService.class,
                service -> {
                    var session = DBDamSessionService.getInstance();
                    var settings = service.setDamSetting(session.getClientDamId(), DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC,
                        Boolean.toString(enabled));
                    settingsStore.updateSettings(settings);
                    return settings;
                }, ignored -> {}, error -> showError(DDTrackingUIMessages.projects_stream_sync_update_failed, error));
            try {
                if (!DDUIUtils.runRpcJobWithProgress(updateJob).isOK()) {
                    return false;
                }
            } catch (InvocationTargetException e) {
                showError(DDTrackingUIMessages.projects_stream_sync_update_failed, e.getTargetException());
                return false;
            }
            pendingStreamSyncEnabled = null;
        }
        if (pendingShowRemote != null) {
            DBPPreferenceStore store = DBWorkbench.getPlatform().getPreferenceStore();
            store.setValue(PREF_SHOW_REMOTE_PROJECTS, pendingShowRemote);
            PrefUtils.savePreferenceStore(store);
            pendingShowRemote = null;
        }
        showStreamSyncStatus(settingsStore.getSettings());
        return super.performOk();
    }

    private void updateIntegrationEnabled() {
        if (integrationState == null) {
            return;
        }
        boolean enabled = isIntegrationEnabled();
        integrationHelp.setVisible(!enabled);
        ((GridData) integrationHelp.getLayoutData()).exclude = enabled;
        if (!enabled) {
            discardPendingChanges();
            projectRefreshVersion++;
            projectRefreshPending = false;
            if (projectRefreshJob != null) {
                projectRefreshJob.cancel();
                projectRefreshJob = null;
            }
            keysSection.suspend();
            if (contentEnableState == null) {
                contentEnableState = ControlEnableState.disable(settingsContent);
            }
        } else if (contentEnableState != null) {
            contentEnableState.restore();
            contentEnableState = null;
            if (content.isVisible()) {
                refreshKeys();
            }
        }
        content.layout(true, true);
        updateTableAppearance();
        updateApplyButton();
    }

    private boolean isIntegrationEnabled() {
        return integrationState != null && integrationState.isEnabled() && DDProductConfig.isIntegrationEnabled();
    }

    private void updateTableAppearance() {
        Table table = viewer.getTable();
        boolean enabled = contentEnableState == null && table.getEnabled();
        if (enabled) {
            if (tableForeground != null) {
                table.setForeground(tableForeground);
                table.setBackground(tableBackground);
                tableForeground = null;
                tableBackground = null;
            }
        } else {
            if (tableForeground == null) {
                tableForeground = table.getForeground();
                tableBackground = table.getBackground();
            }
            table.setForeground(table.getDisplay().getSystemColor(SWT.COLOR_WIDGET_DISABLED_FOREGROUND));
            table.setBackground(table.getDisplay().getSystemColor(SWT.COLOR_WIDGET_BACKGROUND));
        }
    }

    @Override
    protected void updateApplyButton() {
        super.updateApplyButton();
        Button applyButton = getApplyButton();
        if (applyButton != null && !applyButton.isDisposed() && content != null && !content.isDisposed() && content.isVisible()) {
            applyButton.setEnabled(applyButton.getEnabled() && isIntegrationEnabled()
                && keyBundles.getStatus() == DBDamKeyBundleService.Status.MATCHES_SESSION);
        }
    }

    private void discardPendingChanges() {
        if (pendingStreamSyncEnabled != null || pendingShowRemote != null) {
            pendingStreamSyncEnabled = null;
            pendingShowRemote = null;
            showStreamSyncStatus(settingsStore.getSettings());
        }
    }

    private void keepContentDisabled() {
        if (contentEnableState != null) {
            ControlEnableState.disable(settingsContent);
        }
    }

    @Override
    public void dispose() {
        if (integrationState != null) {
            integrationState.removeListener(integrationListener);
        }
        accountStatus.removeListener(permissionListener);
        DBPPlatformDesktop.getInstance().getWorkspace().removeProjectListener(projectListener);
        if (projectRefreshJob != null) {
            projectRefreshJob.cancel();
        }
        settingsStore.removeListener(settingsListener);
        if (actionsToolbar != null) {
            actionsToolbar.dispose();
        }
        if (keysSection != null) {
            keysSection.dispose();
        }
        super.dispose();
    }

    private void addNameColumn() {
        TableViewerColumn column = createColumn(DDTrackingUIMessages.projects_name, 220);
        column.setLabelProvider(new StyledCellLabelProvider() {
            @Override
            public void update(@NotNull ViewerCell cell) {
                DDProjectView project = (DDProjectView) cell.getElement();
                StyledString name = new StyledString(project.name());
                if (project.remoteProject() != null && project.localProject() != null
                    && !project.localProject().getName().equals(project.remoteProject().name())) {
                    name.append(" (" + project.remoteProject().name() + ")", StyledString.QUALIFIER_STYLER);
                }
                cell.setText(name.getString());
                cell.setStyleRanges(name.getStyleRanges());
                super.update(cell);
            }
        });
    }

    private void addColumn(
        @NotNull String title,
        int width,
        @NotNull Function<DDProjectView, String> text,
        @Nullable Function<DDProjectView, DBPImage> icon
    ) {
        TableViewerColumn column = createColumn(title, width);
        column.setLabelProvider(new ColumnLabelProvider() {
            @Override
            @NotNull
            public String getText(@NotNull Object element) {
                return text.apply((DDProjectView) element);
            }

            @Override
            @Nullable
            public Image getImage(@NotNull Object element) {
                DBPImage image = icon == null ? null : icon.apply((DDProjectView) element);
                return image == null ? null : DBeaverIcons.getImage(image);
            }
        });
    }

    @NotNull
    private TableViewerColumn createColumn(@NotNull String title, int width) {
        TableViewerColumn column = new TableViewerColumn(viewer, SWT.LEFT);
        column.getColumn().setText(title);
        column.getColumn().setWidth(width);
        return column;
    }

    @NotNull
    private Action toolbarAction(@NotNull String label, @Nullable DBPImage icon, @NotNull Runnable callback) {
        Action action = new Action(label) {
            @Override
            public void run() {
                callback.run();
            }
        };
        if (icon != null) {
            action.setImageDescriptor(DBeaverIcons.getImageDescriptor(icon));
        }
        action.setToolTipText(label);
        return action;
    }

    private void updateSelectionActions() {
        List<DDProjectView> selection = selectedRows();
        SelectionSyncAction syncAction = selectionSyncAction(selection);
        boolean available = !operationRunning && uiManager.isProjectSyncReady();
        editAction.setEnabled(available && selection.size() == 1 && selection.get(0).remoteProject() != null);
        this.syncAction.setEnabled(available && syncAction != SelectionSyncAction.NONE);
        boolean download = syncAction == SelectionSyncAction.DOWNLOAD;
        this.syncAction.setImageDescriptor(DBeaverIcons.getImageDescriptor(
            download ? DDTrackingUIIcons.IMPORT_PROJECT : DDTrackingUIIcons.PROJECT_SYNC));
        String syncLabel = download ? DDTrackingUIMessages.projects_download
            : streamSyncEnabled ? DDTrackingUIMessages.projects_push_changes : DDTrackingUIMessages.projects_sync;
        this.syncAction.setText(syncLabel);
        this.syncAction.setToolTipText(syncLabel);
        boolean selected = !selection.isEmpty();
        unbindAction.setEnabled(available && selected && selection.stream().allMatch(this::canUnbind));
        boolean showUnbind = !download;
        connectButton.setEnabled(available);
        boolean hasLocal = false;
        boolean hasRemote = false;
        for (var item : viewer.getTable().getItems()) {
            DDProjectView view = (DDProjectView) item.getData();
            hasLocal |= canSynchronize(view) || isMissingOnServer(view);
            hasRemote |= canImport(view);
        }
        syncAllButton.setEnabled(available && hasLocal);
        importAllButton.setEnabled(available && hasRemote);
        boolean showImportAll = !streamSyncEnabled && showRemote.getSelection();
        if (unbindItem.isVisible() != showUnbind) {
            unbindItem.setVisible(showUnbind);
            actionsToolbar.update(true);
            actionsToolbar.getControl().getParent().layout(true, true);
        }
        if (importAllButton.getVisible() != showImportAll) {
            importAllButton.setVisible(showImportAll);
            ((GridData) importAllButton.getLayoutData()).exclude = !showImportAll;
            content.layout(true, true);
        }
    }

    private void showStreamSyncStatus(@Nullable DDRemoteDamSettings settings) {
        boolean ready = uiManager.isProjectSyncReady();
        streamSyncEnabled = settings != null && ready
            && (pendingStreamSyncEnabled != null ? pendingStreamSyncEnabled
                : settings.isDamEnabled(DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC, false));
        streamSyncCheck.setSelection(streamSyncEnabled);
        streamSyncCheck.setEnabled(settings != null && ready && isIntegrationEnabled()
            && (!accountStatus.arePermissionsLoaded() || accountStatus.hasPermission(DDPermissionIds.SETTINGS_MANAGE)));
        showRemote.setSelection(streamSyncEnabled
            || (pendingShowRemote != null ? pendingShowRemote
                : DBWorkbench.getPlatform().getPreferenceStore().getBoolean(PREF_SHOW_REMOTE_PROJECTS)));
        showRemote.setEnabled(keyBundles.getStatus() == DBDamKeyBundleService.Status.MATCHES_SESSION && !streamSyncEnabled);
        syncAllButton.setText(streamSyncEnabled
            ? DDTrackingUIMessages.projects_push_changes : DDTrackingUIMessages.projects_sync_all);
        viewer.refresh();
        updateTableHeight();
        updateSelectionActions();
        keepContentDisabled();
        content.layout(true, true);
    }

    private void refreshKeys() {
        if (!isIntegrationEnabled()) {
            return;
        }
        var keys = keyBundles.getBundle();
        boolean present = keys.status() == DBDamKeyBundleService.Status.MATCHES_SESSION;
        keysSection.refresh();
        boolean ready = uiManager.isProjectSyncReady();
        projectsDescription.setText(ready
            ? DDTrackingUIMessages.projects_page_sync_help : DDTrackingUIMessages.projects_page_description);
        showRemote.setEnabled(present);
        viewer.getTable().setEnabled(present);
        content.layout(true, true);

        if (!Objects.equals(displayedKeys, keys)) {
            projectRefreshVersion++;
            displayedKeys = keys;
            pendingStreamSyncEnabled = null;
            if (present) {
                loadProjects();
            } else {
                viewer.setInput(List.of());
                updateTableHeight();
            }
        }
        showStreamSyncStatus(settingsStore.getSettings());
        updateSelectionActions();
        keepContentDisabled();
        updateTableAppearance();
        updateApplyButton();
    }

    private void reloadAfterConnection() {
        if (!isIntegrationEnabled()) {
            return;
        }
        var previousKeys = displayedKeys;
        refreshKeys();
        if (Objects.equals(previousKeys, displayedKeys) && uiManager.isProjectSyncReady()) {
            loadProjects();
        }
    }

    private void permissionsChanged() {
        if (!streamSyncCheck.isDisposed() && isIntegrationEnabled()) {
            if (accountStatus.arePermissionsLoaded() && !accountStatus.hasPermission(DDPermissionIds.SETTINGS_MANAGE)) {
                pendingStreamSyncEnabled = null;
            }
            keysSection.updateControls();
            showStreamSyncStatus(settingsStore.getSettings());
        }
    }

    private void loadProjects() {
        if (!isIntegrationEnabled()) {
            return;
        }
        projectRefreshVersion++;
        projectRefreshPending = false;
        if (!uiManager.isProjectSyncReady()) {
            viewer.setInput(List.of());
            updateTableHeight();
            updateSelectionActions();
            return;
        }
        DBRRunnableWithResult<List<DDProjectView>> loader = new DBRRunnableWithResult<>() {
            @Override
            public void run(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException {
                monitor.beginTask(DDTrackingUIMessages.project_sync_import_list_job, IProgressMonitor.UNKNOWN);
                try {
                    List<DDProjectView> views = uiManager.loadProjectViews(monitor);
                    if (views != null && !monitor.isCanceled()) {
                        result = views;
                    }
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                } finally {
                    monitor.done();
                }
            }
        };
        loadingProjects = true;
        try {
            UIUtils.runInProgressDialog(loader);
            if (!viewer.getControl().isDisposed() && loader.getResult() != null) {
                viewer.setInput(loader.getResult());
            }
        } catch (InvocationTargetException e) {
            if (isServerReady()) {
                showError(DDTrackingUIMessages.project_sync_import_list_failed, e.getTargetException());
            }
        } finally {
            loadingProjects = false;
            if (!viewer.getControl().isDisposed()) {
                updateTableHeight();
                updateSelectionActions();
                scheduleProjectRefresh();
            }
        }
    }

    private boolean isServerReady() {
        try {
            return DDUIUtils.getConnectionStatus() == DDUIUtils.ConnectionStatus.CONNECTED;
        } catch (DBException e) {
            log.debug("Cannot read DataDam server status", e);
            return false;
        }
    }

    private void scheduleProjectRefresh() {
        if (!isIntegrationEnabled() || !projectRefreshPending || projectRefreshJob != null || loadingProjects || operationRunning
            || viewer.getControl().isDisposed()) {
            return;
        }
        projectRefreshPending = false;
        long version = projectRefreshVersion;
        var keys = keyBundles.getBundle();
        projectRefreshJob = new AbstractJob(DDTrackingUIMessages.project_sync_import_list_job) {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                List<DDProjectView> projects = null;
                try {
                    projects = uiManager.refreshProjectViews(monitor);
                } catch (DBException e) {
                    log.debug("Could not refresh DataDam projects", e);
                } finally {
                    List<DDProjectView> result = projects;
                    UIUtils.asyncExec(() -> {
                        if (viewer.getControl().isDisposed() || projectRefreshJob != this) {
                            return;
                        }
                        projectRefreshJob = null;
                        if (!monitor.isCanceled() && isIntegrationEnabled() && version == projectRefreshVersion
                            && keys.status() == DBDamKeyBundleService.Status.MATCHES_SESSION
                            && keys.equals(keyBundles.getBundle()) && result != null) {
                            viewer.setInput(result);
                            updateTableHeight();
                            updateSelectionActions();
                        }
                        scheduleProjectRefresh();
                    });
                }
                return Status.OK_STATUS;
            }
        };
        projectRefreshJob.setSystem(true);
        projectRefreshJob.schedule();
    }

    private void updateTableHeight() {
        Table table = viewer.getTable();
        int rows = Math.max(MIN_VISIBLE_ROWS, Math.min(table.getItemCount(), MAX_VISIBLE_ROWS));
        GridData tableData = (GridData) table.getLayoutData();
        int height = table.getHeaderHeight() + rows * table.getItemHeight() + 2 * table.getBorderWidth();
        if (tableData.heightHint != height) {
            tableData.heightHint = height;
            table.getParent().getParent().layout(true, true);
        }
    }

    @NotNull
    private List<DDProjectView> selectedRows() {
        List<DDProjectView> selection = new ArrayList<>();
        for (Object element : viewer.getStructuredSelection()) {
            selection.add((DDProjectView) element);
        }
        return selection;
    }

    @NotNull
    private String statusText(@NotNull DDProjectView row) {
        return switch (row.status()) {
            case NOT_SYNC -> DDTrackingUIMessages.projects_not_sync;
            case NOT_ON_DEVICE -> DDTrackingUIMessages.projects_not_on_device;
            case MISSING_ON_SERVER -> DDTrackingUIMessages.projects_missing_on_server;
            case UP_TO_DATE -> DDTrackingUIMessages.projects_up_to_date;
            case LOCAL_CHANGES -> DDTrackingUIMessages.projects_local_changes;
            case SERVER_CHANGES -> DDTrackingUIMessages.projects_server_changes;
            case CONFLICT -> DDTrackingUIMessages.projects_both_changes;
        };
    }

    @NotNull
    private DBPImage statusIcon(@NotNull DDProjectView row) {
        return switch (row.status()) {
            case NOT_SYNC -> DBIcon.PROJECT;
            case NOT_ON_DEVICE -> DDTrackingUIIcons.STATUS_NOT_ON_DEVICE;
            case MISSING_ON_SERVER -> DBIcon.SMALL_WARNING;
            case UP_TO_DATE -> UIIcon.OK_MARK;
            case LOCAL_CHANGES -> DDTrackingUIIcons.STATUS_LOCAL_CHANGES;
            case SERVER_CHANGES -> DDTrackingUIIcons.STATUS_SERVER_CHANGES;
            case CONFLICT -> DDTrackingUIIcons.STATUS_CONFLICT;
        };
    }

    private void connectProject() {
        ElementListSelectionDialog dialog = new ElementListSelectionDialog(
            getShell(),
            new LabelProvider() {
                @Override
                @NotNull
                public String getText(@NotNull Object element) {
                    return ((DBPProject) element).getName();
                }
            }
        );
        dialog.setTitle(DDTrackingUIMessages.projects_connect);
        dialog.setMessage(DDTrackingUIMessages.projects_choose_local);
        try {
            dialog.setElements(uiManager.getLocalProjects().stream()
                .filter(info -> info.remoteProjectId() == null)
                .map(LocalProjectInfo::project)
                .toArray());
        } catch (DBException e) {
            showError(DDTrackingUIMessages.projects_connect_failed, e);
            return;
        }
        if (dialog.open() != Window.OK) {
            return;
        }
        DBPProject project = (DBPProject) dialog.getFirstResult();
        DDProjectEditDialog<DBPProject> editor = new DDProjectEditDialog<>(
            getShell(), DDTrackingUIMessages.projects_connect, project, project.getName(), project.getDescription());
        if (editor.open() == Window.OK) {
            var details = editor.getDetails();
            uiManager.shareProject(details.project(), details.name(), details.description(),
                outcome -> handleMetadataResult(outcome, DDTrackingUIMessages.project_sync_share_failed));
        }
    }

    private void editProject() {
        List<DDProjectView> selection = selectedRows();
        if (selection.size() != 1 || selection.get(0).remoteProject() == null) {
            return;
        }
        DDSharedProject project = selection.get(0).remoteProject();
        DDProjectEditDialog<DDSharedProject> editor = new DDProjectEditDialog<>(
            getShell(), DDTrackingUIMessages.projects_edit, project, project.name(), project.description());
        if (editor.open() == Window.OK) {
            var details = editor.getDetails();
            uiManager.updateProject(details.project(), details.name(), details.description(),
                outcome -> handleMetadataResult(outcome, DDTrackingUIMessages.project_edit_failed));
        }
    }

    private void handleMetadataResult(
        @NotNull DDProjectEventResult<DDSharedProject> outcome, @NotNull String failureMessage
    ) {
        UIUtils.asyncExec(() -> {
            if (viewer.getControl().isDisposed()) {
                return;
            }
            if (outcome.status() == DDProjectEventResult.Status.SUCCESS) {
                uiManager.refreshProjectVisibility();
            } else if (outcome.status() == DDProjectEventResult.Status.FAILED) {
                showError(failureMessage, outcome.error());
            }
        });
    }

    private void syncSelected() {
        List<DDProjectView> selection = selectedRows();
        SelectionSyncAction syncAction = selectionSyncAction(selection);
        if (syncAction == SelectionSyncAction.DOWNLOAD) {
            importProjects(selection.stream().map(DDProjectView::remoteProject).toList());
        } else if (syncAction == SelectionSyncAction.SYNCHRONIZE) {
            syncProjects(selection.stream().map(DDProjectView::localProject).toList());
        }
    }

    private void syncProjects(@NotNull List<DBPProject> projects) {
        syncProjects(projects, List.of());
    }

    private void syncProjects(@NotNull List<DBPProject> projects, @NotNull List<UUID> missingProjectIds) {
        ProjectJobBatchResult<?> result = runOperation(monitor -> {
            ProjectJobBatchResult<?> synced = uiManager.synchronizeProjects(projects, monitor);
            if (!synced.canceled()) {
                for (UUID projectId : missingProjectIds) {
                    if (monitor.isCanceled()) {
                        break;
                    }
                    IStatus status = new ProjectDeletedAction(uiManager, projectId).runDirectly(monitor);
                    if (status.matches(IStatus.CANCEL)) {
                        continue;
                    }
                    if (status.getSeverity() == IStatus.ERROR) {
                        break;
                    }
                }
            }
            return synced;
        });
        if (result != null) {
            List<DBPProject> conflicts = getConflictedProjects(result);
            if (conflicts.size() == 1) {
                resolveProjectConflict(conflicts.getFirst());
            } else if (!conflicts.isEmpty()) {
                showConflictWarning(result);
            }
        }
    }

    private void importProjects(@NotNull List<DDSharedProject> projects) {
        runOperation(monitor -> uiManager.importProjects(projects, monitor));
    }

    private void resolveProjectConflict(@NotNull DBPProject project) {
        if (operationRunning) {
            return;
        }
        operationRunning = true;
        updateSelectionActions();
        Shell shell = getShell();
        try {
            UIUtils.runInProgressDialog(monitor -> {
                try {
                    conflictResolver.resolve(project, monitor, shell,
                        outcome -> UIUtils.asyncExec(() -> finishConflictResolution(project, outcome)));
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            showError(DDTrackingUIMessages.project_sync_resolve_failed, e.getTargetException());
            finishConflictResolution(project, null);
        }
    }

    private void finishConflictResolution(
        @NotNull DBPProject project, @Nullable DDProjectEventResult<ProjectStatus> outcome
    ) {
        if (outcome != null && !viewer.getControl().isDisposed()) {
            if (outcome.status() == DDProjectEventResult.Status.FAILED) {
                showError(DDTrackingUIMessages.project_sync_resolve_failed, outcome.error());
            } else if (outcome.status() == DDProjectEventResult.Status.SUCCESS
                && outcome.value() == ProjectStatus.CONFLICT) {
                MessageDialog.openWarning(getShell(), DDTrackingUIMessages.project_sync_title,
                    NLS.bind(DDTrackingUIMessages.projects_conflicts, project.getName()));
            }
        }
        operationRunning = false;
        if (!viewer.getControl().isDisposed()) {
            uiManager.refreshProjectVisibility();
            loadProjects();
        }
    }

    private void unbindSelected() {
        List<DDProjectView> selection = selectedRows();
        if (selection.isEmpty() || !selection.stream().allMatch(this::canUnbind)) {
            return;
        }
        List<DBPProject> projects = selection.stream().map(DDProjectView::localProject).toList();
        String message = projects.size() == 1
            ? NLS.bind(DDTrackingUIMessages.project_sync_unbind_confirm_message, projects.get(0).getName())
            : DDTrackingUIMessages.projects_unbind_selected_confirm_message;
        if (UIUtils.confirmAction(getShell(), DDTrackingUIMessages.project_sync_unbind_confirm_title, message)) {
            uiManager.unbindProjects(projects, result -> UIUtils.asyncExec(() -> {
                if (viewer.getControl().isDisposed()) {
                    return;
                }
                uiManager.refreshProjectVisibility();
                List<String> errors = result.results().stream()
                    .filter(outcome -> outcome.status() == DDProjectEventResult.Status.FAILED)
                    .map(outcome -> ((DDProjectEvent.Unbind) outcome.event()).project().getName()
                        + ": " + outcome.error().getMessage())
                    .toList();
                if (!errors.isEmpty()) {
                    showError(DDTrackingUIMessages.project_sync_unbind_failed,
                        new DBException(String.join("\n", errors)));
                }
            }));
        }
    }

    private void syncAll() {
        List<DBPProject> projects = getProjectViews(this::canSynchronize).stream()
            .map(DDProjectView::localProject).toList();
        List<UUID> missingProjectIds = new ArrayList<>();
        try {
            for (DDProjectView view : getProjectViews(this::isMissingOnServer)) {
                UUID projectId = uiManager.getProjectManager().getLocalProject(view.localProject()).remoteProjectId();
                if (projectId != null) {
                    missingProjectIds.add(projectId);
                }
            }
        } catch (DBException e) {
            showError(DDTrackingUIMessages.project_sync_deleted_failed, e);
            return;
        }
        syncProjects(projects, missingProjectIds);
    }

    private void importAll() {
        List<DDSharedProject> projects = getProjectViews(this::canImport).stream()
            .map(DDProjectView::remoteProject).toList();
        importProjects(projects);
    }

    @NotNull
    private List<DDProjectView> getProjectViews(@NotNull Predicate<DDProjectView> filter) {
        List<DDProjectView> projects = new ArrayList<>();
        for (var item : viewer.getTable().getItems()) {
            DDProjectView view = (DDProjectView) item.getData();
            if (filter.test(view)) {
                projects.add(view);
            }
        }
        return projects;
    }

    private boolean canSynchronize(@NotNull DDProjectView view) {
        return view.localProject() != null && view.status() != ProjectStatus.NOT_SYNC
            && view.status() != ProjectStatus.MISSING_ON_SERVER;
    }

    private boolean isMissingOnServer(@NotNull DDProjectView view) {
        return view.localProject() != null && view.status() == ProjectStatus.MISSING_ON_SERVER;
    }

    private boolean canImport(@NotNull DDProjectView view) {
        return view.status() == ProjectStatus.NOT_ON_DEVICE && view.remoteProject() != null;
    }

    private boolean canUnbind(@NotNull DDProjectView view) {
        return view.localProject() != null && view.status() != ProjectStatus.NOT_SYNC;
    }

    @NotNull
    private SelectionSyncAction selectionSyncAction(@NotNull List<DDProjectView> selection) {
        if (!selection.isEmpty()) {
            if (selection.stream().allMatch(this::canImport)) {
                return SelectionSyncAction.DOWNLOAD;
            }
            if (selection.stream().allMatch(this::canSynchronize)) {
                return SelectionSyncAction.SYNCHRONIZE;
            }
        }
        return SelectionSyncAction.NONE;
    }

    private enum SelectionSyncAction {
        NONE,
        DOWNLOAD,
        SYNCHRONIZE
    }

    @Nullable
    private ProjectJobBatchResult<?> runOperation(@NotNull Function<DBRProgressMonitor, ProjectJobBatchResult<?>> operation) {
        if (operationRunning) {
            return null;
        }
        operationRunning = true;
        updateSelectionActions();
        ProjectJobBatchResult<?> result = null;
        try {
            DBRRunnableWithResult<ProjectJobBatchResult<?>> runner = new DBRRunnableWithResult<>() {
                @Override
                public void run(@NotNull DBRProgressMonitor monitor) {
                    this.result = operation.apply(monitor);
                }
            };
            try {
                UIUtils.runInProgressDialog(runner);
                result = runner.getResult();
            } catch (InvocationTargetException e) {
                showError(DDTrackingUIMessages.project_sync_title, e.getTargetException());
            }
        } finally {
            operationRunning = false;
            if (!viewer.getControl().isDisposed()) {
                uiManager.refreshProjectVisibility();
                loadProjects();
            }
        }
        if (result == null) {
            return null;
        }
        if (!result.failures().isEmpty() && !viewer.getControl().isDisposed()) {
            IStatus[] errors = result.failures().stream().map(failure -> {
                String message = failure.projectName() + ": " + failure.error().getMessage();
                return Status.error(message, new DBException(message, failure.error().getException()));
            }).toArray(IStatus[]::new);
            String message = NLS.bind(DDTrackingUIMessages.projects_errors,
                String.join("\n", Arrays.stream(errors).map(IStatus::getMessage).toList()));
            new StandardErrorDialog(getShell(), DDTrackingUIMessages.project_sync_title, message,
                new MultiStatus(PLUGIN_ID, 0, errors, message, null), IStatus.ERROR).open();
        }
        return result;
    }

    private void showConflictWarning(@NotNull ProjectJobBatchResult<?> result) {
        if (viewer.getControl().isDisposed()) {
            return;
        }
        List<DBPProject> conflictedProjects = getConflictedProjects(result);
        if (!conflictedProjects.isEmpty()) {
            MessageDialog.openWarning(getShell(), DDTrackingUIMessages.project_sync_title,
                NLS.bind(DDTrackingUIMessages.projects_conflicts,
                    String.join("\n", conflictedProjects.stream().map(DBPProject::getName).toList())));
        }
    }

    @NotNull
    private List<DBPProject> getConflictedProjects(@NotNull ProjectJobBatchResult<?> result) {
        List<DBPProject> conflictedProjects = new ArrayList<>();
        for (Object value : result.results()) {
            DBPProject project = conflictedProject(value);
            if (project != null) {
                conflictedProjects.add(project);
            }
        }
        return conflictedProjects;
    }

    @Nullable
    private DBPProject conflictedProject(@NotNull Object value) {
        return value instanceof SyncResult sync && sync.status() == ProjectStatus.CONFLICT ? sync.project() : null;
    }

    private void showError(@NotNull String message, @NotNull Throwable error) {
        UIUtils.asyncExec(() ->
            DDUIUtils.showError(DDTrackingUIMessages.project_sync_title, message, error));
    }

}
