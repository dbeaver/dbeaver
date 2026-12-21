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
package org.jkiss.dbeaver.ext.mssql.model;

import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

public class SQLServerDialectSybaseTest extends DBeaverUnitTest {
    @Test
    public void recognizesTheEntireSysSchemaOnlyForSapIQ() {
        SQLServerDialectSybase dialect = new SQLServerDialectSybase();
        Assertions.assertFalse(dialect.isSystemCatalogRelation("SYS", "SYSUSER"));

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
