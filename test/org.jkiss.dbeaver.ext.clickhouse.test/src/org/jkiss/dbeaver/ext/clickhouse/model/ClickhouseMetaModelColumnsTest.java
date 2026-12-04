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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.osgi.framework.Version;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class ClickhouseMetaModelColumnsTest extends DBeaverUnitTest {

    @ParameterizedTest
    @ValueSource(strings = {"22.1.3.7", "22.11.1.1360"})
    public void readsOldServerColumnsDirectly(@NotNull String version) throws Exception {
        var dataSource = dataSource(version);
        var owner = mock(GenericStructContainer.class);
        when(owner.getDataSource()).thenReturn(dataSource);
        when(owner.getName()).thenReturn("database_with_%_'quotes");
        var table = mock(GenericTableBase.class);
        when(table.getName()).thenReturn("table_with_%_'quotes");
        var session = mock(JDBCSession.class);
        var statement = mock(JDBCPreparedStatement.class);
        when(session.prepareStatement(anyString())).thenReturn(statement);

        assertSame(statement, new ClickhouseMetaModel().prepareTableColumnLoadStatement(session, owner, table));

        var sql = ArgumentCaptor.forClass(String.class);
        verify(session).prepareStatement(sql.capture());
        assertTrue(sql.getValue().contains("FROM system.columns"));
        assertTrue(sql.getValue().contains("WHERE database = ?"));
        assertTrue(sql.getValue().contains("AND table = ?"));
        assertTrue(sql.getValue().contains("type AS TYPE_NAME"));
        assertTrue(sql.getValue().contains("numeric_precision_radix AS NUM_PREC_RADIX"));
        assertTrue(sql.getValue().contains("ORDER BY TABLE_SCHEM, TABLE_NAME, ORDINAL_POSITION"));
        assertFalse(sql.getValue().contains(owner.getName()));
        assertFalse(sql.getValue().contains(table.getName()));
        verify(statement).setString(1, owner.getName());
        verify(statement).setString(2, table.getName());
        verify(session, never()).getMetaData();
    }

    @ParameterizedTest
    @ValueSource(strings = {"22.1.3.7", "22.11.1.1360"})
    public void readsAllTablesWithoutTableFilter(@NotNull String version) throws Exception {
        var dataSource = dataSource(version);
        var owner = mock(GenericStructContainer.class);
        when(owner.getDataSource()).thenReturn(dataSource);
        when(owner.getName()).thenReturn("default");
        var session = mock(JDBCSession.class);
        var statement = mock(JDBCPreparedStatement.class);
        when(session.prepareStatement(anyString())).thenReturn(statement);

        assertSame(statement, new ClickhouseMetaModel().prepareTableColumnLoadStatement(session, owner, null));

        var sql = ArgumentCaptor.forClass(String.class);
        verify(session).prepareStatement(sql.capture());
        assertFalse(sql.getValue().contains("AND table = ?"));
        verify(statement).setString(1, "default");
        verify(statement, never()).setString(eq(2), anyString());
        verify(session, never()).getMetaData();
    }

    @ParameterizedTest
    @ValueSource(strings = {"22.12.1.1752", "23.1.1.3077"})
    public void keepsJdbcMetadataForSupportedServers(@NotNull String version) throws Exception {
        var dataSource = dataSource(version);
        var owner = mock(GenericStructContainer.class);
        when(owner.getDataSource()).thenReturn(dataSource);
        var session = mock(JDBCSession.class);
        var metadata = mock(JDBCDatabaseMetaData.class);
        var resultSet = mock(JDBCResultSet.class);
        var statement = mock(JDBCStatement.class);
        when(session.getMetaData()).thenReturn(metadata);
        when(metadata.getColumns(null, null, "%", "%")).thenReturn(resultSet);
        when(resultSet.getSourceStatement()).thenReturn(statement);

        assertSame(statement, new ClickhouseMetaModel().prepareTableColumnLoadStatement(session, owner, null));

        verify(metadata).getColumns(null, null, "%", "%");
        verify(session, never()).prepareStatement(anyString());
    }

    @NotNull
    private TestDataSource dataSource(@NotNull String version) throws DBException {
        when(monitor.isForceCacheUsage()).thenReturn(true);
        return new TestDataSource(monitor, configureTestContainer("com_clickhouse"), version);
    }

    private static class TestDataSource extends ClickhouseDataSource {
        TestDataSource(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBPDataSourceContainer container,
            @NotNull String version
        ) throws DBException {
            super(monitor, container, new ClickhouseMetaModel());
            databaseVersion = new Version(version);
        }

        @Override
        protected void initializeRemoteInstance(@NotNull DBRProgressMonitor monitor) {
            // Metadata SQL selection must not open another connection.
        }
    }
}
