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
package org.jkiss.dbeaver.ext.hive.model;

import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class HiveSQLDialectTest extends DBeaverUnitTest {
    @Test
    void recognizesInformationSchemaOnlyOnSupportedServers() {
        GenericDataSource dataSource = Mockito.mock(GenericDataSource.class, Mockito.RETURNS_DEEP_STUBS);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCDatabaseMetaData metadata = Mockito.mock(JDBCDatabaseMetaData.class);
        HiveSQLDialect dialect = new HiveSQLDialect();

        Mockito.when(dataSource.isServerVersionAtLeast(3, 0)).thenReturn(false);
        dialect.initDriverSettings(session, dataSource, metadata);
        Assertions.assertFalse(dialect.isSystemCatalogRelation("information_schema", "views"));

        Mockito.when(dataSource.isServerVersionAtLeast(3, 0)).thenReturn(true);
        dialect.initDriverSettings(session, dataSource, metadata);
        Assertions.assertTrue(dialect.isSystemCatalogRelation("information_schema", "views"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("INFORMATION_SCHEMA", "SCHEMATA"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("default", "views"));
    }
}
