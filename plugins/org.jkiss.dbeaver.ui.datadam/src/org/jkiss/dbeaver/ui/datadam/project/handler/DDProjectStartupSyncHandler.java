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

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager.ProjectListing;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventBatchResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventService;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.util.ArrayList;
import java.util.List;

/** Submits one project synchronization batch after a DataDam connection is established. */
public final class DDProjectStartupSyncHandler {
    private final DDProjectUIManager uiManager;
    private final DDProjectUpdateHandler updateHandler;

    public DDProjectStartupSyncHandler(@NotNull DDProjectUIManager uiManager, @NotNull DDProjectUpdateHandler updateHandler) {
        this.uiManager = uiManager;
        this.updateHandler = updateHandler;
    }

    /** Loads project listings off the UI thread and submits one batch. */
    public void synchronize(@NotNull Shell shell) {
        try {
            List<ProjectListing> listings = uiManager.loadProjectListings(RuntimeUtils.makeMonitor(new NullProgressMonitor()));
            if (listings != null && !shell.isDisposed()) {
                var settings = DBDamSettingsStore.getInstance().getSettings();
                boolean syncFiles = settings != null && settings.isDamEnabled(DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC, false);
                DDProjectEventService.getInstance().submit(buildEvents(listings, syncFiles),
                    result -> UIUtils.asyncExec(() -> showResults(shell, result)));
            }
        } catch (DBException e) {
            UIUtils.asyncExec(() -> {
                if (!shell.isDisposed()) {
                    DDUIUtils.showError(DDTrackingUIMessages.project_sync_title,
                        DDTrackingUIMessages.projects_sync_all_load_failed, e);
                }
            });
        }
    }

    @NotNull
    private List<DDProjectEvent<?>> buildEvents(@NotNull List<ProjectListing> listings, boolean syncFiles) {
        List<DDProjectEvent<?>> events = new ArrayList<>();
        List<DDProjectEvent<?>> followUpEvents = new ArrayList<>();
        // Listings contain local projects first, followed by server-only projects.
        for (ProjectListing listing : listings) {
            var local = listing.localProject();
            if (local != null && local.remoteProjectId() != null) {
                if (syncFiles) {
                    events.add(new DDProjectEvent.Synchronize(local.project()));
                }
                if (listing.remoteProject() != null) {
                    followUpEvents.add(new DDProjectEvent.SynchronizeNames(local.project()));
                }
            } else if (syncFiles && local == null && listing.remoteProject() != null) {
                followUpEvents.add(new DDProjectEvent.Import(listing.remoteProject()));
            }
        }
        events.addAll(followUpEvents);
        return events;
    }

    private void showResults(@NotNull Shell shell, @NotNull DDProjectEventBatchResult batch) {
        if (shell.isDisposed()) {
            return;
        }
        uiManager.refreshProjectVisibility();
        int updated = 0;
        int imported = 0;
        List<String> errors = new ArrayList<>();
        for (DDProjectEventResult<?> result : batch.results()) {
            if (shell.isDisposed()) {
                return;
            }
            if (result.status() == DDProjectEventResult.Status.FAILED) {
                String project = switch (result.event()) {
                    case DDProjectEvent.Synchronize request -> request.project().getName();
                    case DDProjectEvent.SynchronizeNames request -> request.project().getName();
                    case DDProjectEvent.Import request -> request.project().name();
                    default -> throw new IllegalStateException("Unexpected startup project event: " + result.event());
                };
                errors.add(project + ": " + result.error().getMessage());
            } else if (result.status() == DDProjectEventResult.Status.SUCCESS) {
                if (result.value() instanceof SyncResult sync) {
                    if (sync.status() == ProjectStatus.UP_TO_DATE) {
                        updated++;
                    } else if (sync.status() == ProjectStatus.CONFLICT || sync.status() == ProjectStatus.MISSING_ON_SERVER) {
                        updateHandler.showSyncStatus(shell, sync.project(), sync.status());
                    }
                } else if (result.event() instanceof DDProjectEvent.Import && result.value() != null) {
                    imported++;
                }
            }
        }
        if (updated > 0) {
            DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                NLS.bind(DDTrackingUIMessages.project_sync_update_count, updated), DBPMessageType.INFORMATION, null);
        }
        if (imported > 0) {
            DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                NLS.bind(DDTrackingUIMessages.project_sync_import_success, imported), DBPMessageType.INFORMATION, null);
        }
        if (!errors.isEmpty()) {
            DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                NLS.bind(DDTrackingUIMessages.projects_errors, String.join("\n", errors)), DBPMessageType.ERROR, null);
        }
    }
}
