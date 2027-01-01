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
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeResponse;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamMessage;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamRegistrationRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSecret;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSessionInfo;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamGsonRpcCodec;
import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamRpcTransport;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelState;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelStatus;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamMessageListener;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamProtocol.Command;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreamRefs;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.eclipse.core.runtime.jobs.IJobChangeEvent;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobChangeAdapter;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.internal.DDConnectionMessages;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.junit.DBeaverUnitTest;
import org.jkiss.utils.BaseWebSocketClient;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Timeout(20)
public class DBDamChannelTest extends DBeaverUnitTest {
    private static final Duration RETRY_DELAY = Duration.ofMillis(10);
    private static final Duration MESSAGE_TIMEOUT = Duration.ofSeconds(1);
    private static final String CONNECT_JOB = "Connect client Dam message channel";
    private static final UUID ACCOUNT_ID = UUID.fromString("961f685b-84a7-488e-b649-25604ab160c0");
    private static final URI ENDPOINT = URI.create("wss://external.example/ws");
    private static final DDRemoteDamHandshakeRequest HELLO = new DDRemoteDamHandshakeRequest(
        "deployment", "app-instance", "workspace", "d29ya3NwYWNlOjAwMDEyMzQ1NjdhYg", "DBeaver",
        "1.0", "DBeaver: workstation", DDProtocolVersion.BASELINE);
    private static final DDRemoteDamMessage MESSAGE = message("topic", "value");
    private static final DDRemoteDamSecret DAM_SECRET = new DDRemoteDamSecret("A".repeat(42) + "E");
    private static final DBDamChannel.RegistrationProvider REGISTRATION =
        (hello, token, registerNew) -> new DDRemoteDamRegistrationRequest.Hello(hello, DAM_SECRET);

    @Test
    void retriesEveryFiveSecondsWithoutRepeatingFailureEventsAndResetsAfterRecovery() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        var retries = new LinkedBlockingQueue<IJobChangeEvent>();
        var jobs = new JobChangeAdapter() {
            @Override
            public void scheduled(@NotNull IJobChangeEvent event) {
                if (event.getJob().getName().equals(CONNECT_JOB) && event.getDelay() > 0) {
                    retries.add(event);
                }
            }
        };
        Job.getJobManager().addJobChangeListener(jobs);
        try (var channel = new DBDamChannel(ENDPOINT, HELLO, resource -> "token", REGISTRATION, clients)) {
            channel.observeState(events);
            channel.start();
            var first = clients.next();
            first.handshake.completeExceptionally(new IOException("Offline"));
            Mockito.verify(first.client, Mockito.timeout(1_000)).close();
            var initialEvents = channel.getMonitor().getEvents();
            Assertions.assertEquals(1, initialEvents.stream().filter(event -> event.type() == DDConnectionMonitor.EventType.ERROR).count());
            for (int i = 0; i < 2; i++) {
                var retry = take(retries);
                Assertions.assertEquals(5_000, retry.getDelay());
                retry.getJob().wakeUp();
                var failed = clients.next();
                failed.handshake.completeExceptionally(new IOException("Still offline"));
                Mockito.verify(failed.client, Mockito.timeout(1_000)).close();
                Assertions.assertEquals(initialEvents, channel.getMonitor().getEvents());
                Assertions.assertNotNull(channel.getMonitor().snapshot().error());
            }
            take(retries).getJob().wakeUp();
            var recovered = ready(clients, events, "recovered");
            Assertions.assertNull(channel.getMonitor().snapshot().error());
            Assertions.assertEquals(DDConnectionMonitor.EventType.CONNECTED, channel.getMonitor().getEvents().getLast().type());
            recovered.listener.onClose(recovered.socket, 1008, "Disconnected again");
            Assertions.assertEquals(2, channel.getMonitor().getEvents().stream()
                .filter(event -> event.type() == DDConnectionMonitor.EventType.ERROR).count());
        } finally {
            Job.getJobManager().removeJobChangeListener(jobs);
        }
    }

    @Test
    void acceptsLegacyReadyAndNegotiatesStreamingAgainOnResume() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            final Peer legacy = legacyReady(clients, events);
            Assertions.assertFalse(channel.supportsStreaming());

            UUID id = UUID.randomUUID();
            channel.streams().open(id).close();
            channel.send(MESSAGE).toCompletableFuture().get(1, TimeUnit.SECONDS);
            Assertions.assertEquals(DDRemoteDamProtocol.encode(MESSAGE), legacy.nextSent().text());

            legacy.listener.onClose(legacy.socket, 1008, "Disconnected");
            Assertions.assertEquals("session", take(events.disconnected).damSessionId());
            Peer upgraded = resumed(clients, events, "session");
            Assertions.assertTrue(channel.supportsStreaming());
            channel.streams().open(id).close();
            Assertions.assertEquals(encodeStreamControl(Command.ABORT, id), upgraded.nextSent().text());
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {",\"wireVersion\":3", ",\"wireVersion\":null"})
    void stopsWithoutRetryingOnWireVersionMismatch(@Nullable String readyVersionField) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer peer = clients.next();
            peer.open();
            expectHello(peer.nextSent());
            if (readyVersionField == null) {
                peer.listener.onClose(
                    peer.socket, DDRemoteDamProtocol.PROTOCOL_VERSION_UNSUPPORTED, "Update DBeaver to connect to DataDam");
            } else {
                peer.text("""
                    {"type":"ready","payload":{"damSessionId":"session","accountId":"%s"%s}}
                    """.formatted(ACCOUNT_ID, readyVersionField));
            }

            Mockito.verify(peer.client, Mockito.timeout(1_000)).close();
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, channel.getStatus().state());
            Assertions.assertNotNull(channel.getMonitor().getRegistrationRejection());
            Assertions.assertNotNull(channel.getMonitor().getProtocolVersionRejection());
            Assertions.assertTrue(events.connected.isEmpty());
        }
    }

    @Test
    void heartbeatsKeepQuietConnectionAliveButSilentTransportFailureIsDetected() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = new DBDamChannel(ENDPOINT, HELLO, resource -> "token", REGISTRATION, clients,
            Duration.ofMillis(400), RETRY_DELAY)) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "desktop-session");
            for (int i = 0; i < 3; i++) {
                Assertions.assertNull(events.disconnected.poll(200, TimeUnit.MILLISECONDS));
                if (i % 2 == 0) {
                    peer.listener.onPing(peer.socket, ByteBuffer.allocate(0));
                } else {
                    peer.listener.onPong(peer.socket, ByteBuffer.allocate(0));
                }
            }
            Assertions.assertEquals("desktop-session", channel.getStatus().session().damSessionId());

            Assertions.assertEquals("desktop-session", take(events.disconnected).damSessionId());
            Mockito.verify(peer.socket, Mockito.never()).sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString());
            resumed(clients, events, "desktop-session");
        }
    }

    @Test
    void credentialRotationDuringHandshakeIsAppliedWhenTheConnectionBecomesReady() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        AtomicReference<String> token = new AtomicReference<>("initial-token");
        try (var channel = channel(clients, resource -> token.get())) {
            channel.observeState(events);
            channel.start();
            Peer peer = clients.next();
            token.set("renewed-token");
            channel.refreshAuthentication();
            peer.open();
            peer.nextSent();
            peer.ready("desktop-session");
            take(events.connected);

            Assertions.assertEquals("renewed-token", DDRemoteDamProtocol.decodeAuthenticationRequest(peer.nextSent().text));
            Assertions.assertTrue(events.disconnected.isEmpty());
            Assertions.assertEquals("desktop-session", channel.getStatus().session().damSessionId());
        }
    }

    @Test
    void rejectsReadyForADifferentSessionAfterResume() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            first.listener.onError(first.socket, new IOException("Connection lost"));
            take(events.disconnected);

            Peer peer = clients.next();
            peer.open();
            expectResume(peer.nextSent(), "first");
            peer.ready("different-session");
            Mockito.verify(peer.client, Mockito.timeout(1_000)).close();
            Assertions.assertFalse(channel.getStatus().isReady());
            Assertions.assertTrue(events.connected.isEmpty());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(peer.socket, Mockito.never()).sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString());
            clients.expectNoAttempt();
        }
    }

    @Test
    void credentialRotationDoesNotForceReconnectWithoutAuthenticationRefresh() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        AtomicReference<String> token = new AtomicReference<>("initial-token");
        try (var channel = channel(clients, resource -> token.get())) {
            channel.observeState(events);
            channel.start();
            Peer peer = clients.next();
            Assertions.assertEquals(HELLO.protocolVersion(), peer.headers.get(DDProtocolVersion.HTTP_HEADER));
            peer.open();
            expectHello(peer.nextSent());
            peer.text(DDRemoteDamProtocol.encodeHandshakeResponse(new DDRemoteDamHandshakeResponse(
                "session", DDRemoteDamSettings.EMPTY, false, ACCOUNT_ID)));
            DDRemoteDamSessionInfo session = take(events.connected);

            token.set("renewed-token");
            channel.refreshAuthentication();

            Assertions.assertSame(session, channel.getStatus().session());
            Assertions.assertTrue(peer.sent.isEmpty());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(peer.socket, Mockito.never()).sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString());
            Mockito.verify(peer.socket, Mockito.never()).abort();
        }
    }

    @Test
    void readyExposesAuthenticatedAccountId() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        UUID accountId = UUID.randomUUID();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer peer = clients.next();
            peer.open();
            peer.nextSent();
            peer.text(DDRemoteDamProtocol.encodeHandshakeResponse(new DDRemoteDamHandshakeResponse(
                "desktop-session", DDRemoteDamSettings.EMPTY, true, accountId)));

            Assertions.assertEquals(accountId, take(events.connected).accountId());
            Assertions.assertEquals(accountId, channel.getStatus().session().accountId());
        }
    }

    @Test
    void tokenRenewalAuthenticatesTheExistingConnectionWithoutAnotherHandshake() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        AtomicReference<String> token = new AtomicReference<>("initial-token");
        try (var channel = channel(clients, resource -> token.get())) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "desktop-session");
            DDRemoteDamSessionInfo session = channel.getStatus().session();
            token.set("renewed-token");

            channel.refreshAuthentication();

            Assertions.assertEquals("renewed-token", DDRemoteDamProtocol.decodeAuthenticationRequest(peer.nextSent().text));
            Assertions.assertSame(session, channel.getStatus().session());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Assertions.assertTrue(events.connected.isEmpty());
            Mockito.verify(peer.socket, Mockito.never()).sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString());
            Mockito.verify(peer.socket, Mockito.never()).abort();
        }
    }

    @Test
    void serverHeartbeatsKeepTheSameDesktopSessionWithoutApplicationTraffic() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "desktop-session");
            DDRemoteDamSessionInfo session = channel.getStatus().session();

            for (int i = 0; i < 3; i++) {
                peer.listener.onPing(peer.socket, ByteBuffer.wrap(new byte[] {(byte) i}));
                peer.listener.onPong(peer.socket, ByteBuffer.wrap(new byte[] {(byte) i}));
            }

            Assertions.assertTrue(peer.listener.isOpen());
            Assertions.assertSame(session, channel.getStatus().session());
            Assertions.assertTrue(events.connected.isEmpty());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(peer.socket, Mockito.never()).sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString());
            Mockito.verify(peer.socket, Mockito.never()).abort();
        }
    }

    @Test
    void stateSnapshotTracksReadinessPauseResumeAndTerminalClose() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<DDRemoteDamChannelStatus> states = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.observeState(states::add);
            Assertions.assertEquals(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null), take(states));
            Assertions.assertFalse(channel.getStatus().isReady());

            channel.start();
            Assertions.assertEquals(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.CONNECTING, null), take(states));
            Peer peer = clients.next();
            peer.open();
            peer.nextSent();
            Assertions.assertFalse(channel.getStatus().isReady());
            peer.ready("first");
            DDRemoteDamSessionInfo first = take(events.connected);
            Assertions.assertEquals(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.CONNECTED, first), take(states));
            Assertions.assertEquals(first, channel.getStatus().session());

            channel.pause();
            Assertions.assertEquals(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null), take(states));
            Assertions.assertFalse(channel.getStatus().isReady());
            Mockito.verify(peer.socket).sendClose(WebSocket.NORMAL_CLOSURE, "");
            channel.start();
            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTING, take(states).state());
            final Peer resumed = ready(clients, events, "resumed");
            Assertions.assertEquals("resumed", take(states).session().damSessionId());

            channel.close();
            Assertions.assertEquals(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.CLOSED, null), take(states));
            resumed.ready("late-ready");
            resumed.listener.onClose(resumed.socket, 1000, "late-close");
            channel.pause();
            channel.start();
            channel.close();
            Assertions.assertEquals(DDRemoteDamChannelState.CLOSED, channel.getStatus().state());
            Assertions.assertTrue(states.isEmpty());
            BlockingQueue<DDRemoteDamChannelStatus> late = new LinkedBlockingQueue<>();
            channel.observeState(late::add).close();
            Assertions.assertEquals(channel.getStatus(), take(late));
            Assertions.assertTrue(late.isEmpty());
        }
    }

    @Test
    void lateStateObserverReceivesCurrentSessionBeforeReconnectTransitions() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<DDRemoteDamChannelStatus> states = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            channel.observeState(states::add);
            Assertions.assertEquals(channel.getStatus(), take(states));

            first.listener.onClose(first.socket, 1008, "expired");

            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, take(states).state());
            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTING, take(states).state());
            Assertions.assertNull(channel.getMonitor().getRegistrationRejection());
            resumed(clients, events, "first");
            DDRemoteDamChannelStatus ready = take(states);
            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTED, ready.state());
            Assertions.assertEquals("first", ready.session().damSessionId());
            Assertions.assertEquals(ready, channel.getStatus());
            first.ready("stale");
            Assertions.assertTrue(states.isEmpty());
        }
    }

    @Test
    void blockedInitialReplayKeepsConcurrentTransitionsOrderedWithoutHoldingChannelLock() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        CountDownLatch entered = new CountDownLatch(1);
        CompletableFuture<Void> release = new CompletableFuture<>();
        BlockingQueue<DDRemoteDamChannelState> states = new LinkedBlockingQueue<>();
        AtomicInteger callbacks = new AtomicInteger();
        AtomicInteger concurrentCallbacks = new AtomicInteger();
        try (var channel = channel(clients, resource -> "token");
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            channel.observeState(events);
            var observing = executor.submit(() -> channel.observeState(status -> {
                concurrentCallbacks.accumulateAndGet(callbacks.incrementAndGet(), Math::max);
                if (status.state() == DDRemoteDamChannelState.DISCONNECTED && entered.getCount() != 0) {
                    entered.countDown();
                    release.join();
                }
                states.add(status.state());
                callbacks.decrementAndGet();
            }));
            try {
                Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
                channel.start();
                ready(clients, events, "racing");
                channel.pause();
                channel.close();
                Assertions.assertEquals(DDRemoteDamChannelState.CLOSED, channel.getStatus().state());
                Assertions.assertTrue(states.isEmpty());
            } finally {
                release.complete(null);
            }
            observing.get(3, TimeUnit.SECONDS).close();
            Assertions.assertEquals(List.of(
                DDRemoteDamChannelState.DISCONNECTED, DDRemoteDamChannelState.CONNECTING, DDRemoteDamChannelState.CONNECTED,
                DDRemoteDamChannelState.DISCONNECTED, DDRemoteDamChannelState.CLOSED
            ), new ArrayList<>(states));
            Assertions.assertEquals(1, concurrentCallbacks.get());
        } finally {
            release.complete(null);
        }
    }

    @Test
    void stateCancellationDropsQueuedTransitionsDuringAnActiveCallback() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        CountDownLatch entered = new CountDownLatch(1);
        CompletableFuture<Void> release = new CompletableFuture<>();
        CompletableFuture<Void> delivered = new CompletableFuture<>();
        BlockingQueue<DDRemoteDamChannelState> states = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            DDRemoteDamSubscription subscription = channel.observeState(status -> {
                if (status.isReady()) {
                    entered.countDown();
                    release.join();
                    states.add(status.state());
                    delivered.complete(null);
                } else {
                    states.add(status.state());
                }
            });
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, take(states));
            channel.start();
            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTING, take(states));
            ready(clients, events, "cancel");
            try {
                Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
                channel.pause();
                subscription.close();
                subscription.close();
                channel.close();
            } finally {
                release.complete(null);
            }
            delivered.get(3, TimeUnit.SECONDS);
            Assertions.assertEquals(List.of(DDRemoteDamChannelState.CONNECTED), new ArrayList<>(states));
        } finally {
            release.complete(null);
        }
    }

    @Test
    void stateObserversCanCloseReentrantlyAndFailuresDoNotSkipTerminalDelivery() throws Exception {
        Clients clients = new Clients();
        BlockingQueue<DDRemoteDamChannelState> states = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(status -> {
                states.add(status.state());
                if (status.state() == DDRemoteDamChannelState.DISCONNECTED) {
                    channel.close();
                    throw new IllegalStateException("Failed initial observer");
                }
            });

            Assertions.assertEquals(List.of(DDRemoteDamChannelState.DISCONNECTED, DDRemoteDamChannelState.CLOSED), new ArrayList<>(states));
            Assertions.assertEquals(DDRemoteDamChannelState.CLOSED, channel.getStatus().state());
        }
    }

    @Test
    void missingTokenReturnsStateToDisconnectedUntilExplicitRestart() throws Exception {
        Clients clients = new Clients();
        AtomicReference<String> token = new AtomicReference<>();
        BlockingQueue<DDRemoteDamChannelStatus> states = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> token.get())) {
            channel.observeState(states::add);
            take(states);
            channel.start();
            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTING, take(states).state());
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, take(states).state());
            Assertions.assertFalse(channel.getStatus().isReady());
            token.set("restored");
            channel.start();
            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTING, take(states).state());
            clients.next().open();
        }
    }

    @Test
    void failsRegistrationWithoutConnectingWhenSecureStorageIsUnavailable() throws Exception {
        Clients clients = new Clients();
        BlockingQueue<DDRemoteDamChannelState> states = new LinkedBlockingQueue<>();
        Thread caller = Thread.currentThread();
        AtomicReference<Thread> lookupThread = new AtomicReference<>();
        AtomicReference<String> lookupId = new AtomicReference<>();
        AtomicBoolean storageAvailable = new AtomicBoolean();
        try (var channel = new DBDamChannel(ENDPOINT, HELLO, resource -> "token", (hello, token, registerNew) -> {
            lookupThread.set(Thread.currentThread());
            lookupId.set(hello.clientDamId());
            if (!storageAvailable.get()) {
                throw new DBException(DAM_SECRET.value());
            }
            return new DDRemoteDamRegistrationRequest.Hello(hello, DAM_SECRET);
        }, clients, Duration.ofSeconds(90), RETRY_DELAY)) {
            channel.observeState(status -> states.add(status.state()));
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, take(states));

            channel.startAfterSignIn();

            Assertions.assertEquals(DDRemoteDamChannelState.CONNECTING, take(states));
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, take(states));
            Assertions.assertEquals(HELLO.clientDamId(), lookupId.get());
            Assertions.assertNotSame(caller, lookupThread.get());
            Assertions.assertEquals(DDConnectionMessages.dam_secret_failed, channel.getMonitor().getRegistrationRejection());
            Assertions.assertEquals(DDConnectionMessages.dam_secret_failed, channel.getMonitor().snapshot().error());
            clients.expectNoAttempt();

            storageAvailable.set(true);
            channel.start();
            Peer peer = clients.next();
            peer.open();
            expectHello(peer.nextSent());
        }
    }

    @Test
    void sendsHelloBeforeMessagesAndWaitsForReady() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channelWithMessageTimeout(clients)) {
            channel.observeState(events);
            fails(channel.send(MESSAGE));
            channel.start();
            channel.start();
            Peer peer = clients.next();
            peer.open();
            expectHello(peer.nextSent());
            Assertions.assertEquals(Map.of(
                "Authorization", "Bearer token",
                "Accept-Language", "zh-TW",
                DDProtocolVersion.HTTP_HEADER, HELLO.protocolVersion()), peer.headers);
            Assertions.assertEquals(ENDPOINT, peer.endpoint);
            Assertions.assertTrue(events.connected.isEmpty());
            fails(channel.send(MESSAGE));
            peer.ready("first");
            Assertions.assertEquals(new DDRemoteDamSessionInfo(
                "deployment", "app-instance", "first", DDRemoteDamSettings.EMPTY, ACCOUNT_ID), take(events.connected));
            Assertions.assertTrue(channel.getMonitor().getEvents().stream()
                .noneMatch(event -> event.type() == DDConnectionMonitor.EventType.NAME_CHANGED));
            channel.send(MESSAGE).toCompletableFuture().get(3, TimeUnit.SECONDS);
            Assertions.assertEquals(MESSAGE, DDRemoteDamProtocol.decode(peer.nextSent().text));
            Assertions.assertTrue(peer.sent.isEmpty(), "Registration must not issue follow-up naming requests");
            Assertions.assertTrue(clients.attempts.isEmpty());
            channel.pause();
            Assertions.assertEquals("first", take(events.disconnected).damSessionId());
            peer.listener.onClose(peer.socket, 1000, "late");
            peer.listener.onError(peer.socket, new IOException("late"));
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(peer.client).close();
            Mockito.verify(peer.socket, Mockito.atLeastOnce()).abort();
        }
    }

    @Test
    void reconnectReacquiresTokenAndPreservesIdentityAndSubscriptions() throws Exception {
        Clients clients = new Clients();
        AtomicInteger tokens = new AtomicInteger();
        Events events = new Events();
        BlockingQueue<DDRemoteDamSessionInfo> messages = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token-" + tokens.incrementAndGet())) {
            channel.observeState(events);
            channel.subscribe("topic", (session, message) -> messages.add(session));
            channel.start();
            Peer first = ready(clients, events, "first");
            first.listener.onClose(first.socket, 1008, "expired");
            Assertions.assertEquals("first", take(events.disconnected).damSessionId());
            Peer second = resumed(clients, events, "first");
            Assertions.assertEquals("Bearer token-2", second.headers.get("Authorization"));
            Assertions.assertEquals(HELLO.protocolVersion(), second.headers.get(DDProtocolVersion.HTTP_HEADER));
            second.text(DDRemoteDamProtocol.encode(MESSAGE));
            DDRemoteDamSessionInfo session = take(messages);
            Assertions.assertEquals("first", session.damSessionId());
            Assertions.assertEquals(HELLO.appDeploymentId(), session.appDeploymentId());
            Assertions.assertEquals(HELLO.appInstanceId(), session.appInstanceId());
            Assertions.assertEquals(2, tokens.get());
            Mockito.verify(first.client).close();
            Mockito.verify(first.socket, Mockito.never()).sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString());
        }
    }

    @Test
    void keepsDirectMessagesSeparateFromTopicSubscriptions() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        var directMessages = new LinkedBlockingQueue<DDRemoteDamMessage>();
        var topicMessages = new LinkedBlockingQueue<DDRemoteDamMessage>();
        var direct = new DDRemoteDamMessage(null, "test.direct", Map.of());
        try (var channel = channel(clients, resource -> "token");
             var directSubscription = channel.subscribeDirect((session, message) -> directMessages.add(message));
             var topicSubscription = channel.subscribe("topic", (session, message) -> topicMessages.add(message))) {
            channel.observeState(events);
            channel.start();
            var peer = ready(clients, events, "session");
            peer.text(DDRemoteDamProtocol.encode(direct));
            peer.text(DDRemoteDamProtocol.encode(MESSAGE));

            Assertions.assertEquals(direct, take(directMessages));
            Assertions.assertEquals(MESSAGE, take(topicMessages));
            Assertions.assertTrue(directMessages.isEmpty());
        }
    }

    @Test
    void routesLegacyRpcInBothDirectionsAndSwitchesToDirectRepliesOnResume() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token");
             var worker = Executors.newVirtualThreadPerTaskExecutor()) {
            channel.observeState(events);
            channel.start();
            Peer legacy = legacyReady(clients, events);
            try (var rpc = MessagingRpcEndpoint.open(topic -> DDRemoteDamRpcTransport.forChannel(channel, topic),
                new DDRemoteDamGsonRpcCodec(new Gson(), channel.streams()));
                 var handler = rpc.register("echo", Echo.class, value -> "desktop:" + value)) {
                var proxy = rpc.proxy("echo", Echo.class, Duration.ofSeconds(3));
                final var call = worker.submit(() -> proxy.echo("hello"));
                var request = DDRemoteDamProtocol.decode(legacy.nextSent().text());
                final String client = UUID.fromString((String) request.payload().get("replyTo")).toString();
                String server = UUID.randomUUID().toString();
                String prefix = "datadam.reply.v1.092c79e8f80e559e404bcf660c48f3522b67aba9ff1484b0367e1a4ddef7431d.";
                var reverse = new LinkedHashMap<>(request.payload());
                reverse.put("replyTo", server);
                legacy.text(DDRemoteDamProtocol.encode(new DDRemoteDamMessage("echo", request.type(), reverse)));
                var reply = DDRemoteDamProtocol.decode(legacy.nextSent().text());
                Assertions.assertEquals(prefix + server, reply.topic());
                Assertions.assertEquals(server, reply.payload().get("replyTo"));
                Assertions.assertEquals(request.payload().get("requestId"), reply.payload().get("requestId"));
                Assertions.assertEquals("desktop:hello", ((Map<?, ?>) reply.payload().get("data")).get("data"));

                legacy.text(DDRemoteDamProtocol.encode(new DDRemoteDamMessage(prefix + client, reply.type(), reply.payload())));
                var response = new LinkedHashMap<>(reply.payload());
                response.put("replyTo", client);
                legacy.text(DDRemoteDamProtocol.encode(new DDRemoteDamMessage("wrong." + client, reply.type(), response)));
                response.put("data", Map.of("protocol", "dbeaver.rpc.v2", "type", "RESPONSE", "data", "server"));
                legacy.text(DDRemoteDamProtocol.encode(new DDRemoteDamMessage(prefix + client, reply.type(), response)));
                Assertions.assertEquals("server", call.get(1, TimeUnit.SECONDS));

                legacy.listener.onClose(legacy.socket, 1008, "Disconnected");
                take(events.disconnected);
                Peer upgraded = resumed(clients, events, "session");
                final var next = worker.submit(() -> proxy.echo("again"));
                var direct = DDRemoteDamProtocol.decode(upgraded.nextSent().text());
                Assertions.assertFalse(direct.payload().containsKey("replyTo"));
                response.remove("replyTo");
                response.put("requestId", direct.payload().get("requestId"));
                upgraded.text(DDRemoteDamProtocol.encode(new DDRemoteDamMessage(null, direct.type(), response)));
                Assertions.assertEquals("server", next.get(1, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void repliesUseTheSourceSocketEvenWhenTheSessionCanBeResumed() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<DDRemoteDamMessageListener.ReplySender> senders = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.subscribe("topic", new DDRemoteDamMessageListener() {
                @Override
                public void onMessage(@NotNull DDRemoteDamSessionInfo session, @NotNull DDRemoteDamMessage message) {
                    Assertions.fail("Messages from the socket must carry a reply sender");
                }

                @Override
                public void onMessage(
                    @NotNull DDRemoteDamSessionInfo session,
                    @NotNull DDRemoteDamMessage message,
                    @NotNull DDRemoteDamMessageListener.ReplySender replySender
                ) {
                    senders.add(replySender);
                }
            });
            channel.start();
            Peer first = ready(clients, events, "first");
            first.text(DDRemoteDamProtocol.encode(MESSAGE));
            var original = take(senders);
            original.send(MESSAGE).toCompletableFuture().get(3, TimeUnit.SECONDS);
            Assertions.assertEquals(MESSAGE, DDRemoteDamProtocol.decode(first.nextSent().text));

            first.listener.onClose(first.socket, 1008, "expired");
            Assertions.assertEquals("first", take(events.disconnected).damSessionId());
            Peer replacement = resumed(clients, events, "first");
            fails(original.send(message("topic", "late")));
            Assertions.assertTrue(replacement.sent.isEmpty());

            replacement.text(DDRemoteDamProtocol.encode(MESSAGE));
            take(senders).send(MESSAGE).toCompletableFuture().get(3, TimeUnit.SECONDS);
            Assertions.assertEquals(MESSAGE, DDRemoteDamProtocol.decode(replacement.nextSent().text));
        }
    }

    @Test
    void retransmitsResumeWithTheSameSessionIdWhenReadyIsLost() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            first.listener.onError(first.socket, new IOException("Connection lost"));
            take(events.disconnected);

            Peer lost = clients.next();
            lost.open();
            expectResume(lost.nextSent(), "first");
            lost.listener.onError(lost.socket, new IOException("Ready was not received"));

            resumed(clients, events, "first");
            Assertions.assertNull(channel.getMonitor().getRegistrationRejection());
        }
    }

    @Test
    void retriesResumeAfterATemporaryServerErrorAndStartsAgainAfterExpiration() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            first.listener.onError(first.socket, new IOException("Connection lost"));
            take(events.disconnected);

            Peer failed = clients.next();
            failed.open();
            expectResume(failed.nextSent(), "first");
            failed.listener.onClose(failed.socket, 1011, "Storage unavailable");

            Peer retry = clients.next();
            retry.open();
            expectResume(retry.nextSent(), "first");
            retry.listener.onClose(retry.socket, DDRemoteDamProtocol.RESUME_EXPIRED, "The Dam session has expired");

            ready(clients, events, "new-session");
        }
    }

    @Test
    void rejectedResumeStopsRetriesUntilTheUserStartsANewSession() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            first.listener.onError(first.socket, new IOException("Connection lost"));
            take(events.disconnected);

            Peer interrupted = clients.next();
            interrupted.holdSends = true;
            interrupted.open();
            Sent registration = interrupted.nextSent();
            expectResume(registration, "first");
            registration.result.completeExceptionally(new IOException("Send interrupted"));

            Peer retry = clients.next();
            retry.open();
            expectResume(retry.nextSent(), "first");

            String reason = "Could not resume the Dam session";
            retry.listener.onClose(retry.socket, DDRemoteDamProtocol.RESUME_REJECTED, reason);
            clients.expectNoAttempt();
            Assertions.assertEquals(reason, channel.getMonitor().getRegistrationRejection());

            channel.start();
            ready(clients, events, "new-session");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reportsDamRegistrationRejectionWithoutRetrying(boolean resume) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            if (resume) {
                Peer first = ready(clients, events, "first");
                first.listener.onError(first.socket, new IOException("Connection lost"));
                take(events.disconnected);
            }
            Peer rejected = clients.next();
            rejected.open();
            if (resume) {
                expectResume(rejected.nextSent(), "first");
            } else {
                expectHello(rejected.nextSent());
            }

            rejected.listener.onClose(rejected.socket, DDRemoteDamProtocol.DAM_REGISTRATION_REJECTED, DAM_SECRET.value());

            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, channel.getStatus().state());
            Assertions.assertEquals(DDConnectionMessages.dam_registration_rejected, channel.getMonitor().getRegistrationRejection());
            Assertions.assertEquals(DDConnectionMessages.dam_registration_rejected, channel.getMonitor().snapshot().error());
            clients.expectNoAttempt();
        }
    }

    @Test
    void registersOnceAfterInteractiveSignInRejectionAndResumesWithNewCredentials() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        var newHello = new DDRemoteDamHandshakeRequest(
            HELLO.appDeploymentId(), HELLO.appInstanceId(), HELLO.workspaceId(), "new-client",
            HELLO.product(), HELLO.version(), HELLO.suggestedName(), HELLO.protocolVersion());
        var newSecret = new DDRemoteDamSecret("B".repeat(42) + "E");
        var created = new AtomicInteger();
        DBDamChannel.RegistrationProvider provider = (hello, token, registerNew) -> {
            if (registerNew) {
                created.incrementAndGet();
            }
            return created.get() == 0 ? new DDRemoteDamRegistrationRequest.Hello(hello, DAM_SECRET)
                : new DDRemoteDamRegistrationRequest.Hello(newHello, newSecret);
        };
        try (var channel = new DBDamChannel(ENDPOINT, HELLO, resource -> "token", provider, clients,
            Duration.ofSeconds(90), RETRY_DELAY)) {
            channel.observeState(events);
            channel.startAfterSignIn();
            Peer first = clients.next();
            first.open();
            expectHello(first.nextSent());
            first.listener.onClose(first.socket, DDRemoteDamProtocol.DAM_REGISTRATION_REJECTED, "");
            Peer second = clients.next();
            second.open();
            Assertions.assertEquals(new DDRemoteDamRegistrationRequest.Hello(newHello, newSecret),
                DDRemoteDamProtocol.decodeRegistrationRequest(second.nextSent().text));
            second.ready("second");
            take(events.connected);
            Assertions.assertEquals("new-client", channel.getClientDamId());
            Assertions.assertNull(channel.getMonitor().getRegistrationRejection());
            second.listener.onError(second.socket, new IOException("Connection lost"));
            take(events.disconnected);
            Peer resume = clients.next();
            resume.open();
            Assertions.assertEquals(new DDRemoteDamRegistrationRequest.Resume("second", newSecret),
                DDRemoteDamProtocol.decodeRegistrationRequest(resume.nextSent().text));
            Assertions.assertEquals(1, created.get());
        }
    }

    @Test
    void repeatedRegistrationRejectionAfterSignInStopsAfterOneNewDam() throws Exception {
        Clients clients = new Clients();
        try (var channel = channel(clients, resource -> "token")) {
            channel.startAfterSignIn();
            for (int i = 0; i < 2; i++) {
                Peer peer = clients.next();
                peer.open();
                expectHello(peer.nextSent());
                peer.listener.onClose(peer.socket, DDRemoteDamProtocol.DAM_REGISTRATION_REJECTED, "");
            }
            clients.expectNoAttempt();
            Assertions.assertEquals(DDConnectionMessages.dam_registration_rejected, channel.getMonitor().getRegistrationRejection());
        }
    }

    @Test
    void pauseDuringHandshakeDisposesLateSocketAndResumeKeepsListeners() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = clients.next();
            channel.pause();
            channel.pause();
            first.open();
            first.ready("stale");
            Assertions.assertTrue(first.sent.isEmpty());
            Assertions.assertTrue(events.connected.isEmpty());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(first.client).close();
            Mockito.verify(first.socket, Mockito.atLeastOnce()).abort();
            channel.start();
            ready(clients, events, "resumed");
            channel.close();
            Assertions.assertEquals("resumed", take(events.disconnected).damSessionId());
            channel.close();
            channel.start();
            clients.expectNoAttempt();
            fails(channel.send(MESSAGE));
        }
    }

    @Test
    void lateTokenLookupCannotOpenASocketAfterPauseAndResume() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        AtomicInteger calls = new AtomicInteger();
        BlockingQueue<Job> lookups = new LinkedBlockingQueue<>();
        CompletableFuture<String> oldToken = new CompletableFuture<>();
        try (var channel = channel(clients, resource -> {
            if (calls.incrementAndGet() == 1) {
                lookups.add(Job.getJobManager().currentJob());
                return oldToken.join();
            }
            return "current-token";
        })) {
            channel.observeState(events);
            channel.start();
            final Job firstLookup = take(lookups);
            channel.pause();
            channel.start();
            Peer current = ready(clients, events, "current");
            Assertions.assertEquals("Bearer current-token", current.headers.get("Authorization"));

            oldToken.complete("old-token");
            Assertions.assertTrue(firstLookup.join(3_000, null));
            Assertions.assertTrue(clients.attempts.isEmpty());
            Assertions.assertEquals(2, calls.get());
            Mockito.verify(current.client, Mockito.never()).close();
        } finally {
            oldToken.complete("old-token");
        }
    }

    @Test
    void canceledConnectDeadlineCannotCloseAnAlreadyUpgradedSocket() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer peer = clients.next();
            AbstractJob deadline = Arrays.stream(Job.getJobManager().find(null))
                .filter(job -> job.getName().equals("Client Dam session deadline"))
                .map(AbstractJob.class::cast)
                .findFirst().orElseThrow();
            peer.open();
            peer.nextSent();

            deadline.runDirectly(monitor);
            peer.ready("ready");

            Assertions.assertEquals("ready", take(events.connected).damSessionId());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(peer.client, Mockito.never()).close();
        }
    }

    @Test
    void lateCallbacksAndSendCompletionCannotAffectReplacement() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            first.holdSends = true;
            CompletionStage<Void> pending = channel.send(MESSAGE);
            final Sent oldSend = first.nextSent();
            channel.pause();
            fails(pending);
            Assertions.assertEquals("first", take(events.disconnected).damSessionId());
            channel.start();
            final Peer second = ready(clients, events, "second");
            first.ready("late-ready");
            first.listener.onClose(first.socket, 1008, "late-close");
            first.listener.onError(first.socket, new IOException("late-error"));
            oldSend.result.complete(first.socket);
            channel.send(MESSAGE).toCompletableFuture().get(3, TimeUnit.SECONDS);
            Assertions.assertEquals(MESSAGE, DDRemoteDamProtocol.decode(second.nextSent().text));
            Assertions.assertTrue(events.connected.isEmpty());
            Assertions.assertTrue(events.disconnected.isEmpty());
            Mockito.verify(second.client, Mockito.never()).close();
        }
    }

    @Test
    void unavailableAuthorizationSuspendsUntilExplicitStart() throws Exception {
        Clients clients = new Clients();
        AtomicReference<String> token = new AtomicReference<>();
        BlockingQueue<Job> lookups = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> {
            lookups.add(Job.getJobManager().currentJob());
            return token.get();
        })) {
            channel.start();
            Assertions.assertTrue(take(lookups).join(3_000, null));
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, channel.getStatus().state());
            clients.expectNoAttempt();
            token.set("new-token");
            channel.start();
            Peer peer = clients.next();
            peer.open();
            Assertions.assertEquals("Bearer new-token", peer.headers.get("Authorization"));
        }
    }

    @Test
    void temporaryTokenLookupFailureRetries() throws Exception {
        Clients clients = new Clients();
        AtomicInteger calls = new AtomicInteger();
        try (var channel = channel(clients, resource -> {
            if (calls.incrementAndGet() == 1) {
                throw new DBException("Temporary token lookup failure");
            }
            return "token";
        })) {
            channel.start();
            clients.next().open();
            Assertions.assertEquals(2, calls.get());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void authorizationHandshakeFailureSuspendsUntilExplicitStart(int status) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        AtomicInteger tokens = new AtomicInteger();
        try (var channel = channel(clients, resource -> "token-" + tokens.incrementAndGet())) {
            channel.observeState(events);
            channel.start();
            Peer rejected = clients.next();
            HttpResponse<?> response = Mockito.mock(HttpResponse.class);
            Mockito.when(response.statusCode()).thenReturn(status);
            rejected.handshake.completeExceptionally(new WebSocketHandshakeException(response));
            Mockito.verify(rejected.client, Mockito.timeout(3_000)).close();
            clients.expectNoAttempt();
            Assertions.assertTrue(events.disconnected.isEmpty());
            channel.start();
            ready(clients, events, "authorized");
            Assertions.assertEquals(2, tokens.get());
        }
    }

    @Test
    void deletedUserStopsRetriesAndIgnoresLateClosure() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        var tokens = tokenProvider();
        try (var channel = channel(clients, tokens)) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            channel.pause();
            channel.start();
            final Peer current = ready(clients, events, "second");
            first.listener.onClose(first.socket, 1008, "User deleted");
            Mockito.verify(tokens, Mockito.never()).signOutDeletedUser(Mockito.any());
            Assertions.assertTrue(channel.getStatus().isReady());

            current.listener.onClose(current.socket, 1008, "User deleted");
            Mockito.verify(tokens).signOutDeletedUser(Mockito.any());
            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, channel.getStatus().state());
            clients.expectNoAttempt();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Dam deleted", "Authentication expired", "Heartbeat timed out"})
    void otherPolicyViolationsKeepRecovering(@NotNull String reason) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        var tokens = tokenProvider();
        try (var channel = channel(clients, tokens)) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "first");
            first.listener.onClose(first.socket, 1008, reason);
            resumed(clients, events, "first");
            Mockito.verify(tokens, Mockito.never()).signOutDeletedUser(Mockito.any());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void retriesUnauthorizedHandshakeOnlyOnceWithRenewedCredentials(boolean accepted) throws Exception {
        var tokens = tokenProvider();
        Mockito.when(tokens.refreshRejectedToken(ENDPOINT, "token")).thenReturn("renewed");
        Clients clients = new Clients();
        try (var channel = channel(clients, tokens)) {
            channel.start();
            clients.next().rejectUnauthorized();
            if (accepted) {
                Events events = new Events();
                channel.observeState(events);
                Peer retry = ready(clients, events, "renewed");
                Assertions.assertEquals("Bearer renewed", retry.headers.get("Authorization"));
            } else {
                Peer retry = clients.next();
                retry.rejectUnauthorized();
                Mockito.verify(retry.client, Mockito.timeout(3_000)).close();
                Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, channel.getStatus().state());
            }
            Mockito.verify(tokens).refreshRejectedToken(ENDPOINT, "token");
            Mockito.verify(tokens, Mockito.never()).refreshRejectedToken(ENDPOINT, "renewed");
        }
    }

    @Test
    void transientRefreshFailureResumesConnectionRecovery() throws Exception {
        var tokens = tokenProvider();
        Mockito.when(tokens.refreshRejectedToken(ENDPOINT, "token")).thenThrow(new DBException("Offline"));
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, tokens)) {
            channel.observeState(events);
            channel.start();
            clients.next().rejectUnauthorized();
            ready(clients, events, "recovered");
            Mockito.verify(tokens, Mockito.times(2)).getAccessToken(ENDPOINT);
        }
    }

    @Test
    void networkHandshakeFailureRetriesWithoutDisconnectEvent() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            clients.next().handshake.completeExceptionally(new IOException("Offline"));
            ready(clients, events, "reconnected");
            Assertions.assertTrue(events.disconnected.isEmpty());
        }
    }

    @Test
    void pauseCancelsDelayedRetryAndStartResumesImmediately() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = new DBDamChannel(ENDPOINT, HELLO, resource -> "token", REGISTRATION, clients)) {
            channel.observeState(events);
            channel.start();
            Peer failed = clients.next();
            failed.handshake.completeExceptionally(new IOException("Offline"));
            Mockito.verify(failed.client, Mockito.timeout(3_000)).close();
            Job retry = Arrays.stream(Job.getJobManager().find(null))
                .filter(job -> CONNECT_JOB.equals(job.getName()) && job.getState() == Job.SLEEPING)
                .findFirst().orElseThrow();
            channel.pause();
            Assertions.assertEquals(Job.NONE, retry.getState());
            Assertions.assertTrue(clients.attempts.isEmpty());
            channel.start();
            ready(clients, events, "resumed");
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {DDRemoteDamProtocol.REGISTRATION_LIMIT_EXCEEDED, DDRemoteDamProtocol.PROTOCOL_VERSION_UNSUPPORTED})
    void reportsRegistrationFailureWithoutRetryingAndAllowsAnExplicitRestart(int closeCode) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        String reason = closeCode == DDRemoteDamProtocol.PROTOCOL_VERSION_UNSUPPORTED
            ? "Update DBeaver to 26.3.2 or later to connect to DataDam"
            : "Your plan allows up to 5 registered Dams.";
        AtomicReference<String> observedReason = new AtomicReference<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.observeState(status -> observedReason.set(channel.getMonitor().getRegistrationRejection()));
            channel.startAfterSignIn();
            Peer peer = clients.next();
            peer.open();
            peer.nextSent();

            peer.listener.onClose(peer.socket, closeCode, reason);

            Assertions.assertEquals(DDRemoteDamChannelState.DISCONNECTED, channel.getStatus().state());
            Assertions.assertEquals(reason, observedReason.get());
            AtomicReference<String> lateReason = new AtomicReference<>();
            channel.observeState(status -> lateReason.set(channel.getMonitor().getRegistrationRejection())).close();
            Assertions.assertEquals(reason, lateReason.get());
            Assertions.assertEquals(reason, channel.getMonitor().snapshot().error());
            Assertions.assertEquals(closeCode == DDRemoteDamProtocol.PROTOCOL_VERSION_UNSUPPORTED ? reason : null,
                channel.getMonitor().getProtocolVersionRejection());
            Assertions.assertTrue(channel.getMonitor().getEvents().stream()
                .anyMatch(event -> event.isError() && reason.equals(event.details())));
            Assertions.assertTrue(events.connected.isEmpty());
            clients.expectNoAttempt();

            channel.start();
            Assertions.assertNull(observedReason.get());
            Assertions.assertNull(channel.getMonitor().getProtocolVersionRejection());
            ready(clients, events, "after-limit");
        }
    }

    @Test
    void readyDeadlineClosesHandshakeAndRetriesWithoutDisconnectEvent() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channelWithMessageTimeout(clients)) {
            channel.observeState(events);
            channel.start();
            Peer silent = clients.next();
            silent.open();
            silent.nextSent();
            Mockito.verify(silent.socket, Mockito.timeout(3_000).atLeastOnce()).abort();
            Assertions.assertTrue(events.connected.isEmpty());
            Assertions.assertTrue(events.disconnected.isEmpty());
            ready(clients, events, "after-timeout");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-json", "{}", "{\"type\":\"ready\",\"payload\":{\"wireVersion\":"
        + DDRemoteDamProtocol.WIRE_VERSION + "}}"})
    void malformedHandshakeRetriesWithoutReportingConnected(@NotNull String text) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = clients.next();
            first.open();
            first.nextSent();
            first.text(text);
            ready(clients, events, "valid");
            Assertions.assertTrue(events.disconnected.isEmpty());
        }
    }

    @Test
    void malformedBinaryAndTextMessagesTerminateReadySessions() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "binary");
            first.listener.onBinary(first.socket, ByteBuffer.wrap(new byte[] {1}), true);
            Assertions.assertEquals("binary", take(events.disconnected).damSessionId());
            Peer second = resumed(clients, events, "binary");
            second.text("{}");
            Assertions.assertEquals("binary", take(events.disconnected).damSessionId());
        }
    }

    @Test
    void servesAnRpcStreamArgumentOneChunkPerPull() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token");
             var worker = Executors.newVirtualThreadPerTaskExecutor()) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "upload");
            BlockingQueue<ByteBuffer> binary = new LinkedBlockingQueue<>();
            Mockito.when(peer.socket.sendBinary(ArgumentMatchers.any(), ArgumentMatchers.eq(true))).thenAnswer(invocation -> {
                binary.add(invocation.getArgument(0));
                return CompletableFuture.completedFuture(peer.socket);
            });

            try (var rpc = MessagingRpcEndpoint.open(topic -> DDRemoteDamRpcTransport.forChannel(channel, topic),
                new DDRemoteDamGsonRpcCodec(new Gson(), channel.streams()))) {
                var proxy = rpc.proxy("upload", Upload.class);
                var call = worker.submit(() -> proxy.push("example", new ByteArrayInputStream(new byte[] {1, 2, 3})));
                var request = DDRemoteDamProtocol.decode(peer.nextSent().text());
                var arguments = (List<?>) ((Map<?, ?>) request.payload().get("data")).get("data");
                UUID streamId = DDRemoteDamStreamRefs.parse(arguments.get(1));

                peer.text(encodeStreamControl(Command.PULL, streamId));
                Assertions.assertEquals(DDRemoteDamStreamProtocol.encodeChunk(streamId, new byte[] {1, 2, 3}), take(binary));
                peer.text(encodeStreamControl(Command.PULL, streamId));
                Assertions.assertEquals(encodeStreamControl(Command.END, streamId), peer.nextSent().text());

                peer.text(DDRemoteDamProtocol.encode(new DDRemoteDamMessage(null, request.type(), Map.of(
                    "requestId", request.payload().get("requestId"), "type", "RESPONSE",
                    "data", Map.of("protocol", "dbeaver.rpc.v2", "type", "RESPONSE", "data", "accepted")))));
                Assertions.assertEquals("accepted", call.get(1, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void readsAStreamFromFragmentedBinaryFramesAndRejectsAnOversizedOne() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token");
             var worker = Executors.newVirtualThreadPerTaskExecutor()) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "download");
            UUID streamId = UUID.randomUUID();
            var content = worker.submit(() -> {
                try (var input = channel.streams().open(streamId)) {
                    return input.readAllBytes();
                }
            });

            Assertions.assertEquals(encodeStreamControl(Command.PULL, streamId), peer.nextSent().text());
            var frame = DDRemoteDamStreamProtocol.encodeChunk(streamId, new byte[] {1, 2, 3});
            peer.listener.onBinary(peer.socket, frame.slice(0, 7), false);
            peer.listener.onBinary(peer.socket, frame.slice(7, frame.remaining() - 7), true);
            Assertions.assertEquals(encodeStreamControl(Command.PULL, streamId), peer.nextSent().text());
            peer.text(encodeStreamControl(Command.END, streamId));
            Assertions.assertArrayEquals(new byte[] {1, 2, 3}, content.get(1, TimeUnit.SECONDS));

            peer.listener.onBinary(peer.socket, ByteBuffer.allocate(DDRemoteDamStreamProtocol.MAX_FRAME_BYTES + 1), true);
            Assertions.assertEquals("download", take(events.disconnected).damSessionId());
        }
    }

    @Test
    void failsAPendingReadAndDropsPublishedStreamsAtDisconnect() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token");
             var worker = Executors.newVirtualThreadPerTaskExecutor()) {
            channel.observeState(events);
            channel.start();
            Peer first = ready(clients, events, "stream");
            var closed = new AtomicBoolean();
            UUID published = channel.streams().publish(new ByteArrayInputStream(new byte[] {1}) {
                @Override
                public void close() {
                    closed.set(true);
                }
            });
            var read = worker.submit(() -> channel.streams().open(UUID.randomUUID()).read());
            first.nextSent();

            first.listener.onClose(first.socket, 1008, "Interrupted");
            var failure = Assertions.assertThrows(ExecutionException.class, () -> read.get(1, TimeUnit.SECONDS));
            Assertions.assertInstanceOf(IOException.class, failure.getCause());
            Assertions.assertEquals("stream", take(events.disconnected).damSessionId());
            Assertions.assertTrue(closed.get());

            Peer second = resumed(clients, events, "stream");
            second.text(encodeStreamControl(Command.PULL, published));
            Assertions.assertEquals(encodeStreamControl(Command.ABORT, published), second.nextSent().text());
        }
    }

    @Test
    void limitsUtf8BytesAcrossFragmentsAndAllowsExactlyTheLimit() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<DDRemoteDamMessage> received = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.subscribe("topic", (info, message) -> received.add(message));
            channel.start();
            Peer peer = ready(clients, events, "bounded");
            int limit = 4 * 1024 * 1024;
            String empty = DDRemoteDamProtocol.encode(message("topic", ""));
            int remaining = limit - empty.getBytes(StandardCharsets.UTF_8).length;
            DDRemoteDamMessage maximum = message("topic", "é".repeat(remaining / 2) + "x".repeat(remaining % 2));
            String encoded = DDRemoteDamProtocol.encode(maximum);
            Assertions.assertEquals(limit, encoded.getBytes(StandardCharsets.UTF_8).length);
            int middle = encoded.length() / 2;
            peer.listener.onText(peer.socket, encoded.substring(0, middle), false);
            peer.listener.onText(peer.socket, encoded.substring(middle), true);
            Assertions.assertEquals(maximum, take(received));
            channel.send(maximum).toCompletableFuture().get(3, TimeUnit.SECONDS);
            fails(channel.send(message("topic", "x".repeat(limit))));
            peer.listener.onText(peer.socket, "é".repeat(limit / 4 + 1), false);
            peer.listener.onText(peer.socket, "é".repeat(limit / 4 + 1), false);
            Assertions.assertEquals("bounded", take(events.disconnected).damSessionId());
        }
    }

    @Test
    void acceptsSurrogatePairsSplitBetweenFragments() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<DDRemoteDamMessage> received = new LinkedBlockingQueue<>();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.subscribe("topic", (info, message) -> received.add(message));
            channel.start();
            Peer peer = ready(clients, events, "unicode");
            String beaver = "🦫";
            DDRemoteDamMessage message = message("topic", beaver);
            String encoded = DDRemoteDamProtocol.encode(message);
            int split = encoded.indexOf(beaver) + 1;
            Assertions.assertTrue(split > 0);
            peer.listener.onText(peer.socket, encoded.substring(0, split), false);
            peer.listener.onText(peer.socket, encoded.substring(split), true);
            Assertions.assertEquals(message, take(received));
        }
    }

    @Test
    void isolatesListenersRoutesTopicsAndHonorsUnsubscribe() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<DDRemoteDamMessage> received = new LinkedBlockingQueue<>();
        BlockingQueue<DDRemoteDamMessage> other = new LinkedBlockingQueue<>();
        Events removedSessions = new Events();
        AtomicReference<Thread> deliveryThread = new AtomicReference<>();
        AtomicInteger removed = new AtomicInteger();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(status -> {
                throw new IllegalStateException("Broken state observer");
            });
            channel.observeState(events);
            channel.observeState(removedSessions).close();
            channel.subscribe("topic", (info, message) -> {
                throw new IllegalStateException("Broken message listener");
            });
            channel.subscribe("topic", (info, message) -> {
                deliveryThread.set(Thread.currentThread());
                received.add(message);
            });
            channel.subscribe("other", (info, message) -> other.add(message));
            DDRemoteDamSubscription subscription = channel.subscribe("topic", (info, message) -> removed.incrementAndGet());
            subscription.close();
            subscription.close();
            channel.start();
            Peer peer = ready(clients, events, "listeners");
            peer.text(DDRemoteDamProtocol.encode(MESSAGE));
            DDRemoteDamMessage otherMessage = message("other", "second");
            peer.text(DDRemoteDamProtocol.encode(otherMessage));
            Assertions.assertEquals(MESSAGE, take(received));
            Assertions.assertEquals(otherMessage, take(other));
            Assertions.assertNotEquals(Thread.currentThread(), deliveryThread.get());
            Assertions.assertEquals(0, removed.get());
            Assertions.assertTrue(removedSessions.connected.isEmpty());
            Assertions.assertTrue(received.isEmpty());
            channel.pause();
            Assertions.assertEquals("listeners", take(events.disconnected).damSessionId());
        }
    }

    @Test
    void serializesHelloAndApplicationSendsAndFailsTheEntireQueueOnSendFailure() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer peer = clients.next();
            peer.holdSends = true;
            peer.open();
            final Sent hello = peer.nextSent();
            peer.ready("serialized");
            take(events.connected);
            final CompletionStage<Void> first = channel.send(MESSAGE);
            final CompletionStage<Void> second = channel.send(message("topic", "second"));
            Assertions.assertTrue(peer.sent.isEmpty());
            hello.result.complete(peer.socket);
            Sent sending = peer.nextSent();
            Assertions.assertEquals(MESSAGE, DDRemoteDamProtocol.decode(sending.text));
            Assertions.assertTrue(peer.sent.isEmpty());
            sending.result.completeExceptionally(new IOException("Send failed"));
            fails(first);
            fails(second);
            Assertions.assertEquals("serialized", take(events.disconnected).damSessionId());
            Peer replacement = resumed(clients, events, "serialized");
            Assertions.assertTrue(replacement.sent.isEmpty());
        }
    }

    @Test
    void outgoingQueueIsBoundedAndPauseFailsAllPendingSends() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "outgoing");
            peer.holdSends = true;
            List<CompletionStage<Void>> pending = new ArrayList<>();
            pending.add(channel.send(MESSAGE));
            final Sent sending = peer.nextSent();
            for (int i = 1; i < 64; i++) {
                pending.add(channel.send(MESSAGE));
            }
            fails(channel.send(MESSAGE));
            Assertions.assertTrue(peer.sent.isEmpty());
            channel.pause();
            for (CompletionStage<Void> result : pending) {
                fails(result);
            }
            sending.result.complete(peer.socket);
            Assertions.assertTrue(peer.sent.isEmpty());
        }
    }

    @Test
    void stalledSendHasADeadlineAndDoesNotRetainQueuedMessages() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        try (var channel = channelWithMessageTimeout(clients)) {
            channel.observeState(events);
            channel.start();
            Peer peer = ready(clients, events, "stalled-send");
            peer.holdSends = true;
            CompletionStage<Void> first = channel.send(MESSAGE);
            peer.nextSent();
            CompletionStage<Void> second = channel.send(MESSAGE);
            fails(first);
            fails(second);
            Assertions.assertEquals("stalled-send", take(events.disconnected).damSessionId());
            resumed(clients, events, "stalled-send");
        }
    }

    @Test
    void incomingQueueIsBoundedWhileAListenerIsBlocked() throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger deliveries = new AtomicInteger();
        try (var channel = channel(clients, resource -> "token")) {
            channel.observeState(events);
            channel.subscribe("topic", (info, message) -> {
                deliveries.incrementAndGet();
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            channel.start();
            Peer peer = ready(clients, events, "incoming");
            peer.text(DDRemoteDamProtocol.encode(MESSAGE));
            Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
            try {
                for (int i = 0; i < 65; i++) {
                    peer.text(DDRemoteDamProtocol.encode(MESSAGE));
                }
                Mockito.verify(peer.socket, Mockito.atLeastOnce()).abort();
            } finally {
                release.countDown();
            }
            Assertions.assertEquals("incoming", take(events.disconnected).damSessionId());
            Assertions.assertEquals(1, deliveries.get());
        } finally {
            release.countDown();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    void discardsStaleFramesAndSerializesMessagesWhenOldListenersIgnoreInterruption(boolean pause) throws Exception {
        Clients clients = new Clients();
        Events events = new Events();
        BlockingQueue<String> callbacks = new LinkedBlockingQueue<>();
        CountDownLatch messageEntered = new CountDownLatch(1);
        CompletableFuture<Void> releaseMessage = new CompletableFuture<>();
        AtomicBoolean callbackOnIoThread = new AtomicBoolean();
        try (var channel = channel(clients, resource -> "token");
             var io = Executors.newSingleThreadExecutor()) {
            Thread ioThread = io.submit(Thread::currentThread).get(3, TimeUnit.SECONDS);
            Consumer<String> record = event -> {
                if (Thread.currentThread() == ioThread) {
                    callbackOnIoThread.set(true);
                }
                callbacks.add(event);
            };
            channel.observeState(events);
            channel.subscribe("topic", (session, message) -> {
                if (messageEntered.getCount() != 0) {
                    messageEntered.countDown();
                    releaseMessage.join();
                }
                record.accept("message:" + session.damSessionId());
            });
            channel.start();
            Peer first = ready(clients, events, "first");
            try {
                io.submit(() -> {
                    first.text(DDRemoteDamProtocol.encode(MESSAGE));
                    first.text(DDRemoteDamProtocol.encode(message("topic", "stale")));
                }).get(3, TimeUnit.SECONDS);
                Assertions.assertTrue(messageEntered.await(3, TimeUnit.SECONDS));
                io.submit(() -> {
                    if (pause) {
                        channel.pause();
                        channel.start();
                    } else {
                        first.listener.onClose(first.socket, 1008, "transport failure");
                    }
                }).get(3, TimeUnit.SECONDS);
                Assertions.assertEquals("first", take(events.disconnected).damSessionId());

                Peer replacement = clients.next();
                io.submit(replacement::open).get(3, TimeUnit.SECONDS);
                String nextId = pause ? "second" : "first";
                Sent registration = replacement.nextSent();
                if (pause) {
                    expectHello(registration);
                } else {
                    expectResume(registration, nextId);
                }
                io.submit(() -> {
                    replacement.ready(nextId);
                    replacement.text(DDRemoteDamProtocol.encode(MESSAGE));
                }).get(3, TimeUnit.SECONDS);

                Assertions.assertNull(callbacks.poll(250, TimeUnit.MILLISECONDS));
                Assertions.assertFalse(channel.getStatus().isReady());
                releaseMessage.complete(null);
                Assertions.assertEquals("message:first", take(callbacks));
                Assertions.assertEquals(nextId, take(events.connected).damSessionId());
                Assertions.assertEquals("message:" + nextId, take(callbacks));
                Assertions.assertTrue(callbacks.isEmpty());
                Assertions.assertFalse(callbackOnIoThread.get());
                Assertions.assertEquals(nextId, channel.getStatus().session().damSessionId());
                Mockito.verify(replacement.client, Mockito.never()).close();
            } finally {
                releaseMessage.complete(null);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "ws://external.example/ws", "https://external.example/ws", "wss://user:password@external.example/ws",
        "wss://external.example/ws?token=secret", "wss://external.example/ws#fragment"
    })
    void rejectsUnsafeEndpointsBeforeCreatingClients(@NotNull String endpoint) {
        Clients clients = new Clients();
        Assertions.assertThrows(DBException.class, () -> new DBDamChannel(
            URI.create(endpoint), HELLO, resource -> "token", clients));
        Assertions.assertTrue(clients.attempts.isEmpty());
    }

    @NotNull
    private static DBDamChannel.TokenProvider tokenProvider() throws DBException {
        var tokens = Mockito.mock(DBDamChannel.TokenProvider.class);
        Mockito.when(tokens.getAccessToken(ENDPOINT)).thenReturn("token");
        return tokens;
    }

    @NotNull
    private static DBDamChannel channel(
        @NotNull Clients clients,
        @NotNull DBDamChannel.TokenProvider tokens
    ) throws DBException {
        return new DBDamChannel(ENDPOINT, HELLO, tokens, REGISTRATION, clients,
            Duration.ofSeconds(90), RETRY_DELAY);
    }

    @NotNull
    private static DBDamChannel channelWithMessageTimeout(@NotNull Clients clients) throws DBException {
        return new DBDamChannel(ENDPOINT, HELLO, resource -> "token", REGISTRATION, clients,
            () -> "zh-TW", Duration.ofSeconds(90), RETRY_DELAY, MESSAGE_TIMEOUT);
    }

    @NotNull
    private static DDRemoteDamMessage message(@NotNull String topic, @NotNull String value) {
        return new DDRemoteDamMessage(topic, "changed", Map.of("value", value));
    }

    @NotNull
    private static String encodeStreamControl(@NotNull Command command, @NotNull UUID streamId) {
        return DDRemoteDamProtocol.encode(DDRemoteDamStreamProtocol.encode(command, streamId));
    }

    @NotNull
    private static Peer legacyReady(@NotNull Clients clients, @NotNull Events events) throws Exception {
        Peer legacy = clients.next();
        legacy.open();
        expectHello(legacy.nextSent());
        legacy.text("""
            {"type":"ready","payload":{"damSessionId":"session","accountId":"%s"}}
            """.formatted(ACCOUNT_ID));
        Assertions.assertEquals(ACCOUNT_ID, take(events.connected).accountId());
        return legacy;
    }

    @NotNull
    private static Peer ready(@NotNull Clients clients, @NotNull Events events, @NotNull String damSessionId) throws Exception {
        Peer peer = clients.next();
        peer.open();
        expectHello(peer.nextSent());
        peer.ready(damSessionId);
        Assertions.assertEquals(damSessionId, take(events.connected).damSessionId());
        return peer;
    }

    @NotNull
    private static Peer resumed(@NotNull Clients clients, @NotNull Events events, @NotNull String damSessionId) throws Exception {
        Peer peer = clients.next();
        peer.open();
        expectResume(peer.nextSent(), damSessionId);
        peer.ready(damSessionId);
        Assertions.assertEquals(damSessionId, take(events.connected).damSessionId());
        return peer;
    }

    private static void expectResume(@NotNull Sent sent, @NotNull String damSessionId) {
        expectV2(sent);
        var request = Assertions.assertInstanceOf(DDRemoteDamRegistrationRequest.Resume.class,
            DDRemoteDamProtocol.decodeRegistrationRequest(sent.text));
        Assertions.assertEquals(damSessionId, request.damSessionId());
        Assertions.assertEquals(DAM_SECRET, request.damSecret());
    }

    private static void expectHello(@NotNull Sent sent) {
        expectV2(sent);
        var request = Assertions.assertInstanceOf(DDRemoteDamRegistrationRequest.Hello.class,
            DDRemoteDamProtocol.decodeRegistrationRequest(sent.text));
        Assertions.assertEquals(HELLO, request.request());
        Assertions.assertEquals(DAM_SECRET, request.damSecret());
    }

    private static void expectV2(@NotNull Sent sent) {
        var payload = JsonParser.parseString(sent.text).getAsJsonObject().getAsJsonObject("payload");
        Assertions.assertEquals(new JsonPrimitive(2), payload.get("wireVersion"));
    }

    private static void fails(@NotNull CompletionStage<Void> result) {
        ExecutionException failure = Assertions.assertThrows(ExecutionException.class,
            () -> result.toCompletableFuture().get(3, TimeUnit.SECONDS));
        Assertions.assertInstanceOf(DBException.class, failure.getCause());
    }

    @NotNull
    private static <T> T take(@NotNull BlockingQueue<T> queue) throws InterruptedException {
        T result = queue.poll(5, TimeUnit.SECONDS);
        Assertions.assertNotNull(result, "Timed out waiting for transport activity");
        return result;
    }

    private static final class Events implements Consumer<DDRemoteDamChannelStatus> {
        private final BlockingQueue<DDRemoteDamSessionInfo> connected = new LinkedBlockingQueue<>();
        private final BlockingQueue<DDRemoteDamSessionInfo> disconnected = new LinkedBlockingQueue<>();
        @Nullable
        private DDRemoteDamSessionInfo previous;

        @Override
        public void accept(@NotNull DDRemoteDamChannelStatus status) {
            if (previous != status.session()) {
                if (previous != null) {
                    disconnected.add(previous);
                }
                if (status.isReady()) {
                    connected.add(status.session());
                }
                previous = status.session();
            }
        }
    }

    private static final class Clients implements Supplier<BaseWebSocketClient> {
        private final BlockingQueue<Peer> attempts = new LinkedBlockingQueue<>();
        private final AtomicReference<BaseWebSocketClient> prepared = new AtomicReference<>(createClient());

        @Override
        @NotNull
        public BaseWebSocketClient get() {
            BaseWebSocketClient client = prepared.getAndSet(null);
            return client == null ? createClient() : client;
        }

        @NotNull
        private BaseWebSocketClient createClient() {
            BaseWebSocketClient client = Mockito.mock(BaseWebSocketClient.class);
            WebSocket socket = Mockito.mock(WebSocket.class);
            AtomicReference<Peer> pending = new AtomicReference<>();
            AtomicBoolean closed = new AtomicBoolean();
            try {
                Mockito.when(client.connect(ArgumentMatchers.any(), ArgumentMatchers.anyMap(), ArgumentMatchers.any()))
                    .thenAnswer(invocation -> {
                        if (closed.get()) {
                            throw new IOException("Client closed");
                        }
                        Peer peer = new Peer(client, socket,
                            invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
                        pending.set(peer);
                        attempts.add(peer);
                        if (closed.get()) {
                            peer.handshake.completeExceptionally(new IOException("Client closed"));
                        }
                        return peer.handshake.get();
                    });
            } catch (ExecutionException | InterruptedException e) {
                throw new AssertionError(e);
            }
            Mockito.doAnswer(invocation -> {
                closed.set(true);
                Peer peer = pending.get();
                if (peer != null) {
                    peer.handshake.completeExceptionally(new IOException("Client closed"));
                }
                return null;
            }).when(client).close();
            return client;
        }

        @NotNull
        private Peer next() throws InterruptedException {
            return take(attempts);
        }

        private void expectNoAttempt() throws InterruptedException {
            // Allow several retry intervals for the connection job to reach the mock client.
            Assertions.assertNull(attempts.poll(RETRY_DELAY.toMillis() * 10, TimeUnit.MILLISECONDS));
        }
    }

    private static final class Peer {
        private final BaseWebSocketClient client;
        private final URI endpoint;
        private final Map<String, String> headers;
        private final BaseWebSocketClient.Listener listener;
        private final WebSocket socket;
        private final CompletableFuture<WebSocket> handshake = new CompletableFuture<>();
        private final BlockingQueue<Sent> sent = new LinkedBlockingQueue<>();
        private volatile boolean holdSends;

        private Peer(
            @NotNull BaseWebSocketClient client,
            @NotNull WebSocket socket,
            @NotNull URI endpoint,
            @NotNull Map<String, String> headers,
            @NotNull BaseWebSocketClient.Listener listener
        ) {
            this.client = client;
            this.socket = socket;
            this.endpoint = endpoint;
            this.headers = Map.copyOf(headers);
            this.listener = listener;
            Mockito.when(socket.sendText(ArgumentMatchers.any(), ArgumentMatchers.eq(true))).thenAnswer(invocation -> {
                CompletableFuture<WebSocket> result = new CompletableFuture<>();
                if (!holdSends) {
                    result.complete(socket);
                }
                sent.add(new Sent(invocation.getArgument(0).toString(), result));
                return result;
            });
            Mockito.when(socket.sendClose(ArgumentMatchers.anyInt(), ArgumentMatchers.anyString()))
                .thenReturn(CompletableFuture.completedFuture(socket));
        }

        private void open() {
            listener.onOpen(socket);
            handshake.complete(socket);
        }

        private void rejectUnauthorized() {
            HttpResponse<?> response = Mockito.mock(HttpResponse.class);
            Mockito.when(response.statusCode()).thenReturn(401);
            handshake.completeExceptionally(new WebSocketHandshakeException(response));
        }

        private void ready(@NotNull String damSessionId) {
            text(DDRemoteDamProtocol.encodeHandshakeResponse(new DDRemoteDamHandshakeResponse(
                damSessionId, DDRemoteDamSettings.EMPTY, true, ACCOUNT_ID)));
        }

        private void text(@NotNull String text) {
            listener.onText(socket, text, true);
        }

        @NotNull
        private Sent nextSent() throws InterruptedException {
            return take(sent);
        }
    }

    public interface Echo {
        @NotNull
        String echo(@NotNull String value);
    }

    public interface Upload {
        @NotNull
        String push(@NotNull String name, @NotNull InputStream input);
    }

    private record Sent(@NotNull String text, @NotNull CompletableFuture<WebSocket> result) {
    }
}
