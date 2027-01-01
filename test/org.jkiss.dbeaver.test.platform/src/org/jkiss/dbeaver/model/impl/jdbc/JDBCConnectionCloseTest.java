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
package org.jkiss.dbeaver.model.impl.jdbc;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Connection;
import java.sql.SQLFeatureNotSupportedException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class JDBCConnectionCloseTest extends DBeaverUnitTest {
    @Test
    public void closesNormallyWithoutAborting() throws Exception {
        Connection connection = mock(Connection.class);

        assertTrue(createDataSource(0).closeConnection(connection, "main", true));

        var order = inOrder(connection);
        order.verify(connection).rollback();
        order.verify(connection).close();
        verify(connection, never()).abort(any());
    }

    @Test
    public void abortsConnectionBlockedInRollback() throws Exception {
        Connection connection = mock(Connection.class);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> abortThread = new AtomicReference<>();
        doAnswer(invocation -> {
            release.await(3, TimeUnit.SECONDS);
            return null;
        }).when(connection).rollback();
        doAnswer(invocation -> {
            abortThread.set(Thread.currentThread());
            invocation.getArgument(0, Executor.class).execute(release::countDown);
            return null;
        }).when(connection).abort(any());

        try {
            assertFalse(createDataSource(200).closeConnection(connection, "main", true));
            assertTrue(release.await(1, TimeUnit.SECONDS));
            assertNotSame(Thread.currentThread(), abortThread.get());
            verify(connection, timeout(1000)).close();
        } finally {
            release.countDown();
        }
    }

    @Test
    public void closesDuringBlockedRollbackIfAbortIsUnsupported() throws Exception {
        Connection connection = mock(Connection.class);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            release.await(3, TimeUnit.SECONDS);
            return null;
        }).when(connection).rollback();
        doThrow(new SQLFeatureNotSupportedException()).when(connection).abort(any());

        try {
            assertFalse(createDataSource(200).closeConnection(connection, "main", true));
            verify(connection, timeout(1000)).close();
            verify(connection).abort(any());
        } finally {
            release.countDown();
        }
    }

    @Test
    public void abortsBlockedCloseWithoutStartingAnotherClose() throws Exception {
        Connection connection = mock(Connection.class);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            release.await(3, TimeUnit.SECONDS);
            return null;
        }).when(connection).close();
        doThrow(new AbstractMethodError()).when(connection).abort(any());

        try {
            assertFalse(createDataSource(200).closeConnection(connection, "metadata", false));
            verify(connection, timeout(1000)).abort(any());
            verify(connection).close();
            verify(connection, never()).rollback();
        } finally {
            release.countDown();
        }
    }

    @NotNull
    private JDBCDataSource createDataSource(int timeout) {
        DBPDataSourceContainer container = mock(DBPDataSourceContainer.class, Mockito.RETURNS_DEEP_STUBS);
        when(container.getDataSource()).thenReturn(null);
        when(container.getPreferenceStore().getInt(ModelPreferences.CONNECTION_CLOSE_TIMEOUT)).thenReturn(timeout);
        return mock(JDBCDataSource.class, withSettings()
            .useConstructor(container, mock(SQLDialect.class)).defaultAnswer(Mockito.CALLS_REAL_METHODS));
    }
}
