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
package org.jkiss.dbeaver.ext.oracle.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class OracleSQLDialectTest extends DBeaverUnitTest {
    @Test
    public void recognizesSystemOwnersButNotSampleOrUserSchemas() {
        OracleSQLDialect dialect = new OracleSQLDialect();
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYS", "ALL_TABLES"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYSTEM", "HELP"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("MDSYS", "ALL_SDO_GEOM_METADATA"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("IX", "ORDERS_QUEUETABLE"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("APP", "ALL_TABLES"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("sys", "ALL_TABLES"));
    }
}
