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

import com.dbeaver.datadam.share.api.model.DDSharedProjectRevision;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * Local association between a DBeaver project and its DataDam project.
 */
public record DDProjectSyncLocalBinding(
    @NotNull UUID remoteProjectId,
    @NotNull UUID accountId,
    @NotNull DDSharedProjectRevision lastSyncedRevision,
    @NotNull Set<String> unitIds,
    @Nullable LocalDateTime lastSyncTime,
    @Nullable ProjectNames projectNames
) {
    public DDProjectSyncLocalBinding(
        @NotNull UUID remoteProjectId, @NotNull UUID accountId,
        @NotNull DDSharedProjectRevision lastSyncedRevision, @NotNull Set<String> unitIds
    ) {
        this(remoteProjectId, accountId, lastSyncedRevision, unitIds, null, null);
    }

    public DDProjectSyncLocalBinding(
        @NotNull UUID remoteProjectId, @NotNull UUID accountId,
        @NotNull DDSharedProjectRevision lastSyncedRevision, @NotNull Set<String> unitIds,
        @Nullable LocalDateTime lastSyncTime
    ) {
        this(remoteProjectId, accountId, lastSyncedRevision, unitIds, lastSyncTime, null);
    }

    public DDProjectSyncLocalBinding {
        unitIds = Set.copyOf(unitIds);
    }

    public record ProjectNames(@NotNull String serverName, @NotNull String appliedLocalName) {
    }
}
