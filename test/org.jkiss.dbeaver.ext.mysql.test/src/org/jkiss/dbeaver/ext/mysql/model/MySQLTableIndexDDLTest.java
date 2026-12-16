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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Map;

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

    @NotNull
    private static MySQLTable createTable() {
        MySQLTable table = Mockito.mock(MySQLTable.class);
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new MySQLDialect());
        Mockito.when(table.getDataSource()).thenReturn(dataSource);
        Mockito.when(table.getName()).thenReturn("order items");
        Mockito.when(table.getFullyQualifiedName(DBPEvaluationContext.DDL)).thenReturn("source.`order items`");
        return table;
    }

    @Test
    public void unsavedIndexUsesModelWithoutChangingItsName() throws DBException {
        MySQLTable table = createTable();
        Mockito.when(table.isPersisted()).thenReturn(true);
        MySQLTableColumn column = new MySQLTableColumn(table);
        column.setName("item code");
        MySQLTableIndex index = new MySQLTableIndex(table, false, "new index", MySQLConstants.INDEX_TYPE_BTREE, null, false);
        index.addColumn(new MySQLTableIndexColumn(index, column, 1, false, false, "10"));

        String ddl = index.getObjectDefinitionText(monitor, Map.of(DBPScriptObject.OPTION_FULLY_QUALIFIED_NAMES, false));
        Assertions.assertEquals("CREATE UNIQUE INDEX `new index` USING BTREE ON `order items` (`item code` (10) DESC);", ddl.trim());
        Assertions.assertEquals("new index", index.getName());
        Mockito.verify(table, Mockito.never()).getDDL(Mockito.any(), Mockito.anyMap());
    }

    @Test
    public void alterTableRespectsQualifiedNamesOption() throws DBException {
        MySQLTable table = createTable();
        Mockito.when(table.getDDL(Mockito.eq(monitor), Mockito.anyMap())).thenReturn(MYSQL_DDL);
        MySQLTableIndex index = new MySQLTableIndex(table, false, "PRIMARY", DBSIndexType.OTHER, null, true);

        Assertions.assertEquals(
            "ALTER TABLE source.`order items` ADD PRIMARY KEY (`id`)",
            index.getObjectDefinitionText(monitor, Map.of()));
        Assertions.assertEquals(
            "ALTER TABLE `order items` ADD PRIMARY KEY (`id`)",
            index.getObjectDefinitionText(monitor, Map.of(DBPScriptObject.OPTION_FULLY_QUALIFIED_NAMES, false)));
    }

    @Test
    public void mariaDBVectorKeyKeepsOptions() {
        String key = "VECTOR KEY `vec` (`embedding`) M=8 DISTANCE=cosine";
        String ddl = "CREATE TABLE `t` (\n  `embedding` vector(3) NOT NULL,\n  " + key + "\n)";
        Assertions.assertEquals(key, MySQLTableIndex.findIndexDefinition(ddl, "vec"));
    }

    @Test
    public void quotedNewlinesDoNotSplitDefinitions() {
        String key = "KEY `idx``\nname` (`a\nb`) COMMENT 'one,\n  KEY fake (a)\nthree'";
        String ddl = "CREATE TABLE `t(` (\n  `a\nb` int,\n  " + key + ",\n  KEY `next` (`a\nb`)\n)";
        Assertions.assertEquals(key, MySQLTableIndex.findIndexDefinition(ddl, "idx`\nname"));
        Assertions.assertEquals("KEY `next` (`a\nb`)", MySQLTableIndex.findIndexDefinition(ddl, "next"));
        Assertions.assertNull(MySQLTableIndex.findIndexDefinition(ddl, "fake"));
    }

    @Test
    public void nestedExpressionsAndEscapedQuotesDoNotSplitDefinitions() {
        String key = "KEY \"idx\nname\" ((concat(\"a\", 'it\\'s (,)', \"b\"))) /*!80000 INVISIBLE */";
        String ddl = "CREATE TABLE \"t\" (\"a\" text, \"b\" text, " + key + ", KEY \"other\" (\"a\"(5)))";
        Assertions.assertEquals(key, MySQLTableIndex.findIndexDefinition(ddl, "idx\nname"));
        Assertions.assertEquals("KEY \"other\" (\"a\"(5))", MySQLTableIndex.findIndexDefinition(ddl, "other"));
    }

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
