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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.BindingStatus;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;

public class DDProjectNameSyncJob extends DDProjectOperationJob<ProjectNames> {
    @NotNull
    private final DBPProject project;

    public DDProjectNameSyncJob(@NotNull DBPProject project) {
        super(DDTrackingUIMessages.project_edit_job, DDTrackingUIMessages.project_edit_failed);
        this.project = project;
    }

    @Override
    protected boolean canRun(@NotNull DBRProgressMonitor monitor) throws DBException {
        return uiManager.getProjectManager().getBindingStatus(project) == BindingStatus.CURRENT_ACCOUNT
            && super.canRun(monitor);
    }

    @Nullable
    @Override
    protected ProjectNames perform(@NotNull DBRProgressMonitor monitor) throws DBException {
        try {
            return uiManager.getProjectManager().syncNames(project);
        } finally {
            // Grouped operations refresh once after the whole batch has completed.
            if (getJobGroup() == null) {
                uiManager.refreshProjectVisibility();
            }
        }
    }
}
