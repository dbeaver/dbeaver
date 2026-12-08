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
import org.jkiss.dbeaver.model.exec.DBCAttributeMetaData;
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCExecutionSource;
import org.jkiss.dbeaver.model.exec.DBCTemporaryTableManager;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.qm.QMUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.LocalCacheProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.struct.DBSAttributeBase;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.sql.Connection;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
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
    void resolvesTemporaryTablesOnlyInTheirOwningContext() throws Exception {
        var first = createContext();
        var second = createContext();
        var tables = first.getTemporaryTableManager();
        Assertions.assertSame(tables, DBUtils.getAdapter(DBCTemporaryTableManager.class, first));
        var session = Mockito.mock(JDBCSession.class);
        var name = List.of("test", "t");
        var table = tables.registerTemporaryTable(session, name, false);
        var otherSession = Mockito.mock(JDBCSession.class);
        var other = second.getTemporaryTableManager().registerTemporaryTable(otherSession, name, false);
        var monitor = new VoidProgressMonitor();

        Assertions.assertNotSame(table, other);
        Assertions.assertSame(table, DBUtils.getEntityFromMetaData(monitor, first, metadata("t")));
        Assertions.assertSame(first, first.getAdapter(DBCTransactionManager.class));
        first.disconnect(false);
        Assertions.assertFalse(table.isCurrentTemporaryTable());
        Assertions.assertNull(tables.findTemporaryTable(metadata("t")));
        Assertions.assertSame(other, DBUtils.getEntityFromMetaData(monitor, second, metadata("t")));
    }

    @Test
    void keepsExistingTableForIfNotExistsAndInvalidatesReplacements() throws Exception {
        var tables = createContext().getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        List<String> name = List.of("test", "temp_table");
        var original = tables.registerTemporaryTable(session, name, false);

        Assertions.assertSame(original, tables.registerTemporaryTable(session, name, true));
        Assertions.assertTrue(original.isCurrentTemporaryTable());
        Assertions.assertNotSame(original, tables.registerTemporaryTable(session, name, false));
        Assertions.assertFalse(original.isCurrentTemporaryTable());
    }

    @Test
    void movesRenamedTableToDestinationAndInvalidatesOldGrid() throws Exception {
        var tables = createContext().getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        var database = queryResult(session, "SELECT DATABASE()");
        Mockito.when(database.next()).thenReturn(true);
        Mockito.when(database.getString(1)).thenReturn("test");
        var source = List.of("other", "original");
        var original = tables.registerTemporaryTable(session, source, false);
        var renamed = tables.temporaryTableChanged(session, source, false, List.of("renamed"));

        Assertions.assertNull(tables.findTemporaryTable(metadata("original")));
        Assertions.assertSame(renamed, tables.findTemporaryTable(metadata("renamed")));
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertTrue(renamed.isCurrentTemporaryTable());
    }

    @Test
    void invalidatesOnlyTablesAffectedByTruncateOrPartialDrop() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        var session = Mockito.mock(JDBCSession.class);
        var name = List.of("test", "t");
        var original = tables.registerTemporaryTable(session, name, false);
        var other = tables.registerTemporaryTable(session, List.of("test", "other"), false);
        tables.handleSessionQuery(session, new SQLQuery(null, "USE test"), true, false, List.of());
        var truncate = new SQLQuery(context.getDataSource(), "/* cleanup */ TRUNCATE/* rows */TABLE `t`");
        truncate.setFirstKeyword("TABLE");
        tables.handleSessionQuery(session, truncate, true, true, List.of());
        var truncated = tables.findTemporaryTable(metadata("t"));
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertTrue(truncated.isRefreshPending());
        var drop = new SQLQuery(null, "DROP TEMPORARY TABLE `t`, missing");
        tables.handleSessionQuery(session, drop, false, false, List.of(
            new SQLObjectOperation(SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.TABLE, List.of("`t`")),
            new SQLObjectOperation(SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.TABLE, List.of("missing"))
        ));
        Assertions.assertFalse(truncated.isCurrentTemporaryTable());
        var current = tables.registerTemporaryTable(session, name, true);
        Assertions.assertTrue(current.isCurrentTemporaryTable());
        Assertions.assertTrue(other.isCurrentTemporaryTable());
        Mockito.verifyNoInteractions(session);
    }

    @Test
    void failedMariaDbReplaceInvalidatesTheOldGridBeforeIfNotExists() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        var session = Mockito.mock(JDBCSession.class);
        var info = Mockito.mock(DBPDataSourceInfo.class);
        Mockito.when(context.getDataSource().getInfo()).thenReturn(info);
        Mockito.when(info.getDatabaseProductVersion()).thenReturn("10.9.8-MariaDB");
        var name = List.of("test", "t");
        var original = tables.registerTemporaryTable(session, name, false);
        var other = tables.registerTemporaryTable(session, List.of("test", "other"), false);
        var create = new SQLObjectOperation(SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.TABLE, name, true);
        tables.handleSessionQuery(session, new SQLQuery(null, "CREATE TEMPORARY TABLE test.t (id INT)"), false, true, List.of(create));
        Assertions.assertTrue(original.isCurrentTemporaryTable());

        var replace = new SQLQuery(null, "#\nCrEaTe/* old */OR # comment\r\nREPLACE -- comment\nTEMPORARY TABLE test.t (id INT)");
        var targets = tables.handleSessionQuery(session, replace, false, false, List.of(create)).tables();
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertEquals(List.of(tables.registerTemporaryTable(session, name, true)), targets);
        Assertions.assertTrue(other.isCurrentTemporaryTable());
        Mockito.verifyNoInteractions(session);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void loadsAnInvisibleKeyWithAQuotedColumnName(boolean createdByProcedure) throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        var session = Mockito.mock(JDBCSession.class);
        var monitor = new VoidProgressMonitor();
        context.session = session;
        var table = tables.registerTemporaryTable(session, List.of("test", "t"), false);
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
        var bindingMeta = Mockito.mock(DBCAttributeMetaData.class);
        Mockito.when(bindingMeta.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        var binding = new DBDAttributeBindingMeta(null, session, bindingMeta);
        binding.deferTemporaryColumn(table, "k`id");
        if (createdByProcedure) {
            tables.clear();
            tables.handleSessionQuery(session, new SQLQuery(null, "CALL make_t()"), true, true, List.of());
            table = (MySQLTemporaryTable) tables.resolveTemporaryTable(monitor, metadata("t"));
            Assertions.assertNotNull(table);
            Assertions.assertFalse(binding.bindTemporaryColumn(monitor, table));
        } else {
            Assertions.assertTrue(table.refreshTemporaryMetadata(monitor));
            Assertions.assertTrue(binding.bindTemporaryColumn(monitor, table));
            Assertions.assertSame(table.getAttribute(monitor, "k`id"), binding.getEntityAttribute());
        }
        Assertions.assertEquals("7", table.getAttribute(monitor, "v").getDefaultValue());
        Assertions.assertNull(table.getAttribute(monitor, "k`id").getDefaultValue());
        Assertions.assertSame(table.getAttribute(monitor, "k`id"),
            table.getConstraints(monitor).getFirst().getAttributeReferences(monitor).getFirst().getAttribute());
    }

    @Test
    void probesUnknownResultTablesOnlyWhenAllowed() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        context.session = Mockito.mock(JDBCSession.class);
        var monitor = new VoidProgressMonitor();
        var call = new SQLQuery(null, "CALL make_t()");
        var meta = metadata("t");
        tables.handleSessionQuery(context.session, call, true, false, List.of());
        Assertions.assertNull(tables.resolveTemporaryTable(monitor, meta));
        tables.handleSessionQuery(context.session, call, true, true, List.of());
        Assertions.assertNull(tables.resolveTemporaryTable(new LocalCacheProgressMonitor(monitor), meta));
        Mockito.verifyNoInteractions(context.session);

        var definition = Mockito.mock(JDBCPreparedStatement.class);
        var rows = Mockito.mock(JDBCResultSet.class);
        Mockito.when(context.session.prepareStatement(Mockito.startsWith("SHOW CREATE TABLE"))).thenReturn(definition);
        Mockito.when(definition.executeQuery()).thenReturn(rows);
        Mockito.when(rows.next()).thenReturn(true);
        Mockito.when(rows.getString(2)).thenReturn("CREATE TABLE t (id INT)");
        Assertions.assertNull(tables.resolveTemporaryTable(monitor, meta));
        Assertions.assertNull(tables.resolveTemporaryTable(monitor, meta));
        Mockito.verify(definition).executeQuery();
    }

    @Test
    void rejectsOldGridWritesAfterKeyChanges() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        List<String> name = List.of("test", "temp_table");
        MySQLTemporaryTable original = tables.registerTemporaryTable(session, name, false);
        var other = tables.registerTemporaryTable(session, List.of("test", "other"), false);
        var changed = tables.temporaryTableChanged(session, name, false, List.of());

        Assertions.assertNotSame(original, changed);
        Assertions.assertSame(changed, tables.findTemporaryTable(metadata("temp_table")));
        Assertions.assertSame(other, tables.findTemporaryTable(metadata("other")));
        Assertions.assertTrue(changed.getConstraints(new VoidProgressMonitor()).isEmpty());
        Assertions.assertThrows(DBCException.class, () -> original.deleteData(
            session, new DBSAttributeBase[0], Mockito.mock(DBCExecutionSource.class)
        ));
    }

    @Test
    void invalidatesTemporaryMetadataRefreshTargetsAcrossAlterAndDrop() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        List<String> name = List.of("test", "temp_table");
        var original = tables.registerTemporaryTable(session, name, false);
        var other = tables.registerTemporaryTable(session, List.of("test", "other"), false);
        var altered = tables.temporaryTableChanged(session, name, false, List.of());

        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertTrue(altered.isCurrentTemporaryTable());
        tables.temporaryTableChanged(session, name, true, List.of());
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertFalse(altered.isCurrentTemporaryTable());
        Assertions.assertTrue(other.isCurrentTemporaryTable());

        context.connection = Mockito.mock(Connection.class);
        Assertions.assertFalse(other.isCurrentTemporaryTable());
    }

    @Test
    void tracksUnqualifiedDdlWithoutChangingSessionDiagnostics() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        SQLQuery use = new SQLQuery(context.getDataSource(), "USE `test`");
        tables.handleSessionQuery(session, use, true, false, List.of());
        Mockito.doReturn(context.getDataSource()).when(session).getDataSource();
        var create = new SQLObjectOperation(
            SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.TABLE, List.of("temp_table"), true
        );
        var table = tables.handleSessionQuery(session, new SQLQuery(null, "CREATE TEMPORARY TABLE temp_table(id INT)"),
            true, false, List.of(create)).tables().getFirst();

        Assertions.assertNotNull(table);
        Assertions.assertSame(table, tables.findTemporaryTable(metadata("temp_table")));
        var alter = new SQLObjectOperation(SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.TABLE, List.of("permanent"));
        Assertions.assertEquals(List.of(alter), tables.handleSessionQuery(session, new SQLQuery(null, "ALTER TABLE permanent ADD c INT"),
            true, false, List.of(alter)).navigatorOperations());
        Mockito.verify(session, Mockito.never()).prepareStatement(Mockito.anyString());
    }

    @Test
    void keepsBothStandaloneRenameTargetsOnTheNavigatorPath() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        List<String> source = List.of("test", "original");
        List<String> destination = List.of("other_db", "renamed");
        var shadow = tables.registerTemporaryTable(session, source, false);

        Mockito.doReturn(context.getDataSource()).when(session).getDataSource();
        var info = Mockito.mock(DBPDataSourceInfo.class);
        Mockito.when(context.getDataSource().getInfo()).thenReturn(info);
        Mockito.when(info.getDatabaseProductVersion()).thenReturn("8.4.0");

        var rename = SQLObjectOperation.renameTable(source, destination);
        var query = new SQLQuery(null, "RENAME TABLE test.original TO other_db.renamed");
        Assertions.assertEquals(List.of(rename), tables.handleSessionQuery(session, query, true, true, List.of(rename)).navigatorOperations());
        Assertions.assertSame(shadow, tables.findTemporaryTable(metadata("original")));
    }

    @Test
    void tracksStandaloneRenameOnMariaDBWithoutUsingPermanentTableMetadata() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.doReturn(context.getDataSource()).when(session).getDataSource();
        var info = Mockito.mock(DBPDataSourceInfo.class);
        Mockito.when(context.getDataSource().getInfo()).thenReturn(info);
        Mockito.when(info.getDatabaseProductVersion()).thenReturn("10.9.8-MariaDB");
        tables.handleSessionQuery(session, new SQLQuery(null, "USE test"), true, false, List.of());
        var original = tables.registerTemporaryTable(session, List.of("test", "original"), false);

        var rename = SQLObjectOperation.renameTable(List.of("original"), List.of("moved"));
        var moved = tables.handleSessionQuery(session, new SQLQuery(null, "RENAME TABLE original TO moved"),
            true, false, List.of(rename)).tables().getFirst();

        Assertions.assertNotNull(moved);
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertSame(moved, tables.findTemporaryTable(metadata("moved")));
        Mockito.verify(session, Mockito.never()).prepareStatement(Mockito.anyString());
    }

    @Test
    void fallsBackToNavigatorRefreshWhenTemporaryTableLookupFails() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        Mockito.doReturn(context.getDataSource()).when(session).getDataSource();
        List<String> name = List.of("permanent");
        tables.registerTemporaryTable(session, List.of("test", "other"), false);
        Mockito.when(session.prepareStatement("SELECT DATABASE()")).thenThrow(new SQLException("Catalog lookup failed"));

        var alter = new SQLObjectOperation(SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.TABLE, name);
        var changes = tables.handleSessionQuery(session, new SQLQuery(null, "ALTER TABLE permanent ADD c INT"), true, true, List.of(alter));
        Assertions.assertEquals(List.of(alter), changes.navigatorOperations());
        Mockito.verify(session).prepareStatement("SELECT DATABASE()");
    }

    @ParameterizedTest
    @CsvSource({
        "/* test */ call replace_table(), false",
        "BEGIN NOT ATOMIC CREATE OR REPLACE TEMPORARY TABLE t(id INT PRIMARY KEY); END, true",
        "SET /* scoped */ STATEMENT max_statement_time=10 FOR CREATE OR REPLACE TEMPORARY TABLE t(id INT PRIMARY KEY), true"
    })
    void invalidatesGridBeforeWritingToAReplacementWithTheSameKey(@NotNull String sql, boolean successful) throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        MySQLTemporaryTable original = tables.registerTemporaryTable(session, List.of("test", "t"), false);
        for (String unrelated : List.of("SET @v='CALL p()'", "SET statement_timeout=1", "SELECT 'SET STATEMENT'", "SET")) {
            tables.handleSessionQuery(session, new SQLQuery(null, unrelated), true, true, List.of());
        }
        Assertions.assertTrue(original.isCurrentTemporaryTable());
        tables.handleSessionQuery(session, new SQLQuery(null, sql), successful, true, List.of());
        Assertions.assertFalse(original.isCurrentTemporaryTable());
        Assertions.assertTrue(tables.findTemporaryTable(metadata("t")).isRefreshPending());
        Assertions.assertThrows(DBCException.class, () -> original.updateData(
            session, new DBSAttributeBase[0], new DBSAttributeBase[0], null, Mockito.mock(DBCExecutionSource.class)
        ));
        Mockito.verify(session, Mockito.never()).prepareStatement(Mockito.anyString());
    }

    @Test
    void routesDropToNavigatorOnlyWhenTemporaryIdentityIsUnknown() throws Exception {
        var tables = createContext().getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        List<String> name = List.of("test", "t");
        var known = tables.registerTemporaryTable(session, name, false);
        Assertions.assertSame(known, tables.temporaryTableChanged(session, name, true, List.of()));
        tables.registerTemporaryTable(session, name, false);
        tables.handleSessionQuery(session, new SQLQuery(null, "CALL remove_shadow()"), true, false, List.of());
        Assertions.assertNull(tables.temporaryTableChanged(session, name, true, List.of()));
        Mockito.verifyNoInteractions(session);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsNavigatorRefreshForUnverifiedAlterOrRename(boolean rename) throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        context.session = Mockito.mock(JDBCSession.class);
        var source = List.of("test", "t");
        var operation = new SQLObjectOperation(rename ? SQLObjectOperation.Operation.RENAME : SQLObjectOperation.Operation.ALTER,
            SQLObjectOperation.ObjectKind.TABLE, source, false, false, rename ? List.of("test", "moved") : List.of());
        tables.registerTemporaryTable(context.session, source, false);
        tables.handleSessionQuery(context.session, new SQLQuery(null, "CALL remove_shadow()"), true, false, List.of());
        var changes = tables.handleSessionQuery(context.session,
            new SQLQuery(null, rename ? "ALTER TABLE test.t RENAME TO test.moved" : "ALTER TABLE test.t ADD c INT"),
            true, false, List.of(operation));
        Assertions.assertEquals(List.of(operation), changes.navigatorOperations());
        var table = (MySQLTemporaryTable) changes.tables().getFirst();
        var result = queryResult(context.session, "SHOW CREATE TABLE " + table.getFullyQualifiedName(DBPEvaluationContext.DML));
        Mockito.when(result.next()).thenReturn(true);
        Mockito.when(result.getString(2)).thenReturn("CREATE TABLE t (...)");
        Assertions.assertNull(tables.resolveTemporaryTable(new VoidProgressMonitor(), metadata(table.getName())));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void forgetsOnlyTheConfirmedPermanentTable(boolean refreshOnLookup) throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        var monitor = new VoidProgressMonitor();
        context.session = session;
        MySQLTemporaryTable original = tables.registerTemporaryTable(session, List.of("test", "t"), false);
        tables.registerTemporaryTable(session, List.of("test", "other"), false);
        tables.handleSessionQuery(session, new SQLQuery(null, "EXECUTE drop_shadow"), true, refreshOnLookup, List.of());
        JDBCResultSet result = queryResult(session, "SHOW CREATE TABLE " + original.getFullyQualifiedName(DBPEvaluationContext.DML));
        Mockito.when(result.next()).thenReturn(true);
        Mockito.when(result.getString(2)).thenReturn("CREATE TABLE t (id INT PRIMARY KEY)");
        Assertions.assertNull(tables.resolveTemporaryTable(monitor, metadata("t")));
        Assertions.assertNull(tables.findTemporaryTable(metadata("t")));
        Assertions.assertNotNull(tables.findTemporaryTable(metadata("other")));
        Assertions.assertNull(tables.temporaryTableChanged(session, List.of("test", "t"), true, List.of()));
    }

    @Test
    void verifiesSurvivingTableOnceWithoutLoadingKeysBeforeConsent() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        var session = Mockito.mock(JDBCSession.class);
        var monitor = new VoidProgressMonitor();
        context.session = session;
        tables.registerTemporaryTable(session, List.of("test", "t"), false);
        tables.handleSessionQuery(session, new SQLQuery(null, "CALL keep_shadow()"), true, false, List.of());
        var table = tables.findTemporaryTable(metadata("t"));
        String sql = "SHOW CREATE TABLE " + table.getFullyQualifiedName(DBPEvaluationContext.DML);
        var result = queryResult(session, sql);
        Mockito.when(result.next()).thenReturn(true);
        Mockito.when(result.getString(2)).thenReturn("CREATE TEMPORARY TABLE t (id INT PRIMARY KEY)");

        Assertions.assertSame(table, tables.resolveTemporaryTable(monitor, metadata("t")));
        Assertions.assertSame(table, tables.resolveTemporaryTable(monitor, metadata("t")));
        Assertions.assertTrue(table.getConstraints(monitor).isEmpty());
        Mockito.verify(session).prepareStatement(sql);
    }

    @Test
    void rechecksTheGridKeyBeforeUpdateAndDelete() throws Exception {
        var context = createContext();
        var tables = context.getTemporaryTableManager();
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getExecutionContext()).thenReturn(context);
        MySQLTemporaryTable table = tables.registerTemporaryTable(session, List.of("test", "temp_table"), false);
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
        MySQLTemporaryTable table = createContext().getTemporaryTableManager()
            .registerTemporaryTable(session, List.of("test", "temp_table"), false);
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
