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
package org.jkiss.dbeaver.model.datadam.sync.project;

import com.dbeaver.datadam.share.api.model.DDSharedProject;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import java.util.UUID;

/** Reads the names of one bound project and classifies changes without applying them. */
public class DDProjectNameSyncJob extends AbstractJob {
    public enum NameStatus { LOCAL_CHANGED, SERVER_CHANGED, UNCHANGED }

    @NotNull
    private final DBPProject project;
    @NotNull
    private final DDProjectManager manager;
    @Nullable
    private NameStatus nameStatus;

    public DDProjectNameSyncJob(@NotNull DBPProject project, @NotNull DDProjectManager manager) {
        super(project.getName());
        this.project = project;
        this.manager = manager;
    }

    @Nullable
    public NameStatus getNameStatus() {
        return nameStatus;
    }

    @NotNull
    @Override
    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
        nameStatus = null;
        if (monitor.isCanceled()) {
            return Status.CANCEL_STATUS;
        }
        try {
            UUID remoteProjectId = manager.getLocalProject(project).remoteProjectId();
            if (remoteProjectId == null) {
                throw new DBException("Project is not bound to DataDam: " + project.getName());
            }
            DDSharedProject remote = manager.getRemoteProject(remoteProjectId);
            if (remote == null) {
                throw new DBException("DataDam project not found: " + remoteProjectId);
            }
            String localName = project.getName();
            ProjectNames names = manager.getProjectNames(project);
            if (monitor.isCanceled()) {
                return Status.CANCEL_STATUS;
            }
            if (names == null) {
                names = new ProjectNames(remote.name(), localName);
                manager.updateProjectNames(project, names);
            }
            nameStatus = classify(remote.name(), localName, names);
            return Status.OK_STATUS;
        } catch (DBException e) {
            return Status.error("Cannot compare DataDam project names: " + project.getName(), e);
        }
    }

    @NotNull
    private NameStatus classify(@NotNull String serverName, @NotNull String localName, @NotNull ProjectNames names) {
        if (!localName.equals(names.appliedLocalName())) {
            return NameStatus.LOCAL_CHANGED;
        }
        if (!serverName.equals(names.serverName())) {
            return NameStatus.SERVER_CHANGED;
        }
        return NameStatus.UNCHANGED;
    }
}
