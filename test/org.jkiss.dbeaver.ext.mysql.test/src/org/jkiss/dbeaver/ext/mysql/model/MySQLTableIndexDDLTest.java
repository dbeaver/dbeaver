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

public class MySQLTableIndexDDLTest extends DBeaverUnitTest {

    // SHOW CREATE TABLE output of MySQL 8.4
    private static final String MYSQL_DDL = """
        CREATE TABLE `orders` (
          `id` int NOT NULL AUTO_INCREMENT,
          `code` varchar(100) DEFAULT NULL,
          `we``ird` int DEFAULT NULL,
          PRIMARY KEY (`id`),
          UNIQUE KEY `uq_code` (`code`),
          KEY `idx_customer_date` (`customer_id`,`created_at` DESC) USING BTREE COMMENT 'reports, (with) ''quotes''',
          KEY `idx_prefix` (`code`(10)),
          KEY `idx_invisible` (`created_at`) /*!80000 INVISIBLE */,
          KEY `idx``tick` (`we``ird`),
          SPATIAL KEY `sp_pt` (`pt`),
          KEY `idx_func` ((cast(`created_at` as date))),
          FULLTEXT KEY `ft_body` (`body`)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci""";

    // SHOW CREATE TABLE output of MariaDB 11.4
    private static final String MARIADB_DDL = """
        CREATE TABLE `orders` (
          `id` int(11) NOT NULL AUTO_INCREMENT,
          PRIMARY KEY (`id`),
          UNIQUE KEY `uq_hash` (`body`) USING HASH,
          KEY `idx_ignored` (`created_at`) IGNORED,
          FULLTEXT KEY `ft_body` (`body`)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci""";

    @Test
    public void primaryKey() {
        Assertions.assertEquals("PRIMARY KEY (`id`)", MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "PRIMARY"));
    }

    @Test
    public void keyTypesAreKept() {
        Assertions.assertEquals("UNIQUE KEY `uq_code` (`code`)", MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "uq_code"));
        Assertions.assertEquals("SPATIAL KEY `sp_pt` (`pt`)", MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "sp_pt"));
        Assertions.assertEquals("FULLTEXT KEY `ft_body` (`body`)", MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "ft_body"));
    }

    @Test
    public void optionsAfterColumnsAreKept() {
        Assertions.assertEquals(
            "KEY `idx_customer_date` (`customer_id`,`created_at` DESC) USING BTREE COMMENT 'reports, (with) ''quotes'''",
            MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "idx_customer_date"));
        Assertions.assertEquals("KEY `idx_prefix` (`code`(10))", MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "idx_prefix"));
        Assertions.assertEquals(
            "KEY `idx_invisible` (`created_at`) /*!80000 INVISIBLE */",
            MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "idx_invisible"));
        Assertions.assertEquals(
            "KEY `idx_func` ((cast(`created_at` as date)))",
            MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "idx_func"));
    }

    @Test
    public void lastKeyHasNoTrailingComma() {
        Assertions.assertEquals("FULLTEXT KEY `ft_body` (`body`)", MySQLTableIndex.findIndexDefinition(MARIADB_DDL, "ft_body"));
    }

    @Test
    public void mariaDBOptionsAreKept() {
        Assertions.assertEquals("UNIQUE KEY `uq_hash` (`body`) USING HASH", MySQLTableIndex.findIndexDefinition(MARIADB_DDL, "uq_hash"));
        Assertions.assertEquals("KEY `idx_ignored` (`created_at`) IGNORED", MySQLTableIndex.findIndexDefinition(MARIADB_DDL, "idx_ignored"));
    }

    @Test
    public void backtickInNameIsUnescaped() {
        Assertions.assertEquals("KEY `idx``tick` (`we``ird`)", MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "idx`tick"));
    }

    @Test
    public void ansiQuotesAndUnquotedNames() {
        String ansi = "CREATE TABLE \"t\" (\n  \"a\" int,\n  KEY \"idx \"\"a\" (\"a\")\n)";
        Assertions.assertEquals("KEY \"idx \"\"a\" (\"a\")", MySQLTableIndex.findIndexDefinition(ansi, "idx \"a"));
        String bare = "CREATE TABLE t (\n  a int,\n  KEY idx_a (a),\n  KEY idx_b (b)\n)";
        Assertions.assertEquals("KEY idx_a (a)", MySQLTableIndex.findIndexDefinition(bare, "idx_a"));
    }

    @Test
    public void namesMatchExactly() {
        // A name that is a prefix of another index name, or differs in case, must not match
        Assertions.assertNull(MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "idx"));
        Assertions.assertNull(MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "UQ_CODE"));
        Assertions.assertNull(MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "missing"));
    }

    @Test
    public void columnsAreNotKeys() {
        Assertions.assertNull(MySQLTableIndex.findIndexDefinition(MYSQL_DDL, "code"));
    }
}
