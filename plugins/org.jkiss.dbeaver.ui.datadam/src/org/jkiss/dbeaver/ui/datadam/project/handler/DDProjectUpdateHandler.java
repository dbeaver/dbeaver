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

import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectConflictResolver;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectMissingRemoteResolver;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventService;

import java.lang.reflect.InvocationTargetException;

public class DDProjectUpdateHandler extends DDProjectHandler {
    private final DDProjectConflictResolver conflictResolver = new DDProjectConflictResolver(uiManager);
    private final DDProjectMissingRemoteResolver missingRemoteResolver = new DDProjectMissingRemoteResolver();

    public DDProjectUpdateHandler() {
    }

    public DDProjectUpdateHandler(@NotNull DDProjectUIManager uiManager) {
        super(uiManager);
    }

    @Override
    protected void doHandleProject(@NotNull DBPProject project, @NotNull Shell shell) {
        DDProjectEventService.getInstance().submit(new DDProjectEvent.Synchronize(project),
            outcome -> UIUtils.asyncExec(() -> {
                if (!shell.isDisposed()) {
                    showSyncResult(shell, project, outcome);
                }
            }));
    }

    private void showSyncResult(
        @NotNull Shell shell, @NotNull DBPProject project, @NotNull DDProjectEventResult<SyncResult> outcome
    ) {
        uiManager.refreshProjectVisibility();
        if (outcome.status() == DDProjectEventResult.Status.FAILED) {
            showError(project, DDTrackingUIMessages.project_sync_update_failed, outcome.error());
            return;
        }
        if (outcome.status() != DDProjectEventResult.Status.SUCCESS || outcome.value() == null) {
            return;
        }
        showSyncStatus(shell, project, outcome.value().status());
    }

    public void showSyncStatus(@NotNull Shell shell, @NotNull DBPProject project, @NotNull ProjectStatus status) {
        switch (status) {
            case UP_TO_DATE -> showMessage(project, DDTrackingUIMessages.project_sync_update_success);
            case CONFLICT -> resolveConflict(shell, project);
            case MISSING_ON_SERVER -> missingRemoteResolver.resolve(project, shell,
                uiManager::refreshProjectVisibility);
            default ->
                showError(project, DDTrackingUIMessages.project_sync_update_failed,
                    new DBException("Project synchronization ended with status: " + status));
        }
    }

    private void resolveConflict(@NotNull Shell shell, @NotNull DBPProject project) {
        try {
            UIUtils.runInProgressDialog(monitor -> {
                try {
                    conflictResolver.resolve(project, monitor, shell,
                        result -> UIUtils.asyncExec(() -> {
                            if (!shell.isDisposed()) {
                                showResolutionResult(project, result);
                            }
                        }));
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            showError(project, DDTrackingUIMessages.project_sync_resolve_failed, e.getTargetException());
        }
    }

    private void showResolutionResult(@NotNull DBPProject project, @Nullable DDProjectEventResult<ProjectStatus> outcome) {
        uiManager.refreshProjectVisibility();
        if (outcome == null || outcome.status() == DDProjectEventResult.Status.CANCELED) {
            return;
        }
        if (outcome.status() == DDProjectEventResult.Status.FAILED) {
            showError(project, DDTrackingUIMessages.project_sync_resolve_failed, outcome.error());
            return;
        }
        ProjectStatus result = outcome.value();
        if (result != null) {
            switch (result) {
                case NOT_SYNC -> showMessage(project, DDTrackingUIMessages.project_sync_unbind_success);
                case UP_TO_DATE -> showMessage(project, DDTrackingUIMessages.project_sync_update_success);
                case CONFLICT -> DDUIUtils.showNotification(
                    projectTitle(project),
                    NLS.bind(DDTrackingUIMessages.projects_conflicts, project.getName()), DBPMessageType.WARNING, null);
                default -> showError(project, DDTrackingUIMessages.project_sync_update_failed,
                    new DBException("Project synchronization ended with status: " + result));
            }
        }
    }
}
