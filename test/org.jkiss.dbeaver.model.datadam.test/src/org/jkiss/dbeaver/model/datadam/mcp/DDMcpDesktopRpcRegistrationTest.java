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

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.mcp.api.exception.DDMcpFunctionException;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionDescriptor;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import com.dbeaver.datadam.mcp.api.service.desktop.DDMcpFunctionService;
import com.dbeaver.messaging.requestreply.MessagingSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import org.jkiss.dbeaver.model.ai.AIBaseFeatures;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpAiFunctionCatalog;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.datadam.transport.DDConnectionMonitor;
import org.jkiss.dbeaver.model.runtime.features.DBRFeatureRegistry;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

class DDMcpDesktopRpcRegistrationTest {
    @Test
    void keepsTheCatalogWhenDisabledAndClosesSubscriptionsOnReconnect() throws DDMcpFunctionException {
        var descriptors = List.of(new DDMcpFunctionDescriptor("tool", "Tool", null, List.of()));
        var limiters = new ArrayList<DDMcpConnectionLimiter>();
        try (var statistics = Mockito.mockStatic(DBRFeatureRegistry.class);
            var functions = Mockito.mockConstruction(DDMcpDesktopFunctionService.class,
                (service, context) -> limiters.add((DDMcpConnectionLimiter) context.arguments().getFirst()));
            var catalogs = Mockito.mockStatic(DDMcpAiFunctionCatalog.class)) {
            var functionCatalog = Mockito.mock(DDMcpAiFunctionCatalog.class);
            catalogs.when(DDMcpAiFunctionCatalog::getInstance).thenReturn(functionCatalog);
            Mockito.when(functionCatalog.getFunctions()).thenReturn(descriptors);
            var registration = new DDMcpDesktopRpcRegistration();
            var first = Mockito.mock(MessagingRpcEndpoint.class);
            var second = Mockito.mock(MessagingRpcEndpoint.class);
            var active = new AtomicInteger();
            for (var endpoint : new MessagingRpcEndpoint[] {first, second}) {
                Mockito.when(endpoint.register(Mockito.eq(DDMcpFunctionService.SERVICE_ID), Mockito.eq(DDMcpFunctionService.class),
                    Mockito.any(DDMcpFunctionService.class), Mockito.any())).thenAnswer(call -> {
                        active.incrementAndGet();
                        return (MessagingSubscription) active::decrementAndGet;
                    });
            }
            registration.register(first, DDRemoteDamSettings.EMPTY);
            Assertions.assertEquals(1, active.get());
            var catalog = ArgumentCaptor.forClass(DDMcpFunctionService.class);
            Mockito.verify(first).register(Mockito.eq(DDMcpFunctionService.SERVICE_ID), Mockito.eq(DDMcpFunctionService.class),
                catalog.capture(), Mockito.any());
            Assertions.assertEquals(descriptors, catalog.getValue().getFunctions());
            var call = new DDMcpFunctionCall("tool", Map.of());
            Assertions.assertEquals("MCP is disabled", catalog.getValue().callFunction(call).accessDeniedMessage());
            statistics.verifyNoInteractions();
            var enabled = new DDRemoteDamSettings(Map.of(), Map.of(DDRemoteDamSettingKeys.MCP_ENABLED, "true"));
            registration.register(first, enabled);
            var service = ArgumentCaptor.forClass(DDMcpFunctionService.class);
            Mockito.verify(first, Mockito.times(2)).register(Mockito.eq(DDMcpFunctionService.SERVICE_ID),
                Mockito.eq(DDMcpFunctionService.class), service.capture(), Mockito.any());
            try (var sessions = Mockito.mockStatic(DBDamSessionService.class)) {
                var session = Mockito.mock(DBDamSessionService.class);
                var monitor = new DDConnectionMonitor();
                sessions.when(DBDamSessionService::getInstance).thenReturn(session);
                Mockito.when(session.getMonitor()).thenReturn(monitor);
                Mockito.when(functions.constructed().getFirst().callFunction(call))
                    .thenThrow(new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED, "MCP limit reached"));
                var denied = service.getValue().callFunction(call);
                Assertions.assertTrue(denied.error());
                Assertions.assertEquals("MCP limit reached", denied.accessDeniedMessage());
                Assertions.assertEquals("ACCESS_DENIED", monitor.getEvents().getLast().response().code());
            }
            registration.register(first, enabled);
            Assertions.assertEquals(1, active.get());
            registration.register(first, new DDRemoteDamSettings(Map.of(DDRemoteDamSettingKeys.MCP_ENABLED, "false"), enabled.dam()));
            Assertions.assertEquals(1, active.get());
            registration.register(first, enabled);
            registration.register(second, enabled);
            registration.unregister(first);
            Assertions.assertEquals(3, limiters.size());
            Assertions.assertSame(limiters.getFirst(), limiters.get(1));
            Assertions.assertSame(limiters.getFirst(), limiters.getLast());
            Assertions.assertEquals(1, active.get());
            registration.register(second, DDRemoteDamSettings.EMPTY);
            Assertions.assertEquals(1, active.get());
            registration.unregister(second);
            Assertions.assertEquals(0, active.get());
            Mockito.verify(first, Mockito.never()).proxy(Mockito.anyString(), Mockito.any());
            statistics.verify(() -> DBRFeatureRegistry.useFeature(AIBaseFeatures.MCP_SERVER,
                Map.of("accessPath", "datadam", "action", "start")), Mockito.times(3));
            statistics.verify(() -> DBRFeatureRegistry.useFeature(AIBaseFeatures.MCP_SERVER,
                Map.of("accessPath", "datadam", "action", "stop")), Mockito.times(3));
            statistics.verifyNoMoreInteractions();
        }
    }

    @Test
    void closingAnEndpointDoesNotWaitForRegistrationOrEmitALateStart() throws Exception {
        var registration = new DDMcpDesktopRpcRegistration();
        var endpoint = Mockito.mock(MessagingRpcEndpoint.class);
        var subscription = Mockito.mock(MessagingSubscription.class);
        var closed = new AtomicBoolean();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        Mockito.when(endpoint.isClosed()).thenAnswer(call -> closed.get());
        Mockito.when(endpoint.register(Mockito.anyString(), Mockito.eq(DDMcpFunctionService.class), Mockito.any(), Mockito.any()))
            .thenAnswer(call -> {
                entered.countDown();
                Assertions.assertTrue(release.await(3, TimeUnit.SECONDS));
                return subscription;
            });
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var opening = workers.submit(() -> {
                try (var statistics = Mockito.mockStatic(DBRFeatureRegistry.class);
                    var functions = Mockito.mockConstruction(DDMcpDesktopFunctionService.class)) {
                    registration.register(endpoint,
                        new DDRemoteDamSettings(Map.of(), Map.of(DDRemoteDamSettingKeys.MCP_ENABLED, "true")));
                    statistics.verifyNoInteractions();
                }
            });
            try {
                Assertions.assertTrue(entered.await(3, TimeUnit.SECONDS));
                closed.set(true);
                workers.submit(() -> registration.unregister(endpoint)).get(3, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
            opening.get(3, TimeUnit.SECONDS);
            Mockito.verify(subscription).close();
        }
    }
}
