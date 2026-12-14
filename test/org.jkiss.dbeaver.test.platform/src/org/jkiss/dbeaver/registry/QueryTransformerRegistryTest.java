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
package org.jkiss.dbeaver.registry;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.GenericConstants;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerDataSource;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerDialectMssql;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.oracle.model.OracleDataSource;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDataSource;
import org.jkiss.dbeaver.ext.sqlite.model.SQLiteMetaModel;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCQueryTransformType;
import org.jkiss.dbeaver.model.exec.DBCQueryTransformer;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.DBCStatementType;
import org.jkiss.dbeaver.model.exec.QueryTransformerRegistry;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.registry.driver.DriverDescriptor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QueryTransformerRegistryTest extends DBeaverUnitTest {
    private final QueryTransformerRegistry transformers = QueryTransformerRegistry.getInstance();

    @Test
    void discoversBuiltInSupportWithoutOpeningAConnection() {
        DBPDriver postgres = getDriver("postgresql", "postgres-jdbc");
        DBPDriver oracle = getDriver("oracle", "oracle_thin");

        assertTrue(transformers.supports(postgres, DBCQueryTransformType.RESULT_SET_LIMIT));
        assertTrue(transformers.supports(postgres, DBCQueryTransformType.FETCH_ALL_TABLE));
        assertFalse(transformers.supports(oracle, DBCQueryTransformType.RESULT_SET_LIMIT));
        assertNull(transformers.create(mock(OracleDataSource.class), DBCQueryTransformType.RESULT_SET_LIMIT));
    }

    @Test
    void usesTheSameMetaModelSelectionAsGenericConnections() {
        var driver = new DriverDescriptor(DataSourceProviderRegistry.getInstance().getDataSourceProvider("generic"), "custom-test");
        driver.setDriverClassName("example.CustomDriver", false);
        assertFalse(transformers.supports(driver, DBCQueryTransformType.RESULT_SET_LIMIT));

        driver.setDriverClassName("org.postgresql.Driver", false);
        assertTrue(transformers.supports(driver, DBCQueryTransformType.RESULT_SET_LIMIT));
        assertFalse(transformers.supports(driver, DBCQueryTransformType.FETCH_ALL_TABLE));

        driver.setDriverParameter(GenericConstants.PARAM_META_MODEL, "sqlite", false);
        assertSame(SQLiteMetaModel.class, driver.getDataSourceProvider().getQueryTransformerMetaModelClass(driver));
    }

    @Test
    void runningQueriesUseTheOpenDataSourceRatherThanTheReplacementDriver() throws DBCException {
        DBPDataSourceContainer container = mock(DBPDataSourceContainer.class);
        when(container.getDriver()).thenReturn(getDriver("mysql", "mysql8"));
        var postgres = mock(PostgreDataSource.class);
        when(postgres.getContainer()).thenReturn(container);
        assertEquals("SELECT * FROM test\nLIMIT 20 OFFSET 10", transformPage(postgres));

        var generic = mock(GenericDataSource.class);
        when(generic.getContainer()).thenReturn(container);
        doReturn(SQLiteMetaModel.class).when(generic).getQueryTransformerMetaModelClass();
        assertEquals("SELECT * FROM test\nLIMIT 30", transformPage(generic));
    }

    @Test
    void createsFreshTransformersWithDriverSpecificSyntax() throws DBCException {
        var postgres = mock(PostgreDataSource.class);
        assertEquals("SELECT * FROM test\nLIMIT 20 OFFSET 10", transformPage(postgres));
        assertEquals("SELECT * FROM test\nLIMIT 10, 20", transformPage(mock(MySQLDataSource.class)));

        DBCQueryTransformer first = transformers.create(postgres, DBCQueryTransformType.RESULT_SET_LIMIT);
        DBCQueryTransformer second = transformers.create(postgres, DBCQueryTransformType.RESULT_SET_LIMIT);
        assertNotNull(first);
        assertNotNull(second);
        assertNotSame(first, second);
        assertNotNull(transformers.create(postgres, DBCQueryTransformType.FETCH_ALL_TABLE));
    }

    @Test
    void forcesSqlServerTopForTableFunctionsWhenSqlLimitsAreDisabled() throws DBCException {
        DBCSession session = sqlServerSession();
        String sql = "SELECT * FROM dbo.test_function()";
        DBCStatement statement = mock(DBCStatement.class);
        when(session.prepareStatement(eq(DBCStatementType.QUERY), startsWith("SELECT TOP 5 "), eq(false), eq(false), eq(false)))
            .thenReturn(statement);

        assertSame(statement, DBUtils.makeStatement(null, session, DBCStatementType.QUERY, sql, 0, 5));
        verify(statement, never()).setLimit(anyLong(), anyLong());
    }

    @Test
    void skipsSqlServerStatementLimitForSequenceQueries() throws DBCException {
        DBCSession session = sqlServerSession();
        String sql = "SELECT NEXT VALUE FOR dbo.test_sequence";
        DBCStatement statement = mock(DBCStatement.class);
        when(session.prepareStatement(DBCStatementType.QUERY, sql, false, false, false)).thenReturn(statement);

        assertSame(statement, DBUtils.makeStatement(null, session, DBCStatementType.QUERY, sql, 0, 5));
        verify(statement, never()).setLimit(anyLong(), anyLong());
    }

    @NotNull
    private static DBCSession sqlServerSession() {
        var dataSource = mock(SQLServerDataSource.class);
        when(dataSource.getSQLDialect()).thenReturn(new SQLServerDialectMssql());
        var container = mock(DBPDataSourceContainer.class);
        when(container.getPreferenceStore()).thenReturn(mock(DBPPreferenceStore.class));
        when(dataSource.getContainer()).thenReturn(container);
        DBCSession session = mock(DBCSession.class);
        when(session.getDataSource()).thenReturn(dataSource);
        return session;
    }

    @NotNull
    private String transformPage(@NotNull DBPDataSource dataSource) throws DBCException {
        DBCQueryTransformer transformer = transformers.create(dataSource, DBCQueryTransformType.RESULT_SET_LIMIT);
        assertNotNull(transformer);
        transformer.setParameters(10L, 20L);
        return transformer.transformQueryString(new SQLQuery(null, "SELECT * FROM test"));
    }

    @NotNull
    private static DBPDriver getDriver(@NotNull String provider, @NotNull String driver) {
        DBPDriver descriptor = DataSourceProviderRegistry.getInstance().getDataSourceProvider(provider).getDriver(driver);
        assertNotNull(descriptor);
        return descriptor;
    }
}
