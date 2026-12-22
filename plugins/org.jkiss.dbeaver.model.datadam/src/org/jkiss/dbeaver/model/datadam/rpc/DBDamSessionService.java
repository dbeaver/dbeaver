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
package org.jkiss.dbeaver.model.datadam.rpc;

import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeRequest;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannel;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelState;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelStatus;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import com.google.gson.JsonObject;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamAccessListener;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.internal.DDConnectionMessages;
import org.jkiss.dbeaver.model.datadam.transport.DBDamChannel;
import org.jkiss.dbeaver.model.datadam.transport.DDConnectionMonitor;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceListener;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.SystemJob;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public final class DBDamSessionService implements AutoCloseable {
    private static final Log log = Log.getLog(DBDamSessionService.class);

    private static final String APP_INSTANCE_ID = UUID.randomUUID().toString();
    private static final long RPC_RETRY_DELAY = 1_000;
    private static final Duration AUTH_RETRY_DELAY = Duration.ofSeconds(30);
    private static final String RPC_INITIALIZATION_ERROR = DDConnectionMessages.rpc_initialization_failed;

    private static DBDamSessionService instance;
    private static String currentClientDamId;

    private final DBDamTokenManager tokens;
    private final DBDamChannel channel;
    private final DBDamRpcService rpc;
    private final DBDamRegistrationRecovery registrationRecovery;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong accessGeneration = new AtomicLong();
    private volatile boolean connectionEnabled = true;
    private DBDamTokenManager.Status accessStatus = DBDamTokenManager.Status.UNLOADED;
    private String accessIdentity = "";
    @Nullable
    private DBPPreferenceStore preferenceStore;
    private final DBPPreferenceListener preferenceListener = event -> {
        if (DDProductConfig.INTEGRATION_ENABLED.equals(event.getProperty())) {
            setConnectionEnabled(DDProductConfig.isIntegrationEnabled());
        }
    };
    private final AtomicReference<DDRemoteDamSubscription> readyObservation = new AtomicReference<>();
    private final SystemJob rpcInitializationRetry = new SystemJob("Retry DataDam RPC initialization", monitor -> {
        initializeRpc();
    });
    private final AtomicReference<RenewalJob> expiryJob = new AtomicReference<>();

    private final DBDamAccessListener accessListener = new DBDamAccessListener() {

        @Override
        public void accessTokenRefreshed() {
            channel.refreshAuthentication();
            scheduleExpiry();
        }

        @Override
        public void accessChanging() {
            accessGeneration.incrementAndGet();
            accessStatus = tokens.getStatus();
            cancelExpiry();
            rpc.suspend(false);
            rpcInitializationRetry.cancel();
            channel.pause();
        }

        @Override
        public void accessChanged(@NotNull DBDamTokenManager.Status next) {
            String identity = next == DBDamTokenManager.Status.SIGNED_IN ? getUserIdentity() : "";
            if (accessStatus != next || !accessIdentity.equals(identity)) {
                var previous = accessStatus;
                accessStatus = next;
                accessIdentity = identity;
                DDConnectionMonitor monitor = channel.getMonitor();
                if (next != DBDamTokenManager.Status.SIGNED_IN) {
                    monitor.damNameLoaded(null);
                }
                var type = switch (next) {
                    case SIGNED_IN -> DDConnectionMonitor.EventType.SIGNED_IN;
                    case SIGNED_OUT -> previous == DBDamTokenManager.Status.UNLOADED
                        ? null : DDConnectionMonitor.EventType.SIGNED_OUT;
                    case INVALID_TOKEN -> DDConnectionMonitor.EventType.INVALID_TOKEN;
                    case UNLOADED -> null;
                };
                if (type != null) {
                    monitor.record(type, identity);
                }
            }
            updateAccess(false);
            scheduleExpiry();
        }
    };

    public DBDamSessionService(@NotNull DBDamTokenManager tokens, @NotNull DBDamChannel channel) {
        this(tokens, channel, DBDamRpcRegistrationRegistry.getInstance());
    }

    public DBDamSessionService(
        @NotNull DBDamTokenManager tokens,
        @NotNull DBDamChannel channel,
        @NotNull DBDamRpcRegistrationRegistry registrations
    ) {
        this(tokens, channel, registrations, new DBDamRegistrationRecovery());
    }

    DBDamSessionService(
        @NotNull DBDamTokenManager tokens,
        @NotNull DBDamChannel channel,
        @NotNull DBDamRpcRegistrationRegistry registrations,
        @NotNull DBDamRegistrationRecovery registrationRecovery
    ) {
        this.tokens = tokens;
        this.channel = channel;
        this.rpc = new DBDamRpcService(channel, registrations);
        this.registrationRecovery = registrationRecovery;
    }

    @NotNull
    public static synchronized DBDamSessionService getInstance() throws DBException {
        if (instance == null) {
            DBDamTokenManager tokens = DBDamTokenManager.getInstance();
            String workspaceId = DBWorkbench.getPlatform().getWorkspace().getWorkspaceId();
            String clientDamId = getCurrentClientDamId();
            DDRemoteDamHandshakeRequest hello = new DDRemoteDamHandshakeRequest(
                DBWorkbench.getPlatform().getDeploymentId(),
                APP_INSTANCE_ID,
                workspaceId,
                clientDamId,
                GeneralUtils.getProductName(),
                GeneralUtils.getProductVersion().toString(),
                DBDamNameService.suggestDamName(),
                DDProductConfig.getProtocolVersion()
            );
            DBDamChannel channel = new DBDamChannel(
                URI.create(DDEndpoints.getRemoteDamWebSocketUrl()), hello,
                resource -> tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN
                    ? tokens.getAccessTokenForResource(resource) : null);
            instance = new DBDamSessionService(tokens, channel);
            instance.preferenceStore = DBWorkbench.getPlatform().getPreferenceStore();
            instance.connectionEnabled = DDProductConfig.isIntegrationEnabled();
            instance.preferenceStore.addPropertyChangeListener(instance.preferenceListener);
            log.debug("Created DataDam desktop session service");
        }
        return instance;
    }

    @NotNull
    public static synchronized String getCurrentClientDamId() {
        if (currentClientDamId == null) {
            currentClientDamId = formatClientDamId(DBWorkbench.getPlatform().getWorkspace().getWorkspaceId(), readMacHash());
        }
        return currentClientDamId;
    }

    @NotNull
    private static String readMacHash() {
        try {
            byte[] address = RuntimeUtils.selectMacAddress();
            return address == null ? RuntimeUtils.NO_MAC_HASH : RuntimeUtils.hashMacAddress(address);
        } catch (SocketException | NoSuchAlgorithmException e) {
            log.debug(e);
            return RuntimeUtils.MAC_HASH_ERROR;
        }
    }

    @NotNull
    static String formatClientDamId(@NotNull String workspaceId, @NotNull String macHash) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString((workspaceId + ':' + macHash).getBytes(StandardCharsets.UTF_8));
    }

    public void start() {
        if (closed.get() || !started.compareAndSet(false, true)) {
            return;
        }
        tokens.addAccessListener(accessListener);
        if (closed.get()) {
            tokens.removeAccessListener(accessListener);
            return;
        }
        updateAccess(true);
        if (!closed.get()) {
            DDRemoteDamSubscription observation = channel.observeState(status -> {
                log.debug("DataDam RPC channel state: " + status.state());
                if (status.isReady() && !closed.get()) {
                    DBDamSettingsStore.getInstance().updateSettings(status.session().settings());
                    scheduleExpiry();
                    initializeRpc();
                } else {
                    cancelExpiry();
                    DBDamSettingsStore.getInstance().updateSettings(null);
                    rpcInitializationRetry.cancel();
                }
            });
            readyObservation.set(observation);
            if (closed.get()) {
                DDRemoteDamSubscription stopped = readyObservation.getAndSet(null);
                if (stopped != null) {
                    stopped.close();
                }
            }
        }
    }

    private void initializeRpc() {
        if (closed.get() || !channel.getStatus().isReady()) {
            return;
        }
        try {
            rpc.getRpc();
            channel.getMonitor().clearError(RPC_INITIALIZATION_ERROR);
        } catch (DBException e) {
            if (!RPC_INITIALIZATION_ERROR.equals(channel.getMonitor().snapshot().error())) {
                log.warn("Cannot open desktop DataDam RPC endpoint", e);
                channel.getMonitor().failed(RPC_INITIALIZATION_ERROR);
            }
            if (!closed.get() && channel.getStatus().isReady() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN) {
                rpcInitializationRetry.schedule(RPC_RETRY_DELAY);
            }
        }
    }

    private void cancelExpiry() {
        RenewalJob previous = expiryJob.getAndSet(null);
        if (previous != null) {
            previous.job.cancel();
        }
    }

    private void scheduleExpiry() {
        if (closed.get() || !connectionEnabled || !channel.getStatus().isReady()
            || tokens.getStatus() != DBDamTokenManager.Status.SIGNED_IN) {
            cancelExpiry();
            return;
        }
        Instant expiresAt = tokens.getExpiresAt();
        if (expiresAt == null) {
            cancelExpiry();
            return;
        }
        RenewalJob next = new RenewalJob();
        RenewalJob previous = expiryJob.getAndSet(next);
        if (previous != null) {
            previous.job.cancel();
        }
        if (expiryJob.get() == next) {
            long delay = Duration.between(Instant.now(), expiresAt).toMillis();
            next.job.schedule(delay > 0 ? delay : AUTH_RETRY_DELAY.toMillis());
        }
    }

    private void expire(@NotNull RenewalJob attempt) {
        if (expiryJob.get() != attempt) {
            return;
        }
        try {
            if (!closed.get() && connectionEnabled && channel.getStatus().isReady()
                && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN) {
                tokens.getAccessTokenForResource(URI.create(DDEndpoints.getRemoteDamWebSocketUrl()));
            }
        } catch (DBException e) {
            log.debug("DataDam session authentication will be retried", e);
        } finally {
            if (tokens.getStatus() != DBDamTokenManager.Status.SIGNED_IN) {
                updateAccess(false);
            }
            if (expiryJob.compareAndSet(attempt, null)) {
                scheduleExpiry();
            }
        }
    }

    private final class RenewalJob {
        private final Job job = Job.createSystem("Renew DataDam desktop session", monitor -> {
            expire(this);
        });
    }

    @NotNull
    public String getClientDamId() {
        return channel.getClientDamId();
    }

    @NotNull
    public DDRemoteDamChannel getChannel() {
        return channel;
    }

    @NotNull
    public DDConnectionMonitor getMonitor() {
        return channel.getMonitor();
    }

    /** Watch only the registration started by interactive sign-in, never a later reconnect. */
    public void recoverRegistrationAfterSignIn(@NotNull Runnable onRecovered) {
        if (!started.get() || closed.get() || !connectionEnabled) {
            return;
        }
        long generation = accessGeneration.get();
        registrationResult().thenAccept(status -> {
            if (status.state() == DDRemoteDamChannelState.DISCONNECTED && canRecover(generation)) {
                Job.createSystem("Recover DataDam registration", monitor -> {
                    recoverRegistration(generation, onRecovered);
                }).schedule();
            }
        });
    }

    private boolean canRecover(long generation) {
        return generation == accessGeneration.get() && !closed.get() && connectionEnabled
            && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN && channel.getMonitor().isDamRegistrationRejected();
    }

    private void recoverRegistration(long generation, @NotNull Runnable onRecovered) {
        try {
            if (!canRecover(generation) || !registrationRecovery.recover(tokens, channel.getHandshake(), () -> canRecover(generation))) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (DBException e) {
            log.warn("Could not recover DataDam registration", e);
            return;
        }
        if (!canRecover(generation)) {
            return;
        }
        updateAccess(false);
        registrationResult().thenAccept(status -> {
            if (status.isReady() && generation == accessGeneration.get()) {
                onRecovered.run();
            }
        });
    }

    @NotNull
    private CompletionStage<DDRemoteDamChannelStatus> registrationResult() {
        var result = new CompletableFuture<DDRemoteDamChannelStatus>();
        // observeState also delivers the current state if the handshake has already finished.
        var subscription = channel.observeState(status -> {
            if (status.state() != DDRemoteDamChannelState.CONNECTING) {
                result.complete(status);
            }
        });
        return result.whenComplete((status, error) -> subscription.close());
    }

    @NotNull
    private String getUserIdentity() {
        JsonObject claims = tokens.getUnverifiedTokenClaims();
        var email = claims == null ? null : claims.get("email");
        return email != null && email.isJsonPrimitive() && email.getAsJsonPrimitive().isString()
            ? email.getAsString() : "";
    }

    public synchronized void setConnectionEnabled(boolean enabled) {
        if (closed.get()) {
            return;
        }
        connectionEnabled = enabled;
        if (!enabled) {
            accessGeneration.incrementAndGet();
            cancelExpiry();
            rpcInitializationRetry.cancel();
            rpc.suspend(false);
            channel.pause();
        } else {
            updateAccess(false);
        }
    }

    @NotNull
    public MessagingRpcEndpoint getRpc() throws DBException {
        return rpc.getRpc();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            cancelExpiry();
            DBDamSettingsStore.getInstance().updateSettings(null);
            if (preferenceStore != null) {
                preferenceStore.removePropertyChangeListener(preferenceListener);
            }
            rpcInitializationRetry.cancel();
            tokens.removeAccessListener(accessListener);
            DDRemoteDamSubscription observation = readyObservation.getAndSet(null);
            if (observation != null) {
                observation.close();
            }
            try {
                rpc.close();
            } finally {
                channel.close();
            }
        }
    }

    private void updateAccess(boolean initial) {
        if (closed.get() || !started.get()) {
            return;
        }
        var status = tokens.getStatus();
        synchronized (this) {
            if (closed.get()) {
                return;
            }
            if (connectionEnabled && status == DBDamTokenManager.Status.SIGNED_IN) {
                if (rpc.resume(initial)) {
                    channel.start();
                }
            } else if (rpc.suspend(initial)) {
                channel.pause();
            }
        }
    }
}
