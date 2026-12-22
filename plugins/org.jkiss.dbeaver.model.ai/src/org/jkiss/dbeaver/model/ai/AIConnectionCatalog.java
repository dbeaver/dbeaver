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
package org.jkiss.dbeaver.model.ai;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class AIConnectionCatalog {
    private AIConnectionCatalog() {
    }

    @NotNull
    public static List<DBPDataSourceContainer> getActiveProjectConnections(@NotNull DBPWorkspace workspace) {
        var project = workspace.getActiveProject();
        return project == null ? List.of() : getVisibleConnections(workspace, project.getId(), connection -> !connection.isTemporary());
    }

    @NotNull
    public static List<DBPDataSourceContainer> getVisibleConnections(
        @NotNull DBPWorkspace workspace,
        @Nullable String projectId,
        @NotNull Predicate<DBPDataSourceContainer> allowed
    ) {
        return discoverConnections(workspace.getVisibleProjects(), projectId, allowed).connections();
    }

    @NotNull
    public static VisibleConnections discoverConnections(
        @NotNull List<? extends DBPProject> projects,
        @Nullable String projectId,
        @NotNull Predicate<DBPDataSourceContainer> allowed
    ) {
        List<DBPDataSourceContainer> connections = new ArrayList<>();
        int lockedProjects = 0;
        for (DBPProject project : projects) {
            if ((projectId != null && !projectId.equals(project.getId())) || !project.isOpen()) {
                continue;
            }
            if (!project.isRegistryLoaded() && project.isPasswordProtected()) {
                if (projectId == null) {
                    lockedProjects++;
                }
                continue;
            }
            for (DBPDataSourceContainer connection : project.getDataSourceRegistry().getDataSources()) {
                if (allowed.test(connection)) {
                    connections.add(connection);
                }
            }
        }
        return new VisibleConnections(List.copyOf(connections), lockedProjects);
    }

    public record VisibleConnections(@NotNull List<DBPDataSourceContainer> connections, int lockedProjects) {
    }
}
