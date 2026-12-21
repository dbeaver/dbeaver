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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Regression tests for the foreign key lookup of dbeaver/dbeaver#43454.
 *
 * <p>Outgoing keys must be filtered by {@code CONSTRAINT_SCHEMA}. Matching only
 * the constraint name mixes ON DELETE / ON UPDATE rules from another schema.
 */
public class MySQLForeignKeyLoadTest extends DBeaverUnitTest {

    @Test
    public void outgoingForeignKeysFilterByConstraintSchema() {
        String sql = MySQLTable.buildForeignKeysQuery(false);
        Assertions.assertTrue(sql.contains("rc.CONSTRAINT_SCHEMA = ?"), sql);
        Assertions.assertTrue(sql.contains("rc.TABLE_NAME = ?"), sql);
        Assertions.assertTrue(sql.contains("kcu.CONSTRAINT_SCHEMA = rc.CONSTRAINT_SCHEMA"), sql);
        Assertions.assertTrue(sql.contains("kcu.TABLE_NAME = rc.TABLE_NAME"), sql);
        Assertions.assertTrue(sql.contains("kcu.REFERENCED_COLUMN_NAME IS NOT NULL"), sql);
        Assertions.assertTrue(sql.contains("ORDER BY rc.CONSTRAINT_NAME, kcu.ORDINAL_POSITION"), sql);
        Assertions.assertFalse(sql.contains("UNIQUE_CONSTRAINT_SCHEMA = ?"), sql);
    }

    @Test
    public void incomingReferencesFilterByReferencedTable() {
        String sql = MySQLTable.buildForeignKeysQuery(true);
        Assertions.assertTrue(sql.contains("rc.UNIQUE_CONSTRAINT_SCHEMA = ?"), sql);
        Assertions.assertTrue(sql.contains("rc.REFERENCED_TABLE_NAME = ?"), sql);
        Assertions.assertFalse(sql.contains("rc.TABLE_NAME = ?"), sql);
        Assertions.assertFalse(sql.contains("ORDER BY"), sql);
    }

    @Test
    public void mysql50UsesJdbcMetadataForForeignKeys() throws Exception {
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.isServerVersionAtLeast(5, 0)).thenReturn(true);
        MySQLTable table = createTable(dataSource);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCDatabaseMetaData metadata = Mockito.mock(JDBCDatabaseMetaData.class);
        Mockito.when(session.getMetaData()).thenReturn(metadata);
        Mockito.when(metadata.getImportedKeys("schema_b", null, "child")).thenReturn(Mockito.mock(JDBCResultSet.class));
        Mockito.when(metadata.getExportedKeys("schema_b", null, "child")).thenReturn(Mockito.mock(JDBCResultSet.class));

        table.readForeignKeys(session, false);
        table.readForeignKeys(session, true);

        Mockito.verify(metadata).getImportedKeys("schema_b", null, "child");
        Mockito.verify(metadata).getExportedKeys("schema_b", null, "child");
        Mockito.verify(session, Mockito.never()).prepareStatement(Mockito.anyString());
    }

    @Test
    public void mysql51UsesSchemaAndTableForImportedKeys() throws Exception {
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.isServerVersionAtLeast(5, 1)).thenReturn(true);
        MySQLTable table = createTable(dataSource);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        Mockito.when(session.prepareStatement(MySQLTable.buildForeignKeysQuery(false))).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(Mockito.mock(JDBCResultSet.class));

        table.readForeignKeys(session, false);

        Mockito.verify(statement).setString(1, "schema_b");
        Mockito.verify(statement).setString(2, "child");
        Mockito.verify(statement).executeQuery();
        Mockito.verify(session, Mockito.never()).getMetaData();
    }

    @NotNull
    private static MySQLTable createTable(@NotNull MySQLDataSource dataSource) {
        MySQLCatalog catalog = new MySQLCatalog(dataSource, null);
        catalog.setName("schema_b");
        MySQLTable table = new MySQLTable(catalog);
        table.setName("child");
        return table;
    }
}
