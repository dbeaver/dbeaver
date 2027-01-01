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
package org.jkiss.dbeaver.ext.oracle.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPErrorAssistant;
import org.jkiss.dbeaver.model.exec.DBCInvalidatePhase;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.impl.SimpleExclusiveLock;
import org.jkiss.dbeaver.model.net.DBWNetworkHandler;
import org.jkiss.dbeaver.runtime.DBeaverNotifications;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import java.lang.reflect.InvocationTargetException;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

public class OracleConnectionRecoveryTest extends DBeaverUnitTest {
    @NotNull
    private OracleDataSource createDataSource(@NotNull DBWNetworkHandler tunnel, int retries) {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(container.getDataSource()).thenReturn(null);
        OracleDataSource dataSource = new OracleDataSource(container);
        Mockito.when(container.getDataSource()).thenReturn(dataSource);
        Mockito.when(container.getExclusiveLock()).thenReturn(new SimpleExclusiveLock());
        Mockito.when(container.getPreferenceStore().getBoolean(ModelPreferences.EXECUTE_RECOVER_ENABLED)).thenReturn(true);
        Mockito.when(container.getPreferenceStore().getInt(ModelPreferences.EXECUTE_RECOVER_RETRY_COUNT)).thenReturn(retries);
        Mockito.when(tunnel.getDependentDataSources()).thenReturn(new DBPDataSourceContainer[0]);
        Mockito.when(container.getActiveNetworkHandlers()).thenReturn(new DBWNetworkHandler[] {tunnel});
        return dataSource;
    }

    @Test
    public void retriesReadAfterNoListenerError() throws DBException {
        DBWNetworkHandler tunnel = Mockito.mock(DBWNetworkHandler.class);
        OracleDataSource dataSource = createDataSource(tunnel, 1);
        AtomicInteger reads = new AtomicInteger();
        DBExecUtils.tryExecuteRecover(monitor, dataSource, progress -> {
            if (reads.incrementAndGet() == 1) {
                SQLException error = new SQLException("No listener", "66000", 12541);
                throw new InvocationTargetException(new DBException("Read failed", error));
            }
            Mockito.verify(tunnel).invalidateHandler(monitor, dataSource, DBCInvalidatePhase.INVALIDATE);
        });

        Assertions.assertEquals(2, reads.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    public void reportsFailedTunnelRecoveryOnlyOncePerRead(int retries) throws DBException {
        DBWNetworkHandler tunnel = Mockito.mock(DBWNetworkHandler.class);
        OracleDataSource dataSource = createDataSource(tunnel, retries);
        Mockito.doThrow(new DBException("VPN disconnected")).when(tunnel)
            .invalidateHandler(monitor, dataSource, DBCInvalidatePhase.INVALIDATE);
        DBException failure = new DBException("Read failed", new SQLException("No listener", "66000", 12541));

        try (var notifications = Mockito.mockStatic(DBeaverNotifications.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            DBException error = Assertions.assertThrows(DBException.class, () ->
                DBExecUtils.tryExecuteRecover(monitor, dataSource, progress -> {
                    throw failure;
                }));

            Assertions.assertSame(failure, error);
            notifications.verify(() -> DBeaverNotifications.showNotification(
                Mockito.same(dataSource), Mockito.eq(DBeaverNotifications.NT_RECONNECT_FAILURE),
                Mockito.anyString(), Mockito.any(), Mockito.any()
            ), Mockito.times(retries == 0 ? 0 : 1));
            Mockito.verify(tunnel, Mockito.times(retries)).invalidateHandler(monitor, dataSource, DBCInvalidatePhase.INVALIDATE);
        }
    }

    @Test
    public void doesNotRetryOtherErrorsWithSameSqlState() {
        OracleDataSource dataSource = new OracleDataSource(configureTestContainer("oracle_thin"));
        SQLException error = new SQLException("Unknown service", "66000", 12514);
        Assertions.assertEquals(DBPErrorAssistant.ErrorType.NORMAL, dataSource.discoverErrorType(error));
    }
}
