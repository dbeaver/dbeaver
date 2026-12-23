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

import com.dbeaver.datadam.share.api.model.DDSharedProject;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.sync.project.ConflictResolution;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;

/** A request to operate on a project; execution and UI callbacks are not part of the event. */
public sealed interface DDProjectEvent<R> {
    record Synchronize(@NotNull DBPProject project) implements DDProjectEvent<SyncResult> {
    }

    record SynchronizeNames(@NotNull DBPProject project) implements DDProjectEvent<ProjectNames> {
    }

    record ResolveConflict(@NotNull DBPProject project, @NotNull ConflictResolution choice)
        implements DDProjectEvent<ProjectStatus> {
    }

    record Unbind(@NotNull DBPProject project) implements DDProjectEvent<ProjectStatus> {
    }

    record DeleteLocal(@NotNull DBPProject project) implements DDProjectEvent<DBPProject> {
    }

    record Import(@NotNull DDSharedProject project) implements DDProjectEvent<DBPProject> {
    }

    record Share(@NotNull DBPProject project, @NotNull String name, @Nullable String description)
        implements DDProjectEvent<DDSharedProject> {
    }

    record UpdateMetadata(@NotNull DDSharedProject project, @NotNull String name, @Nullable String description)
        implements DDProjectEvent<DDSharedProject> {
    }

}
