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

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamDesktopLifecycle;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class DBDamSessionPluginServiceTest {
    @Test
    void activatesAndClosesTheRetainedServiceOnlyOnce() throws Exception {
        var lifecycle = new DBDamSessionPluginService();
        try (var constructed = Mockito.mockConstruction(DBDamDesktopLifecycle.class)) {
            lifecycle.activateService();
            lifecycle.activateService();
            DBDamDesktopLifecycle opened = constructed.constructed().getFirst();
            Mockito.verify(opened, Mockito.timeout(3000)).start();
            lifecycle.deactivateService();
            lifecycle.deactivateService();
            lifecycle.activateService();

            Mockito.verify(opened).close();
            Mockito.verifyNoMoreInteractions(opened);
            Assertions.assertEquals(1, constructed.constructed().size());
        }
    }

    @Test
    void shutdownWithoutActivationNeverCreatesASessionService() {
        var lifecycle = new DBDamSessionPluginService();
        try (var constructed = Mockito.mockConstruction(DBDamDesktopLifecycle.class)) {
            lifecycle.deactivateService();
            lifecycle.deactivateService();
            lifecycle.activateService();

            Assertions.assertTrue(constructed.constructed().isEmpty());
        }
    }

    @Test
    void initializationFailureClosesTheLifecycleAndPreventsRestart() throws Exception {
        var lifecycle = new DBDamSessionPluginService();
        try (var constructed = Mockito.mockConstruction(DBDamDesktopLifecycle.class, (opened, context) ->
            Mockito.doThrow(new DBException("Initialization failed")).when(opened).start())) {
            lifecycle.activateService();
            DBDamDesktopLifecycle opened = constructed.constructed().getFirst();
            Mockito.verify(opened, Mockito.timeout(3000)).close();
            lifecycle.deactivateService();
            lifecycle.activateService();

            Mockito.verify(opened).start();
            Mockito.verifyNoMoreInteractions(opened);
            Assertions.assertEquals(1, constructed.constructed().size());
        }
    }

    @Test
    void rollsBackPartialActivationWithoutLeavingAServiceForShutdown() throws Exception {
        var lifecycle = new DBDamSessionPluginService();
        var failure = new IllegalStateException("Activation failed");
        try (var constructed = Mockito.mockConstruction(DBDamDesktopLifecycle.class, (opened, context) ->
            Mockito.doThrow(failure).when(opened).start())) {
            lifecycle.activateService();
            DBDamDesktopLifecycle opened = constructed.constructed().getFirst();
            Mockito.verify(opened, Mockito.timeout(3000)).close();
            lifecycle.deactivateService();
            lifecycle.activateService();

            Mockito.verify(opened).start();
            Mockito.verifyNoMoreInteractions(opened);
            Assertions.assertEquals(1, constructed.constructed().size());
        }
    }

    @Test
    void preservesActivationFailureWhenRollbackAlsoFails() throws Exception {
        var lifecycle = new DBDamSessionPluginService();
        var failure = new IllegalStateException("Activation failed");
        var cleanupFailure = new IllegalStateException("Cleanup failed");
        try (var constructed = Mockito.mockConstruction(DBDamDesktopLifecycle.class, (opened, context) -> {
            Mockito.doThrow(failure).when(opened).start();
            Mockito.doThrow(cleanupFailure).when(opened).close();
        })) {
            lifecycle.activateService();
            DBDamDesktopLifecycle opened = constructed.constructed().getFirst();
            Mockito.verify(opened, Mockito.timeout(3000)).close();
            Assertions.assertArrayEquals(new Throwable[] {cleanupFailure}, failure.getSuppressed());
            Assertions.assertDoesNotThrow(lifecycle::deactivateService);
            Mockito.verify(opened).start();
            Mockito.verifyNoMoreInteractions(opened);
        }
    }

    @Test
    void shutdownDuringActivationCannotPublishOrRestartAStoppedService() throws Exception {
        var lifecycle = new DBDamSessionPluginService();
        try (var constructed = Mockito.mockConstruction(DBDamDesktopLifecycle.class, (opened, context) ->
            Mockito.doAnswer(invocation -> {
                lifecycle.deactivateService();
                return null;
            }).when(opened).start())) {
            lifecycle.activateService();
            DBDamDesktopLifecycle opened = constructed.constructed().getFirst();
            Mockito.verify(opened, Mockito.timeout(3000)).close();
            lifecycle.activateService();
            lifecycle.deactivateService();

            Mockito.verify(opened).start();
            Mockito.verifyNoMoreInteractions(opened);
            Assertions.assertEquals(1, constructed.constructed().size());
        }
    }
}
