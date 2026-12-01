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
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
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
            fixture.assertRestricted(new ExecuteDQLFunction(), "SELECT 1");
            fixture.assertRestricted(new ExecuteDMLFunction(), "UPDATE orders SET amount = 1");
            fixture.assertRestricted(new ExecuteDDLFunction(), "DROP TABLE orders");
            fixture.assertRestricted(new ExecuteDCLFunction(), "GRANT SELECT ON orders TO reader");
        }
    }

    @Test
    void dataAndMetadataRestrictionsApplyToTheirSqlFunctions() {
        for (boolean inherited : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_DATA, inherited);
            fixture.assertRestricted(new ExecuteDMLFunction(), "DELETE FROM orders");
            fixture.assertAllowed(new ExecuteDDLFunction());
            fixture.assertAllowed(new ExecuteDQLFunction());

            fixture.restrict(DBPDataSourcePermission.PERMISSION_EDIT_METADATA, inherited);
            fixture.assertRestricted(new ExecuteDDLFunction(), "DROP TABLE orders");
            fixture.assertRestricted(new ExecuteDCLFunction(), "REVOKE SELECT ON orders FROM reader");
            fixture.assertAllowed(new ExecuteDMLFunction());
            fixture.assertAllowed(new ExecuteDQLFunction());
        }
    }

    @Test
    void readOnlyConnectionStopsModificationsButAllowsReads() {
        Fixture fixture = new Fixture();
        fixture.connection.setConnectionReadOnly(true);
        fixture.assertRestricted(new ExecuteDMLFunction(), "DELETE FROM orders");
        fixture.assertRestricted(new ExecuteDDLFunction(), "DROP TABLE orders");
        fixture.assertRestricted(new ExecuteDCLFunction(), "GRANT SELECT ON orders TO reader");
        fixture.assertAllowed(new ExecuteDQLFunction());
    }

    @Test
    void reusedContextRespectsLiveRestrictionsAndConnectionOverrides() {
        Fixture fixture = new Fixture();
        ExecuteDMLFunction function = new ExecuteDMLFunction();
        fixture.assertAllowed(function);
        fixture.restrict(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS, true);
        fixture.assertRestricted(function, "DELETE FROM orders");
        // Explicit connection restrictions replace the connection type restrictions.
        fixture.connection.setModifyPermissions(List.of(DBPDataSourcePermission.PERMISSION_EDIT_METADATA));
        fixture.assertAllowed(function);
        fixture.connection.setModifyPermissions(null);
        fixture.assertRestricted(function, "DELETE FROM orders");
        fixture.type.setModifyPermissions(null);
        fixture.assertAllowed(function);
        fixture.connection.setConnectionReadOnly(true);
        fixture.assertRestricted(function, "DELETE FROM orders");
        fixture.connection.setConnectionReadOnly(false);
        fixture.assertAllowed(function);
    }

    private static class Fixture {
        private final DBPConnectionType type = new DBPConnectionType(DBPConnectionType.DEV);
        private final DataSourceDescriptor connection;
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
            DBSLogicalDataSource dataSource = Mockito.mock(DBSLogicalDataSource.class);
            Mockito.when(dataSource.getDataSourceContainer()).thenReturn(connection);
            Mockito.when(databaseContext.getDataSource()).thenReturn(dataSource);
        }

        private void restrict(@NotNull DBPDataSourcePermission permission, boolean inherited) {
            if (inherited) {
                type.setModifyPermissions(List.of(permission));
            } else {
                connection.setModifyPermissions(List.of(permission));
            }
        }

        private void assertRestricted(@NotNull ExecuteSQLFunction function, @NotNull String sql) {
            DBException error = Assertions.assertThrows(DBException.class,
                () -> function.executeQueries(context, Map.of(ExecuteSQLFunction.SQL_PARAM, sql), null, 0));
            Assertions.assertEquals("SQL execution is restricted by connection settings", error.getMessage());
            Mockito.verify(databaseContext, Mockito.never()).getExecutionContext();
        }

        private void assertAllowed(@NotNull ExecuteSQLFunction function) {
            // Stop at argument validation to verify authorization without executing SQL against a database.
            DBException error = Assertions.assertThrows(DBException.class,
                () -> function.executeQueries(context, Map.of(), null, 0));
            Assertions.assertEquals("Parameter '" + ExecuteSQLFunction.SQL_PARAM + "' not specified", error.getMessage());
        }
    }
}
