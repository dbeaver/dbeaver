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

import java.util.stream.Stream;

class SQLStandardJsonTableOracleParityTest {
    private static final String ORDINALITY = "seq FOR ORDINALITY";

    @NotNull
    @TestFactory
    Stream<DynamicTest> ownsFormattedColumnAndSeparateAliasInCommaSource() {
        return Stream.of("phones VARCHAR2(100)", "phones").map(prefix -> DynamicTest.dynamicTest(prefix, () -> {
            String column = prefix + " FORMAT JSON PATH '$.Phone'";
            String call = jsonTable("purchase_doc, '$.ShippingInstructions'", column);
            var source = fromItem("SELECT jt.phones FROM purchase_orders, " + call + " AS jt", call + " AS jt");
            requireRule(source, SQLStandardParser.RULE_correlationSpecification, "ASjt");
            var table = requireRule(source, SQLStandardParser.RULE_jsonTableSource, call);
            requireRule(table, SQLStandardParser.RULE_jsonTableNamedPath, "'$.ShippingInstructions'");
            var formatted = requireRule(table, SQLStandardParser.RULE_jsonTableColumnDefinition, column);
            requireRule(formatted, SQLStandardParser.RULE_jsonTableColumnFormat, "FORMAT JSON");
            requireRule(formatted, SQLStandardParser.RULE_tableColumnPath, "PATH '$.Phone'");
        }));
    }

    @Test
    void ownsFormatOnTheDocumentWithoutARowPath() {
        var table = table("purchase_doc FORMAT JSON", ORDINALITY);
        requireRule(table, SQLStandardParser.RULE_valueExpression, "purchase_doc");
        requireRule(table, SQLStandardParser.RULE_jsonTableFormat, "FORMAT JSON");
    }

    @Test
    void ownsUnnamedRowPathWithAnOrdinalityColumn() {
        var table = table("purchase_doc, '$.ShippingInstructions'", ORDINALITY);
        requireRule(table, SQLStandardParser.RULE_jsonTableNamedPath, "'$.ShippingInstructions'");
        requireRule(table, SQLStandardParser.RULE_tableColumnOrdinality, "FOR ORDINALITY");
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> ownsTableResponsesBeforeColumns() {
        return Stream.of("NULL ON ERROR", "ERROR ON ERROR", "NULL ON EMPTY", "ERROR ON EMPTY")
            .map(response -> DynamicTest.dynamicTest(response, () -> {
                var table = table("purchase_doc " + response, ORDINALITY);
                int rule = response.endsWith("EMPTY") ? SQLStandardParser.RULE_jsonTableOnEmpty : SQLStandardParser.RULE_jsonTableOnError;
                requireRule(table, rule, response);
            }));
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> ownsTableParsingTypeBeforeColumns() {
        return Stream.of("TYPE(LAX)", "TYPE(STRICT)").map(type -> DynamicTest.dynamicTest(type, () -> {
            var table = table("purchase_doc " + type, ORDINALITY);
            requireRule(table, SQLStandardParser.RULE_jsonTableParsingType, type);
        }));
    }

    @Test
    void ownsExistsAndPathOnOneValueColumnWithoutARowPath() {
        var column = column("purchase_doc", "has_phone EXISTS PATH '$.Phone'");
        requireRule(column, SQLStandardParser.RULE_columnName, "has_phone");
        requireRule(column, SQLStandardParser.RULE_tableColumnPath, "PATH '$.Phone'");
        Assertions.assertTrue(Trees.findAllRuleNodes(column, SQLStandardParser.RULE_dataType).isEmpty(),
            "EXISTS is a column modifier");
    }

    @Test
    void rejectsColumnParsingTypeAfterAcceptingTableParsingType() {
        var control = table("purchase_doc TYPE(LAX)", "phones PATH '$.Phone'");
        requireRule(control, SQLStandardParser.RULE_jsonTableParsingType, "TYPE(LAX)");
        Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse(
            "SELECT * FROM " + jsonTable("purchase_doc", "phones TYPE(LAX) PATH '$.Phone'")));
    }

    @Test
    void rejectsTableExistsAfterAcceptingColumnExists() {
        column("purchase_doc", "has_phone EXISTS");
        Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse(
            "SELECT * FROM " + jsonTable("purchase_doc EXISTS", "has_phone")));
    }

    @Test
    void rejectsTableEmptyArrayResponseAfterAcceptingColumnEmptyArrayResponse() {
        var control = column("purchase_doc", "phones PATH '$.Phone' EMPTY ARRAY ON ERROR");
        requireRule(control, SQLStandardParser.RULE_jsonTableColumnOnError, "EMPTY ARRAY ON ERROR");
        Assertions.assertThrows(AssertionError.class, () -> SQLStandardParityAssertions.parse(
            "SELECT * FROM " + jsonTable("purchase_doc EMPTY ARRAY ON ERROR", "phones PATH '$.Phone'")));
    }

    @Test
    void ownsPassingNestedColumnsAndPlanInLateralJsonTable() {
        var statement = SQLStandardParityAssertions.parse("""
            SELECT jt.label FROM shipments s CROSS JOIN LATERAL
                JSON_TABLE(s.payload, '$' AS shipment
                    PASSING s.route AS selected_route, 1 AS level_no
                    COLUMNS (NESTED PATH '$.stops[*]' AS stops COLUMNS (
                        label VARCHAR(24) FORMAT JSON ENCODING UTF8 DISALLOW SCALARS WITH CONDITIONAL ARRAY WRAPPER
                            PATH '$.label' KEEP QUOTES ON SCALAR STRING DEFAULT 'unset' ON EMPTY NULL ON ERROR
                    )) PLAN DEFAULT (shipment OUTER stops) EMPTY ON ERROR) WITH ORDINALITY AS jt
            """);
        var table = (SQLStandardParser.JsonTableSourceContext)
            SQLStandardParityAssertions.onlyRule(statement, SQLStandardParser.RULE_jsonTableSource);
        var source = table.getParent();
        requireRule(source, SQLStandardParser.RULE_tableFunctionOrdinality, "WITH ORDINALITY");
        requireRule(source, SQLStandardParser.RULE_correlationSpecification, "AS jt");
        Assertions.assertEquals("'$'ASshipment", table.jsonTableNamedPath().getText());
        requireRule(table, SQLStandardParser.RULE_jsonTablePassingClause, "PASSING s.route AS selected_route, 1 AS level_no");
        requireRule(table, SQLStandardParser.RULE_jsonTablePlan, "PLAN DEFAULT (shipment OUTER stops)");
        requireRule(table, SQLStandardParser.RULE_jsonTableOnError, "EMPTY ON ERROR");
        var nested = SQLStandardParityAssertions.onlyRule(table, SQLStandardParser.RULE_jsonTableNestedColumn);
        requireRule(nested, SQLStandardParser.RULE_jsonTableNamedPath, "'$.stops[*]' AS stops");
        var column = SQLStandardParityAssertions.onlyRule(nested, SQLStandardParser.RULE_jsonTableColumnDefinition);
        requireRule(column, SQLStandardParser.RULE_jsonTableColumnFormat, "FORMAT JSON ENCODING UTF8");
        requireRule(column, SQLStandardParser.RULE_jsonTableScalars, "DISALLOW SCALARS");
        requireRule(column, SQLStandardParser.RULE_jsonTableWrapper, "WITH CONDITIONAL ARRAY WRAPPER");
        requireRule(column, SQLStandardParser.RULE_jsonTableQuotes, "KEEP QUOTES ON SCALAR STRING");
        requireRule(column, SQLStandardParser.RULE_jsonTableColumnOnEmpty, "DEFAULT 'unset' ON EMPTY");
        requireRule(column, SQLStandardParser.RULE_jsonTableColumnOnError, "NULL ON ERROR");
    }

    @NotNull
    private static ParseTree column(@NotNull String input, @NotNull String definition) {
        return requireRule(table(input, definition), SQLStandardParser.RULE_jsonTableColumnDefinition, definition);
    }

    @NotNull
    private static ParseTree table(@NotNull String input, @NotNull String definition) {
        String call = jsonTable(input, definition);
        var table = requireRule(fromItem("SELECT * FROM " + call, call), SQLStandardParser.RULE_jsonTableSource, call);
        requireRule(table, SQLStandardParser.RULE_jsonTableColumns, columns(definition));
        return table;
    }

    @NotNull
    private static String jsonTable(@NotNull String input, @NotNull String definition) {
        return "JSON_TABLE(" + input + " " + columns(definition) + ")";
    }

    @NotNull
    private static String columns(@NotNull String definition) {
        return "COLUMNS (" + definition + ")";
    }

    @NotNull
    private static ParseTree fromItem(@NotNull String sql, @NotNull String expected) {
        var from = SQLStandardParityAssertions.onlyRule(SQLStandardParityAssertions.parse(sql), SQLStandardParser.RULE_fromClause);
        var source = Trees.findAllRuleNodes(from, SQLStandardParser.RULE_nonjoinedTableReference).stream()
            .filter(rule -> rule.getText().equals(expected.replace(" ", "")))
            .findFirst().orElseThrow(() -> new AssertionError("Missing JSON_TABLE relation: " + expected));
        Assertions.assertTrue(Trees.findAllRuleNodes(source, SQLStandardParser.RULE_tableReferenceHints).isEmpty(),
            "Table hints cannot stand in for JSON_TABLE syntax");
        Assertions.assertTrue(Trees.findAllRuleNodes(source, SQLStandardParser.RULE_functionCallTargetName).stream()
            .noneMatch(rule -> rule.getText().equals("JSON_TABLE")), "JSON_TABLE must have dedicated relation syntax");
        return source;
    }

    @NotNull
    private static ParseTree requireRule(@NotNull ParseTree scope, int rule, @NotNull String expected) {
        var node = SQLStandardParityAssertions.onlyRule(scope, rule);
        Assertions.assertEquals(expected.replace(" ", ""), node.getText());
        return node;
    }
}
