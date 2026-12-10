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
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.data.DBDAttributeBindingMeta;
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCExecutionSource;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.qm.QMUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.LocalCacheProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.semantics.SQLObjectOperationRecognizer;
import org.jkiss.dbeaver.model.struct.DBSAttributeBase;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.sql.Connection;
import java.sql.ResultSetMetaData;
import java.util.List;
import java.util.Objects;

public class MySQLTemporaryTableTest extends DBeaverUnitTest {
    private static boolean queryManagerInitialized;

    @BeforeAll
    static void initializeQueryManager() {
        try {
            QMUtils.getDefaultHandler();
        } catch (IllegalStateException e) {
            QMUtils.initPlatform(false);
            queryManagerInitialized = true;
        }
    }

    @AfterAll
    static void restoreQueryManager() {
        if (queryManagerInitialized) {
            QMUtils.disposePlatform();
        }
    }

    @Test
    void keepsMetadataInTheCreatingConnection() throws Exception {
        var first = createContext();
        var second = createContext();
        var monitor = new VoidProgressMonitor();
        var original = createTable(first, "t");
        var other = createTable(second, "t");
        Assertions.assertNotSame(original, other);
        Assertions.assertSame(original, DBUtils.getEntityFromMetaData(monitor, first, metadata("t")));
        Assertions.assertSame(first, first.getAdapter(DBCTransactionManager.class));
        first.disconnect(false);
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertNull(first.getTemporaryTableCache().resolveTemporaryTable(metadata("t")));
        Assertions.assertSame(other, DBUtils.getEntityFromMetaData(monitor, second, metadata("t")));
    }

    @Test
    void appliesSessionStatementsInSelectionOrder() {
        var context = createContext();
        var query = new SQLQuery(null, """
            USE test;
            CREATE TEMPORARY TABLE a(id INT);
            CREATE TEMPORARY TABLE b(id INT);
            ALTER TABLE a RENAME TO test.dest
            """);
        var tables = context.getTemporaryTableCache();
        var targets = applyStatement(context, query, true);
        Assertions.assertEquals(List.of("a", "b", "dest"), targets.stream().map(MySQLTemporaryTable::getName).toList());
        Assertions.assertNull(tables.resolveTemporaryTable(metadata("a")));
        Assertions.assertSame(targets.get(1), tables.resolveTemporaryTable(metadata("b")));
        Assertions.assertSame(targets.getLast(), tables.resolveTemporaryTable(metadata("dest")));
    }

    @Test
    void obsoleteRefreshCannotRestoreAnAlteredOrDroppedTable() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableCache();
        var original = createTable(context, "t");
        var changed = applyStatement(context, "ALTER TABLE test.t ADD c INT", true).getFirst();
        var monitor = new VoidProgressMonitor();
        Assertions.assertNull(original.refreshObject(monitor));
        Assertions.assertSame(changed, tables.resolveTemporaryTable(metadata("t")));
        applyStatement(context, "DROP TEMPORARY TABLE test.t", true);
        Assertions.assertNull(changed.refreshObject(monitor));
        Assertions.assertNull(tables.resolveTemporaryTable(metadata("t")));
    }

    @Test
    void ordinaryCreateDoesNotRegisterASessionTable() {
        var context = createContext();
        var tables = context.getTemporaryTableCache();
        Assertions.assertTrue(applyStatement(context, "CREATE TABLE test.t(id INT)", true).isEmpty());
        Assertions.assertNull(tables.resolveTemporaryTable(metadata("t")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "CREATE TEMPORARY TABLE test.t LIKE test.source",
        "#\nCREATE OR REPLACE TEMPORARY TABLE test.t SELECT id FROM test.source"
    })
    void recognizesTheTemporaryTableFromTheCreateHeader(@NotNull String sql) {
        var context = createContext();
        var tables = context.getTemporaryTableCache();
        var created = applyStatement(context, sql, true).getFirst();
        Assertions.assertSame(created, tables.resolveTemporaryTable(metadata("t")));
    }

    @Test
    void refreshLoadsTheKeyForTheNextSelect() throws Exception {
        var context = createContext();
        var session = Mockito.mock(JDBCSession.class);
        var monitor = new VoidProgressMonitor();
        context.session = session;
        var table = createTable(context, "t");
        Assertions.assertTrue(table.getConstraints(monitor).isEmpty());
        Mockito.verifyNoInteractions(session);
        String name = table.getFullyQualifiedName(DBPEvaluationContext.DML);
        var definition = queryResult(session, "SHOW CREATE TABLE " + name);
        Mockito.when(definition.next()).thenReturn(true);
        Mockito.when(definition.getString(2)).thenReturn("CREATE TEMPORARY TABLE t (...)");
        var columns = queryResult(session, "SHOW COLUMNS FROM " + name);
        Mockito.when(columns.next()).thenReturn(true, true, false);
        Mockito.when(columns.getString("Field")).thenReturn("v", "k`id");
        Mockito.when(columns.getString("Type")).thenReturn("int");
        Mockito.when(columns.getString("Default")).thenReturn("7", null);
        var projection = queryResult(session, "SELECT `v`, `k``id` FROM " + name + " LIMIT 0");
        var jdbc = Mockito.mock(ResultSetMetaData.class);
        Mockito.when(projection.getMetaData()).thenReturn(jdbc);
        Mockito.when(jdbc.getColumnCount()).thenReturn(2);
        Mockito.when(jdbc.getColumnName(1)).thenReturn("v");
        Mockito.when(jdbc.getColumnName(2)).thenReturn("k`id");
        Mockito.when(jdbc.getColumnTypeName(Mockito.anyInt())).thenReturn("INT");
        Mockito.when(jdbc.getColumnType(Mockito.anyInt())).thenReturn(java.sql.Types.INTEGER);
        Mockito.when(context.getDataSource().resolveDataKind("INT", java.sql.Types.INTEGER)).thenReturn(DBPDataKind.NUMERIC);
        var index = queryResult(session, "SHOW INDEX FROM " + name + " WHERE Non_unique = 0");
        Mockito.when(index.next()).thenReturn(true, false);
        Mockito.when(index.getString("Key_name")).thenReturn("PRIMARY");
        Mockito.when(index.getString("Null")).thenReturn("");
        Mockito.when(index.getString("Column_name")).thenReturn("k`id");
        Assertions.assertSame(table, table.refreshObject(monitor));
        Assertions.assertSame(table, DBUtils.getEntityFromMetaData(new LocalCacheProgressMonitor(monitor), context, metadata("t")));
        Assertions.assertEquals("7", table.getAttribute(monitor, "v").getDefaultValue());
        Assertions.assertNull(table.getAttribute(monitor, "k`id").getDefaultValue());
        Assertions.assertSame(table.getAttribute(monitor, "k`id"),
            table.getConstraints(monitor).getFirst().getAttributeReferences(monitor).getFirst().getAttribute());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CALL replace_table()", "EXECUTE replace_table", "TRUNCATE TABLE test.t",
        "SET STATEMENT max_statement_time=10 FOR CREATE OR REPLACE TEMPORARY TABLE t(id INT)",
        "BEGIN NOT ATOMIC CREATE OR REPLACE TEMPORARY TABLE t(id INT); END"})
    void rejectsStaleGridWrites(@NotNull String sql) throws Exception {
        var context = createContext();
        var session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        var query = new SQLQuery(null, sql);
        query.setEndsWithDelimiter(false);
        var table = createTable(context, "t");
        applyStatement(context, query, true);
        Assertions.assertThrows(DBCException.class,
            () -> table.deleteData(session, new DBSAttributeBase[0], Mockito.mock(DBCExecutionSource.class)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "RENAME TO test.dest",
        "ADD COLUMN c DECIMAL(10,2), RENAME TO test.dest",
        "RENAME COLUMN a TO c, RENAME TO test.dest"
    })
    void refreshesIndexAndRenameOnTheOwningTable(@NotNull String actions) throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableCache();
        var original = createTable(context, "t");
        var other = createTable(context, "other");
        var changed = applyStatement(context, "DROP INDEX uk ON test.t", true).getFirst();
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertSame(changed, tables.resolveTemporaryTable(metadata("t")));
        var rename = new SQLQuery(null, "ALTER TABLE test.t " + actions);
        var renamed = applyStatement(context, rename, true).getFirst();
        Assertions.assertNull(tables.resolveTemporaryTable(metadata("t")));
        Assertions.assertFalse(changed.isCurrentTemporaryTable());
        Assertions.assertSame(renamed, tables.resolveTemporaryTable(metadata("dest")));
        Assertions.assertTrue(other.isCurrentTemporaryTable());
    }

    @Test
    void renamingAnIndexOnlyRefreshesItsTable() {
        var context = createContext();
        var tables = context.getTemporaryTableCache();
        var original = createTable(context, "t");
        var query = new SQLQuery(null, "ALTER TABLE test.t RENAME INDEX old_idx TO new_idx");
        query.setFirstKeyword("ALTER");
        var refreshed = applyStatement(context, query, true).getFirst();
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertSame(refreshed, tables.resolveTemporaryTable(metadata("t")));
        Assertions.assertNull(tables.resolveTemporaryTable(metadata("new_idx")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void standaloneRenameKeepsTheServerSpecificTemporaryTableBehavior(boolean mariaDB) {
        var context = createContext();
        var info = Mockito.mock(DBPDataSourceInfo.class);
        Mockito.when(info.getDatabaseProductVersion()).thenReturn(mariaDB ? "10.11.14-MariaDB" : "8.4.0");
        Mockito.when(context.getDataSource().getInfo()).thenReturn(info);
        var tables = context.getTemporaryTableCache();
        var original = createTable(context, "t");

        var targets = applyStatement(context, "RENAME TABLE test.t TO test.dest", true);
        if (mariaDB) {
            Assertions.assertNull(tables.resolveTemporaryTable(metadata("t")));
            Assertions.assertSame(targets.getFirst(), tables.resolveTemporaryTable(metadata("dest")));
        } else {
            Assertions.assertTrue(targets.isEmpty());
            Assertions.assertSame(original, tables.resolveTemporaryTable(metadata("t")));
        }
    }

    @Test
    void failedPartialDropCannotLeaveTheOldGridWritable() throws Exception {
        var context = createContext();
        var original = createTable(context, "t");
        var targets = applyStatement(context, "DROP TEMPORARY TABLE test.t, missing", false);
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertTrue(targets.getFirst().getConstraints(new VoidProgressMonitor()).isEmpty());
    }

    @Test
    void resolvesUnqualifiedDdlAfterUseAndPreservesIfNotExists() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableCache();
        applyStatement(context, "USE test", true);
        var query = new SQLQuery(null, "CREATE TEMPORARY TABLE IF NOT EXISTS t(id INT PRIMARY KEY)");
        var original = applyStatement(context, query, true).getFirst();
        Assertions.assertSame(original, applyStatement(context, query, true).getFirst());
        Assertions.assertSame(original, tables.resolveTemporaryTable(metadata("t")));
    }

    @Test
    void rechecksTheGridKeyBeforeUpdateAndDelete() throws Exception {
        var context = createContext();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        MySQLTemporaryTable table = createTable(context, "temp_table");
        String tableName = table.getFullyQualifiedName(DBPEvaluationContext.DML);
        JDBCResultSet definition = queryResult(session, "SHOW CREATE TABLE " + tableName);
        Mockito.when(definition.next()).thenReturn(true);
        Mockito.when(definition.getString(2)).thenReturn("CREATE TEMPORARY TABLE `temp_table` (...)");
        JDBCResultSet indexes = queryResult(session, "SHOW INDEX FROM " + tableName + " WHERE Non_unique = 0");
        MySQLTableColumn id = new MySQLTableColumn(table);
        id.setName("id");
        DBDAttributeBindingMeta alias = Mockito.mock(DBDAttributeBindingMeta.class);
        Mockito.when(alias.getName()).thenReturn("grid_alias");
        Mockito.when(alias.getEntityAttribute()).thenReturn(id);
        DBSAttributeBase[] gridKey = { alias };
        DBCExecutionSource source = Mockito.mock(DBCExecutionSource.class);

        // The procedure dropped the primary key without notifying the editor.
        Assertions.assertThrows(DBCException.class, () -> table.updateData(session, gridKey, gridKey, null, source));
        Assertions.assertThrows(DBCException.class, () -> table.deleteData(session, gridKey, source));

        // A replacement composite key or a nullable unique index does not guarantee uniqueness of id.
        Mockito.when(indexes.next()).thenReturn(true, true, false, true, false, true, false);
        Mockito.when(indexes.getString("Key_name")).thenReturn("uk");
        Mockito.when(indexes.getString("Null")).thenReturn("", "", "YES", "");
        Mockito.when(indexes.getString("Column_name")).thenReturn("id", "payload", "id");
        Mockito.when(indexes.getInt("Seq_in_index")).thenReturn(1, 2, 1, 1);
        Assertions.assertThrows(DBCException.class, () -> table.deleteData(session, gridKey, source));
        Assertions.assertThrows(DBCException.class, () -> table.deleteData(session, gridKey, source));
        try (var batch = table.deleteData(session, gridKey, source)) {
            Assertions.assertNotNull(batch);
        }
    }

    @NotNull
    private static JDBCResultSet queryResult(@NotNull JDBCSession session, @NotNull String sql) throws Exception {
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.prepareStatement(sql)).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(result);
        return result;
    }

    @Test
    void populatesEnumAndSetMembersFromFullType() throws Exception {
        MySQLTableColumn column = new MySQLTableColumn(Mockito.mock(MySQLTable.class));
        column.loadEnumValues("enum('first','second','it''s')");
        Assertions.assertEquals(List.of("first", "second", "it's"), column.getEnumValues());
        Assertions.assertTrue(column.isTypeEnum());
        column.loadEnumValues("set('one','two')");
        Assertions.assertEquals(List.of("one", "two"), column.getEnumValues());
        Assertions.assertTrue(column.isTypeSet());
    }

    @Test
    void usesCompleteNonNullableUniqueKeysAsRowIdentifiers() throws Exception {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        MySQLTemporaryTable table = createTable(createContext(), "temp_table");
        MySQLTableColumn first = new MySQLTableColumn(table);
        first.setName("first");
        first.setRequired(true);
        MySQLTableColumn second = new MySQLTableColumn(table);
        second.setName("second");
        second.setRequired(true);
        MySQLTableColumn nullable = new MySQLTableColumn(table);
        nullable.setName("nullable");
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.prepareStatement("SHOW INDEX FROM temp_table WHERE Non_unique = 0")).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(result);
        Mockito.when(result.next()).thenReturn(true, true, true, true, true, true, false);
        Mockito.when(result.getString("Null")).thenReturn("");
        Mockito.when(result.getString("Key_name")).thenReturn("valid", "valid", "nullable", "nullable", "functional", "functional");
        Mockito.when(result.getString("Column_name")).thenReturn("second", "first", "first", "nullable", "first", null);
        Mockito.when(result.getInt("Seq_in_index")).thenReturn(2, 1, 1, 2, 1, 2);

        List<MySQLTableConstraint> keys = table.readKeys(session, "temp_table", List.of(first, second, nullable));
        Assertions.assertEquals(1, keys.size());
        MySQLTableConstraint key = keys.getFirst();
        Assertions.assertEquals(DBSEntityConstraintType.UNIQUE_KEY, key.getConstraintType());
        Assertions.assertEquals(List.of(first, second), key.getAttributeReferences(null).stream().map(ref -> ref.getAttribute()).toList());
        Assertions.assertTrue(DBUtils.isIdentifierConstraint(new VoidProgressMonitor(), key));
    }

    @NotNull
    private static MySQLTemporaryTable createTable(@NotNull MySQLExecutionContext context, @NotNull String name) {
        return applyStatement(context, "CREATE TEMPORARY TABLE test." + name + "(id INT)", true).getFirst();
    }

    @NotNull
    private static List<MySQLTemporaryTable> applyStatement(
        @NotNull MySQLExecutionContext context, @NotNull String sql, boolean successful
    ) {
        var query = new SQLQuery(null, sql);
        query.setEndsWithDelimiter(false);
        return applyStatement(context, query, successful);
    }

    @NotNull
    private static List<MySQLTemporaryTable> applyStatement(
        @NotNull MySQLExecutionContext context, @NotNull SQLQuery query, boolean successful
    ) {
        var dataSource = context.getDataSource();
        var dialect = dataSource.getSQLDialect();
        var preferences = DBWorkbench.getPlatform().getPreferenceStore();
        var syntax = new SQLSyntaxManager(preferences);
        syntax.init(dialect, preferences);
        var operations = SQLObjectOperationRecognizer.analyzeSessionStatements(dataSource, dialect, syntax, query).stream()
            .flatMap(statement -> statement.sessionOperations().stream()).toList();
        return context.getTemporaryTableCache().applySessionOperations(operations, successful);
    }

    @NotNull
    private TestExecutionContext createContext() {
        MySQLDataSource source = Mockito.mock(MySQLDataSource.class);
        Mockito.when(source.getSQLDialect()).thenReturn(new MySQLDialect());
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(source.getContainer()).thenReturn(container);
        Mockito.when(container.getDriver()).thenReturn(Mockito.mock(DBPDriver.class));
        MySQLCatalog catalog = Mockito.mock(MySQLCatalog.class);
        Mockito.when(catalog.getName()).thenReturn("test");
        Mockito.when(catalog.getDataSource()).thenReturn(source);
        Mockito.when(source.getCatalog("test")).thenReturn(catalog);
        JDBCRemoteInstance instance = Mockito.mock(JDBCRemoteInstance.class);
        Mockito.when(instance.getDataSource()).thenReturn(source);
        return new TestExecutionContext(instance);
    }

    private static final class TestExecutionContext extends MySQLExecutionContext {
        private Connection connection = Mockito.mock(Connection.class);
        private JDBCSession session;

        TestExecutionContext(@NotNull JDBCRemoteInstance instance) {
            super(instance, "Test");
        }

        @NotNull
        @Override
        public Connection getConnectionOrNull() {
            return connection;
        }

        @NotNull
        @Override
        public JDBCSession openSession(
            @NotNull DBRProgressMonitor monitor, @NotNull DBCExecutionPurpose purpose, @NotNull String title
        ) {
            return Objects.requireNonNull(session);
        }
    }

    private DBCEntityMetaData metadata(String name) {
        DBCEntityMetaData metadata = Mockito.mock(DBCEntityMetaData.class);
        Mockito.when(metadata.getCatalogName()).thenReturn("test");
        Mockito.when(metadata.getEntityName()).thenReturn(name);
        return metadata;
    }
}
