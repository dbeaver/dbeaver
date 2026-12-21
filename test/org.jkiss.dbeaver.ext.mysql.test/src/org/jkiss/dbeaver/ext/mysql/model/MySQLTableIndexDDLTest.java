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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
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

    @Nullable
    private static String findIndexDefinition(@NotNull String ddl, @NotNull String name) {
        return MySQLTableIndex.findIndexDefinition(ddl, name, true);
    }

    @Test
    public void noBackslashEscapesPreservesLiteralBackslashes() {
        String key = "KEY `idx` (`path`) COMMENT 'path\\'";
        String ddl = "CREATE TABLE t (`path` varchar(32) DEFAULT 'dir\\', " + key + ", KEY `other` (`path`))";
        Assertions.assertEquals(key, MySQLTableIndex.findIndexDefinition(ddl, "idx", false));
        Assertions.assertEquals("KEY `other` (`path`)", MySQLTableIndex.findIndexDefinition(ddl, "other", false));
    }

    @Test
    public void tokuDBClusteringKeysKeepModifiers() {
        String key = "CLUSTERING KEY `idx` (`a`)";
        String unique = "UNIQUE CLUSTERING KEY `uq` (`b`)";
        String ddl = "CREATE TABLE t (a int, b int, " + key + ", " + unique + ") ENGINE=TokuDB";
        Assertions.assertEquals(key, findIndexDefinition(ddl, "idx"));
        Assertions.assertEquals(unique, findIndexDefinition(ddl, "uq"));
    }

    // Mockito's subclass in OSGi cannot intercept the package-private method across class loaders.
    public abstract static class TestTable extends MySQLTable {
        protected TestTable(@NotNull MySQLCatalog catalog) {
            super(catalog);
        }

        @Nullable
        @Override
        public abstract String getIndexDefinition(@NotNull DBRProgressMonitor monitor, @NotNull String indexName) throws DBException;
    }

    @NotNull
    private static MySQLTable createTable() {
        MySQLTable table = Mockito.mock(TestTable.class);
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
        Mockito.verify(table, Mockito.never()).getIndexDefinition(Mockito.any(), Mockito.anyString());
    }

    @Test
    public void alterTableRespectsQualifiedNamesOption() throws DBException {
        MySQLTable table = createTable();
        Mockito.when(table.getIndexDefinition(monitor, "PRIMARY")).thenReturn("PRIMARY KEY (`id`)");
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
        Assertions.assertEquals(key, findIndexDefinition(ddl, "vec"));
    }

    @Test
    public void quotedNewlinesDoNotSplitDefinitions() {
        String key = "KEY `idx``\nname` (`a\nb`) COMMENT 'one,\n  KEY fake (a)\nthree'";
        String ddl = "CREATE TABLE `t(` (\n  `a\nb` int,\n  " + key + ",\n  KEY `next` (`a\nb`)\n)";
        Assertions.assertEquals(key, findIndexDefinition(ddl, "idx`\nname"));
        Assertions.assertEquals("KEY `next` (`a\nb`)", findIndexDefinition(ddl, "next"));
        Assertions.assertNull(findIndexDefinition(ddl, "fake"));
    }

    @Test
    public void nestedExpressionsAndEscapedQuotesDoNotSplitDefinitions() {
        String key = "KEY \"idx\nname\" ((concat(\"a\", 'it\\'s (,)', \"b\"))) /*!80000 INVISIBLE */";
        String ddl = "CREATE TABLE \"t\" (\"a\" text, \"b\" text, " + key + ", KEY \"other\" (\"a\"(5)))";
        Assertions.assertEquals(key, findIndexDefinition(ddl, "idx\nname"));
        Assertions.assertEquals("KEY \"other\" (\"a\"(5))", findIndexDefinition(ddl, "other"));
    }

    @Test
    public void primaryKey() {
        Assertions.assertEquals("PRIMARY KEY (`id`)", findIndexDefinition(MYSQL_DDL, "PRIMARY"));
    }

    @Test
    public void keyTypesAreKept() {
        Assertions.assertEquals("UNIQUE KEY `uq_code` (`code`)", findIndexDefinition(MYSQL_DDL, "uq_code"));
        Assertions.assertEquals("SPATIAL KEY `sp_pt` (`pt`)", findIndexDefinition(MYSQL_DDL, "sp_pt"));
        Assertions.assertEquals("FULLTEXT KEY `ft_body` (`body`)", findIndexDefinition(MYSQL_DDL, "ft_body"));
    }

    @Test
    public void optionsAfterColumnsAreKept() {
        Assertions.assertEquals(
            "KEY `idx_customer_date` (`customer_id`,`created_at` DESC) USING BTREE COMMENT 'reports, (with) ''quotes'''",
            findIndexDefinition(MYSQL_DDL, "idx_customer_date"));
        Assertions.assertEquals("KEY `idx_prefix` (`code`(10))", findIndexDefinition(MYSQL_DDL, "idx_prefix"));
        Assertions.assertEquals(
            "KEY `idx_invisible` (`created_at`) /*!80000 INVISIBLE */",
            findIndexDefinition(MYSQL_DDL, "idx_invisible"));
        Assertions.assertEquals(
            "KEY `idx_func` ((cast(`created_at` as date)))",
            findIndexDefinition(MYSQL_DDL, "idx_func"));
    }

    @Test
    public void lastKeyHasNoTrailingComma() {
        Assertions.assertEquals("FULLTEXT KEY `ft_body` (`body`)", findIndexDefinition(MARIADB_DDL, "ft_body"));
    }

    @Test
    public void mariaDBOptionsAreKept() {
        Assertions.assertEquals("UNIQUE KEY `uq_hash` (`body`) USING HASH", findIndexDefinition(MARIADB_DDL, "uq_hash"));
        Assertions.assertEquals("KEY `idx_ignored` (`created_at`) IGNORED", findIndexDefinition(MARIADB_DDL, "idx_ignored"));
    }

    @Test
    public void backtickInNameIsUnescaped() {
        Assertions.assertEquals("KEY `idx``tick` (`we``ird`)", findIndexDefinition(MYSQL_DDL, "idx`tick"));
    }

    @Test
    public void ansiQuotesAndUnquotedNames() {
        String ansi = "CREATE TABLE \"t\" (\n  \"a\" int,\n  KEY \"idx \"\"a\" (\"a\")\n)";
        Assertions.assertEquals("KEY \"idx \"\"a\" (\"a\")", findIndexDefinition(ansi, "idx \"a"));
        String bare = "CREATE TABLE t (\n  a int,\n  KEY idx_a (a),\n  KEY idx_b (b)\n)";
        Assertions.assertEquals("KEY idx_a (a)", findIndexDefinition(bare, "idx_a"));
    }

    @Test
    public void namesMatchExactly() {
        // A name that is a prefix of another index name, or differs in case, must not match
        Assertions.assertNull(findIndexDefinition(MYSQL_DDL, "idx"));
        Assertions.assertNull(findIndexDefinition(MYSQL_DDL, "UQ_CODE"));
        Assertions.assertNull(findIndexDefinition(MYSQL_DDL, "missing"));
    }

    @Test
    public void columnsAreNotKeys() {
        Assertions.assertNull(findIndexDefinition(MYSQL_DDL, "code"));
    }
}
