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
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static org.jkiss.dbeaver.model.lsm.test.parity.SQLStandardParityAssertions.onlyRule;
import static org.jkiss.dbeaver.model.lsm.test.parity.SQLStandardParityAssertions.parse;

class SQLStandardPivotParityTest {
    @Test
    void keepsPivotOnTheLeftSourceOfAJoin() {
        var query = parse("""
            SELECT * FROM warehouse.depots
            PIVOT (SUM(units) AS total, COUNT(*) n FOR (zone, tier) IN ((4, 7) AS coast, (3, 8) inland)) AS totals
            JOIN sites USING (site_id)
            """);
        var join = (SQLStandardParser.JoinedTableContext) onlyRule(query, SQLStandardParser.RULE_joinedTable);
        var source = join.nonjoinedTableReference();
        Assertions.assertEquals("warehouse.depots", source.tableName().getText());
        Assertions.assertNull(source.correlationSpecification());
        Assertions.assertNull(source.tableReferenceHints());
        var pivot = source.tablePivotClause().pivotClause();
        assertRuleTexts(pivot, SQLStandardParser.RULE_pivotAggregateItem, "SUM(units)AStotal", "COUNT(*)n");
        Assertions.assertEquals("(zone,tier)", pivot.pivotForClause().pivotColumnList().getText());
        assertRuleTexts(pivot.pivotInList(), SQLStandardParser.RULE_pivotInItem, "(4,7)AScoast", "(3,8)inland");
        assertRuleTexts(pivot.pivotInList(), SQLStandardParser.RULE_pivotValueTuple, "(4,7)", "(3,8)");
        Assertions.assertEquals("AStotals", pivot.pivotResultAlias().getText());
        assertRuleTexts(join.naturalJoinTerm(0), SQLStandardParser.RULE_tableName, "sites");
        assertRuleTexts(join.naturalJoinTerm(0), SQLStandardParser.RULE_namedColumnsJoin, "USING(site_id)");
    }

    @Test
    void keepsGroupedJoinUnderThePivotSource() {
        var query = parse("""
            SELECT * FROM (depots JOIN sites USING (site_id))
            PIVOT (MAX(units) FOR zone IN ('east' AS east_zone, 'west'))
            """);
        var from = (SQLStandardParser.FromClauseContext) onlyRule(query, SQLStandardParser.RULE_fromClause);
        var source = from.tableReference().nonjoinedTableReference();
        assertRuleTexts(source.parenthesizedJoinedTable(), SQLStandardParser.RULE_tableName, "depots", "sites");
        assertRuleTexts(source.parenthesizedJoinedTable(), SQLStandardParser.RULE_namedColumnsJoin, "USING(site_id)");
        assertRuleTexts(source.tablePivotClause(), SQLStandardParser.RULE_pivotInItem, "'east'ASeast_zone", "'west'");
    }

    @Test
    void keepsDerivedInputAndResultAliasesSeparateInsideAParenthesizedSource() {
        var query = parse("""
            SELECT * FROM ((SELECT grade, mass FROM loads) src
            PIVOT (MAX(src.mass) FOR src.grade IN (7, 9)) totals) p
            """);
        var pivot = (SQLStandardParser.PivotClauseContext) onlyRule(query, SQLStandardParser.RULE_pivotClause);
        var source = Assertions.assertInstanceOf(
            SQLStandardParser.NonjoinedTableReferenceContext.class, pivot.getParent().getParent()
        );
        assertRuleTexts(source.derivedTable(), SQLStandardParser.RULE_tableName, "loads");
        Assertions.assertEquals("src", source.correlationSpecification().getText());
        Assertions.assertEquals("src.grade", pivot.pivotForClause().pivotColumnList().getText());
        Assertions.assertEquals("totals", pivot.pivotResultAlias().getText());
        var outer = Assertions.assertInstanceOf(SQLStandardParser.NonjoinedTableReferenceContext.class, source.getParent());
        Assertions.assertEquals("p", outer.correlationSpecification().getText());
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> ownsEachPivotXmlInputForm() {
        return Stream.of(
            new XmlInput("ANY", SQLStandardParser.RULE_pivotXmlAny, "ANY"),
            new XmlInput("'east', 'west'", SQLStandardParser.RULE_pivotInList, "'east','west'"),
            new XmlInput("SELECT DISTINCT code FROM sites WHERE active = 1", SQLStandardParser.RULE_directSubqueryExpression,
                "SELECTDISTINCTcodeFROMsitesWHEREactive=1")
        ).map(input -> DynamicTest.dynamicTest(input.sql(), () -> {
            var query = parse("SELECT * FROM loads PIVOT XML (COUNT(mass) FOR grade IN (" + input.sql() + "))");
            var pivot = onlyRule(query, SQLStandardParser.RULE_pivotXmlClause);
            assertRuleTexts(pivot, input.rule(), input.tokens());
        }));
    }

    @Test
    void ownsTupleUnpivotMappingsAndLabels() {
        var query = parse("""
            SELECT * FROM (SELECT west, east, west_count, east_count FROM depots) src
            UNPIVOT INCLUDE NULLS ((volume, frequency) FOR side IN ((west, west_count) AS 'W', (east, east_count) AS 'E')) emitted
            """);
        var unpivot = (SQLStandardParser.UnpivotClauseContext) onlyRule(query, SQLStandardParser.RULE_unpivotClause);
        Assertions.assertEquals("INCLUDENULLS", unpivot.unpivotNullMode().getText());
        Assertions.assertEquals("(volume,frequency)", unpivot.pivotColumnList().getText());
        Assertions.assertEquals("FORside", unpivot.pivotForClause().getText());
        assertRuleTexts(unpivot.pivotInList(), SQLStandardParser.RULE_pivotInItem, "(west,west_count)AS'W'", "(east,east_count)AS'E'");
        assertRuleTexts(unpivot.pivotInList(), SQLStandardParser.RULE_pivotItemAlias, "AS'W'", "AS'E'");
        Assertions.assertEquals("emitted", unpivot.pivotResultAlias().getText());
    }

    @Test
    void keepsUnpivotNullModeOptional() {
        var query = parse("""
            SELECT * FROM depots UNPIVOT (volume FOR side IN (west, east)),
            reserves UNPIVOT EXCLUDE NULLS (volume FOR side IN (upper, lower))
            """);
        assertRuleTexts(query, SQLStandardParser.RULE_unpivotClause,
            "UNPIVOT(volumeFORsideIN(west,east))", "UNPIVOTEXCLUDENULLS(volumeFORsideIN(upper,lower))");
        assertRuleTexts(query, SQLStandardParser.RULE_unpivotNullMode, "EXCLUDENULLS");
    }

    @Test
    void keepsPivotWordsAsOrdinaryNamesAndAliases() {
        var query = parse("""
            SELECT pivot, UNPIVOT(1)
            FROM pivot UNPIVOT, depots pivot (volume, side), reserves UNPIVOT (volume), inventory AS pivot (code)
            """);
        assertRuleTexts(query, SQLStandardParser.RULE_tableName, "pivot", "depots", "reserves", "inventory");
        assertRuleTexts(
            query, SQLStandardParser.RULE_correlationSpecification, "UNPIVOT", "pivot(volume,side)", "UNPIVOT(volume)", "ASpivot(code)"
        );
        assertRuleTexts(query, SQLStandardParser.RULE_tablePivotClause);
        assertRuleTexts(query, SQLStandardParser.RULE_functionCallExpression, "UNPIVOT(1)");
    }

    @Test
    void keepsDuckDbPivotOptionsSeparateFromTheQueryTail() {
        var query = parse("""
            PIVOT warehouse.rainfall r ON r.station, r.month USING AVG(r.mm) AS average_mm, COUNT(*) AS sample_size
            GROUP BY r.year ORDER BY r.year DESC LIMIT 8
            """);
        var pivot = (SQLStandardParser.DuckDbPivotQueryContext) onlyRule(query, SQLStandardParser.RULE_duckDbPivotQuery);
        Assertions.assertEquals("warehouse.rainfall", pivot.nonjoinedTableReference().tableName().getText());
        Assertions.assertEquals("ONr.station,r.month", pivot.duckDbPivotOnClause().getText());
        assertRuleTexts(pivot.duckDbPivotUsingClause(), SQLStandardParser.RULE_pivotAggregateItem, "AVG(r.mm)ASaverage_mm",
            "COUNT(*)ASsample_size");
        Assertions.assertEquals("GROUPBYr.year", pivot.duckDbPivotGroupByClause().getText());
        assertRuleTexts(pivot, SQLStandardParser.RULE_queryResultTail);
        assertRuleTexts(query, SQLStandardParser.RULE_queryResultTail, "ORDERBYr.yearDESCLIMIT8");
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsDuckDbPivotInQueryPositions() {
        return Stream.of(
            new PivotQueryInput("PIVOT rainfall ON station", SQLStandardParser.RULE_selectStatement),
            new PivotQueryInput("PIVOT rainfall USING AVG(mm)", SQLStandardParser.RULE_selectStatement),
            new PivotQueryInput("PIVOT rainfall GROUP BY year", SQLStandardParser.RULE_selectStatement),
            new PivotQueryInput("SELECT * FROM (PIVOT rainfall ON station) p", SQLStandardParser.RULE_derivedTable),
            new PivotQueryInput("CREATE VIEW rain_by_station AS PIVOT rainfall ON station", SQLStandardParser.RULE_createViewStatement)
        ).map(input -> DynamicTest.dynamicTest(input.sql(), () -> {
            var owner = onlyRule(parse(input.sql()), input.ownerRule());
            var pivot = onlyRule(owner, SQLStandardParser.RULE_duckDbPivotQuery);
            assertRuleTexts(pivot, SQLStandardParser.RULE_tableName, "rainfall");
        }));
    }

    private static void assertRuleTexts(@NotNull ParseTree tree, int rule, @NotNull String... texts) {
        Assertions.assertEquals(List.of(texts), Trees.findAllRuleNodes(tree, rule).stream().map(ParseTree::getText).toList());
    }

    private record XmlInput(@NotNull String sql, int rule, @NotNull String tokens) {
    }

    private record PivotQueryInput(@NotNull String sql, int ownerRule) {
    }
}
