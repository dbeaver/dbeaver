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
package org.jkiss.dbeaver.model.lsm.test.parity;

import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.Trees;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class SQLStandardMySqlCreateTableParityTest {
    @Test
    void recognizesTableOptionsInOrder() {
        var table = createTable("""
            CREATE TABLE registry_cards (card_id BIGINT)
            ENGINE = 'InnoDB', AUTO_INCREMENT 180 DEFAULT CHARSET = utf8mb4
            DEFAULT COLLATE utf8mb4_bin COMMENT = 'registry inventory'
            """);
        assertRuleTexts(table, SQLStandardParser.RULE_mysqlTableOption,
            "ENGINE='InnoDB'", "AUTO_INCREMENT180", "DEFAULTCHARSET=utf8mb4",
            "DEFAULTCOLLATEutf8mb4_bin", "COMMENT='registry inventory'");
    }

    @Test
    void keepsCtasQueryAfterStorageOptions() {
        var table = createTable("""
            CREATE TABLE cached_routes ENGINE = InnoDB CHAR SET utf8mb4 AS SELECT 1 AS route_id
            """);
        var ctas = SQLStandardParityAssertions.onlyRule(table, SQLStandardParser.RULE_createTableAsQuery);
        assertRuleTexts(ctas, SQLStandardParser.RULE_mysqlTableCharacterSetOption, "CHARSETutf8mb4");
        assertRuleTexts(ctas, SQLStandardParser.RULE_directSubqueryExpression, "SELECT1ASroute_id");
    }

    @Test
    void distinguishesRangeBoundsAndMaxValueMarkers() {
        var scalar = createTable("""
            CREATE TABLE yearly_capacity (period_year INT) CHARACTER SET utf8mb4
            PARTITION BY RANGE (period_year) (
                PARTITION past VALUES LESS THAN (2044),
                PARTITION later VALUES LESS THAN MAXVALUE
            )
            """);
        assertRuleTexts(scalar, SQLStandardParser.RULE_mysqlTableCharacterSetOption, "CHARACTERSETutf8mb4");
        assertRuleTexts(scalar, SQLStandardParser.RULE_mysqlPartitionBound, "VALUESLESSTHAN(2044)", "VALUESLESSTHANMAXVALUE");
        assertRuleTexts(scalar, SQLStandardParser.RULE_mysqlPartitionMaxValue, "MAXVALUE");

        var columns = createTable("""
            CREATE TABLE routes_by_zone (zone_id INT, route_id INT)
            PARTITION BY RANGE COLUMNS (zone_id, route_id) (
                PARTITION local_routes VALUES LESS THAN (5, 800),
                PARTITION other_routes VALUES LESS THAN (MAXVALUE, MAXVALUE)
            )
            """);
        assertRuleTexts(columns, SQLStandardParser.RULE_mysqlPartitionColumns, "COLUMNS(zone_id,route_id)");
        assertRuleTexts(columns, SQLStandardParser.RULE_mysqlPartitionBound, "VALUESLESSTHAN(5,800)", "VALUESLESSTHAN(MAXVALUE,MAXVALUE)");
        assertRuleTexts(columns, SQLStandardParser.RULE_mysqlPartitionMaxValue, "MAXVALUE", "MAXVALUE");
    }

    @Test
    void recognizesListColumnTuples() {
        var table = createTable("""
            CREATE TABLE tariffs (currency VARCHAR(3), tier INT)
            PARTITION BY LIST COLUMNS (currency, tier) (
                PARTITION domestic VALUES IN (('CAD', 5), ('CAD', 8)),
                PARTITION overseas VALUES IN (('CHF', 9))
            )
            """);
        assertRuleTexts(table, SQLStandardParser.RULE_createTablePartitionMethod, "LISTCOLUMNS(currency,tier)");
        assertRuleTexts(table, SQLStandardParser.RULE_mysqlPartitionBound, "VALUESIN(('CAD',5),('CAD',8))", "VALUESIN(('CHF',9))");
    }

    @Test
    void recognizesHashAndKeyMethods() {
        var hash = createTable("""
            CREATE TABLE sensor_routes (sensor_id INT) PARTITION BY LINEAR HASH (sensor_id * 3) PARTITIONS 12
            """);
        assertRuleTexts(hash, SQLStandardParser.RULE_mysqlHashOrKeyPartitionMethod, "LINEARHASH(sensor_id*3)");
        assertRuleTexts(hash, SQLStandardParser.RULE_mysqlPartitionCount, "PARTITIONS12");

        var key = createTable("""
            CREATE TABLE sensor_routes (sensor_id INT PRIMARY KEY) PARTITION BY KEY ALGORITHM 2 () PARTITIONS 7
            """);
        assertRuleTexts(key, SQLStandardParser.RULE_mysqlHashOrKeyPartitionMethod, "KEYALGORITHM2()");
        assertRuleTexts(key, SQLStandardParser.RULE_mysqlPartitionKeyAlgorithm, "ALGORITHM2");
    }

    @Test
    void keepsExplicitSubpartitionsAndTheirOptionsInsideTheParent() {
        var table = createTable("""
            CREATE TABLE tariffs (year_code INT, vendor_id INT) ENGINE = InnoDB
            PARTITION BY RANGE (year_code) SUBPARTITION BY LINEAR KEY ALGORITHM = 2 (vendor_id) SUBPARTITIONS 2 (
                PARTITION archive_years VALUES LESS THAN (2031) STORAGE ENGINE = InnoDB COMMENT 'archive'
                    DATA DIRECTORY = '/archive/data' INDEX DIRECTORY '/archive/index' MAX_ROWS = 900 MIN_ROWS 7 TABLESPACE archive_ts (
                        SUBPARTITION archive_west ENGINE InnoDB,
                        SUBPARTITION archive_east COMMENT = 'east'
                    ),
                PARTITION future_years VALUES LESS THAN MAXVALUE (
                    SUBPARTITION future_west ENGINE InnoDB,
                    SUBPARTITION future_east ENGINE InnoDB
                )
            )
            """);
        assertRuleTexts(table, SQLStandardParser.RULE_mysqlSubpartitioning, "SUBPARTITIONBYLINEARKEYALGORITHM=2(vendor_id)SUBPARTITIONS2");
        var partitions = Trees.findAllRuleNodes(table, SQLStandardParser.RULE_mysqlPartitionDefinition).iterator();
        var archive = partitions.next();
        assertRuleTexts(archive, SQLStandardParser.RULE_mysqlSubpartitionDefinition,
            "SUBPARTITIONarchive_westENGINEInnoDB", "SUBPARTITIONarchive_eastCOMMENT='east'");
        assertRuleTexts(archive, SQLStandardParser.RULE_mysqlPartitionOption, "STORAGEENGINE=InnoDB", "COMMENT'archive'",
            "DATADIRECTORY='/archive/data'", "INDEXDIRECTORY'/archive/index'", "MAX_ROWS=900", "MIN_ROWS7", "TABLESPACEarchive_ts",
            "ENGINEInnoDB", "COMMENT='east'");
        assertRuleTexts(partitions.next(), SQLStandardParser.RULE_mysqlSubpartitionDefinition,
            "SUBPARTITIONfuture_westENGINEInnoDB", "SUBPARTITIONfuture_eastENGINEInnoDB");
        Assertions.assertFalse(partitions.hasNext());
    }

    @Test
    void keepsPartitionOfAndPartitionByDistinct() {
        var table = createTable("""
            CREATE TABLE archive.yearly_routes PARTITION OF archive.routes
            FOR VALUES FROM (MINVALUE) TO (MAXVALUE) PARTITION BY HASH (route_id)
            """);
        assertRuleTexts(table, SQLStandardParser.RULE_createTablePartitionOfClause, "PARTITIONOFarchive.routes");
        assertRuleTexts(table, SQLStandardParser.RULE_tablePartitionBound, "FORVALUESFROM(MINVALUE)TO(MAXVALUE)");
        assertRuleTexts(table, SQLStandardParser.RULE_createTablePartitioning, "PARTITIONBYHASH(route_id)");
    }

    @NotNull
    private static ParseTree createTable(@NotNull String sql) {
        return SQLStandardParityAssertions.onlyRule(SQLStandardParityAssertions.parse(sql), SQLStandardParser.RULE_createTableStatement);
    }

    private static void assertRuleTexts(@NotNull ParseTree tree, int rule, @NotNull String... texts) {
        Assertions.assertEquals(List.of(texts), Trees.findAllRuleNodes(tree, rule).stream().map(ParseTree::getText).toList());
    }
}
