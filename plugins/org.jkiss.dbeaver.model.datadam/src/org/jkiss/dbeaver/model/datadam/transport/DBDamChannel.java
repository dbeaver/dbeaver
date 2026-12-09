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
package org.jkiss.dbeaver.model.datadam.transport;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamProtocol;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamMessage;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamRegistrationRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSecret;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSessionInfo;
import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamRpcTransport;
import com.dbeaver.datadam.dam.remote.api.transport.*;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.Cancel;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.Control;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.Credit;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.End;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.Error;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.Start;
import com.dbeaver.messaging.requestreply.MessagingRequestReplyOptions;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.auth.DBDamSecretStore;
import org.jkiss.dbeaver.model.datadam.internal.DDConnectionMessages;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.utils.BaseWebSocketClient;
import org.jkiss.utils.HttpConstants;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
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
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public final class DBDamChannel implements DDRemoteDamChannel {

    private static final Log log = Log.getLog(DBDamChannel.class);

    // The limit applies to the complete UTF-8 WebSocket message, including RPC JSON and Base64 ciphertext.
    private static final int MAX_MESSAGE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_BINARY_MESSAGE_BYTES =
        DDRemoteDamStreamProtocol.CHUNK_HEADER_BYTES + DDRemoteDamStreamProtocol.MAX_CHUNK_BYTES;
    private static final int MAX_PENDING_MESSAGES = 64;
    private static final int MAX_STREAM_RECEIVE_BYTES = MAX_PENDING_MESSAGES * DDRemoteDamStreamProtocol.MAX_CHUNK_BYTES;
    private static final long CONNECT_TIMEOUT_MILLIS = 30_000;
    private static final long READY_TIMEOUT_MILLIS = 10_000;
    private static final long SEND_TIMEOUT_MILLIS = 10_000;
    private static final long CLOSE_TIMEOUT_MILLIS = 1_000;
    private static final Duration HEARTBEAT_TIMEOUT = Duration.ofSeconds(90);
    private static final long RETRY_MILLIS = 5_000;

    private final Object lock = new Object();
    private final DDConnectionMonitor monitor = new DDConnectionMonitor();
    private final URI endpoint;
    private final DDRemoteDamHandshakeRequest hello;
    private final TokenProvider tokens;
    private final DamSecretProvider damSecrets;
    private final Supplier<BaseWebSocketClient> clients;
    private final Duration heartbeatTimeout;
    private final long retryDelayMillis;
    private final List<Registration<DDRemoteDamMessageListener>> messageListeners = new ArrayList<>();
    private final List<StateObservation> stateObservers = new ArrayList<>();
    private final ChannelJob delivery = new ChannelJob("Deliver Desktop messages", this::deliver);
    private DDRemoteDamChannelStatus status = new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null);
    private boolean running;
    private boolean closed;
    private boolean deliveryScheduled;
    private boolean recovering;

    @Nullable
    private String resumeSessionId;
    private Attempt current;

    @FunctionalInterface
    public interface TokenProvider {
        @Nullable
        String getAccessToken(@NotNull URI resource) throws DBException;
    }

    @FunctionalInterface
    interface DamSecretProvider {
        @NotNull
        DDRemoteDamSecret getDamSecret(@NotNull String clientDamId) throws DBException;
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
        this(endpoint, hello, tokens,
            clientDamId -> new DDRemoteDamSecret(DBDamSecretStore.getInstance().getOrCreate(clientDamId)), clients);
    }

    DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens,
        @NotNull DamSecretProvider damSecrets,
        @NotNull Supplier<BaseWebSocketClient> clients
    ) throws DBException {
        this(endpoint, hello, tokens, damSecrets, clients, HEARTBEAT_TIMEOUT, Duration.ofMillis(RETRY_MILLIS));
    }

    DBDamChannel(
        @NotNull URI endpoint,
        @NotNull DDRemoteDamHandshakeRequest hello,
        @NotNull TokenProvider tokens,
        @NotNull DamSecretProvider damSecrets,
        @NotNull Supplier<BaseWebSocketClient> clients,
        @NotNull Duration heartbeatTimeout,
        @NotNull Duration retryDelay
    ) throws DBException {
        DDEndpoints.requireSecureWebSocketTransport(endpoint);
        this.endpoint = endpoint;
        this.hello = hello;
        this.tokens = tokens;
        this.damSecrets = damSecrets;
        this.clients = clients;
        this.heartbeatTimeout = heartbeatTimeout;
        this.retryDelayMillis = retryDelay.toMillis();
        if (DDRemoteDamProtocol.encodeHandshakeRequest(hello).getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
            throw new DBException("Desktop hello exceeds the message size limit");
        }
    }

    public void start() {
        synchronized (lock) {
            if (closed || running) {
                return;
            }
            monitor.clearRegistrationRejection();
            running = true;
            recovering = false;
            scheduleAttempt(0);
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
        return hello.clientDamId();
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
        return send(message, null);
    }

    @NotNull
    public DDRemoteDamRpcTransport rpcTransport(@NotNull String topic, @Nullable Executor requestExecutor) {
        return DDRemoteDamRpcTransport.forChannel(this, topic, requestExecutor, this::send);
    }

    @NotNull
    private CompletionStage<Void> send(
        @NotNull Function<UUID, DDRemoteDamMessage> header,
        @NotNull InputStream input,
        @NotNull CompletionStage<Void> callDone
    ) {
        Attempt attempt;
        synchronized (lock) {
            attempt = current;
            if (attempt == null || attempt.session == null) {
                return failed("Desktop message channel is not connected");
            }
        }
        var completed = callDone.toCompletableFuture();
        var result = new CompletableFuture<Void>();
        var job = new ChannelJob("Send Desktop RPC stream", () -> {
            try {
                if (completed.isDone()) {
                    throw new IOException("The Remote Dam call has already completed");
                }
                sendStream(attempt, header, input);
                result.complete(null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result.completeExceptionally(e);
            } catch (IOException | RuntimeException e) {
                result.completeExceptionally(e);
            } catch (ExecutionException e) {
                result.completeExceptionally(Objects.requireNonNullElse(e.getCause(), e));
            }
        });
        completed.whenComplete((ignored, failure) -> job.interruptRunner());
        job.schedule();
        return result;
    }

    private void sendStream(
        @NotNull Attempt attempt,
        @NotNull Function<UUID, DDRemoteDamMessage> header,
        @NotNull InputStream input
    ) throws IOException, InterruptedException, ExecutionException {
        UUID transferId = UUID.randomUUID();
        var start = new Start(transferId, null);
        try (var stream = attempt.streams.open(start)) {
            var outgoing = new OutgoingStream(attempt, transferId, stream);
            var sent = send(header.apply(transferId), attempt).toCompletableFuture();
            try {
                sent.get();
                sendStreamControl(attempt, start).toCompletableFuture().get();
                byte[] bytes = new byte[DDRemoteDamStreamProtocol.MAX_CHUNK_BYTES];
                while (true) {
                    int writable = outgoing.whenWritable().toCompletableFuture().get();
                    int count = input.read(bytes, 0, Math.min(writable, bytes.length));
                    if (count < 0) {
                        outgoing.end().toCompletableFuture().get();
                        return;
                    }
                    if (count == 0) {
                        throw new IOException("No data read from the Remote Dam input stream");
                    }
                    outgoing.send(ByteBuffer.wrap(bytes, 0, count)).toCompletableFuture().get();
                }
            } finally {
                if (!sent.isCompletedExceptionally()) {
                    outgoing.cancel();
                }
            }
        }
    }

    @NotNull
    private CompletionStage<Void> send(@NotNull DDRemoteDamMessage message, @Nullable Attempt source) {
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
    private String enqueueOutgoing(@NotNull Outgoing outgoing, @Nullable Attempt source) {
        synchronized (lock) {
            Attempt attempt = current;
            if (attempt == null || attempt.session == null) {
                return "Desktop message channel is not connected";
            }
            if (source != null && source != attempt) {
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
    CompletableFuture<IncomingStream> expectStream(@NotNull UUID transferId) {
        Attempt attempt;
        var expected = new CompletableFuture<IncomingStream>();
        synchronized (lock) {
            attempt = current;
            if (attempt == null || attempt.session == null) {
                return failed("Desktop message channel is not connected");
            }
            if (attempt.expectedStreams.containsKey(transferId)) {
                return failed("Desktop stream transfer is already expected");
            }
            if (attempt.expectedStreams.size() >= MAX_PENDING_MESSAGES) {
                return failed("Too many expected Desktop stream transfers");
            }
            attempt.expectedStreams.put(transferId, expected);
        }
        expected.whenComplete((stream, failure) -> {
            synchronized (lock) {
                attempt.expectedStreams.remove(transferId, expected);
            }
        });
        return expected;
    }

    @NotNull
    public InputStream registerIncomingStream(@NotNull UUID transferId) {
        var expected = expectStream(transferId);
        if (expected.isCompletedExceptionally()) {
            expected.join();
        }
        expected.orTimeout(MessagingRequestReplyOptions.DEFAULT.timeout().toNanos(), TimeUnit.NANOSECONDS);
        return new InputStream() {
            @Override
            public int read() throws IOException {
                byte[] single = new byte[1];
                return read(single, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(single[0]);
            }

            @Override
            public int read(@NotNull byte[] bytes, int offset, int length) throws IOException {
                var target = ByteBuffer.wrap(bytes, offset, length);
                if (length == 0) {
                    return 0;
                }
                try {
                    var stream = expected.get();
                    int count;
                    while ((count = stream.read(target)) == 0) {
                        stream.whenReadable().toCompletableFuture().get();
                    }
                    return count;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    close();
                    throw new InterruptedIOException("Interrupted while reading a Remote Dam response stream");
                } catch (ExecutionException e) {
                    throw new IOException("Could not read a Remote Dam response stream", e.getCause());
                } catch (CancellationException e) {
                    throw new IOException("The Remote Dam response stream was closed", e);
                }
            }

            @Override
            public void close() {
                if (!expected.cancel(false)) {
                    expected.thenAccept(IncomingStream::cancel);
                }
            }
        };
    }

    @NotNull
    CompletionStage<OutgoingStream> openStream(@NotNull Start start) {
        Attempt attempt;
        synchronized (lock) {
            attempt = current;
            if (attempt == null || attempt.session == null) {
                return failed("Desktop message channel is not connected");
            }
        }
        DDRemoteDamStreams.Outgoing stream;
        try {
            stream = attempt.streams.open(start);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return CompletableFuture.failedFuture(e);
        }
        return sendStreamControl(attempt, start).whenComplete((ignored, failure) -> {
            if (failure != null) {
                stream.close();
            }
        }).thenApply(ignored -> new OutgoingStream(attempt, start.transferId(), stream));
    }

    @NotNull
    private CompletionStage<Void> sendStreamControl(@NotNull Attempt attempt, @NotNull Control control) {
        return sendStreamFrame(attempt, encodeStreamControl(control));
    }

    @NotNull
    private CompletionStage<Void> sendStreamFrame(@NotNull Attempt attempt, @NotNull Frame frame) {
        var outgoing = new Outgoing(frame);
        String rejection = enqueueOutgoing(outgoing, attempt);
        if (rejection != null) {
            finish(attempt, true);
            return failed(rejection);
        }
        return outgoing.result;
    }

    @NotNull
    private static TextFrame encodeStreamControl(@NotNull Control control) {
        return new TextFrame(DDRemoteDamProtocol.encode(DDRemoteDamStreamProtocol.encodeControl(control)));
    }

    @NotNull
    private static <T> CompletableFuture<T> failed(@NotNull String message) {
        return CompletableFuture.failedFuture(new DBException(message));
    }

    @Override
    @NotNull
    public DDRemoteDamSubscription subscribe(@NotNull String topic, @NotNull DDRemoteDamMessageListener listener) {
        return registerMessageListener(Objects.requireNonNull(topic), listener);
    }

    @Override
    @NotNull
    public DDRemoteDamSubscription subscribeDirect(@NotNull DDRemoteDamMessageListener listener) {
        return registerMessageListener(null, listener);
    }

    @NotNull
    private DDRemoteDamSubscription registerMessageListener(@Nullable String topic, @NotNull DDRemoteDamMessageListener listener) {
        synchronized (lock) {
            var registration = new Registration<>(topic, listener, messageListeners);
            if (!closed) {
                messageListeners.add(registration);
            }
            return registration;
        }
    }

    private void scheduleAttempt(long delay) {
        Attempt attempt = new Attempt(resumeSessionId);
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
                registration = encodeRegistration(attempt);
            } catch (DBException | RuntimeException e) {
                finish(attempt, false, DDConnectionMessages.dam_secret_failed, null, true);
                return;
            }
            if (registration.getBytes(StandardCharsets.UTF_8).length > MAX_MESSAGE_BYTES) {
                finish(attempt, false, DDConnectionMessages.invalid_message, null, true);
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
                    attempt.client = client;
                    attempt.outgoing.add(new Outgoing(new TextFrame(registration)));
                }
            }
            if (!accepted) {
                client.close();
                return;
            }
            WebSocket socket = client.connect(endpoint,
                Map.of(HttpConstants.HEADER_AUTHORIZATION, HttpConstants.BEARER_PREFIX + token), attempt.listener);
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
    private String encodeRegistration(@NotNull Attempt attempt) throws DBException {
        DDRemoteDamSecret damSecret = Objects.requireNonNull(damSecrets.getDamSecret(hello.clientDamId()));
        if (attempt.resumeSessionId == null) {
            return DDRemoteDamProtocol.encodeHandshakeRequest(hello, damSecret);
        }
        return DDRemoteDamProtocol.encodeReconnectRequest(new DDRemoteDamRegistrationRequest.Resume(
            attempt.resumeSessionId, damSecret));
    }

    private static boolean isAuthorizationFailure(@NotNull Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof WebSocketHandshakeException handshake) {
                int status = handshake.getResponse().statusCode();
                return status == 401 || status == 403;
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
            attempt.readyDeadline.schedule(READY_TIMEOUT_MILLIS);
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
                if (outgoing.frame instanceof PendingCredit pending) {
                    attempt.pendingCredits.remove(pending.transferId());
                }
                attempt.sending = outgoing;
                socket = attempt.socket;
            }
            int sentBytes;
            try {
                if (socket == null) {
                    throw new DBException("Desktop socket is unavailable");
                }
                Frame frame = outgoing.frame.toFrame();
                sentBytes = frame.bytes();
                frame.send(socket).get(SEND_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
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
                    finish(attempt, false, e.getMessage(), null, true);
                } catch (RuntimeException e) {
                    finish(attempt, true, DDConnectionMessages.invalid_message);
                }
            }
        }
    }

    private void deliverBinary(@NotNull Attempt attempt, @NotNull ByteBuffer payload) {
        boolean ready;
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            ready = attempt.session != null;
        }
        if (!ready) {
            finish(attempt, true, DDConnectionMessages.binary_message);
            return;
        }
        Credit acknowledgement = attempt.streams.receive(DDRemoteDamStreamProtocol.decodeChunk(payload));
        if (acknowledgement != null) {
            queueCredit(attempt, acknowledgement);
        }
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
            var response = DDRemoteDamProtocol.decodeHandshakeResponse(text);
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
                attempt.session = ready;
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
            DDRemoteDamMessage message = DDRemoteDamProtocol.decode(text);
            Control control = DDRemoteDamStreamProtocol.decodeControl(message);
            if (control != null) {
                receiveStreamControl(attempt, control);
                return;
            }
            traceRpc("received", message);
            List<Registration<DDRemoteDamMessageListener>> listeners;
            synchronized (lock) {
                if (current != attempt) {
                    return;
                }
                listeners = messageListeners.stream().filter(registration -> Objects.equals(message.topic(), registration.topic)).toList();
            }
            notifyListeners(listeners, listener -> {
                if (isCurrent(attempt)) {
                    listener.onMessage(session, message, reply -> send(reply, attempt));
                }
            });
        }
    }

    private void receiveStreamControl(@NotNull Attempt attempt, @NotNull Control control) {
        switch (control) {
            case Start start -> acceptStream(attempt, start);
            case Credit credit -> attempt.streams.receive(credit);
            case End end -> attempt.streams.receive(end);
            case Error error -> {
                rejectExpectedStream(attempt, error.transferId());
                attempt.streams.receive(error);
            }
            case Cancel cancel -> {
                rejectExpectedStream(attempt, cancel.transferId());
                attempt.streams.receive(cancel);
            }
        }
    }

    private void rejectExpectedStream(@NotNull Attempt attempt, @NotNull UUID transferId) {
        CompletableFuture<IncomingStream> expected;
        synchronized (lock) {
            expected = attempt.expectedStreams.remove(transferId);
        }
        if (expected != null) {
            expected.completeExceptionally(new IOException("Remote Dam response stream stopped before START"));
        }
    }

    private void acceptStream(@NotNull Attempt attempt, @NotNull Start start) {
        UUID transferId = start.transferId();
        CompletableFuture<IncomingStream> expected;
        synchronized (lock) {
            if (current != attempt) {
                return;
            }
            expected = attempt.expectedStreams.remove(transferId);
        }
        if (expected == null || expected.isDone()) {
            sendStreamControl(attempt, new Error(transferId));
            return;
        }
        DDRemoteDamStreams.Incoming stream;
        try {
            stream = attempt.streams.accept(start);
        } catch (IllegalArgumentException | IllegalStateException e) {
            expected.completeExceptionally(e);
            sendStreamControl(attempt, new Error(transferId));
            return;
        }
        var incoming = new IncomingStream(attempt, transferId, stream);
        sendStreamControl(attempt, stream.initialCredit()).whenComplete((ignored, failure) -> {
            if (failure != null) {
                stream.close();
                expected.completeExceptionally(failure);
            } else if (!expected.complete(incoming)) {
                incoming.cancel();
            }
        });
    }

    private void queueCredit(@NotNull Attempt attempt, @NotNull Credit credit) {
        boolean rejected;
        synchronized (lock) {
            if (current != attempt || attempt.session == null) {
                return;
            }
            PendingCredit pending = attempt.pendingCredits.get(credit.transferId());
            if (pending != null) {
                pending.merge(credit);
                return;
            }
            var update = new PendingCredit(credit);
            attempt.pendingCredits.put(credit.transferId(), update);
            rejected = !enqueueReady(attempt, new Outgoing(update));
            if (rejected) {
                attempt.pendingCredits.remove(credit.transferId());
            }
        }
        if (rejected) {
            finish(attempt, true);
        }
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
        finish(attempt, retry, failure, cause, false);
    }

    private void finish(
        @NotNull Attempt attempt, boolean retry, @NotNull String failure, @Nullable Throwable cause, boolean registrationRejected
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
            if (registrationRejected) {
                monitor.registrationRejected(failure);
                log.warn("DataDam desktop channel registration rejected: " + failure);
            } else {
                recordFailure(failure, cause);
            }
            detach(attempt, retry);
        }
        cleanup(attempt, false);
        notifyStateObservers();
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
        attempt.pendingCredits.clear();
        attempt.authenticationMessage = null;
        if (attempt.sending != null) {
            attempt.failed.add(attempt.sending);
            attempt.sending = null;
        }
        if (retry && running && !closed) {
            // Keep the first failure visible, but do not add events or log entries for background retries.
            recovering = true;
            scheduleAttempt(retryDelayMillis);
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
        attempt.streams.close();
        DBException failure = new DBException("Desktop Dam session closed");
        List<CompletableFuture<IncomingStream>> expected;
        synchronized (lock) {
            expected = List.copyOf(attempt.expectedStreams.values());
            attempt.expectedStreams.clear();
        }
        for (var expectation : expected) {
            expectation.completeExceptionally(failure);
        }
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
        @Nullable
        private final String resumeSessionId;
        private final AttemptListener listener = new AttemptListener(this);
        private final ChannelJob connect = new ChannelJob("Connect client Dam message channel", () -> connect(this));
        private final ChannelJob connectDeadline = new ChannelJob("Client Dam session deadline", () -> deadline(this, false));
        private final ChannelJob readyDeadline = new ChannelJob("Client Dam ready deadline", () -> deadline(this, true));
        private final ChannelJob idleCheck = new ChannelJob("Check client Dam heartbeat", () -> checkIdle(this));
        private final ChannelJob sender = new ChannelJob("Send Dam client messages", () -> sendPending(this));
        private final ChannelJob authentication = new ChannelJob("Renew client Dam authentication", () -> refreshAuthentication(this));
        private final DDRemoteDamStreams streams =
            new DDRemoteDamStreams(MAX_PENDING_MESSAGES, DDRemoteDamStreamProtocol.MAX_CHUNK_BYTES, MAX_STREAM_RECEIVE_BYTES);
        private final Map<UUID, CompletableFuture<IncomingStream>> expectedStreams = new HashMap<>();
        private final Map<UUID, PendingCredit> pendingCredits = new HashMap<>();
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
        private Outgoing sending;
        @Nullable
        private Outgoing authenticationMessage;
        private boolean senderScheduled;
        private boolean authenticationRefresh;
        private boolean authenticationRequested;
        private long lastActivityNanos;

        private Attempt(@Nullable String resumeSessionId) {
            this.resumeSessionId = resumeSessionId;
        }
    }

    private final class AttemptListener extends BaseWebSocketClient.Listener {
        private final Attempt attempt;
        private final StringBuilder text = new StringBuilder();
        private int bytes;
        private boolean highSurrogate;

        private AttemptListener(@NotNull Attempt attempt) {
            this.attempt = attempt;
            setMaxBinaryMessageSize(MAX_BINARY_MESSAGE_BYTES);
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
            if (statusCode == DDRemoteDamProtocol.RESUME_EXPIRED && restartAfterExpiredResume(attempt)) {
                return;
            }
            if (statusCode == DDRemoteDamProtocol.DAM_REGISTRATION_REJECTED) {
                finish(attempt, false, DDConnectionMessages.dam_registration_rejected, null, true);
                return;
            }
            String failure = NLS.bind(DDConnectionMessages.remote_closed, Integer.toString(statusCode));
            boolean incompatible = statusCode == DDRemoteDamProtocol.PROTOCOL_ERROR
                && getStatus().state() == DDRemoteDamChannelState.CONNECTING;
            if (incompatible || statusCode == DDRemoteDamProtocol.REGISTRATION_LIMIT_EXCEEDED
                || statusCode == DDRemoteDamProtocol.RESUME_REJECTED) {
                String safeReason = reason.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").strip();
                finish(attempt, false, safeReason.isBlank() ? failure : safeReason, null, true);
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
        private final T listener;
        private final List<Registration<T>> owner;
        private volatile boolean active = true;

        private Registration(@Nullable String topic, @NotNull T listener, @NotNull List<Registration<T>> owner) {
            this.topic = topic;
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

    final class IncomingStream {
        private final Attempt attempt;
        private final UUID transferId;
        private final DDRemoteDamStreams.Incoming stream;
        private boolean finished;

        private IncomingStream(@NotNull Attempt attempt, @NotNull UUID transferId, @NotNull DDRemoteDamStreams.Incoming stream) {
            this.attempt = attempt;
            this.transferId = transferId;
            this.stream = stream;
        }

        @NotNull
        CompletionStage<Void> whenReadable() {
            return stream.whenReadable();
        }

        int read(@NotNull ByteBuffer target) throws IOException {
            DDRemoteDamStreams.Read read;
            synchronized (this) {
                read = stream.read(target);
                if (read.bytesRead() < 0) {
                    finished = true;
                }
            }
            if (read.credit() != null) {
                queueCredit(attempt, read.credit());
            }
            return read.bytesRead();
        }

        @NotNull
        CompletionStage<Void> cancel() {
            synchronized (this) {
                if (finished) {
                    return CompletableFuture.completedFuture(null);
                }
                finished = true;
            }
            stream.close();
            return sendStreamControl(attempt, new Cancel(transferId));
        }
    }

    final class OutgoingStream {
        private final Attempt attempt;
        private final UUID transferId;
        private final DDRemoteDamStreams.Outgoing stream;
        private boolean finished;

        private OutgoingStream(@NotNull Attempt attempt, @NotNull UUID transferId, @NotNull DDRemoteDamStreams.Outgoing stream) {
            this.attempt = attempt;
            this.transferId = transferId;
            this.stream = stream;
        }

        @NotNull
        CompletionStage<Integer> whenWritable() {
            return stream.whenWritable();
        }

        @NotNull
        CompletionStage<Void> send(@NotNull ByteBuffer bytes) {
            ByteBuffer payload;
            synchronized (this) {
                if (finished) {
                    return failed("Desktop stream is not open");
                }
                var chunk = stream.chunk(bytes);
                payload = DDRemoteDamStreamProtocol.encodeChunk(chunk.transferId(), chunk.offset(), chunk.bytes());
            }
            return sendStreamFrame(attempt, new BinaryFrame(payload));
        }

        @NotNull
        CompletionStage<Void> end() {
            End end;
            synchronized (this) {
                if (finished) {
                    return failed("Desktop stream is not open");
                }
                finished = true;
                try {
                    end = stream.end();
                } catch (IllegalStateException e) {
                    finished = false;
                    return CompletableFuture.failedFuture(e);
                }
            }
            return sendStreamControl(attempt, end);
        }

        @NotNull
        CompletionStage<Void> cancel() {
            synchronized (this) {
                if (finished) {
                    return CompletableFuture.completedFuture(null);
                }
                finished = true;
            }
            stream.close();
            return sendStreamControl(attempt, new Cancel(transferId));
        }
    }

    private sealed interface OutboundFrame permits Frame, PendingCredit {
        @NotNull
        Frame toFrame();
    }

    private sealed interface Frame extends OutboundFrame permits TextFrame, BinaryFrame {
        int bytes();

        @NotNull
        CompletableFuture<WebSocket> send(@NotNull WebSocket socket);

        @Override
        @NotNull
        default Frame toFrame() {
            return this;
        }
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

    private static final class PendingCredit implements OutboundFrame {
        private Credit credit;

        private PendingCredit(@NotNull Credit credit) {
            this.credit = credit;
        }

        @NotNull
        private UUID transferId() {
            return credit.transferId();
        }

        private void merge(@NotNull Credit update) {
            credit = new Credit(transferId(), maxOffset(credit.limitOffset(), update.limitOffset()),
                maxOffset(credit.receivedOffset(), update.receivedOffset()));
        }

        @Override
        @NotNull
        public Frame toFrame() {
            return encodeStreamControl(credit);
        }

        @Nullable
        private static Long maxOffset(@Nullable Long first, @Nullable Long second) {
            if (first == null) {
                return second;
            }
            if (second == null) {
                return first;
            }
            return Math.max(first, second);
        }
    }

    private record Outgoing(@NotNull OutboundFrame frame, @NotNull CompletableFuture<Void> result) {
        private Outgoing(@NotNull OutboundFrame frame) {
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
