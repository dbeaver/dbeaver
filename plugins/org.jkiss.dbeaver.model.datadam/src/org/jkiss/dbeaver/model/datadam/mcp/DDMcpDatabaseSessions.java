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
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.access.DBACredentialsProvider;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriverConfigurationType;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.secret.DBSSecretPromptContext;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class DDMcpDatabaseSessions implements AutoCloseable {
    private static final Log log = Log.getLog(DDMcpDatabaseSessions.class);
    private static final int MAX_SESSIONS = 32;
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_BROWSER_SIGN_INS = 4096;
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration CONNECTION_TIMEOUT = Duration.ofMinutes(15);

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final BrowserSignIns browserSignIns;
    private final ScheduledThreadPoolExecutor cleanup =
        new ScheduledThreadPoolExecutor(1, Thread.ofVirtual().name("DataDam MCP connection cleanup").factory());
    private boolean closed;

    DDMcpDatabaseSessions() {
        this(new BrowserSignIns());
    }

    DDMcpDatabaseSessions(@NotNull BrowserSignIns browserSignIns) {
        this.browserSignIns = browserSignIns;
        cleanup.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    static boolean supportsAuthentication(@NotNull DBPDataSourceContainer source) {
        var configuration = source.getConnectionConfiguration();
        var driver = source.getDriver();
        return configuration.getConfigurationType() == DBPDriverConfigurationType.MANUAL
            && !source.isSharedCredentials() && !driver.isAnonymousAccess()
            && !(source.getOrigin() instanceof DBACredentialsProvider)
            && source.getRegistry().getAuthCredentialsProvider() == null
            && AuthModelDatabaseNative.ID.equals(driver.getDataSourceProvider().detectConnectionAuthModel(driver, configuration).getId());
    }

    @Nullable
    synchronized UUID request(
        @NotNull String clientBinding, @NotNull String functionId, @NotNull String projectId,
        @NotNull DBPDataSourceContainer source
    ) {
        if (closed) {
            return null;
        }
        for (Session session : sessions.values()) {
            if (session.matches(clientBinding, source) && !session.hasExpired()) {
                session.functions.add(functionId);
                return session.id;
            }
        }
        var signIn = new BrowserSignIn(clientBinding, projectId, source.getId());
        if (sessions.size() >= MAX_SESSIONS || !browserSignIns.remember(signIn)) {
            return null;
        }
        Session session = new Session(UUID.randomUUID(), clientBinding, functionId, projectId, source);
        sessions.put(session.id, session);
        scheduleExpiry(session, REQUEST_TIMEOUT);
        return session.id;
    }

    synchronized boolean requiresBrowserSignIn(
        @NotNull String clientBinding, @NotNull String projectId, @NotNull String sourceId
    ) {
        return browserSignIns.contains(new BrowserSignIn(clientBinding, projectId, sourceId));
    }

    boolean wasAuthorizedInBrowser(@NotNull String projectId, @NotNull String sourceId) {
        return browserSignIns.containsAuthorizedSource(new BrowserSource(projectId, sourceId));
    }

    @Nullable
    synchronized Session find(@NotNull String clientBinding, @NotNull DBPDataSourceContainer source) {
        return find(clientBinding, source, null);
    }

    @Nullable
    synchronized Session find(
        @NotNull String clientBinding, @NotNull DBPDataSourceContainer source, @Nullable UUID requiredSession
    ) {
        return sessions.values().stream()
            .filter(session -> (requiredSession == null || requiredSession.equals(session.id))
                && session.matches(clientBinding, source) && session.connection != null && !session.hasExpired())
            .findFirst().orElse(null);
    }

    @NotNull
    DDMcpDatabaseAuthentication.Response authenticate(
        @NotNull DDMcpDatabaseAuthentication.Request request, @NotNull DDMcpConnectionCatalog catalog
    ) throws DDMcpFunctionException {
        Session session;
        synchronized (this) {
            session = sessions.get(request.requestId());
            if (session == null || !session.functions.contains(request.functionId())) {
                return expired();
            }
        }
        synchronized (session) {
            if (session.hasExpired()) {
                return expired();
            }
            var source = catalog.getAllowedConnection(session.projectId, session.source.getId()).connection();
            if (source != session.source || !supportsAuthentication(source) || !session.hasCurrentConfiguration()) {
                remove(session);
                return expired();
            }
            if (session.connection != null) {
                return response(DDMcpDatabaseAuthentication.Status.CONNECTED, source);
            }
            if (session.attempts >= MAX_ATTEMPTS) {
                return expired();
            }
            if (request.username() == null || request.password() == null) {
                return response(DDMcpDatabaseAuthentication.Status.PENDING, source);
            }
            session.attempts++;
            var isolated = open(source, request.username(), request.password());
            if (isolated == null) {
                if (session.attempts >= MAX_ATTEMPTS) {
                    remove(session);
                }
                return response(DDMcpDatabaseAuthentication.Status.FAILED, source);
            }
            synchronized (this) {
                if (!closed && sessions.get(session.id) == session && !session.hasExpired()) {
                    browserSignIns.authorizeSource(new BrowserSource(session.projectId, session.source.getId()));
                    session.connection = isolated;
                    session.deadline = System.nanoTime() + CONNECTION_TIMEOUT.toNanos();
                    scheduleExpiry(session, CONNECTION_TIMEOUT);
                    return response(DDMcpDatabaseAuthentication.Status.CONNECTED, source);
                }
            }
            closeConnection(isolated);
            return expired();
        }
    }

    @Nullable
    private static DBPDataSourceContainer open(
        @NotNull DBPDataSourceContainer source, @NotNull String username, @NotNull String password
    ) {
        var connection = source.getRegistry().createDataSource(source);
        connection.setTemporary(true);
        boolean connected = false;
        try (DBSSecretPromptContext.Scope ignored = DBSSecretPromptContext.disablePrompts()) {
            connected = connection.connectWithCredentials(new VoidProgressMonitor(), new DBPAuthInfo(username, password, false));
            return connected ? connection : null;
        } catch (DBException | RuntimeException error) {
            // driver errors may contain submitted credentials
            return null;
        } finally {
            if (!connected) {
                closeConnection(connection);
            }
        }
    }

    private void scheduleExpiry(@NotNull Session session, @NotNull Duration timeout) {
        cleanup.schedule(() -> {
            synchronized (this) {
                if (!session.hasExpired() || !sessions.remove(session.id, session)) {
                    return;
                }
            }
            closeAsync(session);
        }, timeout.toNanos(), TimeUnit.NANOSECONDS);
    }

    void remove(@NotNull Session session) {
        synchronized (this) {
            sessions.remove(session.id, session);
        }
        session.deadline = System.nanoTime();
        var connection = session.connection;
        session.connection = null;
        if (connection != null) {
            closeConnection(connection);
        }
    }

    private static void closeConnection(@NotNull DBPDataSourceContainer connection) {
        try {
            connection.disconnect(new VoidProgressMonitor());
        } catch (DBException e) {
            log.debug("Could not close the DataDam MCP database connection");
        } finally {
            connection.dispose();
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        List<Session> active = List.copyOf(sessions.values());
        sessions.clear();
        active.forEach(this::closeAsync);
        cleanup.shutdown();
    }

    private void closeAsync(@NotNull Session session) {
        Thread.startVirtualThread(() -> {
            synchronized (session) {
                remove(session);
            }
        });
    }

    @NotNull
    private static DDMcpDatabaseAuthentication.Response expired() {
        return new DDMcpDatabaseAuthentication.Response(DDMcpDatabaseAuthentication.Status.EXPIRED, null);
    }

    @NotNull
    private static DDMcpDatabaseAuthentication.Response response(
        @NotNull DDMcpDatabaseAuthentication.Status status, @NotNull DBPDataSourceContainer source
    ) {
        return new DDMcpDatabaseAuthentication.Response(status, source.getName());
    }

    // keep the choice when an endpoint closes its connections and registers again
    static final class BrowserSignIns {
        private final Set<BrowserSignIn> entries = new HashSet<>();
        private final Set<BrowserSource> authorizedSources = new HashSet<>();

        private synchronized void authorizeSource(@NotNull BrowserSource source) {
            authorizedSources.add(source);
        }

        private synchronized boolean containsAuthorizedSource(@NotNull BrowserSource source) {
            return authorizedSources.contains(source);
        }

        private synchronized boolean remember(@NotNull BrowserSignIn signIn) {
            if (entries.size() >= MAX_BROWSER_SIGN_INS) {
                return entries.contains(signIn);
            }
            entries.add(signIn);
            return true;
        }

        private synchronized boolean contains(@NotNull BrowserSignIn signIn) {
            return entries.contains(signIn);
        }
    }

    private record BrowserSource(@NotNull String projectId, @NotNull String sourceId) {
    }

    private record BrowserSignIn(@NotNull String clientBinding, @NotNull String projectId, @NotNull String sourceId) {
    }

    static final class Session {
        private final UUID id;
        private final String clientBinding;
        private final Set<String> functions = new HashSet<>();
        private final String projectId;
        private final DBPDataSourceContainer source;
        private final DBPConnectionConfiguration configuration;
        private final boolean readOnly;
        private volatile long deadline = System.nanoTime() + REQUEST_TIMEOUT.toNanos();
        private int attempts;
        @Nullable
        private volatile DBPDataSourceContainer connection;

        private Session(
            @NotNull UUID id, @NotNull String clientBinding, @NotNull String functionId, @NotNull String projectId,
            @NotNull DBPDataSourceContainer source
        ) {
            this.id = id;
            this.clientBinding = clientBinding;
            this.functions.add(functionId);
            this.projectId = projectId;
            this.source = source;
            this.configuration = new DBPConnectionConfiguration(source.getConnectionConfiguration());
            this.readOnly = source.isConnectionReadOnly();
        }

        private boolean matches(@NotNull String binding, @NotNull DBPDataSourceContainer original) {
            return source == original && clientBinding.equals(binding);
        }

        private boolean hasExpired() {
            return System.nanoTime() - deadline >= 0;
        }

        private boolean hasCurrentConfiguration() {
            return readOnly == source.isConnectionReadOnly() && configuration.equals(source.getConnectionConfiguration());
        }

        @Nullable
        DBPDataSourceContainer getConnection() {
            return hasExpired() || !hasCurrentConfiguration() ? null : connection;
        }
    }
}
