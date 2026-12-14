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
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.util.List;
import java.util.Map;

public class ListConnectionsFunction implements AIFunction, AIFunctionVerifier {
    public static final String ID = "listConnections";

    @NotNull
    @Override
    public FunctionState getFunctionState(@NotNull AIFunctionContext context, @NotNull AIFunctionDescriptor function) {
        return context.getAllowedConnections() != null || isAllConnectionsChat(context)
            ? FunctionState.APPLICABLE : FunctionState.NOT_APPLICABLE;
    }

    private boolean isAllConnectionsChat(@NotNull AIFunctionContext context) {
        AIChatConversation conversation = context.getConversation();
        return conversation != null && conversation.getAllConnectionsProjectId() != null;
    }

    @NotNull
    @Override
    public AIFunctionResult callFunction(@NotNull AIFunctionContext context, @NotNull Map<String, Object> arguments) throws DBException {
        List<DBPDataSourceContainer> allowed = context.getAllowedConnections();
        if (allowed != null) {
            return new AIFunctionResult(AIFunctionType.INFORMATION, new Result(allowed.stream().map(Connection::new).toList()));
        }
        if (!isAllConnectionsChat(context)) {
            throw new DBException("Select All connections to list this project's connections");
        }
        var connections = AIConnectionCatalog.getActiveProjectConnections(DBWorkbench.getPlatform().getWorkspace())
            .stream().map(connection -> Map.of("connectionId", connection.getId(), "name", connection.getName())).toList();
        return new AIFunctionResult(AIFunctionType.INFORMATION, JSONUtils.GSON.toJson(connections));
    }

    public record Result(@NotNull List<Connection> connections) {
    }

    public record Connection(
        @NotNull String id,
        @NotNull String name,
        @NotNull String projectId,
        @NotNull String projectName,
        @Nullable String databaseType,
        boolean requiresManualConnection
    ) {
        private Connection(@NotNull DBPDataSourceContainer connection) {
            this(connection.getId(), connection.getName(), connection.getProject().getId(), connection.getProject().getName(),
                databaseType(connection), !connection.isConnected());
        }

        @Nullable
        private static String databaseType(@NotNull DBPDataSourceContainer connection) {
            var driver = connection.getDriver();
            var type = driver.getDataSourceType();
            return type == null ? driver.getName() : type.getName();
        }
    }
}
