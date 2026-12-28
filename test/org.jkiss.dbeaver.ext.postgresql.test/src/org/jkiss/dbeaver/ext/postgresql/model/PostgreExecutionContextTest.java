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
import org.jkiss.dbeaver.model.exec.DBCTransactionListener;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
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

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Savepoint;
import java.util.List;

public class PostgreExecutionContextTest extends DBeaverUnitTest {
    /** Exposes the pgJDBC state accessor without a compile-time dependency on the driver. */
    public interface PostgreConnection extends Connection {
        @NotNull
        TransactionState getTransactionState();
    }

    public enum TransactionState {
        IDLE, OPEN, FAILED
    }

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

    @Test
    public void readsServerStateIndependentlyOfJdbcAutoCommit() {
        var connection = Mockito.mock(PostgreConnection.class);
        Mockito.doReturn(connection).when(context).getConnectionOrNull();
        Mockito.when(connection.getTransactionState())
            .thenReturn(TransactionState.OPEN, TransactionState.FAILED, TransactionState.IDLE);

        Assertions.assertEquals(DBCTransactionManager.TransactionState.OPEN, context.getServerTransactionState());
        Assertions.assertEquals(DBCTransactionManager.TransactionState.FAILED, context.getServerTransactionState());
        Assertions.assertEquals(DBCTransactionManager.TransactionState.IDLE, context.getServerTransactionState());
    }

    @Test
    public void missingDriverStateDoesNotImplyIdle() {
        Mockito.doReturn(Mockito.mock(Connection.class)).when(context).getConnectionOrNull();
        Assertions.assertEquals(DBCTransactionManager.TransactionState.UNKNOWN, context.getServerTransactionState());
    }

    @Test
    public void protectsExplicitTransactionUsingSqlWithoutChangingCommitMode() throws Exception {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerPostgreSQL(dataSource));
        Mockito.doReturn(session).when(context).getConnectionOrNull();
        Mockito.when(session.getAutoCommit()).thenReturn(true);

        var savepoint = context.createOperationSavepoint();
        Assertions.assertNotNull(savepoint);
        Assertions.assertSame(context, savepoint.getContext());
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
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerPostgreSQL(dataSource));
        Mockito.doReturn(session).when(context).getConnectionOrNull();
        var point = Mockito.mock(Savepoint.class);
        Mockito.when(session.setSavepoint()).thenReturn(point);
        Mockito.when(point.getSavepointId()).thenReturn(42);
        var listener = Mockito.mock(DBCTransactionListener.class);
        context.addTransactionListener(listener);

        var savepoint = context.createOperationSavepoint();
        Assertions.assertNotNull(savepoint);
        Assertions.assertSame(context, savepoint.getContext());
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
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerPostgreSQL(dataSource));
        Mockito.doReturn(session).when(context).getConnectionOrNull();
        var point = Mockito.mock(Savepoint.class);
        Mockito.when(session.setSavepoint()).thenReturn(point);
        var failure = new SQLException("Release failed");
        Mockito.doThrow(new SQLFeatureNotSupportedException()).doThrow(failure).when(session).releaseSavepoint(point);

        var first = context.createOperationSavepoint();
        Assertions.assertNotNull(first);
        Assertions.assertDoesNotThrow(() -> context.releaseSavepoint(monitor, first));
        var second = context.createOperationSavepoint();
        Assertions.assertNotNull(second);
        var error = Assertions.assertThrows(DBCException.class, () -> context.releaseSavepoint(monitor, second));
        Assertions.assertSame(failure, error.getCause());
    }

    @Test
    public void failedJdbcSavepointCreationDoesNotRetryWithSql() throws SQLException {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerPostgreSQL(dataSource));
        Mockito.doReturn(session).when(context).getConnectionOrNull();
        var failure = new SQLException("Savepoint failed");
        Mockito.when(session.setSavepoint()).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBCException.class, context::createOperationSavepoint).getCause());
        Mockito.verify(session, Mockito.never()).prepareStatement(ArgumentMatchers.anyString());
        Mockito.verify(session, Mockito.never()).rollback();
    }

    @Test
    public void skipsPostgreSqlSavepointOnRedshift() throws Exception {
        Mockito.when(dataSource.getServerType()).thenReturn(new PostgreServerRedshift(dataSource));
        Assertions.assertNull(context.createOperationSavepoint());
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
