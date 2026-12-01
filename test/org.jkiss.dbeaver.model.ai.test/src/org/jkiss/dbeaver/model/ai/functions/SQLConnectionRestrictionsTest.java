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
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceConfigurationStorage;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.prompt.AIPromptGenerateSql;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPConnectionType;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.registry.DataSourceDescriptor;
import org.jkiss.dbeaver.registry.DataSourceOriginLocal;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

class SQLConnectionRestrictionsTest {
    @Test
    void scriptRestrictionsStopEverySqlFunctionBeforeOpeningAnExecutionContext() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS, inherited);
            Assertions.assertAll(
                () -> fixture.assertScriptRestricted(new ExecuteDQLFunction(), "SELECT 1"),
                () -> fixture.assertScriptRestricted(new ExecuteDMLFunction(), "UPDATE orders SET amount = 1"),
                () -> fixture.assertScriptRestricted(new ExecuteDDLFunction(), "DROP TABLE orders"),
                () -> fixture.assertScriptRestricted(new ExecuteDCLFunction(), "GRANT SELECT ON orders TO reader"),
                () -> fixture.assertScriptRestricted(new ExecuteDCLFunction(), "SET ROLE reader"),
                () -> fixture.assertScriptRestricted(new ExecuteDDLFunction(), "ALTER SESSION SET CURRENT_SCHEMA = public")
            );
        }
    }

    @Test
    void dataAndMetadataRestrictionsApplyToTheirSqlFunctions() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_DATA, inherited);
            Assertions.assertAll(
                () -> fixture.assertRestricted(new ExecuteDMLFunction(), "DELETE FROM orders"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction()),
                () -> fixture.assertAllowed(new ExecuteDQLFunction())
            );

            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_METADATA, inherited);
            Assertions.assertAll(
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "DROP TABLE orders"),
                () -> fixture.assertRestricted(new ExecuteDCLFunction(), "REVOKE SELECT ON orders FROM reader"),
                () -> fixture.assertAllowed(new ExecuteDMLFunction()),
                () -> fixture.assertAllowed(new ExecuteDQLFunction())
            );
        }
    }

    @Test
    void readOnlyConnectionStopsModificationsButAllowsReads() {
        Fixture fixture = new Fixture();
        fixture.connection.setConnectionReadOnly(true);
        Assertions.assertAll(
            () -> fixture.assertRestricted(new ExecuteDMLFunction(), "DELETE FROM orders"),
            () -> fixture.assertRestricted(new ExecuteDDLFunction(), "DROP TABLE orders"),
            () -> fixture.assertRestricted(new ExecuteDCLFunction(), "GRANT SELECT ON orders TO reader"),
            () -> fixture.assertAllowed(new ExecuteDQLFunction())
        );
    }

    @Test
    void reusedContextRespectsLiveRestrictionsAndConnectionOverrides() {
        Fixture fixture = new Fixture();
        ExecuteDMLFunction function = new ExecuteDMLFunction();
        fixture.assertAllowed(function);
        fixture.restrict(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS, true);
        fixture.assertScriptRestricted(function, "DELETE FROM orders");
        // Explicit connection restrictions replace the connection type restrictions.
        fixture.connection.setModifyPermissions(List.of(DBPDataSourcePermission.PERMISSION_EDIT_METADATA));
        fixture.assertAllowed(function);
        fixture.connection.setModifyPermissions(null);
        fixture.assertScriptRestricted(function, "DELETE FROM orders");
        fixture.type.setModifyPermissions(null);
        fixture.assertAllowed(function);
        fixture.connection.setConnectionReadOnly(true);
        fixture.assertRestricted(function, "DELETE FROM orders");
        fixture.connection.setConnectionReadOnly(false);
        DBException error = Assertions.assertThrows(DBException.class,
            () -> function.executeQueries(fixture.context, Map.of(), null, 0));
        Assertions.assertEquals("Parameter '" + ExecuteSQLFunction.SQL_PARAM + "' not specified", error.getMessage());
    }

    @Test
    void metadataRestrictionsAndReadOnlyAllowSessionStatementsButRejectMixedScripts() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_METADATA, inherited);
            for (boolean readOnly : new boolean[] {false, true}) {
                fixture.connection.setConnectionReadOnly(readOnly);
                Assertions.assertAll(
                    () -> fixture.assertAllowed(new ExecuteDCLFunction(), "SET ROLE reader"),
                    () -> fixture.assertAllowed(new ExecuteDCLFunction(), "SET SESSION ROLE reader"),
                    () -> fixture.assertAllowed(new ExecuteDCLFunction(), "SET LOCAL ROLE reader"),
                    () -> fixture.assertAllowed(new ExecuteDCLFunction(), "SET SESSION AUTHORIZATION reader"),
                    () -> fixture.assertAllowed(new ExecuteDDLFunction(), "ALTER SESSION SET CURRENT_SCHEMA = public"),
                    () -> fixture.assertAllowed(new ExecuteDDLFunction(), "ALTER SESSION SET CURRENT_SCHEMA = truncate"),
                    () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                        "ALTER SESSION SET CURRENT_SCHEMA = public", "DROP TABLE orders"),
                    () -> fixture.assertRestricted(new ExecuteDCLFunction(), "SET ROLE reader", "GRANT SELECT ON orders TO reader"),
                    () -> fixture.assertRestricted(new ExecuteDCLFunction(), "SET ROLE reader; GRANT SELECT ON orders TO reader"),
                    () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                        "ALTER SESSION SET CURRENT_SCHEMA = public; DROP TABLE orders")
                );
            }
        }
    }

    @Test
    void dataEditRestrictionsStopDataChangingDdl() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_DATA, inherited);
            Assertions.assertAll(
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "TRUNCATE TABLE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders TRUNCATE PARTITION p1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders DROP PARTITION p1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders REPLACE PARTITION p1 FROM source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders ATTACH PARTITION p1 FROM source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders DETACH PARTITION p1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders EXCHANGE PARTITION p1 WITH TABLE source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders SWITCH TO source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders CLEAR COLUMN amount"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders DISCARD TABLESPACE"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders DISCARD PARTITION p1 TABLESPACE"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders DROP SUBPARTITION p1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders DELETE WHERE id = 1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders ON CLUSTER production DELETE WHERE id = 1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                    "ALTER TABLE orders ON CLUSTER 'production' TRUNCATE PARTITION p1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders UPDATE amount = 1 WHERE id = 1"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "REFRESH MATERIALIZED VIEW report"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE other(id integer)", "TRUNCATE TABLE orders"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE other(id integer)"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "ALTER TABLE orders ADD truncate integer"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "ALTER TABLE orders ADD update integer"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders ADD other integer, TRUNCATE PARTITION p1")
            );
        }
        Fixture fixture = new Fixture();
        Assertions.assertAll(
            () -> fixture.assertAllowed(new ExecuteDDLFunction(), "TRUNCATE TABLE orders"),
            () -> fixture.assertAllowed(new ExecuteDDLFunction(), "REFRESH MATERIALIZED VIEW report")
        );
    }

    @Test
    void dataEditRestrictionsAllowCopyToButRejectCopyFrom() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_DATA, inherited);
            for (boolean readOnly : new boolean[] {false, true}) {
                fixture.connection.setConnectionReadOnly(readOnly);
                Assertions.assertAll(
                    () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY public.orders TO STDOUT"),
                    () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY public.orders (id, amount) TO STDOUT"),
                    () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY public.orders (update, amount) TO STDOUT"),
                    () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY (SELECT id FROM public.orders) TO STDOUT"),
                    () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY (SELECT update FROM public.orders) TO STDOUT"),
                    () -> fixture.assertRestricted(new ExecuteDMLFunction(), "COPY public.orders FROM STDIN"),
                    () -> fixture.assertRestricted(new ExecuteDMLFunction(), "COPY public.orders (id, amount) FROM STDIN"),
                    () -> fixture.assertRestricted(new ExecuteDMLFunction(), "COPY public.orders TO STDOUT; DELETE FROM orders"),
                    () -> fixture.assertRestricted(new ExecuteDMLFunction(), "COPY (DELETE FROM orders RETURNING *) TO STDOUT"),
                    () -> fixture.assertRestricted(new ExecuteDMLFunction(),
                        "COPY (WITH deleted AS (DELETE FROM orders RETURNING *) SELECT * FROM deleted) TO STDOUT")
                );
            }
        }
    }

    @Test
    void importRestrictionsStopBulkLoadsButAllowOrdinaryEditsAndExports() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_IMPORT_DATA, inherited);
            Assertions.assertAll(
                () -> fixture.assertRestricted(new ExecuteDMLFunction(), "COPY orders FROM '/server/file.csv'"),
                () -> fixture.assertRestricted(new ExecuteDMLFunction(), "COPY orders (id, amount) FROM STDIN"),
                () -> fixture.assertRestricted(new ExecuteDMLFunction(), "LOAD DATA INFILE '/server/file.csv' INTO TABLE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders IMPORT TABLESPACE"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER TABLE orders IMPORT PARTITION p1 TABLESPACE"),
                () -> fixture.assertAllowed(new ExecuteDMLFunction(), "UPDATE orders SET amount = 1"),
                () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY orders TO STDOUT")
            );
        }
        Fixture fixture = new Fixture();
        Assertions.assertAll(
            () -> fixture.assertAllowed(new ExecuteDMLFunction(), "COPY orders FROM STDIN"),
            () -> fixture.assertAllowed(new ExecuteDMLFunction(), "LOAD DATA INFILE '/server/file.csv' INTO TABLE orders")
        );
    }

    @Test
    void dataEditRestrictionsStopPopulatingCreateButAllowEmptyStructures() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_DATA, inherited);
            Assertions.assertAll(
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied AS SELECT * FROM orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied AS EXECUTE prepared_select"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied AS TABLE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied CLONE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied SHALLOW CLONE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied DEEP CLONE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE TABLE copied COPY orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                    "CREATE OR ALTER DYNAMIC TABLE copied TARGET_LAG = '1 minute' WAREHOUSE = wh AS SELECT * FROM orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE VOLATILE TABLE copied AS orders WITH DATA"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                    "CREATE MULTISET VOLATILE TABLE copied AS orders WITH DATA ON COMMIT PRESERVE ROWS"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE SNAPSHOT TABLE copied CLONE orders"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE SCHEMA copied CLONE source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE DATABASE copied CLONE source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE DATABASE copied TEMPLATE source"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                    "CREATE DATABASE copied WITH OWNER = reader CONNECTION LIMIT = 5 TEMPLATE = source"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE DATABASE copied OWNER template"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE copied (template integer)"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "CREATE MATERIALIZED VIEW copied AS SELECT * FROM orders"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE copied AS SELECT * FROM orders WITH NO DATA"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE copied AS EXECUTE prepared_select WITH NO DATA"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE copied AS TABLE orders WITH NO DATA"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE TABLE copied AS WITH data AS (SELECT * FROM orders) SELECT * FROM data WITH NO DATA"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE MATERIALIZED VIEW copied AS SELECT * FROM orders WITH NO DATA"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE VIEW copied AS SELECT * FROM orders"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE MATERIALIZED VIEW copied BUILD DEFERRED AS SELECT * FROM orders"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE MATERIALIZED VIEW copied ON PREBUILT TABLE AS SELECT * FROM orders"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE copied (clone integer)"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE VOLATILE TABLE copied AS orders WITH NO DATA ON COMMIT PRESERVE ROWS"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE VOLATILE TABLE copied AS (SELECT * FROM orders) WITH NO DATA ON COMMIT PRESERVE ROWS"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "CREATE TABLE copied (id integer)")
            );
        }
    }

    @Test
    void scriptValidationRejectsRestrictedStatementsBeforeCheckingTheirScope() {
        Fixture fixture = new Fixture();
        fixture.connection.setConnectionReadOnly(true);
        List<ExecuteSQLFunction> functions = List.of(new ExecuteDMLFunction(), new ExecuteDDLFunction(), new ExecuteDCLFunction());
        List<String> sql = List.of("DELETE FROM orders", "TRUNCATE TABLE orders", "GRANT SELECT ON orders TO reader");
        for (int i = 0; i < functions.size(); i++) {
            ExecuteSQLFunction function = functions.get(i);
            SQLQuery query = new SQLQuery(null, sql.get(i));
            DBException error = Assertions.assertThrows(DBException.class,
                () -> function.verifyQueries(fixture.context, fixture.executionContext, List.of(query), null));
            Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
        }
    }

    @Test
    void subscriptionCopiesRequireDataAndImportPermissions() {
        for (DBPDataSourcePermission permission : List.of(
            DBPDataSourcePermission.PERMISSION_EDIT_DATA, DBPDataSourcePermission.PERMISSION_IMPORT_DATA)) {
            Fixture fixture = new Fixture();
            fixture.restrict(permission, false);
            Assertions.assertAll(
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER SUBSCRIPTION sub REFRESH PUBLICATION"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                    "ALTER SUBSCRIPTION sub REFRESH PUBLICATION WITH (copy_data = true)"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER SUBSCRIPTION sub SET PUBLICATION pub"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(), "ALTER SUBSCRIPTION sub ENABLE"),
                () -> fixture.assertRestricted(new ExecuteDDLFunction(),
                    "CREATE SUBSCRIPTION sub CONNECTION 'host=example.invalid' PUBLICATION pub"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "ALTER SUBSCRIPTION sub REFRESH PUBLICATION WITH (copy_data = false)"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "ALTER SUBSCRIPTION sub REFRESH PUBLICATION WITH (copy_data = 'off')"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "ALTER SUBSCRIPTION sub SET PUBLICATION pub WITH (refresh = false)"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(), "ALTER SUBSCRIPTION sub DISABLE"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE SUBSCRIPTION sub CONNECTION 'host=example.invalid' PUBLICATION pub WITH (connect = false)"),
                () -> fixture.assertAllowed(new ExecuteDDLFunction(),
                    "CREATE SUBSCRIPTION sub CONNECTION 'host=example.invalid' PUBLICATION pub WITH (enabled = false)")
            );
        }
    }

    private static class Fixture {
        private final DBPConnectionType type = new DBPConnectionType(DBPConnectionType.DEV);
        private final DataSourceDescriptor connection;
        private final DBCExecutionContext executionContext = Mockito.mock(DBCExecutionContext.class);
        private final AIDatabaseContext databaseContext = Mockito.mock(AIDatabaseContext.class);
        private final AIFunctionContext context = new AIFunctionContext(
            new VoidProgressMonitor(), databaseContext, new AIPromptGenerateSql());

        private Fixture() {
            var preferences = new SimplePreferenceStore() {
                @Override
                public void save() {
                }
            };
            DBPPlatform platform = Mockito.mock(DBPPlatform.class);
            Mockito.when(platform.getPreferenceStore()).thenReturn(preferences);
            DBPDataSourceRegistry registry = Mockito.mock(DBPDataSourceRegistry.class);
            Mockito.when(registry.getPreferenceStore()).thenReturn(preferences);
            DBPDriver driver = Mockito.mock(DBPDriver.class);
            Mockito.when(driver.getDefaultConnectionProperties()).thenReturn(Map.of());
            Mockito.when(driver.getFullId()).thenReturn("test-driver");
            DBPConnectionConfiguration configuration = new DBPConnectionConfiguration();
            type.setModifyPermissions(null);
            configuration.setConnectionType(type);
            try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
                workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
                connection = new DataSourceDescriptor(
                    registry, Mockito.mock(DBPDataSourceConfigurationStorage.class), DataSourceOriginLocal.INSTANCE,
                    "test-connection", driver, configuration);
            }
            DBSLogicalDataSource dataSource = Mockito.mock(DBSLogicalDataSource.class,
                Mockito.withSettings().extraInterfaces(DBPDataSource.class));
            DBPDataSource physicalDataSource = (DBPDataSource) dataSource;
            Mockito.when(dataSource.getDataSourceContainer()).thenReturn(connection);
            Mockito.when(physicalDataSource.getContainer()).thenReturn(connection);
            Mockito.when(physicalDataSource.getSQLDialect()).thenReturn(new BasicSQLDialect() {});
            Mockito.when(executionContext.getDataSource()).thenReturn(physicalDataSource);
            Mockito.when(databaseContext.getDataSource()).thenReturn(dataSource);
        }

        private void restrict(@NotNull DBPDataSourcePermission permission, boolean inherited) {
            if (inherited) {
                type.setModifyPermissions(List.of(permission));
            } else {
                connection.setModifyPermissions(List.of(permission));
            }
        }

        private void assertScriptRestricted(@NotNull ExecuteSQLFunction function, @NotNull String sql) {
            DBException error = Assertions.assertThrows(DBException.class,
                () -> function.executeQueries(context, Map.of(ExecuteSQLFunction.SQL_PARAM, sql), null, 0));
            Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
            Mockito.verify(databaseContext, Mockito.never()).getExecutionContext();
        }

        private void assertRestricted(@NotNull ExecuteSQLFunction function, @NotNull String... sql) {
            DBException error = Assertions.assertThrows(DBException.class, () -> verifyPermissions(function, sql));
            Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
        }

        private void assertAllowed(@NotNull ExecuteSQLFunction function, @NotNull String... sql) {
            Assertions.assertDoesNotThrow(() -> verifyPermissions(function, sql.length == 0 ? new String[] {"SELECT 1"} : sql));
        }

        private void verifyPermissions(@NotNull ExecuteSQLFunction function, @NotNull String... sql) throws DBException {
            for (String text : sql) {
                function.verifyPermissions(executionContext, new SQLQuery(null, text));
            }
        }
    }
}
