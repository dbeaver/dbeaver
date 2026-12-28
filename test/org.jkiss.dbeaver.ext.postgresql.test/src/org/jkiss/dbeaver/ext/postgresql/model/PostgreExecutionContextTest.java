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
package org.jkiss.dbeaver.ext.postgresql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.postgresql.model.impls.PostgreServerPostgreSQL;
import org.jkiss.dbeaver.ext.postgresql.model.impls.redshift.PostgreServerRedshift;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSavepoint;
import org.jkiss.dbeaver.model.exec.DBCTransactionListener;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager.TransactionState;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Savepoint;
import java.util.List;

public class PostgreExecutionContextTest extends DBeaverUnitTest {
    @Mock
    private PostgreDataSource dataSource;
    @Mock
    private PostgreDatabase database;
    @Mock
    private PostgreSchema schema;
    @Mock
    private JDBCSession session;
    @Mock
    private JDBCPreparedStatement pathStatement;
    @Mock
    private JDBCPreparedStatement defaultsStatement;
    @Mock
    private JDBCResultSet pathResults;
    @Mock
    private JDBCResultSet defaultsResults;

    private PostgreExecutionContext context;

    @BeforeEach
    public void setUp() throws Exception {
        Mockito.when(database.getDataSource()).thenReturn(dataSource);
        DBPDataSourceContainer container = configureTestContainer("postgresql");
        Mockito.when(dataSource.getContainer()).thenReturn(container);
        Mockito.when(database.getSchemas(monitor)).thenReturn(List.of(schema));
        Mockito.when(database.getSchema(monitor, "public")).thenReturn(schema);
        Mockito.when(database.getSchema(42L)).thenReturn(schema);
        Mockito.when(schema.getName()).thenReturn("public");
        Mockito.when(schema.getObjectId()).thenReturn(42L);
        Mockito.when(session.prepareStatement(ArgumentMatchers.anyString())).thenReturn(pathStatement);
        Mockito.when(session.prepareStatement("SELECT current_schema(),session_user")).thenReturn(defaultsStatement);
        Mockito.when(pathStatement.executeQuery()).thenReturn(pathResults);
        Mockito.when(pathResults.next()).thenReturn(true, false);
        Mockito.when(pathResults.getString(1)).thenReturn("\"$user\", public");
        Mockito.when(defaultsStatement.executeQuery()).thenReturn(defaultsResults);
        Mockito.when(defaultsResults.next()).thenReturn(true, false);
        Mockito.when(defaultsResults.getString(1)).thenReturn("public");
        Mockito.when(defaultsResults.getString(2)).thenReturn("test_user");
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new PostgreDialect());
        context = Mockito.spy(new PostgreExecutionContext(database, "Context defaults test"));
        Mockito.doReturn(session).when(context).openSession(
            ArgumentMatchers.eq(monitor), ArgumentMatchers.eq(DBCExecutionPurpose.META), ArgumentMatchers.anyString());
    }

    private void usePostgreConnection() {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerPostgreSQL(dataSource));
        Mockito.doReturn(session).when(context).getConnectionOrNull();
    }

    @Test
    public void onlyDistinctTransactionStartTimesIndicateIdle() throws SQLException {
        usePostgreConnection();
        Mockito.when(session.prepareStatement("SELECT CURRENT_TIMESTAMP::text")).thenReturn(defaultsStatement);
        Mockito.when(defaultsResults.next()).thenReturn(true, true, true, true, true, false);
        Mockito.when(defaultsResults.getString(1)).thenReturn("10:00", "10:00", "10:01", "10:02", "10:03");

        Assertions.assertEquals(TransactionState.OPEN, context.getServerTransactionState());
        Assertions.assertEquals(TransactionState.IDLE, context.getServerTransactionState());
        Assertions.assertEquals(TransactionState.UNKNOWN, context.getServerTransactionState());
        Mockito.verify(session, Mockito.never()).setAutoCommit(ArgumentMatchers.anyBoolean());
    }

    @Test
    public void failedStateQueryNeverImpliesIdle() throws SQLException {
        usePostgreConnection();
        Mockito.when(session.prepareStatement("SELECT CURRENT_TIMESTAMP::text"))
            .thenThrow(new SQLException("Aborted", "25P02"), new SQLException("Disconnected"));

        Assertions.assertEquals(TransactionState.FAILED, context.getServerTransactionState());
        Assertions.assertEquals(TransactionState.UNKNOWN, context.getServerTransactionState());
    }

    @NotNull
    private DBCSavepoint createSavepoint() throws DBCException {
        usePostgreConnection();
        var savepoint = context.createOperationSavepoint();
        Assertions.assertNotNull(savepoint);
        Assertions.assertSame(context, savepoint.getContext());
        return savepoint;
    }

    @Test
    public void protectsExplicitTransactionUsingSqlWithoutChangingCommitMode() throws Exception {
        Mockito.when(session.getAutoCommit()).thenReturn(true);

        var savepoint = createSavepoint();
        Assertions.assertEquals("dbeaver_operation", savepoint.getName());
        context.rollback(session, savepoint);
        context.releaseSavepoint(monitor, savepoint);

        var order = Mockito.inOrder(session);
        order.verify(session).prepareStatement("SAVEPOINT dbeaver_operation");
        order.verify(session).prepareStatement("ROLLBACK TO SAVEPOINT dbeaver_operation");
        order.verify(session).prepareStatement("RELEASE SAVEPOINT dbeaver_operation");
        Mockito.verify(session, Mockito.never()).setSavepoint();
        Mockito.verify(session, Mockito.never()).setAutoCommit(ArgumentMatchers.anyBoolean());
        Mockito.verify(session, Mockito.never()).rollback();
    }

    @Test
    public void protectsManualTransactionUsingJdbcSavepoint() throws SQLException, DBCException {
        var point = Mockito.mock(Savepoint.class);
        Mockito.when(session.setSavepoint()).thenReturn(point);
        Mockito.when(point.getSavepointId()).thenReturn(42);
        var listener = Mockito.mock(DBCTransactionListener.class);
        context.addTransactionListener(listener);

        var savepoint = createSavepoint();
        Assertions.assertEquals(42, savepoint.getId());
        context.rollback(session, savepoint);
        context.releaseSavepoint(monitor, savepoint);

        var order = Mockito.inOrder(session);
        order.verify(session).setSavepoint();
        order.verify(session).rollback(point);
        order.verify(session).releaseSavepoint(point);
        Mockito.verifyNoInteractions(listener);
        Mockito.verify(session, Mockito.never()).prepareStatement(ArgumentMatchers.anyString());
        Mockito.verify(session, Mockito.never()).rollback();
        Mockito.verify(session, Mockito.never()).setAutoCommit(ArgumentMatchers.anyBoolean());
    }

    @Test
    public void onlyUnsupportedJdbcReleaseIsIgnored() throws SQLException, DBCException {
        var point = Mockito.mock(Savepoint.class);
        Mockito.when(session.setSavepoint()).thenReturn(point);
        var failure = new SQLException("Release failed");
        Mockito.doThrow(new SQLFeatureNotSupportedException()).doThrow(failure).when(session).releaseSavepoint(point);

        var first = createSavepoint();
        Assertions.assertDoesNotThrow(() -> context.releaseSavepoint(monitor, first));
        var second = createSavepoint();
        var error = Assertions.assertThrows(DBCException.class, () -> context.releaseSavepoint(monitor, second));
        Assertions.assertSame(failure, error.getCause());
    }

    @Test
    public void failedJdbcSavepointCreationDoesNotRetryWithSql() throws SQLException {
        var failure = new SQLException("Savepoint failed");
        Mockito.when(session.setSavepoint()).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBCException.class, this::createSavepoint).getCause());
        Mockito.verify(session, Mockito.never()).prepareStatement(ArgumentMatchers.anyString());
        Mockito.verify(session, Mockito.never()).rollback();
    }

    @Test
    public void skipsPostgreSqlSavepointOnRedshift() throws Exception {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerRedshift(dataSource));
        Mockito.doReturn(session).when(context).getConnectionOrNull();
        Assertions.assertEquals(TransactionState.UNKNOWN, context.getServerTransactionState());
        Assertions.assertNull(context.createOperationSavepoint());
        Mockito.verify(session, Mockito.never()).prepareStatement(ArgumentMatchers.anyString());
    }

    @Test
    public void redshiftReadsDefaultsWithoutResetVal() throws Exception {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerRedshift(dataSource));

        Assertions.assertTrue(context.refreshDefaults(monitor, false));

        Mockito.verify(session).prepareStatement("SHOW search_path");
        Mockito.verify(session, Mockito.never()).prepareStatement(ArgumentMatchers.contains("reset_val"));
        Assertions.assertEquals(List.of("public", "$user"), context.computeSearchPath());
        Assertions.assertSame(schema, context.getDefaultSchema());
        Assertions.assertEquals("test_user", context.getActiveUser());
    }

    @Test
    public void postgresqlReadsConfiguredDefaultSearchPath() throws Exception {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerPostgreSQL(dataSource));

        context.refreshDefaults(monitor, false);

        Mockito.verify(session).prepareStatement("SELECT reset_val FROM pg_settings WHERE name = 'search_path'");
        Assertions.assertEquals(List.of("public", "$user"), context.computeSearchPath());
        Assertions.assertEquals("test_user", context.getActiveUser());
    }
}
