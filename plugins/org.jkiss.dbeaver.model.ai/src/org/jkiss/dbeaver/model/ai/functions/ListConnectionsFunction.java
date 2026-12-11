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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.ai.*;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.util.Map;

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
        var connections = AIConnectionCatalog.getActiveProjectConnections(DBWorkbench.getPlatform().getWorkspace())
            .stream().map(connection -> Map.of("connectionId", connection.getId(), "name", connection.getName())).toList();
        return new AIFunctionResult(AIFunctionType.INFORMATION, JSONUtils.GSON.toJson(connections));
    }
}
