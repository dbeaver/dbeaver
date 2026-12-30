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
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

class SQLStandardClickHouseSelectModifiersParityTest {
    @Test
    void ownsFinalSampleAndBothFiltersWithAJoin() {
        var tree = SQLStandardParityAssertions.parse("""
            SELECT e.id FROM events AS e FINAL SAMPLE 0.1 OFFSET 0.05
            JOIN tags AS t ON e.id = t.id
            PREWHERE e.active = 1 WHERE t.category != 'old'
            ORDER BY e.id LIMIT 2 BY e.id LIMIT 10 SETTINGS max_threads = 2, log_comment = 'report'
            OPTIMIZE FOR 1 ROWS
            """, clickHouseParameters());

        var finalClause = requireRule(tree, SQLStandardParser.RULE_clickHouseFinalClause, "FINAL");
        var source = Assertions.assertInstanceOf(SQLStandardParser.NonjoinedTableReferenceContext.class, finalClause.getParent());
        requireRule(source, SQLStandardParser.RULE_tableSampleClause, "SAMPLE0.1OFFSET0.05");
        requireRule(source, SQLStandardParser.RULE_correlationSpecification, "ASe");
        requireRule(tree, SQLStandardParser.RULE_joinCondition, "ONe.id=t.id");
        var tableExpression = SQLStandardParityAssertions.onlyRule(tree, SQLStandardParser.RULE_tableExpression);
        Assertions.assertSame(tableExpression,
            requireRule(tree, SQLStandardParser.RULE_clickHousePrewhereClause, "PREWHEREe.active=1").getParent());
        Assertions.assertSame(tableExpression,
            requireRule(tree, SQLStandardParser.RULE_whereClause, "WHEREt.category!='old'").getParent());

        var tail = SQLStandardParityAssertions.onlyRule(tree, SQLStandardParser.RULE_queryResultTail);
        requireRule(tail, SQLStandardParser.RULE_orderByClause, "ORDERBYe.id");
        requireRule(tail, SQLStandardParser.RULE_limitByClause, "LIMIT2BYe.id");
        requireRule(tail, SQLStandardParser.RULE_limitClause, "LIMIT10");
        requireRule(tail, SQLStandardParser.RULE_queryOptimizeClause, "OPTIMIZEFOR1ROWS");
        var settings = requireRule(tail, SQLStandardParser.RULE_clickHouseSettingsClause,
            "SETTINGSmax_threads=2,log_comment='report'");
        Assertions.assertSame(tail, settings.getParent());
        Assertions.assertEquals(List.of("max_threads=2", "log_comment='report'"),
            Trees.findAllRuleNodes(settings, SQLStandardParser.RULE_clickHouseSettingAssignment).stream().map(ParseTree::getText).toList());
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_tableReferenceHints).isEmpty());
    }

    @Test
    void ownsFinalAfterSamplingOrAJoinCondition() {
        var sampled = SQLStandardParityAssertions.parse("SELECT * FROM events SAMPLE 0.2 FINAL", clickHouseParameters());
        var source = SQLStandardParityAssertions.onlyRule(sampled, SQLStandardParser.RULE_nonjoinedTableReference);
        requireRule(source, SQLStandardParser.RULE_tableSampleClause, "SAMPLE0.2");
        Assertions.assertSame(source, requireRule(sampled, SQLStandardParser.RULE_clickHouseFinalClause, "FINAL").getParent());

        var joined = SQLStandardParityAssertions.parse("""
            SELECT * FROM events e JOIN tags t ON e.id = t.id FINAL PREWHERE e.active
            """, clickHouseParameters());
        var join = SQLStandardParityAssertions.onlyRule(joined, SQLStandardParser.RULE_naturalJoinTerm);
        Assertions.assertSame(join, requireRule(joined, SQLStandardParser.RULE_clickHouseFinalClause, "FINAL").getParent());
        requireRule(join, SQLStandardParser.RULE_joinCondition, "ONe.id=t.id");
        requireRule(joined, SQLStandardParser.RULE_clickHousePrewhereClause, "PREWHEREe.active");
        Assertions.assertTrue(Trees.findAllRuleNodes(joined, SQLStandardParser.RULE_whereClause).isEmpty());
    }

    @Test
    void keepsSettingsOutsideTheProjectionAndTheSelectDestination() {
        var tree = SQLStandardParityAssertions.parse(
            "SELECT 1 SETTINGS final = 0 INTO TEMP export", clickHouseParameters());
        requireRule(tree, SQLStandardParser.RULE_selectList, "1");
        var tail = SQLStandardParityAssertions.onlyRule(tree, SQLStandardParser.RULE_queryResultTail);
        requireRule(tail, SQLStandardParser.RULE_clickHouseSettingsClause, "SETTINGSfinal=0");
        requireRule(tree, SQLStandardParser.RULE_selectTempIntoClause, "INTOTEMPexport");

        var export = SQLStandardParityAssertions.parse(
            "SELECT id FROM events INTO OUTFILE 'export.csv' SETTINGS max_threads = 2", clickHouseParameters());
        var statement = SQLStandardParityAssertions.onlyRule(export, SQLStandardParser.RULE_selectStatement);
        Assertions.assertSame(statement, requireRule(export, SQLStandardParser.RULE_selectFileIntoClause, "INTOOUTFILE'export.csv'").getParent());
        Assertions.assertSame(statement,
            requireRule(export, SQLStandardParser.RULE_clickHouseSettingsClause, "SETTINGSmax_threads=2").getParent());
    }

    @Test
    void ownsFillPerSortKeyAndInterpolateAfterTheList() {
        var tree = SQLStandardParityAssertions.parse("""
            SELECT bucket, amount, weight FROM events
            ORDER BY bucket ASC WITH FILL FROM 1 TO 10 STEP 2 STALENESS 3, amount DESC
            INTERPOLATE (amount AS amount + 1, weight) LIMIT 20
            """, clickHouseParameters());
        var fill = requireRule(tree, SQLStandardParser.RULE_clickHouseWithFill, "WITHFILLFROM1TO10STEP2STALENESS3");
        Assertions.assertInstanceOf(SQLStandardParser.SortSpecificationContext.class, fill.getParent());
        requireRule(fill, SQLStandardParser.RULE_clickHouseFillFrom, "FROM1");
        requireRule(fill, SQLStandardParser.RULE_clickHouseFillTo, "TO10");
        requireRule(fill, SQLStandardParser.RULE_clickHouseFillStep, "STEP2");
        requireRule(fill, SQLStandardParser.RULE_clickHouseFillStaleness, "STALENESS3");
        var interpolate = requireRule(tree, SQLStandardParser.RULE_clickHouseInterpolateClause, "INTERPOLATE(amountASamount+1,weight)");
        Assertions.assertInstanceOf(SQLStandardParser.OrderByClauseContext.class, interpolate.getParent());
        Assertions.assertEquals(List.of("amountASamount+1", "weight"),
            Trees.findAllRuleNodes(interpolate, SQLStandardParser.RULE_clickHouseInterpolateItem).stream().map(ParseTree::getText).toList());
        requireRule(tree, SQLStandardParser.RULE_limitClause, "LIMIT20");
        var ordinary = SQLStandardParityAssertions.parse("SELECT fill, interpolate FROM events ORDER BY interpolate", clickHouseParameters());
        Assertions.assertTrue(Trees.findAllRuleNodes(ordinary, SQLStandardParser.RULE_clickHouseInterpolateClause).isEmpty());
    }

    @Test
    void keepsOrdinaryNamesAndGenericAliases() {
        for (String alias : List.of("final", "prewhere", "settings")) {
            var generic = SQLStandardParityAssertions.parse(
                "SELECT " + alias + ".id FROM events " + alias + " WHERE " + alias + ".id > 0");
            requireRule(generic, SQLStandardParser.RULE_correlationSpecification, alias);
            Assertions.assertTrue(Trees.findAllRuleNodes(generic, SQLStandardParser.RULE_clickHouseFinalClause).isEmpty());
            Assertions.assertTrue(Trees.findAllRuleNodes(generic, SQLStandardParser.RULE_clickHousePrewhereClause).isEmpty());
            Assertions.assertTrue(Trees.findAllRuleNodes(generic, SQLStandardParser.RULE_clickHouseSettingsClause).isEmpty());
        }

        var clickHouse = SQLStandardParityAssertions.parse(
            "SELECT final.id, settings AS prewhere FROM events AS final ORDER BY prewhere", clickHouseParameters());
        requireRule(clickHouse, SQLStandardParser.RULE_correlationSpecification, "ASfinal");
        requireRule(clickHouse, SQLStandardParser.RULE_asClause, "ASprewhere");
        requireRule(clickHouse, SQLStandardParser.RULE_orderByClause, "ORDERBYprewhere");
        Assertions.assertTrue(Trees.findAllRuleNodes(clickHouse, SQLStandardParser.RULE_clickHouseFinalClause).isEmpty());
    }

    @NotNull
    private static ParseTree requireRule(@NotNull ParseTree tree, int rule, @NotNull String expectedText) {
        var node = SQLStandardParityAssertions.onlyRule(tree, rule);
        Assertions.assertEquals(expectedText, node.getText());
        return node;
    }

    @NotNull
    private static LSMAnalyzerParameters clickHouseParameters() {
        var dialect = new BasicSQLDialect() {
            @Override
            @NotNull
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    public boolean supportsLimitBy() {
                        return true;
                    }

                    @Override
                    public boolean supportsClickHouseSelectModifiers() {
                        return true;
                    }
                };
            }
        };
        var preferences = new SimplePreferenceStore() {
            @Override
            public void save() {
                // In-memory test preferences.
            }
        };
        var syntax = new SQLSyntaxManager(preferences);
        syntax.init(dialect, preferences);
        return LSMAnalyzerParameters.forDialect(dialect, syntax);
    }
}
