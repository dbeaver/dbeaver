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
package org.jkiss.dbeaver.ext.starrocks.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class StarRocksDialectTest extends DBeaverUnitTest {
    @Test
    public void recognizesSystemCatalogRelations() {
        StarRocksDialect dialect = new StarRocksDialect();
        Assertions.assertTrue(dialect.isSystemCatalogRelation("information_schema", "materialized_views"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("information_schema", "be_logs"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("Information_Schema", "columns"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("analytics", "be_logs"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("system", "tables"));
    }
}
