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
package org.jkiss.dbeaver.ui.datadam.project.event;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.event.actions.SyncAllJob;
import org.jkiss.dbeaver.ui.datadam.project.job.DDProjectNameSyncAllJob;

/** Runs one name synchronization pass followed by optional file synchronization. */
public class DDProjectSyncCoordinator extends AbstractJob {
    private final DDProjectUIManager uiManager;
    private final Shell shell;

    public DDProjectSyncCoordinator(@NotNull DDProjectUIManager uiManager, @NotNull Shell shell) {
        super(DDTrackingUIMessages.projects_sync_all);
        this.uiManager = uiManager;
        this.shell = shell;
    }

    @NotNull
    @Override
    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
        if (monitor.isCanceled() || !DDProductConfig.isIntegrationEnabled()) {
            return Status.CANCEL_STATUS;
        }
        IStatus namesResult = new DDProjectNameSyncAllJob().runDirectly(monitor);
        if (monitor.isCanceled() || namesResult.matches(IStatus.CANCEL) || !DDProductConfig.isIntegrationEnabled()) {
            return Status.CANCEL_STATUS;
        }
        var settings = DBDamSettingsStore.getInstance().getSettings();
        if (settings == null || !settings.isDamEnabled(DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC, false)) {
            return namesResult;
        }
        IStatus filesResult = new SyncAllJob(uiManager, shell).runDirectly(monitor);
        if (monitor.isCanceled() || filesResult.matches(IStatus.CANCEL)) {
            return Status.CANCEL_STATUS;
        }
        if (namesResult.isOK()) {
            return filesResult;
        }
        if (filesResult.isOK()) {
            return namesResult;
        }
        return new MultiStatus(getClass(), 0, new IStatus[] {namesResult, filesResult},
            DDTrackingUIMessages.project_sync_update_failed, null);
    }
}
