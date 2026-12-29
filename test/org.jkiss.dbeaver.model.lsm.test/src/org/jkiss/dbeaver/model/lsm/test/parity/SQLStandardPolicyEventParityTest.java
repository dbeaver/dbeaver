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

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.Trees;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.opentest4j.AssertionFailedError;

import java.util.Map;
import java.util.stream.Stream;

class SQLStandardPolicyEventParityTest {
    private static final String STAGED = "Parity scenarios are staged while grammar work is in progress";
    private static final String POLICY = "CREATE POLICY shelf_access ON inventory_items";

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesPolicyOptions() {
        return Stream.concat(
            Stream.of("ALL", "SELECT", "INSERT", "UPDATE", "DELETE")
                .map(command -> policy("explicit " + command, " FOR " + command, "FOR" + command)),
            Stream.of(
                policy("no optional clauses", ""),
                schemaCase("qualified table without optional clauses", "CREATE POLICY aisle_read ON depot.aisles",
                    "aisle_read", "depot.aisles"),
                policy("explicit permissive mode", " AS PERMISSIVE", "ASPERMISSIVE"),
                policy("restrictive select policy with current-user predicate",
                    " AS RESTRICTIVE FOR SELECT TO stock_clerk USING (keeper = CURRENT_USER)",
                    "ASRESTRICTIVE", "FORSELECT", "TOstock_clerk", "USING(keeper=CURRENT_USER)"),
                policy("one named role", " TO stock_clerk", "TOstock_clerk"),
                policy("three named roles", " TO stock_clerk, floor_lead, stock_auditor", "TOstock_clerk,floor_lead,stock_auditor"),
                policy("read predicate only", " USING (aisle_no = assigned_aisle())", "USING(aisle_no=assigned_aisle())",
                    "assigned_aisle()"),
                policy("write predicate only", " WITH CHECK (condition_code = 'usable')", "WITHCHECK(condition_code='usable')"),
                policy("read and write predicates without command or roles",
                    " USING (aisle_no = assigned_aisle()) WITH CHECK (condition_code IN ('usable', 'reserved'))",
                    "USING(aisle_no=assigned_aisle())", "WITHCHECK(condition_codeIN('usable','reserved'))"),
                schemaCase("select policy with roles and cast", """
                    CREATE POLICY section_access ON warehouse.inventory_items FOR SELECT TO floor_lead, stock_auditor
                        USING (section_no = assigned_section('night_shift')::integer)
                    """, "section_access", "warehouse.inventory_items", "FORSELECT", "TOfloor_lead,stock_auditor",
                    "USING(section_no=assigned_section('night_shift')::integer)", "assigned_section('night_shift')::integer"),
                policy("update policy with roles and a timestamp check", """
                     FOR UPDATE TO stock_clerk, floor_lead
                        USING (owner_no = operator_no()) WITH CHECK (review_after > CURRENT_TIMESTAMP)
                    """, "FORUPDATE", "TOstock_clerk,floor_lead", "USING(owner_no=operator_no())",
                    "WITHCHECK(review_after>CURRENT_TIMESTAMP)")
            )
        );
    }

    @Test
    @Disabled(STAGED)
    void rejectsUnknownPolicyMode() {
        assertSchema(POLICY + " AS PERMISSIVE", "shelf_access", "inventory_items", "ASPERMISSIVE");
        String invalid = POLICY + " AS OPTIONAL";
        Assertions.assertThrows(AssertionFailedError.class, () -> strictParse(invalid), invalid);
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesPolicyPredicateSubqueries() {
        return Stream.of(
            policy("subquery in read predicate only", " USING (aisle_no IN (SELECT aisle_no FROM shift_assignments))",
                "USING(aisle_noIN(SELECTaisle_noFROMshift_assignments))", "SELECTaisle_noFROMshift_assignments"),
            policy("subquery in write predicate only", " WITH CHECK (condition_code IN (SELECT code FROM intake_codes))",
                "WITHCHECK(condition_codeIN(SELECTcodeFROMintake_codes))", "SELECTcodeFROMintake_codes"),
            policy("separate IN subqueries in read and write predicates", """
                 USING (aisle_no IN (SELECT aisle_no FROM shift_assignments))
                 WITH CHECK (condition_code IN (SELECT code FROM intake_codes))
                """, "USING(aisle_noIN(SELECTaisle_noFROMshift_assignments))",
                "WITHCHECK(condition_codeIN(SELECTcodeFROMintake_codes))",
                "SELECTaisle_noFROMshift_assignments", "SELECTcodeFROMintake_codes"),
            policy("multiple sibling subqueries in one predicate", """
                 USING (aisle_no IN (SELECT aisle_no FROM shift_assignments)
                   AND condition_code IN (SELECT code FROM intake_codes)
                   AND floor_no = (SELECT floor_no FROM daily_floor WHERE shift_no = 3))
                """, "SELECTaisle_noFROMshift_assignments", "SELECTcodeFROMintake_codes",
                "SELECTfloor_noFROMdaily_floorWHEREshift_no=3"),
            policy("nested subquery in a predicate", """
                 USING (aisle_no IN (SELECT aisle_no FROM shift_assignments
                     WHERE zone_no IN (SELECT zone_no FROM open_zones WHERE open_flag = TRUE)))
                """, "SELECTaisle_noFROMshift_assignmentsWHEREzone_noIN(SELECTzone_noFROMopen_zonesWHEREopen_flag=TRUE)",
                "SELECTzone_noFROMopen_zonesWHEREopen_flag=TRUE"),
            policy("correlated EXISTS with a join", """
                 USING (EXISTS (SELECT 1 FROM shift_assignments s
                     JOIN open_zones z ON s.zone_no = z.zone_no WHERE s.aisle_no = inventory_items.aisle_no))
                """, "SELECT1FROMshift_assignmentssJOINopen_zoneszONs.zone_no=z.zone_noWHEREs.aisle_no=inventory_items.aisle_no",
                "JOINopen_zoneszONs.zone_no=z.zone_no"),
            policy("CTE inside a predicate subquery", """
                 USING (aisle_no IN (WITH staffed AS (SELECT aisle_no FROM shift_assignments WHERE shift_no = 3)
                     SELECT aisle_no FROM staffed))
                """, "WITHstaffedAS(SELECTaisle_noFROMshift_assignmentsWHEREshift_no=3)SELECTaisle_noFROMstaffed",
                "SELECTaisle_noFROMshift_assignmentsWHEREshift_no=3", "SELECTaisle_noFROMstaffed"),
            schemaCase("qualified target and subquery source", """
                CREATE POLICY section_access ON warehouse.inventory_items
                    USING (aisle_no IN (SELECT aisle_no FROM staffing.shift_assignments))
                """, "section_access", "warehouse.inventory_items", "staffing.shift_assignments",
                "USING(aisle_noIN(SELECTaisle_noFROMstaffing.shift_assignments))"),
            policy("table-valued function in a predicate subquery", """
                 USING (aisle_no IN (SELECT aisle_no FROM available_aisles(current_shift())))
                """, "SELECTaisle_noFROMavailable_aisles(current_shift())", "available_aisles(current_shift())"),
            policy("union inside a predicate subquery", """
                 USING (aisle_no IN (SELECT aisle_no FROM shift_assignments UNION SELECT aisle_no FROM reserve_assignments))
                """, "SELECTaisle_noFROMshift_assignmentsUNIONSELECTaisle_noFROMreserve_assignments",
                "SELECTaisle_noFROMshift_assignments", "SELECTaisle_noFROMreserve_assignments")
        );
    }

    @NotNull
    @TestFactory
    @Disabled(STAGED)
    Stream<DynamicTest> recognizesSynonymModifiers() {
        return Stream.of(
            schemaCase("public synonym for a local object", "CREATE PUBLIC SYNONYM stock_summary FOR warehouse.item_totals",
                "stock_summary", "warehouse.item_totals"),
            schemaCase("replace a private synonym", "CREATE OR REPLACE SYNONYM aisle_summary FOR warehouse.aisle_totals",
                "aisle_summary", "warehouse.aisle_totals"),
            schemaCase("replace a public synonym", "CREATE OR REPLACE PUBLIC SYNONYM zone_summary FOR warehouse.zone_totals",
                "zone_summary", "warehouse.zone_totals")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> recognizesMySqlEventClauses() {
        return Stream.of(
            eventCase("create a recurring event with a structured block", SQLStandardParser.RULE_createEventStatement, """
                CREATE EVENT IF NOT EXISTS warehouse.`event` ON SCHEDULE EVERY '1:30' HOUR_MINUTE
                    STARTS CURRENT_TIMESTAMP + INTERVAL 1 HOUR ENDS CURRENT_TIMESTAMP + INTERVAL 2 DAY
                    ON COMPLETION NOT PRESERVE DISABLE ON REPLICA COMMENT 'Refresh the shift count'
                    DO BEGIN UPDATE warehouse.event SET schedule = schedule + 1; END
                """, Map.of(
                    SQLStandardParser.RULE_mysqlEventName, "warehouse.`event`",
                    SQLStandardParser.RULE_mysqlEventEverySchedule, "EVERY'1:30'HOUR_MINUTE",
                    SQLStandardParser.RULE_mysqlEventStartsClause, "STARTSCURRENT_TIMESTAMP+INTERVAL1HOUR",
                    SQLStandardParser.RULE_mysqlEventEndsClause, "ENDSCURRENT_TIMESTAMP+INTERVAL2DAY",
                    SQLStandardParser.RULE_mysqlEventCompletionClause, "ONCOMPLETIONNOTPRESERVE",
                    SQLStandardParser.RULE_mysqlEventStatusClause, "DISABLEONREPLICA",
                    SQLStandardParser.RULE_mysqlEventCommentClause, "COMMENT'Refresh the shift count'",
                    SQLStandardParser.RULE_mysqlEventActionClause, "DOBEGINUPDATEwarehouse.eventSETschedule=schedule+1;END",
                    SQLStandardParser.RULE_proceduralBlock, "BEGINUPDATEwarehouse.eventSETschedule=schedule+1;END",
                    SQLStandardParser.RULE_updateStatement, "UPDATEwarehouse.eventSETschedule=schedule+1"
                )),
            eventCase("replace an event schedule and truncate body", SQLStandardParser.RULE_alterEventStatement, """
                ALTER EVENT reset_inventory ON SCHEDULE AT CURRENT_TIMESTAMP + INTERVAL 9 DAY
                    DO TRUNCATE TABLE warehouse.count_staging
                """, Map.of(
                    SQLStandardParser.RULE_mysqlEventName, "reset_inventory",
                    SQLStandardParser.RULE_mysqlEventSchedule, "ONSCHEDULEATCURRENT_TIMESTAMP+INTERVAL9DAY",
                    SQLStandardParser.RULE_mysqlEventAtSchedule, "ATCURRENT_TIMESTAMP+INTERVAL9DAY",
                    SQLStandardParser.RULE_mysqlEventActionClause, "DOTRUNCATETABLEwarehouse.count_staging",
                    SQLStandardParser.RULE_truncateStatement, "TRUNCATETABLEwarehouse.count_staging"
                )),
            eventCase("disable an event without a rename", SQLStandardParser.RULE_alterEventStatement,
                "ALTER EVENT warehouse.event DISABLE", Map.of(
                    SQLStandardParser.RULE_mysqlEventName, "warehouse.event",
                    SQLStandardParser.RULE_mysqlEventStatusClause, "DISABLE"
                )),
            eventCase("rename and enable an event with a new comment", SQLStandardParser.RULE_alterEventStatement, """
                ALTER EVENT reset_inventory ON COMPLETION PRESERVE
                    RENAME TO warehouse.`reset counts` ENABLE COMMENT 'Shift count'
                """, Map.of(
                    SQLStandardParser.RULE_mysqlEventCompletionClause, "ONCOMPLETIONPRESERVE",
                    SQLStandardParser.RULE_mysqlEventRenameClause, "RENAMETOwarehouse.`reset counts`",
                    SQLStandardParser.RULE_mysqlEventStatusClause, "ENABLE",
                    SQLStandardParser.RULE_mysqlEventCommentClause, "COMMENT'Shift count'"
                ))
        );
    }

    @NotNull
    private static DynamicTest eventCase(@NotNull String label, int rule, @NotNull String sql, @NotNull Map<Integer, String> clauses) {
        return DynamicTest.dynamicTest(label, () -> {
            var statement = SQLStandardParityAssertions.onlyRule(assertSchema(sql), rule);
            clauses.forEach((clause, text) -> {
                var match = SQLStandardParityAssertions.onlyRule(statement, clause);
                Assertions.assertEquals(text, match.getText(), () -> SQLStandardParser.ruleNames[clause] + " in " + sql);
            });
        });
    }

    @NotNull
    private static DynamicTest policy(@NotNull String label, @NotNull String clauses, @NotNull String... spans) {
        return DynamicTest.dynamicTest(label, () -> {
            var statement = assertSchema(POLICY + clauses, spans);
            SQLStandardParityAssertions.assertRuleSpan(statement, "shelf_access");
            SQLStandardParityAssertions.assertRuleSpan(statement, "inventory_items");
        });
    }

    @NotNull
    private static DynamicTest schemaCase(@NotNull String label, @NotNull String sql, @NotNull String... spans) {
        return DynamicTest.dynamicTest(label, () -> assertSchema(sql, spans));
    }

    @NotNull
    private static ParserRuleContext assertSchema(@NotNull String sql, @NotNull String... spans) {
        var statement = (ParserRuleContext) SQLStandardParityAssertions.onlyRule(
            strictParse(sql), SQLStandardParser.RULE_sqlSchemaStatement
        );
        int start = statement.getStart().getStartIndex();
        int end = statement.getStop().getStopIndex() + 1;
        Assertions.assertEquals(sql.strip(), sql.substring(start, end));
        for (String span : spans) {
            SQLStandardParityAssertions.assertRuleSpan(statement, span);
        }
        return statement;
    }

    @NotNull
    private static SQLStandardParser.SqlQueryContext strictParse(@NotNull String sql) {
        var query = SQLStandardParityAssertions.parse(sql);
        Assertions.assertTrue(Trees.findAllRuleNodes(query, SQLStandardParser.RULE_anyWordsWithProperty).isEmpty(), query::getText);
        Assertions.assertTrue(Trees.findAllRuleNodes(query, SQLStandardParser.RULE_anyWordWithAnyValue).isEmpty(), query::getText);
        return query;
    }
}
