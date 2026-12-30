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
package org.jkiss.dbeaver.model.datadam.mcp;

import com.dbeaver.datadam.mcp.api.exception.DDMcpFunctionException;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatasource;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionDescriptor;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionIds;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionResult;
import com.dbeaver.datadam.mcp.api.model.DDMcpListDatasourcesResult;
import com.dbeaver.datadam.mcp.api.service.desktop.DDMcpFunctionService;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.equinox.security.storage.StorageException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPErrorAssistant;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.ai.*;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.functions.ListConnectionsFunction;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpAiFunctionCatalog;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DefaultProgressMonitor;
import org.jkiss.dbeaver.model.secret.DBSSecretPromptContext;
import org.jkiss.dbeaver.model.sql.SQLState;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.oauth.code.OAuthBrowserSession;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class DDMcpDesktopFunctionService implements DDMcpFunctionService, AutoCloseable {
    private static final Log log = Log.getLog(DDMcpDesktopFunctionService.class);

    private final DDMcpConnectionCatalog connections = DDMcpConnectionCatalog.getInstance();
    private final DDMcpAiFunctionCatalog catalog = DDMcpAiFunctionCatalog.getInstance();
    private final DDMcpDatabaseSessions databaseSessions;

    public DDMcpDesktopFunctionService() {
        this(new DDMcpDatabaseSessions.BrowserSignIns());
    }

    DDMcpDesktopFunctionService(@NotNull DDMcpDatabaseSessions.BrowserSignIns browserSignIns) {
        databaseSessions = new DDMcpDatabaseSessions(browserSignIns);
    }

    @NotNull
    @Override
    public List<DDMcpFunctionDescriptor> getFunctions() throws DDMcpFunctionException {
        return catalog.getFunctions();
    }

    @NotNull
    @Override
    public DDMcpFunctionResult callFunction(@NotNull DDMcpFunctionCall call) throws DDMcpFunctionException {
        if (call.requiredDatabaseSession() != null) {
            throw authenticatedSessionUnavailable();
        }
        return callFunction(call, null);
    }

    @Override
    @NotNull
    public DDMcpFunctionResult callAuthenticatedFunction(@NotNull DDMcpFunctionCall call) throws DDMcpFunctionException {
        UUID session = call.requiredDatabaseSession();
        if (session == null) {
            throw authenticatedSessionUnavailable();
        }
        return callFunction(call, session);
    }

    @NotNull
    private DDMcpFunctionResult callFunction(@NotNull DDMcpFunctionCall call, @Nullable UUID requiredSession)
        throws DDMcpFunctionException {
        log.debug("Calling DataDam MCP function " + call.functionId());
        AIFunctionDescriptor aiFunction = catalog.getFunction(call.functionId());
        if (aiFunction != null) {
            return callAiFunction(aiFunction, call, requiredSession);
        }
        throw new DDMcpFunctionException(DDMcpFunctionErrorCode.FUNCTION_NOT_FOUND, "Function '" + call.functionId() + "' not found");
    }

    @Override
    @NotNull
    public DDMcpDatabaseAuthentication.Response authenticateDatabase(
        @NotNull DDMcpDatabaseAuthentication.Request request
    ) throws DDMcpFunctionException {
        return databaseSessions.authenticate(request, connections);
    }

    @Override
    public void close() {
        databaseSessions.close();
    }

    @NotNull
    private DDMcpFunctionResult callAiFunction(
        @NotNull AIFunctionDescriptor function, @NotNull DDMcpFunctionCall call, @Nullable UUID requiredSession
    ) throws DDMcpFunctionException {
        Map<String, Object> arguments = new LinkedHashMap<>(call.arguments());
        var worker = Thread.currentThread();
        var monitor = new DefaultProgressMonitor(new NullProgressMonitor() {
            @Override
            public boolean isCanceled() {
                return worker.isInterrupted() || super.isCanceled();
            }
        });
        try (DBSSecretPromptContext.Scope ignored = DBSSecretPromptContext.disablePrompts()) {
            if (function.getPurpose().isDataDamOnly()) {
                if (requiredSession != null) {
                    throw authenticatedSessionUnavailable();
                }
                if (DDMcpFunctionIds.LIST_DATASOURCES.equals(call.functionId())) {
                    return discoverDatasources(function, arguments.get("projectId"), monitor);
                }
                return invoke(function, arguments, monitor, null);
            }
            String projectId = requiredString(arguments, DDMcpAiFunctionCatalog.PROJECT_ID_PARAMETER);
            String datasourceId = requiredString(arguments, DDMcpAiFunctionCatalog.DATASOURCE_ID_PARAMETER);
            var source = connections.getAllowedConnection(projectId, datasourceId).connection();
            String binding = call.clientBinding();
            if (binding != null) {
                var session = databaseSessions.find(binding, source, requiredSession);
                if (session != null) {
                    synchronized (session) {
                        if (session.isCurrent()) {
                            AIDatabaseContext context = createDatabaseContext(source, session, monitor);
                            return invoke(function, arguments, monitor, context);
                        }
                        databaseSessions.remove(session);
                    }
                }
            }
            if (requiredSession != null) {
                throw authenticatedSessionUnavailable();
            }
            if (source.getConnectionAuthId() != null) {
                throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                    "This connection is already open in DBeaver. Disconnect it in DBeaver before signing in again.");
            }
            if (binding == null && databaseSessions.wasAuthorizedInBrowser(projectId, datasourceId)) {
                throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                    "Restore the protected Dam route and retry this database request");
            }
            boolean signInRequired = binding != null && databaseSessions.requiresBrowserSignIn(binding, projectId, datasourceId);
            // A remote tool call cannot interact with the desktop driver download dialog.
            boolean needsConnection = !source.isConnected() && !source.isConnecting();
            if ((signInRequired || needsConnection) && !DDMcpDatabaseSessions.isDriverInstalled(source)) {
                return new DDMcpFunctionResult(
                    "The " + source.getDriver().getName() + " driver is not installed in DBeaver. "
                        + "Open this connection in DBeaver, download the driver files, then retry the MCP tool.",
                    true);
            }
            if (signInRequired) {
                if (!needsConnection) {
                    throw authenticatedSessionUnavailable();
                }
                var pending = databaseSessions.pendingOAuth(binding, call.functionId(), source);
                if (pending != null) {
                    return authenticationRequired(pending);
                }
                if (DDMcpCredentialForm.describe(source) != null) {
                    return authenticationRequired(binding, call.functionId(), projectId, source);
                }
                if (!DDMcpCredentialForm.isCandidate(source)) {
                    throw authenticatedSessionUnavailable();
                }
            }
            AIDatabaseContext context;
            DDMcpCredentialForm form = null;
            try {
                if (binding != null && needsConnection && DDMcpCredentialForm.isCandidate(source)) {
                    // Resolve stored settings before determining the active authentication mode.
                    boolean saved = source.isCredentialsSaved();
                    form = DDMcpCredentialForm.describe(source);
                    if (form != null && (!saved || form.missingRequiredInput())) {
                        return authenticationRequired(binding, call.functionId(), projectId, source);
                    }
                }
                var browser = new OAuthBrowserSession();
                try (var ignoredBrowser = OAuthBrowserSession.bind(browser)) {
                    if (signInRequired) {
                        // A disconnected browser session must not fall back to an unbound connection,
                        // even if the driver now finds a cached token. Require a fresh code exchange.
                        source.connectWithCredentials(monitor, new DBPAuthInfo.OAuth(browser), UUID.randomUUID());
                        throw authenticatedSessionUnavailable();
                    }
                    context = createDatabaseContext(source, null, monitor);
                } catch (DBException | RuntimeException failure) {
                    if (browser.provider() == null) {
                        throw failure;
                    }
                    if (binding == null || !needsConnection || !DDMcpCredentialForm.isCandidate(source)) {
                        throw authenticatedSessionUnavailable();
                    }
                    return authenticationRequired(binding, call.functionId(), projectId, source, browser);
                }
            } catch (DBException e) {
                if (isMasterPasswordRequired(e)) {
                    throw masterPasswordRequired();
                }
                if (form != null && isAuthenticationFailure(source, e)) {
                    return authenticationRequired(binding, call.functionId(), projectId, source);
                }
                throw e;
            }
            return invoke(function, arguments, monitor, context);
        } catch (DDMcpFunctionException e) {
            throw e;
        } catch (DBException e) {
            if (e.getCause() instanceof DDMcpFunctionException functionError) {
                throw functionError;
            }
            log.debug("Cannot call DBeaver function through DataDam MCP", e);
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.FUNCTION_ERROR, CommonUtils.getAllExceptionMessages(e));
        }
    }

    @NotNull
    private DDMcpFunctionResult discoverDatasources(
        @NotNull AIFunctionDescriptor function,
        @Nullable Object projectId,
        @NotNull DBRProgressMonitor monitor
    ) throws DBException {
        if (projectId != null && (!(projectId instanceof String id) || id.isBlank())) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INVALID_ARGUMENTS, "Invalid projectId");
        }
        var allowed = connections.getAllowedConnections((String) projectId).stream()
            .map(DDMcpConnectionCatalog.AvailableConnection::connection)
            .toList();
        var context = AIFunctionContext.forConnectionDiscovery(monitor, new EmptyPromptGenerator(), allowed);
        var result = (ListConnectionsFunction.Result) function.getInstance().callFunction(context, Map.of()).getValue();
        var datasources = result.connections().stream()
            .map(connection -> new DDMcpDatasource(
                connection.id(), connection.name(), connection.projectId(), connection.projectName(),
                connection.databaseType(), connection.requiresManualConnection()))
            .toList();
        return new DDMcpFunctionResult(new DDMcpListDatasourcesResult(datasources), false);
    }

    @NotNull
    private static DDMcpFunctionException authenticatedSessionUnavailable() {
        return new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED, "The authenticated database session is unavailable");
    }

    @NotNull
    private DDMcpFunctionResult authenticationRequired(
        @NotNull String binding, @NotNull String functionId, @NotNull String projectId, @NotNull DBPDataSourceContainer source
    ) throws DDMcpFunctionException {
        return authenticationRequired(binding, functionId, projectId, source, null);
    }

    @NotNull
    private DDMcpFunctionResult authenticationRequired(
        @NotNull String binding, @NotNull String functionId, @NotNull String projectId,
        @NotNull DBPDataSourceContainer source, @Nullable OAuthBrowserSession browser
    ) throws DDMcpFunctionException {
        var id = databaseSessions.request(binding, functionId, projectId, source, browser);
        if (id == null) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR, "Database authentication is temporarily unavailable");
        }
        return authenticationRequired(id);
    }

    @NotNull
    private static DDMcpFunctionResult authenticationRequired(@NotNull UUID id) {
        return new DDMcpFunctionResult(new DDMcpDatabaseAuthentication.Challenge(id, true), true);
    }

    private static boolean isAuthenticationFailure(@NotNull DBPDataSourceContainer source, @NotNull DBException error) {
        String state = SQLState.getStateFromException(error);
        return DBExecUtils.discoverErrorType(source.getDataSource(), error) == DBPErrorAssistant.ErrorType.AUTHENTICATION_FAILED
            || state != null && (state.startsWith("28") || SQLState.SQL_08004.getCode().equals(state));
    }

    @NotNull
    private DDMcpFunctionResult invoke(
        @NotNull AIFunctionDescriptor function, @NotNull Map<String, Object> arguments,
        @NotNull DBRProgressMonitor monitor, @Nullable AIDatabaseContext databaseContext
    ) throws DBException {
        AIFunctionContext context = new AIFunctionContext(monitor, databaseContext, new EmptyPromptGenerator());
        AIFunctionResult result = function.getInstance().callFunction(context, arguments);
        return new DDMcpFunctionResult(result.getValue(), false);
    }

    @NotNull
    private AIDatabaseContext createDatabaseContext(
        @NotNull DBPDataSourceContainer connection,
        @Nullable DDMcpDatabaseSessions.AuthSession session,
        @NotNull DBRProgressMonitor monitor
    ) throws DBException {
        try {
            if (session == null) {
                connectOrWait(connection, monitor);
            }
            DBPDataSource dataSource = connection.isConnected() ? connection.getDataSource() : null;
            // A browser login may have won the race while an ordinary tool was waiting for connect().
            if (session == null ? connection.getConnectionAuthId() != null : !session.isCurrent()) {
                throw authenticatedSessionUnavailable();
            }
            if (dataSource == null) {
                String connectionError = connection.getConnectionError();
                throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR,
                    CommonUtils.isEmpty(connectionError) ? "Database connection is unavailable" : connectionError);
            }
            DBCExecutionContext executionContext = DBUtils.getOrOpenDefaultContext(dataSource, false);
            var settings = new AIContextSettingsDataSource(connection);
            AIDatabaseScope scope = DDMcpScopeUtils.getScope(settings, connection, executionContext);
            var builder = new AIDatabaseContext.Builder(new DBSLogicalDataSource(connection))
                .setExecutionContext(executionContext);
            if (scope != null) {
                builder.setScope(scope);
            }
            if (scope == AIDatabaseScope.CUSTOM) {
                builder.setCustomEntities(DDMcpScopeUtils.loadCustomEntities(settings, monitor, dataSource));
                if (monitor.isCanceled()) {
                    throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR, "Database scope lookup was canceled");
                }
            }
            AIDatabaseContext context;
            try {
                context = builder.build();
            } catch (DBException e) {
                log.debug("Cannot apply DataDam MCP datasource scope", e);
                throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR,
                    "Cannot apply DataDam MCP datasource scope");
            }
            if (dataSource != connection.getDataSource() || (session != null && !session.isCurrent())) {
                throw authenticatedSessionUnavailable();
            }
            return context;
        } catch (DBException e) {
            if (isMasterPasswordRequired(e)) {
                throw masterPasswordRequired();
            }
            throw e;
        }
    }

    private boolean isMasterPasswordRequired(@NotNull DBException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof StorageException storageError && storageError.getErrorCode() == StorageException.NO_PASSWORD) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    private DDMcpFunctionException masterPasswordRequired() {
        return new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR,
            "Unlock the master password in DBeaver and retry the MCP request");
    }

    private void connectOrWait(@NotNull DBPDataSourceContainer connection, @NotNull DBRProgressMonitor monitor)
        throws DBException, DDMcpFunctionException {
        if (!connection.isConnected() && !connection.isConnecting()) {
            connection.connect(monitor, true, false);
        }
        if (connection.isConnecting()) {
            waitForConnection(connection);
        }
    }

    private void waitForConnection(@NotNull DBPDataSourceContainer connection) throws DDMcpFunctionException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (connection.isConnecting() && System.nanoTime() < deadline) {
            try {
                TimeUnit.MILLISECONDS.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR,
                    "Waiting for database connection was interrupted");
            }
        }
        if (connection.isConnecting()) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INTERNAL_ERROR,
                "Timed out waiting for database connection");
        }
    }

    @NotNull
    private String requiredString(@NotNull Map<String, Object> arguments, @NotNull String name)
    throws DDMcpFunctionException {
        Object value = arguments.remove(name);
        if (value instanceof String string && !string.isBlank()) {
            return string;
        }
        throw new DDMcpFunctionException(DDMcpFunctionErrorCode.INVALID_ARGUMENTS, "Missing or invalid " + name);
    }

    private class EmptyPromptGenerator implements AIPromptGenerator {
        @NotNull
        @Override
        public String generatorId() {
            return "";
        }

        @NotNull
        @Override
        public String build(@NotNull AIAssistant assistant, @Nullable AIDatabaseContext context) {
            return "";
        }
    }
}
