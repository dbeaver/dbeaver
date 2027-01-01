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

import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceTask;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.SQLTimeoutException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class JDBCConnectionPingTest extends DBeaverUnitTest {
    private final DBPDataSource dataSource = mock(DBPDataSource.class, Mockito.RETURNS_DEEP_STUBS);
    private final Connection connection = mock(Connection.class);

    @BeforeEach
    public void setUp() {
        when(dataSource.getContainer().getTasks()).thenReturn(List.of());
        when(dataSource.getContainer().getPreferenceStore().getInt(ModelPreferences.CONNECTION_VALIDATION_TIMEOUT)).thenReturn(100);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    public void timedOutPingDefersRecoveryOnlyIfAQueryStarted(boolean activeAtTimeout) throws Exception {
        DBPDataSourceTask task = mock(DBPDataSourceTask.class);
        when(task.isActiveTask()).thenReturn(false, activeAtTimeout);
        when(dataSource.getContainer().getTasks()).thenReturn(List.of(task));
        CountDownLatch release = new CountDownLatch(1);
        when(connection.isValid(1)).thenAnswer(invocation -> {
            release.await(4, TimeUnit.SECONDS);
            return true;
        });
        try {
            assertEquals(activeAtTimeout, JDBCUtils.isConnectionAlive(dataSource, connection));
            verify(connection).isValid(1);
        } finally {
            release.countDown();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    public void returnsDriverValidationResult(boolean valid) throws Exception {
        when(dataSource.getContainer().getPreferenceStore().getInt(ModelPreferences.CONNECTION_VALIDATION_TIMEOUT)).thenReturn(1001);
        when(connection.isValid(2)).thenReturn(valid);

        assertEquals(valid, JDBCUtils.isConnectionAlive(dataSource, connection));
        verify(connection).isValid(2);
    }

    @Test
    public void skipsClosedConnections() throws Exception {
        when(connection.isClosed()).thenReturn(true);

        assertFalse(JDBCUtils.isConnectionAlive(dataSource, null));
        assertFalse(JDBCUtils.isConnectionAlive(dataSource, connection));
        verify(connection, never()).isValid(anyInt());
    }

    @Test
    public void doesNotPingDuringAnActiveTask() throws Exception {
        DBPDataSourceTask task = mock(DBPDataSourceTask.class);
        when(task.isActiveTask()).thenReturn(true);
        when(dataSource.getContainer().getTasks()).thenReturn(List.of(task));

        assertTrue(JDBCUtils.isConnectionAlive(dataSource, connection));
        verify(connection, never()).isValid(anyInt());
        verify(connection, never()).createStatement();
    }

    @Test
    public void driverTimeoutDoesNotTriggerAnotherMetadataRequest() throws Exception {
        when(connection.isValid(1)).thenThrow(new SQLTimeoutException());

        assertFalse(JDBCUtils.isConnectionAlive(dataSource, connection));
        verify(connection, never()).getMetaData();
    }

    @Test
    public void unsupportedValidationFallsBackToMetadataAndClosesResult() throws Exception {
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        ResultSet tables = mock(ResultSet.class);
        when(connection.isValid(1)).thenThrow(new SQLFeatureNotSupportedException());
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getTables(isNull(), isNull(), anyString(), isNull())).thenReturn(tables);

        assertTrue(JDBCUtils.isConnectionAlive(dataSource, connection));
        verify(tables).close();
    }

    @Test
    public void successfulTestSqlDoesNotRequireAResultSet() throws Exception {
        Statement statement = mock(Statement.class);
        when(dataSource.getSQLDialect().getTestSQL()).thenReturn("SELECT 1");
        when(connection.createStatement()).thenReturn(statement);

        assertTrue(JDBCUtils.isConnectionAlive(dataSource, connection));
        verify(statement).execute("SELECT 1");
        verify(statement).close();
        verify(connection, never()).isValid(anyInt());
    }
}
