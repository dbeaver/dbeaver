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
package org.jkiss.dbeaver.ui.datadam.project.job;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Status;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.LocalProjectInfo;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager.ProjectJobBatchResult;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager.ProjectJobFailure;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;

/** Synchronizes names of all local projects bound to the current account, without synchronizing their files. */
public class DDProjectNameSyncAllJob extends AbstractJob {
    @NotNull
    private final DDProjectUIManager uiManager;
    @Nullable
    private ProjectJobBatchResult<ProjectNames> operationResult;

    public DDProjectNameSyncAllJob() {
        super(DDTrackingUIMessages.project_sync_update_job);
        uiManager = DDProjectUIManager.getInstance();
    }

    @Nullable
    public ProjectJobBatchResult<ProjectNames> getOperationResult() {
        return operationResult;
    }

    @NotNull
    @Override
    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
        operationResult = null;
        if (monitor.isCanceled() || !DDProductConfig.isIntegrationEnabled()) {
            return Status.CANCEL_STATUS;
        }
        try {
            if (!DDProjectKeyUIManager.getInstance().ensureKeysReady(monitor)) {
                return Status.CANCEL_STATUS;
            }
            var projects = uiManager.getLocalProjects().stream()
                .filter(local -> local.remoteProjectId() != null)
                .map(LocalProjectInfo::project)
                .toList();
            if (monitor.isCanceled()) {
                return Status.CANCEL_STATUS;
            }
            operationResult = uiManager.synchronizeProjectNames(projects, monitor);
            if (monitor.isCanceled() || operationResult.canceled()) {
                return Status.CANCEL_STATUS;
            }
            if (!operationResult.failures().isEmpty()) {
                IStatus[] errors = operationResult.failures().stream()
                    .map(ProjectJobFailure::error).toArray(IStatus[]::new);
                return new MultiStatus(getClass(), 0, errors, DDTrackingUIMessages.project_sync_update_failed, null);
            }
            return Status.OK_STATUS;
        } catch (DBException e) {
            return monitor.isCanceled() ? Status.CANCEL_STATUS
                : Status.error(DDTrackingUIMessages.project_sync_update_failed, e);
        }
    }
}
