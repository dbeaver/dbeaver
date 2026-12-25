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
package org.jkiss.dbeaver.model.sql;

import org.jkiss.dbeaver.ext.clickhouse.model.ClickhouseSQLDialect;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerDialectSybase;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDialect;
import org.jkiss.dbeaver.ext.oracle.model.OracleSQLDialect;
import org.jkiss.dbeaver.ext.sqlite.model.SQLiteSQLDialect;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

public class SQLSystemCatalogTest extends DBeaverUnitTest {
    @Test
    void explicitCatalogRulesReplaceGenericMetadataLookup() {
        Assertions.assertTrue(new GenericSQLDialect().requiresSystemCatalogMetadata());
        SQLDialect named = GenericSQLDialect.withSystemCatalog(GenericSQLDialect.INFORMATION_SCHEMA_IGNORE_CASE);
        Assertions.assertFalse(named.requiresSystemCatalogMetadata());
        Assertions.assertTrue(named.isSystemCatalogRelation("information_schema", "views"));
        SQLDialect disabled = GenericSQLDialect.withSystemCatalog(GenericSQLDialect.NO_SYSTEM_CATALOG);
        Assertions.assertFalse(disabled.requiresSystemCatalogMetadata());
        Assertions.assertFalse(disabled.isSystemCatalogRelation("information_schema", "views"));
    }

    @Test
    void matchesOnlyTheInformationSchemaNamesSupportedByTheDialect() {
        SQLDialect clickhouse = new ClickhouseSQLDialect();
        Assertions.assertTrue(clickhouse.isSystemCatalogRelation("system", "query_log"));
        Assertions.assertFalse(clickhouse.isSystemCatalogRelation("default", "query_log"));
        Assertions.assertTrue(clickhouse.isSystemCatalogRelation("information_schema", "views"));
        Assertions.assertTrue(clickhouse.isSystemCatalogRelation("INFORMATION_SCHEMA", "COLUMNS"));
        Assertions.assertFalse(clickhouse.isSystemCatalogRelation("Information_Schema", "tables"));
        Assertions.assertTrue(new MySQLDialect().isSystemCatalogRelation("Information_Schema", "tables"));
    }

    @Test
    void distinguishesSystemSchemasFromReservedTableNames() {
        SQLDialect oracle = new OracleSQLDialect();
        Assertions.assertTrue(oracle.isSystemCatalogRelation("MDSYS", "ALL_SDO_GEOM_METADATA"));
        Assertions.assertFalse(oracle.isSystemCatalogRelation("IX", "ORDERS_QUEUETABLE"));
        Assertions.assertFalse(oracle.isSystemCatalogRelation("APP", "ALL_TABLES"));

        SQLDialect sqlite = new SQLiteSQLDialect();
        Assertions.assertTrue(sqlite.isSystemCatalogRelation("main", "sqlite_schema"));
        Assertions.assertFalse(sqlite.isSystemCatalogRelation("main", "orders"));
    }

    @Test
    void recognizesTheEntireSysSchemaOnlyForSapIQ() {
        SQLServerDialectSybase dialect = new SQLServerDialectSybase();
        JDBCDataSource dataSource = Mockito.mock(JDBCDataSource.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(dataSource.getContainer().getDriver().getSampleURL()).thenReturn("jdbc:sybase:Tds:localhost");
        Mockito.when(dataSource.getInfo().getDatabaseProductName()).thenReturn("Adaptive Server Enterprise");
        dialect.initDriverSettings(Mockito.mock(JDBCSession.class), dataSource, Mockito.mock(JDBCDatabaseMetaData.class));

        Assertions.assertTrue(dialect.isSystemCatalogRelation("dbo", "sysobjects"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("dbo", "orders"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("SYS", "SYSUSER"));

        Mockito.when(dataSource.getInfo().getDatabaseProductName()).thenReturn("SAP IQ");
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYS", "SYSUSER"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("app", "SYSUSER"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("dbo", "orders"));
    }
}
