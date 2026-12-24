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
package org.jkiss.dbeaver.ui.datadam.project;

import com.dbeaver.datadam.share.api.model.DDSharedProject;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.JobGroup;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPProjectManager;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.datadam.rpc.DDSharedProjectEventsServiceDesktop;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.LocalProjectInfo;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.model.navigator.DBNEmptyNode;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIExecutionQueue;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventListener;
import org.jkiss.dbeaver.ui.datadam.project.job.*;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;
import org.jkiss.dbeaver.ui.datadam.project.navigator.DDProjectSyncPropertyTester;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorContent;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorView;
import org.jkiss.dbeaver.ui.navigator.database.NavigatorViewBase;
import org.jkiss.dbeaver.ui.navigator.project.ProjectExplorerView;
import org.jkiss.dbeaver.ui.navigator.project.ProjectNavigatorView;

import java.util.*;

public class DDProjectUIManager {
    private static final int VIEW_LOAD_THREADS = 4;
    @Nullable
    private static DDProjectUIManager instance;

    private final DBDamKeyBundleService keys = DBDamKeyBundleService.getInstance();
    @NotNull
    private final DDProjectManager projectManager = DDProjectManager.getInstance();
    private final DDProjectEventListener eventListener = new DDProjectEventListener(this);

    private DDProjectUIManager() {
        DDSharedProjectEventsServiceDesktop.getInstance().subscribe(eventListener);
        DBDamSettingsStore.getInstance().addListener(settings -> DDProjectSyncPropertyTester.firePropertyChange());
        keys.addListener(status -> {
            if (!DDProjectKeyUIManager.getInstance().isCleanupInProgress()) {
                refreshProjectVisibility();
            }
        });
        refreshProjectVisibility();
    }

    @NotNull
    public static synchronized DDProjectUIManager getInstance() {
        if (instance == null) {
            instance = new DDProjectUIManager();
        }
        return instance;
    }

    public boolean isProjectSyncReady() {
        return DDProductConfig.isIntegrationEnabled()
            && DBDamTokenManager.getInstance().getStatus() == DBDamTokenManager.Status.SIGNED_IN
            && keys.getStatus() == DBDamKeyBundleService.Status.MATCHES_SESSION;
    }

    public void requestFullSync() {
        eventListener.requestSynchronization();
    }

    @NotNull
    public DDProjectManager getProjectManager() {
        return projectManager;
    }

    public void refreshProjectVisibility() {
        DDProjectSyncPropertyTester.firePropertyChange();
        // Wait for navigator initialization, which may be running a master-password dialog's event loop.
        UIExecutionQueue.queueExec(() -> {
            if (DBWorkbench.getPlatform().getWorkspace() instanceof DBPProjectManager manager) {
                manager.notifyProjectVisibilityChanged();
            }
            for (IWorkbenchWindow window : PlatformUI.getWorkbench().getWorkbenchWindows()) {
                for (IWorkbenchPage page : window.getPages()) {
                    refreshNavigator(page, ProjectNavigatorView.VIEW_ID);
                    refreshNavigator(page, ProjectExplorerView.VIEW_ID);
                    refreshNavigator(page, DatabaseNavigatorView.VIEW_ID);
                }
            }
            DDProjectKeyUIManager.getInstance().scheduleActiveProjectCheck();
        });
    }

    private void refreshNavigator(@NotNull IWorkbenchPage page, @NotNull String viewId) {
        if (page.findView(viewId) instanceof NavigatorViewBase view && view.getNavigatorTree() != null
            && !view.getNavigatorTree().isDisposed()) {
            Object input = view.getNavigatorViewer().getInput();
            DBNNode currentRoot = input instanceof DatabaseNavigatorContent content ? content.getRootNode() : null;
            DBNNode newRoot = view.getRootNode();
            if (currentRoot == newRoot || currentRoot instanceof DBNEmptyNode && newRoot instanceof DBNEmptyNode) {
                view.getNavigatorViewer().refresh();
            } else if (view instanceof ProjectExplorerView explorer) {
                explorer.refreshRepresentation();
            } else {
                view.getNavigatorTree().setInput(newRoot);
            }
        }
    }

    @Nullable
    public List<DDProjectView> loadProjectViews(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (monitor.isCanceled()) {
            return List.of();
        }
        List<ProjectListing> listings = loadProjectListings(monitor);
        return listings == null ? null : loadProjectViews(monitor, listings);
    }

    /** Refreshes an existing view without prompting for authentication or key recovery. */
    @Nullable
    public List<DDProjectView> refreshProjectViews(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (monitor.isCanceled() || !isProjectSyncReady()) {
            return null;
        }
        List<ProjectListing> listings = readProjectListings(monitor);
        return listings == null ? null : loadProjectViews(monitor, listings);
    }

    @Nullable
    private List<DDProjectView> loadProjectViews(
        @NotNull DBRProgressMonitor monitor, @NotNull List<ProjectListing> listings
    ) throws DBException {
        DDProjectManager manager = getProjectManager();
        List<ProjectViewJob> jobs = new ArrayList<>();
        for (ProjectListing listing : listings) {
            if (monitor.isCanceled()) {
                return List.of();
            }
            LocalProjectInfo local = listing.localProject();
            if (local != null && local.remoteProjectId() != null) {
                jobs.add(new ProjectViewJob(manager, local, listing.remoteProject()));
            }
        }
        if (monitor.isCanceled()) {
            return List.of();
        }
        if (!jobs.isEmpty()) {
            JobGroup group = createJobGroup(DDTrackingUIMessages.project_sync_import_list_job,
                Math.min(VIEW_LOAD_THREADS, jobs.size()), jobs.size());
            for (ProjectViewJob job : jobs) {
                job.setJobGroup(group);
                job.setSystem(true);
                job.schedule();
            }
            if (joinJobs(group, monitor)) {
                return List.of();
            }
        }
        List<DDProjectView> views = new ArrayList<>();
        for (ProjectViewJob job : jobs) {
            if (monitor.isCanceled()) {
                return List.of();
            }
            IStatus status = job.getResult();
            if (status == null || status.matches(IStatus.CANCEL)) {
                return List.of();
            }
            if (status.getSeverity() == IStatus.ERROR) {
                throw new DBException(status.getMessage(), status.getException());
            }
            views.add(job.view);
        }
        for (ProjectListing listing : listings) {
            if (monitor.isCanceled()) {
                return List.of();
            }
            if (listing.localProject() == null && listing.remoteProject() != null) {
                DDSharedProject remote = listing.remoteProject();
                views.add(new DDProjectView(
                    remote.name(), remote.description(), null, remote, null, null, ProjectStatus.NOT_ON_DEVICE
                ));
            }
        }
        return monitor.isCanceled() ? List.of() : views;
    }

    @Nullable
    public List<ProjectListing> loadProjectListings(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (monitor.isCanceled() || !DDProductConfig.isIntegrationEnabled()
            || !DDProjectKeyUIManager.getInstance().ensureKeysReady(monitor)) {
            return null;
        }
        return readProjectListings(monitor);
    }

    @Nullable
    private List<ProjectListing> readProjectListings(@NotNull DBRProgressMonitor monitor) throws DBException {
        DDProjectManager manager = getProjectManager();
        Map<UUID, DDSharedProject> remoteProjects = new LinkedHashMap<>();
        for (DDSharedProject remote : manager.getRemoteProjects()) {
            remoteProjects.put(remote.id(), remote);
        }
        if (monitor.isCanceled() || keys.getStatus() != DBDamKeyBundleService.Status.MATCHES_SESSION) {
            return null;
        }
        List<ProjectListing> listings = new ArrayList<>();
        for (LocalProjectInfo local : manager.getLocalProjects()) {
            if (monitor.isCanceled()) {
                return null;
            }
            listings.add(new ProjectListing(local, remoteProjects.remove(local.remoteProjectId())));
        }
        for (DDSharedProject remote : remoteProjects.values()) {
            if (monitor.isCanceled()) {
                return null;
            }
            listings.add(new ProjectListing(null, remote));
        }
        return listings;
    }

    public record ProjectListing(
        @Nullable LocalProjectInfo localProject,
        @Nullable DDSharedProject remoteProject
    ) {
    }

    private class ProjectViewJob extends AbstractJob {
        @NotNull
        private final DDProjectManager manager;
        @NotNull
        private final LocalProjectInfo local;
        @Nullable
        private final DDSharedProject remote;
        private DDProjectView view;

        private ProjectViewJob(
            @NotNull DDProjectManager manager, @NotNull LocalProjectInfo local, @Nullable DDSharedProject remote
        ) {
            super(local.project().getName());
            this.manager = manager;
            this.local = local;
            this.remote = remote;
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            if (monitor.isCanceled() || !isProjectSyncReady()) {
                return Status.CANCEL_STATUS;
            }
            DBPProject project = local.project();
            try {
                ProjectStatus status = remote == null ? ProjectStatus.MISSING_ON_SERVER : manager.calculateSyncStatus(project);
                if (monitor.isCanceled() || !isProjectSyncReady()) {
                    return Status.CANCEL_STATUS;
                }
                view = new DDProjectView(
                    project.getName(), remote == null ? project.getDescription() : remote.description(), project, remote,
                    local.lastSyncedRevision(), local.lastSyncTime(), status
                );
                return Status.OK_STATUS;
            } catch (DBException e) {
                if (!isProjectSyncReady()) {
                    return Status.CANCEL_STATUS;
                }
                return Status.error("Could not load DataDam project '" + project.getName() + "'", e);
            }
        }
    }

    @NotNull
    public List<LocalProjectInfo> getLocalProjects() throws DBException {
        return getProjectManager().getLocalProjects();
    }

    @NotNull
    public ProjectStatus calculateStatus(@NotNull DBPProject project) throws DBException {
        return getProjectManager().calculateSyncStatus(project);
    }

    @NotNull
    public ProjectJobBatchResult<SyncResult> synchronizeProjects(
        @NotNull List<DBPProject> projects, @NotNull DBRProgressMonitor monitor
    ) {
        List<DDProjectSynchronizationJob> jobs = projects.stream().map(DDProjectSynchronizationJob::new).toList();
        return runJobs(
            DDTrackingUIMessages.project_sync_update_job, jobs,
            projects.stream().map(DBPProject::getName).toList(), 0, monitor
        );
    }

    @NotNull
    public ProjectJobBatchResult<DBPProject> importProjects(
        @NotNull List<DDSharedProject> projects, @NotNull DBRProgressMonitor monitor
    ) {
        List<DDProjectImportJob> jobs = projects.stream().map(DDProjectImportJob::new).toList();
        return runJobs(
            DDTrackingUIMessages.project_sync_import_job, jobs,
            projects.stream().map(DDSharedProject::name).toList(), 1, monitor
        );
    }

    @NotNull
    public ProjectJobBatchResult<DBPProject> unbindProjects(
        @NotNull List<DBPProject> projects, @NotNull DBRProgressMonitor monitor
    ) {
        List<DDProjectUnbindJob> jobs = projects.stream().map(DDProjectUnbindJob::new).toList();
        return runJobs(
            DDTrackingUIMessages.project_sync_unbind_job, jobs,
            projects.stream().map(DBPProject::getName).toList(), 0, monitor
        );
    }

    @NotNull
    public ProjectJobBatchResult<DDSharedProject> shareProject(
        @NotNull DBPProject project, @NotNull String name, @Nullable String description, @NotNull DBRProgressMonitor monitor
    ) {
        DDProjectSharingJob job = new DDProjectSharingJob(project, name, description);
        return runJobs(
            DDTrackingUIMessages.project_sync_share_job, List.of(job),
            List.of(project.getName()), 0, monitor
        );
    }

    @NotNull
    public ProjectJobBatchResult<DDSharedProject> updateProject(
        @NotNull DDSharedProject project, @NotNull String name, @Nullable String description, @NotNull DBRProgressMonitor monitor
    ) {
        DDProjectUpdateJob job = new DDProjectUpdateJob(project, name, description);
        return runJobs(DDTrackingUIMessages.project_edit_job, List.of(job), List.of(project.name()), 0, monitor);
    }

    public void renameProject(@NotNull DBPProject project) throws DBException {
        if (!isProjectSyncReady()) {
            return;
        }
        UUID remoteProjectId = projectManager.getLocalProject(project).remoteProjectId();
        if (remoteProjectId == null) {
            return;
        }
        String newName = project.getName();
        AbstractJob job = new AbstractJob(DDTrackingUIMessages.project_edit_job) {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                if (monitor.isCanceled() || !isProjectSyncReady()) {
                    return Status.CANCEL_STATUS;
                }
                try {
                    DDSharedProject remote = projectManager.getRemoteProjects().stream()
                        .filter(candidate -> candidate.id().equals(remoteProjectId))
                        .findFirst()
                        .orElseThrow(() -> new DBException("DataDam project not found: " + remoteProjectId));
                    if (monitor.isCanceled()) {
                        return Status.CANCEL_STATUS;
                    }
                    projectManager.updateProject(remote, newName, remote.description());
                    return Status.OK_STATUS;
                } catch (DBException e) {
                    UIUtils.asyncExec(() -> DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                        DDTrackingUIMessages.project_edit_failed, DBPMessageType.ERROR,
                        () -> DDUIUtils.showError(DDTrackingUIMessages.project_sync_title,
                            DDTrackingUIMessages.project_edit_failed, e)));
                    return Status.error(DDTrackingUIMessages.project_edit_failed, e);
                }
            }
        };
        job.setUser(true);
        job.schedule();
    }

    @NotNull
    private <T, J extends DDProjectOperationJob<T>> ProjectJobBatchResult<T> runJobs(
        @NotNull String title,
        @NotNull List<J> jobs,
        @NotNull List<String> projectNames,
        int maxThreads,
        @NotNull DBRProgressMonitor monitor
    ) {
        if (!DDProductConfig.isIntegrationEnabled()) {
            return new ProjectJobBatchResult<>(List.of(), List.of(), true);
        }
        if (jobs.isEmpty()) {
            return new ProjectJobBatchResult<>(List.of(), List.of(), false);
        }
        DDKeyBundle validatedKeys;
        try {
            if (!DDProjectKeyUIManager.getInstance().ensureKeysReady(monitor)) {
                return new ProjectJobBatchResult<>(List.of(), List.of(), true);
            }
            var snapshot = keys.getBundle();
            validatedKeys = snapshot.status() == DBDamKeyBundleService.Status.MATCHES_SESSION ? snapshot.bundle() : null;
            if (validatedKeys == null) {
                return new ProjectJobBatchResult<>(List.of(), List.of(), true);
            }
        } catch (DBException e) {
            return new ProjectJobBatchResult<>(List.of(), List.of(new ProjectJobFailure(title, Status.error(title, e))), false);
        }
        JobGroup group = createJobGroup(title, maxThreads, jobs.size());
        boolean canceled;
        monitor.beginTask(title, jobs.size());
        try {
            for (J job : jobs) {
                job.setValidatedKeys(validatedKeys);
                job.setJobGroup(group);
                job.setSystem(true);
                job.schedule();
            }
            canceled = joinJobs(group, monitor);
        } finally {
            monitor.done();
        }
        List<T> results = new ArrayList<>();
        List<ProjectJobFailure> failures = new ArrayList<>();
        for (int i = 0; i < jobs.size(); i++) {
            J job = jobs.get(i);
            IStatus status = job.getResult();
            if (status == null) {
                canceled = true;
            } else if (status.getSeverity() == IStatus.ERROR) {
                failures.add(new ProjectJobFailure(projectNames.get(i), status));
            } else if (status.matches(IStatus.CANCEL)) {
                canceled = true;
            } else if (status.isOK()) {
                T value = job.getOperationResult();
                if (value != null) {
                    results.add(value);
                }
            }
        }
        return new ProjectJobBatchResult<>(results, failures, canceled);
    }

    @NotNull
    private JobGroup createJobGroup(@NotNull String title, int maxThreads, int jobCount) {
        return new JobGroup(title, maxThreads, jobCount) {
            @Override
            protected boolean shouldCancel(@NotNull IStatus result, int failedJobs, int canceledJobs) {
                return canceledJobs > 0;
            }
        };
    }

    private boolean joinJobs(@NotNull JobGroup group, @NotNull DBRProgressMonitor monitor) {
        try {
            group.join(0, monitor.getNestedMonitor());
            return monitor.isCanceled();
        } catch (OperationCanceledException e) {
            cancelAndJoin(group);
            return true;
        } catch (InterruptedException e) {
            cancelAndJoin(group);
            Thread.currentThread().interrupt();
            return true;
        }
    }

    private void cancelAndJoin(@NotNull JobGroup group) {
        group.cancel();
        // Backend operations finish their current transfer before the caller refreshes the table.
        boolean interrupted = false;
        while (true) {
            try {
                group.join(0, null);
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    public record ProjectJobFailure(@NotNull String projectName, @NotNull IStatus error) {
    }

    public record ProjectJobBatchResult<T>(
        @NotNull List<T> results,
        @NotNull List<ProjectJobFailure> failures,
        boolean canceled
    ) {
        public ProjectJobBatchResult {
            results = List.copyOf(results);
            failures = List.copyOf(failures);
        }
    }
}
