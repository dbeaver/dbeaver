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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for the foreign key lookup of dbeaver/dbeaver#43454.
 *
 * <p>Outgoing keys must be filtered by {@code CONSTRAINT_SCHEMA}. Matching only
 * the constraint name mixes ON DELETE / ON UPDATE rules from another schema.
 */
public class MySQLForeignKeyLoadTest extends DBeaverUnitTest {

    @Test
    public void outgoingForeignKeysFilterByConstraintSchema() {
        String sql = MySQLTable.buildForeignKeysQuery(false);
        Assertions.assertTrue(sql.contains("rc.CONSTRAINT_SCHEMA = ?"), sql);
        Assertions.assertTrue(sql.contains("rc.TABLE_NAME = ?"), sql);
        Assertions.assertTrue(sql.contains("kcu.CONSTRAINT_SCHEMA = rc.CONSTRAINT_SCHEMA"), sql);
        Assertions.assertTrue(sql.contains("ORDER BY rc.CONSTRAINT_NAME, kcu.ORDINAL_POSITION"), sql);
        Assertions.assertFalse(sql.contains("UNIQUE_CONSTRAINT_SCHEMA = ?"), sql);
    }

    @Test
    public void incomingReferencesFilterByReferencedTable() {
        String sql = MySQLTable.buildForeignKeysQuery(true);
        Assertions.assertTrue(sql.contains("rc.UNIQUE_CONSTRAINT_SCHEMA = ?"), sql);
        Assertions.assertTrue(sql.contains("rc.REFERENCED_TABLE_NAME = ?"), sql);
        Assertions.assertFalse(sql.contains("rc.TABLE_NAME = ?"), sql);
        Assertions.assertFalse(sql.contains("ORDER BY"), sql);
    }
}
