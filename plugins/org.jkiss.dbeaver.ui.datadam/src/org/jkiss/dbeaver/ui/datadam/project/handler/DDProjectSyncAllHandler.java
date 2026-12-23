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
package org.jkiss.dbeaver.ui.datadam.project.handler;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectConflictResolver;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectMissingRemoteResolver;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager.ProjectListing;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventBatchResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventService;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

public class DDProjectSyncAllHandler extends AbstractHandler {
    private final DDProjectUIManager uiManager = DDProjectUIManager.getInstance();
    private final DDProjectConflictResolver conflictResolver = new DDProjectConflictResolver(uiManager);
    private final DDProjectMissingRemoteResolver missingRemoteResolver = new DDProjectMissingRemoteResolver();

    @Nullable
    @Override
    public Object execute(@NotNull ExecutionEvent event) {
        Shell shell = HandlerUtil.getActiveShell(event);
        // Listing projects is a read operation; mutations are submitted to the event queue.
        AbstractJob loader = new AbstractJob(DDTrackingUIMessages.projects_sync_all) {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                try {
                    List<ProjectListing> listings = uiManager.loadProjectListings(monitor);
                    if (listings == null || monitor.isCanceled()) {
                        return Status.CANCEL_STATUS;
                    }
                    List<DBPProject> projects = listings.stream()
                        .filter(listing -> listing.localProject() != null
                            && listing.localProject().remoteProjectId() != null)
                        .map(listing -> listing.localProject().project()).toList();
                    DDProjectEventService.getInstance().submit(
                        projects.stream().map(DDProjectEvent.Synchronize::new).toList(),
                        result -> UIUtils.asyncExec(() -> showResults(shell, result)));
                    return Status.OK_STATUS;
                } catch (DBException e) {
                    UIUtils.asyncExec(() -> DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                        DDTrackingUIMessages.projects_sync_all_load_failed, DBPMessageType.ERROR, null));
                    return Status.error(DDTrackingUIMessages.projects_sync_all_load_failed, e);
                }
            }
        };
        loader.setUser(true);
        loader.schedule();
        return null;
    }

    private void showResults(@NotNull Shell shell, @NotNull DDProjectEventBatchResult result) {
        if (shell.isDisposed()) {
            return;
        }
        uiManager.refreshProjectVisibility();
        long updated = result.results().stream()
            .filter(outcome -> outcome.status() == DDProjectEventResult.Status.SUCCESS
                && outcome.value() instanceof SyncResult sync && sync.status() == ProjectStatus.UP_TO_DATE).count();
        if (updated > 0) {
            DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                NLS.bind(DDTrackingUIMessages.project_sync_update_count, updated), DBPMessageType.INFORMATION, null);
        }
        List<String> errors = result.results().stream()
            .filter(outcome -> outcome.status() == DDProjectEventResult.Status.FAILED)
            .map(outcome -> ((DDProjectEvent.Synchronize) outcome.event()).project().getName()
                + ": " + outcome.error().getMessage()).toList();
        if (!errors.isEmpty()) {
            DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                NLS.bind(DDTrackingUIMessages.projects_errors, String.join("\n", errors)), DBPMessageType.ERROR, null);
        }
        for (DDProjectEventResult<?> outcome : result.results()) {
            if (outcome.status() != DDProjectEventResult.Status.SUCCESS || !(outcome.value() instanceof SyncResult sync)) {
                continue;
            }
            if (sync.status() == ProjectStatus.CONFLICT) {
                resolveConflict(shell, sync.project());
            } else if (sync.status() == ProjectStatus.MISSING_ON_SERVER) {
                missingRemoteResolver.resolve(sync.project(), shell, uiManager::refreshProjectVisibility);
            }
        }
    }

    private void resolveConflict(@NotNull Shell shell, @NotNull DBPProject project) {
        try {
            UIUtils.runInProgressDialog(monitor -> {
                try {
                    conflictResolver.resolve(project, monitor, shell,
                        result -> UIUtils.asyncExec(() -> showResolution(shell, project, result)));
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            showFailure(DDTrackingUIMessages.project_sync_resolve_failed, e.getTargetException());
        }
    }

    private void showResolution(
        @NotNull Shell shell, @NotNull DBPProject project, @Nullable DDProjectEventResult<ProjectStatus> result
    ) {
        if (shell.isDisposed() || result == null) {
            return;
        }
        uiManager.refreshProjectVisibility();
        if (result.status() == DDProjectEventResult.Status.FAILED) {
            showFailure(DDTrackingUIMessages.project_sync_resolve_failed, result.error());
        } else if (result.status() == DDProjectEventResult.Status.SUCCESS && result.value() != null) {
            switch (result.value()) {
                case UP_TO_DATE -> DDUIUtils.showNotification(project.getName(),
                    DDTrackingUIMessages.project_sync_update_success, DBPMessageType.INFORMATION, null);
                case NOT_SYNC -> DDUIUtils.showNotification(project.getName(),
                    DDTrackingUIMessages.project_sync_unbind_success, DBPMessageType.INFORMATION, null);
                case CONFLICT -> DDUIUtils.showNotification(project.getName(),
                    NLS.bind(DDTrackingUIMessages.projects_conflicts, project.getName()), DBPMessageType.WARNING, null);
                default -> showFailure(DDTrackingUIMessages.project_sync_update_failed,
                    new DBException("Project synchronization ended with status: " + result.value()));
            }
        }
    }

    private void showFailure(@NotNull String message, @NotNull Throwable error) {
        DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title, message, DBPMessageType.ERROR,
            () -> DDUIUtils.showError(DDTrackingUIMessages.project_sync_title, message, error));
    }
}
