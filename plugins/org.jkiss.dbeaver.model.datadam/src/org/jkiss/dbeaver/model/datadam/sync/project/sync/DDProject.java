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
package org.jkiss.dbeaver.model.datadam.sync.project.sync;

import com.dbeaver.datadam.share.api.model.DDSharedProject;
import com.dbeaver.datadam.share.api.model.DDSharedProjectRevision;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.datadam.sync.DDSyncChange;
import org.jkiss.dbeaver.model.datadam.sync.project.ConflictResolution;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectSyncUtils;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * DataDam operations for one remote project ID.
 * Operations on this instance are serialized, including snapshot preparation and binding persistence.
 * The manager must maintain one instance per remote project ID; external writers are not coordinated here.
 */
public class DDProject {
    private enum NameStatus { LOCAL_CHANGED, SERVER_CHANGED, UNCHANGED }

    @NotNull
    private final UUID remoteProjectId;
    @NotNull
    private final DDProjectSyncService syncService;
    @NotNull
    private final DDProjectSyncBindingStore bindingStore;

    public DDProject(
        @NotNull UUID remoteProjectId,
        @NotNull DDProjectSyncService syncService,
        @NotNull DDProjectSyncBindingStore bindingStore
    ) {
        this.remoteProjectId = remoteProjectId;
        this.syncService = syncService;
        this.bindingStore = bindingStore;
    }

    @Nullable
    private DDProjectSyncLocalBinding getBinding(@NotNull DBPProject project) throws DBException {
        DDProjectSyncUtils.validateProject(project);
        DDProjectSyncLocalBinding binding = bindingStore.load(project);
        if (binding != null && !remoteProjectId.equals(binding.remoteProjectId())) {
            throw new DBException("Project is bound to another DataDam project: " + project.getName());
        }
        return binding;
    }

    @Nullable
    public synchronized ProjectNames syncNames(@NotNull DBPProject project) throws DBException {
        DDProjectSyncLocalBinding binding = getBinding(project);
        if (binding == null) {
            return null;
        }
        DDSharedProject remote = syncService.getRemoteProject(remoteProjectId);
        DDProjectSyncUtils.validateProject(project);
        String localName = project.getName();
        ProjectNames names = binding.projectNames();
        if (names == null) {
            names = new ProjectNames(remote.name(), localName);
            updateProjectNames(project, names);
            return names;
        }
        switch (classifyNames(remote.name(), localName, names)) {
            case SERVER_CHANGED -> {
                DBPWorkspace workspace = project.getWorkspace();
                String newName;
                try {
                    newName = DDProjectSyncUtils.uniqueProjectName(workspace, remote.name(), project);
                } catch (DBException e) {
                    // Remember the rejected server name to avoid reporting the same validation error on every sync.
                    updateProjectNames(project, new ProjectNames(remote.name(), localName));
                    throw e;
                }
                DBPProject renamed = project;
                if (!newName.equals(localName)) {
                    workspace.renameProject(project, newName);
                    renamed = workspace.getProject(newName);
                    if (renamed == null) {
                        throw new DBException("Renamed DataDam project not found in workspace: " + newName);
                    }
                }
                names = new ProjectNames(remote.name(), renamed.getName());
                updateProjectNames(renamed, names);
            }
            case LOCAL_CHANGED -> {
                DDSharedProject updated = syncService.updateProjectName(remote, localName);
                names = new ProjectNames(updated.name(), localName);
                updateProjectNames(project, names);
            }
            case UNCHANGED -> {
                // Keep the existing local suffix, even if the canonical name has become available.
            }
            default -> throw new DBException("Unexpected project name synchronization status");
        }
        return names;
    }

    @NotNull
    private NameStatus classifyNames(@NotNull String serverName, @NotNull String localName, @NotNull ProjectNames names) {
        if (!serverName.equals(names.serverName())) {
            return NameStatus.SERVER_CHANGED;
        }
        if (!localName.equals(names.appliedLocalName())) {
            return NameStatus.LOCAL_CHANGED;
        }
        return NameStatus.UNCHANGED;
    }

    @NotNull
    public synchronized ProjectStatus calculateSyncStatus(@NotNull DBPProject project) throws DBException {
        try {
            DDProjectSyncSnapshot snapshot = prepareSnapshot(project);
            return snapshot == null ? ProjectStatus.NOT_SYNC : status(snapshot.change());
        } catch (DDProjectSyncService.ProjectMissingException e) {
            return ProjectStatus.MISSING_ON_SERVER;
        }
    }

    @NotNull
    public synchronized ProjectStatus synchronize(@NotNull DBPProject project) throws DBException {
        try {
            return synchronize(project, prepareSnapshot(project));
        } catch (DDProjectSyncService.ProjectMissingException e) {
            return ProjectStatus.MISSING_ON_SERVER;
        }
    }

    @NotNull
    private ProjectStatus synchronize(
        @NotNull DBPProject project,
        @Nullable DDProjectSyncSnapshot snapshot
    ) throws DBException {
        if (snapshot == null) {
            return ProjectStatus.NOT_SYNC;
        }
        return switch (snapshot.change()) {
            case CONFLICT -> ProjectStatus.CONFLICT;
            case UNCHANGED -> {
                DDProjectSyncLocalBinding binding = snapshot.binding();
                saveBinding(project, new DDProjectSyncLocalBinding(
                    binding.remoteProjectId(), binding.accountId(), binding.lastSyncedRevision(), binding.unitIds(),
                    LocalDateTime.now(), binding.projectNames()));
                yield ProjectStatus.UP_TO_DATE;
            }
            case LOCAL -> transfer(
                project,
                snapshot,
                state -> syncService.pushFiles(project, state.binding(), state.preparedFiles())
            );
            case SERVER -> transfer(
                project,
                snapshot,
                state -> syncService.pullFiles(project, state.binding(), state.serverRevision())
            );
        };
    }

    @NotNull
    public synchronized DDSharedProject share(
        @NotNull DBPProject project, @NotNull String name, @Nullable String description
    ) throws DBException {
        requireUnbound(project);
        DDProjectSyncService.ShareResult result = syncService.createRemoteProject(project, remoteProjectId, name, description);
        saveBinding(project, result.binding());
        // Persist the new association before uploading, so a failed upload can be retried without sharing again.
        if (synchronize(project) == ProjectStatus.MISSING_ON_SERVER) {
            throw new DBException("DataDam project disappeared during sharing: " + remoteProjectId);
        }
        return result.remoteProject();
    }

    public synchronized void importProject(@NotNull DBPProject project, @NotNull DDSharedProject remote) throws DBException {
        if (!remoteProjectId.equals(remote.id())) {
            throw new DBException("DataDam project ID does not match the imported project: " + remote.id());
        }
        requireUnbound(project);
        DDProjectSyncLocalBinding newBinding = syncService.importProject(project, remote);
        saveBinding(project, newBinding);
    }

    public synchronized void unbind(@NotNull DBPProject project) throws DBException {
        getBinding(project);
        bindingStore.delete(project);
    }

    public synchronized void updateProjectNames(
        @NotNull DBPProject project, @NotNull DDProjectSyncLocalBinding.ProjectNames projectNames
    ) throws DBException {
        DDProjectSyncLocalBinding binding = getBinding(project);
        if (binding == null) {
            throw new DBException("Project is not bound to DataDam: " + project.getName());
        }
        saveBinding(project, new DDProjectSyncLocalBinding(
            binding.remoteProjectId(), binding.accountId(), binding.lastSyncedRevision(), binding.unitIds(),
            binding.lastSyncTime(), projectNames));
    }

    @NotNull
    public synchronized ProjectStatus resolveConflict(
        @NotNull DBPProject project,
        @NotNull ConflictResolution resolution
    ) throws DBException {
        DDProjectSyncSnapshot snapshot;
        try {
            snapshot = prepareSnapshot(project);
        } catch (DDProjectSyncService.ProjectMissingException e) {
            return ProjectStatus.MISSING_ON_SERVER;
        }
        if (snapshot == null || snapshot.change() != DDSyncChange.CONFLICT) {
            return synchronize(project, snapshot);
        }
        return switch (resolution) {
            case USE_LOCAL_VERSION -> transfer(project, snapshot, state -> syncService.forcePushFiles(
                project, state.binding(), state.preparedFiles(), state.serverRevision().configurationFingerprint()));
            case USE_SERVER_VERSION -> transfer(project, snapshot,
                state -> syncService.pullFiles(project, state.binding(), state.serverRevision()));
        };
    }

    @NotNull
    private ProjectStatus transfer(
        @NotNull DBPProject project,
        @NotNull DDProjectSyncSnapshot snapshot,
        @NotNull SnapshotTransfer operation
    ) throws DBException {
        DDProjectSyncLocalBinding current = snapshot.binding();
        DDSharedProjectRevision revision = operation.apply(snapshot);
        saveBinding(project, new DDProjectSyncLocalBinding(
            current.remoteProjectId(), current.accountId(), revision, current.unitIds(), LocalDateTime.now(),
            current.projectNames()));
        return ProjectStatus.UP_TO_DATE;
    }

    @Nullable
    private DDProjectSyncSnapshot prepareSnapshot(@NotNull DBPProject project) throws DBException {
        DDProjectSyncLocalBinding binding = getBinding(project);
        if (binding == null) {
            return null;
        }
        syncService.getRemoteProject(binding.remoteProjectId());
        DDProjectSyncSnapshot snapshot = syncService.getProjectSyncSnapshot(project, binding);
        DDProjectSyncUtils.validateProject(project);
        return snapshot;
    }

    private void saveBinding(@NotNull DBPProject project, @NotNull DDProjectSyncLocalBinding binding) throws DBException {
        DDProjectSyncUtils.validateProject(project);
        bindingStore.save(project, binding);
    }

    private void requireUnbound(@NotNull DBPProject project) throws DBException {
        DDProjectSyncUtils.validateProject(project);
        if (bindingStore.load(project) != null) {
            throw new DBException("Project is already bound to DataDam: " + project.getName());
        }
    }

    @NotNull
    private ProjectStatus status(@NotNull DDSyncChange change) {
        return switch (change) {
            case UNCHANGED -> ProjectStatus.UP_TO_DATE;
            case LOCAL -> ProjectStatus.LOCAL_CHANGES;
            case SERVER -> ProjectStatus.SERVER_CHANGES;
            case CONFLICT -> ProjectStatus.CONFLICT;
        };
    }

    @FunctionalInterface
    private interface SnapshotTransfer {
        @NotNull
        DDSharedProjectRevision apply(@NotNull DDProjectSyncSnapshot snapshot) throws DBException;
    }

}
