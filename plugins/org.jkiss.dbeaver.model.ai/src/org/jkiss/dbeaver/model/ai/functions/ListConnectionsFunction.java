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
package org.jkiss.dbeaver.model.ai.functions;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.*;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public class ListConnectionsFunction implements AIFunction, AIFunctionVerifier {
    public static final String ID = "listConnections";

    @NotNull
    @Override
    public FunctionState getFunctionState(@NotNull AIFunctionContext context, @NotNull AIFunctionDescriptor function) {
        return context.getConversation() != null && context.getConversation().getAllConnectionsProjectId() != null
            ? FunctionState.APPLICABLE : FunctionState.NOT_APPLICABLE;
    }

    @NotNull
    @Override
    public AIFunctionResult callFunction(@NotNull AIFunctionContext context, @NotNull Map<String, Object> arguments) throws DBException {
        AIChatConversation conversation = context.getConversation();
        if (conversation == null || conversation.getAllConnectionsProjectId() == null) {
            throw new DBException("Select All connections to list this project's connections");
        }
        var connections = getActiveProjectConnections(DBWorkbench.getPlatform().getWorkspace())
            .stream().map(connection -> Map.of("connectionId", connection.getId(), "name", connection.getName())).toList();
        return new AIFunctionResult(AIFunctionType.INFORMATION, JSONUtils.GSON.toJson(connections));
    }

    @NotNull
    public static List<DBPDataSourceContainer> getActiveProjectConnections(@NotNull DBPWorkspace workspace) {
        var project = workspace.getActiveProject();
        return project == null ? List.of() : getProjectConnections(workspace, project.getId());
    }

    @NotNull
    public static List<DBPDataSourceContainer> getProjectConnections(@NotNull DBPWorkspace workspace, @NotNull String projectId) {
        return getVisibleConnections(workspace, projectId, connection -> !connection.isTemporary());
    }

    @NotNull
    public static List<DBPDataSourceContainer> getVisibleConnections(
        @NotNull DBPWorkspace workspace,
        @Nullable String projectId,
        @NotNull Predicate<DBPDataSourceContainer> allowed
    ) {
        return workspace.getVisibleProjects().stream()
            .filter(project -> projectId == null || projectId.equals(project.getId()))
            .filter(project -> project.isOpen() && (project.isRegistryLoaded() || !project.isPasswordProtected()))
            .<DBPDataSourceContainer>flatMap(project -> project.getDataSourceRegistry().getDataSources().stream())
            .filter(allowed)
            .toList();
    }
}
