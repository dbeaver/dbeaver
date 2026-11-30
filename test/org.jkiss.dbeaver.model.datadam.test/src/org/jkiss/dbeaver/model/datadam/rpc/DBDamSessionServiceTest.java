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

import com.dbeaver.datadam.dam.remote.api.model.DDConnectedRemoteDam;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSessionInfo;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelState;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelStatus;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import com.google.gson.JsonObject;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyStore;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamAccessListener;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamDesktopLifecycle;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.transport.DBDamChannel;
import org.jkiss.dbeaver.model.datadam.transport.DDConnectionMonitor;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@Timeout(15)
class DBDamSessionServiceTest {
    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final DBDamChannel channel = Mockito.mock(DBDamChannel.class);
    private final DBDamTokenManager sessionTokens = Mockito.mock(DBDamTokenManager.class);
    private final DBDamRpcRegistrationRegistry registrations = Mockito.mock(DBDamRpcRegistrationRegistry.class);
    private final DBDamSessionService service = new DBDamSessionService(sessionTokens, channel, registrations);
    private final AtomicReference<DDRemoteDamChannelStatus> status = new AtomicReference<>(
        new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null));

    @BeforeEach
    void configureChannel() {
        Mockito.when(sessionTokens.getStatus()).thenReturn(DBDamTokenManager.Status.SIGNED_IN);
        Mockito.when(channel.getMonitor()).thenReturn(new DDConnectionMonitor());
        Mockito.when(channel.getStatus()).thenAnswer(invocation -> status.get());
        Mockito.doAnswer(invocation -> {
            setStatus(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null));
            return null;
        }).when(channel).pause();
    }

    @AfterEach
    void close() {
        service.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"first", "second"})
    void reusesDamInformationOnlyForTheCurrentConnectedSession(@NotNull String recoveredSessionId) {
        ready("first");
        var first = status.get().session();
        var dam = namedDam("Desktop");
        service.cacheDam(first, dam);
        Assertions.assertSame(dam, service.getCachedDam());
        Assertions.assertTrue(channel.getMonitor().getEvents().isEmpty());

        status.set(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null));
        Assertions.assertNull(service.getCachedDam());

        ready(recoveredSessionId);
        Assertions.assertNull(service.getCachedDam());
        var renamed = namedDam("Renamed desktop");
        service.cacheDam(status.get().session(), renamed);
        service.cacheDam(first, dam);
        Assertions.assertSame(renamed, service.getCachedDam(), "A late response must not overwrite the current session");
        service.cacheRenamedDam(first, dam);
        Assertions.assertTrue(channel.getMonitor().getEvents().isEmpty());
    }

    @Test
    void cachesRenamedDamAndIgnoresUnavailableResults() {
        ready("session");
        var session = status.get().session();
        service.cacheDam(session, namedDam("Desktop"));
        var renamed = namedDam("Renamed desktop");
        service.cacheRenamedDam(session, renamed);
        service.cacheRenamedDam(session, renamed);
        service.cacheDam(session, null);
        Assertions.assertSame(renamed, service.getCachedDam());
        Assertions.assertEquals(List.of("Renamed desktop"),
            channel.getMonitor().getEvents().stream()
                .filter(event -> event.type() == DDConnectionMonitor.EventType.NAME_CHANGED)
                .map(DDConnectionMonitor.Event::details).toList());
        service.close();
        Assertions.assertNull(service.getCachedDam());
    }

    @NotNull
    private static DDConnectedRemoteDam namedDam(@NotNull String name) {
        var now = OffsetDateTime.now();
        return new DDConnectedRemoteDam("dam", "deployment", "instance", "workspace", null, true, 1,
            List.of(new DDConnectedRemoteDam.Application("DBeaver Test", "1.0")), now, now, null, "client", List.of(), name);
    }

    @Test
    void waitsForRegistrationsBeforeReturningTheEndpoint() throws Exception {
        service.start();
        ready("session");
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Mockito.doAnswer(invocation -> {
            entered.countDown();
            Assertions.assertTrue(release.await(3, TimeUnit.SECONDS));
            return null;
        }).when(registrations).registerEndpoint(Mockito.any(), Mockito.any());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var opening = executor.submit(service::getRpc);
            try {
                Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
                Assertions.assertFalse(opening.isDone());
            } finally {
                release.countDown();
            }
            var endpoint = opening.get(3, TimeUnit.SECONDS);
            Assertions.assertSame(endpoint, service.getRpc());
            Mockito.verify(registrations).registerEndpoint(endpoint, DDRemoteDamSettings.EMPTY);
        }
    }

    @Test
    void failedRegistrationClosesTheEndpointAndRetriesOnTheNextCall() throws Exception {
        service.start();
        ready("session");
        var failed = new AtomicReference<MessagingRpcEndpoint>();
        Mockito.doAnswer(invocation -> {
            failed.set(invocation.getArgument(0));
            throw new DBException("Registration failed");
        }).doNothing().when(registrations).registerEndpoint(Mockito.any(), Mockito.any());

        Assertions.assertThrows(DBException.class, service::getRpc);
        Assertions.assertTrue(failed.get().isCloseComplete());
        Assertions.assertNotSame(failed.get(), service.getRpc());
        Mockito.verify(registrations, Mockito.times(2)).registerEndpoint(Mockito.any(), Mockito.any());
    }

    @Test
    void successfulRpcInitializationRetryClearsItsErrorWithoutReconnect() throws Exception {
        ready("session");
        var observer = new AtomicReference<Consumer<DDRemoteDamChannelStatus>>();
        Mockito.when(channel.observeState(Mockito.any())).thenAnswer(invocation -> {
            observer.set(invocation.getArgument(0));
            return (DDRemoteDamSubscription) () -> {};
        });
        Mockito.doThrow(new DBException("Registration failed")).doThrow(new DBException("Still unavailable")).doNothing()
            .when(registrations).registerEndpoint(Mockito.any(), Mockito.any());
        service.start();

        observer.get().accept(status.get());
        Assertions.assertNotNull(channel.getMonitor().snapshot().error());
        observer.get().accept(status.get());
        Assertions.assertEquals(1, channel.getMonitor().getEvents().stream()
            .filter(event -> event.type() == DDConnectionMonitor.EventType.ERROR).count());
        observer.get().accept(status.get());
        Assertions.assertNull(channel.getMonitor().snapshot().error());
        Assertions.assertTrue(channel.getMonitor().getEvents().stream()
            .anyMatch(event -> event.type() == DDConnectionMonitor.EventType.ERROR));
    }

    @Test
    void retriesInitialRegistrationFailureWhileTheChannelStaysReady() throws Exception {
        ready("session");
        var observer = new AtomicReference<Consumer<DDRemoteDamChannelStatus>>();
        Mockito.when(channel.observeState(Mockito.any())).thenAnswer(invocation -> {
            observer.set(invocation.getArgument(0));
            return (DDRemoteDamSubscription) () -> {};
        });
        var registered = new CountDownLatch(1);
        Mockito.doThrow(new DBException("Registration failed")).doAnswer(invocation -> {
            registered.countDown();
            return null;
        }).when(registrations).registerEndpoint(Mockito.any(), Mockito.any());

        service.start();
        observer.get().accept(status.get());

        Assertions.assertTrue(registered.await(3, TimeUnit.SECONDS));
        Assertions.assertFalse(service.getRpc().isClosed());
        Mockito.verify(registrations, Mockito.times(2)).registerEndpoint(Mockito.any(), Mockito.any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidatingDuringRegistrationDoesNotBlockAndRejectsTheLateEndpoint(boolean close) throws Exception {
        service.start();
        ready("session");
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var opened = new AtomicReference<MessagingRpcEndpoint>();
        Mockito.doAnswer(invocation -> {
            opened.set(invocation.getArgument(0));
            entered.countDown();
            Assertions.assertTrue(release.await(3, TimeUnit.SECONDS));
            return null;
        }).when(registrations).registerEndpoint(Mockito.any(), Mockito.any());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var opening = executor.submit(service::getRpc);
            try {
                Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
                if (close) {
                    service.close();
                } else {
                    service.setConnectionEnabled(false);
                }
                Assertions.assertTrue(opened.get().isClosed());
            } finally {
                release.countDown();
            }
            var error = Assertions.assertThrows(ExecutionException.class, () -> opening.get(3, TimeUnit.SECONDS));
            Assertions.assertInstanceOf(DBException.class, error.getCause());
        }
    }

    @Test
    void clientDamIdentityIsAvailableWithoutServerMetadata() {
        String clientDamId = DBDamSessionService.formatClientDamId("workspace", "HOST123");
        Mockito.when(channel.getClientDamId()).thenReturn(clientDamId);

        Assertions.assertNull(service.getCachedDam());
        Assertions.assertEquals(clientDamId, service.getClientDamId());

        ready("session");
        Assertions.assertNull(service.getCachedDam());
        Assertions.assertEquals(clientDamId, service.getClientDamId());

        status.set(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null));
        Assertions.assertEquals(clientDamId, service.getClientDamId());
    }

    @Test
    void formatsClientDamIdentity() {
        Assertions.assertEquals("d29ya3NwYWNlOkhPU1QxMjM",
            DBDamSessionService.formatClientDamId("workspace", "HOST123"));
    }

    @Test
    void clientDamIdentityChangesWithWorkspaceOrLocalHostId() {
        String clientDamId = DBDamSessionService.formatClientDamId("workspace", "HOST123");

        Assertions.assertNotEquals(clientDamId, DBDamSessionService.formatClientDamId("other-workspace", "HOST123"));
        Assertions.assertNotEquals(clientDamId, DBDamSessionService.formatClientDamId("workspace", "HOST456"));
    }

    @Test
    void clientDamIdentityUsesUtf8AndUnpaddedUrlSafeBase64() {
        Assertions.assertEquals("5bel5L2c5Yy68J-ZgjpIT1NUMTIz",
            DBDamSessionService.formatClientDamId("工作区🙂", "HOST123"));
    }

    @Test
    void startsTheChannelAndObservesStateOnce() {
        service.start();
        service.start();

        Mockito.verify(channel).start();
        Mockito.verify(channel).observeState(Mockito.any());
        Assertions.assertSame(channel, service.getChannel());
    }

    @Test
    void initialSignedOutStateIsSilentButSigningOutAfterLoginIsRecorded() throws DBException {
        var tokens = sessionTokens;
        var current = new AtomicReference<>(DBDamTokenManager.Status.SIGNED_OUT);
        Mockito.when(tokens.getStatus()).thenAnswer(invocation -> current.get());
        try (var lifecycle = lifecycle(tokens)) {
            lifecycle.start();
            var listener = tokenListener(tokens);
            listener.accessChanged();
            Assertions.assertTrue(channel.getMonitor().getEvents().isEmpty());

            current.set(DBDamTokenManager.Status.SIGNED_IN);
            listener.accessChanged();
            current.set(DBDamTokenManager.Status.SIGNED_OUT);
            listener.accessChanged();
            listener.accessChanged();
            Assertions.assertEquals(
                List.of(DDConnectionMonitor.EventType.SIGNED_IN, DDConnectionMonitor.EventType.SIGNED_OUT),
                channel.getMonitor().getEvents().stream().map(DDConnectionMonitor.Event::type).toList());
        }
    }

    @Test
    void recordsLoginIdentityWithoutDuplicatingTokenRefreshAndDetectsUserChanges() throws DBException {
        var tokens = sessionTokens;
        Mockito.when(tokens.getStatus()).thenReturn(DBDamTokenManager.Status.SIGNED_IN);
        var first = new JsonObject();
        first.addProperty("email", "user@example.com");
        var second = new JsonObject();
        second.addProperty("email", "other@example.com");
        Mockito.when(tokens.getUnverifiedTokenClaims()).thenReturn(first, first, second);
        try (var lifecycle = lifecycle(tokens)) {
            lifecycle.start();
            var listener = tokenListener(tokens);
            listener.accessChanged();
            listener.accessChanged();
            Assertions.assertEquals(1, channel.getMonitor().getEvents().size());
            Assertions.assertEquals("user@example.com", channel.getMonitor().getEvents().getFirst().details());

            listener.accessChanged();
            Assertions.assertEquals(2, channel.getMonitor().getEvents().size());
            Assertions.assertEquals("other@example.com", channel.getMonitor().getEvents().getLast().details());
        }
    }

    @NotNull
    private DBDamDesktopLifecycle lifecycle(@NotNull DBDamTokenManager tokens) {
        return new DBDamDesktopLifecycle(tokens,
            new DBDamKeyBundleService(Mockito.mock(DDKeyStore.class)), () -> service,
            URI.create("https://storage.example.invalid"));
    }

    @NotNull
    private static DBDamAccessListener tokenListener(@NotNull DBDamTokenManager tokens) {
        var listener = ArgumentCaptor.forClass(DBDamAccessListener.class);
        Mockito.verify(tokens).addAccessListener(listener.capture());
        return listener.getValue();
    }

    @Test
    void disablingConnectionPausesRpcAndCannotBeUndoneByAnAccessChange() throws DBException {
        var tokens = sessionTokens;
        Mockito.when(tokens.getStatus()).thenReturn(DBDamTokenManager.Status.SIGNED_IN);
        service.setConnectionEnabled(false);
        try (var lifecycle = lifecycle(tokens)) {
            lifecycle.start();
            var listener = tokenListener(tokens);
            listener.accessChanged();
            Mockito.verify(channel, Mockito.never()).start();

            service.setConnectionEnabled(true);
            Mockito.verify(channel).start();
            service.setConnectionEnabled(false);
            listener.accessChanged();
            Mockito.verify(channel, Mockito.times(1)).start();
            Mockito.verify(channel, Mockito.atLeastOnce()).pause();
        }
    }

    @ParameterizedTest
    @EnumSource(value = DBDamTokenManager.Status.class, names = {"SIGNED_OUT", "INVALID_TOKEN"})
    void doesNotStartLoginOrTransportWhenAuthorizationIsUnavailable(@NotNull DBDamTokenManager.Status status) throws DBException {
        var tokens = sessionTokens;
        Mockito.when(tokens.getStatus()).thenReturn(status);
        try (var lifecycle = lifecycle(tokens)) {
            lifecycle.start();
            tokenListener(tokens).accessChanged();
            Mockito.verify(channel, Mockito.never()).start();
            Assertions.assertThrows(DBException.class, service::getRpc);
        }
    }

    @Test
    void pausesOnLogoutAndCanResumeAfterANewLogin() throws DBException {
        var tokens = sessionTokens;
        var current = new AtomicReference<>(DBDamTokenManager.Status.SIGNED_IN);
        Mockito.when(tokens.getStatus()).thenAnswer(invocation -> current.get());
        try (var lifecycle = lifecycle(tokens)) {
            lifecycle.start();
            var listener = tokenListener(tokens);
            listener.accessChanging();
            current.set(DBDamTokenManager.Status.SIGNED_OUT);
            listener.accessChanged();
            current.set(DBDamTokenManager.Status.SIGNED_IN);
            listener.accessChanged();

            Mockito.verify(channel, Mockito.times(2)).start();
            Assertions.assertEquals(
                List.of(DDConnectionMonitor.EventType.SIGNED_OUT, DDConnectionMonitor.EventType.SIGNED_IN),
                channel.getMonitor().getEvents().stream().map(DDConnectionMonitor.Event::type).toList());
        }
    }

    @Test
    void pausesAndResumesTheChannel() {
        service.start();
        Mockito.verify(channel).start();

        service.setConnectionEnabled(false);
        Mockito.verify(channel).pause();
        service.setConnectionEnabled(true);

        Mockito.verify(channel, Mockito.times(2)).start();
    }

    @Test
    void shutdownDetachesTheObservationAndCannotBeReversed() {
        DDRemoteDamSubscription observation = Mockito.mock(DDRemoteDamSubscription.class);
        Mockito.when(channel.observeState(Mockito.any())).thenReturn(observation);
        service.start();

        service.close();
        service.close();
        service.start();

        Mockito.verify(channel).close();
        Mockito.verify(channel).start();
        Mockito.verify(observation).close();
        Mockito.verify(channel).observeState(Mockito.any());
    }

    @Test
    void opensOneLazyRpcEndpointOnlyAfterReadyWithoutStartingLogin() throws Exception {
        Assertions.assertThrows(DBException.class, service::getRpc);
        service.start();
        Assertions.assertThrows(DBException.class, service::getRpc);

        ready("first");

        MessagingRpcEndpoint endpoint = service.getRpc();
        Assertions.assertSame(endpoint, service.getRpc());
        Mockito.verify(channel, Mockito.never()).subscribe(Mockito.anyString(), Mockito.any());
        Mockito.verify(channel).observeState(Mockito.any());
        Mockito.verify(registrations).registerEndpoint(endpoint, DDRemoteDamSettings.EMPTY);
    }

    @Test
    void pauseClosesRpcBeforePausingAndRequiresFreshEndpoints() throws Exception {
        service.start();
        ready("first");
        MessagingRpcEndpoint endpoint = service.getRpc();
        Mockito.doAnswer(invocation -> {
            Assertions.assertTrue(endpoint.isCloseComplete());
            Assertions.assertThrows(DBException.class, service::getRpc);
            setStatus(new DDRemoteDamChannelStatus(DDRemoteDamChannelState.DISCONNECTED, null));
            return null;
        }).when(channel).pause();

        service.setConnectionEnabled(false);
        Assertions.assertThrows(DBException.class, service::getRpc);
        service.setConnectionEnabled(true);
        ready("second");

        Assertions.assertNotSame(endpoint, service.getRpc());
    }

    @Test
    void shutdownClosesRpcBeforeThePhysicalChannel() throws Exception {
        service.start();
        ready("first");
        MessagingRpcEndpoint endpoint = service.getRpc();
        Mockito.doAnswer(invocation -> {
            Assertions.assertTrue(endpoint.isCloseComplete());
            return null;
        }).when(channel).close();

        service.close();

        Assertions.assertThrows(DBException.class, service::getRpc);
    }

    private void ready(@NotNull String damSessionId) {
        setStatus(new DDRemoteDamChannelStatus(
            DDRemoteDamChannelState.CONNECTED, new DDRemoteDamSessionInfo("deployment", "instance", damSessionId,
                DDRemoteDamSettings.EMPTY, ACCOUNT_ID)));
    }

    private void setStatus(@NotNull DDRemoteDamChannelStatus next) {
        status.set(next);
    }
}
