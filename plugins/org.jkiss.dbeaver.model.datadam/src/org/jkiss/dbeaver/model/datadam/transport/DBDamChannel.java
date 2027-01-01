/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.model.datadam.transport;

import com.dbeaver.datadam.api.base.DDProtocolVersion;
import com.dbeaver.datadam.dam.remote.api.DDRemoteDamProtocol;
import com.dbeaver.datadam.dam.remote.api.DDRemoteDamProtocol.WireVersion;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamMessage;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamRegistrationRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSessionInfo;
import com.dbeaver.datadam.dam.remote.api.requestreply.DDRemoteDamRequestReplyTransport;
import com.dbeaver.datadam.dam.remote.api.transport.*;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.app.DBPPlatformLanguageManager;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.auth.DBDamSecretStore;
import org.jkiss.dbeaver.model.datadam.internal.DDConnectionMessages;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.DBeaverNotifications;
import org.jkiss.utils.BaseWebSocketClient;
import org.jkiss.utils.HttpConstants;

import java.net.URI;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class DBDamChannel implements DDRemoteDamChannel {

    private static final Log log = Log.getLog(DBDamChannel.class);

    private static final String HEADER_ACCEPT_LANGUAGE = "Accept-Language";

    // The limit applies to the complete UTF-8 WebSocket message, including RPC JSON and Base64 ciphertext.
    private static final int MAX_MESSAGE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_PENDING_MESSAGES = 64;
    private static final long CONNECT_TIMEOUT_MILLIS = 30_000;
    private static final Duration MESSAGE_TIMEOUT = Duration.ofSeconds(10);
    private static final long CLOSE_TIMEOUT_MILLIS = 1_000;
    private static final Duration HEARTBEAT_TIMEOUT = Duration.ofSeconds(90);
    private static final long RETRY_MILLIS = 5_000;

    // Remote Dam also uses 1008 for authentication expiry, timeouts and Dam deletion.
    private static final int POLICY_VIOLATION = 1008;
    private static final String USER_DELETED = "User deleted";

    private final Object lock = new Object();
    private final DDConnectionMonitor monitor = new DDConnectionMonitor();
    private final URI endpoint;
    private final DDRemoteDamHandshakeRequest hello;
    private final TokenProvider tokens;
    private final RegistrationProvider registrations;
    private volatile String clientDamId;
    private final Supplier<BaseWebSocketClient> clients;
    private final Supplier<String> uiLanguageTag;
    private final Duration heartbeatTimeout;
    private final long retryDelayMillis;
    private final long messageTimeoutMillis;
    private final List<Registration<DDRemoteDamMessageListener>> messageListeners = new ArrayList<>();
    private final List<StateObservation> stateObservers = new ArrayList<>();
    private final ChannelJob delivery = new ChannelJob("Deliver Desktop messages", this::deliver);
    private final DDRemoteDamStreamEndpoint streams = new DDRemoteDamStreamEndpoint(
        message -> sendStreamFrame(new TextFrame(DDRemoteDamProtocol.encode(message))),
        frame -> sendStreamFrame(new BinaryFrame(frame)),
        MAX_PENDING_MESSAGES
    );
    private DDRemoteDamChannelStatus status = new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null);
    private boolean running;
    private boolean closed;
    private boolean deliveryScheduled;
    private boolean recovering;
    private boolean allowNewRegistration;

    @Nullable
    private String resumeSessionId;
    private Attempt current;

    @FunctionalInterface
    public interface TokenProvider {
        @Nullable
        String getAccessToken(@NotNull URI resource) throws DBException;

        @Nullable
        default String refreshRejectedToken(@NotNull URI resource, @NotNull String rejectedToken) throws DBException {
            return null;
        }

        default boolean signOutDeletedUser(@NotNull BooleanSupplier isCurrent) throws DBException {
            return false;
        }
    }

    @FunctionalInterface
    interface RegistrationProvider {
        @NotNull
        DDRemoteDamRegistrationRequest.Hello getRegistration(
            @NotNull DDRemoteDamHandshakeRequest hello, @NotNull String token, boolean registerNew
        ) throws DBException;
    }

    public DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens
    ) throws DBException {
        this(endpoint, hello, tokens, BaseWebSocketClient::new);
    }

    public DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens,
        @NotNull Supplier<BaseWebSocketClient> clients
    ) throws DBException {
        this(endpoint, hello, tokens, DBDamSecretStore.getInstance()::getRegistration, clients);
    }

    DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens,
        @NotNull RegistrationProvider registrations,
        @NotNull Supplier<BaseWebSocketClient> clients
    ) throws DBException {
        this(endpoint, hello, tokens, registrations, clients, HEARTBEAT_TIMEOUT, Duration.ofMillis(RETRY_MILLIS));
    }

    DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens,
        @NotNull RegistrationProvider registrations,
        @NotNull Supplier<BaseWebSocketClient> clients,
        @NotNull Duration heartbeatTimeout,
        @NotNull Duration retryDelay
    ) throws DBException {
        this(endpoint, hello, tokens, registrations, clients, DBDamChannel::getWorkbenchLanguageTag,
            heartbeatTimeout, retryDelay, MESSAGE_TIMEOUT);
    }

    DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens,
        @NotNull RegistrationProvider registrations,
        @NotNull Supplier<BaseWebSocketClient> clients,
        @NotNull Supplier<String> uiLanguageTag,
        @NotNull Duration heartbeatTimeout,
        @NotNull Duration retryDelay,
        @NotNull Duration messageTimeout
    ) throws DBException {
        DDEndpoints.requireSecureWebSocketTransport(endpoint);
        this.endpoint = endpoint;
        this.hello = hello;
        this.clientDamId = hello.clientDamId();
        this.tokens = tokens;
        this.registrations = registrations;
        this.clients = clients;
        this.uiLanguageTag = uiLanguageTag;
        this.heartbeatTimeout = heartbeatTimeout;
        this.retryDelayMillis = retryDelay.toMillis();
        this.messageTimeoutMillis = messageTimeout.toMillis();
        if (DDRemoteDamProtocol.encodeHandshakeRequest(hello).getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new DBException("Desktop hello exceeds the message size limit");
        }
    }

    public void start() {
        start(false);
    }

    public void startAfterSignIn() {
        start(true);
    }

    private void start(boolean interactive) {
        synchronized (lock) {
            if (closed || running) {
                return;
            }
            monitor.clearRegistrationRejection();
            running = true;
            recovering = false;
            allowNewRegistration = interactive;
            scheduleAttempt(0, false);
        }
        notifyStateObservers();
    }

    public void pause() {
        stop(false);
    }

    /** Obtains and sends renewed credentials off the access-service notification thread. */
    public void refreshAuthentication() {
        synchronized (lock) {
            if (current != null) {
                current.authenticationRequested = true;
                if (current.session != null && current.authenticationRefresh) {
                    current.authentication.schedule();
                }
            }
        }
    }

    private void refreshAuthentication(@NotNull Attempt attempt) {
        try {
            String token = tokens.getAccessToken(endpoint);
            if (token == null || token.isBlank()) {
                return;
            }
            String encoded = DDRemoteDamProtocol.encodeAuthenticationRequest(token);
            if (encoded.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
                log.warn("DataDam authentication message exceeds the message size limit");
                return;
            }
            synchronized (lock) {
                if (current == attempt && attempt.session != null) {
                    // Keep one priority control frame so application traffic cannot delay token renewal until expiry.
                    attempt.authenticationMessage = new Outgoing(new TextFrame(encoded));
                    wakeSender(attempt);
                }
            }
        } catch (DBException e) {
            log.debug("Cannot renew DataDam desktop channel authentication", e);
        }
    }

    @Override
    public void close() {
        stop(true);
    }

    private void stop(boolean terminal) {
        Attempt stopped;
        synchronized (lock) {
            running = false;
            closed |= terminal;
            resumeSessionId = null;
            clientDamId = hello.clientDamId();
            stopped = current;
            if (stopped != null) {
                detach(stopped, false);
            }
            updateStatus(new DDRemoteDamChannelStatus(
                closed ? DDRemoteDamChannelState.CLOSED : DDRemoteDamChannelState.DISCONNECTED, null));
            if (terminal) {
                messageListeners.clear();
            }
        }
        if (stopped != null) {
            cleanup(stopped, true);
        }
        notifyStateObservers();
    }

    @NotNull
    public String getClientDamId() {
        return clientDamId;
    }

    @NotNull
    public DDConnectionMonitor getMonitor() {
        return monitor;
    }

    @Override
    @NotNull
    public DDRemoteDamChannelStatus getStatus() {
        synchronized (lock) {
            return status;
        }
    }

    @Override
    @NotNull
    public DDRemoteDamSubscription observeState(@NotNull Consumer<DDRemoteDamChannelStatus> observer) {
        StateObservation observation = new StateObservation(observer);
        synchronized (lock) {
            observation.pending.add(status);
            if (!closed) {
                stateObservers.add(observation);
            }
        }
        observation.deliverPendingStates();
        return observation;
    }

    private void updateStatus(@NotNull DDRemoteDamChannelStatus next) {
        if (status.state() != DDRemoteDamChannelState.CLOSED && !status.equals(next)) {
            status = next;
            monitor.stateChanged(next, !recovering || next.isReady() || !running);
            for (StateObservation observation : stateObservers) {
                observation.pending.add(next);
            }
        }
    }

    private void notifyStateObservers() {
        List<StateObservation> observers;
        synchronized (lock) {
            observers = List.copyOf(stateObservers);
        }
        for (StateObservation observation : observers) {
            observation.deliverPendingStates();
        }
    }

    @Override
    @NotNull
    public CompletionStage<Void> send(@NotNull DDRemoteDamMessage message) {
        Attempt attempt;
        synchronized (lock) {
            attempt = current;
            if (attempt == null || attempt.session == null) {
                return failed("Desktop message channel is not connected");
            }
        }
        var wire = attempt.legacy;
        return send(wire == null ? message : wire.request(message), attempt);
    }

    @NotNull
    public DDRemoteDamStreams streams() {
        return streams;
    }

    public boolean supportsStreaming() throws DBException {
        synchronized (lock) {
            if (current == null || current.session == null) {
                throw new DBException("Desktop message channel is not connected");
            }
            return current.wireVersion == WireVersion.V2;
        }
    }

    @NotNull
    private CompletionStage<Void> send(@NotNull DDRemoteDamMessage message, @NotNull Attempt source) {
        var frame = new TextFrame(DDRemoteDamProtocol.encode(message));
        if (frame.bytes() > MAX_MESSAGE_BYTES) {
            traceRpc("send rejected (size limit)", message);
            return failed("Desktop message exceeds the message size limit");
        }
        var outgoing = new Outgoing(frame);
        String rejection = enqueueOutgoing(outgoing, source);
        traceRpc(rejection == null ? "send queued" : "send rejected", message);
        if (rejection == null && log.isDebugEnabled() && "datadam.requestreply.v1".equals(message.type())) {
            outgoing.result.whenComplete((ignored, failure) -> {
                if (failure != null) {
                    traceRpc("send failed", message);
                }
            });
        }
        return rejection == null ? outgoing.result : failed(rejection);
    }

    @Nullable
    private String enqueueOutgoing(@NotNull Outgoing outgoing, @NotNull Attempt source) {
        synchronized (lock) {
            Attempt attempt = current;
            if (attempt == null || attempt.session == null) {
                return "Desktop message channel is not connected";
            }
            if (source != attempt) {
                return "Desktop message source connection is no longer active";
            }
            return enqueueReady(attempt, outgoing) ? null : "Desktop message send queue is full";
        }
    }

    private boolean enqueueReady(@NotNull Attempt attempt, @NotNull Outgoing outgoing) {
        if (attempt.outgoing.size() + (attempt.sending == null ? 0 : 1) >= MAX_PENDING_MESSAGES) {
            return false;
        }
        attempt.outgoing.add(outgoing);
        wakeSender(attempt);
        return true;
    }

    @NotNull
    private CompletionStage<Void> sendStreamFrame(@NotNull Frame frame) {
        Attempt attempt;
        synchronized (lock) {
            attempt = current;
            if (attempt == null || attempt.session == null) {
                return failed("Desktop message channel is not connected");
            }
            if (attempt.wireVersion != WireVersion.V2) {
                return failed("The server does not support streaming");
            }
        }
        var outgoing = new Outgoing(frame);
        String rejection = enqueueOutgoing(outgoing, attempt);
        if (rejection != null) {
            finish(attempt, true);
            return failed(rejection);
        }
        return outgoing.result;
    }

    @NotNull
    private static CompletionStage<Void> failed(@NotNull String message) {
        return CompletableFuture.failedFuture(new DBException(message));
    }

    @Override
    @NotNull
    public DDRemoteDamSubscription subscribe(@NotNull String topic, @NotNull DDRemoteDamMessageListener listener) {
        return registerMessageListener(Objects.requireNonNull(topic), null, listener);
    }

    @Override
    @NotNull
    public DDRemoteDamSubscription subscribeDirect(@NotNull DDRemoteDamMessageListener listener) {
        return registerMessageListener(null, null, listener);
    }

    @Override
    @NotNull
    public DDRemoteDamSubscription subscribeReplies(@NotNull String requestTopic, @NotNull DDRemoteDamMessageListener listener) {
        return registerMessageListener(null, DDRemoteDamRequestReplyTransport.V1.replyPrefix(requestTopic), listener);
    }

    @NotNull
    private DDRemoteDamSubscription registerMessageListener(
        @Nullable String topic,
        @Nullable String replyPrefix,
        @NotNull DDRemoteDamMessageListener listener
    ) {
        synchronized (lock) {
            var registration = new Registration<>(topic, replyPrefix, listener, messageListeners);
            if (!closed) {
                messageListeners.add(registration);
            }
            return registration;
        }
    }

    private void scheduleAttempt(long delay, boolean registerNew) {
        Attempt attempt = new Attempt(resumeSessionId, registerNew);
        current = attempt;
        updateStatus(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.CONNECTING, null));
        attempt.connect.schedule(delay);
    }

    private boolean isCurrent(@NotNull Attempt attempt) {
        synchronized (lock) {
            return current == attempt;
        }
    }

    private void connect(@NotNull Attempt attempt) {
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            attempt.connectDeadline.schedule(CONNECT_TIMEOUT_MILLIS);
        }
        try {
            String token = tokens.getAccessToken(endpoint);
            if (token == null || token.isBlank()) {
                finish(attempt, false, DDConnectionMessages.token_unavailable);
                return;
            }
            if (!isCurrent(attempt)) {
                return;
            }
            String registration;
            try {
                registration = encodeRegistration(attempt, token);
            } catch (DBException | RuntimeException e) {
                finish(attempt, false, DDConnectionMessages.dam_secret_failed, null, DDConnectionMonitor.RegistrationRejection.GENERAL);
                return;
            }
            if (registration.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
                finish(attempt, false, DDConnectionMessages.invalid_message, null, DDConnectionMonitor.RegistrationRejection.GENERAL);
                return;
            }
            if (!isCurrent(attempt)) {
                return;
            }
            BaseWebSocketClient client = clients.get();
            boolean accepted;
            synchronized (lock) {
                accepted = current == attempt;
                if (accepted) {
                    clientDamId = attempt.clientDamId;
                    attempt.client = client;
                    attempt.outgoing.add(new Outgoing(new TextFrame(registration)));
                }
            }
            if (!accepted) {
                client.close();
                return;
            }
            Map<String, String> headers = new HashMap<>();
            headers.put(HttpConstants.HEADER_AUTHORIZATION, HttpConstants.BEARER_PREFIX + token);
            headers.put(HEADER_ACCEPT_LANGUAGE, uiLanguageTag.get());
            if (hello.protocolVersion() != null) {
                headers.put(DDProtocolVersion.HTTP_HEADER, hello.protocolVersion());
            }
            WebSocket socket;
            try {
                socket = client.connect(endpoint, headers, attempt.listener);
            } catch (ExecutionException e) {
                if (!(e.getCause() instanceof WebSocketHandshakeException handshake)
                    || handshake.getResponse().statusCode() != HttpConstants.CODE_UNAUTHORIZED || !isCurrent(attempt)) {
                    throw e;
                }
                // Retry this handshake once, within the original connection deadline.
                String renewed = tokens.refreshRejectedToken(endpoint, token);
                if (renewed == null || renewed.isBlank() || !isCurrent(attempt)) {
                    throw e;
                }
                headers.put(HttpConstants.HEADER_AUTHORIZATION, HttpConstants.BEARER_PREFIX + renewed);
                socket = client.connect(endpoint, headers, attempt.listener);
            }
            if (!isCurrent(attempt)) {
                socket.abort();
            }
        } catch (DBException e) {
            finish(attempt, true, DDConnectionMessages.token_failed, e);
        } catch (InterruptedException e) {
            finish(attempt, true);
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            finish(attempt, !isAuthorizationFailure(e), NLS.bind(DDConnectionMessages.connect_failed, e.getClass().getSimpleName()), e);
        }
    }

    @NotNull
    private static String getWorkbenchLanguageTag() {
        if (DBWorkbench.isPlatformStarted() && DBWorkbench.getPlatform() instanceof DBPPlatformLanguageManager languageManager) {
            return languageManager.getPlatformLanguage().getLanguageTag();
        }
        return Locale.ENGLISH.toLanguageTag();
    }

    @NotNull
    private String encodeRegistration(@NotNull Attempt attempt, @NotNull String token) throws DBException {
        var registration = registrations.getRegistration(hello, token, attempt.registerNew);
        attempt.clientDamId = registration.request().clientDamId();
        if (attempt.resumeSessionId == null) {
            return DDRemoteDamProtocol.encodeHandshakeRequest(registration.request(), registration.damSecret());
        }
        return DDRemoteDamProtocol.encodeReconnectRequest(new DDRemoteDamRegistrationRequest.Resume(
            attempt.resumeSessionId, registration.damSecret()));
    }

    private static boolean isAuthorizationFailure(@NotNull Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof WebSocketHandshakeException handshake) {
                int status = handshake.getResponse().statusCode();
                boolean rejected = status == 401 || status == 403;
                if (rejected) {
                    log.warn("DataDam connection rejected: HTTP " + status);
                }
                return rejected;
            }
        }
        return false;
    }

    private boolean acceptSocket(@NotNull Attempt attempt, @NotNull WebSocket socket) {
        synchronized (lock) {
            if (current != attempt) {
                return false;
            }
            attempt.socket = socket;
            monitor.opened();
            attempt.readyDeadline.schedule(messageTimeoutMillis);
            attempt.lastActivityNanos = System.nanoTime();
            if (heartbeatTimeout.isPositive()) {
                attempt.idleCheck.schedule(Math.max(1, heartbeatTimeout.toMillis()));
            }
            wakeSender(attempt);
        }
        attempt.connectDeadline.cancel();
        return true;
    }

    private void wakeSender(@NotNull Attempt attempt) {
        if (!attempt.senderScheduled) {
            attempt.senderScheduled = true;
            attempt.sender.schedule();
        }
    }

    private void sendPending(@NotNull Attempt attempt) {
        while (true) {
            Outgoing outgoing;
            WebSocket socket;
            synchronized (lock) {
                if (current != attempt || attempt.outgoing.isEmpty() && attempt.authenticationMessage == null) {
                    attempt.senderScheduled = false;
                    return;
                }
                if (attempt.authenticationMessage != null) {
                    outgoing = attempt.authenticationMessage;
                    attempt.authenticationMessage = null;
                } else {
                    outgoing = attempt.outgoing.removeFirst();
                }
                attempt.sending = outgoing;
                socket = attempt.socket;
            }
            int sentBytes;
            try {
                if (socket == null) {
                    throw new DBException("Desktop socket is unavailable");
                }
                sentBytes = outgoing.frame.bytes();
                outgoing.frame.send(socket).get(messageTimeoutMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                finish(attempt, true);
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                finish(attempt, true, NLS.bind(DDConnectionMessages.send_failed, e.getClass().getSimpleName()));
                return;
            }
            boolean accepted;
            synchronized (lock) {
                accepted = current == attempt;
                if (accepted) {
                    monitor.sent(sentBytes);
                    attempt.sending = null;
                }
            }
            if (accepted) {
                outgoing.result.complete(null);
            }
        }
    }

    private void received(@NotNull Attempt attempt, @NotNull Frame frame) {
        boolean overflow;
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            overflow = attempt.incoming.size() >= MAX_PENDING_MESSAGES;
            if (!overflow) {
                attempt.incoming.add(frame);
                wakeDelivery();
            }
        }
        if (overflow) {
            finish(attempt, true, DDConnectionMessages.incoming_queue_full);
        }
    }

    private void wakeDelivery() {
        if (!deliveryScheduled) {
            deliveryScheduled = true;
            delivery.schedule();
        }
    }

    private void deliver() {
        while (true) {
            Attempt attempt;
            Frame frame;
            synchronized (lock) {
                attempt = current;
                frame = attempt != null ? attempt.incoming.pollFirst() : null;
                if (frame == null) {
                    deliveryScheduled = false;
                    return;
                }
            }
            if (attempt != null) {
                try {
                    switch (frame) {
                        case TextFrame text -> deliverText(attempt, text.text());
                        case BinaryFrame binary -> deliverBinary(attempt, binary.payload());
                    }
                } catch (DDRemoteDamProtocol.VersionMismatchException e) {
                    finish(attempt, false, e.getMessage(), null, DDConnectionMonitor.RegistrationRejection.UNSUPPORTED_PROTOCOL_VERSION);
                } catch (RuntimeException e) {
                    finish(attempt, true, DDConnectionMessages.invalid_message);
                }
            }
        }
    }

    private void deliverBinary(@NotNull Attempt attempt, @NotNull ByteBuffer payload) {
        boolean streaming;
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            streaming = attempt.wireVersion == WireVersion.V2;
        }
        if (!streaming) {
            finish(attempt, true, DDConnectionMessages.binary_message);
            return;
        }
        streams.receive(DDRemoteDamStreamProtocol.decodeChunk(payload));
    }

    private void deliverText(@NotNull Attempt attempt, @NotNull String text) {
        DDRemoteDamSessionInfo session;
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            session = attempt.session;
        }
        if (session == null) {
            var negotiation = DDRemoteDamProtocol.negotiateReady(text);
            var response = negotiation.response();
            if (attempt.resumeSessionId != null && !attempt.resumeSessionId.equals(response.damSessionId())) {
                finish(attempt, false, DDConnectionMessages.invalid_message);
                return;
            }
            var ready = new DDRemoteDamSessionInfo(
                hello.appDeploymentId(), hello.appInstanceId(), response.damSessionId(), response.settings(), response.accountId());
            synchronized (lock) {
                if (current != attempt) {
                    return;
                }
                resumeSessionId = response.damSessionId();
                allowNewRegistration = false;
                attempt.session = ready;
                attempt.wireVersion = negotiation.version();
                if (attempt.wireVersion == WireVersion.V1) {
                    attempt.legacy = new DDRemoteDamRequestReplyTransport.V1();
                }
                attempt.authenticationRefresh = response.authenticationRefresh();
                if (attempt.authenticationRequested && attempt.authenticationRefresh) {
                    attempt.authentication.schedule();
                }
                recovering = false;
                updateStatus(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.CONNECTED, ready));
            }
            attempt.connectDeadline.cancel();
            attempt.readyDeadline.cancel();
            log.debug("DataDam desktop session established");
            notifyStateObservers();
        } else {
            DDRemoteDamMessage frame = DDRemoteDamProtocol.decode(text);
            var control = attempt.wireVersion == WireVersion.V2 ? DDRemoteDamStreamProtocol.decode(frame) : null;
            if (control != null) {
                streams.receive(control);
                return;
            }
            var wire = attempt.legacy;
            if (wire == null) {
                deliverMessage(attempt, session, frame, null, reply -> send(reply, attempt));
                return;
            }
            var incoming = wire.receive(frame);
            if (incoming == null) {
                return;
            }
            deliverMessage(attempt, session, incoming.message(), incoming.replyPrefix(), reply -> send(incoming.reply(reply), attempt));
        }
    }

    private void deliverMessage(
        @NotNull Attempt attempt,
        @NotNull DDRemoteDamSessionInfo session,
        @NotNull DDRemoteDamMessage message,
        @Nullable String replyPrefix,
        @NotNull DDRemoteDamMessageListener.ReplySender sender
    ) {
        traceRpc("received", message);
        List<Registration<DDRemoteDamMessageListener>> listeners;
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            listeners = messageListeners.stream()
                .filter(registration -> Objects.equals(message.topic(), registration.topic))
                .filter(registration -> replyPrefix == null || replyPrefix.equals(registration.replyPrefix))
                .toList();
        }
        notifyListeners(listeners, listener -> {
            if (isCurrent(attempt)) {
                listener.onMessage(session, message, sender);
            }
        });
    }

    private static void traceRpc(@NotNull String action, @NotNull DDRemoteDamMessage message) {
        if (!log.isDebugEnabled() || !"datadam.requestreply.v1".equals(message.type())) {
            return;
        }
        Object data = message.payload().get("data");
        Object operation = data instanceof Map<?, ?> rpc ? rpc.get("operation") : null;
        Object error = data instanceof Map<?, ?> rpc ? rpc.get("error") : message.payload().get("error");
        log.debug("DataDam RPC " + action + " service=" + safeRpcLabel(message.topic())
            + " requestId=" + safeRpcLabel(message.payload().get("requestId"))
            + " type=" + safeRpcLabel(message.payload().get("type"))
            + (operation == null ? "" : " operation=" + safeRpcLabel(operation))
            + (error == null ? "" : " error=" + safeRpcLabel(error)));
    }

    @NotNull
    private static String safeRpcLabel(@Nullable Object value) {
        if (!(value instanceof String text) || text.isEmpty() || text.length() > 256) {
            return "<invalid>";
        }
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (!Character.isLetterOrDigit(character) && "._$(),[]-".indexOf(character) < 0) {
                return "<invalid>";
            }
        }
        return text;
    }

    private static <T> void notifyListeners(
        @NotNull List<Registration<T>> listeners,
        @NotNull Consumer<T> notification
    ) {
        for (Registration<T> registration : listeners) {
            if (registration.active) {
                try {
                    notification.accept(registration.listener);
                } catch (RuntimeException e) {
                    log.error("Desktop message listener failed", e);
                }
            }
        }
    }

    private void deadline(@NotNull Attempt attempt, boolean waitingForReady) {
        synchronized (lock) {
            if (current != attempt || attempt.session != null || !waitingForReady && attempt.socket != null) {
                return;
            }
            recordFailure(waitingForReady ? DDConnectionMessages.handshake_timeout : DDConnectionMessages.connect_timeout, null);
            detach(attempt, true);
        }
        cleanup(attempt, false);
        notifyStateObservers();
    }

    private void checkIdle(@NotNull Attempt attempt) {
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            long remaining = heartbeatTimeout.toNanos() - (System.nanoTime() - attempt.lastActivityNanos);
            if (remaining > 0) {
                attempt.idleCheck.schedule(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
                return;
            }
            recordFailure(DDConnectionMessages.interrupted, null);
            detach(attempt, true);
        }
        cleanup(attempt, false);
        notifyStateObservers();
    }

    private void finish(@NotNull Attempt attempt, boolean retry) {
        finish(attempt, retry, DDConnectionMessages.interrupted);
    }

    private void finish(@NotNull Attempt attempt, boolean retry, @NotNull String failure) {
        finish(attempt, retry, failure, null);
    }

    private void finish(@NotNull Attempt attempt, boolean retry, @NotNull String failure, @Nullable Throwable cause) {
        finish(attempt, retry, failure, cause, null);
    }

    private void finish(
        @NotNull Attempt attempt,
        boolean retry,
        @NotNull String failure,
        @Nullable Throwable cause,
        @Nullable DDConnectionMonitor.RegistrationRejection registrationRejection
    ) {
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            if (!retry) {
                // Missing or rejected credentials end recovery and must remain visible to the user.
                recovering = false;
                resumeSessionId = null;
            }
            if (registrationRejection != null) {
                monitor.registrationRejected(failure, registrationRejection);
                log.warn("DataDam desktop channel registration rejected: " + failure);
            } else {
                recordFailure(failure, cause);
            }
            detach(attempt, retry);
        }
        cleanup(attempt, false);
        notifyStateObservers();
    }

    private boolean registerNewDamAfterRejection(@NotNull Attempt attempt) {
        synchronized (lock) {
            if (current != attempt || !allowNewRegistration || attempt.session != null || attempt.resumeSessionId != null) {
                return false;
            }
            // A reset keyring can leave a valid token but no secret for the previous registration.
            // Never replace the server-side Dam or generate another ID on subsequent failures.
            allowNewRegistration = false;
            log.error("DataDam rejected the desktop registration after sign-in. Registering a new Dam.");
            detach(attempt, false);
            running = true;
            scheduleAttempt(0, true);
        }
        cleanup(attempt, false);
        notifyStateObservers();
        return true;
    }

    private boolean restartAfterExpiredResume(@NotNull Attempt attempt) {
        synchronized (lock) {
            if (current != attempt || attempt.resumeSessionId == null || attempt.session != null) {
                return false;
            }
            resumeSessionId = null;
            detach(attempt, true);
        }
        cleanup(attempt, false);
        notifyStateObservers();
        return true;
    }

    private void recordFailure(@NotNull String failure, @Nullable Throwable cause) {
        if (!recovering) {
            monitor.failed(failure);
            log.debug(new DBException("DataDam desktop channel failed: " + failure, cause));
        }
    }

    private void detach(@NotNull Attempt attempt, boolean retry) {
        current = null;
        monitor.disconnected();
        updateStatus(new DDRemoteDamChannelStatus(
            closed ? DDRemoteDamChannelState.CLOSED : DDRemoteDamChannelState.DISCONNECTED, null));
        attempt.incoming.clear();
        attempt.failed.addAll(attempt.outgoing);
        attempt.outgoing.clear();
        attempt.authenticationMessage = null;
        if (attempt.sending != null) {
            attempt.failed.add(attempt.sending);
            attempt.sending = null;
        }
        if (retry && running && !closed) {
            // Keep the first failure visible, but do not add events or log entries for background retries.
            recovering = true;
            scheduleAttempt(retryDelayMillis, false);
        } else {
            running = false;
        }
    }

    private void cleanup(@NotNull Attempt attempt, boolean graceful) {
        attempt.connect.cancel();
        attempt.connectDeadline.cancel();
        attempt.readyDeadline.cancel();
        attempt.idleCheck.cancel();
        attempt.sender.cancel();
        attempt.authentication.cancel();
        streams.reset();
        DBException failure = new DBException("Desktop Dam session closed");
        for (Outgoing outgoing : attempt.failed) {
            outgoing.result.completeExceptionally(failure);
        }
        attempt.failed.clear();
        WebSocket socket = attempt.socket;
        if (graceful && socket != null) {
            try {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "").orTimeout(CLOSE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                    .whenComplete((ignored, error) -> dispose(attempt));
                return;
            } catch (RuntimeException e) {
                log.debug("Desktop message socket could not close gracefully");
            }
        }
        dispose(attempt);
    }

    private void dispose(@NotNull Attempt attempt) {
        try {
            if (attempt.socket != null) {
                attempt.listener.abortSocket(attempt.socket);
            }
        } catch (RuntimeException e) {
            log.debug("Dam client message socket could not be aborted", e);
        }
        if (attempt.client != null) {
            try {
                attempt.client.close();
            } catch (RuntimeException e) {
                log.debug("Dam message client could not be closed", e);
            }
        }
    }

    private final class Attempt {
        private final boolean registerNew;
        private String clientDamId;
        @Nullable
        private final String resumeSessionId;
        private final AttemptListener listener = new AttemptListener(this);
        private final ChannelJob connect = new ChannelJob("Connect client Dam message channel", () -> connect(this));
        private final ChannelJob connectDeadline = new ChannelJob("Client Dam session deadline", () -> deadline(this, false));
        private final ChannelJob readyDeadline = new ChannelJob("Client Dam ready deadline", () -> deadline(this, true));
        private final ChannelJob idleCheck = new ChannelJob("Check client Dam heartbeat", () -> checkIdle(this));
        private final ChannelJob sender = new ChannelJob("Send Dam client messages", () -> sendPending(this));
        private final ChannelJob authentication = new ChannelJob("Renew client Dam authentication", () -> refreshAuthentication(this));
        private final ArrayDeque<Frame> incoming = new ArrayDeque<>();
        private final ArrayDeque<Outgoing> outgoing = new ArrayDeque<>();
        private final List<Outgoing> failed = new ArrayList<>();
        @Nullable
        private BaseWebSocketClient client;
        @Nullable
        private WebSocket socket;
        @Nullable
        private DDRemoteDamSessionInfo session;
        @Nullable
        private WireVersion wireVersion;
        @Nullable
        private DDRemoteDamRequestReplyTransport.V1 legacy;
        @Nullable
        private Outgoing sending;
        @Nullable
        private Outgoing authenticationMessage;
        private boolean senderScheduled;
        private boolean authenticationRefresh;
        private boolean authenticationRequested;
        private long lastActivityNanos;

        private Attempt(@Nullable String resumeSessionId, boolean registerNew) {
            this.resumeSessionId = resumeSessionId;
            this.registerNew = registerNew;
        }
    }

    private final class AttemptListener extends BaseWebSocketClient.Listener {
        private final Attempt attempt;
        private final StringBuilder text = new StringBuilder();
        private int bytes;
        private boolean highSurrogate;

        private AttemptListener(@NotNull Attempt attempt) {
            this.attempt = attempt;
            setMaxBinaryMessageSize(DDRemoteDamStreamProtocol.MAX_FRAME_BYTES);
        }

        @Override
        public void activity(@NotNull WebSocket socket) {
            synchronized (lock) {
                if (current == attempt) {
                    attempt.lastActivityNanos = System.nanoTime();
                }
            }
        }

        @Override
        public void onOpen(@NotNull WebSocket socket) {
            super.onOpen(socket);
            if (!acceptSocket(attempt, socket)) {
                abortSocket(socket);
            }
        }

        @Override
        @Nullable
        public CompletionStage<?> onText(@NotNull WebSocket socket, @NotNull CharSequence data, boolean last) {
            if (!isCurrent(attempt)) {
                return null;
            }
            activity(socket);
            int previousBytes = bytes;
            for (int i = 0; i < data.length(); i++) {
                char value = data.charAt(i);
                if (highSurrogate) {
                    if (!Character.isLowSurrogate(value)) {
                        finish(attempt, true, DDConnectionMessages.invalid_message);
                        return null;
                    }
                    highSurrogate = false;
                } else if (Character.isHighSurrogate(value)) {
                    bytes += 4;
                    highSurrogate = true;
                } else if (Character.isLowSurrogate(value)) {
                    finish(attempt, true, DDConnectionMessages.invalid_message);
                    return null;
                } else {
                    bytes += value <= 0x7f ? 1 : value <= 0x7ff ? 2 : 3;
                }
                if (bytes > MAX_MESSAGE_BYTES) {
                    finish(attempt, true, DDConnectionMessages.invalid_message);
                    return null;
                }
            }
            if (last && highSurrogate) {
                finish(attempt, true, DDConnectionMessages.invalid_message);
                return null;
            }
            synchronized (lock) {
                if (current == attempt) {
                    // UTF-8 accounting spans fragments, including a split surrogate pair.
                    monitor.received(bytes - previousBytes);
                }
            }
            text.append(data);
            if (last) {
                String message = text.toString();
                text.setLength(0);
                bytes = 0;
                received(attempt, new TextFrame(message));
            }
            if (isCurrent(attempt)) {
                socket.request(1);
            }
            return null;
        }

        @Override
        @Nullable
        public CompletionStage<?> onBinary(@NotNull WebSocket socket, @NotNull ByteBuffer data, boolean last) {
            synchronized (lock) {
                if (current != attempt) {
                    return null;
                }
                monitor.received(data.remaining());
            }
            try {
                return super.onBinary(socket, data, last);
            } catch (IllegalStateException e) {
                finish(attempt, true, DDConnectionMessages.invalid_message);
                return null;
            }
        }

        @Override
        protected void binary(@NotNull ByteBuffer message) {
            var payload = ByteBuffer.allocate(message.remaining()).put(message.duplicate()).flip();
            received(attempt, new BinaryFrame(payload));
        }

        @Override
        protected void closed(int statusCode, @NotNull String reason) {
            if (statusCode == POLICY_VIOLATION && USER_DELETED.equals(reason)) {
                if (!isCurrent(attempt)) {
                    return;
                }
                try {
                    if (tokens.signOutDeletedUser(() -> isCurrent(attempt))) {
                        DBeaverNotifications.showNotification(
                            DBeaverNotifications.NT_GENERIC, "DataDam", DDConnectionMessages.user_deleted, DBPMessageType.WARNING, null);
                    }
                } catch (DBException e) {
                    log.warn("Could not clear deleted DataDam user credentials", e);
                } finally {
                    finish(attempt, false, DDConnectionMessages.user_deleted);
                }
                return;
            }
            if (statusCode == DDRemoteDamProtocol.RESUME_EXPIRED && restartAfterExpiredResume(attempt)) {
                return;
            }
            if (statusCode == DDRemoteDamProtocol.DAM_REGISTRATION_REJECTED) {
                if (!registerNewDamAfterRejection(attempt)) {
                    finish(attempt, false, DDConnectionMessages.dam_registration_rejected, null,
                        DDConnectionMonitor.RegistrationRejection.GENERAL);
                }
                return;
            }
            String failure = NLS.bind(DDConnectionMessages.remote_closed, Integer.toString(statusCode));
            if (statusCode == DDRemoteDamProtocol.REGISTRATION_LIMIT_EXCEEDED
                || statusCode == DDRemoteDamProtocol.RESUME_REJECTED
                || statusCode == DDRemoteDamProtocol.PROTOCOL_VERSION_UNSUPPORTED) {
                String safeReason = reason.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").strip();
                var rejection = statusCode == DDRemoteDamProtocol.PROTOCOL_VERSION_UNSUPPORTED
                    ? DDConnectionMonitor.RegistrationRejection.UNSUPPORTED_PROTOCOL_VERSION
                    : DDConnectionMonitor.RegistrationRejection.GENERAL;
                finish(attempt, false, safeReason.isBlank() ? failure : safeReason, null, rejection);
            } else {
                if (statusCode == WebSocket.NORMAL_CLOSURE) {
                    synchronized (lock) {
                        if (current == attempt) {
                            resumeSessionId = null;
                        }
                    }
                }
                finish(attempt, true, failure);
            }
        }

        @Override
        protected void error(@NotNull Throwable cause) {
            finish(attempt, !isAuthorizationFailure(cause),
                NLS.bind(DDConnectionMessages.websocket_error, cause.getClass().getSimpleName()), cause);
        }

        private void abortSocket(@NotNull WebSocket socket) {
            try {
                socket.abort();
            } finally {
                super.onClose(socket, WebSocket.NORMAL_CLOSURE, "");
            }
        }
    }

    private final class StateObservation implements DDRemoteDamSubscription {
        private final Consumer<DDRemoteDamChannelStatus> observer;
        private final ArrayDeque<DDRemoteDamChannelStatus> pending = new ArrayDeque<>();
        private boolean active = true;
        private boolean delivering;

        private StateObservation(@NotNull Consumer<DDRemoteDamChannelStatus> observer) {
            this.observer = observer;
        }

        private void deliverPendingStates() {
            synchronized (lock) {
                if (!active || delivering) {
                    return;
                }
                delivering = true;
            }
            while (true) {
                DDRemoteDamChannelStatus next;
                synchronized (lock) {
                    next = active ? pending.pollFirst() : null;
                    if (next == null) {
                        delivering = false;
                        if (closed) {
                            stateObservers.remove(this);
                        }
                        return;
                    }
                }
                try {
                    observer.accept(next);
                } catch (RuntimeException e) {
                    log.error("Desktop channel state observer failed", e);
                }
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                active = false;
                pending.clear();
                stateObservers.remove(this);
            }
        }
    }

    private final class Registration<T> implements DDRemoteDamSubscription {
        @Nullable
        private final String topic;
        @Nullable
        private final String replyPrefix;
        private final T listener;
        private final List<Registration<T>> owner;
        private volatile boolean active = true;

        private Registration(
            @Nullable String topic,
            @Nullable String replyPrefix,
            @NotNull T listener,
            @NotNull List<Registration<T>> owner
        ) {
            this.topic = topic;
            this.replyPrefix = replyPrefix;
            this.listener = listener;
            this.owner = owner;
        }

        @Override
        public void close() {
            synchronized (lock) {
                active = false;
                owner.remove(this);
            }
        }
    }

    private sealed interface Frame permits TextFrame, BinaryFrame {
        int bytes();

        @NotNull
        CompletableFuture<WebSocket> send(@NotNull WebSocket socket);
    }

    private record TextFrame(@NotNull String text) implements Frame {
        @Override
        public int bytes() {
            return text.getBytes(StandardCharsets.UTF_8).length;
        }

        @Override
        @NotNull
        public CompletableFuture<WebSocket> send(@NotNull WebSocket socket) {
            return socket.sendText(text, true);
        }
    }

    private record BinaryFrame(@NotNull ByteBuffer payload) implements Frame {
        @Override
        public int bytes() {
            return payload.remaining();
        }

        @Override
        @NotNull
        public CompletableFuture<WebSocket> send(@NotNull WebSocket socket) {
            return socket.sendBinary(payload, true);
        }
    }

    private record Outgoing(@NotNull Frame frame, @NotNull CompletableFuture<Void> result) {
        private Outgoing(@NotNull Frame frame) {
            this(frame, new CompletableFuture<>());
        }
    }

    private static final class ChannelJob extends AbstractJob {
        private final Object runnerLock = new Object();
        private final Runnable action;
        @Nullable
        private Thread runner;
        private boolean interrupted;

        private ChannelJob(@NotNull String name, @NotNull Runnable action) {
            super(name);
            this.action = action;
            setSystem(true);
        }

        @Override
        @NotNull
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            synchronized (runnerLock) {
                runner = Thread.currentThread();
            }
            try {
                if (!monitor.isCanceled()) {
                    action.run();
                }
                return Status.OK_STATUS;
            } finally {
                synchronized (runnerLock) {
                    runner = null;
                    if (interrupted) {
                        // Clear our cancellation interrupt before returning the worker to the job pool.
                        //noinspection ResultOfMethodCallIgnored
                        Thread.interrupted();
                        interrupted = false;
                    }
                }
            }
        }

        @Override
        protected void canceling() {
            interruptRunner();
        }

        private void interruptRunner() {
            synchronized (runnerLock) {
                if (runner != null && runner.threadId() != Thread.currentThread().threadId()) {
                    interrupted = true;
                    runner.interrupt();
                }
            }
        }
    }
}
