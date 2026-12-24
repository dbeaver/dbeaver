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
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.access.DBACredentialsProvider;
import org.jkiss.dbeaver.model.access.DBAUserCredentialsProvider;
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
import java.util.function.LongSupplier;

final class DDMcpDatabaseSessions implements AutoCloseable {
    private static final Log log = Log.getLog(DDMcpDatabaseSessions.class);
    private static final int MAX_SESSIONS = 32;
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_BROWSER_SIGN_INS = 4096;
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration MIN_REQUEST_REMAINING = Duration.ofMinutes(1);
    private static final Duration CONNECTION_TIMEOUT = Duration.ofMinutes(15);

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final BrowserSignIns browserSignIns;
    private final LongSupplier nanoTime;
    private final ScheduledThreadPoolExecutor cleanup =
        new ScheduledThreadPoolExecutor(1, Thread.ofVirtual().name("DataDam MCP connection cleanup").factory());
    private boolean closed;

    DDMcpDatabaseSessions(@NotNull BrowserSignIns browserSignIns) {
        this(browserSignIns, System::nanoTime);
    }

    DDMcpDatabaseSessions(@NotNull BrowserSignIns browserSignIns, @NotNull LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
        this.browserSignIns = browserSignIns;
        cleanup.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    static boolean isDriverInstalled(@NotNull DBPDataSourceContainer source) {
        var loader = source.getDriver().getDriverLoader(source);
        return loader.isDriverInstalled() && !loader.needsExternalDependencies();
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
            if (!session.matches(clientBinding, source)) {
                continue;
            }
            // A retry needs enough time to open the browser and enter credentials.
            if (session.connection == null && !session.connecting
                && session.deadline - nanoTime.getAsLong() < MIN_REQUEST_REMAINING.toNanos()) {
                forget(session);
                break;
            }
            if (!session.hasExpired()) {
                session.functions.add(functionId);
                return session.id;
            }
        }
        if (sessions.size() >= MAX_SESSIONS) {
            return null;
        }
        Session session = new Session(UUID.randomUUID(), clientBinding, functionId, projectId, source);
        if (!browserSignIns.reserve(session)) {
            return null;
        }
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
            var source = catalog.getAllowedConnection(session.signIn.projectId(), session.signIn.sourceId()).connection();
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
            boolean passwordRequired = !source.getDriver().isAllowsEmptyPassword();
            if (request.operation() == DDMcpDatabaseAuthentication.Operation.DESCRIBE) {
                return new DDMcpDatabaseAuthentication.Response(DDMcpDatabaseAuthentication.Status.PENDING, source.getName(),
                    DDMcpDatabaseAuthentication.Authentication.nativeForm(suggestedUsername(source), passwordRequired));
            }
            if (!AuthModelDatabaseNative.ID.equals(request.authModel())) {
                return expired();
            }
            var credentials = request.credentials();
            // The driver may have been removed while the browser form was open.
            if (!isDriverInstalled(source)) {
                remove(session);
                return expired();
            }
            var password = credentials.get(DDMcpDatabaseAuthentication.NATIVE_USER_PASSWORD);
            if (passwordRequired && password.isEmpty()) {
                return response(DDMcpDatabaseAuthentication.Status.FAILED, source);
            }
            synchronized (this) {
                if (sessions.get(session.id) != session || session.hasExpired()) {
                    return expired();
                }
                session.connecting = true;
            }
            try {
                session.attempts++;
                var isolated = open(source, credentials.get(DDMcpDatabaseAuthentication.NATIVE_USER_NAME), password);
                if (isolated == null) {
                    if (session.attempts >= MAX_ATTEMPTS) {
                        remove(session);
                    }
                    return response(DDMcpDatabaseAuthentication.Status.FAILED, source);
                }
                synchronized (this) {
                    if (!closed && sessions.get(session.id) == session && !session.hasExpired()) {
                        browserSignIns.authorize(session);
                        session.connection = isolated;
                        session.deadline = nanoTime.getAsLong() + CONNECTION_TIMEOUT.toNanos();
                        scheduleExpiry(session, CONNECTION_TIMEOUT);
                        return response(DDMcpDatabaseAuthentication.Status.CONNECTED, source);
                    }
                }
                closeConnection(isolated);
                return expired();
            } finally {
                session.connecting = false;
            }
        }
    }

    @Nullable
    private static DBPDataSourceContainer open(
        @NotNull DBPDataSourceContainer source, @NotNull String username, @NotNull String password
    ) {
        var connection = source.createIsolatedCopy();
        if (connection == null || connection == source || !connection.isTemporary() || !source.getId().equals(connection.getId())) {
            return null;
        }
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
                if (!session.hasExpired() || !forget(session)) {
                    return;
                }
            }
            closeAsync(session);
        }, timeout.toNanos(), TimeUnit.NANOSECONDS);
    }

    void remove(@NotNull Session session) {
        synchronized (this) {
            forget(session);
        }
        session.deadline = nanoTime.getAsLong();
        var connection = session.connection;
        session.connection = null;
        if (connection != null) {
            closeConnection(connection);
        }
    }

    private boolean forget(@NotNull Session session) {
        if (!sessions.remove(session.id, session)) {
            return false;
        }
        browserSignIns.release(session);
        return true;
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
        active.forEach(this::forget);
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

    @Nullable
    private static String suggestedUsername(@NotNull DBPDataSourceContainer source) {
        var driver = source.getDriver();
        var configuration = source.getConnectionConfiguration();
        // Follow native authentication's username lookup without loading the password.
        String username = driver.getDataSourceProvider() instanceof DBAUserCredentialsProvider provider
            ? provider.getConnectionUserName(configuration) : configuration.getUserName();
        if (username == null || username.isBlank()) {
            username = driver.getDefaultUser();
        }
        return username == null || username.isBlank() || username.length() > 1024
            || username.contains("\r") || username.contains("\n") ? null : username;
    }

    @NotNull
    private static DDMcpDatabaseAuthentication.Response response(
        @NotNull DDMcpDatabaseAuthentication.Status status, @NotNull DBPDataSourceContainer source
    ) {
        return new DDMcpDatabaseAuthentication.Response(status, source.getName());
    }

    // retain successful sign-in choices across endpoint re-registration
    static final class BrowserSignIns {
        private final Map<BrowserSignIn, Set<UUID>> pending = new HashMap<>();
        private final Set<BrowserSignIn> authorized = new HashSet<>();
        private final Set<BrowserSource> authorizedSources = new HashSet<>();

        private synchronized boolean reserve(@NotNull Session session) {
            var signIn = session.signIn;
            if (authorized.contains(signIn)) {
                return true;
            }
            var requests = pending.get(signIn);
            if (requests == null) {
                if (authorized.size() + pending.size() >= MAX_BROWSER_SIGN_INS) {
                    return false;
                }
                requests = new HashSet<>();
                pending.put(signIn, requests);
            }
            requests.add(session.id);
            return true;
        }

        private synchronized void release(@NotNull Session session) {
            var requests = pending.get(session.signIn);
            if (requests != null && requests.remove(session.id) && requests.isEmpty()) {
                pending.remove(session.signIn);
            }
        }

        private synchronized void authorize(@NotNull Session session) {
            var signIn = session.signIn;
            pending.remove(signIn);
            authorized.add(signIn);
            authorizedSources.add(new BrowserSource(signIn.projectId(), signIn.sourceId()));
        }

        private synchronized boolean containsAuthorizedSource(@NotNull BrowserSource source) {
            return authorizedSources.contains(source);
        }

        private synchronized boolean contains(@NotNull BrowserSignIn signIn) {
            return authorized.contains(signIn) || pending.containsKey(signIn);
        }
    }

    private record BrowserSource(@NotNull String projectId, @NotNull String sourceId) {
    }

    private record BrowserSignIn(@NotNull String clientBinding, @NotNull String projectId, @NotNull String sourceId) {
    }

    final class Session {
        private final UUID id;
        private final BrowserSignIn signIn;
        private final Set<String> functions = new HashSet<>();
        private final DBPDataSourceContainer source;
        private final DBPConnectionConfiguration configuration;
        private final boolean readOnly;
        private final boolean accessCheckRequired;
        private final List<DBPDataSourcePermission> restrictions;
        private volatile long deadline = nanoTime.getAsLong() + REQUEST_TIMEOUT.toNanos();
        private volatile boolean connecting;
        private int attempts;
        @Nullable
        private volatile DBPDataSourceContainer connection;

        private Session(
            @NotNull UUID id, @NotNull String clientBinding, @NotNull String functionId, @NotNull String projectId,
            @NotNull DBPDataSourceContainer source
        ) {
            this.id = id;
            this.signIn = new BrowserSignIn(clientBinding, projectId, source.getId());
            this.functions.add(functionId);
            this.source = source;
            this.configuration = new DBPConnectionConfiguration(source.getConnectionConfiguration());
            this.readOnly = source.isConnectionReadOnly();
            this.accessCheckRequired = source.isAccessCheckRequired();
            this.restrictions = List.copyOf(source.getModifyPermission());
        }

        private boolean matches(@NotNull String binding, @NotNull DBPDataSourceContainer original) {
            return source == original && signIn.clientBinding().equals(binding);
        }

        private boolean hasExpired() {
            return nanoTime.getAsLong() - deadline >= 0;
        }

        private boolean hasCurrentConfiguration() {
            return readOnly == source.isConnectionReadOnly()
                && accessCheckRequired == source.isAccessCheckRequired()
                && restrictions.equals(source.getModifyPermission())
                && configuration.equals(source.getConnectionConfiguration());
        }

        @Nullable
        DBPDataSourceContainer getConnection() {
            return hasExpired() || !hasCurrentConfiguration() ? null : connection;
        }
    }
}
