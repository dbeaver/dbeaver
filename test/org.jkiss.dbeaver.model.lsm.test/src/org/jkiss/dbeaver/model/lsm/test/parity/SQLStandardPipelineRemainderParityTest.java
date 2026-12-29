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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

class SQLStandardPipelineRemainderParityTest {
    @Test
    void recognizesNamedProjectionAndAssignmentStages() {
        var query = SQLStandardParityAssertions.parse(
            "FROM rates |> exTend price * 2 AS doubled, price > 0 AS positive " +
                "|> WINDOW MAX(doubled) OVER () AS peak, COUNT(*) OVER () AS n " +
                "|> SET peak = peak + 1, n = (SELECT COUNT(*) FROM rates) " +
                "|> RENAME doubled AS gross, n AS hits |> DROP rates.price, positive |> SELECT gross"
        );
        assertRuleText(query, SQLStandardParser.RULE_pipeExtendStage, "|>exTendprice*2ASdoubled,price>0ASpositive");
        assertRuleText(query, SQLStandardParser.RULE_pipeWindowStage, "|>WINDOWMAX(doubled)OVER()ASpeak,COUNT(*)OVER()ASn");
        assertRuleText(query, SQLStandardParser.RULE_pipeSetStage, "|>SETpeak=peak+1,n=(SELECTCOUNT(*)FROMrates)");
        assertRuleText(query, SQLStandardParser.RULE_pipeRenameStage, "|>RENAMEdoubledASgross,nAShits");
        assertRuleText(query, SQLStandardParser.RULE_pipeDropStage, "|>DROPrates.price,positive");
        assertRuleText(query, SQLStandardParser.RULE_pipeSelectStage, "|>SELECTgross");
    }

    @Test
    void recognizesTupleAssignmentValuesAndSubqueries() {
        var query = SQLStandardParityAssertions.parse(
            "VALUES (1, 2) |> SET (x, y) = (100, 200), (z, w) = (SELECT 300, 400) |> DROP w"
        );
        assertRuleText(query, SQLStandardParser.RULE_pipeSetStage, "|>SET(x,y)=(100,200),(z,w)=(SELECT300,400)");
        assertRuleText(query, SQLStandardParser.RULE_pipeDropStage, "|>DROPw");
    }

    @Test
    void recognizesAggregateAndGroupingItemSortSuffixes() {
        var query = SQLStandardParityAssertions.parse(
            "FROM rates |> AGGREGATE AVG(price) AS average_price DESC NULLS LAST, COUNT(*) AS entries ASC " +
                "GROUP AND ORDER BY district ASC NULLS FIRST, item_id DESC |> WHERE entries > 1"
        );
        assertRuleText(query, SQLStandardParser.RULE_pipeAggregateStage,
            "|>AGGREGATEAVG(price)ASaverage_priceDESCNULLSLAST,COUNT(*)ASentriesASCGROUPANDORDERBYdistrictASCNULLSFIRST,item_idDESC");
        assertRuleText(query, SQLStandardParser.RULE_pipeAggregateGroupBy, "GROUPANDORDERBYdistrictASCNULLSFIRST,item_idDESC");
        assertRuleText(query, SQLStandardParser.RULE_pipeWhereStage, "|>WHEREentries>1");
    }

    @Test
    void keepsStageKeywordsContextual() {
        var query = SQLStandardParityAssertions.parse("SELECT extend AS aggregate, aggregate AS extend, window AS w FROM rates");
        assertRuleText(query, SQLStandardParser.RULE_selectList, "extendASaggregate,aggregateASextend,windowASw");
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> rejectsIncompleteStagePayloadsBeforeAnotherStage() {
        return Stream.of(
            "EXTEND", "WINDOW", "RENAME", "SET", "DROP", "AGGREGATE",
            "EXTEND price,", "WINDOW MAX(price) OVER (),", "RENAME price AS", "SET price =", "SET (x, y) = ()",
            "DROP price,", "AGGREGATE COUNT(*),", "AGGREGATE COUNT(*) GROUP BY", "AGGREGATE COUNT(*) GROUP AND BY district",
            "AGGREGATE COUNT(*) DESC NULLS", "extensible price"
        ).map(stage -> DynamicTest.dynamicTest(stage, () -> Assertions.assertThrows(
            AssertionError.class, () -> SQLStandardParityAssertions.parse("FROM rates |> " + stage + " |> SELECT *")
        )));
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsProjectionStagesWithDifferentInputForms() {
        return Stream.of(
            witness("drop columns after SELECT without FROM",
                "SELECT 12 AS bay, 8 AS shadow, 2 AS batch |> DROP shadow, batch",
                "|>DROPshadow,batch"),
            witness("qualified projection after dropping a derived input column",
                "FROM (SELECT gate, capacity FROM hangars) AS layout |> DROP gate |> SELECT layout.gate AS original_gate, capacity",
                "|>DROPgate", "|>SELECTlayout.gateASoriginal_gate,capacity"),
            witness("membership extension after a bare parenthesized set query",
                "(SELECT zone FROM harbors UNION ALL SELECT zone FROM docks) |> EXTEND zone IN ('east', 'west') AS coastal",
                "|>EXTENDzoneIN('east','west')AScoastal"),
            witness("rename after SELECT without FROM",
                "SELECT 12 AS bay, 8 AS shadow |> AS snapshot |> RENAME shadow AS reserve |> SELECT *, snapshot.shadow AS previous",
                "|>ASsnapshot", "|>RENAMEshadowASreserve", "|>SELECT*,snapshot.shadowASprevious")
        );
    }

    @Disabled("Requires structured pipe set operations and joins")
    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsSetAndJoinStagesWithDifferentInputForms() {
        return Stream.of(
            witness("multi-operand pipe union after SELECT without FROM",
                "SELECT 17 AS slot_no |> UNION ALL (SELECT 21), (SELECT 29)",
                "|>UNIONALL(SELECT21),(SELECT29)"),
            witness("piped alias and left join after FROM and a derived set query",
                "FROM (SELECT bin FROM intake UNION ALL SELECT bin FROM overflow) |> AS bins " +
                    "|> LEFT JOIN (SELECT bin, aisle FROM floor_plan) AS plan ON bins.bin = plan.bin |> SELECT bins.bin, plan.aisle",
                "|>ASbins", "|>LEFTJOIN(SELECTbin,aisleFROMfloor_plan)ASplanONbins.bin=plan.bin", "|>SELECTbins.bin,plan.aisle")
        );
    }

    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsAggregateStages() {
        return Stream.of(
            witness("compound filter and multiple aggregates",
                "FROM antenna_log |> WHERE signal != 0 AND band IN ('short', 'long') " +
                    "|> AGGREGATE COUNT(*) AS hits, AVG(signal) AS strength GROUP BY band |> ORDER BY band DESC",
                "|>WHEREsignal!=0ANDbandIN('short','long')",
                "|>AGGREGATECOUNT(*)AShits,AVG(signal)ASstrengthGROUPBYband", "|>ORDERBYbandDESC"),
            witness("aggregate without grouping", "FROM antenna_log |> AGGREGATE COUNT(*) AS hits",
                "|>AGGREGATECOUNT(*)AShits")
        );
    }

    @Disabled("Requires structured pipe set operations and calls")
    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsCompoundStagesAndCteCompositions() {
        return Stream.of(
            witness("multiple operands in a nested CTE pipeline",
                "WITH summary AS (WITH regions AS (SELECT 17 AS region_no |> UNION ALL (SELECT 21), (SELECT 29)), " +
                    "rollup_rows AS (FROM regions |> AGGREGATE COUNT(*) AS visits GROUP BY region_no " +
                    "|> AGGREGATE ARRAY_AGG((SELECT AS STRUCT region_no, visits)) AS payload) " +
                    "SELECT payload FROM rollup_rows) SELECT payload FROM summary",
                "|>UNIONALL(SELECT21),(SELECT29)", "|>AGGREGATECOUNT(*)ASvisitsGROUPBYregion_no",
                "|>AGGREGATEARRAY_AGG((SELECTASSTRUCTregion_no,visits))ASpayload"),
            witness("USING and ON joins before aggregate stages in a WITH query",
                "WITH depots AS (SELECT 17 AS depot_no |> UNION ALL (SELECT 21), (SELECT 29)), " +
                    "shifts AS (SELECT depot_no, shift_no FROM work_log |> UNION ALL (SELECT 17, 7)) " +
                    "FROM depots d LEFT JOIN shifts s USING (depot_no) LEFT JOIN schedules c ON s.shift_no = c.shift_no " +
                    "|> AGGREGATE COUNT(c.shift_no) AS visits GROUP BY d.depot_no " +
                    "|> AGGREGATE ARRAY_AGG((SELECT AS STRUCT depot_no, visits)) AS payload",
                "|>UNIONALL(SELECT21),(SELECT29)", "LEFTJOINshiftssUSING(depot_no)",
                "LEFTJOINschedulescONs.shift_no=c.shift_no", "|>AGGREGATECOUNT(c.shift_no)ASvisitsGROUPBYd.depot_no",
                "|>AGGREGATEARRAY_AGG((SELECTASSTRUCTdepot_no,visits))ASpayload"),
            witness("consecutive calls with column arguments",
                "FROM dispatches |> CALL flag_delay(lateness) |> CALL build_route(depot_no, service_day)",
                "|>CALLflag_delay(lateness)", "|>CALLbuild_route(depot_no,service_day)")
        );
    }

    @Disabled("Includes staged pivot and unpivot operators")
    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsBoundsAndReshapingStages() {
        return Stream.of(
            witness("ordered limit after a bare parenthesized set query",
                "(SELECT gate FROM north_yard UNION ALL SELECT gate FROM south_yard) |> ORDER BY gate |> LIMIT 6",
                "|>ORDERBYgate", "|>LIMIT6"),
            witness("ordered limit with offset after a bare parenthesized set query",
                "(SELECT gate FROM north_yard UNION ALL SELECT gate FROM south_yard) |> ORDER BY gate |> LIMIT 6 OFFSET 3",
                "|>ORDERBYgate", "|>LIMIT6OFFSET3"),
            witness("direct limit on a FROM-first query",
                "FROM lighting |> LIMIT 7", "|>LIMIT7"),
            witness("direct limit and offset on a FROM-first query",
                "FROM lighting |> LIMIT 7 OFFSET 3", "|>LIMIT7OFFSET3"),
            witness("pivot after a bare parenthesized set query",
                "(SELECT 18 AS height, \"ridge\" AS terrain UNION ALL SELECT 32, \"valley\") " +
                    "|> PIVOT(MAX(height) FOR terrain IN (\"ridge\", \"valley\"))",
                "|>PIVOT(MAX(height)FORterrainIN(\"ridge\",\"valley\"))"),
            witness("unpivot after a bare parenthesized set query",
                "(SELECT 'rail' AS mode_name, 18 AS low_load, 32 AS high_load UNION ALL SELECT 'bus', 12, 21) " +
                    "|> UNPIVOT(load_size FOR band IN (low_load, high_load))",
                "|>UNPIVOT(load_sizeFORbandIN(low_load,high_load))")
        );
    }

    @Disabled("Requires structured pipe set operations")
    @NotNull
    @TestFactory
    Stream<DynamicTest> acceptsArraySourcesOnBothSidesOfSetStages() {
        return Stream.of(
            witness("array sources with DISTINCT intersection",
                "SELECT * FROM UNNEST(ARRAY[10, 20, 20]) AS grid_no " +
                    "|> INTERSECT DISTINCT (SELECT * FROM UNNEST(ARRAY[20, 30]) AS grid_no)",
                "|>INTERSECTDISTINCT(SELECT*FROMUNNEST(ARRAY[20,30])ASgrid_no)"),
            witness("array sources with DISTINCT difference",
                "SELECT * FROM UNNEST(ARRAY[14, 14, 28]) AS rack_no " +
                    "|> EXCEPT DISTINCT (SELECT * FROM UNNEST(ARRAY[28, 42]) AS rack_no)",
                "|>EXCEPTDISTINCT(SELECT*FROMUNNEST(ARRAY[28,42])ASrack_no)")
        );
    }

    private static void assertRuleText(@NotNull SQLStandardParser.SqlQueryContext query, int rule, @NotNull String text) {
        Assertions.assertEquals(text, SQLStandardParityAssertions.onlyRule(query, rule).getText());
    }

    @NotNull
    private static DynamicTest witness(@NotNull String name, @NotNull String sql, @NotNull String... spans) {
        return DynamicTest.dynamicTest(name, () -> {
            var query = SQLStandardParityAssertions.parse(sql);
            for (String span : spans) {
                SQLStandardParityAssertions.assertRuleSpan(query, span);
            }
        });
    }
}
