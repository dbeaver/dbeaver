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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class ClickhouseDialectTest extends DBeaverUnitTest {
    @Test
    public void recognizesSystemCatalogRelations() {
        ClickhouseSQLDialect dialect = new ClickhouseSQLDialect();
        Assertions.assertFalse(dialect.requiresSystemCatalogMetadata());
        Assertions.assertTrue(dialect.isSystemCatalogRelation("system", "tables"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("system", "columns"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("information_schema", "tables"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("information_schema", "views"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("system", "data_skipping_indices"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("system", "projections"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("system", "query_log"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("system", "processes"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("INFORMATION_SCHEMA", "COLUMNS"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("Information_Schema", "tables"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("SYSTEM", "tables"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("default", "tables"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("default", "query_log"));
    }

    @Test
    public void quoteStatusStringTest() {
        final ClickhouseSQLDialect dialect = new ClickhouseSQLDialect();

        Assertions.assertFalse(dialect.mustBeQuoted("test", false));
        Assertions.assertFalse(dialect.mustBeQuoted("testNAME", false));
        Assertions.assertFalse(dialect.mustBeQuoted("Test", false));
        Assertions.assertFalse(dialect.mustBeQuoted("TEST", false));

        Assertions.assertTrue(dialect.mustBeQuoted("тест", false));
        Assertions.assertTrue(dialect.mustBeQuoted("  test  ", false));
        Assertions.assertTrue(dialect.mustBeQuoted("њен", false));
        Assertions.assertTrue(dialect.mustBeQuoted("भिडियोहरू", false));
        Assertions.assertTrue(dialect.mustBeQuoted("名错误", false));
        Assertions.assertTrue(dialect.mustBeQuoted("თახვი", false));

        Assertions.assertTrue(dialect.mustBeQuoted("default", false));
        Assertions.assertTrue(dialect.mustBeQuoted("DEFAULT", false));
        Assertions.assertTrue(dialect.mustBeQuoted("SYSTEM", false));
        Assertions.assertTrue(dialect.mustBeQuoted("system", false));
    }
}
