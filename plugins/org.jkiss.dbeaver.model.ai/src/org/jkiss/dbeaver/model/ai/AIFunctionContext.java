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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.functions.AIFunctionParams;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.UnfilteredMetadataMonitor;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * AI function call context
 */
public class AIFunctionContext {
    private static final Log log = Log.getLog(AIFunctionContext.class);

    @NotNull
    private final DBRProgressMonitor originalMonitor;
    @NotNull
    private final DBRProgressMonitor monitor;
    @Nullable
    private final AIDatabaseContext context;
    @NotNull
    private final AIPromptGenerator prompt;
    private List<AIFunctionCall> functionCalls = new ArrayList<>();
    @Nullable
    private AIChatConversation conversation;
    @Nullable
    private ConnectionContextResolver databaseContextProvider;
    @Nullable
    private List<DBPDataSourceContainer> allowedConnections;

    private Predicate<DBPDataSourceContainer> metadataConfirmed = container -> true;

    /** Resolves a conversation connection's database context. */
    @FunctionalInterface
    public interface DatabaseContextProvider {
        @Nullable
        AIDatabaseContext getContext(@Nullable String connectionId) throws DBException;
    }

    public AIFunctionContext(
        @NotNull DBRProgressMonitor monitor,
        @Nullable AIDatabaseContext context,
        @NotNull AIPromptGenerator prompt
    ) {
        this.originalMonitor = monitor;
        // Resolve custom objects through the same metadata cache used to load the saved selection.
        this.monitor = context != null && context.getScope() == AIDatabaseScope.CUSTOM
            ? new UnfilteredMetadataMonitor(monitor)
            : monitor;
        this.context = context;
        this.prompt = prompt;
    }

    @NotNull
    public static AIFunctionContext forConnectionDiscovery(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIPromptGenerator prompt,
        @NotNull List<DBPDataSourceContainer> allowedConnections
    ) {
        var context = new AIFunctionContext(monitor, null, prompt);
        context.allowedConnections = List.copyOf(allowedConnections);
        return context;
    }

    /** Explicit discovery scope supplied by the caller, including an empty scope when access is denied. */
    @Nullable
    public List<DBPDataSourceContainer> getAllowedConnections() {
        return allowedConnections;
    }

    public AIFunctionContext(
        @NotNull DBRProgressMonitor monitor,
        @Nullable AIDatabaseContext context,
        @NotNull AIPromptGenerator prompt,
        @NotNull AIChatConversation conversation,
        @NotNull DatabaseContextProvider databaseContextProvider
    ) {
        this(monitor, context, prompt);
        this.conversation = conversation;
        this.databaseContextProvider = (id, allowPrompt) -> databaseContextProvider.getContext(id);
    }

    @FunctionalInterface
    interface ConnectionContextResolver {
        @Nullable
        AIDatabaseContext getContext(@Nullable String connectionId, boolean allowPrompt) throws DBException;
    }

    AIFunctionContext(
        @NotNull DBRProgressMonitor monitor,
        @Nullable AIDatabaseContext context,
        @NotNull AIPromptGenerator prompt,
        @NotNull AIChatConversation conversation,
        @NotNull ConnectionContextResolver databaseContextProvider,
        @NotNull Predicate<DBPDataSourceContainer> metadataConfirmed
    ) {
        this(monitor, context, prompt);
        this.conversation = conversation;
        this.databaseContextProvider = databaseContextProvider;
        this.metadataConfirmed = metadataConfirmed;
    }

    public boolean isMetadataConfirmed(@NotNull DBPDataSourceContainer container) {
        return metadataConfirmed.test(container);
    }

    @Nullable
    public AIChatConversation getConversation() {
        return conversation;
    }

    @NotNull
    public AIFunctionVerifier.FunctionState getRequestFunctionState(@NotNull AIFunctionDescriptor function) {
        AIFunctionVerifier.FunctionState state = function.getFunctionState(this);
        if (state != AIFunctionVerifier.FunctionState.NOT_APPLICABLE || conversation == null
            || !function.supportsConnectionRouting()) {
            return state;
        }
        if (conversation.getAllConnectionsProjectId() != null) {
            // Capabilities are checked against the requested connection when the function runs.
            return AIFunctionVerifier.FunctionState.APPLICABLE;
        }
        for (var container : conversation.getDataSources()) {
            if (!isMetadataConfirmed(container)) {
                return AIFunctionVerifier.FunctionState.APPLICABLE;
            }
            if (container == conversation.getDataSource() || !container.isConnected()) {
                continue;
            }
            try {
                var selected = inspectConnection(container.getId());
                if (function.getFunctionState(selected) == AIFunctionVerifier.FunctionState.APPLICABLE) {
                    return AIFunctionVerifier.FunctionState.APPLICABLE;
                }
            } catch (DBException exception) {
                log.debug("Cannot check function for conversation connection", exception);
            }
        }
        return state;
    }

    @NotNull
    public AIFunctionContext forFunction(
        @NotNull AIFunctionDescriptor function,
        @NotNull Map<String, Object> arguments
    ) throws DBException {
        if (!function.supportsConnectionRouting()) {
            return this;
        }
        Object connectionId = arguments.get(AIFunctionParams.CONNECTION_ID_PARAM);
        if (connectionId != null && function.getParameter(AIFunctionParams.CONNECTION_ID_PARAM) == null
            && (function.getParameter(AIFunctionParams.SOURCE_CONNECTION_ID_PARAM) != null
                || function.getParameter(AIFunctionParams.TARGET_CONNECTION_ID_PARAM) != null)) {
            throw new DBException("Use sourceConnectionId and targetConnectionId instead of connectionId for " + function.getId());
        }
        if (connectionId != null && !(connectionId instanceof String)) {
            throw new DBException("Connection ID must be a string");
        }
        AIFunctionContext selected = function.getParameter(AIFunctionParams.CONNECTION_ID_PARAM) != null || connectionId != null
            ? withConnection((String) connectionId) : this;
        // validate both endpoints before any source data is read
        if (function.getParameter(AIFunctionParams.SOURCE_CONNECTION_ID_PARAM) != null
            || arguments.containsKey(AIFunctionParams.SOURCE_CONNECTION_ID_PARAM)) {
            selected.withConnectionParameter(arguments, AIFunctionParams.SOURCE_CONNECTION_ID_PARAM);
        }
        if (function.getParameter(AIFunctionParams.TARGET_CONNECTION_ID_PARAM) != null
            || arguments.containsKey(AIFunctionParams.TARGET_CONNECTION_ID_PARAM)) {
            selected.withConnectionParameter(arguments, AIFunctionParams.TARGET_CONNECTION_ID_PARAM);
        }
        return selected;
    }

    @NotNull
    public AIFunctionContext withConnectionParameter(@NotNull Map<String, Object> arguments, @NotNull String parameterName)
            throws DBException {
        Object connectionId = arguments.get(parameterName);
        if (connectionId == null) {
            return withConnection(null);
        }
        if (!(connectionId instanceof String id)) {
            throw new DBException("Connection ID must be a string");
        }
        return withConnection(id);
    }

    @NotNull
    public AIFunctionContext forParameter(
        @NotNull AIFunctionDescriptor function,
        @NotNull Map<String, Object> arguments,
        @NotNull String parameterName
    ) throws DBException {
        if (!function.supportsConnectionRouting()) {
            return this;
        }
        if (parameterName.startsWith("source") && function.getParameter(AIFunctionParams.SOURCE_CONNECTION_ID_PARAM) != null) {
            return withConnectionParameter(arguments, AIFunctionParams.SOURCE_CONNECTION_ID_PARAM);
        }
        if (parameterName.startsWith("target") && function.getParameter(AIFunctionParams.TARGET_CONNECTION_ID_PARAM) != null) {
            return withConnectionParameter(arguments, AIFunctionParams.TARGET_CONNECTION_ID_PARAM);
        }
        return this;
    }

    @NotNull
    public AIFunctionContext inspectConnection(@NotNull String connectionId) throws DBException {
        return withConnection(connectionId, false);
    }

    @NotNull
    public AIFunctionContext withConnection(@Nullable String connectionId) throws DBException {
        return withConnection(connectionId, true);
    }

    @NotNull
    private AIFunctionContext withConnection(@Nullable String connectionId, boolean allowPrompt) throws DBException {
        AIDatabaseContext selectedContext;
        if (databaseContextProvider != null) {
            selectedContext = databaseContextProvider.getContext(connectionId, allowPrompt);
        } else {
            if (!CommonUtils.isEmptyTrimmed(connectionId) && (context == null ||
                !connectionId.equals(context.getDataSource().getDataSourceContainer().getId()))) {
                throw new DBException("Connection '" + connectionId + "' is not available. Access restricted.");
            }
            selectedContext = context;
        }
        AIFunctionContext selected = new AIFunctionContext(originalMonitor, selectedContext, prompt);
        selected.conversation = conversation;
        selected.databaseContextProvider = databaseContextProvider;
        selected.allowedConnections = allowedConnections;
        selected.metadataConfirmed = metadataConfirmed;
        selected.functionCalls = functionCalls;
        return selected;
    }

    @NotNull
    public DBRProgressMonitor getMonitor() {
        return monitor;
    }

    @Nullable
    public AIDatabaseContext getContext() {
        return context;
    }

    @NotNull
    public AIPromptGenerator getPrompt() {
        return prompt;
    }

    @NotNull
    public List<AIFunctionCall> getFunctionCalls() {
        return functionCalls;
    }

    public void addFunctionCall(@NotNull AIFunctionCall functionCall) {
        this.functionCalls.add(functionCall);
    }
}
