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
package org.jkiss.dbeaver.model.ai.functions;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDialect;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.ai.AIContextSettingsDataSource;
import org.jkiss.dbeaver.model.ai.AIDatabaseScope;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionType;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCStatistics;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.struct.DBSAlias;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityContainer;
import org.jkiss.dbeaver.model.struct.DBSEntityType;
import org.jkiss.dbeaver.model.struct.DBSEntityTypeMapping;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedure;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureContainer;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.model.struct.rdb.DBSSequence;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndex;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferProcessorDescriptor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public class SQLExecutionFunctionsTest extends DBeaverUnitTest {

    @Test
    void acceptsExplicitRowLimit() {
        Assertions.assertDoesNotThrow(() -> new ExecuteDQLFunction().parseMaxRows(
            Map.of(ExecuteDQLFunction.MAX_ROWS_PARAM, 7)));
    }

    @Test
    void acceptsRowLimitDeserializedFromToolCall() {
        Map<String, Object> arguments = JSONUtils.GSON.fromJson("{\"maxRows\":7}", JSONUtils.MAP_TYPE_TOKEN);
        Assertions.assertInstanceOf(Double.class, arguments.get(ExecuteDQLFunction.MAX_ROWS_PARAM));
        Assertions.assertDoesNotThrow(() -> new ExecuteDQLFunction().parseMaxRows(arguments));
    }

    @Test
    void acceptsOmittedRowLimit() {
        Assertions.assertDoesNotThrow(() -> new ExecuteDQLFunction().parseMaxRows(Map.of()));
    }

    @ParameterizedTest(name = "rejects maxRows={0} before executing SQL")
    @MethodSource("invalidRowLimits")
    void rejectsInvalidRowLimitsBeforeExecutingSql(@NotNull Object value) {
        AIFunctionContext context = Mockito.mock(AIFunctionContext.class);
        Assertions.assertThrows(DBException.class,
            () -> new ExecuteDQLFunction().callFunction(context, Map.of(ExecuteDQLFunction.MAX_ROWS_PARAM, value)));
    }

    @NotNull
    private static Stream<Object> invalidRowLimits() {
        return Stream.of("1.5", "2147483648", "bad", 7.5, 2147483648.0, -1, 0);
    }

    @Test
    void dialectCanRejectParsedStatementsForTheSelectedTool() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        DBException rejection = new DBException("SQL tool requires SQL input");
        String statement = "SELECT 2";
        BasicSQLDialect dialect = Mockito.spy(BasicSQLDialect.INSTANCE);
        Mockito.doThrow(rejection).when(dialect).validateSQLToolStatement(statement, SQLQueryCategory.DQL);
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(dialect);

        Assertions.assertSame(rejection, Assertions.assertThrows(DBException.class,
            () -> fixture.verifyQueries(new ExecuteDQLFunction(), statement)));
        fixture.verifyQueries(new ExecuteDQLFunction(), "SELECT 1");
    }

    @Test
    void dataReadingDenialStopsSqlBeforeOpeningAnExecutionContext() {
        DBPDataSourceContainer connection = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(connection.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS)).thenReturn(true);
        Mockito.when(connection.getExtensionModel(
            Mockito.eq(AIContextSettingsDataSource.AI_DS_EXTENSION), Mockito.any()))
            .thenAnswer(invocation -> JSONUtils.convertMapToObject(
                Map.of("dataReadingAllowed", false), invocation.getArgument(1)));
        DBSLogicalDataSource dataSource = Mockito.mock(DBSLogicalDataSource.class);
        Mockito.when(dataSource.getDataSourceContainer()).thenReturn(connection);
        AIDatabaseContext databaseContext = Mockito.mock(AIDatabaseContext.class);
        Mockito.when(databaseContext.getDataSource()).thenReturn(dataSource);
        AIFunctionContext context = Mockito.mock(AIFunctionContext.class);
        Mockito.when(context.getContext()).thenReturn(databaseContext);
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        DBException error = Assertions.assertThrows(DBException.class, () -> function.executeQueries(
            context, Map.of(ExecuteSQLFunction.SQL_PARAM, "SELECT * FROM orders"), Mockito.mock(DataTransferProcessorDescriptor.class), 10));
        Assertions.assertEquals("Data reading with AI is disabled for this connection", error.getMessage());
        Mockito.verify(databaseContext, Mockito.never()).getExecutionContext();
    }

    @Test
    void connectionScriptRestrictionStopsEverySqlFunctionBeforeOpeningAContext() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.connection.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS)).thenReturn(false);
        for (ExecuteSQLFunction function : List.of(
            new ExecuteDQLFunction(), new ExecuteDMLFunction(), new ExecuteDDLFunction(), new ExecuteDCLFunction()
        )) {
            DBException error = Assertions.assertThrows(DBException.class,
                () -> function.executeQueries(fixture.context, Map.of(ExecuteSQLFunction.SQL_PARAM, "SELECT 1"), null, 0));
            Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
        }
        Mockito.verify(fixture.databaseContext, Mockito.never()).getExecutionContext();
        Mockito.when(fixture.connection.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS)).thenReturn(true);
        DBException error = Assertions.assertThrows(DBException.class,
            () -> new ExecuteDQLFunction().executeQueries(fixture.context, Map.of(), null, 0));
        Assertions.assertEquals("Parameter 'sqlQuery' not specified", error.getMessage());
    }

    @Test
    void dataEditRestrictionStopsDmlButAllowsReads() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.connection.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EDIT_DATA)).thenReturn(false);
        DBException error = Assertions.assertThrows(DBException.class,
            () -> new ExecuteDMLFunction().callFunction(fixture.context, Map.of(ExecuteSQLFunction.SQL_PARAM,
                "UPDATE public.orders SET id = 1")));
        Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
        Mockito.verify(fixture.databaseContext, Mockito.never()).getExecutionContext();
        fixture.verifyQueries(new ExecuteDQLFunction(), "SELECT * FROM public.orders");
        Mockito.when(fixture.connection.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EDIT_DATA)).thenReturn(true);
        error = Assertions.assertThrows(DBException.class,
            () -> new ExecuteDMLFunction().callFunction(fixture.context, Map.of()));
        Assertions.assertEquals("Parameter 'sqlQuery' not specified", error.getMessage());
    }

    @Test
    void structureEditRestrictionStopsDdlButAllowsDataChanges() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.connection.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EDIT_METADATA)).thenReturn(false);
        DBException error = Assertions.assertThrows(DBException.class,
            () -> new ExecuteDDLFunction().callFunction(fixture.context, Map.of(ExecuteSQLFunction.SQL_PARAM,
                "ALTER TABLE public.orders ADD amount integer")));
        Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
        Mockito.verify(fixture.databaseContext, Mockito.never()).getExecutionContext();
        fixture.verifyQueries(new ExecuteDQLFunction(), "SELECT * FROM public.orders");
        error = Assertions.assertThrows(DBException.class,
            () -> new ExecuteDMLFunction().callFunction(fixture.context, Map.of()));
        Assertions.assertEquals("Parameter 'sqlQuery' not specified", error.getMessage());
    }

    @Test
    void chatRejectsRestrictedScriptsBeforeAskingForConfirmation() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        DBPPlatformUI platformUI = Mockito.mock(DBPPlatformUI.class);
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatformUI).thenReturn(platformUI);
            Map<DBPDataSourcePermission, String> restricted = Map.of(
                DBPDataSourcePermission.PERMISSION_EDIT_DATA, "UPDATE public.orders SET id = 1",
                DBPDataSourcePermission.PERMISSION_EDIT_METADATA, "CREATE TABLE public.copied (id integer)",
                DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS, "SELECT 1");
            for (var entry : restricted.entrySet()) {
                Mockito.when(fixture.connection.hasModifyPermission(entry.getKey())).thenReturn(false);
                Assertions.assertFalse(AIUtils.confirmExecutionIfNeeded(fixture.dataSource,
                    List.of(new SQLQuery(null, "SELECT 1"), new SQLQuery(null, entry.getValue())), false));
                Mockito.when(fixture.connection.hasModifyPermission(entry.getKey())).thenReturn(true);
            }
            workbench.verify(DBWorkbench::getPlatform, Mockito.never());
            Mockito.verify(platformUI, Mockito.times(3)).showError(Mockito.any(), Mockito.isNull(), Mockito.isA(DBException.class));
        }
    }

    @Test
    void chatUsesExistingQueryModelAndRejectsUnclassifiedExecutionWhenEditingIsRestricted() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        for (DBPDataSourcePermission permission : List.of(
            DBPDataSourcePermission.PERMISSION_EDIT_DATA, DBPDataSourcePermission.PERMISSION_EDIT_METADATA
        )) {
            Mockito.when(fixture.connection.hasModifyPermission(permission)).thenReturn(false);
            AIUtils.checkQueryPermissions(fixture.connection, List.of(new SQLQuery(null, "SELECT * FROM public.orders")));
            String allowed = permission == DBPDataSourcePermission.PERMISSION_EDIT_DATA
                ? "CREATE TABLE public.copied (id integer)" : "UPDATE public.orders SET id = 1";
            AIUtils.checkQueryPermissions(fixture.connection, List.of(new SQLQuery(null, allowed)));
            for (String sql : List.of("CALL public.refresh_orders()",
                "WITH changed AS (DELETE FROM public.orders RETURNING *) SELECT * FROM changed",
                "SELECT * INTO public.copied FROM public.orders")) {
                Assertions.assertThrows(DBException.class,
                    () -> AIUtils.checkQueryPermissions(fixture.connection, List.of(new SQLQuery(null, sql))));
            }
            Assertions.assertThrows(DBException.class,
                () -> AIUtils.checkQueryPermissions(fixture.connection, List.of(Mockito.mock(SQLScriptElement.class))));
            Mockito.when(fixture.connection.hasModifyPermission(permission)).thenReturn(true);
        }
        AIUtils.checkQueryPermissions(fixture.connection, List.of(new SQLQuery(null, "CALL public.refresh_orders()")));
    }

    @Test
    void readOnlyConnectionRejectsMutationsBeforeCheckingScopeButAllowsReads() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.connection.isConnectionReadOnly()).thenReturn(true);
        fixture.verifyQueries(new ExecuteDQLFunction(), "SELECT 1", "SELECT 2");
        for (String sql : List.of("UPDATE private.orders SET id = 1", "CREATE TABLE private.copied (id integer)")) {
            DBException error = Assertions.assertThrows(DBException.class,
                () -> fixture.verifyQueries(new ExecuteDQLFunction(), "SELECT 1", sql));
            Assertions.assertEquals("SQL execution is restricted by read-only connection settings", error.getMessage());
        }
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        fixture.verifyQueries(new ExecuteDCLFunction(), "GRANT reporting TO reader");
        Mockito.when(fixture.connection.isConnectionReadOnly()).thenReturn(false);
        fixture.verifyQueries(new ExecuteDMLFunction(), "UPDATE public.orders SET id = 1");
    }

    @Test
    void verifiesAllReferencesEvenWhenOnlySomeResolve() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        SQLQuery query = Mockito.mock(SQLQuery.class);
        Mockito.when(query.getText()).thenReturn("SELECT * FROM public.orders");
        function.verifyQuery(fixture.context, fixture.executionContext, query);
        Mockito.verify(query, Mockito.never()).getStatement();
        fixture.assertRestricted(function, "SELECT * FROM public.orders JOIN public.missing ON 1=1");
        fixture.assertRestricted(function, "SELECT * FROM public.orders WHERE EXISTS (SELECT 1 FROM private.orders)");
        fixture.assertUnparseable(function, "SELECT * FROM public.orders JOIN");
        fixture.assertUnparseable(function, "SELECT * FROM public.orders; SELECT * FROM private.orders");
    }

    @Test
    void checksBothSynonymAndResolvedTarget() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        var root = (DBSObjectContainer) fixture.dataSource;
        var schema = (DBSSchema) root.getChild(fixture.context.getMonitor(), "public");
        var orders = schema.getChild(fixture.context.getMonitor(), "orders");
        var synonym = Mockito.mock(DBSAlias.class);
        Mockito.when(synonym.getName()).thenReturn("sales");
        Mockito.when(synonym.getDataSource()).thenReturn(fixture.dataSource);
        Mockito.when(synonym.getParentObject()).thenReturn(schema);
        Mockito.when(synonym.getTargetObject(fixture.context.getMonitor())).thenReturn(orders);
        Mockito.when(schema.getChild(Mockito.any(), Mockito.eq("sales"))).thenReturn(synonym);
        var function = new ExecuteDQLFunction();
        String sql = "SELECT * FROM public.sales";
        fixture.verify(function, sql);
        Mockito.verify(synonym, Mockito.times(1)).getTargetObject(fixture.context.getMonitor());
        Mockito.when(fixture.databaseContext.isObjectAllowed(orders)).thenReturn(false);
        fixture.assertRestricted(function, sql);
        Mockito.when(fixture.databaseContext.isObjectAllowed(orders)).thenReturn(true);
        Mockito.when(fixture.databaseContext.isObjectAllowed(synonym)).thenReturn(false);
        fixture.assertRestricted(function, sql);
    }

    @Test
    void dqlAcceptsOnlyReadOnlySelectStatements() throws Exception {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SELECT 1"));
        fixture.verify(function, "VALUES (1)");
        fixture.verify(function, "TABLE public.orders");
        fixture.verify(function, "SELECT * FROM public.orders");
        fixture.verify(function, "SELECT public.read_payroll()");
        fixture.verify(function, "SELECT * FROM public.read_payroll() AS payroll");
        fixture.verify(function, "WITH x AS (SELECT * FROM public.orders) SELECT * FROM x");
        fixture.verify(function, "WITH x AS (TABLE public.orders) SELECT * FROM x");
        fixture.assertRestricted(function, "WITH x AS (TABLE public.orders) SELECT * FROM x JOIN");
        for (String sql : List.of("INSERT INTO public.orders VALUES (1)", "SELECT * INTO public.copy FROM public.orders",
            "WITH x AS (DELETE FROM public.orders RETURNING *) SELECT * FROM x", "SELECT * FROM public.orders FOR UPDATE")) {
            fixture.assertRestricted(function, sql);
        }
        fixture.assertRestricted(function, "WITH x AS (SELECT * FROM private.orders) SELECT * FROM x");
        fixture.assertRestricted(function, "WITH x AS (TABLE private.orders) SELECT * FROM x");
        fixture.assertRestricted(function, "SELECT private.read_payroll()");
        fixture.assertRestricted(function, "SELECT * FROM private.read_payroll() AS payroll");
        fixture.assertRestricted(function, "SELECT public.orders()");
    }

    @Test
    void inlineExportsAllowAppendableFormatsAndRejectNonAppendableDocuments() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        DataTransferProcessorDescriptor processor = Mockito.mock(DataTransferProcessorDescriptor.class);
        Mockito.when(processor.getAIFormatId()).thenReturn("csv");
        Mockito.when(processor.isAppendable()).thenReturn(true);
        List<SQLQuery> queries = List.of(new SQLQuery(null, "SELECT 1"), new SQLQuery(null, "SELECT 2"));
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        Assertions.assertDoesNotThrow(() -> function.verifyQueries(fixture.context, fixture.executionContext, queries, processor));
        Mockito.when(processor.getAIFormatId()).thenReturn("json");
        Mockito.when(processor.isAppendable()).thenReturn(false);
        DBException error = Assertions.assertThrows(DBException.class,
            () -> function.verifyQueries(fixture.context, fixture.executionContext, queries, processor));
        Assertions.assertEquals("Format 'json' supports only one statement per call", error.getMessage());
        Mockito.verify(processor, Mockito.never()).getInstance();
        Assertions.assertDoesNotThrow(() -> new ExecuteDMLFunction().verifyQueries(fixture.context, fixture.executionContext,
            List.of(new SQLQuery(null, "UPDATE public.orders SET id=1"), new SQLQuery(null, "DELETE FROM public.orders")), null));
    }

    @Test
    void semanticChecksRejectOtherStatementTypesBeforeLookingUpScope() throws DBException {
        Map<ExecuteSQLFunction, String> mismatches = Map.of(
            new ExecuteDQLFunction(), "DELETE FROM public.orders",
            new ExecuteDMLFunction(), "SELECT * FROM public.orders",
            new ExecuteDDLFunction(), "UPDATE public.orders SET id=1",
            new ExecuteDCLFunction(), "DROP TABLE public.orders"
        );
        for (var entry : mismatches.entrySet()) {
            ExecuteSQLFunction function = entry.getKey();
            String sql = entry.getValue();
            ScopeFixture fixture = new ScopeFixture();
            fixture.assertRestricted(function, sql);
            Mockito.verifyNoInteractions(fixture.context);
            Mockito.verify((DBSObjectContainer) fixture.dataSource, Mockito.never()).getChild(Mockito.any(), Mockito.anyString());
        }
    }

    @Test
    void dmlVerifiesModificationTargetsAndReadSourcesSemantically() throws Exception {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDMLFunction function = new ExecuteDMLFunction();
        for (String sql : List.of("INSERT INTO public.orders (id) VALUES (1)", "UPDATE public.orders SET id=2",
            "DELETE FROM public.orders", "CALL public.refresh_orders()")) {
            Assertions.assertDoesNotThrow(() -> fixture.verify(function, sql), sql);
        }
        fixture.assertRestricted(function, "DELETE FROM private.orders");
        fixture.assertRestricted(function, "INSERT INTO public.orders (id) SELECT id FROM private.orders");
        fixture.verify(function, "INSERT INTO public.orders (id) SELECT id FROM public.read_payroll()");
        fixture.assertRestricted(function, "INSERT INTO public.orders (id) SELECT id FROM private.read_payroll()");
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "UPDATE public.orders SET id=2 FROM public.read_payroll() p"));
        fixture.assertRestricted(function, "UPDATE public.orders SET id=2 FROM private.read_payroll() p");
        fixture.assertRestricted(function, "UPDATE public.orders SET id=(SELECT max(id) FROM private.orders)");
        fixture.assertRestricted(function, "CALL public.refresh_orders(private.read_payroll())");
    }

    @Test
    void dmlResolvesCteSourcesWithoutTreatingAliasesAsPhysicalTables() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDMLFunction function = new ExecuteDMLFunction();
        Assertions.assertDoesNotThrow(() -> fixture.verify(function,
            "WITH recent AS (SELECT * FROM public.source) UPDATE public.orders SET id=recent.id FROM recent"));
        Assertions.assertDoesNotThrow(() -> fixture.verify(function,
            "WITH initial_rows AS (SELECT * FROM public.source), recent AS (SELECT * FROM initial_rows) "
                + "UPDATE public.orders SET id=recent.id FROM recent"));
        fixture.assertRestricted(function,
            "WITH recent AS (SELECT * FROM private.orders) UPDATE public.orders SET id=recent.id FROM recent");
        fixture.assertRestricted(function,
            "WITH recent AS (SELECT * FROM public.source) UPDATE private.orders SET id=recent.id FROM recent");
        fixture.assertRestricted(function,
            "WITH missing AS (SELECT * FROM public.source) UPDATE missing SET id=1");
    }

    @Test
    void ddlVerifiesDefinitionTargetsAndSemanticSources() throws Exception {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDDLFunction function = new ExecuteDDLFunction();
        for (String sql : List.of("CREATE TABLE public.new_orders (id int)", "CREATE SEQUENCE public.order_ids",
            "ALTER TABLE public.orders ADD COLUMN name text", "CREATE VIEW public.report AS SELECT * FROM public.orders",
            "CREATE TABLE public.cache (id int REFERENCES public.orders(id))",
            "DROP VIEW public.report", "RENAME TABLE public.orders TO public.old_orders")) {
            Assertions.assertDoesNotThrow(() -> fixture.verify(function, sql), sql);
        }
        for (String sql : List.of("CREATE TABLE private.new_orders (id int)",
            "CREATE VIEW public.report AS SELECT * FROM private.orders", "RENAME TABLE public.orders TO private.old_orders",
            "CREATE TABLE public.copy AS SELECT * FROM private.orders", "CREATE INDEX public.idx ON private.orders(id)",
            "ALTER TABLE public.orders ADD FOREIGN KEY (id) REFERENCES private.orders(id)",
            "CREATE TABLE public.copy (id int REFERENCES private.orders(id))", "TRUNCATE TABLE private.orders",
            "DROP TABLE public.orders, private.orders",
            "CREATE SYNONYM public.orders_alias FOR private.orders", "CREATE PUBLIC SYNONYM orders_alias FOR public.orders",
            "ALTER VIEW public.report AS SELECT * FROM private.orders", "ALTER TABLE public.orders SET SCHEMA private",
            "CREATE TABLE public.cache (value text DEFAULT private.read_payroll())",
            "ALTER TABLE public.orders ADD COLUMN value text DEFAULT private.read_payroll()",
            "ALTER TABLE private.orders ADD COLUMN name text", "CREATE SCHEMA new_schema", "CREATE ROLE reader")) {
            fixture.assertRestricted(function, sql);
        }
    }

    @Test
    void dclVerifiesObjectPrivilegesAndGlobalRoleOperations() throws Exception {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDCLFunction function = new ExecuteDCLFunction();
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "GRANT SELECT ON public.orders TO reader"));
        fixture.verify(function, "GRANT USAGE ON SCHEMA public TO reader");
        fixture.verify(function, "GRANT SELECT, UPDATE(id) ON TABLE public.orders, public.source TO reader, editor WITH GRANT OPTION");
        fixture.verify(function, "REVOKE GRANT OPTION FOR SELECT ON public.orders FROM reader");
        fixture.verify(function, "GRANT ALL PRIVILEGES ON public.* TO reader");
        fixture.assertRestricted(function, "REVOKE SELECT ON public.orders, private.orders FROM reader");
        fixture.assertRestricted(function, "REVOKE SELECT ON public.orders FROM reader CASCADE");
        fixture.assertRestricted(function, "GRANT ALL ON private.* TO reader");
        fixture.assertRestricted(function, "REVOKE SELECT ON private.orders FROM reader");
        fixture.assertRestricted(function, "GRANT USAGE ON SCHEMA private TO reader");
        fixture.assertRestricted(function, "GRANT CONNECT ON DATABASE private TO reader");
        fixture.assertRestricted(function, "GRANT SELECT ON public.orders, private.orders TO reader");
        fixture.assertRestricted(function, "DENY SELECT ON OBJECT::private.orders TO reader");
        fixture.assertRestricted(function, "GRANT reporting TO reader");
        fixture.assertRestricted(function, "SET ROLE reader");
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        fixture.verify(function, "GRANT reporting TO reader");
        fixture.verify(function, "REVOKE reporting FROM reader");
        fixture.verify(function, "SET SESSION AUTHORIZATION 'reader'");
    }

    @Test
    void rejectsQueriesWhenTheDialectHasNoRegisteredAnalyzer() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        SQLDialect dialect = Mockito.mock(SQLDialect.class);
        Mockito.when(dialect.getDialectName()).thenReturn("Unregistered dialect");
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(dialect);
        var failure = Assertions.assertThrows(ExecuteSQLFunction.RejectedQueryException.class,
            () -> fixture.verify(new ExecuteDQLFunction(), "SELECT 1"));
        Assertions.assertTrue(failure.getMessage().contains("cannot be parsed and therefore cannot be verified"));
        Assertions.assertTrue(failure.getMessage().contains(dialect.getDialectName()));
    }

    @Test
    void rejectsUnparseableStatementsEvenWithDatasourceWideScope() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(new MySQLDialect());
        Map<ExecuteSQLFunction, List<String>> statements = Map.of(
            new ExecuteDQLFunction(), List.of("db.products.find()", "SELECT * FROM public.orders JOIN", "SELECT 1 @@ 2",
                "SELECT * FROM public.orders WHERE id =", "SHOW COLUMNS FROM", "SHOW TABLES WHERE"),
            new ExecuteDMLFunction(), List.of("INSERT INTO public.orders VALUES (1)",
                "INSERT INTO public.orders SELECT * FROM public.source", "INSERT INTO public.orders (id, ) VALUES (1)",
                "REPLACE INTO public.orders VALUES (1)", "COPY public.orders TO PROGRAM 'command'", "UPDATE public.orders SET id =",
                "MERGE INTO public.orders t USING public.source s ON (t.id=s.id) WHEN MATCHED THEN UPDATE SET id=s.id"),
            new ExecuteDDLFunction(), List.of("CREATE TABLE", "CREATE INDEX public.idx ON public.orders(id)",
                "CREATE SYNONYM public.orders_alias FOR public.orders", "TRUNCATE TABLE public.orders"),
            new ExecuteDCLFunction(), List.of("GRANT SELECT ON public.orders TO", "REVOKE SELECT ON FROM reader", "SET ROLE reader")
        );
        statements.forEach((function, queries) -> queries.forEach(sql -> fixture.assertUnparseable(function, sql)));
        Mockito.verify((DBSObjectContainer) fixture.dataSource, Mockito.never()).getChild(Mockito.any(), Mockito.anyString());
    }

    @Test
    void unsupportedStatementStopsTheWholeScriptBeforeExecution() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        DBException failure = Assertions.assertThrows(DBException.class, () -> new ExecuteDMLFunction().callFunction(
            fixture.context, Map.of(ExecuteSQLFunction.SQL_PARAM, "UPDATE public.orders SET id = 1; db.products.find()")
        ));
        Assertions.assertTrue(failure.getMessage().contains("cannot be parsed"), failure.getMessage());
        Mockito.verify(fixture.executionContext, Mockito.never()).openSession(Mockito.any(), Mockito.any(), Mockito.anyString());
    }

    @Test
    void showUsesTheParsedTableAndFilter() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SHOW COLUMNS FROM public.orders"));
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SHOW CREATE TABLE public.orders"));
        fixture.assertRestricted(function, "SHOW COLUMNS FROM private.orders");
        fixture.assertRestricted(function, "SHOW FULL COLUMNS FROM public.orders WHERE EXISTS (SELECT 1 FROM private.orders)");
        fixture.assertRestricted(function, "SHOW TABLES");
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SHOW TABLES LIKE 'orders%'"));
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SHOW GRANTS"));
        fixture.assertRestricted(new ExecuteDMLFunction(), "SHOW TABLES");
    }

    @Test
    void rejectsUnparsedPartitionActions() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDDLFunction function = new ExecuteDDLFunction();
        fixture.assertUnparseable(function, "ALTER TABLE public.orders ATTACH PARTITION public.source FOR VALUES IN (1)");
        Assertions.assertThrows(ExecuteSQLFunction.RejectedQueryException.class,
            () -> fixture.verify(function, "ALTER TABLE public.orders ATTACH PARTITION private.orders FOR VALUES IN (1)"));
        fixture.assertUnparseable(function, "ALTER TABLE public.orders EXCHANGE PARTITION p WITH TABLE private.orders");
        fixture.assertUnparseable(function, "ALTER TABLE public.orders SWITCH PARTITION 1 TO private.orders");
    }

    @Test
    void cascadingDdlRequiresDatasourceWideScope() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDDLFunction function = new ExecuteDDLFunction();
        List<String> statements = List.of("DROP TABLE public.orders CASCADE",
            "ALTER TABLE public.orders DROP COLUMN id CASCADE");
        for (String sql : statements) {
            Assertions.assertThrows(DBException.class, () -> fixture.verify(function, sql), sql);
        }
        fixture.verify(function, "ALTER TABLE public.orders DROP COLUMN \"CASCADE\" RESTRICT");
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        for (String sql : statements) {
            Assertions.assertDoesNotThrow(() -> fixture.verify(function, sql), sql);
        }
        Mockito.when(fixture.databaseContext.hasDataSourceCustomScope()).thenReturn(true);
        for (String sql : statements) {
            Assertions.assertThrows(DBException.class, () -> fixture.verify(function, sql), sql);
        }
    }

    @Test
    void opaqueRoutineDefinitionsCannotBeVerified() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDDLFunction function = new ExecuteDDLFunction();
        String definition = "CREATE FUNCTION public.allowed() RETURNS integer AS $$ SELECT id FROM private.orders $$ LANGUAGE SQL";
        Assertions.assertThrows(DBException.class, () -> fixture.verify(function, definition));
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        fixture.assertUnparseable(function, definition);
        Mockito.when(fixture.databaseContext.hasDataSourceCustomScope()).thenReturn(true);
        Assertions.assertThrows(DBException.class, () -> fixture.verify(function, definition));
    }

    @Test
    void customTableScopeDoesNotAuthorizeRoutinesOrOtherObjectsInItsSchema() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        DBSSchema schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        DBSEntity orders = (DBSEntity) schema.getChild(null, "orders");
        DBSSequence sequence = Mockito.mock(DBSSequence.class);
        Mockito.when(sequence.getName()).thenReturn("payroll_seq");
        Mockito.when(sequence.getDataSource()).thenReturn(fixture.dataSource);
        Mockito.when(sequence.getParentObject()).thenReturn(schema);
        DBSEntityContainer container = (DBSEntityContainer) schema;
        Mockito.when(container.getNestedEntityTypes()).thenReturn(new DBSEntityTypeMapping[] {
            new DBSEntityTypeMapping(DBSEntityType.SEQUENCE, DBSSequence.class)
        });
        Mockito.doReturn(List.of(sequence)).when(container).getEntities(Mockito.any(), Mockito.eq(DBSEntityType.SEQUENCE));
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CUSTOM);
        Mockito.when(fixture.databaseContext.getCustomEntities()).thenReturn(List.of(orders));
        Mockito.when(fixture.databaseContext.getCustomSchemas()).thenReturn(Set.of(schema));

        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDQLFunction(), "SELECT count(*) FROM public.orders"));
        fixture.assertRestricted(new ExecuteDQLFunction(), "SELECT read_payroll()");
        fixture.assertRestricted(new ExecuteDQLFunction(), "SELECT read_payroll() FROM public.orders");
        fixture.assertRestricted(new ExecuteDDLFunction(), "DROP SEQUENCE public.payroll_seq");
        fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE public.extra (id int)");
        fixture.assertRestricted(new ExecuteDDLFunction(), "DROP SCHEMA public");
        fixture.assertRestricted(new ExecuteDCLFunction(), "GRANT USAGE ON SCHEMA public TO reader");
        Mockito.when(fixture.databaseContext.getCustomEntities()).thenReturn(List.of(sequence));
        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDDLFunction(), "DROP SEQUENCE public.payroll_seq"));
        Mockito.when(fixture.databaseContext.getCustomEntities()).thenReturn(List.of(schema));
        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDDLFunction(), "DROP SEQUENCE public.payroll_seq"));
    }

    @Test
    void existingIndexesAreCheckedAgainstTheirActualOwningEntity() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        DBSSchema schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        DBSEntity orders = (DBSEntity) schema.getChild(null, "orders");
        DBSEntity source = (DBSEntity) schema.getChild(null, "source");
        DBSTableIndex ownIndex = Mockito.mock(DBSTableIndex.class);
        Mockito.when(ownIndex.getName()).thenReturn("orders_idx");
        Mockito.when(ownIndex.getDataSource()).thenReturn(fixture.dataSource);
        Mockito.when(ownIndex.getParentObject()).thenReturn(orders);
        DBSTableIndex otherIndex = Mockito.mock(DBSTableIndex.class);
        Mockito.when(otherIndex.getName()).thenReturn("source_idx");
        Mockito.when(otherIndex.getDataSource()).thenReturn(fixture.dataSource);
        Mockito.when(otherIndex.getParentObject()).thenReturn(source);
        DBSEntityType indexType = new DBSEntityType("index", "Index", null, true);
        DBSEntityContainer container = (DBSEntityContainer) schema;
        Mockito.when(container.getNestedEntityTypes()).thenReturn(new DBSEntityTypeMapping[] {
            new DBSEntityTypeMapping(indexType, DBSTableIndex.class)
        });
        Mockito.doReturn(List.of(ownIndex, otherIndex)).when(container).getEntities(Mockito.any(), Mockito.same(indexType));
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CUSTOM);
        Mockito.when(fixture.databaseContext.getCustomEntities()).thenReturn(List.of(orders));
        Mockito.when(fixture.databaseContext.getCustomSchemas()).thenReturn(Set.of(schema));
        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDDLFunction(), "DROP INDEX public.orders_idx"));
        fixture.assertRestricted(new ExecuteDDLFunction(), "DROP INDEX public.source_idx");
    }

    @Test
    void mysqlExecutableCommentMarkersRejectTheWholeScriptBeforeExecution() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(new MySQLDialect());
        ExecuteDMLFunction function = new ExecuteDMLFunction();
        for (String sql : List.of(
            "INSERT INTO public.orders VALUES (1 /*! + 1 */)",
            "INSERT INTO public.orders VALUES (1); INSERT INTO public.orders VALUES (2 /*!99999 + 1 */)",
            "/*M! INSERT INTO public.orders VALUES (1) */",
            "INSERT INTO public.orders VALUES (1 /*m!100000 + 1 */)",
            "INSERT INTO public.orders VALUES ('/*!')"
        )) {
            DBException error = Assertions.assertThrows(DBException.class,
                () -> function.callFunction(fixture.context, Map.of(ExecuteSQLFunction.SQL_PARAM, sql)), sql);
            Assertions.assertEquals("AI SQL execution does not support executable comment markers", error.getMessage());
        }
        Mockito.verify(fixture.executionContext, Mockito.never()).openSession(Mockito.any(), Mockito.any(), Mockito.anyString());
    }

    @Test
    void mysqlOrdinaryCommentsAndHintsPassValidation() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(new MySQLDialect());
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SELECT /* comment */ 1"));
        fixture.verify(function, "SELECT /*+ hint */ id FROM public.orders");
    }

    @Test
    void parserUsesTheActiveDialectsExecutableCommentPrefixes() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        MySQLDialect mysql = new MySQLDialect();
        for (String prefix : List.of("/*!", "/*M!", "/*m!")) {
            String sql = "SELECT 1 " + prefix + " + 1 */";
            Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(mysql);
            Assertions.assertThrows(DBException.class, () -> AIParsedQuery.parse(fixture.dataSource, sql));
            Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
            Assertions.assertDoesNotThrow(() -> AIParsedQuery.parse(fixture.dataSource, sql));
        }
    }

    @Test
    void basicDialectTreatsMySqlExecutableCommentsAsOrdinaryComments() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        for (String prefix : List.of("/*!", "/*M!", "/*m!")) {
            String sql = "SELECT id " + prefix + " + 1 */ FROM public.orders";
            Assertions.assertDoesNotThrow(() -> fixture.verify(function, sql));
            Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SELECT '" + prefix + "'"));
            Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SELECT 1 /* mentions " + prefix + " */"));
        }
    }

    @Test
    void executableCommentsAndUnterminatedStringsCannotBypassValidation() throws Exception {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(new MySQLDialect());
        Assertions.assertThrows(DBException.class,
            () -> fixture.verify(new ExecuteDQLFunction(), "SELECT * FROM public.orders /*! UNION SELECT * FROM private.orders */"));
        fixture.assertUnparseable(new ExecuteDQLFunction(), "SELECT 'unterminated FROM public.orders");
        fixture.assertRestricted(new ExecuteDQLFunction(), "SELECT * INTO public.copy FROM public.orders");
    }

    @Test
    void parserRespectsDialectBracketsAndRejectsUnsupportedStringEscapes() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDQLFunction(), "SELECT ARRAY[1,2] FROM public.orders"));
        fixture.assertRestricted(new ExecuteDQLFunction(), "SELECT ARRAY[private.read_payroll()] FROM public.orders");
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(new BasicSQLDialect() {
            @Override
            public char getStringEscapeCharacter() {
                return '\\';
            }
        });
        fixture.assertUnparseable(new ExecuteDQLFunction(), "SELECT 'it\\'s a string' FROM public.orders");
        Mockito.when(fixture.dataSource.getSQLDialect()).thenReturn(new BasicSQLDialect() {
            @NotNull
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return new String[][] {{"[", "]"}};
            }
        });
        Assertions.assertDoesNotThrow(() ->
            fixture.verify(new ExecuteDQLFunction(), "SELECT [private.read_payroll()] FROM [public].[orders]"));
        fixture.assertRestricted(new ExecuteDQLFunction(), "SELECT * FROM [private].[orders]");
    }

    @Test
    void dmlResultIsAnInformationValueContainingTheModifiedRowCount() {
        DBCStatistics statistics = new DBCStatistics();
        statistics.addRowsUpdated(2);
        statistics.addRowsUpdated(5);
        ExecuteDMLFunction function = new ExecuteDMLFunction();
        Assertions.assertEquals(AIFunctionType.INFORMATION, function.getResultType());
        Assertions.assertEquals(7L, function.createResult(statistics).getValue());
        Assertions.assertEquals(-1L, function.createResult(new DBCStatistics()).getValue());
    }

    @Test
    void routineDisplayNameCanBeResolvedWhenItsUniqueCacheKeyIncludesASignature() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        DBSSchema schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        DBSProcedureContainer procedures = (DBSProcedureContainer) schema;
        DBSProcedure procedure = Mockito.mock(DBSProcedure.class);
        Mockito.when(procedure.getName()).thenReturn("refresh_orders");
        Mockito.when(procedure.getDataSource()).thenReturn(fixture.dataSource);
        Mockito.when(procedure.getParentObject()).thenReturn(schema);
        Mockito.when(procedures.getProcedure(Mockito.any(), Mockito.anyString())).thenReturn(null);
        Mockito.doReturn(List.of(procedure)).when(procedures).getProcedures(Mockito.any());
        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDQLFunction(), "SELECT public.refresh_orders()"));
    }

    @Test
    void unsupportedRoutineMetadataAllowsDatasourceScopedCalls() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        var schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        var procedures = (DBSProcedureContainer) schema;
        var unsupported = new DBException("Metadata unavailable", new DBException("Driver metadata error",
            new SQLFeatureNotSupportedException()));
        Mockito.when(procedures.getProcedure(Mockito.any(), Mockito.anyString())).thenThrow(unsupported);
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);

        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDQLFunction(), "SELECT custom_function()"));
        Map<ExecuteSQLFunction, List<String>> statements = Map.of(
            new ExecuteDQLFunction(), List.of(
                "SELECT custom_function() FROM public.orders", "SELECT public.custom_function() FROM public.orders"),
            new ExecuteDMLFunction(), List.of("CALL public.custom_procedure()"),
            new ExecuteDDLFunction(), List.of("DROP FUNCTION public.custom_function")
        );
        for (var entry : statements.entrySet()) {
            for (String sql : entry.getValue()) {
                Assertions.assertDoesNotThrow(() -> fixture.verify(entry.getKey(), sql), sql);
            }
        }
    }

    @Test
    void unsupportedRoutineMetadataKeepsBuiltinAndScopeChecks() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        var schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        var procedures = (DBSProcedureContainer) schema;
        Mockito.when(procedures.getProcedure(Mockito.any(), Mockito.anyString()))
            .thenThrow(new DBException("Unsupported metadata", new SQLFeatureNotSupportedException()));
        var function = new ExecuteDQLFunction();

        Assertions.assertDoesNotThrow(() -> fixture.verify(function, "SELECT count(*) FROM public.orders"));
        fixture.assertRestricted(function, "SELECT custom_function()");
        fixture.assertRestricted(function, "SELECT public.custom_function()");
        fixture.assertRestricted(function, "SELECT public.custom_function() FROM public.orders");
        fixture.assertRestricted(new ExecuteDMLFunction(), "CALL public.custom_procedure()");
        fixture.assertRestricted(new ExecuteDDLFunction(), "DROP FUNCTION public.custom_function");

        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        Mockito.when(fixture.databaseContext.hasDataSourceCustomScope()).thenReturn(true);
        fixture.assertRestricted(function, "SELECT custom_function()");
        fixture.assertRestricted(function, "SELECT public.custom_function()");
    }

    @Test
    void unsupportedRoutineEnumerationIsTreatedAsUnavailableMetadata() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        var schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        var procedures = (DBSProcedureContainer) schema;
        Mockito.when(procedures.getProcedure(Mockito.any(), Mockito.anyString())).thenReturn(null);
        Mockito.when(procedures.getProcedures(Mockito.any()))
            .thenThrow(new DBException("Unsupported enumeration", new SQLFeatureNotSupportedException()));
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);

        Assertions.assertDoesNotThrow(() -> fixture.verify(new ExecuteDQLFunction(), "SELECT public.custom_function()"));
        fixture.verify(new ExecuteDMLFunction(), "CALL public.custom_procedure()");
    }

    @Test
    void otherRoutineMetadataErrorsStillPropagate() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        var schema = (DBSSchema) ((DBSObjectContainer) fixture.dataSource).getChild(null, "public");
        var procedures = (DBSProcedureContainer) schema;
        var failure = new DBException("Cannot read metadata", new SQLException("Connection lost"));
        Mockito.when(procedures.getProcedure(Mockito.any(), Mockito.anyString())).thenThrow(failure);
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class,
            () -> fixture.verify(new ExecuteDQLFunction(), "SELECT public.custom_function()")));
        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class,
            () -> fixture.verify(new ExecuteDMLFunction(), "CALL public.custom_procedure()")));
    }

    @Test
    void supportedMetadataStillRejectsMissingQualifiedRoutines() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);

        var failure = Assertions.assertThrows(DBException.class,
            () -> fixture.verify(new ExecuteDQLFunction(), "SELECT public.missing_function()"));
        Assertions.assertEquals("Database routine 'public.missing_function' not found", failure.getMessage());
    }

    @Test
    void explicitlyUnknownCatalogDoesNotSelectTheDefault() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        ExecuteDQLFunction function = new ExecuteDQLFunction();
        Assertions.assertSame(fixture.executionContext, function.openExecutionContext(fixture.context, null));
        Assertions.assertThrows(DBException.class, () -> function.openExecutionContext(fixture.context, "unknown"));
    }

    @Test
    void structuralCatalogUsesAnIsolatedContextAndLeavesTheOriginalUnchanged() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
        DBSCatalog catalog = Mockito.mock(DBSCatalog.class);
        Mockito.when(((DBSObjectContainer) fixture.dataSource).getChild(Mockito.any(), Mockito.eq("sales"))).thenReturn(catalog);
        DBSInstance owner = Mockito.mock(DBSInstance.class);
        Mockito.when(fixture.executionContext.getOwnerInstance()).thenReturn(owner);
        DBCExecutionContext isolated = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(owner.openIsolatedContext(Mockito.any(), Mockito.anyString(), Mockito.same(fixture.executionContext))).thenReturn(isolated);
        DBCExecutionContextDefaults<?, ?> defaults = Mockito.mock(DBCExecutionContextDefaults.class);
        Mockito.when(isolated.getContextDefaults()).thenReturn(defaults);
        Mockito.when(defaults.supportsCatalogChange()).thenReturn(true);

        Assertions.assertSame(isolated, new ExecuteDQLFunction().openExecutionContext(fixture.context, "sales"));
        Mockito.verify((DBCExecutionContextDefaults) defaults).setDefaultCatalog(Mockito.any(), Mockito.same(catalog), Mockito.isNull());
        Mockito.verify(fixture.executionContext, Mockito.never()).getContextDefaults();
    }

    @Test
    void catalogOutsideOriginalScopeIsRejectedBeforeOpeningAContext() throws DBException {
        ScopeFixture fixture = new ScopeFixture();
        Mockito.when(fixture.databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATABASE);
        DBSCatalog catalog = Mockito.mock(DBSCatalog.class);
        Mockito.when(((DBSObjectContainer) fixture.dataSource).getChild(Mockito.any(), Mockito.eq("other"))).thenReturn(catalog);
        Assertions.assertThrows(DBException.class, () -> new ExecuteDQLFunction().openExecutionContext(fixture.context, "other"));
        Mockito.verify(fixture.executionContext, Mockito.never()).getOwnerInstance();
    }

    private static class ScopeFixture {
        private final DBPDataSourceContainer connection = Mockito.mock(DBPDataSourceContainer.class);
        private final DBPDataSource dataSource = Mockito.mock(DBPDataSource.class,
            Mockito.withSettings().extraInterfaces(DBSObjectContainer.class));
        private final DBCExecutionContext executionContext = Mockito.mock(DBCExecutionContext.class);
        private final AIDatabaseContext databaseContext = Mockito.mock(AIDatabaseContext.class);
        private final AIFunctionContext context = Mockito.mock(AIFunctionContext.class);

        private ScopeFixture() throws DBException {
            Mockito.when(context.getMonitor()).thenReturn(new VoidProgressMonitor());
            Mockito.when(connection.isExtraMetadataReadEnabled()).thenReturn(true);
            Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
            Mockito.when(dataSource.getName()).thenReturn("test");
            Mockito.when(connection.hasModifyPermission(Mockito.any())).thenReturn(true);
            Mockito.when(connection.getPreferenceStore()).thenReturn(new SimplePreferenceStore() {
                @Override
                public void save() {
                }
            });
            Mockito.when(dataSource.getContainer()).thenReturn(connection);
            DBSLogicalDataSource logicalDataSource = Mockito.mock(DBSLogicalDataSource.class);
            Mockito.when(logicalDataSource.getDataSourceContainer()).thenReturn(connection);
            Mockito.when(databaseContext.getDataSource()).thenReturn(logicalDataSource);
            Mockito.when(dataSource.getSQLDialect()).thenReturn(new BasicSQLDialect() {
                @NotNull
                @Override
                public DBPIdentifierCase storesUnquotedCase() {
                    return DBPIdentifierCase.LOWER;
                }
            });
            Mockito.when(executionContext.getDataSource()).thenReturn(dataSource);
            Mockito.when(context.getContext()).thenReturn(databaseContext);
            Mockito.when(databaseContext.getExecutionContext()).thenReturn(executionContext);
            Mockito.when(databaseContext.getScope()).thenReturn(AIDatabaseScope.CURRENT_SCHEMA);
            Mockito.when(databaseContext.isObjectAllowed(Mockito.any())).thenReturn(true);
            DBSSchema publicSchema = schema("public");
            DBSSchema privateSchema = schema("private");
            DBSObjectContainer root = (DBSObjectContainer) dataSource;
            Mockito.doReturn(DBSSchema.class).when(root).getPrimaryChildType(Mockito.any());
            Mockito.when(root.getChild(Mockito.any(), Mockito.anyString())).thenAnswer(invocation -> {
                String name = invocation.getArgument(1);
                return name.equalsIgnoreCase("public") ? publicSchema : name.equalsIgnoreCase("private") ? privateSchema : null;
            });
            DBCExecutionContextDefaults<?, ?> defaults = Mockito.mock(DBCExecutionContextDefaults.class);
            Mockito.when(executionContext.getContextDefaults()).thenReturn(defaults);
            Mockito.doReturn(publicSchema).when(defaults).getDefaultSchema();
            Mockito.when(defaults.supportsSchemaChange()).thenReturn(true);
        }

        private void verifyQueries(@NotNull ExecuteSQLFunction function, @NotNull String... sql) throws DBException {
            List<SQLQuery> queries = Arrays.stream(sql).map(text -> {
                SQLQuery query = new SQLQuery(null, text);
                query.setFirstKeyword(text.split(" ", 2)[0]);
                return query;
            }).toList();
            function.verifyQueries(context, executionContext, queries, null);
        }

        @NotNull
        private DBSSchema schema(@NotNull String name) throws DBException {
            DBSSchema schema = Mockito.mock(DBSSchema.class,
                Mockito.withSettings().extraInterfaces(DBSProcedureContainer.class, DBSEntityContainer.class));
            Mockito.when(schema.getName()).thenReturn(name);
            Mockito.when(schema.getDataSource()).thenReturn(dataSource);
            Mockito.when(schema.getParentObject()).thenReturn(dataSource);
            Mockito.doReturn(DBSEntity.class).when(schema).getPrimaryChildType(Mockito.any());
            Map<String, DBSEntity> entities = Map.of(
                "orders", entity(schema, "orders"), "source", entity(schema, "source"), "report", entity(schema, "report"));
            Mockito.when(schema.getChild(Mockito.any(), Mockito.anyString())).thenAnswer(invocation -> {
                String child = invocation.getArgument(1);
                return entities.get(child.toLowerCase(Locale.ROOT));
            });
            DBSProcedure procedure = Mockito.mock(DBSProcedure.class);
            Mockito.when(procedure.getName()).thenReturn("refresh_orders");
            Mockito.when(procedure.getDataSource()).thenReturn(dataSource);
            Mockito.when(procedure.getParentObject()).thenReturn(schema);
            Mockito.when(((DBSProcedureContainer) schema).getProcedure(Mockito.any(), Mockito.anyString())).thenAnswer(invocation -> {
                String child = invocation.getArgument(1);
                return child.equalsIgnoreCase("refresh_orders") || child.equalsIgnoreCase("read_payroll") ? procedure : null;
            });
            return schema;
        }

        @NotNull
        private DBSEntity entity(@NotNull DBSSchema schema, @NotNull String name) {
            DBSEntity entity = Mockito.mock(DBSTable.class);
            Mockito.when(entity.getName()).thenReturn(name);
            Mockito.when(entity.getDataSource()).thenReturn(dataSource);
            Mockito.when(entity.getParentObject()).thenReturn(schema);
            return entity;
        }

        private void verify(@NotNull ExecuteSQLFunction function, @NotNull String sql) throws DBException {
            function.verifyQuery(context, executionContext, new SQLQuery(null, sql));
        }

        private void assertRestricted(@NotNull ExecuteSQLFunction function, @NotNull String sql) {
            Assertions.assertThrows(DBException.class, () -> verify(function, sql), sql);
        }

        private void assertUnparseable(@NotNull ExecuteSQLFunction function, @NotNull String sql) {
            DBException error = Assertions.assertThrows(DBException.class, () -> verify(function, sql), sql);
            Assertions.assertTrue(error.getMessage().contains("cannot be parsed and therefore cannot be verified"), sql);
            Assertions.assertTrue(error.getMessage().contains(dataSource.getSQLDialect().getDialectName()), sql);
        }
    }
}
