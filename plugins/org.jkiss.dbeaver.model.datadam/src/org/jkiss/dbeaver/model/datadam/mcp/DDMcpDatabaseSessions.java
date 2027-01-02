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
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.DBPEvent;
import org.jkiss.dbeaver.model.DBPEventListener;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.secret.DBSSecretPromptContext;
import org.jkiss.utils.oauth.code.OAuthBrowserSession;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class DDMcpDatabaseSessions implements AutoCloseable {
    private static final int MAX_SESSIONS = 32;
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_BROWSER_SIGN_INS = 4096;
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(30);

    private final Map<UUID, AuthSession> sessions = new HashMap<>();
    private final BrowserSignIns browserSignIns;
    private final LongSupplier nanoTime;
    private final ScheduledThreadPoolExecutor cleanup =
        new ScheduledThreadPoolExecutor(1, Thread.ofVirtual().name("DataDam MCP sign-in cleanup").factory());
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

    @Nullable
    synchronized UUID request(
        @NotNull String clientBinding, @NotNull String functionId, @NotNull String projectId,
        @NotNull DBPDataSourceContainer source
    ) {
        return request(clientBinding, functionId, projectId, source, null);
    }

    @Nullable
    synchronized UUID request(
        @NotNull String clientBinding, @NotNull String functionId, @NotNull String projectId,
        @NotNull DBPDataSourceContainer source, @Nullable OAuthBrowserSession oauth
    ) {
        if (closed) {
            return null;
        }
        for (AuthSession session : sessions.values()) {
            if (session.matches(clientBinding, source)) {
                // All tools for the same client share the original form and its deadline.
                if (session.hasExpired() || (session.state == State.CONNECTED && !session.ownsConnection())) {
                    remove(session);
                    break;
                }
                session.functions.add(functionId);
                return session.id;
            }
        }
        if (sessions.size() >= MAX_SESSIONS) {
            return null;
        }
        AuthSession session = new AuthSession(UUID.randomUUID(), clientBinding, functionId, projectId, source, oauth);
        if (!browserSignIns.reserve(session)) {
            return null;
        }
        sessions.put(session.id, session);
        scheduleExpiry(session, REQUEST_TIMEOUT.toNanos());
        return session.id;
    }

    @Nullable
    synchronized UUID pendingOAuth(
        @NotNull String binding, @NotNull String functionId, @NotNull DBPDataSourceContainer source
    ) {
        for (var session : sessions.values()) {
            if (session.matches(binding, source) && !session.hasExpired() && session.oauth != null) {
                session.functions.add(functionId);
                return session.id;
            }
        }
        return null;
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
    synchronized AuthSession find(
        @NotNull String clientBinding, @NotNull DBPDataSourceContainer source, @Nullable UUID requiredSession
    ) {
        var session = sessions.get(source.getConnectionAuthId());
        if (session == null || session.state != State.CONNECTED || !session.matches(clientBinding, source)
            || (requiredSession != null && !requiredSession.equals(session.id)) || !source.isConnected()) {
            return null;
        }
        return session;
    }

    @NotNull
    DDMcpDatabaseAuthentication.Response authenticate(
        @NotNull DDMcpDatabaseAuthentication.Request request, @NotNull DDMcpConnectionCatalog catalog
    ) throws DDMcpFunctionException {
        long deadline = connectionDeadline(request.rpcDeadlineEpochMillis());
        AuthSession session;
        synchronized (this) {
            session = sessions.get(request.requestId());
            if (session == null || !session.functions.contains(request.functionId())) {
                return expired();
            }
        }
        synchronized (session) {
            if (session.hasExpired()) {
                remove(session);
                return expired();
            }
            var source = catalog.getAllowedConnection(session.signIn.projectId(), session.signIn.sourceId()).connection();
            if (source != session.source || !session.hasCurrentConfiguration()) {
                remove(session);
                return expired();
            }
            if (session.state == State.CONNECTED) {
                if (session.isCurrent() && (session.redirect ? DDMcpCredentialForm.isCandidate(source)
                    : DDMcpCredentialForm.describe(source) != null)) {
                    return response(DDMcpDatabaseAuthentication.Status.CONNECTED, source);
                }
                remove(session);
                return expired();
            }
            if (source.isConnected() || source.isConnecting()) {
                remove(session);
                return expired();
            }
            if (session.attempts >= MAX_ATTEMPTS) {
                return expired();
            }
            DBPAuthInfo credentials;
            if (session.oauth != null) {
                var oauth = session.oauth;
                String provider = oauth.provider();
                if (provider == null || !DDMcpCredentialForm.isCandidate(source) || !isDriverInstalled(source)) {
                    remove(session);
                    return expired();
                }
                switch (request.operation()) {
                    case DESCRIBE -> {
                        return redirect(source, provider, null);
                    }
                    case START_OAUTH -> {
                        var values = request.credentials();
                        if (values.isEmpty()) {
                            return expired();
                        }
                        try {
                            return redirect(source, provider, oauth.start(values.get("redirectUri"), values.get("state")));
                        } catch (IOException | RuntimeException ignored) {
                            remove(session);
                            return expired();
                        }
                    }
                    case COMPLETE_OAUTH -> {
                        if (!oauth.complete(request.credentials().get("state"), request.credentials().get("code"))) {
                            return expired();
                        }
                    }
                    case CANCEL_OAUTH -> {
                        if (oauth.isPending(request.credentials().get("state"))) {
                            remove(session);
                        }
                        return expired();
                    }
                    default -> {
                        return expired();
                    }
                }
                credentials = new DBPAuthInfo.OAuth(oauth);
            } else {
                var form = DDMcpCredentialForm.describe(source);
                if (form == null) {
                    remove(session);
                    return expired();
                }
                if (request.operation() == DDMcpDatabaseAuthentication.Operation.DESCRIBE) {
                    return new DDMcpDatabaseAuthentication.Response(
                        DDMcpDatabaseAuthentication.Status.PENDING, source.getName(), form.authentication());
                }
                if (request.operation() != DDMcpDatabaseAuthentication.Operation.SUBMIT
                    || !form.authentication().modelId().equals(request.authModel())) {
                    return expired();
                }
                // The driver may have been removed while the browser form was open.
                if (!isDriverInstalled(source)) {
                    remove(session);
                    return expired();
                }
                if (!form.authentication().accepts(request.credentials())) {
                    return response(DDMcpDatabaseAuthentication.Status.FAILED, source);
                }
                credentials = new DBPAuthInfo.Model(form.modelId(), request.credentials());
            }
            synchronized (this) {
                if (sessions.get(session.id) != session || session.hasExpired()) {
                    return expired();
                }
                long remaining = deadline - nanoTime.getAsLong();
                if (remaining <= 0) {
                    remove(session);
                    return expired();
                }
                // The input deadline no longer applies once a submission is accepted.
                session.connectionDeadline = deadline;
                session.state = State.CONNECTING;
                session.attempts++;
                scheduleExpiry(session, remaining);
            }
            boolean opened = open(session, credentials);
            synchronized (this) {
                if (closed || sessions.get(session.id) != session) {
                    return expired();
                }
                // A driver may ignore cancellation and return a live Desktop connection after the RPC timed out.
                if (session.hasExpired()) {
                    remove(session);
                    return expired();
                }
                if (!opened) {
                    session.state = State.PENDING;
                    if (session.oauth != null || session.attempts >= MAX_ATTEMPTS || session.hasExpired()) {
                        remove(session);
                    }
                    return response(DDMcpDatabaseAuthentication.Status.FAILED, source);
                }
                session.oauth = null;
                session.state = State.CONNECTED;
                source.getRegistry().addDataSourceListener(session);
                if (!session.isCurrent() || nanoTime.getAsLong() - deadline >= 0) {
                    remove(session);
                    return expired();
                }
                browserSignIns.authorize(session);
                return response(DDMcpDatabaseAuthentication.Status.CONNECTED, source);
            }
        }
    }

    @NotNull
    private static DDMcpDatabaseAuthentication.Response redirect(
        @NotNull DBPDataSourceContainer source, @NotNull String provider, @Nullable String url
    ) {
        return new DDMcpDatabaseAuthentication.Response(
            DDMcpDatabaseAuthentication.Status.PENDING, source.getName(),
            DDMcpDatabaseAuthentication.Authentication.redirect(provider, url));
    }

    private long connectionDeadline(@Nullable Long rpcDeadlineEpochMillis) {
        // Account's deadline includes delivery time. Use a monotonic clock locally, also for older senders.
        long started = nanoTime.getAsLong();
        long timeout = CONNECTION_TIMEOUT.toMillis();
        if (rpcDeadlineEpochMillis != null) {
            long now = System.currentTimeMillis();
            timeout = rpcDeadlineEpochMillis <= now ? 0 : Math.min(timeout, rpcDeadlineEpochMillis - now);
        }
        return started + TimeUnit.MILLISECONDS.toNanos(timeout);
    }

    private static boolean open(@NotNull AuthSession session, @NotNull DBPAuthInfo credentials) {
        var worker = Thread.currentThread();
        var monitor = new VoidProgressMonitor() {
            @Override
            public boolean isCanceled() {
                return session.hasExpired() || worker.isInterrupted() || super.isCanceled();
            }
        };
        try (DBSSecretPromptContext.Scope ignored = DBSSecretPromptContext.disablePrompts()) {
            return session.source.connectWithCredentials(monitor, credentials, session.id);
        } catch (DBException | RuntimeException error) {
            // Driver errors may contain submitted credentials.
            return false;
        }
    }

    private void scheduleExpiry(@NotNull AuthSession session, long delayNanos) {
        cleanup.schedule(() -> {
            synchronized (this) {
                // A previous attempt's timer must not revoke a retry or a connected session.
                if (session.hasExpired()) {
                    remove(session);
                }
            }
        }, delayNanos, TimeUnit.NANOSECONDS);
    }

    // Desktop owns the connection. Revoking MCP access must never disconnect it.
    synchronized void remove(@NotNull AuthSession session) {
        if (sessions.remove(session.id, session)) {
            if (session.state == State.CONNECTED) {
                session.source.getRegistry().removeDataSourceListener(session);
            }
            session.state = State.REVOKED;
            browserSignIns.release(session);
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        List.copyOf(sessions.values()).forEach(this::remove);
        cleanup.shutdown();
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

    // retain successful sign-in choices across endpoint re-registration
    static final class BrowserSignIns {
        private final Map<BrowserSignIn, Set<UUID>> pending = new HashMap<>();
        private final Set<BrowserSignIn> authorized = new HashSet<>();
        private final Set<BrowserSource> authorizedSources = new HashSet<>();

        private synchronized boolean reserve(@NotNull AuthSession session) {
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

        private synchronized void release(@NotNull AuthSession session) {
            var requests = pending.get(session.signIn);
            if (requests != null && requests.remove(session.id) && requests.isEmpty()) {
                pending.remove(session.signIn);
            }
        }

        private synchronized void authorize(@NotNull AuthSession session) {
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

    private enum State {
        PENDING, CONNECTING, CONNECTED, REVOKED
    }

    final class AuthSession implements DBPEventListener {
        private final UUID id;
        private final BrowserSignIn signIn;
        private final Set<String> functions = new HashSet<>();
        private final DBPDataSourceContainer source;
        private final DBPConnectionConfiguration configuration;
        private final boolean readOnly;
        private final boolean accessCheckRequired;
        private final List<DBPDataSourcePermission> restrictions;
        private final long requestDeadline = nanoTime.getAsLong() + REQUEST_TIMEOUT.toNanos();
        private long connectionDeadline;
        private volatile State state = State.PENDING;
        private final boolean redirect;
        @Nullable
        private OAuthBrowserSession oauth;
        private int attempts;

        private AuthSession(
            @NotNull UUID id, @NotNull String clientBinding, @NotNull String functionId, @NotNull String projectId,
            @NotNull DBPDataSourceContainer source, @Nullable OAuthBrowserSession oauth
        ) {
            this.redirect = oauth != null;
            this.oauth = oauth;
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
            return switch (state) {
                case PENDING -> nanoTime.getAsLong() - requestDeadline >= 0;
                case CONNECTING -> nanoTime.getAsLong() - connectionDeadline >= 0;
                case CONNECTED -> false;
                case REVOKED -> true;
            };
        }

        @Override
        public void handleDataSourceEvent(@NotNull DBPEvent event) {
            // Registry events can arrive after a reconnect. Check the live connection identity.
            if (event.getObject() == source && (event.getAction() == DBPEvent.Action.OBJECT_REMOVE || !ownsConnection())) {
                remove(this);
            }
        }

        private boolean ownsConnection() {
            return source.isConnected() && id.equals(source.getConnectionAuthId());
        }

        private boolean hasCurrentConfiguration() {
            if (readOnly != source.isConnectionReadOnly() || accessCheckRequired != source.isAccessCheckRequired()
                || !restrictions.equals(source.getModifyPermission())) {
                return false;
            }
            var current = source.getConnectionConfiguration();
            // Desktop persists a live isolation change without replacing the authenticated connection.
            var isolation = configuration.getBootstrap().getDefaultTransactionIsolation();
            if (state == State.CONNECTED && !Objects.equals(isolation, current.getBootstrap().getDefaultTransactionIsolation())) {
                current = new DBPConnectionConfiguration(current);
                current.getBootstrap().setDefaultTransactionIsolation(isolation);
            }
            return configuration.equals(current);
        }

        boolean isCurrent() {
            return state == State.CONNECTED && ownsConnection() && hasCurrentConfiguration();
        }
    }
}
