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
package org.jkiss.dbeaver.ext.altibase.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class AltibaseSQLDialectTest extends DBeaverUnitTest {
    @Test
    public void recognizesSchemaMetadataButExcludesAccountData() {
        AltibaseSQLDialect dialect = new AltibaseSQLDialect();
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYSTEM_", "SYS_INDEX_COLUMNS_"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYSTEM_", "SYS_PART_KEY_COLUMNS_"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYSTEM_", "SYS_PROC_PARAS_"));
        Assertions.assertTrue(dialect.isSystemCatalogRelation("SYSTEM_", "SYS_TRIGGER_DML_TABLES_"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("SYSTEM_", "SYS_USERS_"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("SYSTEM_", "SYS_PASSWORD_HISTORY_"));
        Assertions.assertFalse(dialect.isSystemCatalogRelation("APP", "SYS_TABLES_"));
    }
}
