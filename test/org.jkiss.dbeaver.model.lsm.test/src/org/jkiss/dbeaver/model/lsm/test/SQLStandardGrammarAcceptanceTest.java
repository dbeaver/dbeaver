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
package org.jkiss.dbeaver.model.lsm.test;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.Trees;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures.VendorExpressionSyntax;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.stm.LSMInspections;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public class SQLStandardGrammarAcceptanceTest extends DBeaverUnitTest {
    private static final List<GrammarCase> CASES = List.of(
        new GrammarCase("dbeaver/pro#11759 SQLite query plan", "EXPLAIN QUERY PLAN SELECT * FROM Album;"),
        new GrammarCase("dbeaver/pro#11759 SQLite explain", "EXPLAIN SELECT * FROM Album;"),
        new GrammarCase("dbeaver/pro#11759 query plan identifiers", "SELECT query, plan, explain FROM Album;"),
        new GrammarCase("PostgreSQL options", "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON, TIMING OFF) SELECT * FROM Album;"),
        new GrammarCase("PostgreSQL legacy", "EXPLAIN ANALYZE VERBOSE SELECT * FROM Album;"),
        new GrammarCase("Oracle plan", "EXPLAIN PLAN SET STATEMENT_ID = 'album' INTO plan_table FOR SELECT * FROM Album;"),
        new GrammarCase("DB2 plan", "EXPLAIN PLAN SET QUERYNO = 42 FOR SELECT * FROM Album;"),
        new GrammarCase("HANA and H2 plan", "EXPLAIN PLAN FOR SELECT * FROM Album;"),
        new GrammarCase("MySQL format and schema", "EXPLAIN FORMAT=JSON FOR SCHEMA music SELECT * FROM Album;"),
        new GrammarCase("MySQL JSON variable", "EXPLAIN FORMAT=JSON INTO @plan SELECT * FROM Album;"),
        new GrammarCase("MySQL analyze", "EXPLAIN ANALYZE FORMAT=TREE SELECT * FROM Album;"),
        new GrammarCase("MySQL connection", "EXPLAIN FORMAT=JSON FOR CONNECTION 42;"),
        new GrammarCase("MySQL table description", "EXPLAIN Album title;"),
        new GrammarCase("MariaDB partitions", "EXPLAIN PARTITIONS SELECT * FROM Album;"),
        new GrammarCase("Snowflake output", "EXPLAIN USING TABULAR SELECT * FROM Album;"),
        new GrammarCase("ClickHouse plan", "EXPLAIN PLAN json=1 SELECT * FROM Album;"),
        new GrammarCase("ClickHouse pipeline", "EXPLAIN PIPELINE graph=1 SELECT * FROM Album;"),
        new GrammarCase("TiDB format", "EXPLAIN FORMAT = \"brief\" SELECT * FROM Album;"),
        new GrammarCase("Vertica verbose", "EXPLAIN VERBOSE JSON SELECT * FROM Album;"),
        new GrammarCase("Hive formatted", "EXPLAIN FORMATTED SELECT * FROM Album;"),
        new GrammarCase("Spark extended", "EXPLAIN EXTENDED SELECT * FROM Album;"),
        new GrammarCase("Trino distributed", "EXPLAIN (TYPE DISTRIBUTED, FORMAT JSON) SELECT * FROM Album;"),
        new GrammarCase("Redshift verbose", "EXPLAIN VERBOSE SELECT * FROM Album;"),
        new GrammarCase("SQLite explained DML", "EXPLAIN QUERY PLAN UPDATE Album SET title = 'new';"),
        new GrammarCase("Oracle explained DDL", "EXPLAIN PLAN FOR CREATE TABLE Album (id integer);"),
        new GrammarCase("PostgreSQL explained CTE", "EXPLAIN (FORMAT JSON) WITH a AS (SELECT * FROM Album) SELECT * FROM a;"),
        new GrammarCase("dbeaver#37939 GENERATED identity with UNIQUE", """
            CREATE TABLE IF NOT EXISTS requirements (
              id integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
              name varchar(255) NOT NULL,
              unique (id, name)
            );
            """),
        new GrammarCase("dbeaver#36357 INNER JOIN LATERAL", """
            select *
            from
              pg_class
              inner join lateral (
                select * from pg_attribute where attrelid = pg_class.oid
              ) t on true
            """),
        new GrammarCase("dbeaver#37431 STRAIGHT_JOIN", """
            SELECT
                mps.id AS mpSupplyID,
                mpsp.id AS mpSupplyProductID,
                mpsp.mpProductCardID,
                mps.mpWarehouseID,
                mpst.id AS mpStockID,
                mpstd.id AS mpStockDateID,
                mpstd.mpQuantitySupply,
                GROUP_CONCAT(mpsp.id) AS mpSupplyProductIDs,
                SUM(mpsp.productNumApi) AS productNumApi
                FROM
                sMarketplace_supply AS mps
                STRAIGHT_JOIN sPlace AS pl ON (pl.mpSupplyID=mps.id)
                STRAIGHT_JOIN sSerial AS s ON (s.placeID=pl.placeID)
                STRAIGHT_JOIN sMarketplace_supply_product AS mpsp ON (mpsp.mpSupplyID=mps.id)
                STRAIGHT_JOIN sMarketplace_stock AS mpst ON (mpst.mpWarehouseID=mps.mpWarehouseID AND mpst.mpProductCardID=mpsp.mpProductCardID)
                STRAIGHT_JOIN sMarketplace_stock_date AS mpstd ON (mpstd.mpStockID=mpst.id AND mpstd.mpStockDate=mps.mpSupplyDateFact)
                WHERE 1=1
                #AND mpsp.mpProductCardID=85

                GROUP BY mpstd.id
                HAVING mpQuantitySupply!=productNumApi
            """),
        new GrammarCase("dbeaver#35593 nested Array datatype", """
            CREATE TABLE test_arrays
            (
                id UInt32,
                int_array Array(Int32),
                string_array Array(String),
                float_array Array(Float64),
                nested_int_array Array(Array(Int32)),
                nested_string_array Array(Array(String)),
                boolean_array Array(Bool)
            ) ENGINE = MergeTree()
            ORDER BY id;
            """),
        new GrammarCase("dbeaver#35125 / dbeaver#37894 recursive CTE with VALUES", """
            with recursive all_data as (
                select *
                from (values(1, 1, 10),(1, 2, 3),(1, 3, 7),(1, 4, 1),(1, 5, 2),(2, 1, 6),(2, 2, 4),(2, 3, 5),(2, 4, 8),(2, 5, 1)) as s(gr, id, quantity)
            ),
            ct AS (
                select *, c.quantity AS sm
                from all_data AS c
                WHERE id = 1
                UNION ALL
                select c2.*, c.sm + c2.quantity AS sm
                from ct AS c
                JOIN all_data AS c2 ON c2.id = c.id + 1 AND c.gr = c2.gr
            )
            SELECT *
            FROM ct
            ORDER BY gr, id
            ;
            """),
        new GrammarCase("dbeaver#34924 UPDATE FROM aliases", """
            update tab1 t
            set name1 = t2.name1
            from tab2 t2
            where t.id = t2.id
            """),
        new GrammarCase("dbeaver#22336 GROUP_CONCAT ORDER BY SEPARATOR", """
            select
            u.username
            ,u.lov_user_status
            ,GROUP_CONCAT(m.name ORDER BY m.name SEPARATOR ', ') modules
            ,u.created
            ,u.updated
            ,u.lov_user_type
            ,u.last_login_date
            ,u.lov_user_status
            ,u.blocked
            from users u
            left join users_modules um on um.user_id = u.id
            left join modules m on um.module_id = m.id
            where
            u.lov_user_status = 'Active'
            Group by u.id
            ;
            """),
        new GrammarCase("dbeaver#22168 ROW_NUMBER OVER", """
            SELECT *, ROW_NUMBER()
            OVER (ORDER BY price) AS row_num
            FROM Persons;
            """),
        new GrammarCase("dbeaver#22773 ORDER BY i.*", "select * from account_invoice i order by i.*;"),
        new GrammarCase("dbeaver#20996 NOTNULL", "select * from mytable where 1 notnull;"),
        new GrammarCase("dbeaver#29316 DROP TABLE cache", "DROP TABLE cache;"),
        new GrammarCase("dbeaver#35607 ALTER FUNCTION", "ALTER FUNCTION s.f(integer) OWNER TO admin;"),
        new GrammarCase("dbeaver#35607 ALTER FUNCTION without signature", "ALTER FUNCTION myschema.myfunction OWNER TO myowner;"),
        new GrammarCase("dbeaver#41493 function argument is not a column", """
            CREATE OR REPLACE FUNCTION test_func(IN x int4) RETURNS int4 LANGUAGE sql AS $$ SELECT x; $$;
            """),
        new GrammarCase("dbeaver#35607 CREATE FUNCTION with tagged SQL body", """
            CREATE OR REPLACE FUNCTION s.f(in x integer) RETURNS integer LANGUAGE plpgsql AS $fn$
            BEGIN
              RETURN x + 1;
            END;
            $fn$;
            """),
        new GrammarCase("dbeaver#35607 CREATE PROCEDURE with SQL body", """
            CREATE PROCEDURE s.p() AS
            BEGIN
              SELECT 1;
              SELECT 2;
            END;
            """),
        new GrammarCase("dbeaver#35607 CREATE TRIGGER with SQL block", """
            CREATE TRIGGER t BEFORE INSERT ON s.tab FOR EACH ROW
            BEGIN
              INSERT INTO audit VALUES (NEW.id);
            END;
            """),
        new GrammarCase("dbeaver#35607 CREATE TRIGGER with function target", """
            CREATE OR REPLACE TRIGGER t AFTER UPDATE ON s.tab FOR EACH ROW
            EXECUTE FUNCTION s.on_change();
            """),
        new GrammarCase("dbeaver#35607 ALTER and DROP TRIGGER", """
            ALTER TRIGGER t ON s.tab RENAME TO t2;
            DROP TRIGGER IF EXISTS t2 ON s.tab;
            """),
        new GrammarCase("dbeaver#35607 anonymous DO block", """
            DO $body$ BEGIN SELECT 1; END; $body$;
            """),
        new GrammarCase("dbeaver#35607 anonymous EXECUTE BLOCK", """
            EXECUTE BLOCK AS BEGIN SELECT 1; END;
            """),
        new GrammarCase("dbeaver#35607 anonymous DECLARE block", """
            DECLARE x integer;
            BEGIN
              IF x = 1 THEN SELECT x; END IF;
            END;
            """),
        new GrammarCase("dbeaver#35607 SQL Server PROC", """
            CREATE OR ALTER PROC dbo.p AS BEGIN SELECT 1; END;
            """),
        new GrammarCase("dbeaver#35607 SQL/PSM trigger", """
            CREATE TRIGGER tr AFTER UPDATE ON tab REFERENCING NEW AS n FOR EACH ROW
            BEGIN ATOMIC IF TRUE THEN SIGNAL SQLSTATE '45000'; END IF; END;
            """),
        new GrammarCase("dbeaver#35607 BigQuery table function", """
            CREATE TABLE FUNCTION dataset.f(x INT64) AS (SELECT x);
            """),
        new GrammarCase("dbeaver#35607 external routine", """
            CREATE FUNCTION f() RETURNS INT LANGUAGE JAVA EXTERNAL NAME 'example.Class.method';
            """),
        new GrammarCase("dbeaver#35607 function with language after body", """
            CREATE FUNCTION f() RETURNS INT AS $body$ SELECT 1; $body$ LANGUAGE sql;
            """),
        new GrammarCase("dbeaver#35607 local declaration and body", """
            CREATE PROCEDURE p IS
              x INTEGER;
            BEGIN
              SELECT x;
            END;
            """),
        new GrammarCase("dbeaver#35607 anonymous NOT ATOMIC", """
            BEGIN NOT ATOMIC SELECT 1; END;
            """),
        new GrammarCase("dbeaver#35607 DO with trailing language", """
            DO $$ BEGIN SELECT 1; END; $$ LANGUAGE plpgsql;
            """),
        new GrammarCase("dbeaver#35607 trigger with several events", """
            CREATE TRIGGER t BEFORE INSERT OR UPDATE ON tab FOR EACH ROW
            BEGIN SET NEW.id = 1; END;
            """),
        new GrammarCase("dbeaver#35607 nested Oracle control flow", """
            CREATE PROCEDURE p AS BEGIN
              IF 1 = 1 THEN SELECT 1; ELSIF 1 = 2 THEN SELECT 2; ELSE SELECT 3; END IF;
              CASE WHEN 1 = 1 THEN SELECT 1; END CASE;
            EXCEPTION WHEN OTHERS THEN SELECT 0;
            END;
            """),
        new GrammarCase("dbeaver#35607 declared cursor", """
            CREATE PROCEDURE p AS DECLARE c CURSOR FOR SELECT id FROM t;
            BEGIN OPEN c; FETCH NEXT FROM c INTO x; CLOSE c; END;
            """),
        new GrammarCase("dbeaver#35607 local table variable", """
            CREATE PROCEDURE p AS BEGIN DECLARE @items TABLE (id int);
              INSERT INTO @items (id) VALUES (1);
              SELECT id FROM @items;
            END;
            """),
        new GrammarCase("dbeaver#35607 declared session temporary table", """
            DECLARE GLOBAL TEMPORARY TABLE SESSION.items (id int);
            """),
        new GrammarCase("dbeaver#35607 separate cursor statements", """
            DECLARE c CURSOR FOR SELECT id FROM tab;
            OPEN c;
            FETCH NEXT FROM c INTO value;
            CLOSE c;
            """),
        new GrammarCase("dbeaver#35607 temporary table inside routine", """
            CREATE PROCEDURE p AS BEGIN CREATE TEMP TABLE items (id int);
              SELECT id FROM items;
              DROP TABLE items;
            END;
            """),
        new GrammarCase("dbeaver#39461 PostgreSQL range overlap operator", """
            select * from public.newtable where validity && daterange(current_date, null);
            """)
    );

    @TestFactory
    @NotNull
    Stream<DynamicTest> acceptsClosedIssueStatements() {
        return CASES.stream().map(testCase -> DynamicTest.dynamicTest(
            testCase.name(),
            () -> assertAccepted(testCase.sql())
        ));
    }

    @Test
    void parsesUserKeywordsAsIdentifiersInExpressions() {
        SQLStandardParser parser = makeParser("SELECT CURRENT_USER, SESSION_USER, SYSTEM_USER, t.SESSION_USER FROM t");
        SQLStandardParser.SqlQueryContext tree = parser.sqlQuery();

        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_columnReference).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_nonReserved).size());
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_generalValueSpecification).isEmpty());
    }

    @Test
    void preservesUserKeywordsInSessionAuthorizationSyntax() {
        for (String keyword : List.of("CURRENT_USER", "SESSION_USER", "SYSTEM_USER")) {
            SQLStandardParser parser = makeParser("SET SESSION AUTHORIZATION " + keyword);
            SQLStandardParser.SqlQueryContext tree = parser.sqlQuery();

            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
            Assertions.assertEquals(1,
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_setSessionAuthorizationIdentifierStatement).size());
        }
    }

    @Test
    void acceptsArraySubqueriesAsValueExpressions() {
        for (String sql : List.of(
            "SELECT ARRAY(SELECT id FROM items) AS ids",
            "SELECT ARRAY((SELECT id FROM items)) AS ids",
            "WITH selected AS (SELECT id FROM items) SELECT ARRAY(SELECT id FROM selected) ids",
            "SELECT wrap_array(ARRAY(SELECT id FROM items), ARRAY(SELECT 0)) AS ids"
        )) {
            SQLStandardParser parser = makeParser(sql);
            var tree = parser.sqlQuery();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), tree.toStringTree(parser));
            Assertions.assertEquals(sql.contains("wrap_array") ? 2 : sql.contains("ARRAY((") ? 0 : 1,
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_functionCallOperand).stream()
                    .filter(n -> n.getChild(0) instanceof SQLStandardParser.DirectSubqueryExpressionContext).count(),
                tree.toStringTree(parser));
            if (sql.contains("ARRAY((")) {
                Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_subquery).size(),
                    tree.toStringTree(parser));
            }
        }
    }

    @Test
    void acceptsWithInsideArraySubquery() {
        assertAccepted("SELECT ARRAY(WITH selected AS (SELECT id FROM items) SELECT id FROM selected) AS ids");
    }

    @Test
    void distinguishesArrayConstructorsFromPostfixIndexes() {
        SQLStandardParser parser = makeParser("""
            SELECT ARRAY[], ARRAY[t.id + 1, NULL][1], ARRAY[[t.id], [t.other_id]],
                   t.array[2], "array"[3], array, array[1:2]
            FROM items t
            """);
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        Assertions.assertEquals(List.of("ARRAY[]", "ARRAY[t.id+1,NULL]", "ARRAY[[t.id],[t.other_id]]"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_arrayValueConstructor).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("[]", "[t.id+1,NULL]", "[[t.id],[t.other_id]]", "[t.id]", "[t.other_id]"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_arrayElementList).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("[1]", "[2]", "[3]", "[1:2]"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueRefIndexingStep).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("t.id", "t.id", "t.other_id", "t.array", "\"array\"", "array", "array"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_columnReference).stream()
                .map(ParseTree::getText).toList(), context);
    }

    @Test
    void keepsDottedColumnNamesSeparateFromPostfixMembers() {
        SQLStandardParser parser = makeParser("""
            SELECT a.b.c.d., CURRENT_DATE.col, CURRENT_DATE., t.*,
                   schema.f().call_field, (a.b).nested_field, a.b[1].indexed_field
            FROM items t
            """);
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        Assertions.assertEquals(List.of("a.b.c.d.", "CURRENT_DATE.col", "CURRENT_DATE.", "t.*", "a.b", "a.b"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_columnReference).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of(".*"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_tupleRefSuffix).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of(".call_field", ".nested_field", ".indexed_field"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueRefMemberStep).stream()
                .map(ParseTree::getText).toList(), context);
    }

    @Test
    void preservesExpressionHeadPrecedenceWithDottedSuffixes() {
        SQLStandardParser parser = makeParser("SELECT ARRAY[1].b, VALUE[1].b, @x.a, @x");
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        Assertions.assertEquals(List.of("ARRAY[1]"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_arrayValueConstructor).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("VALUE"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_generalValueSpecification).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_columnReference).isEmpty(), context);
        Assertions.assertEquals(List.of("@x", "@x"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_variableExpression).stream()
                .map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of(".b", ".b", ".a"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueRefMemberStep).stream()
                .map(ParseTree::getText).toList(), context);
    }

    @Test
    void acceptsWindowDeclarationsAndKeepsWindowUsableAsAnIdentifier() {
        for (String sql : List.of(
            "SELECT window FROM window window ORDER BY window",
            "SELECT 1 window FROM items",
            "SELECT SUM(x) OVER w FROM items WINDOW w AS () QUALIFY SUM(x) OVER w > 0",
            "SELECT SUM(x) OVER w FROM items QUALIFY SUM(x) OVER w > 0 WINDOW w AS ()"
        )) {
            assertAccepted(sql);
        }
    }

    @Test
    void parsesBothOperandsOfParenthesizedBooleanConditions() {
        for (String condition : List.of(
            "(o.is_paid OR o.is_shipped)",
            "(o.is_paid = TRUE OR o.is_shipped = TRUE)",
            "(o.is_paid = TRUE AND o.is_shipped = TRUE)"
        )) {
            SQLStandardParser parser = makeParser("SELECT * FROM orders o WHERE o.status = 'OPEN' AND " +
                condition + " AND o.region = 'EU'");
            var tree = parser.sqlQuery();
            String treeText = tree.toStringTree(parser);
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), treeText);
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), treeText);
            Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), treeText);
            Assertions.assertEquals(List.of("o.status", "o.is_paid", "o.is_shipped", "o.region"),
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_columnReference).stream()
                    .map(node -> node.getText()).toList(), treeText);
        }
    }

    @Test
    void distinguishesGroupedValuesTuplesIntervalsAndSubqueries() {
        SQLStandardParser parser = makeParser("""
            SELECT (x) DAY, (a, b) = (c, d), (left_ts - right_ts) DAY TO SECOND,
                   ((SELECT x FROM source)), EXTRACT(YEAR FROM ts), extract(x), -x + y * z,
                   -EXTRACT(DAY FROM ts) + 1,
                   2 DAY + 1 HOUR, 2 * 3 DAY + 1
            FROM items
            """);
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        Assertions.assertEquals(List.of("(left_ts-right_ts)DAYTOSECOND"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_intervalExpressionBased).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of(",b", ",d"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_parenthesizedRowTail).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_scalarSubquery).size(), context);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_extractExpressionBased).size(), context);
        Assertions.assertEquals(List.of("-EXTRACT(DAYFROMts)+1"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_extractExpressionSignedBased).stream().map(ParseTree::getText).toList(),
            context);
        Assertions.assertEquals(List.of("DAY+1HOUR"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_intervalOperation).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("*3DAY+1"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_intervalOperation2).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("extract(x)"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_functionCallExpression).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("-x+y*z"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueExpressionPrimarySignedBased).stream().map(ParseTree::getText).toList(),
            context);
    }

    @Test
    void distinguishesPredicateContinuationsWithoutConsumingTheOuterBooleanOperator() {
        SQLStandardParser parser = makeParser("""
            SELECT a NOT BETWEEN b + 1 AND c * 2 AND d,
                   a IS NOT DISTINCT FROM b OR c IS NULL,
                   a NOT IN (1, 2), a = ANY (SELECT x FROM items)
            FROM items
            """);
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        Assertions.assertEquals(List.of("NOTBETWEENb+1ANDc*2"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_betweenPredicate).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("ISNOTDISTINCTFROMb", "ISNULL"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_isPredicate).stream().map(ParseTree::getText).toList(), context);
        Assertions.assertEquals(List.of("ANY(SELECTxFROMitems)"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_quantifiedComparisonPredicate).stream().map(ParseTree::getText).toList(),
            context);
    }

    @Test
    void distinguishesQuantifiedScalarOperandsFromTableSubqueries() {
        SQLStandardParser parser = makeParser("""
            SELECT t.id FROM items t
            WHERE t.id = ANY (ARRAY[t.other_id, 0]) AND t.id <> SOME (t.ids) AND t.id > ALL (make_array(t.id))
              AND t.id = ANY (SELECT id FROM source)
              AND t.id <> SOME (SELECT id FROM source)
              AND t.id > ALL (SELECT id FROM source)
            """);
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        var comparisons = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_quantifiedComparisonPredicate).stream()
            .map(SQLStandardParser.QuantifiedComparisonPredicateContext.class::cast).toList();
        Assertions.assertEquals(List.of("ANY", "SOME", "ALL", "ANY", "SOME", "ALL"),
            comparisons.stream().map(comparison -> comparison.quantifier().getText()).toList(), context);
        Assertions.assertEquals(List.of("ARRAY[t.other_id,0]", "t.ids", "make_array(t.id)"),
            comparisons.stream().filter(comparison -> comparison.valueExpression() != null)
                .map(comparison -> comparison.valueExpression().getText()).toList(), context);
        Assertions.assertEquals(List.of("(SELECTidFROMsource)", "(SELECTidFROMsource)", "(SELECTidFROMsource)"),
            comparisons.stream().filter(comparison -> comparison.tableSubquery() != null)
                .map(comparison -> comparison.tableSubquery().getText()).toList(), context);
    }

    @Test
    void retainsQuantifiedArrayWithAnUnfinishedElement() {
        for (String closingBracket : List.of("]", "")) {
            String array = "ARRAY[t.id, " + closingBracket;
            SQLStandardParser parser = makeParser(
                "SELECT * FROM items t WHERE t.id = ANY (" + array + ") AND t.id > 0 ORDER BY t.id");
            var tree = parser.sqlQuery();
            String context = tree.toStringTree(parser);
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
            Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
            Assertions.assertEquals(List.of("ARRAY[t.id," + closingBracket),
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_arrayValueConstructor).stream()
                    .map(ParseTree::getText).toList(), context);
            Assertions.assertEquals(List.of("ANY(ARRAY[t.id," + closingBracket + ")"),
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_quantifiedComparisonPredicate).stream()
                    .map(ParseTree::getText).toList(), context);
            Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_rowValuePredicate).stream()
                .anyMatch(predicate -> predicate.getText().equals("t.id>0")), context);
            Assertions.assertEquals(List.of("ORDERBYt.id"),
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_orderByClause).stream()
                    .map(ParseTree::getText).toList(), context);
        }
    }

    @Test
    void preservesTruthTestsAfterPredicates() {
        SQLStandardParser parser = makeParser("""
            SELECT * FROM items
            WHERE a = b IS TRUE AND a IN (1, 2) IS NOT TRUE AND c = 1 AND d IS UNKNOWN
            """);
        var tree = parser.sqlQuery();
        String context = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), context);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), context);
        Assertions.assertEquals(List.of("a=bISTRUE", "aIN(1,2)ISNOTTRUE", "1", "2", "c=1", "dISUNKNOWN"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_rowValuePredicate).stream()
                .map(ParseTree::getText).toList(), context);
    }

    @Test
    void parsesDistinctFromInSelectListAndWhere() {
        SQLStandardParser parser = makeParser("""
            SELECT t.id, t.code IS DISTINCT FROM t.other_code AS changed, t.name
            FROM test_tab t
            WHERE t.code IS NOT DISTINCT FROM t.other_code
            """);
        var tree = parser.sqlQuery();
        String treeText = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), treeText);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), treeText);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), treeText);
        Assertions.assertEquals(List.of("t.id", "t.codeISDISTINCTFROMt.other_codeASchanged", "t.name"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_derivedColumn).stream()
                .map(node -> node.getText()).toList(), treeText);
        Assertions.assertEquals(List.of("FROMtest_tabt"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_fromClause).stream()
                .map(node -> node.getText()).toList(), treeText);
        Assertions.assertEquals(List.of("WHEREt.codeISNOTDISTINCTFROMt.other_code"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_whereClause).stream()
                .map(node -> node.getText()).toList(), treeText);
    }

    @Test
    void parsesAggregateKeepAndWindowFrameOperands() {
        SQLStandardParser parser = makeParser("""
            SELECT MAX(t.amount) KEEP (DENSE_RANK LAST ORDER BY t.priority NULLS LAST),
                   SUM(t.amount) OVER (PARTITION BY t.category ORDER BY t.id
                      GROUPS BETWEEN (1 + 1) PRECEDING AND CURRENT ROW EXCLUDE TIES)
            FROM items t
            """);
        var tree = parser.sqlQuery();
        String treeText = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), treeText);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), treeText);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), treeText);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_keepClause).size(), treeText);
        Assertions.assertEquals(List.of("(1+1)PRECEDING", "CURRENTROW"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_windowFrameBound).stream()
                .map(node -> node.getText()).toList(), treeText);
    }

    @Test
    void parsesComputedArrayIndexesAndSliceBounds() {
        SQLStandardParser parser = makeParser("""
            SELECT t.items[t.item_index + 1], t.items[t.first_index + 1 : t.last_index - 1]
            FROM test_tab t
            """);
        var tree = parser.sqlQuery();
        String treeText = tree.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), treeText);
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), treeText);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), treeText);
        Assertions.assertEquals(List.of("[t.item_index+1]", "[t.first_index+1:t.last_index-1]"),
            Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueRefIndexingStep).stream()
                .map(node -> node.getText()).toList(), treeText);
    }

    @Test
    void acceptsExistsPredicatesAsSelectListValues() {
        Map<String, Integer> derivedColumnCounts = Map.of(
            "SELECT f.title, EXISTS(SELECT 1 FROM film_actor fa WHERE fa.film_id = f.film_id) AS has_actor "
                + "FROM film f WHERE f.rating = 'PG'", 3,
            "SELECT f.title, NOT EXISTS(SELECT 1 FROM film_actor fa WHERE fa.film_id = f.film_id) AS no_actor FROM film f", 3,
            "SELECT EXISTS(SELECT 1 FROM film_actor) AS has_actor, f.title FROM film f", 3,
            "SELECT f.title, EXISTS(SELECT 1 FROM film_actor fa WHERE fa.film_id = f.film_id) AS has_actor, f. "
                + "FROM film f", 4,
            "SELECT IF(EXISTS(SELECT 1 FROM film_actor), 'y', 'n') FROM film f", 2
        );
        for (var testCase : derivedColumnCounts.entrySet()) {
            SQLStandardParser parser = makeParser(testCase.getKey());
            var tree = parser.sqlQuery();
            String treeText = tree.toStringTree(parser);
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), treeText);
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), treeText);
            Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(), treeText);
            Assertions.assertEquals(testCase.getValue(),
                Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_derivedColumn).size(), treeText);
            Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_existsPredicate).size(), treeText);
            Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_fromClause).size(), treeText);
        }
    }

    @Test
    void keepsExistsInSearchConditionsAsPredicates() {
        for (String sql : List.of(
            "SELECT f.title FROM film f WHERE EXISTS(SELECT 1 FROM film_actor fa WHERE fa.film_id = f.film_id)",
            "SELECT f.title FROM film f WHERE NOT EXISTS(SELECT 1 FROM film_actor fa WHERE fa.film_id = f.film_id) AND f.film_id > 1",
            "SELECT a.last_name FROM actor a JOIN film f ON EXISTS(SELECT 1 FROM film_actor fa WHERE fa.actor_id = a.actor_id)",
            "SELECT f.rating FROM film f GROUP BY f.rating HAVING NOT EXISTS(SELECT 1 FROM film_actor)"
        )) {
            SQLStandardParser parser = makeParser(sql);
            var tree = parser.sqlQuery();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
            var existsNodes = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_existsPredicate);
            Assertions.assertEquals(1, existsNodes.size(), tree.toStringTree(parser));
            Assertions.assertTrue(Trees.getAncestors(existsNodes.iterator().next()).stream()
                .anyMatch(SQLStandardParser.SearchConditionContext.class::isInstance), tree.toStringTree(parser));
        }
    }

    @Test
    void acceptsWithInsideParenthesizedSubqueries() {
        for (String sql : List.of(
            "SELECT (WITH selected AS (SELECT 1 AS id) SELECT id FROM selected) AS id",
            "SELECT * FROM (WITH selected AS (SELECT 1 AS id) SELECT id FROM selected) AS t",
            "WITH outer_cte AS (WITH inner_cte AS (SELECT 1 AS id) SELECT id FROM inner_cte) SELECT id FROM outer_cte"
        )) {
            assertAccepted(sql);
        }
    }

    @Test
    void recognizesDistinctOnBeforeProjection() {
        assertSelectFeature(
            "SELECT DISTINCT ON (t.id, t.active = TRUE) t.name FROM items t ORDER BY t.id",
            SQLStandardParser.RULE_distinctOnClause
        );
        assertSelectFeature("SELECT DISTINCT t.name FROM items t", SQLStandardParser.RULE_setQuantifier);
    }

    @Test
    void recognizesFetchAsRowLimit() {
        for (String sql : List.of(
            "SELECT t.name FROM items t ORDER BY t.id DESC FETCH FIRST 5 ROWS WITH TIES",
            "SELECT t.name FROM items t ORDER BY t.id FETCH NEXT (2 + 3) ROWS ONLY",
            "SELECT name FROM items FETCH FIRST ROW ONLY",
            "SELECT name FETCH FIRST ROW ONLY",
            "SELECT 1 AS name FETCH FIRST ROW ONLY"
        )) {
            assertSelectFeature(sql, SQLStandardParser.RULE_fetchClause);
        }
        assertSelectFeature("SELECT fetch.name FROM items fetch ORDER BY fetch.name LIMIT 5", SQLStandardParser.RULE_limitClause);
    }

    @Test
    void recognizesRowUnitWithoutFetchCount() {
        for (String sql : List.of(
            "SELECT 1 FETCH FIRST ROW",
            "SELECT 1 FETCH FIRST ROW ONLY",
            "WITH a AS (SELECT 1 FETCH FIRST ROW ONLY) SELECT * FROM a"
        )) {
            SQLStandardParser parser = makeParser(sql);
            var tree = parser.sqlQuery();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), sql);
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), sql);
            var clauses = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_fetchClause);
            Assertions.assertEquals(1, clauses.size(), sql);
            var fetch = Assertions.assertInstanceOf(SQLStandardParser.FetchClauseContext.class, clauses.iterator().next());
            Assertions.assertNotNull(fetch.ROW(), sql);
            Assertions.assertNull(fetch.fetchCount(), sql);
            Assertions.assertEquals(sql.contains("ONLY"), fetch.ONLY() != null, sql);
        }
    }

    @Test
    void recognizesIncompleteFetchWithoutConsumingAliases() {
        for (String suffix : List.of("FIRST", "NEXT 5", "FIRST 5 ROWS", "NEXT 5 ROWS WITH")) {
            assertSelectFeature("SELECT 1 FETCH " + suffix, SQLStandardParser.RULE_fetchClause);
            assertSelectFeature("SELECT t.name FROM items t ORDER BY t.id FETCH " + suffix, SQLStandardParser.RULE_fetchClause);
        }
        assertSelectFeature("SELECT 1 fetch", SQLStandardParser.RULE_asClause);
        assertSelectFeature("SELECT 1 AS fetch", SQLStandardParser.RULE_asClause);
    }

    @Test
    void distinguishesEmitChangesFromAliasesAndTableHints() {
        var unaliased = parseCompleteSelect("SELECT x FROM stream EMIT CHANGES");
        assertRuleTexts(unaliased, SQLStandardParser.RULE_emitChangesClause, "EMITCHANGES");
        assertRuleTexts(unaliased, SQLStandardParser.RULE_correlationSpecification);
        assertRuleTexts(unaliased, SQLStandardParser.RULE_tableReferenceHints);

        var hinted = parseCompleteSelect("SELECT x emit FROM stream s WITH (NOLOCK) EMIT CHANGES FETCH NEXT (2) ROWS ONLY");
        assertRuleTexts(hinted, SQLStandardParser.RULE_asClause, "emit");
        assertRuleTexts(hinted, SQLStandardParser.RULE_correlationSpecification, "s");
        assertRuleTexts(hinted, SQLStandardParser.RULE_tableReferenceHints, "WITH(NOLOCK)");
        assertRuleTexts(hinted, SQLStandardParser.RULE_emitChangesClause, "EMITCHANGES");
        assertRuleTexts(hinted, SQLStandardParser.RULE_fetchClause, "FETCHNEXT(2)ROWSONLY");

        for (String alias : List.of("emit", "AS emit")) {
            var aliased = parseCompleteSelect("SELECT x FROM stream " + alias);
            assertRuleTexts(aliased, SQLStandardParser.RULE_correlationSpecification, alias.replace(" ", ""));
            assertRuleTexts(aliased, SQLStandardParser.RULE_emitChangesClause);
        }
    }

    @Test
    void recognizesExtractWithQuotedOrUnquotedField() {
        for (String sql : List.of(
            "SELECT EXTRACT('year' FROM t.created) AS name FROM items t",
            "SELECT EXTRACT(year FROM t.created) AS name FROM items t",
            "SELECT -EXTRACT(year FROM t.created) AS name FROM items t",
            "SELECT 1 + EXTRACT('year' FROM t.created) AS name FROM items t"
        )) {
            assertSelectFeature(sql, SQLStandardParser.RULE_extractExpression);
        }
        assertSelectFeature(
            "SELECT EXTRACT('year' FROM t.created) - 1 AS name FROM items t", SQLStandardParser.RULE_extractExpressionBased);
        assertSelectFeature(
            "SELECT -EXTRACT('year' FROM t.created) * 2 AS name FROM items t", SQLStandardParser.RULE_extractExpressionSignedBased);
        assertSelectFeature("SELECT extract('year', t.created) AS name FROM items t", SQLStandardParser.RULE_functionCallExpression);
    }

    @Test
    void parsesScalarOperatorsAndValueSuffixes() {
        var tree = parseCompleteSelect("""
            SELECT ~t.a DIV t.b ^ t.c, t.a << 2 >> 1, t.a | | t.b,
                   t.doc -> 'items' ->> 0, t.doc #> '{items}' #>> '{0}', t.doc:items,
                   t.label COLLATE app.sort_order AS label, t.created AT TIME ZONE 'UTC' AS local_time
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_unaryScalarOperator, "~");
        assertRuleTexts(tree, SQLStandardParser.RULE_multiplicativeOperation, "DIVt.b", "^t.c");
        assertRuleTexts(tree, SQLStandardParser.RULE_bitwiseOperation, "<<2", ">>1");
        assertRuleTexts(tree, SQLStandardParser.RULE_concatenationOperation, "| |t.b");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonNavigationStep, "->'items'", "->>0", "#>'{items}'", "#>>'{0}'");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionAttributeSpec, ":items");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionCollation, "COLLATEapp.sort_order");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionTimeZone, "ATTIMEZONE'UTC'");
        assertRuleTexts(tree, SQLStandardParser.RULE_fromClause, "FROMitemst");
    }

    @Test
    void parsesDivWithFunctionOperand() {
        var tree = parseCompleteSelect("SELECT a DIV abs(b) FROM items");

        assertRuleTexts(tree, SQLStandardParser.RULE_multiplicativeOperation, "DIVabs(b)");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "abs(b)");
    }

    @Test
    void doesNotConsumeAnUnregisteredMultiwordCall() {
        var parser = makeParser("vendor extension(x)");
        var tree = parser.valueExpression();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
        assertRuleTexts(tree, SQLStandardParser.RULE_columnReference, "vendor");
        Assertions.assertEquals("extension", parser.getInputStream().LT(1).getText());
    }

    @Test
    void distinguishesPairedOperatorsFromBitwiseTokens() {
        var tree = parseCompleteSelect("SELECT a||b, a| \t\n|b, a|b, a&b, a&&b FROM items");
        assertRuleTexts(tree, SQLStandardParser.RULE_concatenationOperation, "||b", "| \t\n|b");
        assertRuleTexts(tree, SQLStandardParser.RULE_bitwiseOperation, "|b", "&b");
        assertRuleTexts(tree, SQLStandardParser.RULE_compOp, "&&");

        var lexer = new SQLStandardLexer(CharStreams.fromString("& & | /* comment */ |"));
        Assertions.assertEquals(List.of(SQLStandardLexer.Ampersand, SQLStandardLexer.Ampersand,
                SQLStandardLexer.VerticalBar, SQLStandardLexer.VerticalBar),
             lexer.getAllTokens().stream().filter(token -> token.getChannel() == Token.DEFAULT_CHANNEL).map(Token::getType).toList());
    }

    @Test
    void parsesMySqlDoubleAmpersandAtLogicalAndPrecedence() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean usesDoubleAmpersandForLogicalAnd() {
                return true;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("SELECT a = 1 && b = 2 AND c = 3 OR d = 4 FROM items", features));
        assertRuleTexts(tree, SQLStandardParser.RULE_booleanTerm, "a=1&&b=2ANDc=3", "d=4");
        assertRuleTexts(tree, SQLStandardParser.RULE_compOp, "=", "=", "=", "=");
    }

    @Test
    void parsesPredicateModifiersAndPreservesOrdinaryIdentifiers() {
        var tree = parseCompleteSelect("""
            SELECT a BETWEEN SYMMETRIC lo AND hi, a NOT BETWEEN ASYMMETRIC lo AND hi,
                   a BETWEEN symmetric AND hi, a NOT SIMILAR TO pat ESCAPE esc, a ISNULL, a NOTNULL,
                   ISNULL(a, b), t.similar, t.symmetric, t.asymmetric
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_betweenPredicate,
            "BETWEENSYMMETRICloANDhi", "NOTBETWEENASYMMETRICloANDhi", "BETWEENsymmetricANDhi");
        assertRuleTexts(tree, SQLStandardParser.RULE_likePredicate, "NOTSIMILARTOpatESCAPEesc");
        assertRuleTexts(tree, SQLStandardParser.RULE_isPredicate, "ISNULL", "NOTNULL");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "ISNULL(a,b)");
        assertRuleTexts(tree, SQLStandardParser.RULE_columnReference,
            "a", "lo", "hi", "a", "lo", "hi", "a", "symmetric", "hi", "a", "pat", "esc", "a", "a", "a", "b",
            "t.similar", "t.symmetric", "t.asymmetric");
    }

    @Test
    void sharesAggregateFilterExtensionsWithoutChangingTheirCallShape() {
        var tree = parseCompleteSelect("""
            SELECT SUM(x) FILTER (k > 0), SUM(x) FILTER (WHERE k > 0),
                   COUNT(* WHERE k > 0), COUNT(*), COUNT(x)
            FROM items
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_filterClause, "FILTER(k>0)", "FILTER(WHEREk>0)");
        assertRuleTexts(tree, SQLStandardParser.RULE_inCallFilterClause, "WHEREk>0");

        for (var parser : List.of(
            makeParser("SUM(* WHERE k > 0)"),
            makeParser("items.COUNT(* WHERE k > 0)"),
            makeParser("COUNT(x WHERE k > 0)")
        )) {
            parser.valueExpression();
            Assertions.assertTrue(parser.getNumberOfSyntaxErrors() > 0 || parser.getInputStream().LA(1) != Token.EOF,
                parser.getInputStream().getText());
        }
    }

    @Test
    void parsesWithinDistinctBeforeOrderingAndFiltering() {
        var tree = parseCompleteSelect(
            "SELECT LISTAGG(x) WITHIN DISTINCT (k, j) WITHIN GROUP (ORDER BY x) FILTER (WHERE j > 0) FROM items");
        assertRuleTexts(tree, SQLStandardParser.RULE_withinDistinctClause, "WITHINDISTINCT(k,j)");
        assertRuleTexts(tree, SQLStandardParser.RULE_withinGroupClause, "WITHINGROUP(ORDERBYx)");
        assertRuleTexts(tree, SQLStandardParser.RULE_filterClause, "FILTER(WHEREj>0)");
    }

    @Test
    void parsesSharedXorAndBangAtTheirOwnPrecedence() {
        var tree = parseCompleteSelect(
            "SELECT !a = 1 AND b XOR NOT c OR d, !!f(x) + 2, t.xor FROM items t");
        assertRuleTexts(tree, SQLStandardParser.RULE_booleanTerm, "!a=1ANDb", "NOTc", "d", "!!f(x)+2", "x", "t.xor");
        var xor = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_booleanXorTerm).iterator().next();
        Assertions.assertEquals("!a=1ANDbXORNOTc", xor.getText());
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionPrimarySignedBased, "!a", "!!f(x)+2");
        assertRuleTexts(tree, SQLStandardParser.RULE_compOp, "=");
        var aliases = parseCompleteSelect("SELECT xor, t.xor, a AS xor, b xor FROM items t");
        assertRuleTexts(aliases, SQLStandardParser.RULE_asClause, "ASxor", "xor");
        assertRuleTexts(aliases, SQLStandardParser.RULE_columnReference, "xor", "t.xor", "a", "b");
        var conditional = parseCompleteSelect("SELECT a XOR b ? c XOR d : e, a ? t.xor : e, a ? b > xor : e FROM items t");
        assertRuleTexts(conditional, SQLStandardParser.RULE_conditionalTail, "?cXORd:e", "?t.xor:e", "?b>xor:e");
        assertRuleTexts(conditional, SQLStandardParser.RULE_conditionalThenExpression, "cXORd", "t.xor", "b>xor");
        var shared = parseCompleteSelect("SELECT !a != b, a ^= b, a ^ b FROM items");
        assertRuleTexts(shared, SQLStandardParser.RULE_unaryScalarOperator, "!");
        assertRuleTexts(shared, SQLStandardParser.RULE_compOp, "!=", "^=");
        assertRuleTexts(shared, SQLStandardParser.RULE_multiplicativeOperation, "^b");
    }

    @Test
    void sharesRegexComparisonsWithoutLosingNegationOrSubqueryOperands() {
        var tree = parseCompleteSelect("""
            SELECT a REGEXP b, a NOT RLIKE b, a NOT REGEXP b, NOT a REGEXP b,
                   a RLIKE ANY (SELECT p FROM patterns), a REGEXP (SELECT p FROM patterns), t.rlike, a rlike
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_regexCompOp, "REGEXP", "NOTRLIKE", "NOTREGEXP", "REGEXP", "RLIKE", "REGEXP");
        assertRuleTexts(tree, SQLStandardParser.RULE_quantifiedComparisonPredicate, "ANY(SELECTpFROMpatterns)");
        assertRuleTexts(tree, SQLStandardParser.RULE_scalarSubquery, "(SELECTpFROMpatterns)");
        assertRuleTexts(tree, SQLStandardParser.RULE_booleanFactor,
            "aREGEXPb", "aNOTRLIKEb", "aNOTREGEXPb", "NOTaREGEXPb",
            "aRLIKEANY(SELECTpFROMpatterns)", "p", "aREGEXP(SELECTpFROMpatterns)", "p", "t.rlike", "a");
        assertRuleTexts(tree, SQLStandardParser.RULE_asClause, "rlike");
    }

    @Test
    void recognizesVendorPredicatesAndPreservesTheirKeywordsAsNames() {
        var mysql = vendorExpressionFeatures(VendorExpressionSyntax.LIKE_BINARY_MODIFIER);
        var mysqlTree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT a RLIKE b, a NOT REGEXP pattern, a NOT LIKE BINARY b ESCAPE esc, a LIKE binary,
                   a MEMBER OF (doc), t.member, t.rlike
            FROM items t
            """, mysql));
        assertRuleTexts(mysqlTree, SQLStandardParser.RULE_regexCompOp, "RLIKE", "NOTREGEXP");
        assertRuleTexts(mysqlTree, SQLStandardParser.RULE_likePredicate, "NOTLIKEBINARYbESCAPEesc", "LIKEbinary");
        assertRuleTexts(mysqlTree, SQLStandardParser.RULE_memberOfPredicate, "MEMBEROF(doc)");
        assertRuleTexts(mysqlTree, SQLStandardParser.RULE_columnReference,
            "a", "b", "a", "pattern", "a", "b", "esc", "a", "binary", "a", "doc", "t.member", "t.rlike");
        String binaryPattern = "SELECT a LIKE BINARY(b) FROM items";
        assertRuleTexts(parseCompleteSelect(binaryPattern), SQLStandardParser.RULE_functionCallExpression, "BINARY(b)");
        assertRuleTexts(parseCompleteSelect(makeTypedLiteralParser(binaryPattern, mysql)), SQLStandardParser.RULE_functionCallExpression);

        var shared = parseCompleteSelect("""
            SELECT a MEMBER OF (doc), a GLOBAL IN (SELECT b FROM rhs), a GLOBAL NOT IN (1, 2)
            FROM items
            """);
        assertRuleTexts(shared, SQLStandardParser.RULE_memberOfPredicate, "MEMBEROF(doc)");
        assertRuleTexts(shared, SQLStandardParser.RULE_inPredicate, "GLOBALIN(SELECTbFROMrhs)", "GLOBALNOTIN(1,2)");

        var salesforceTree = parseCompleteSelect("""
            SELECT Id FROM Account WHERE Tags INCLUDES ('a;b', 'c') AND Tags EXCLUDES ('d')
            """);
        assertRuleTexts(salesforceTree, SQLStandardParser.RULE_multipicklistPredicate, "INCLUDES('a;b','c')", "EXCLUDES('d')");

        assertRuleTexts(parseCompleteSelect("SELECT a REGEXP b, t.match_any, t.includes, t.excludes, t.binary FROM items t"),
            SQLStandardParser.RULE_regexCompOp, "REGEXP");
    }

    @Test
    void sharesMatchPredicatesAndPreservesOperandOwnership() {
        var tree = parseCompleteSelect("""
            SELECT a MATCH (SELECT b FROM rhs), a MATCH UNIQUE FULL (SELECT c FROM rhs),
                   a MATCH PARTIAL (SELECT d FROM rhs), a MATCH ((SELECT e FROM rhs) + 1), a MATCH (SELECT f FROM rhs) + 1,
                   a MATCH 'a', a MATCH_ANY 'b', a MATCH_ALL 'c', a MATCH_PHRASE 'd',
                   a MATCH_PHRASE_PREFIX 'e', a MATCH_PHRASE_EDGE 'f', a MATCH_REGEXP 'g', t.match_any
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_matchPredicate, "MATCH(SELECTbFROMrhs)", "MATCHUNIQUEFULL(SELECTcFROMrhs)",
            "MATCHPARTIAL(SELECTdFROMrhs)", "MATCH((SELECTeFROMrhs)+1)", "MATCH(SELECTfFROMrhs)+1",
            "MATCH'a'", "MATCH_ANY'b'", "MATCH_ALL'c'",
            "MATCH_PHRASE'd'", "MATCH_PHRASE_PREFIX'e'", "MATCH_PHRASE_EDGE'f'", "MATCH_REGEXP'g'");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableSubquery, "(SELECTcFROMrhs)", "(SELECTdFROMrhs)");
        assertRuleTexts(tree, SQLStandardParser.RULE_scalarSubquery, "(SELECTbFROMrhs)", "(SELECTeFROMrhs)", "(SELECTfFROMrhs)");
        var matches = List.copyOf(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_matchPredicate));
        var bare = Assertions.assertInstanceOf(SQLStandardParser.MatchPredicateContext.class, matches.getFirst());
        Assertions.assertEquals("(SELECTbFROMrhs)", bare.characterValueExpression().getText());
        var arithmetic = Assertions.assertInstanceOf(SQLStandardParser.MatchPredicateContext.class, matches.get(4));
        Assertions.assertEquals("(SELECTfFROMrhs)+1", arithmetic.characterValueExpression().getText());
    }

    @Test
    void preservesMatchPredicatesWithoutOperandsDuringEditing() {
        var tree = parseCompleteSelect("SELECT a MATCH, a MATCH UNIQUE, a MATCH_ANY FROM items");
        assertRuleTexts(tree, SQLStandardParser.RULE_matchPredicate, "MATCH", "MATCHUNIQUE");
        assertRuleTexts(tree, SQLStandardParser.RULE_asClause, "MATCH_ANY");
        assertRuleTexts(tree, SQLStandardParser.RULE_fromClause, "FROMitems");
    }

    @Test
    void distinguishesEmptyInListsAndClickHouseSetReferences() {
        var empty = parseCompleteSelect("SELECT a IN (), a NOT IN (), a IN (1, 2) FROM items");
        assertRuleTexts(empty, SQLStandardParser.RULE_emptyInList, "()", "()");
        assertRuleTexts(empty, SQLStandardParser.RULE_inPredicate, "IN()", "NOTIN()", "IN(1,2)");
        assertRuleTexts(makeParser("a IN (").valueExpression(), SQLStandardParser.RULE_emptyInList);

        var clickhouse = vendorExpressionFeatures(VendorExpressionSyntax.BARE_IN_TABLE);
        var references = parseCompleteSelect(makeTypedLiteralParser(
            "SELECT a IN db.rhs, a NOT IN rhs, a GLOBAL NOT IN db.rhs FROM items", clickhouse));
        assertRuleTexts(references, SQLStandardParser.RULE_inPredicateTable, "db.rhs", "rhs", "db.rhs");
        assertRuleTexts(references, SQLStandardParser.RULE_columnReference, "a", "a", "a");
        assertRuleTexts(makeParser("a IN db.rhs").valueExpression(), SQLStandardParser.RULE_inPredicateTable);
    }

    @Test
    void distinguishesLegacyOuterJoinMarkersFromArithmeticAndCalls() {
        var oracle = vendorExpressionFeatures(VendorExpressionSyntax.ORACLE_OUTER_JOIN);
        var oracleTree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT f(+1), a.id FROM alpha a, beta b
            WHERE a.id = b.id(+) AND a.code( + ) = b.code AND a.id + (+1) = b.id
            """, oracle));
        assertRuleTexts(oracleTree, SQLStandardParser.RULE_oracleOuterJoinMarker, "(+)", "(+)");
        assertRuleTexts(oracleTree, SQLStandardParser.RULE_functionCallExpression, "f(+1)");
        assertRuleTexts(oracleTree, SQLStandardParser.RULE_compOp, "=", "=", "=");
        assertRuleTexts(makeParser("a.id = b.id(+)").valueExpression(), SQLStandardParser.RULE_oracleOuterJoinMarker);

        var tsql = vendorExpressionFeatures(VendorExpressionSyntax.LEGACY_TSQL_OUTER_JOIN);
        var tsqlTree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT a.id FROM alpha a, beta b
            WHERE a.id *= b.id AND a.code =* b.code AND a.id * 2 = b.id
            """, tsql));
        assertRuleTexts(tsqlTree, SQLStandardParser.RULE_compOp, "*=", "=*", "=");
        Assertions.assertEquals("a.id", makeParser("a.id *= b.id").valueExpression().getText());
        Assertions.assertEquals("a.id", makeTypedLiteralParser("a.id * = b.id", tsql).valueExpression().getText());
    }

    @NotNull
    private static SQLDialectFeatures vendorExpressionFeatures(@NotNull VendorExpressionSyntax... syntax) {
        return new AbstractSQLDialectFeatures() {
            @Override
            @NotNull
            public Set<VendorExpressionSyntax> getVendorExpressionSyntax() {
                return Set.of(syntax);
            }
        };
    }

    @Test
    void recognizesLowercaseExponentsAndPrefixedHexadecimalLiterals() {
        var tree = parseCompleteSelect("SELECT 1e3, .2e-3, 1E+3, 0xCAFE, 0Xbe, X'CAFE', item.2 FROM items");
        assertRuleTexts(tree, SQLStandardParser.RULE_unsignedNumericLiteral, "1e3", ".2e-3", "1E+3");
        assertRuleTexts(tree, SQLStandardParser.RULE_hexadecimalLiteral, "0xCAFE", "0Xbe");
        assertRuleTexts(tree, SQLStandardParser.RULE_characterStringLiteral, "X'CAFE'");
        assertRuleTexts(tree, SQLStandardParser.RULE_tupleElementStep, ".2");
        for (String invalid : List.of("0x", "0xG", "0xfeedZ")) {
            var token = makeParser(invalid).getInputStream().getTokenSource().nextToken();
            Assertions.assertEquals(SQLStandardLexer.InvalidHexadecimalLiteral, token.getType(), invalid);
            Assertions.assertEquals(invalid, token.getText());
        }
    }

    @Test
    void recognizesXmlElementNamesAndJsonKeyDelimiters() {
        var tree = parseCompleteSelect("""
            SELECT XMLPARSE(DOCUMENT doc), XMLELEMENT(NAME label, doc, name),
                   JSON_OBJECTAGG(k:v), JSON_OBJECTAGG((doc:key):(a ? b : c)),
                   JSON_OBJECTAGG(a ? b : c : v), JSON_OBJECTAGG(doc:key VALUE v), doc:key
            FROM items
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlElementName, "label");
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlElementContent, "doc", "name");
        assertRuleTexts(tree, SQLStandardParser.RULE_specialCallSource, "doc");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonKeyValue,
            "k:v", "(doc:key):(a?b:c)", "a?b:c:v", "doc:keyVALUEv");
        assertRuleTexts(tree, SQLStandardParser.RULE_mapValueKey, "k", "(doc:key)", "a?b:c");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionAttributeSpec, ":key", ":key", ":key");
    }

    @Test
    void parsesOraclePriorAndContiguousNotEquals() {
        var features = vendorExpressionFeatures(VendorExpressionSyntax.ORACLE_OPERATORS);
        var tree = parseCompleteSelect(makeTypedLiteralParser(
            "SELECT PRIOR t.id + 1 ^= t.parent_id, -PRIOR t.id, t.\"prior\" FROM items t", features
        ));
        assertRuleTexts(tree, SQLStandardParser.RULE_unaryScalarOperator, "PRIOR", "-", "PRIOR");
        assertRuleTexts(tree, SQLStandardParser.RULE_additiveOperation, "+1");
        assertRuleTexts(tree, SQLStandardParser.RULE_compOp, "^=");

        assertRuleTexts(makeTypedLiteralParser("a ^ = b", features).valueExpression(), SQLStandardParser.RULE_compOp);
        assertRuleTexts(parseCompleteSelect("SELECT prior, t.prior FROM items t"), SQLStandardParser.RULE_unaryScalarOperator);
    }

    @Test
    void recognizesPostgreSqlRangeGeometryTokensAndPreservesShifts() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsPostgreSQLSymbolicOperators() {
                return true;
            }
        };
        String operators = "&< &> -|- <<| |>> &<| |&> ~=";
        var tokens = (CommonTokenStream) makeTypedLiteralParser(operators, features).getTokenStream();
        tokens.fill();
        Assertions.assertEquals(List.of(operators.split(" ")), tokens.getTokens().stream()
            .filter(t -> t.getType() == SQLStandardLexer.PostgreSQLRangeGeometryOperator).map(Token::getText).toList());
        var tree = parseCompleteSelect(makeTypedLiteralParser("SELECT a&<|b, a>>b, B'010'<<1 FROM items", features));
        assertRuleTexts(tree, SQLStandardParser.RULE_postgreSQLPredicateOperation, "&<|b");
        assertRuleTexts(tree, SQLStandardParser.RULE_bitwiseOperation, ">>b", "<<1");
        assertRuleTexts(makeParser("a<<b").valueExpression(), SQLStandardParser.RULE_bitwiseOperation, "<<b");
        var generic = new SQLStandardLexer(CharStreams.fromString(operators));
        Assertions.assertEquals(List.of(operators.split(" ")), generic.getAllTokens().stream()
            .filter(t -> t.getType() == SQLStandardLexer.PostgreSQLRangeGeometryOperator).map(Token::getText).toList());
    }

    @Test
    void parsesPostgreSqlSymbolicOperatorsWithoutTakingOtherDialectsVariablePrefixes() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsPostgreSQLSymbolicOperators() {
                return true;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT a ~ pat, a ~* pat, a !~ pat, a !~* pat, doc @> rhs, lhs <@ doc, a && b, ~n, a < @threshold,
                   p <-> q + offset_value < 3, v <#> w, v <=> w, v <+> w
            FROM items
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_compOp, "~", "~*", "!~", "!~*", "@>", "<@", "&&", "<", "<");
        assertRuleTexts(tree, SQLStandardParser.RULE_distanceOperation, "<->q+offset_value", "<#>w", "<=>w", "<+>w");
        assertRuleTexts(tree, SQLStandardParser.RULE_unaryScalarOperator, "~");
        var generic = parseCompleteSelect("""
            SELECT a<@threshold, !~n, doc @> rhs, a ~* pat, a !~* pat, v <-> w, v <#> w, v <+> w FROM items
            """);
        assertRuleTexts(generic, SQLStandardParser.RULE_compOp, "<", "@>", "~*", "!~*");
        assertRuleTexts(generic, SQLStandardParser.RULE_variableExpression, "@threshold");
        assertRuleTexts(generic, SQLStandardParser.RULE_unaryScalarOperator, "!", "~");
        assertRuleTexts(generic, SQLStandardParser.RULE_distanceOperation, "<->w", "<#>w", "<+>w");

        var hashComments = createParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC, true);
        var commented = parseCompleteSelect(makeParser("SELECT a<#> line comment\n b FROM items", hashComments));
        assertRuleTexts(commented, SQLStandardParser.RULE_comparisonPredicate, "<b");
        assertRuleTexts(commented, SQLStandardParser.RULE_distanceOperation);
    }

    @Test
    void distinguishesMySqlNullSafeComparisonFromPostgreSqlDistance() {
        var mysql = new AbstractSQLDialectFeatures() {
            @Override
            public boolean usesDoubleAmpersandForLogicalAnd() {
                return true;
            }
        };
        var comparison = parseCompleteSelect(makeTypedLiteralParser(
            "SELECT a + 1 <=> b * 2 && c <=> NULL FROM items", mysql));
        assertRuleTexts(comparison, SQLStandardParser.RULE_comparisonPredicate, "<=>b*2", "<=>NULL");
        assertRuleTexts(comparison, SQLStandardParser.RULE_distanceOperation);

        var postgresql = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsPostgreSQLSymbolicOperators() {
                return true;
            }
        };
        var distance = parseCompleteSelect(makeTypedLiteralParser("SELECT a <=> b + 1 < 3 FROM items", postgresql));
        assertRuleTexts(distance, SQLStandardParser.RULE_distanceOperation, "<=>b+1");
        assertRuleTexts(distance, SQLStandardParser.RULE_comparisonPredicate, "<3");
    }

    @Test
    void distinguishesPostgreSqlQuestionAndTextSearchOperatorsFromTernariesAndParameters() {
        var dialect = new BasicSQLDialect() {
            @Override
            @NotNull
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    public boolean supportsPostgreSQLSymbolicOperators() {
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
        preferences.setValue(ModelPreferences.SQL_PARAMETERS_ENABLED, true);
        preferences.setValue(ModelPreferences.SQL_ANONYMOUS_PARAMETERS_ENABLED, true);
        var syntaxManager = new SQLSyntaxManager(preferences);
        syntaxManager.init(dialect, preferences);
        var params = LSMAnalyzerParameters.forDialect(dialect, syntaxManager);

        var tree = parseCompleteSelect(makeParser("""
            SELECT doc ? 'key' = TRUE, doc ?| keys, doc ?& keys, text@@query,
                   flag ? :yes : :no, doc ? ?, ?, doc ? @key, :doc ? 'key'
            FROM items
            """, params));
        assertRuleTexts(tree, SQLStandardParser.RULE_postgreSQLPredicateOperation,
            "?'key'", "?|keys", "?&keys", "@@query", "??", "?@key", "?'key'");
        assertRuleTexts(tree, SQLStandardParser.RULE_conditionalTail, "?:yes::no");
        assertRuleTexts(tree, SQLStandardParser.RULE_anonymouseParameter, "?", "?");
        assertRuleTexts(tree, SQLStandardParser.RULE_variableExpression, ":yes", ":no", "?", "?", "@key", ":doc");

        var defaultLexer = new SQLStandardLexer(CharStreams.fromString("@@version"));
        Assertions.assertEquals(List.of(SQLStandardLexer.At, SQLStandardLexer.BatchVariableName),
            defaultLexer.getAllTokens().stream().map(Token::getType).toList());
        assertRuleTexts(makeParser("text @@ query").valueExpression(), SQLStandardParser.RULE_postgreSQLPredicateOperation);
        var generic = parseCompleteSelect("SELECT ?|mask, ?&mask FROM items");
        assertRuleTexts(generic, SQLStandardParser.RULE_bitwiseOperation, "|mask", "&mask");
        assertRuleTexts(generic, SQLStandardParser.RULE_postgreSQLPredicateOperation);
    }

    @Test
    void parsesMySqlMatchAgainstModesAsDedicatedExpressions() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsMatchAgainst() {
                return true;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT MATCH(t.title, t.body) AGAINST (@term IN BOOLEAN MODE),
                   MATCH(t.title) AGAINST ('book' IN NATURAL LANGUAGE MODE WITH QUERY EXPANSION),
                   MATCH(t.title) AGAINST ('book' WITH QUERY EXPANSION),
                   MATCH(t.title) AGAINST ('book')
            FROM items t
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_matchAgainstExpression,
            "MATCH(t.title,t.body)AGAINST(@termINBOOLEANMODE)",
            "MATCH(t.title)AGAINST('book'INNATURALLANGUAGEMODEWITHQUERYEXPANSION)",
            "MATCH(t.title)AGAINST('book'WITHQUERYEXPANSION)", "MATCH(t.title)AGAINST('book')");
        assertRuleTexts(tree, SQLStandardParser.RULE_matchAgainstMode,
            "INBOOLEANMODE", "INNATURALLANGUAGEMODEWITHQUERYEXPANSION", "WITHQUERYEXPANSION");
        assertRuleTexts(tree, SQLStandardParser.RULE_variableExpression, "@term");
    }

    @Test
    void contextualExpressionKeywordsRemainUsableAsNames() {
        var preferences = new SimplePreferenceStore() {
            @Override
            public void save() {
                // In-memory test preferences.
            }
        };
        preferences.setValue(ModelPreferences.SQL_PARAMETERS_ENABLED, true);
        var dialect = BasicSQLDialect.INSTANCE;
        var syntaxManager = new SQLSyntaxManager(preferences);
        syntaxManager.init(dialect, preferences);
        var parameters = LSMAnalyzerParameters.forDialect(dialect, syntaxManager);

        var lexer = new SQLStandardLexer(CharStreams.fromString("DiV dividend FORMAT formatter"), parameters);
        Assertions.assertEquals(List.of(SQLStandardLexer.DIV, SQLStandardLexer.Identifier, SQLStandardLexer.FORMAT, SQLStandardLexer.Identifier),
            lexer.getAllTokens().stream().filter(token -> token.getChannel() == Token.DEFAULT_CHANNEL).map(Token::getType).toList());

        var tree = parseCompleteSelect(makeParser("""
             SELECT t.format, t.dividend, :format, :date, :window, :precision, :plain,
                    t.items[:date : :window], t.flag ? :date : t.window,
                    JSON_OBJECTAGG(:key : :value), t.name, t.xmlparse, t.xmlelement
            FROM items t
            """, parameters));
        assertRuleTexts(tree, SQLStandardParser.RULE_columnReference,
             "t.format", "t.dividend", "t.items", "t.flag", "t.window", "t.name", "t.xmlparse", "t.xmlelement");
        assertRuleTexts(tree, SQLStandardParser.RULE_namedParameter,
             ":format", ":date", ":window", ":precision", ":plain", ":date", ":window", ":date", ":key", ":value");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefIndexingStep, "[:date::window]");
        assertRuleTexts(tree, SQLStandardParser.RULE_conditionalTail, "?:date:t.window");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonKeyValue, ":key::value");

        var predicates = parseCompleteSelect(makeParser(
            "SELECT flag ? name NOT RLIKE :pat : 0, flag ? name MATCH_ANY :term : 0 FROM items", parameters));
        assertRuleTexts(predicates, SQLStandardParser.RULE_conditionalTail, "?nameNOTRLIKE:pat:0", "?nameMATCH_ANY:term:0");
        assertRuleTexts(predicates, SQLStandardParser.RULE_namedParameter, ":pat", ":term");
    }

    @Test
    void distinguishesTernaryDelimitersFromBindsAndNestedAttributes() {
        var tree = parseCompleteSelect("SELECT ?, t.flag ? (t.doc:key) : t.other ? 1 : 0 FROM items t");
        assertRuleTexts(tree, SQLStandardParser.RULE_conditionalTail, "?(t.doc:key):t.other?1:0", "?1:0");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionAttributeSpec, ":key");
    }

    @Test
    void distinguishesReceiverMethodsFromQualifiedCallsAndColumns() {
        var tree = parseCompleteSelect("""
            SELECT app.make().render(t.id).result, (t.payload).size(), t.payload[1].size(), app.render(t.id), t.payload
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefMethodStep, ".render(t.id)", ".size()", ".size()");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefMemberStep, ".result");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "app.make()", "app.render(t.id)");
        assertRuleTexts(tree, SQLStandardParser.RULE_columnReference, "t.id", "t.payload", "t.payload", "t.id", "t.payload");
    }

    @Test
    void distinguishesCastsAndArrayIndexes() {
        var tree = parseCompleteSelect("""
            SELECT TRY_CAST(t.raw AS INTEGER), SAFE_CAST(t.raw AS VARCHAR FORMAT 'YYYY-MM-DD'),
                   INTERPRET(t.raw AS TIMESTAMP), t.raw::INTEGER[][1], t.json
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_castSpecification,
            "TRY_CAST(t.rawASINTEGER)", "SAFE_CAST(t.rawASVARCHARFORMAT'YYYY-MM-DD')", "INTERPRET(t.rawASTIMESTAMP)");
        assertRuleTexts(tree, SQLStandardParser.RULE_castFormatClause, "FORMAT'YYYY-MM-DD'");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionCastSpec, "::INTEGER[]");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefIndexingStep, "[1]");
    }

    @Test
    void distinguishesRowConstructorsFromQuotedAndQualifiedRoutines() {
        var tree = parseCompleteSelect("SELECT ROW(1, 'a'), app.row(2), \"ROW\"(3), ROW(ROW(4))");
        assertRuleTexts(tree, SQLStandardParser.RULE_explicitRowConstructor, "ROW(1,'a')", "ROW(ROW(4))", "ROW(4)");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "app.row(2)", "\"ROW\"(3)");
    }

    @Test
    void recognizesGoogleSqlStructAndArrayConstructorShapes() {
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public CollectionConstructorSyntax getCollectionConstructorSyntax() {
                return CollectionConstructorSyntax.GOOGLESQL;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT STRUCT(1 AS label, 2), STRUCT<x INT64, STRING>(1, 'a'), app.struct(1),
                   ARRAY<INT64>[1, 2], [3, 4], t.items[1:3]
            FROM items t
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_structValueConstructor, "STRUCT(1ASlabel,2)", "STRUCT<xINT64,STRING>(1,'a')");
        assertRuleTexts(tree, SQLStandardParser.RULE_googleSqlStructField, "xINT64", "STRING");
        assertRuleTexts(tree, SQLStandardParser.RULE_arrayValueConstructor, "ARRAY<INT64>[1,2]", "[3,4]");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefIndexingStep, "[1:3]");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "app.struct(1)");
        assertRuleTexts(parseCompleteSelect(makeTypedLiteralParser("SELECT STRUCT(1) FETCH FIRST 1 ROW ONLY", features)),
            SQLStandardParser.RULE_fetchClause, "FETCHFIRST1ROWONLY");
        assertRuleTexts(parseCompleteSelect("SELECT STRUCT(1), map(1)"), SQLStandardParser.RULE_functionCallExpression,
            "STRUCT(1)", "map(1)");
    }

    @Test
    void distinguishesAdjacentGoogleSqlTypeClosersFromShifts() {
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public CollectionConstructorSyntax getCollectionConstructorSyntax() {
                return CollectionConstructorSyntax.GOOGLESQL;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT ARRAY<STRUCT<id INT64, label STRING>>[], STRUCT<a ARRAY<INT64>>(ARRAY<INT64>[1]),
                   CAST(NULL AS STRUCT<a ARRAY<STRUCT<r RANGE<DATE>>>>), ARRAY<ARRAY<INT64> >[], 8 >> 1
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_googleSqlPairedStructType, "STRUCT<idINT64,labelSTRING>>");
        assertRuleTexts(tree, SQLStandardParser.RULE_googleSqlPairedArrayType, "ARRAY<INT64>>", "ARRAY<STRUCT<rRANGE<DATE>>>>");
        assertRuleTexts(tree, SQLStandardParser.RULE_googleSqlPairedRangeType, "RANGE<DATE>>");
        assertRuleTexts(tree, SQLStandardParser.RULE_bitwiseOperation, ">>1");
    }

    @Test
    void parsesStructuredXmlAndLargeObjectTypes() {
        var tree = parseCompleteSelect("""
            SELECT CAST(NULL AS XML(DOCUMENT dbo.catalog)), CAST(NULL AS XML(CONTENT dbo.catalog)),
                   CAST(NULL AS XML(dbo.catalog)), CAST(NULL AS CHARACTER LARGE OBJECT(2M)),
                   CAST(NULL AS NATIONAL CHAR LARGE OBJECT(8 K)), CAST(NULL AS BINARY LARGE OBJECT(100)),
                   CAST(NULL AS NCLOB(1G))
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTypeModifier, "(DOCUMENTdbo.catalog)", "(CONTENTdbo.catalog)", "(dbo.catalog)");
        assertRuleTexts(tree, SQLStandardParser.RULE_largeObjectTypeName,
            "CHARACTERLARGEOBJECT", "NATIONALCHARLARGEOBJECT", "BINARYLARGEOBJECT");
        assertRuleTexts(tree, SQLStandardParser.RULE_largeObjectLength, "(2M)", "(8K)", "(100)", "(1G)");
    }

    @Test
    void distinguishesFixedTypeHeadsFromQualifiedTypeNames() {
        var tree = parseCompleteSelect("""
            SELECT CAST(NULL AS XML(DOCUMENT dbo.catalog)), CAST(NULL AS VARCHAR2(10 CHAR)),
                   CAST(NULL AS BLOB(2M)), CAST(NULL AS inventory.blob(10))
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTypeModifier, "(DOCUMENTdbo.catalog)");
        assertRuleTexts(tree, SQLStandardParser.RULE_oracleCharacterLength, "(10CHAR)");
        assertRuleTexts(tree, SQLStandardParser.RULE_largeObjectLength, "(2M)");
        assertRuleTexts(tree, SQLStandardParser.RULE_typeArguments, "(10)");
    }

    @Test
    void distinguishesVersionAsOfFromVersionAliases() {
        var timeTravel = parseCompleteSelect("SELECT id FROM stock SYSTEM_VERSION AS OF 5 AS snapshot");
        assertRuleTexts(timeTravel, SQLStandardParser.RULE_databricksVersionAsOf, "SYSTEM_VERSIONASOF5");
        assertRuleTexts(timeTravel, SQLStandardParser.RULE_correlationName, "snapshot");

        var alias = parseCompleteSelect("SELECT version.id FROM stock version");
        assertRuleTexts(alias, SQLStandardParser.RULE_databricksVersionAsOf);
        assertRuleTexts(alias, SQLStandardParser.RULE_correlationName, "version");
    }

    @Test
    void parsesNationalCharacterTypesAndLengths() {
        var tree = parseCompleteSelect("""
            SELECT CAST(NULL AS NATIONAL CHARACTER), CAST(NULL AS NATIONAL CHARACTER(12)),
                   CAST(NULL AS NATIONAL CHARACTER VARYING(20))
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_dataType,
            "NATIONALCHARACTER", "NATIONALCHARACTER(12)", "NATIONALCHARACTERVARYING(20)");
        assertRuleTexts(tree, SQLStandardParser.RULE_typeArguments, "(12)", "(20)");
    }

    @Test
    void parsesOracleCharacterLengthUnits() {
        var tree = parseCompleteSelect("""
            SELECT CAST(NULL AS VARCHAR2(20 CHAR)), CAST(NULL AS VARCHAR2(20 byte)), CAST(NULL AS VARCHAR2(20))
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_oracleCharacterLength, "(20CHAR)", "(20byte)");
        assertRuleTexts(tree, SQLStandardParser.RULE_typeArguments, "(20)");
    }

    @Test
    void parsesStandaloneGoogleSqlRangeTypes() {
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public CollectionConstructorSyntax getCollectionConstructorSyntax() {
                return CollectionConstructorSyntax.GOOGLESQL;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT CAST(NULL AS RANGE<DATE>), CAST(NULL AS RANGE<DATETIME>), CAST(NULL AS RANGE<TIMESTAMP>)
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_dataType, "RANGE<DATE>", "RANGE<DATETIME>", "RANGE<TIMESTAMP>");
        assertRuleTexts(tree, SQLStandardParser.RULE_rangeLiteralType, "RANGE<DATE>", "RANGE<DATETIME>", "RANGE<TIMESTAMP>");
    }

    @Test
    void parsesMySqlArrayCastSuffixOnlyOnParenthesizedCasts() {
        var tree = parseCompleteSelect("""
            SELECT CAST(raw AS UNSIGNED ARRAY), raw::INTEGER[][1], raw::UNSIGNED AS ARRAY
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_mysqlCastArraySuffix, "ARRAY");
        assertRuleTexts(tree, SQLStandardParser.RULE_castTarget, "UNSIGNED", "INTEGER[]", "UNSIGNED");
        assertRuleTexts(tree, SQLStandardParser.RULE_castArrayDimension, "[]");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefIndexingStep, "[1]");
    }

    @Test
    void parsesSequenceNextValueRootOperandAndJdbcDatetimeEscapes() {
        var tree = parseCompleteSelect("""
            SELECT NEXT VALUE FOR app.seq, CONNECT_BY_ROOT t.id, {d '2026-01-02'}, {t '12:30:01'},
                   {TS '2026-01-02 12:30:01'}, t.next, t.connect_by_root
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_sequenceNextValue, "NEXTVALUEFORapp.seq");
        assertRuleTexts(tree, SQLStandardParser.RULE_connectByRootExpression, "CONNECT_BY_ROOTt.id");
        assertRuleTexts(tree, SQLStandardParser.RULE_jdbcDatetimeEscape,
            "{d'2026-01-02'}", "{t'12:30:01'}", "{TS'2026-01-02 12:30:01'}");
        assertRuleTexts(tree, SQLStandardParser.RULE_columnReference, "t.id", "t.next", "t.connect_by_root");
    }

    @Test
    void recognizesDuckDbStructAndMapFieldsWithoutConsumingTheColonAsASuffix() {
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public CollectionConstructorSyntax getCollectionConstructorSyntax() {
                return CollectionConstructorSyntax.DUCKDB;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT {'a':t.id, field:(t.id + 1)}, MAP{t.key:t.value, 'next':(t.other)}, MAP{}, [1, 2]
            FROM items t
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_duckDbStructField, "'a':t.id", "field:(t.id+1)");
        assertRuleTexts(tree, SQLStandardParser.RULE_mapValueEntry, "t.key:t.value", "'next':(t.other)");
        assertRuleTexts(tree, SQLStandardParser.RULE_mapValueKey, "t.key", "'next'");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionAttributeSpec);
        assertRuleTexts(tree, SQLStandardParser.RULE_arrayValueConstructor, "[1,2]");
    }

    @Test
    void recognizesOnlyAllowlistedTypedLiteralPrefixes() {
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public Set<String> getTypedLiteralPrefixes() {
                return Set.of("JSON", "NUMERIC", "DECIMAL", "BIGNUMERIC", "BIGDECIMAL", "DATETIME", "RANGE");
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT json '{}', NUMERIC '1.23', DECIMAL '1.0', BIGNUMERIC '2.0', BIGDECIMAL '3.0',
                   DATETIME '2026-01-01 12:00:00',
                   RANGE<DATE> '[2026-01-01, 2026-02-01)',
                   RANGE<DATETIME> '[2026-01-01 00:00:00, UNBOUNDED)',
                   RANGE<TIMESTAMP> '[2026-01-01 00:00:00+00, UNBOUNDED)',
                   DATE '2026-01-01', numeric(10,2), t.json, t.datetime
            FROM items t WHERE datetime < t.ends_at AND numeric > 0
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_typedLiteral,
            "json'{}'", "NUMERIC'1.23'", "DECIMAL'1.0'", "BIGNUMERIC'2.0'", "BIGDECIMAL'3.0'",
            "DATETIME'2026-01-01 12:00:00'", "RANGE<DATE>'[2026-01-01, 2026-02-01)'",
            "RANGE<DATETIME>'[2026-01-01 00:00:00, UNBOUNDED)'",
            "RANGE<TIMESTAMP>'[2026-01-01 00:00:00+00, UNBOUNDED)'");
        assertRuleTexts(tree, SQLStandardParser.RULE_rangeLiteralType, "RANGE<DATE>", "RANGE<DATETIME>", "RANGE<TIMESTAMP>");
        assertRuleTexts(tree, SQLStandardParser.RULE_compOp, "<", ">");
        assertRuleTexts(tree, SQLStandardParser.RULE_dateLiteral, "DATE'2026-01-01'");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "numeric(10,2)");

        for (String sql : List.of("custom_type 'value'", "\"JSON\" 'value'", "app.JSON 'value'", "JSON.app 'value'",
            "NUMERIC(10,2) 'value'")) {
            assertRuleTexts(makeTypedLiteralParser(sql, features).valueExpression(), SQLStandardParser.RULE_typedLiteral);
        }
        assertRuleTexts(makeParser("JSON 'value'").valueExpression(), SQLStandardParser.RULE_typedLiteral);

        for (var parser : List.of(makeTypedLiteralParser("RANGE 'value'", features),
            makeTypedLiteralParser("RANGE<TIME> 'value'", features),
            makeParser("RANGE<DATE> '[2026-01-01, 2026-02-01)'"))) {
            var expression = parser.valueExpression();
            Assertions.assertTrue(parser.getNumberOfSyntaxErrors() > 0 || parser.getInputStream().LA(1) != Token.EOF,
                () -> expression.toStringTree(parser));
        }
    }

    @Test
    void recognizesNamedTypedLiteralsWithoutReusingCastTargetSyntax() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsArbitraryTypedLiteralPrefixes() {
                return true;
            }
        };
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT app."MyType" 'value', numeric(10,2) '1.23',
                   timestamp(3) with time zone '2026-12-25 12:00:00+00', double precision '1.0',
                   bit varying(4) '1010', character varying(8) 'value',
                   app."MyType"(x), t.bit, t.double, t.precision, t.varying FROM items t
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_typedLiteral,
            "app.\"MyType\"'value'", "numeric(10,2)'1.23'", "timestamp(3)withtimezone'2026-12-25 12:00:00+00'",
            "doubleprecision'1.0'", "bitvarying(4)'1010'", "charactervarying(8)'value'");
        assertRuleTexts(tree, SQLStandardParser.RULE_typedLiteralDataType,
            "app.\"MyType\"", "numeric(10,2)", "timestamp(3)withtimezone", "doubleprecision",
            "bitvarying(4)", "charactervarying(8)");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "app.\"MyType\"(x)");
        assertRuleTexts(tree, SQLStandardParser.RULE_columnReference, "x", "t.bit", "t.double", "t.precision", "t.varying");

        for (String sql : List.of("integer[] '{1,2}'", "app. 'value'", "custom_type(x => 1) 'value'",
            "custom_type(x ORDER BY x) 'value'", "double varying 'value'", "bit precision 'value'")) {
            assertRuleTexts(makeTypedLiteralParser(sql, features).valueExpression(), SQLStandardParser.RULE_typedLiteral);
        }
    }

    @Test
    void recognizesMultiwordCastTypesThroughTypeModifiers() {
        var tree = parseCompleteSelect("""
            SELECT CAST(a AS DOUBLE PRECISION), CAST(b AS BIT VARYING), CAST(c AS CHARACTER VARYING) FROM items
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_dataType, "DOUBLEPRECISION", "BITVARYING", "CHARACTERVARYING");
        assertRuleTexts(tree, SQLStandardParser.RULE_typeModifier, "PRECISION", "VARYING", "VARYING");
    }

    @NotNull
    private static SQLStandardParser makeTypedLiteralParser(@NotNull String sql, @NotNull SQLDialectFeatures features) {
        var dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return features;
            }
        };
        return makeParser(sql, createParameters(dialect));
    }

    @Test
    void parsesLambdaArgumentsWithoutChangingJsonOrNamedArrows() {
        SQLDialectFeatures features = new AbstractSQLDialectFeatures() {
            @Override
            @NotNull
            public Map<String, Set<Integer>> getLambdaCallArgumentPositions() {
                return Map.of("TRANSFORM", Set.of(2), "ZIP_WITH", Set.of(3));
            }
        };
        var lambda = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT transform(a, x -> x + 1), zip_with(a, b, (x, y) -> x + y),
                   f(doc -> 'key', doc -> path, doc ->> 0), transform(doc -> path, x -> y),
                   f(arg => t.doc -> 'key'), doc -> 0
            FROM items t
            """, features));
        assertRuleTexts(lambda, SQLStandardParser.RULE_lambdaCallArgument, "x->x+1", "(x,y)->x+y", "x->y");
        assertRuleTexts(lambda, SQLStandardParser.RULE_namedCallArgument, "arg=>t.doc->'key'");
        assertRuleTexts(lambda, SQLStandardParser.RULE_jsonNavigationStep, "->'key'", "->path", "->>0", "->path", "->'key'", "->0");

        var json = parseCompleteSelect("SELECT f(doc -> 'key', doc -> path, doc ->> 0) FROM items");
        assertRuleTexts(json, SQLStandardParser.RULE_lambdaCallArgument);
        assertRuleTexts(json, SQLStandardParser.RULE_jsonNavigationStep, "->'key'", "->path", "->>0");
    }

    @Test
    void parsesNamedArgumentsAndJdbcFunctionEscapes() {
        var tree = parseCompleteSelect("""
            SELECT app.f(t.id, amount => t.amount + 1, label := t.label), {fn CONCAT(t.label, '!')}
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_namedCallArgument, "amount=>t.amount+1", "label:=t.label");
        assertRuleTexts(tree, SQLStandardParser.RULE_jdbcFunctionEscape, "{fnCONCAT(t.label,'!')}");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression,
            "app.f(t.id,amount=>t.amount+1,label:=t.label)", "CONCAT(t.label,'!')");
    }

    @Test
    void distinguishesCallGroupsAndTupleOrdinalsFromRegularOperands() {
        var tree = parseCompleteSelect("""
            SELECT APPROXIMATE count(x), f(1)(x), f(x).2, t.entry.1.2, t.entries[1].2,
                   t.doc:(t.key_col), t.entries[lo:(hi)], .2, 2., 2.5, .2E3
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_approximateCallPrefix, "APPROXIMATE");
        assertRuleTexts(tree, SQLStandardParser.RULE_chainedCallArguments, "(x)");
        assertRuleTexts(tree, SQLStandardParser.RULE_tupleElementStep, ".2", ".1", ".2", ".2");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionAttributeSpec, ":(t.key_col)");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueRefIndexingStepSlice, "lo:(hi)");
        assertRuleTexts(tree, SQLStandardParser.RULE_decimalValue, ".2", "2.", "2.5");
        assertRuleTexts(tree, SQLStandardParser.RULE_unsignedNumericLiteral, "1", "1", ".2", "2.", "2.5", ".2E3");

        var incompleteKey = parseCompleteSelect("SELECT t.doc:(t.) FROM items t");
        assertRuleTexts(incompleteKey, SQLStandardParser.RULE_valueExpressionAttributeSpec, ":(t.)");
        assertRuleTexts(incompleteKey, SQLStandardParser.RULE_columnReference, "t.doc", "t.");
    }

    @Test
    void distinguishesNegativeTupleOrdinalsFromSubtraction() {
        var tree = parseCompleteSelect("SELECT t.pair.-1, t.pairs[1].-2, t.pairs.2, 1.-2, x - 1 FROM items t");
        assertRuleTexts(tree, SQLStandardParser.RULE_tupleElementStep, ".-1", ".-2", ".2");
        assertRuleTexts(tree, SQLStandardParser.RULE_additiveOperation, "-2", "-1");
    }

    @Test
    void recognizesCollationOnAStringLiteralWithoutAnAlias() {
        var tree = parseCompleteSelect("SELECT 'label' COLLATE Latin1_General_CI_AS");
        assertRuleTexts(tree, SQLStandardParser.RULE_valueExpressionCollation, "COLLATELatin1_General_CI_AS");
        assertRuleTexts(tree, SQLStandardParser.RULE_asClause);
    }

    @Test
    void distinguishesAggregateHavingModesFromOrdinaryNames() {
        var tree = parseCompleteSelect("""
            SELECT ANY_VALUE(t.content HAVING MIN t.min), ANY_VALUE(t.document HAVING MAX t.max),
                   min(t.min), max(t.max), t.content, t.document
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_aggregateHavingClause, "HAVINGMINt.min", "HAVINGMAXt.max");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression,
            "ANY_VALUE(t.contentHAVINGMINt.min)", "ANY_VALUE(t.documentHAVINGMAXt.max)", "min(t.min)", "max(t.max)");
    }

    @Test
    void distinguishesStructuredStringAndXmlCallsFromOrdinaryCalls() {
        var tree = parseCompleteSelect("""
            SELECT SUBSTRING(t.label FROM 2 FOR 3), TRIM(BOTH 'x' FROM t.label),
                   OVERLAY(t.label PLACING 'x' FROM 2 FOR 3), CONVERT(t.label USING utf8),
                   XMLFOREST(t.id AS item_id, t.label), XMLSERIALIZE(CONTENT t.doc AS VARCHAR(100)),
                   XMLSERIALIZE(DOCUMENT t.doc AS VARCHAR(100)), substring(t.label, 2)
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_specialStringCall, "SUBSTRING(t.labelFROM2FOR3)",
            "TRIM(BOTH'x'FROMt.label)", "OVERLAY(t.labelPLACING'x'FROM2FOR3)", "CONVERT(t.labelUSINGutf8)");
        assertRuleTexts(tree, SQLStandardParser.RULE_sqlXmlCall,
            "XMLFOREST(t.idASitem_id,t.label)", "XMLSERIALIZE(CONTENTt.docASVARCHAR(100))",
            "XMLSERIALIZE(DOCUMENTt.docASVARCHAR(100))");
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlForestItem, "t.idASitem_id", "t.label");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression, "substring(t.label,2)");
        assertRuleTexts(tree, SQLStandardParser.RULE_fromClause, "FROMitemst");
    }

    @Test
    void parsesSqlJsonCallClausesAndConstructors() {
        var tree = parseCompleteSelect("""
            SELECT JSON_VALUE(t.doc, '$.id' PASSING t.id AS id RETURNING INTEGER DEFAULT 0 ON EMPTY NULL ON ERROR),
                   JSON_QUERY(t.doc, '$.items'), JSON_EXISTS(t.doc, '$.id'),
                   JSON_OBJECT('id' VALUE t.id ABSENT ON NULL), JSON_ARRAY(t.id, t.label NULL ON NULL),
                   JSON_OBJECTAGG(t.label VALUE t.id), JSON_ARRAYAGG(t.id ORDER BY t.label)
            FROM items t
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonQueryCall,
            "JSON_VALUE(t.doc,'$.id'PASSINGt.idASidRETURNINGINTEGERDEFAULT0ONEMPTYNULLONERROR)",
            "JSON_QUERY(t.doc,'$.items')", "JSON_EXISTS(t.doc,'$.id')");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonPassingArgument, "t.idASid");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonReturningClause, "RETURNINGINTEGER");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonBehaviorClause, "DEFAULT0ONEMPTY", "NULLONERROR");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonConstructorCall, "JSON_OBJECT('id'VALUEt.idABSENTONNULL)",
            "JSON_ARRAY(t.id,t.labelNULLONNULL)", "JSON_OBJECTAGG(t.labelVALUEt.id)", "JSON_ARRAYAGG(t.idORDERBYt.label)");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonKeyValue, "'id'VALUEt.id", "t.labelVALUEt.id");
        assertRuleTexts(tree, SQLStandardParser.RULE_fromClause, "FROMitemst");
    }

    @NotNull
    private static SQLStandardParser.SqlQueryContext parseCompleteSelect(@NotNull String sql) {
        return parseCompleteSelect(makeParser(sql));
    }

    @NotNull
    private static SQLStandardParser.SqlQueryContext parseCompleteSelect(@NotNull SQLStandardParser parser) {
        var lexer = Assertions.assertInstanceOf(SQLStandardLexer.class, parser.getInputStream().getTokenSource());
        var errors = new SyntaxErrorCollector();
        lexer.addErrorListener(errors);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), () -> tree.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), () -> tree.toStringTree(parser));
        Assertions.assertTrue(errors.isEmpty(), errors::describe);
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty(),
            () -> tree.toStringTree(parser));
        return tree;
    }

    private static void assertRuleTexts(@NotNull ParseTree tree, int rule, @NotNull String... expected) {
        Assertions.assertEquals(List.of(expected), Trees.findAllRuleNodes(tree, rule).stream().map(ParseTree::getText).toList(),
            () -> SQLStandardParser.ruleNames[rule] + " in " + tree.getText());
    }

    private static void assertSelectFeature(@NotNull String select, int rule) {
        SQLStandardParser standalone = makeParser(select);
        var standaloneTree = standalone.sqlQuery();
        Assertions.assertEquals(0, standalone.getNumberOfSyntaxErrors(), select);
        Assertions.assertEquals(Token.EOF, standalone.getInputStream().LA(1), select);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(standaloneTree, rule).size(), select);

        String sql = "WITH a AS (" + select + "), b AS (SELECT a.name FROM a) SELECT b.name FROM b";
        SQLStandardParser nested = makeParser(sql);
        var nestedTree = nested.sqlQuery();
        Assertions.assertEquals(0, nested.getNumberOfSyntaxErrors(), sql);
        Assertions.assertEquals(Token.EOF, nested.getInputStream().LA(1), sql);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(nestedTree, rule).size(), sql);
        Assertions.assertEquals(2, Trees.findAllRuleNodes(nestedTree, SQLStandardParser.RULE_with_list_element).size(), sql);
        Assertions.assertEquals(3, Trees.findAllRuleNodes(nestedTree, SQLStandardParser.RULE_querySpecification).size(), sql);
    }

    @Test
    void keepsLeftLateralSubqueryOutOfFromGroupRecovery() {
        var parser = makeParser("""
            SELECT * FROM prt1 t1 LEFT JOIN LATERAL
              (SELECT t2.a AS t2a, t3.a AS t3a, least(t1.a,t2.a,t3.b) FROM prt1 t2 JOIN prt2 t3 ON (t2.a = t3.b)) ss
              ON t1.a = ss.t2a WHERE t1.b = 0 ORDER BY t1.a;
            """);
        var lexer = Assertions.assertInstanceOf(SQLStandardLexer.class, parser.getInputStream().getTokenSource());
        var errors = new SyntaxErrorCollector();
        lexer.addErrorListener(errors);
        var statement = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), () -> statement.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        Assertions.assertTrue(errors.isEmpty(), errors::describe);
        assertRuleTexts(statement, SQLStandardParser.RULE_anyUnexpected);
        assertRuleTexts(statement, SQLStandardParser.RULE_derivedTable,
            "(SELECTt2.aASt2a,t3.aASt3a,least(t1.a,t2.a,t3.b)FROMprt1t2JOINprt2t3ON(t2.a=t3.b))");
        assertRuleTexts(statement, SQLStandardParser.RULE_joinCondition, "ON(t2.a=t3.b)", "ONt1.a=ss.t2a");
    }

    @Test
    void ownsOneLanguageClauseOnAQuotedDoBlock() {
        for (String sql : List.of("DO LANGUAGE plpgsql 'BEGIN NULL; END'", "DO 'BEGIN NULL; END' LANGUAGE plpgsql")) {
            var statement = parseCompleteSelect(sql);
            assertRuleTexts(statement, SQLStandardParser.RULE_anonymousBlockLanguage, "LANGUAGEplpgsql");
            assertRuleTexts(statement, SQLStandardParser.RULE_characterStringLiteral, "'BEGIN NULL; END'");
        }
        String repeated = "DO LANGUAGE plpgsql 'BEGIN NULL; END' LANGUAGE plpgsql";
        assertNotAcceptedWithoutRecovery(makeParser(repeated), repeated);
    }

    @Test
    void recognizesNestedSqlAndClosingDollarTag() {
        String sql = "DO $outer$ BEGIN SELECT 1; SELECT '$outer$'; END; $outer$;";
        SQLStandardParser parser = makeParser(sql);
        var tree = parser.sqlQueries();

        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anonymousBlockStatement).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_dollarQuotedBody).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralBlock).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_directSqlDataStatement).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_sqlQuery).size());
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
    }

    @Test
    void recognizesSqlInsideFunctionAndTriggerBodies() {
        SQLStandardParser routineParser = makeParser("CREATE FUNCTION f() RETURNS int AS $fn$ BEGIN SELECT 1; END; $fn$");
        var routine = routineParser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(routine, SQLStandardParser.RULE_createNamedObjectStatement).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(routine, SQLStandardParser.RULE_proceduralBlock).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(routine, SQLStandardParser.RULE_directSqlDataStatement).size());

        SQLStandardParser triggerParser = makeParser("CREATE TRIGGER t AFTER INSERT ON tab BEGIN INSERT INTO audit VALUES (1); END");
        var trigger = triggerParser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(trigger, SQLStandardParser.RULE_createTriggerStatement).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(trigger, SQLStandardParser.RULE_proceduralBlock).size());
        Assertions.assertFalse(Trees.findAllRuleNodes(trigger, SQLStandardParser.RULE_directSqlDataStatement).isEmpty());
        Assertions.assertEquals(0, routineParser.getNumberOfSyntaxErrors());
        Assertions.assertEquals(0, triggerParser.getNumberOfSyntaxErrors());
    }

    @Test
    void recoversOrphanCommasAtProceduralStatementBoundaries() {
        var parser = makeParser("CREATE PROCEDURE p AS BEGIN , SELECT a FROM t; , SELECT c FROM u; END");
        var tree = parser.sqlQuery();

        Assertions.assertEquals(2, parser.getNumberOfSyntaxErrors(), () -> tree.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        assertRuleTexts(tree, SQLStandardParser.RULE_proceduralStrayComma, ",", ",");
        assertRuleTexts(tree, SQLStandardParser.RULE_directSqlDataStatement, "SELECTaFROMt", "SELECTcFROMu");
        assertRuleTexts(tree, SQLStandardParser.RULE_proceduralStatementTokens);
    }

    @Test
    void keepsCommasWithinEmbeddedSelectsAndOpaqueStatements() {
        var tree = parseCompleteSelect("""
            CREATE PROCEDURE p AS BEGIN
                SELECT a, FROM t SELECT c FROM u;
                PRINT dbo.message, 2;
            END
            """);

        assertRuleTexts(tree, SQLStandardParser.RULE_selectList, "a,", "c");
        assertRuleTexts(tree, SQLStandardParser.RULE_fromClause, "FROMt", "FROMu");
        assertRuleTexts(tree, SQLStandardParser.RULE_proceduralStrayComma);
        assertRuleTexts(tree, SQLStandardParser.RULE_proceduralStatementTokens, "PRINTdbo.message,2");
    }

    @Test
    void parsesNestedPostgresProcedure() {
        String sql = """
            CREATE OR REPLACE PROCEDURE demo_completion_pg()
            LANGUAGE plpgsql
            AS $yyyy$
            DECLARE
                base_amount numeric DEFAULT 1;
            BEGIN
                CREATE TEMP TABLE demo_scope_items (id integer, amount numeric) ON COMMIT DROP;
                CREATE TEMP TABLE demo_scope_log (id integer, amount numeric, stage text) ON COMMIT DROP;
                INSERT INTO demo_scope_items (id, amount) VALUES (1, 12.50), (2, 25.00);

                -- The FOR query supplies a block-local record without an explicit assignment.
                FOR item IN SELECT s.id, s.amount FROM demo_scope_items AS s LOOP
                    IF item.id = 1 THEN
                        DECLARE
                            branch_bonus numeric DEFAULT 5;
                        BEGIN
                            INSERT INTO demo_scope_log (id, amount, stage)
                            SELECT s.id, s.amount + base_amount + branch_bonus, 'branch'
                              FROM demo_scope_items AS s WHERE s.id = item.id;

                            LOOP
                                DECLARE
                                    loop_bonus numeric DEFAULT 2;
                                BEGIN
                                    INSERT INTO demo_scope_log (id, amount, stage)
                                    SELECT s.id, s.amount + branch_bonus + loop_bonus, 'inner loop'
                                      FROM demo_scope_items AS s WHERE s.id = item.id;
                                    EXIT; -- One inner iteration is sufficient for the demo.
                                END;
                            END LOOP;
                        END;
                    ELSE
                        -- branch_bonus and loop_bonus are not visible in this sibling arm.
                        INSERT INTO demo_scope_log (id, amount, stage)
                        SELECT s.id, s.amount + base_amount, 'other branch'
                          FROM demo_scope_items AS s WHERE s.id = item.id;
                    END IF;

                    -- Sequenced after the IF: only outer locals and the FOR record remain.
                    INSERT INTO demo_scope_log (id, amount, stage)
                    SELECT s.id, s.amount + base_amount, 'after if'
                      FROM demo_scope_items AS s WHERE s.id = item.id;
                END LOOP;

                -- Another nested declaration is visible only in this final block.
                DECLARE
                    final_bonus numeric DEFAULT 3;
                BEGIN
                    INSERT INTO demo_scope_log (id, amount, stage)
                    SELECT s.id, s.amount + base_amount + final_bonus, 'final block'
                      FROM demo_scope_items AS s;
                END;

                RAISE NOTICE 'demo complete; temporary tables disappear at commit';
            END;
            $yyyy$;
            """;
        SQLStandardParser parser = makeParser(sql);
        // For local lookahead diagnostics, uncomment setProfile and the assertion block below,
        // then run this test alone. Stock ANTLR profiling replaces the LSM prediction policy
        // and is too slow for CI. getParseInfo() is only available with profiling enabled.
        // parser.setProfile(true);
        var tree = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_routineDefinition).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralIf).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralLoop).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralBlock).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralDeclaration).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_createTableStatement).size());
        Assertions.assertEquals(6, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_insertStatement).size());
        // The procedural decisions used to look through nearly the entire 533-token input.
        /*
        long maximumLookahead = java.util.Arrays.stream(parser.getParseInfo().getDecisionInfo())
            .filter(info -> {
                int rule = parser.getATN().decisionToState.get(info.decision).ruleIndex;
                return rule == SQLStandardParser.RULE_proceduralStatements ||
                    rule == SQLStandardParser.RULE_proceduralStatement || rule == SQLStandardParser.RULE_proceduralCondition;
            })
            .mapToLong(info -> info.LL_MaxLook).max().orElse(0);
        Assertions.assertTrue(maximumLookahead < 64, () -> "Procedural lookahead: " + maximumLookahead);
        */
    }

    @Test
    void recognizesInsertSourcesWithOrWithoutTargetColumns() {
        for (String columns : List.of("", " (a)")) {
            for (String source : List.of("VALUES (1)", "SELECT 1", "DEFAULT VALUES", "(SELECT 1)",
                "WITH c AS (SELECT 1 AS x) SELECT x FROM c")) {
                String sql = "INSERT INTO t" + columns + " " + source;
                var tree = parseCompleteSelect(sql);
                var insert = (SQLStandardParser.InsertStatementContext) Trees.findAllRuleNodes(
                    tree, SQLStandardParser.RULE_insertStatement).iterator().next();
                var columnsAndSource = insert.insertColumnsAndSource();
                Assertions.assertNotNull(columnsAndSource, sql);
                Assertions.assertEquals(!columns.isEmpty(), columnsAndSource.insertColumnList() != null, sql);
                if (source.equals("DEFAULT VALUES")) {
                    Assertions.assertNotNull(columnsAndSource.DEFAULT(), sql);
                } else {
                    Assertions.assertNotNull(columnsAndSource.directSubqueryExpression(), sql);
                }
            }
        }
    }

    @Test
    void recognizesInsertConflictTargetsAndSeparatesQueryClauses() {
        var tree = parseCompleteSelect("""
            INSERT INTO stock AS existing (sku, qty) OVERRIDING SYSTEM VALUE
            SELECT s.sku, s.qty FROM staging s JOIN warehouse w ON s.id = w.id
            ON CONFLICT ((lower(sku)) COLLATE en_US text_ops) WHERE sku IS NOT NULL
            DO UPDATE SET qty = excluded.qty WHERE existing.qty > 0
            RETURNING existing.sku
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_insertTargetAlias, "ASexisting");
        assertRuleTexts(tree, SQLStandardParser.RULE_insertOverrideClause, "OVERRIDINGSYSTEMVALUE");
        assertRuleTexts(tree, SQLStandardParser.RULE_joinCondition, "ONs.id=w.id");
        assertRuleTexts(tree, SQLStandardParser.RULE_insertConflictIndexElement, "(lower(sku))COLLATEen_UStext_ops");
        assertRuleTexts(tree, SQLStandardParser.RULE_insertConflictTarget, "((lower(sku))COLLATEen_UStext_ops)WHEREskuISNOTNULL");
        assertRuleTexts(tree, SQLStandardParser.RULE_whereClause, "WHEREskuISNOTNULL", "WHEREexisting.qty>0");
        assertRuleTexts(tree, SQLStandardParser.RULE_dmlReturningClause, "RETURNINGexisting.sku");

        assertRuleTexts(parseCompleteSelect("INSERT stock VALUES (1) ON CONFLICT ON CONSTRAINT pk_stock DO NOTHING"),
            SQLStandardParser.RULE_insertConflictTarget, "ONCONSTRAINTpk_stock");
        assertRuleTexts(parseCompleteSelect("SELECT * FROM t JOIN u ON conflict(u.id) WHERE u.id > 0"),
            SQLStandardParser.RULE_joinCondition, "ONconflict(u.id)");
    }

    @Test
    void recognizesInsertVendorSourcesModifiersAndHeads() {
        var mysql = parseCompleteSelect("""
            INSERT LOW_PRIORITY IGNORE INTO stock (id) VALUE (1) AS incoming (new_id)
            ON DUPLICATE KEY UPDATE id = incoming.new_id
            """);
        assertRuleTexts(mysql, SQLStandardParser.RULE_insertPriority, "LOW_PRIORITY");
        assertRuleTexts(mysql, SQLStandardParser.RULE_insertSingularValues, "VALUE(1)");
        assertRuleTexts(mysql, SQLStandardParser.RULE_insertRowAlias, "ASincoming(new_id)");
        assertRuleTexts(mysql, SQLStandardParser.RULE_insertConflictClause, "ONDUPLICATEKEYUPDATEid=incoming.new_id");
        assertRuleTexts(parseCompleteSelect("INSERT INTO stock SET id = 1 AS incoming ON DUPLICATE KEY UPDATE id = 2"),
            SQLStandardParser.RULE_insertSetSource, "SETid=1");
        assertRuleTexts(parseCompleteSelect("INSERT INTO stock VALUES (1) AS incoming ON DUPLICATE KEY UPDATE id = 2"),
            SQLStandardParser.RULE_insertRowAlias, "ASincoming");

        var partition = parseCompleteSelect("INSERT OVERWRITE TABLE stock PARTITION (dt = 'today', region) SELECT 1");
        assertRuleTexts(partition, SQLStandardParser.RULE_insertDestination, "OVERWRITETABLE");
        assertRuleTexts(partition, SQLStandardParser.RULE_insertPartitionItem, "dt='today'", "region");
        assertRuleTexts(parseCompleteSelect("INSERT INTO TABLE stock PARTITION (region) SELECT 1"),
            SQLStandardParser.RULE_insertDestination, "INTOTABLE");
        for (String head : List.of("UPSERT", "REPLACE", "INSERT OR REPLACE")) {
            String sql = head + " INTO stock VALUES (1)";
            assertRuleTexts(parseCompleteSelect(sql), SQLStandardParser.RULE_insertStatement, sql.replace(" ", ""));
        }
        assertRuleTexts(parseCompleteSelect("SELECT upsert FROM stock"), SQLStandardParser.RULE_insertStatement);
    }

    @Test
    void recognizesOracleMultiInsertTargetsAndBranches() {
        var all = parseCompleteSelect("""
            INSERT ALL
              INTO usage_summary (total) VALUES (total)
              INTO usage_log VALUES (region, total)
            SELECT region, total FROM pending_usage
            """);
        assertRuleTexts(all, SQLStandardParser.RULE_oracleInsertInto,
            "INTOusage_summary(total)VALUES(total)", "INTOusage_logVALUES(region,total)");
        assertRuleTexts(all, SQLStandardParser.RULE_directSubqueryExpression, "SELECTregion,totalFROMpending_usage");

        var first = parseCompleteSelect("""
            INSERT FIRST
              WHEN total > 100 THEN INTO usage_alert VALUES (total) INTO usage_log VALUES (region, total)
              WHEN total > 0 THEN INTO usage_summary (total)
              ELSE INTO usage_archive VALUES (region, total)
            SELECT region, total FROM pending_usage
            """);
        assertRuleTexts(first, SQLStandardParser.RULE_oracleInsertWhen,
            "WHENtotal>100THENINTOusage_alertVALUES(total)INTOusage_logVALUES(region,total)",
            "WHENtotal>0THENINTOusage_summary(total)");
        assertRuleTexts(first, SQLStandardParser.RULE_oracleInsertElse, "ELSEINTOusage_archiveVALUES(region,total)");
        assertRuleTexts(first, SQLStandardParser.RULE_directSubqueryExpression, "SELECTregion,totalFROMpending_usage");
    }

    @Test
    void recognizesBulkInsertWithoutStealingTablesNamedBulk() {
        String sql = "INSERT BULK staging.shipment_load (sequence_no bigint, bin_label varchar(24) COLLATE Latin1_General_CI_AS) "
            + "WITH (KEEP_NULLS, ORDER (sequence_no DESC, bin_label ASC), ROWS_PER_BATCH = 64)";
        SQLStandardParser parser = makeParser(sql, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), tree.toStringTree(parser));
        assertRuleTexts(tree, SQLStandardParser.RULE_insertBulkColumn, "sequence_nobigint", "bin_labelvarchar(24)COLLATELatin1_General_CI_AS");
        assertRuleTexts(tree, SQLStandardParser.RULE_insertBulkOption, "KEEP_NULLS", "ORDER(sequence_noDESC,bin_labelASC)", "ROWS_PER_BATCH=64");
        assertRuleTexts(parseCompleteSelect(sql), SQLStandardParser.RULE_insertBulk,
            "BULKstaging.shipment_load(sequence_nobigint,bin_labelvarchar(24)COLLATELatin1_General_CI_AS)"
                + "WITH(KEEP_NULLS,ORDER(sequence_noDESC,bin_labelASC),ROWS_PER_BATCH=64)");
        assertRuleTexts(parseCompleteSelect("INSERT bulk VALUES (1)"), SQLStandardParser.RULE_insertBulk);
        assertRuleTexts(parseCompleteSelect("INSERT INTO bulk VALUES (1)"), SQLStandardParser.RULE_insertBulk);
    }

    @Test
    void distinguishesSetResultTailFromParenthesizedOperandTails() {
        var tree = parseCompleteSelect(
            "(SELECT x FROM a ORDER BY x LIMIT 2) UNION (SELECT x FROM b LIMIT 3) ORDER BY x DESC LIMIT 4");
        var query = (SQLStandardParser.QueryExpressionContext) Trees.findAllRuleNodes(
            tree, SQLStandardParser.RULE_queryExpression).iterator().next();
        Assertions.assertEquals("ORDERBYxDESCLIMIT4", query.queryResultTail().getText());
        assertRuleTexts(query.nonJoinQueryTerm(), SQLStandardParser.RULE_queryResultTail, "ORDERBYxLIMIT2");
        assertRuleTexts(query.unionTerm(0), SQLStandardParser.RULE_queryResultTail, "LIMIT3");

        for (String body : List.of(
            "SELECT x FROM a UNION SELECT x FROM b",
            "(SELECT x FROM a UNION SELECT x FROM b)",
            "SELECT x FROM a INTERSECT SELECT x FROM b",
            "VALUES (1)", "TABLE t"
        )) {
            var result = parseCompleteSelect(body + " ORDER BY 1 LIMIT 4");
            var outer = (SQLStandardParser.QueryExpressionContext) Trees.findAllRuleNodes(
                result, SQLStandardParser.RULE_queryExpression).iterator().next();
            Assertions.assertEquals("ORDERBY1LIMIT4", outer.queryResultTail().getText(), body);
            assertRuleTexts(outer, SQLStandardParser.RULE_queryResultTail, "ORDERBY1LIMIT4");
        }
    }

    @Test
    void recognizesCteExtensionsWithoutConsumingTheFollowingQuery() {
        var recursive = parseCompleteSelect("""
            WITH RECURSIVE tree (id) AS NOT MATERIALIZED (SELECT 1)
              SEARCH DEPTH FIRST BY id SET seq CYCLE id SET seen TO TRUE DEFAULT FALSE USING path,
              data AS MATERIALIZED (SELECT id FROM tree)
            SELECT id FROM data
            """);
        assertRuleTexts(recursive, SQLStandardParser.RULE_cteMaterialization, "NOTMATERIALIZED", "MATERIALIZED");
        assertRuleTexts(recursive, SQLStandardParser.RULE_cteSearchClause, "SEARCHDEPTHFIRSTBYidSETseq");
        assertRuleTexts(recursive, SQLStandardParser.RULE_cteCycleClause, "CYCLEidSETseenTOTRUEDEFAULTFALSEUSINGpath");
        assertRuleTexts(recursive, SQLStandardParser.RULE_querySpecification, "SELECT1", "SELECTidFROMtree", "SELECTidFROMdata");

        for (String dml : List.of(
            "INSERT INTO t VALUES (1) RETURNING id",
            "UPDATE t SET id = 1 RETURNING id",
            "DELETE FROM t RETURNING id"
        )) {
            var writable = parseCompleteSelect("WITH changed AS (" + dml + ") SELECT id FROM changed");
            assertRuleTexts(writable, SQLStandardParser.RULE_cteDmlSubquery, "(" + dml.replace(" ", "") + ")");
            assertRuleTexts(writable, SQLStandardParser.RULE_querySpecification, "SELECTidFROMchanged");
        }

        var function = parseCompleteSelect("WITH FUNCTION inc(x INT) RETURNS INT RETURN x + 1 SELECT inc(2)");
        assertRuleTexts(function, SQLStandardParser.RULE_cteFunctionDeclaration, "FUNCTIONinc(xINT)RETURNSINTRETURNx+1");
        assertRuleTexts(function, SQLStandardParser.RULE_querySpecification, "SELECTinc(2)");
    }

    @Test
    void recognizesMergeBranchesAndActionLocalFilters() {
        var tree = parseCompleteSelect("""
            WITH input AS (SELECT sku, qty FROM pending_stock)
            MERGE INTO stock AS t USING input AS s ON t.sku = s.sku
            WHEN MATCHED AND s.qty > 0 THEN UPDATE SET qty = s.qty WHERE t.active = TRUE DELETE WHERE s.qty = 1
            WHEN NOT MATCHED BY TARGET THEN INSERT (sku, qty) VALUES (s.sku, s.qty) WHERE s.qty > 0
            WHEN NOT MATCHED BY SOURCE AND t.active = FALSE THEN DELETE
            RETURNING t.sku
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeTarget, "stockASt");
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeUsing, "USINGinputASs");
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeOn, "ONt.sku=s.sku");
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeBranchPredicate, "ANDs.qty>0", "ANDt.active=FALSE");
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeMatchSide, "BYTARGET", "BYSOURCE");
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeActionWhere, "WHEREt.active=TRUE", "WHEREs.qty=1", "WHEREs.qty>0");
        assertRuleTexts(tree, SQLStandardParser.RULE_mergeDeleteWhere, "DELETEWHEREs.qty=1");
        assertRuleTexts(tree, SQLStandardParser.RULE_dmlReturningClause, "RETURNINGt.sku");
    }

    @Test
    void recognizesDmlReturningWithoutConsumingItInTheSourceOrCondition() {
        var insert = parseCompleteSelect(
            "INSERT INTO stock SELECT id FROM deliveries RETURNING WITH (OLD AS before_row, NEW AS after_row) after_row.*");
        assertRuleTexts(insert, SQLStandardParser.RULE_dmlReturningClause, "RETURNINGWITH(OLDASbefore_row,NEWASafter_row)after_row.*");
        assertRuleTexts(insert, SQLStandardParser.RULE_queryExpression, "SELECTidFROMdeliveries");
        var grouped = parseCompleteSelect("INSERT INTO stock SELECT id FROM deliveries RETURNING (id)");
        assertRuleTexts(grouped, SQLStandardParser.RULE_dmlReturningClause, "RETURNING(id)");
        assertRuleTexts(grouped, SQLStandardParser.RULE_tableReferenceHints);
        var update = parseCompleteSelect("UPDATE stock SET qty = 1 WHERE id = 5 RETURN qty INTO :saved");
        assertRuleTexts(update, SQLStandardParser.RULE_whereClause, "WHEREid=5");
        assertRuleTexts(update, SQLStandardParser.RULE_dmlReturningClause, "RETURNqtyINTO:saved");
        var delete = parseCompleteSelect("DELETE FROM stock WHERE id = 7 RETURNING id");
        assertRuleTexts(delete, SQLStandardParser.RULE_dmlReturningClause, "RETURNINGid");
        assertRuleTexts(parseCompleteSelect("SELECT output, matched, merge FROM t"), SQLStandardParser.RULE_dmlOutputClause);
    }

    @Test
    void recognizesSqlServerOutputAtEachDmlPosition() {
        var insert = parseCompleteSelect("INSERT INTO stock (qty) OUTPUT inserted.qty INTO @log (qty) VALUES (1)");
        assertRuleTexts(insert, SQLStandardParser.RULE_dmlOutputClause, "OUTPUTinserted.qtyINTO@log(qty)");
        var update = parseCompleteSelect("UPDATE stock SET qty = s.qty OUTPUT inserted.qty, deleted.qty FROM source_stock s WHERE stock.id = s.id");
        assertRuleTexts(update, SQLStandardParser.RULE_dmlOutputClause, "OUTPUTinserted.qty,deleted.qty");
        assertRuleTexts(update, SQLStandardParser.RULE_fromClause, "FROMsource_stocks");
        var delete = parseCompleteSelect("DELETE t OUTPUT deleted.id FROM stock t WHERE t.qty = 0");
        assertRuleTexts(delete, SQLStandardParser.RULE_dmlOutputClause, "OUTPUTdeleted.id");
        assertRuleTexts(delete, SQLStandardParser.RULE_fromClause, "FROMstockt");
        var merge = parseCompleteSelect(
            "MERGE INTO stock t USING source_stock s ON t.id = s.id WHEN MATCHED THEN DELETE OUTPUT $action, deleted.id");
        assertRuleTexts(merge, SQLStandardParser.RULE_dmlOutputClause, "OUTPUT$action,deleted.id");
    }

    @Test
    void recognizesDeleteUsingWithSeparateTargetAndRelations() {
        var tree = parseCompleteSelect("DELETE FROM stock s USING warehouses w, regions r WHERE s.warehouse_id = w.id AND w.region_id = r.id");
        assertRuleTexts(tree, SQLStandardParser.RULE_deleteTarget, "stocks");
        assertRuleTexts(tree, SQLStandardParser.RULE_deleteUsingClause, "USINGwarehousesw,regionsr");
        assertRuleTexts(tree, SQLStandardParser.RULE_whereClause, "WHEREs.warehouse_id=w.idANDw.region_id=r.id");
    }

    @Test
    void recognizesJoinedAndMultiTargetDeleteSources() {
        var from = parseCompleteSelect("DELETE a.*, p FROM allocations a LEFT JOIN pending p ON a.id = p.id WHERE p.ready = 1");
        assertRuleTexts(from, SQLStandardParser.RULE_deleteNamedTargets, "a.*,p");
        assertRuleTexts(from, SQLStandardParser.RULE_fromClause, "FROMallocationsaLEFTJOINpendingpONa.id=p.id");
        assertRuleTexts(from, SQLStandardParser.RULE_whereClause, "WHEREp.ready=1");

        var using = parseCompleteSelect("DELETE FROM a, p USING allocations a JOIN pending p ON a.id = p.id WHERE a.id = 1");
        assertRuleTexts(using, SQLStandardParser.RULE_deleteNamedTargets, "a,p");
        assertRuleTexts(using, SQLStandardParser.RULE_deleteUsingClause, "USINGallocationsaJOINpendingpONa.id=p.id");

        var joined = parseCompleteSelect("DELETE FROM allocations a JOIN pending p ON a.id = p.id WHERE a.id = 1");
        assertRuleTexts(joined, SQLStandardParser.RULE_joinedTable, "allocationsaJOINpendingpONa.id=p.id");
        assertRuleTexts(parseCompleteSelect("DELETE warehouse.allocations WHERE id = 1"),
            SQLStandardParser.RULE_deleteTarget, "warehouse.allocations");
    }

    @Test
    void recognizesDeleteModifiersAndRowLimitsAndDmlPortions() {
        var limited = parseCompleteSelect("DELETE LOW_PRIORITY QUICK IGNORE FROM allocations WHERE state = 'ready' ORDER BY id DESC LIMIT 3");
        assertRuleTexts(limited, SQLStandardParser.RULE_deletePriority, "LOW_PRIORITY");
        assertRuleTexts(limited, SQLStandardParser.RULE_deleteQuick, "QUICK");
        assertRuleTexts(limited, SQLStandardParser.RULE_whereClause, "WHEREstate='ready'");
        assertRuleTexts(limited, SQLStandardParser.RULE_orderByClause, "ORDERBYidDESC");
        assertRuleTexts(limited, SQLStandardParser.RULE_limitClause, "LIMIT3");

        var update = parseCompleteSelect("UPDATE allocations a FOR PORTION OF app_time FROM DATE '2028-04-01' TO DATE '2028-05-01' SET state = 1");
        assertRuleTexts(update, SQLStandardParser.RULE_forPortionClause, "FORPORTIONOFapp_timeFROMDATE'2028-04-01'TODATE'2028-05-01'");
        assertRuleTexts(update, SQLStandardParser.RULE_setClauseList, "state=1");
        assertRuleTexts(update, SQLStandardParser.RULE_fromClause);
        var multiUpdate = parseCompleteSelect("UPDATE allocations a, pending p SET a.id = p.id, p.ready = 1 WHERE a.id = 1");
        assertRuleTexts(multiUpdate, SQLStandardParser.RULE_updateTargetTerm, "pendingp");
        assertRuleTexts(multiUpdate, SQLStandardParser.RULE_setClauseList, "a.id=p.id,p.ready=1");

        var delete = parseCompleteSelect("DELETE FROM allocations FOR PORTION OF app_time FROM (2 + 3) TO COALESCE(7, 9) WHERE id = 1 RETURNING id");
        assertRuleTexts(delete, SQLStandardParser.RULE_forPortionClause, "FORPORTIONOFapp_timeFROM(2+3)TOCOALESCE(7,9)");
        assertRuleTexts(delete, SQLStandardParser.RULE_whereClause, "WHEREid=1");
        assertRuleTexts(delete, SQLStandardParser.RULE_dmlReturningClause, "RETURNINGid");
    }

    @Test
    void ownsUpdateFromOnEitherSideOfSetRegardlessOfDialect() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        String early = "UPDATE stock FROM pending p SET id = p.new_id WHERE p.new_id > 0";
        var tree = parseWithSameStructure(early, makeParser(early, tsql));
        assertRuleTexts(tree, SQLStandardParser.RULE_updateFromBeforeSet, "FROMpendingp");
        assertRuleTexts(tree, SQLStandardParser.RULE_setClauseList, "id=p.new_id");
        assertRuleTexts(tree, SQLStandardParser.RULE_whereClause, "WHEREp.new_id>0");
        String late = "UPDATE stock SET id = 1 FROM pending";
        assertRuleTexts(parseWithSameStructure(late, makeParser(late, tsql)), SQLStandardParser.RULE_fromClause, "FROMpending");
        var editing = parseCompleteSelect("UPDATE stock FROM first_source SET id = 1 FROM second_source");
        assertRuleTexts(editing, SQLStandardParser.RULE_updateFromBeforeSet, "FROMfirst_source");
        assertRuleTexts(editing, SQLStandardParser.RULE_fromClause, "FROMfirst_source", "FROMsecond_source");
    }

    @Test
    void recognizesMySqlUpdateModifiersAndIndexHintsWithoutStealingIdentifiers() {
        var update = parseCompleteSelect("UPDATE LOW_PRIORITY IGNORE allocations FORCE INDEX (alloc_site) SET state = 'ready'");
        assertRuleTexts(update, SQLStandardParser.RULE_updatePriority, "LOW_PRIORITY");
        assertRuleTexts(update, SQLStandardParser.RULE_updateIgnore, "IGNORE");
        assertRuleTexts(update, SQLStandardParser.RULE_mysqlIndexHint, "FORCEINDEX(alloc_site)");
        for (String name : List.of("ignore", "low_priority", "ignore.stock", "app.low_priority")) {
            var ordinary = parseCompleteSelect("UPDATE " + name + " SET id = 1");
            assertRuleTexts(ordinary, SQLStandardParser.RULE_updatePriority);
            assertRuleTexts(ordinary, SQLStandardParser.RULE_updateIgnore);
            assertRuleTexts(ordinary, SQLStandardParser.RULE_tableName, name);
        }
        var hints = parseCompleteSelect("SELECT * FROM allocations USE INDEX (PRIMARY, alloc_site) IGNORE KEY (other_ix)");
        assertRuleTexts(hints, SQLStandardParser.RULE_mysqlIndexHint, "USEINDEX(PRIMARY,alloc_site)", "IGNOREKEY(other_ix)");
        assertRuleTexts(hints, SQLStandardParser.RULE_mysqlIndexHintName, "PRIMARY", "alloc_site", "other_ix");
        assertRuleTexts(parseCompleteSelect("SELECT * FROM allocations use"), SQLStandardParser.RULE_correlationSpecification, "use");
    }

    @Test
    void recognizesOffsetAndExtendedFetchOnQueryResults() {
        for (String tail : List.of(
            "OFFSET 2", "OFFSET 2 ROWS FETCH NEXT 2 + 3 ROWS ONLY", "OFFSET 2 LIMIT 3",
            "FETCH FIRST 10 PERCENT ROWS WITH TIES", "LIMIT 3 OFFSET 2", "FETCH NEXT (SELECT 2) ROWS ONLY"
        )) {
            var tree = parseCompleteSelect("SELECT x FROM t ORDER BY x " + tail);
            assertRuleTexts(tree, SQLStandardParser.RULE_queryRowLimiting, tail.replace(" ", ""));
        }
    }

    @Test
    void recognizesExplicitDistinctOnSetOperatorsWithoutChangingPrecedence() {
        var tree = parseCompleteSelect("SELECT 1 UNION DISTINCT SELECT 2 INTERSECT DISTINCT SELECT 3 EXCEPT DISTINCT SELECT 4");
        assertRuleTexts(tree, SQLStandardParser.RULE_unionTerm, "UNIONDISTINCTSELECT2INTERSECTDISTINCTSELECT3");
        assertRuleTexts(tree, SQLStandardParser.RULE_intersectTerm, "INTERSECTDISTINCTSELECT3");
        assertRuleTexts(tree, SQLStandardParser.RULE_exceptTerm, "EXCEPTDISTINCTSELECT4");
    }

    @Test
    void recognizesMinusAndSetAlignmentModifiers() {
        var tree = parseCompleteSelect("""
            SELECT a FROM t MINUS ALL (SELECT b FROM u INTERSECT SELECT c FROM v)
            UNION DISTINCT BY NAME MATCHING (a) SELECT d AS a FROM w
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_exceptTerm, "MINUSALL(SELECTbFROMuINTERSECTSELECTcFROMv)");
        assertRuleTexts(tree, SQLStandardParser.RULE_intersectTerm, "INTERSECTSELECTcFROMv");
        assertRuleTexts(tree, SQLStandardParser.RULE_correspondingSpec, "BYNAMEMATCHING(a)");
        assertRuleTexts(parseCompleteSelect("SELECT a FROM t EXCEPT STRICT CORRESPONDING BY (a) SELECT a FROM u"),
            SQLStandardParser.RULE_correspondingSpec, "STRICTCORRESPONDINGBY(a)");
        assertRuleTexts(parseCompleteSelect("SELECT a FROM t UNION ALL BY NAME SELECT a FROM u"),
            SQLStandardParser.RULE_correspondingSpec, "BYNAME");
        var aliases = parseCompleteSelect("SELECT minus.a AS minus FROM t minus");
        assertRuleTexts(aliases, SQLStandardParser.RULE_correlationSpecification, "minus");
        assertRuleTexts(aliases, SQLStandardParser.RULE_asClause, "ASminus");
        assertRuleTexts(aliases, SQLStandardParser.RULE_exceptTerm);
        assertRuleTexts(parseCompleteSelect("SELECT minus.a FROM t minus WITH (NOLOCK)"),
            SQLStandardParser.RULE_correlationSpecification, "minus");
    }

    @Test
    void distinguishesProjectionWildcardModifiersFromSetExcept() {
        var projection = parseCompleteSelect("SELECT t.* EXCLUDE (b) REPLACE (b + 1 AS a), u.* FROM t CROSS JOIN u");
        assertRuleTexts(projection, SQLStandardParser.RULE_qualifiedSelectStar, "t.*");
        assertRuleTexts(projection, SQLStandardParser.RULE_selectStarExclusion, "EXCLUDE(b)");
        assertRuleTexts(projection, SQLStandardParser.RULE_selectStarReplacement, "b+1ASa");
        assertRuleTexts(projection, SQLStandardParser.RULE_exceptTerm);

        var both = parseCompleteSelect("SELECT * EXCEPT (\"drop_me\") FROM t EXCEPT ((SELECT 1))");
        assertRuleTexts(both, SQLStandardParser.RULE_selectStarExclusion, "EXCEPT(\"drop_me\")");
        assertRuleTexts(both, SQLStandardParser.RULE_exceptTerm, "EXCEPT((SELECT1))");
        var set = parseCompleteSelect("SELECT * EXCEPT ((SELECT 1))");
        assertRuleTexts(set, SQLStandardParser.RULE_selectStarExclusion);
        assertRuleTexts(set, SQLStandardParser.RULE_exceptTerm, "EXCEPT((SELECT1))");
    }

    @Test
    void recognizesQualifiedWildcardExclusions() {
        var exclude = parseCompleteSelect("SELECT r.* EXCLUDE (r.station_id, recorded_at) FROM survey.readings r");
        assertRuleTexts(exclude, SQLStandardParser.RULE_qualifiedSelectStar, "r.*");
        assertRuleTexts(exclude, SQLStandardParser.RULE_selectStarQualifiedExclusion, "r.station_id");
        var exclusions = Trees.findAllRuleNodes(exclude, SQLStandardParser.RULE_selectStarExclusion);
        Assertions.assertEquals(1, exclusions.size());
        var exclusion = Assertions.assertInstanceOf(SQLStandardParser.SelectStarExclusionContext.class,
            exclusions.iterator().next());
        Assertions.assertEquals(List.of("recorded_at"), exclusion.identifier().stream().map(ParseTree::getText).toList());

        var except = parseCompleteSelect("SELECT * EXCEPT (survey.readings.\"Quality\") FROM survey.readings");
        assertRuleTexts(except, SQLStandardParser.RULE_selectStarQualifiedExclusion, "survey.readings.\"Quality\"");
        assertRuleTexts(except, SQLStandardParser.RULE_exceptTerm);

        var set = parseCompleteSelect("SELECT * EXCEPT (SELECT * FROM archive)");
        assertRuleTexts(set, SQLStandardParser.RULE_selectStarExclusion);
        assertRuleTexts(set, SQLStandardParser.RULE_exceptTerm, "EXCEPT(SELECT*FROMarchive)");

        var invalid = makeParser("EXCEPT (r.station_id + 1)");
        invalid.selectStarExclusion();
        Assertions.assertTrue(invalid.getNumberOfSyntaxErrors() > 0);
    }

    @Test
    void recognizesSelectTopOnEitherSideOfTheQuantifierAndExplicitValueShape() {
        var topFirst = parseCompleteSelect("SELECT TOP (5) DISTINCT id FROM stock");
        assertRuleTexts(topFirst, SQLStandardParser.RULE_topExpression, "TOP(5)");
        assertRuleTexts(topFirst, SQLStandardParser.RULE_setQuantifier, "DISTINCT");
        assertRuleTexts(topFirst, SQLStandardParser.RULE_selectList, "id");
        var topLast = parseCompleteSelect("SELECT DISTINCT TOP (5) PERCENT WITH TIES id FROM stock");
        assertRuleTexts(topLast, SQLStandardParser.RULE_topExpression, "TOP(5)PERCENTWITHTIES");
        assertRuleTexts(topLast, SQLStandardParser.RULE_selectList, "id");
        var struct = parseCompleteSelect("SELECT AS STRUCT id, label FROM stock");
        assertRuleTexts(struct, SQLStandardParser.RULE_selectValueShape, "ASSTRUCT");
        assertRuleTexts(struct, SQLStandardParser.RULE_selectList, "id,label");
        assertRuleTexts(parseCompleteSelect("SELECT AS VALUE label AS ignored FROM stock"),
            SQLStandardParser.RULE_selectValueShape, "ASVALUE");
    }

    @Test
    void recognizesSavepointAndTableLockStatements() {
        assertRuleTexts(parseCompleteSelect("SAVEPOINT before_edit"), SQLStandardParser.RULE_savepointStatement, "SAVEPOINTbefore_edit");
        assertRuleTexts(parseCompleteSelect("RELEASE SAVEPOINT before_edit"),
            SQLStandardParser.RULE_releaseSavepointStatement, "RELEASESAVEPOINTbefore_edit");
        assertRuleTexts(parseCompleteSelect("ROLLBACK WORK TO SAVEPOINT before_edit"),
            SQLStandardParser.RULE_rollbackToSavepoint, "TOSAVEPOINTbefore_edit");
        assertRuleTexts(parseCompleteSelect("ROLLBACK TO before_edit"), SQLStandardParser.RULE_rollbackToSavepoint, "TObefore_edit");
        assertRuleTexts(parseCompleteSelect("ROLLBACK FORCE '12.3.4'"), SQLStandardParser.RULE_rollbackForce, "FORCE'12.3.4'");
        var lock = parseCompleteSelect("LOCK TABLE inventory.items, inventory.stock IN SHARE ROW EXCLUSIVE MODE WAIT 3");
        assertRuleTexts(lock, SQLStandardParser.RULE_tableName, "inventory.items", "inventory.stock");
        assertRuleTexts(lock, SQLStandardParser.RULE_tableLockMode, "SHAREROWEXCLUSIVE");
        assertRuleTexts(lock, SQLStandardParser.RULE_tableLockWait, "WAIT3");
        assertRuleTexts(parseCompleteSelect("LOCK TABLE inventory.items IN ROW SHARE MODE NOWAIT"),
            SQLStandardParser.RULE_tableLockWait, "NOWAIT");
    }

    @Test
    void recognizesResetAndUseStatementsWithoutReservingTheirNames() {
        for (String setting : List.of("ALL", "TIME ZONE", "application_name")) {
            assertRuleTexts(parseCompleteSelect("RESET " + setting), SQLStandardParser.RULE_resetStatement,
                "RESET" + setting.replace(" ", ""));
        }
        assertRuleTexts(parseCompleteSelect("USE warehouse"), SQLStandardParser.RULE_useStatement, "USEwarehouse");
        assertRuleTexts(parseCompleteSelect("USE SCHEMA inventory.public"), SQLStandardParser.RULE_useStatement, "USESCHEMAinventory.public");
        assertRuleTexts(parseCompleteSelect("SELECT reset, use, lock, savepoint, release FROM events"),
            SQLStandardParser.RULE_selectList, "reset,use,lock,savepoint,release");
    }

    @Test
    void recognizesScopedServerSettingsWithoutTreatingThemAsClientVariables() {
        var scoped = parseCompleteSelect("SET LOCAL search_path TO inventory, public");
        assertRuleTexts(scoped, SQLStandardParser.RULE_setSessionScope, "LOCAL");
        assertRuleTexts(scoped, SQLStandardParser.RULE_setScopedSettingTarget, "search_path");
        assertRuleTexts(scoped, SQLStandardParser.RULE_setScopedSettingValue, "inventory", "public");
        assertRuleTexts(scoped, SQLStandardParser.RULE_variableStatement);
        assertRuleTexts(parseCompleteSelect("SET SESSION app.policy off"), SQLStandardParser.RULE_setScopedSettingTarget, "app.policy");
        assertRuleTexts(parseCompleteSelect("SET LOCAL TIME ZONE 'UTC'"),
            SQLStandardParser.RULE_setScopedTimeZoneStatement, "SETLOCALTIMEZONE'UTC'");
        assertRuleTexts(parseCompleteSelect("SET SESSION AUTHORIZATION reader"),
            SQLStandardParser.RULE_setSessionAuthorizationIdentifierStatement, "SETSESSIONAUTHORIZATIONreader");
        assertRuleTexts(parseCompleteSelect("SET LOCAL = 1"), SQLStandardParser.RULE_variableAssignmentStatement, "SETLOCAL=1");
    }

    @Test
    void recognizesTsqlSetTogglesAndIdentityInsert() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        var toggles = parseCompleteSelect(makeParser("SET NOCOUNT, ANSI_NULLS OFF", tsql));
        assertRuleTexts(toggles, SQLStandardParser.RULE_setTsqlToggleOption, "NOCOUNT", "ANSI_NULLS");
        assertRuleTexts(toggles, SQLStandardParser.RULE_setTsqlToggleMode, "OFF");
        assertRuleTexts(toggles, SQLStandardParser.RULE_variableStatement);
        assertRuleTexts(parseCompleteSelect(makeParser("SET IDENTITY_INSERT archive..stock ON", tsql)),
            SQLStandardParser.RULE_setIdentityInsertTarget, "archive..stock");
        assertRuleTexts(parseCompleteSelect(makeParser("SET IDENTITY_INSERT #stage OFF", tsql)),
            SQLStandardParser.RULE_setIdentityInsertTarget, "#stage");
        assertRuleTexts(parseCompleteSelect(makeParser("SET NOCOUNT = 1", tsql)),
            SQLStandardParser.RULE_variableAssignmentStatement, "SETNOCOUNT=1");
        assertRuleTexts(makeParser("SET NOCOUNT ON").sqlQuery(), SQLStandardParser.RULE_setTsqlToggleStatement);
    }

    @Test
    void recognizesCreateTableLikeWithCopyOptions() {
        assertRuleTexts(parseCompleteSelect("CREATE TABLE new_stock LIKE inventory.old_stock"),
            SQLStandardParser.RULE_createTableLikeClause, "LIKEinventory.old_stock");
        assertRuleTexts(parseCompleteSelect("CREATE TABLE new_stock LIKE (inventory.old_stock)"),
            SQLStandardParser.RULE_createTableLikeClause, "LIKE(inventory.old_stock)");
        var definition = parseCompleteSelect("""
            CREATE UNLOGGED TABLE new_stock (
              LIKE inventory.old_stock (id, label) INCLUDING ALL EXCLUDING INDEXES INCLUDING CONSTRAINTS,
              extra INTEGER
            )
            """);
        assertRuleTexts(definition, SQLStandardParser.RULE_createTableUnlogged, "UNLOGGED");
        assertRuleTexts(definition, SQLStandardParser.RULE_createTableLikeColumns, "(id,label)");
        assertRuleTexts(definition, SQLStandardParser.RULE_createTableLikeOption, "INCLUDINGALL", "EXCLUDINGINDEXES", "INCLUDINGCONSTRAINTS");
        assertRuleTexts(definition, SQLStandardParser.RULE_columnDefinition, "extraINTEGER");
    }

    @Test
    void recognizesRangeTypeOptionNamesBeforeAndAfterTheSubtype() {
        var type = parseCompleteSelect("""
            CREATE TYPE stock_range AS RANGE (
                subtype_opclass = inventory.stock_ops,
                collation = inventory.stock_collation,
                subtype = integer,
                canonical = inventory.stock_canonical,
                subtype_diff = inventory.stock_diff,
                multirange_type_name = stock_multirange
            )
            """);
        assertRuleTexts(type, SQLStandardParser.RULE_rangeTypeNamedOptionName,
            "subtype_opclass", "collation", "canonical", "subtype_diff", "multirange_type_name");
        assertRuleTexts(type, SQLStandardParser.RULE_rangeTypeSubtypeOption, "subtype=integer");
    }

    @Test
    void distinguishesFixedDdlPrefixesFromGenericObjectNames() {
        assertRuleTexts(parseCompleteSelect("CREATE DOMAIN inventory.qty AS integer"),
            SQLStandardParser.RULE_createDomainStatement, "CREATEDOMAINinventory.qtyASinteger");
        assertRuleTexts(parseCompleteSelect("ALTER DOMAIN inventory.qty SET DEFAULT 1"),
            SQLStandardParser.RULE_alterDomainStatement, "ALTERDOMAINinventory.qtySETDEFAULT1");
        assertRuleTexts(parseCompleteSelect("CREATE EXTENSION IF NOT EXISTS hstore"),
            SQLStandardParser.RULE_createExtensionStatement, "CREATEEXTENSIONIFNOTEXISTShstore");
        assertRuleTexts(parseCompleteSelect("ALTER EXTENSION hstore UPDATE"),
            SQLStandardParser.RULE_alterExtensionStatement, "ALTEREXTENSIONhstoreUPDATE");
        assertRuleTexts(parseCompleteSelect("CREATE PUBLICATION stock_changes FOR TABLE stock"),
            SQLStandardParser.RULE_createPublicationStatement, "CREATEPUBLICATIONstock_changesFORTABLEstock");
        assertRuleTexts(parseCompleteSelect("ALTER PUBLICATION stock_changes ADD TABLE orders"),
            SQLStandardParser.RULE_alterPublicationStatement, "ALTERPUBLICATIONstock_changesADDTABLEorders");
        assertRuleTexts(parseCompleteSelect("CREATE SUBSCRIPTION stock_sync CONNECTION 'db' PUBLICATION stock_changes"),
            SQLStandardParser.RULE_createSubscriptionStatement, "CREATESUBSCRIPTIONstock_syncCONNECTION'db'PUBLICATIONstock_changes");
        assertRuleTexts(parseCompleteSelect("ALTER SUBSCRIPTION stock_sync ENABLE"),
            SQLStandardParser.RULE_alterSubscriptionStatement, "ALTERSUBSCRIPTIONstock_syncENABLE");
        var table = parseCompleteSelect("CREATE TABLE domain (id integer)");
        assertRuleTexts(table, SQLStandardParser.RULE_createDomainStatement);
        assertRuleTexts(table, SQLStandardParser.RULE_tableName, "domain");
    }

    @Test
    void recognizesAlterTableRenameTypeAndNullabilityActions() {
        var actions = parseCompleteSelect("""
            ALTER TABLE stock
              ALTER COLUMN qty SET DATA TYPE numeric(12, 4) USING coalesce(qty, fallback)::numeric(12, 4),
              ALTER qty SET NOT NULL, ALTER qty DROP NOT NULL, ALTER qty DROP DEFAULT
            """);
        assertRuleTexts(actions, SQLStandardParser.RULE_setColumnTypeClause,
            "SETDATATYPEnumeric(12,4)USINGcoalesce(qty,fallback)::numeric(12,4)");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterColumnUsingClause, "USINGcoalesce(qty,fallback)::numeric(12,4)");
        assertRuleTexts(actions, SQLStandardParser.RULE_setColumnNotNullClause, "SETNOTNULL");
        assertRuleTexts(actions, SQLStandardParser.RULE_dropColumnNotNullClause, "DROPNOTNULL");
        assertRuleTexts(actions, SQLStandardParser.RULE_dropColumnDefaultClause, "DROPDEFAULT");
        assertRuleTexts(parseCompleteSelect("ALTER TABLE stock RENAME qty TO quantity"),
            SQLStandardParser.RULE_renameColumnDefinition, "RENAMEqtyTOquantity");
        assertRuleTexts(parseCompleteSelect("ALTER TABLE stock RENAME CONSTRAINT qty_check TO quantity_check"),
            SQLStandardParser.RULE_renameTableConstraintAction, "RENAMECONSTRAINTqty_checkTOquantity_check");
        assertRuleTexts(parseCompleteSelect("ALTER TABLE stock RENAME KEY qty_idx TO quantity_idx"),
            SQLStandardParser.RULE_renameTableIndexAction, "RENAMEKEYqty_idxTOquantity_idx");
        assertRuleTexts(parseCompleteSelect("ALTER TABLE stock RENAME AS inventory"),
            SQLStandardParser.RULE_renameTableAction, "RENAMEASinventory");
    }

    @Test
    void recognizesTableUtilityStatementsAndTheirClauses() {
        var truncate = parseCompleteSelect("TRUNCATE TABLE ONLY inventory.stock, inventory.orders * RESTART IDENTITY CASCADE");
        assertRuleTexts(truncate, SQLStandardParser.RULE_truncateTarget, "ONLYinventory.stock", "inventory.orders*");
        assertRuleTexts(truncate, SQLStandardParser.RULE_truncateIdentityMode, "RESTARTIDENTITY");
        assertRuleTexts(parseCompleteSelect("COMMENT ON COLUMN inventory.stock.qty IS 'Stock quantity'"),
            SQLStandardParser.RULE_commentOnTarget, "COLUMNinventory.stock.qty");
        assertRuleTexts(parseCompleteSelect("COMMENT ON VIEW inventory.summary IS NULL"),
            SQLStandardParser.RULE_commentOnStatement, "COMMENTONVIEWinventory.summaryISNULL");
        assertRuleTexts(parseCompleteSelect("REFRESH MATERIALIZED VIEW inventory.summary WITH NO DATA"),
            SQLStandardParser.RULE_refreshMaterializedViewStatement, "REFRESHMATERIALIZEDVIEWinventory.summaryWITHNODATA");
        assertRuleTexts(parseCompleteSelect("REFRESH MATERIALIZED VIEW CONCURRENTLY inventory.summary WITH DATA"),
            SQLStandardParser.RULE_refreshMaterializedViewStatement, "REFRESHMATERIALIZEDVIEWCONCURRENTLYinventory.summaryWITHDATA");
        var analyze = parseCompleteSelect("ANALYZE LOCAL TABLE inventory.stock UPDATE HISTOGRAM ON qty, cost WITH 12 BUCKETS");
        assertRuleTexts(analyze, SQLStandardParser.RULE_analyzeModifier, "LOCAL");
        assertRuleTexts(analyze, SQLStandardParser.RULE_analyzeHistogramClause, "UPDATEHISTOGRAMONqty,costWITH12BUCKETS");
        assertRuleTexts(parseCompleteSelect("ANALYZE TABLE inventory.stock DROP HISTOGRAM ON qty"),
            SQLStandardParser.RULE_analyzeHistogramClause, "DROPHISTOGRAMONqty");
    }

    @Test
    void recognizesBareRenameAndTemporaryDropWithoutGenericObjectKinds() {
        var rename = parseCompleteSelect("RENAME old_stock NOWAIT TO stock_archive, old_orders TO orders_archive");
        assertRuleTexts(rename, SQLStandardParser.RULE_renameNamedObjectStatement,
            "RENAMEold_stockNOWAITTOstock_archive,old_ordersTOorders_archive");
        assertRuleTexts(rename, SQLStandardParser.RULE_renameObjectKind);
        assertRuleTexts(rename, SQLStandardParser.RULE_renameObjectWait, "NOWAIT");
        var namedRename = parseCompleteSelect("RENAME TABLE IF EXISTS stock WAIT 8 TO new_stock");
        assertRuleTexts(namedRename, SQLStandardParser.RULE_renameObjectKind, "TABLE");
        assertRuleTexts(namedRename, SQLStandardParser.RULE_ifExistsSpec, "IFEXISTS");
        assertRuleTexts(namedRename, SQLStandardParser.RULE_renameObjectWait, "WAIT8");
        var drop = parseCompleteSelect("DROP TEMPORARY TABLE IF EXISTS scratch, work");
        assertRuleTexts(drop, SQLStandardParser.RULE_dropTableStatement, "DROPTEMPORARYTABLEIFEXISTSscratch,work");
        assertRuleTexts(drop, SQLStandardParser.RULE_tableName, "scratch", "work");
    }

    @Test
    void recognizesDescribeAndPurgeUtilityTargets() {
        assertRuleTexts(parseCompleteSelect("DESCRIBE inventory.stock"), SQLStandardParser.RULE_describeStatement, "DESCRIBEinventory.stock");
        assertRuleTexts(parseCompleteSelect("DESC stock"), SQLStandardParser.RULE_describeStatement, "DESCstock");
        assertRuleTexts(parseCompleteSelect("PURGE TABLE inventory.stock"), SQLStandardParser.RULE_purgeTarget, "TABLEinventory.stock");
        assertRuleTexts(parseCompleteSelect("PURGE INDEX ix_stock"), SQLStandardParser.RULE_purgeTarget, "INDEXix_stock");
        assertRuleTexts(parseCompleteSelect("PURGE DBA_RECYCLEBIN"), SQLStandardParser.RULE_purgeTarget, "DBA_RECYCLEBIN");
        assertRuleTexts(parseCompleteSelect("PURGE TABLESPACE app_space USER app_owner"),
            SQLStandardParser.RULE_purgeTarget, "TABLESPACEapp_spaceUSERapp_owner");
    }

    @Test
    void recognizesShowMetadataVariantsAndSettings() {
        var tables = parseCompleteSelect("SHOW EXTENDED FULL TABLES FROM inventory LIKE 'stock%'");
        assertRuleTexts(tables, SQLStandardParser.RULE_showTables, "EXTENDEDFULLTABLESFROMinventoryLIKE'stock%'");
        assertRuleTexts(tables, SQLStandardParser.RULE_showDatabase, "FROMinventory");
        assertRuleTexts(parseCompleteSelect("SHOW FULL TABLES IN inventory WHERE table_name = 'stock'"),
            SQLStandardParser.RULE_showTableFilter, "WHEREtable_name='stock'");
        assertRuleTexts(parseCompleteSelect("SHOW COLUMNS FROM stock"), SQLStandardParser.RULE_showColumns, "COLUMNSFROMstock");
        assertRuleTexts(parseCompleteSelect("SHOW INDEX FROM stock"), SQLStandardParser.RULE_showIndex, "INDEXFROMstock");
        assertRuleTexts(parseCompleteSelect("SHOW app.statement_timeout"), SQLStandardParser.RULE_showSetting, "app.statement_timeout");
        assertRuleTexts(parseCompleteSelect("SELECT show FROM stock SHOW INDEX (ix)"),
            SQLStandardParser.RULE_mysqlIndexHint, "SHOWINDEX(ix)");
        for (String invalid : List.of(
            "SHOW FULL EXTENDED TABLES",
            "SHOW COLUMNS FROM stock LIKE 'x' WHERE field = 'x'",
            "SHOW TABLES LIKE 'x' WHERE name = 'x'"
        )) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid), invalid);
        }
    }

    @Test
    void recognizesMetadataAndAuthorizationStatementsWithoutRecovery() {
        assertCompleteStatementOwner("SHOW COLUMNS FROM app.orders", SQLStandardParser.RULE_showColumns);
        assertCompleteStatementOwner("SHOW FULL COLUMNS FROM app.orders WHERE EXISTS (SELECT 1 FROM app.items)",
            SQLStandardParser.RULE_showColumns);
        assertCompleteStatementOwner("SHOW COLUMNS FROM app.orders LIKE 'id%'", SQLStandardParser.RULE_showColumns);
        assertCompleteStatementOwner("SHOW CREATE TABLE app.orders", SQLStandardParser.RULE_showCreate);
        assertCompleteStatementOwner("SHOW CREATE VIEW app.report", SQLStandardParser.RULE_showCreate);
        assertCompleteStatementOwner("SHOW GRANTS", SQLStandardParser.RULE_showGrants);
        assertCompleteStatementOwner("SHOW GRANTS FOR reader", SQLStandardParser.RULE_showGrants);
        assertCompleteStatementOwner("SHOW grants.custom", SQLStandardParser.RULE_showSetting);
        assertCompleteStatementOwner("SHOW databases.setting", SQLStandardParser.RULE_showSetting);
        assertCompleteStatementOwner("SHOW SCHEMAS", SQLStandardParser.RULE_showNamespaces);
        assertCompleteStatementOwner("SHOW DATABASES LIKE 'app%'", SQLStandardParser.RULE_showNamespaces);
        assertCompleteStatementOwner("SHOW SCHEMAS WHERE name = 'app'", SQLStandardParser.RULE_showTableFilter);
        assertCompleteStatementOwner("SELECT grants FROM app.orders", SQLStandardParser.RULE_selectStatement);
        assertCompleteStatementOwner("SELECT tables, columns, privileges, databases, schemas FROM information_schema.tables",
            SQLStandardParser.RULE_selectStatement);

        assertCompleteStatementOwner("GRANT USAGE ON SCHEMA app TO PUBLIC", SQLStandardParser.RULE_accessNamedTarget);
        assertCompleteStatementOwner("GRANT SELECT ON VIEW app.report TO reader", SQLStandardParser.RULE_accessNamedTarget);
        assertCompleteStatementOwner("GRANT EXECUTE ON app.refresh_orders TO reader", SQLStandardParser.RULE_accessNamedTarget);
        assertCompleteStatementOwner("GRANT ALL PRIVILEGES ON app.* TO reader", SQLStandardParser.RULE_accessWildcardTarget);
        assertCompleteStatementOwner("GRANT ALL ON *.* TO reader", SQLStandardParser.RULE_accessWildcardTarget);
        assertRuleTexts(parseCompleteSelect("GRANT ALL ON TABLE app.*, inventory.*, app.orders TO reader"),
            SQLStandardParser.RULE_accessNamedTargetItem, "app.*", "inventory.*", "app.orders");
        assertRuleTexts(parseCompleteSelect("REVOKE SELECT ON app.*, inventory.*, app.orders FROM reader"),
            SQLStandardParser.RULE_accessNamedTargetItem, "app.*", "inventory.*", "app.orders");
        assertCompleteStatementOwner("GRANT SELECT, UPDATE(id) ON TABLE app.orders, app.items TO reader, editor WITH GRANT OPTION",
            SQLStandardParser.RULE_accessGrantOption);
        assertCompleteStatementOwner("REVOKE GRANT OPTION FOR SELECT ON app.orders FROM reader CASCADE",
            SQLStandardParser.RULE_accessRevokeGrantOption);
        assertCompleteStatementOwner("GRANT reporting TO reader", SQLStandardParser.RULE_accessRoleList);
        assertCompleteStatementOwner("REVOKE reporting FROM reader", SQLStandardParser.RULE_accessRoleList);
        assertCompleteStatementOwner("SHOW TABLES FROM app LIKE 'orders%'", SQLStandardParser.RULE_showTables);
        assertCompleteStatementOwner("SET SESSION AUTHORIZATION 'reader'", SQLStandardParser.RULE_setSessionAuthorizationIdentifierStatement);

        for (String invalid : List.of("SHOW COLUMNS FROM", "SHOW TABLES WHERE", "SHOW CREATE TABLE", "SHOW GRANTS FOR",
            "GRANT SELECT ON app.orders TO", "REVOKE SELECT ON FROM reader")) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid), invalid);
        }
    }

    @Test
    void recognizesNativeExecutionFixtureStatementsWithoutRecovery() {
        assertCompleteStatementOwner("TABLE app.orders", SQLStandardParser.RULE_explicitTable);
        assertCompleteStatementOwner("VALUES (1)", SQLStandardParser.RULE_tableValueConstructor);
        assertCompleteStatementOwner("INSERT INTO app.orders (id) SELECT id FROM app.items", SQLStandardParser.RULE_insertStatement);
        assertCompleteStatementOwner("UPDATE app.orders SET id = 1", SQLStandardParser.RULE_updateStatement);
        assertCompleteStatementOwner("DELETE FROM app.orders", SQLStandardParser.RULE_deleteStatement);
        assertCompleteStatementOwner("CALL app.refresh_orders()", SQLStandardParser.RULE_callStatement);
        assertCompleteStatementOwner("CREATE TABLE app.copy AS SELECT * FROM app.items", SQLStandardParser.RULE_createTableStatement);
        assertCompleteStatementOwner("CREATE INDEX app.idx ON app.orders(id)", SQLStandardParser.RULE_createIndexStatement);
        assertCompleteStatementOwner("CREATE SYNONYM app.alias FOR app.orders", SQLStandardParser.RULE_synonymTarget);
        assertCompleteStatementOwner("ALTER VIEW app.report AS SELECT * FROM app.orders", SQLStandardParser.RULE_alterViewStatement);
        assertCompleteStatementOwner("TRUNCATE TABLE app.orders", SQLStandardParser.RULE_truncateStatement);
    }

    @Test
    void sharesQualifiedNamesInTypeDdlAndExasolTransfers() {
        var domain = parseCompleteSelect("CREATE DOMAIN inventory.qty AS integer");
        var typeName = Trees.findAllRuleNodes(domain, SQLStandardParser.RULE_typeDdlName);
        Assertions.assertEquals(1, typeName.size());
        assertRuleTexts(typeName.iterator().next(), SQLStandardParser.RULE_qualifiedName, "inventory.qty");
        var export = parseCompleteSelect("EXPORT inventory.stock (stock.id) INTO LOCAL CSV FILE 'stock.csv'");
        assertRuleTexts(export, SQLStandardParser.RULE_exasolTransferTableName, "inventory.stock");
        assertRuleTexts(export, SQLStandardParser.RULE_exasolTransferColumnReference, "stock.id");
        assertRuleTexts(export, SQLStandardParser.RULE_qualifiedName, "inventory.stock", "stock.id");
    }

    private static void assertCompleteStatementOwner(@NotNull String sql, int rule) {
        var tree = parseCompleteSelect(sql);
        Assertions.assertNull(tree.anyWord(), sql);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, rule).size(), sql);
    }

    @Test
    void recognizesSummarizeOfATableOrQuery() {
        var table = parseCompleteSelect("SUMMARIZE inventory.stock");
        assertRuleTexts(table, SQLStandardParser.RULE_summarizeStatement, "SUMMARIZEinventory.stock");
        assertRuleTexts(table, SQLStandardParser.RULE_tableName, "inventory.stock");
        var query = parseCompleteSelect("SUMMARIZE SELECT id FROM stock WHERE active = TRUE");
        assertRuleTexts(query, SQLStandardParser.RULE_directSubqueryExpression, "SELECTidFROMstockWHEREactive=TRUE");
        assertRuleTexts(query, SQLStandardParser.RULE_whereClause, "WHEREactive=TRUE");
    }

    @Test
    void recognizesExasolTransferTargetsAndFileEndpoints() {
        var parameters = createParameters(BasicSQLDialect.INSTANCE);
        var named = parseCompleteSelect(makeParser("""
            IMPORT INTO app.stock (id, label) FROM LOCAL SECURE CSV FILE 'part1.csv' FILE 'part2.csv'
                (1..3, 5 FORMAT = '999') COLUMN SEPARATOR = ',' SKIP = 1 VERIFY CERTIFICATE
            """, parameters));
        Assertions.assertNotNull(named.sqlQueryBody().sqlUtilityStatement().exasolImportStatement());
        assertRuleTexts(named, SQLStandardParser.RULE_exasolTransferTableName, "app.stock");
        assertRuleTexts(named, SQLStandardParser.RULE_exasolTransferColumnList, "(id,label)");
        assertRuleTexts(named, SQLStandardParser.RULE_exasolTransferFile, "FILE'part1.csv'", "FILE'part2.csv'");
        assertRuleTexts(named, SQLStandardParser.RULE_exasolCsvColumnRange, "1..3");
        assertRuleTexts(named, SQLStandardParser.RULE_exasolFileImportOption, "COLUMNSEPARATOR=','", "SKIP=1");
        assertRuleTexts(named, SQLStandardParser.RULE_exasolCertificateVerification, "VERIFYCERTIFICATE");

        var remote = parseCompleteSelect(makeParser("""
            EXPORT app.stock (id) INTO FBV AT connection_name FILE 'first.fbv' FILE 'second.fbv'
                AT CLOUD AZURE BLOBSTORAGE 'address' USER 'user' IDENTIFIED BY 'password' FILE 'third.fbv'
                (SIZE = 10 ALIGN = RIGHT, SIZE = 20) REPLACE
            """, parameters));
        Assertions.assertNotNull(remote.sqlQueryBody().sqlUtilityStatement().exasolExportStatement());
        assertRuleTexts(remote, SQLStandardParser.RULE_exasolTransferTableName, "app.stock");
        assertRuleTexts(remote, SQLStandardParser.RULE_exasolConnectionFileGroup,
            "ATconnection_nameFILE'first.fbv'FILE'second.fbv'",
            "ATCLOUDAZUREBLOBSTORAGE'address'USER'user'IDENTIFIEDBY'password'FILE'third.fbv'");
        assertRuleTexts(remote, SQLStandardParser.RULE_exasolFbvColumn, "SIZE=10", "ALIGN=RIGHT", "SIZE=20");

        var inline = parseCompleteSelect(makeParser("""
            IMPORT INTO (id DECIMAL(10, 2), LIKE app.stock (label AS stock_label))
                FROM LOCAL FBV FILE 'stock.fbv' (START = 1 SIZE = 20)
            """, parameters));
        assertRuleTexts(inline, SQLStandardParser.RULE_exasolImportColumn,
            "idDECIMAL(10,2)", "LIKEapp.stock(labelASstock_label)");
        assertRuleTexts(inline, SQLStandardParser.RULE_exasolFbvImportColumn, "START=1", "SIZE=20");
    }

    @Test
    void recognizesComputedExasolImportLikeProjections() {
        var parameters = createParameters(BasicSQLDialect.INSTANCE);
        String fragment = "IMPORT INTO (LIKE survey.readings (depth_m + 1 AS sounding, station_id)) FROM LOCAL CSV FILE 'reef.csv'";
        for (String sql : List.of(fragment, "SELECT * FROM (" + fragment + ") imported")) {
            var statement = parseCompleteSelect(makeParser(sql, parameters));
            assertRuleTexts(statement, SQLStandardParser.RULE_exasolImportLikeColumn, "depth_m+1ASsounding", "station_id");
            assertRuleTexts(statement, SQLStandardParser.RULE_exasolTransferColumnReference, "station_id");
            assertRuleTexts(statement, SQLStandardParser.RULE_asClause, "ASsounding");
            assertRuleTexts(statement, SQLStandardParser.RULE_exasolImportSource, "FROMLOCALCSVFILE'reef.csv'");
        }
        var wildcard = parseCompleteSelect(makeParser(
            "IMPORT INTO (LIKE survey.readings (readings.*)) FROM LOCAL CSV FILE 'reef.csv'", parameters));
        assertRuleTexts(wildcard, SQLStandardParser.RULE_exasolImportLikeColumn, "readings.*");
        assertRuleTexts(wildcard, SQLStandardParser.RULE_qualifiedSelectStar, "readings.*");
    }

    @Test
    void recognizesExasolTransferDbmsScriptAndErrorEndpoints() {
        var parameters = createParameters(BasicSQLDialect.INSTANCE);
        var fromTable = parseCompleteSelect(makeParser(
            "IMPORT FROM ORA AT 'connection' TABLE app.stock (id)", parameters));
        assertRuleTexts(fromTable, SQLStandardParser.RULE_exasolTransferDbmsType, "ORA");
        assertRuleTexts(fromTable, SQLStandardParser.RULE_exasolTransferRemoteTable, "TABLEapp.stock(id)");
        var fromStatements = parseCompleteSelect(makeParser("""
            IMPORT FROM JDBC DRIVER = 'driver' AT connection_name STATEMENT 'select 1' STATEMENT 'select 2'
            """, parameters));
        assertRuleTexts(fromStatements, SQLStandardParser.RULE_exasolTransferDbmsType, "JDBCDRIVER='driver'");
        assertRuleTexts(fromStatements, SQLStandardParser.RULE_exasolTransferSqlStatement, "STATEMENT'select 1'", "STATEMENT'select 2'");

        var intoTable = parseCompleteSelect(makeParser("""
            EXPORT (WITH c AS (SELECT 1 AS id) SELECT id FROM c)
                INTO EXA AT connection_name TABLE app.stock (id) CREATED BY 'create table app.stock(id int)'
            """, parameters));
        assertRuleTexts(intoTable, SQLStandardParser.RULE_withClause, "WITHcAS(SELECT1ASid)");
        assertRuleTexts(intoTable, SQLStandardParser.RULE_exasolTransferRemoteTable, "TABLEapp.stock(id)");
        assertRuleTexts(intoTable, SQLStandardParser.RULE_exasolDbmsDestinationOption, "CREATEDBY'create table app.stock(id int)'");
        var intoStatement = parseCompleteSelect(makeParser(
            "EXPORT app.stock INTO JDBC AT connection_name STATEMENT 'insert into stock values (?)'", parameters));
        assertRuleTexts(intoStatement, SQLStandardParser.RULE_exasolTransferSqlStatement, "STATEMENT'insert into stock values (?)'");

        var script = parseCompleteSelect(makeParser("""
            IMPORT FROM SCRIPT app.load AT connection_name WITH mode = 'full' batch = 'daily'
                ERRORS INTO LOCAL CSV FILE 'errors.csv' REJECT LIMIT UNLIMITED ERRORS
            """, parameters));
        assertRuleTexts(script, SQLStandardParser.RULE_exasolTransferScriptProperty, "mode='full'", "batch='daily'");
        assertRuleTexts(script, SQLStandardParser.RULE_exasolTransferErrorDestination, "LOCALCSVFILE'errors.csv'");
        assertRuleTexts(script, SQLStandardParser.RULE_exasolTransferRejectLimit, "REJECTLIMITUNLIMITEDERRORS");

        var errorTable = parseCompleteSelect(makeParser("""
            export app.stock into local csv file 'stock.csv' (1 .. 3, 5 delimit = auto)
                errors into app.rejected (1 + 2) truncate reject limit 3 errors
            """, parameters));
        assertRuleTexts(errorTable, SQLStandardParser.RULE_exasolCsvColumnRange, "1..3");
        assertRuleTexts(errorTable, SQLStandardParser.RULE_exasolTransferDelimit, "delimit=auto");
        assertRuleTexts(errorTable, SQLStandardParser.RULE_exasolTransferErrorDestination, "app.rejected");
        assertRuleTexts(errorTable, SQLStandardParser.RULE_exasolTransferErrors, "errorsintoapp.rejected(1+2)truncaterejectlimit3errors");
    }

    @Test
    void recognizesExasolTransfersInTheirStatementPositionsRegardlessOfDialect() {
        var parameters = createParameters(BasicSQLDialect.INSTANCE);
        String from = "SELECT loaded.id FROM (IMPORT INTO (id INTEGER) FROM LOCAL CSV FILE 'stock.csv') loaded";
        var query = parseCompleteSelect(makeParser(from, parameters));
        assertRuleTexts(query, SQLStandardParser.RULE_exasolImportFromItem, "(IMPORTINTO(idINTEGER)FROMLOCALCSVFILE'stock.csv')");
        assertRuleTexts(query, SQLStandardParser.RULE_correlationSpecification, "loaded");
        assertRuleTexts(parseCompleteSelect(makeParser("SELECT * FROM (IMPORT FROM EXA AT cx STATEMENT 'select 1')", parameters)),
            SQLStandardParser.RULE_exasolImportFromItem, "(IMPORTFROMEXAATcxSTATEMENT'select 1')");

        var ordinary = parseCompleteSelect("SELECT import, export, csv, fbv, script, driver FROM import export");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_tableName, "import");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_correlationSpecification, "export");
        var numbers = parseCompleteSelect(makeParser("SELECT 1.2, .5, 2.", parameters));
        assertRuleTexts(numbers, SQLStandardParser.RULE_decimalValue, "1.2", ".5", "2.");
        assertRuleTexts(parseCompleteSelect(from), SQLStandardParser.RULE_exasolImportFromItem,
            "(IMPORTINTO(idINTEGER)FROMLOCALCSVFILE'stock.csv')");
        assertRuleTexts(parseCompleteSelect("IMPORT FROM LOCAL CSV FILE 'stock.csv'"),
            SQLStandardParser.RULE_exasolImportStatement, "IMPORTFROMLOCALCSVFILE'stock.csv'");
        assertRuleTexts(parseCompleteSelect("EXPORT stock INTO LOCAL CSV FILE 'stock.csv'"),
            SQLStandardParser.RULE_exasolExportStatement, "EXPORTstockINTOLOCALCSVFILE'stock.csv'");
        for (String invalid : List.of(
            "SELECT * FROM (IMPORT INTO app.stock FROM LOCAL CSV FILE 'stock.csv')",
            "IMPORT INTO () FROM LOCAL CSV FILE 'stock.csv'",
            "IMPORT INTO app.stock (id,) FROM LOCAL CSV FILE 'stock.csv'",
            "IMPORT FROM CSV FILE 'stock.csv'",
            "IMPORT FROM CSV AT cx",
            "IMPORT FROM EXA AT cx STATEMENT stock",
            "EXPORT stock INTO JDBC AT cx STATEMENT 'one' STATEMENT 'two'",
            "EXPORT stock INTO LOCAL CSV FILE 'stock.csv' (1.2)",
            "EXPORT stock INTO LOCAL CSV FILE 'stock.csv' (1. .2)",
            "EXPLAIN EXPORT (SELECT 1) INTO LOCAL CSV FILE 'stock.csv'"
        )) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid, parameters), invalid);
        }
    }

    @Test
    void ownsExplainOptionsByTheirWrittenStructureRegardlessOfDialect() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        var compact = parseCompleteSelect(makeParser("EXPLAIN ANALYZE VERBOSE SELECT 1", tsql));
        assertRuleTexts(compact, SQLStandardParser.RULE_explainNamedOption, "ANALYZE", "VERBOSE");
        var grouped = parseCompleteSelect(makeParser("EXPLAIN (SELECT 1)", tsql));
        assertRuleTexts(grouped, SQLStandardParser.RULE_explainOptionList);
        String sql = """
            EXPLAIN (ANALYZE OFF, COSTS 0, ANALYZE ON, FORMAT YAML, SERIALIZE BINARY)
            WITH c AS (SELECT id FROM stock) SELECT id FROM c
            """;
        var listed = parseWithSameStructure(sql, makeParser(sql, tsql));
        assertRuleTexts(listed, SQLStandardParser.RULE_explainNamedOption,
            "ANALYZEOFF", "COSTS0", "ANALYZEON", "FORMATYAML", "SERIALIZEBINARY");
        Assertions.assertNotNull(listed.sqlQueryBody().explainStatement().explainableSqlQueryBody());
        var editing = parseCompleteSelect("EXPLAIN (FORMAT, ANALYZE 01, TYPE DISTRIBUTED,) SELECT 1");
        assertRuleTexts(editing, SQLStandardParser.RULE_explainOptionItem, "FORMAT", "ANALYZE01", "TYPEDISTRIBUTED");
        assertRuleTexts(editing, SQLStandardParser.RULE_explainableSqlQueryBody, "SELECT1");
    }

    @Test
    void recognizesConstraintTriggerTargetAndExecutionBody() {
        var trigger = parseCompleteSelect("""
            CREATE CONSTRAINT TRIGGER enforce_stock AFTER INSERT ON inventory.stock
            DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION inventory.check_stock()
            """);
        assertRuleTexts(trigger, SQLStandardParser.RULE_constraintTriggerTarget, "ONinventory.stock");
        assertRuleTexts(trigger, SQLStandardParser.RULE_constraintTriggerBody, "EXECUTEFUNCTIONinventory.check_stock()");
        assertRuleTexts(trigger, SQLStandardParser.RULE_callStatementParams, "()");
    }

    @Test
    void recognizesInCallFilterOnlyForTheUnqualifiedCountBranch() {
        var tree = parseCompleteSelect("SELECT COUNT(* WHERE id > 0), inventory.count(*) FROM stock");
        assertRuleTexts(tree, SQLStandardParser.RULE_inCallFilterClause, "WHEREid>0");
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallTargetName, "inventory.count");
    }

    @Test
    void ownsAdjacentLegacyExplainOptionsSeparately() {
        var explain = parseCompleteSelect("EXPLAIN VERBOSE FORMAT JSON BUFFERS FALSE SELECT * FROM stock");
        assertRuleTexts(explain, SQLStandardParser.RULE_explainNamedOption, "VERBOSE", "FORMATJSON", "BUFFERSFALSE");
        assertRuleTexts(explain, SQLStandardParser.RULE_explainBooleanValue, "FALSE");
        assertRuleTexts(explain, SQLStandardParser.RULE_explainFormatName, "JSON");
        assertRuleTexts(explain, SQLStandardParser.RULE_explainableSqlQueryBody, "SELECT*FROMstock");

        var vertica = parseCompleteSelect("EXPLAIN VERBOSE JSON SELECT * FROM Album");
        assertRuleTexts(vertica, SQLStandardParser.RULE_explainNamedOption, "VERBOSEJSON");
        assertRuleTexts(vertica, SQLStandardParser.RULE_explainJsonFormatName, "JSON");
        assertRuleTexts(vertica, SQLStandardParser.RULE_explainableSqlQueryBody, "SELECT*FROMAlbum");

        var plan = parseCompleteSelect("EXPLAIN PLAN FOR UPDATE stock SET price = 3");
        assertRuleTexts(plan, SQLStandardParser.RULE_explainOption, "PLANFOR");
        assertRuleTexts(plan, SQLStandardParser.RULE_updateStatement, "UPDATEstockSETprice=3");
        var table = parseCompleteSelect("EXPLAIN verbose");
        assertRuleTexts(table, SQLStandardParser.RULE_explainOption);
        assertRuleTexts(table, SQLStandardParser.RULE_explainTarget, "verbose");
    }

    @Test
    void ownsServerSettingValueListsWithoutReclassifyingClientAssignments() {
        var list = parseCompleteSelect("SET telemetry_limit = 29, 31, retry_limit = 37");
        assertRuleTexts(list, SQLStandardParser.RULE_setBareEqualsAssignment, "telemetry_limit=29,31");
        assertRuleTexts(list, SQLStandardParser.RULE_setBareListValue, ",31");
        assertRuleTexts(list, SQLStandardParser.RULE_setBareSubsequentEqualsAssignment, "retry_limit=37");
        assertRuleTexts(list, SQLStandardParser.RULE_variableAssignmentStatement);

        var mixed = parseCompleteSelect("SET retries = 2, delay = 1, 5, network.timeout = 9, 15");
        assertRuleTexts(mixed, SQLStandardParser.RULE_setBareEqualsAssignment, "retries=2");
        assertRuleTexts(mixed, SQLStandardParser.RULE_setBareSubsequentEqualsAssignment, "delay=1,5,network.timeout=9,15");
        assertRuleTexts(mixed, SQLStandardParser.RULE_setBareListValue, ",5", ",network.timeout=9", ",15");
        var qualified = parseCompleteSelect("SET network.timeout = 9, 15, retries = 2");
        assertRuleTexts(qualified, SQLStandardParser.RULE_setBareEqualsAssignment, "network.timeout=9,15");
        assertRuleTexts(qualified, SQLStandardParser.RULE_setBareSubsequentEqualsAssignment, "retries=2");
        var client = parseCompleteSelect("SET retries = 2, delay = 5");
        assertRuleTexts(client, SQLStandardParser.RULE_variableAssignment, "retries=2", "delay=5");
        assertRuleTexts(client, SQLStandardParser.RULE_setBareListSettingStatement);
        assertRuleTexts(client, SQLStandardParser.RULE_setBareSettingStatement);
        var nestedValue = parseCompleteSelect("SET delay = greatest(1, 5), retries = 2");
        assertRuleTexts(nestedValue, SQLStandardParser.RULE_setBareListSettingStatement);
        assertRuleTexts(nestedValue, SQLStandardParser.RULE_variableAssignment, "delay=greatest(1,5)", "retries=2");

        var noOperator = parseCompleteSelect("SET work_mem '64MB'");
        assertRuleTexts(noOperator, SQLStandardParser.RULE_setBareSettingStatement, "SETwork_mem'64MB'");
        assertRuleTexts(noOperator, SQLStandardParser.RULE_setScopedSettingValue, "'64MB'");
        assertRuleTexts(noOperator, SQLStandardParser.RULE_variableAssignmentStatement);
    }

    @Test
    void recognizesSamplingClausesOnFromItemsWithoutStealingAliases() {
        var standard = parseCompleteSelect("SELECT s.id FROM stock s TABLESAMPLE BERNOULLI (12.5 %) REPEATABLE (42) WHERE s.id > 0");
        assertRuleTexts(standard, SQLStandardParser.RULE_tableSampleClause, "TABLESAMPLEBERNOULLI(12.5%)REPEATABLE(42)");
        assertRuleTexts(standard, SQLStandardParser.RULE_tableSampleRepeatable, "REPEATABLE(42)");
        assertRuleTexts(standard, SQLStandardParser.RULE_whereClause, "WHEREs.id>0");

        var oracle = parseCompleteSelect("SELECT * FROM stock SAMPLE BLOCK (30) SEED (4)");
        assertRuleTexts(oracle, SQLStandardParser.RULE_tableSampleKind, "SAMPLEBLOCK");
        assertRuleTexts(oracle, SQLStandardParser.RULE_tableSampleSeed, "SEED(4)");
        var duckDb = parseCompleteSelect("SELECT * FROM (SELECT 1) x USING SAMPLE SYSTEM 20 OFFSET 4");
        assertRuleTexts(duckDb, SQLStandardParser.RULE_tableSampleClause, "USINGSAMPLESYSTEM20OFFSET4");
        assertRuleTexts(duckDb, SQLStandardParser.RULE_tableSampleOffset, "OFFSET4");
        assertRuleTexts(duckDb, SQLStandardParser.RULE_offsetClause);

        var alias = parseCompleteSelect("SELECT sample.id FROM stock sample(id)");
        assertRuleTexts(alias, SQLStandardParser.RULE_correlationSpecification, "sample(id)");
        assertRuleTexts(alias, SQLStandardParser.RULE_tableSampleClause);
    }

    @Test
    void ownsOneTrailingCreateTableCommaRegardlessOfDialect() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        String sql = "CREATE TABLE stock (sku INT, PRIMARY KEY (sku),)";
        var table = parseCompleteSelect(makeParser(sql, tsql));
        assertRuleTexts(table, SQLStandardParser.RULE_tableElement, "skuINT", "PRIMARYKEY(sku)");
        assertRuleTexts(table, SQLStandardParser.RULE_tsqlTableTrailingComma, ",");
        assertRuleTexts(parseCompleteSelect(sql), SQLStandardParser.RULE_tsqlTableTrailingComma, ",");
        for (String invalid : List.of(
            "CREATE TABLE stock (sku INT,,)", "DECLARE @stock TABLE (sku INT,)"
        )) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid, tsql), invalid);
        }
    }

    @Test
    void recognizesTypedCreateTablesWithTypelessOverrides() {
        var plain = parseCompleteSelect("CREATE TABLE app.badges OF app.badge_record");
        assertRuleTexts(plain, SQLStandardParser.RULE_tableName, "app.badges");
        assertRuleTexts(plain, SQLStandardParser.RULE_createTableExtraHead, "OFapp.badge_record");
        assertRuleTexts(plain, SQLStandardParser.RULE_typedTableElementList);

        var overrides = parseCompleteSelect("""
            CREATE TABLE badges OF badge_record (PRIMARY KEY (badge_no), tier WITH OPTIONS DEFAULT (3 + 6), label NOT NULL)
            """);
        assertRuleTexts(overrides, SQLStandardParser.RULE_typedTableElement,
            "PRIMARYKEY(badge_no)", "tierWITHOPTIONSDEFAULT(3+6)", "labelNOTNULL");
        assertRuleTexts(overrides, SQLStandardParser.RULE_typedTableColumnOverride, "tierWITHOPTIONSDEFAULT(3+6)", "labelNOTNULL");
        assertRuleTexts(overrides, SQLStandardParser.RULE_dataType);
        assertRuleTexts(overrides, SQLStandardParser.RULE_ddlStatementTail);
        var ordinary = parseCompleteSelect("CREATE TABLE badges (id INT, PRIMARY KEY (id))");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_tableElementList, "(idINT,PRIMARYKEY(id))");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_dataType, "INT");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_typedTableElementList);

        for (String invalid : List.of("CREATE TABLE t OF", "CREATE TABLE t OF ty (a INT)", "CREATE TABLE t OF ty (a WITH WRONG)")) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid), invalid);
        }
    }

    @Test
    void recognizesCreateTablePartitionParentsAndBounds() {
        String prefix = "CREATE TABLE fleet.child PARTITION OF fleet.parent ";
        var range = parseCompleteSelect(prefix + "FOR VALUES FROM (16, MINVALUE) TO (21, MAXVALUE)");
        var table = range.sqlQueryBody().explainableSqlQueryBody().sqlSchemaStatement().createTableStatement();
        Assertions.assertEquals("fleet.child", table.tableName().getText());
        Assertions.assertEquals("fleet.parent", table.createTablePartitionOfClause().tableName().getText());
        assertRuleTexts(range, SQLStandardParser.RULE_partitionRangeTuple, "(16,MINVALUE)", "(21,MAXVALUE)");
        assertRuleTexts(range, SQLStandardParser.RULE_partitionRangeMarker, "MINVALUE", "MAXVALUE");
        assertRuleTexts(range, SQLStandardParser.RULE_ddlStatementTail);

        var list = parseCompleteSelect(prefix + "(id) FOR VALUES IN ('pier', 'yard')");
        assertRuleTexts(list, SQLStandardParser.RULE_partitionTableColumnList, "(id)");
        assertRuleTexts(list, SQLStandardParser.RULE_partitionListBound, "IN('pier','yard')");
        var hash = parseCompleteSelect(prefix + "FOR VALUES WITH (MODULUS 13, REMAINDER 5)");
        assertRuleTexts(hash, SQLStandardParser.RULE_partitionModulus, "MODULUS13");
        assertRuleTexts(hash, SQLStandardParser.RULE_partitionRemainder, "REMAINDER5");
        var fallback = parseCompleteSelect(prefix + "(CHECK (id >= 0)) DEFAULT");
        assertRuleTexts(fallback, SQLStandardParser.RULE_tableElementList, "(CHECK(id>=0))");
        assertRuleTexts(fallback, SQLStandardParser.RULE_tablePartitionBound, "DEFAULT");

        for (String bound : List.of("", "FOR VALUES IN ()", "FOR VALUES IN (1,)", "FOR VALUES FROM (1)",
            "FOR VALUES WITH (MODULUS 4)")) {
            assertNotAcceptedWithoutRecovery(makeParser(prefix + bound), prefix + bound);
        }
    }

    @Test
    void recognizesCreatePolicyClauses() {
        var tree = parseCompleteSelect("""
            CREATE POLICY stock_access ON app.stock AS RESTRICTIVE FOR UPDATE
            TO PUBLIC, editor USING (in_stock) WITH CHECK (qty >= 0)
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_tableName, "app.stock");
        assertRuleTexts(tree, SQLStandardParser.RULE_policyMode, "ASRESTRICTIVE");
        assertRuleTexts(tree, SQLStandardParser.RULE_policyCommand, "FORUPDATE");
        assertRuleTexts(tree, SQLStandardParser.RULE_policyRoles, "TOPUBLIC,editor");
        assertRuleTexts(tree, SQLStandardParser.RULE_policyUsingClause, "USING(in_stock)");
        assertRuleTexts(tree, SQLStandardParser.RULE_policyWithCheckClause, "WITHCHECK(qty>=0)");
        assertRuleTexts(parseCompleteSelect("CREATE POLICY stock_open ON stock"), SQLStandardParser.RULE_createPolicyStatement,
            "CREATEPOLICYstock_openONstock");
        assertRuleTexts(parseCompleteSelect("SELECT policy FROM stock"), SQLStandardParser.RULE_createPolicyStatement);
    }

    @Test
    void recognizesAlterTablePartitionAndRowSecurityActions() {
        String prefix = "ALTER TABLE fleet.parent ";
        var attach = parseCompleteSelect(prefix + "ATTACH PARTITION fleet.child FOR VALUES FROM (1) TO (10)");
        assertRuleTexts(attach, SQLStandardParser.RULE_alterAttachPartitionAction,
            "ATTACHPARTITIONfleet.childFORVALUESFROM(1)TO(10)");
        assertRuleTexts(attach, SQLStandardParser.RULE_tablePartitionBound, "FORVALUESFROM(1)TO(10)");
        for (String mode : List.of("CONCURRENTLY", "FINALIZE")) {
            var detach = parseCompleteSelect(prefix + "DETACH PARTITION fleet.child " + mode);
            assertRuleTexts(detach, SQLStandardParser.RULE_alterDetachPartitionAction, "DETACHPARTITIONfleet.child" + mode);
            assertRuleTexts(detach, SQLStandardParser.RULE_alterDetachPartitionMode, mode);
        }
        for (String mode : List.of("ENABLE", "DISABLE", "FORCE", "NO FORCE")) {
            var security = parseCompleteSelect(prefix + mode + " ROW LEVEL SECURITY");
            assertRuleTexts(security, SQLStandardParser.RULE_alterRowLevelSecurityMode, mode.replace(" ", ""));
        }
    }

    @Test
    void recognizesMySqlAlterTableCharacterSetAndStorageOptions() {
        var options = parseCompleteSelect("""
            ALTER TABLE fleet.stock DEFAULT CHARACTER SET = utf8mb4 COLLATE = utf8mb4_bin,
              DEFAULT COLLATE latin1_bin, ALGORITHM = INPLACE, LOCK NONE
            """);
        assertRuleTexts(options, SQLStandardParser.RULE_tableName, "fleet.stock");
        assertRuleTexts(options, SQLStandardParser.RULE_alterTableAction,
            "DEFAULTCHARACTERSET=utf8mb4COLLATE=utf8mb4_bin", "DEFAULTCOLLATElatin1_bin", "ALGORITHM=INPLACE", "LOCKNONE");
        assertRuleTexts(options, SQLStandardParser.RULE_characterSetName, "utf8mb4");
        assertRuleTexts(options, SQLStandardParser.RULE_alterTableCollation, "COLLATE=utf8mb4_bin", "COLLATElatin1_bin");
        assertRuleTexts(options, SQLStandardParser.RULE_indexAlgorithmOrLockOption, "ALGORITHM=INPLACE", "LOCKNONE");

        var conversion = parseCompleteSelect("ALTER TABLE fleet.stock CONVERT TO CHARACTER SET latin1 COLLATE latin1_bin");
        assertRuleTexts(conversion, SQLStandardParser.RULE_alterTableCharacterSetAction, "CONVERTTOCHARACTERSETlatin1COLLATElatin1_bin");
        assertRuleTexts(conversion, SQLStandardParser.RULE_alterTableCollation, "COLLATElatin1_bin");

        var storage = parseCompleteSelect("""
            ALTER TABLE fleet.stock ENGINE InnoDB, AUTO_INCREMENT = 42, ROW_FORMAT = DYNAMIC,
              KEY_BLOCK_SIZE 4, COMMENT = 'inventory', ENCRYPTION 'Y'
            """);
        assertRuleTexts(storage, SQLStandardParser.RULE_alterTableStorageOption,
            "ENGINEInnoDB", "AUTO_INCREMENT=42", "ROW_FORMAT=DYNAMIC", "KEY_BLOCK_SIZE4", "COMMENT='inventory'", "ENCRYPTION'Y'");
        assertRuleTexts(storage, SQLStandardParser.RULE_alterTableIntegerOptionValue, "42", "4");
    }

    @Test
    void distinguishesAlterTableIndexConstraintColumnAndRowStates() {
        var states = parseCompleteSelect("""
            ALTER TABLE fleet.stock ALTER INDEX `qty_idx` INVISIBLE, ALTER INDEX SET VISIBLE,
              ALTER CONSTRAINT qty_check ENFORCED, ALTER CHECK area_check NOT ENFORCED
            """);
        assertRuleTexts(states, SQLStandardParser.RULE_alterTableIndexVisibilityAction, "ALTERINDEX`qty_idx`INVISIBLE");
        assertRuleTexts(states, SQLStandardParser.RULE_alterColumnDefinition, "ALTERINDEXSETVISIBLE");
        assertRuleTexts(states, SQLStandardParser.RULE_setColumnVisibilityClause, "SETVISIBLE");
        assertRuleTexts(states, SQLStandardParser.RULE_constraintName, "qty_check", "area_check");
        assertRuleTexts(states, SQLStandardParser.RULE_alterConstraintEnforcementMode, "ENFORCED", "NOTENFORCED");

        var keys = parseCompleteSelect("ALTER TABLE fleet.stock ENABLE KEYS, DISABLE KEYS, FORCE ROW LEVEL SECURITY, FORCE");
        assertRuleTexts(keys, SQLStandardParser.RULE_alterTableKeysAction, "ENABLEKEYS", "DISABLEKEYS");
        assertRuleTexts(keys, SQLStandardParser.RULE_alterRowLevelSecurityAction, "FORCEROWLEVELSECURITY");
        assertRuleTexts(keys, SQLStandardParser.RULE_alterTableForceAction, "FORCE");

        var drops = parseCompleteSelect("""
            ALTER TABLE fleet.stock DROP KEY qty_idx, DROP key CASCADE, DROP PRIMARY KEY,
              DROP FOREIGN KEY qty_fk, DROP CONSTRAINT area_check
            """);
        assertRuleTexts(drops, SQLStandardParser.RULE_dropTableIndexAction, "DROPKEYqty_idx");
        assertRuleTexts(drops, SQLStandardParser.RULE_dropColumnDefinition, "DROPkeyCASCADE");
        assertRuleTexts(drops, SQLStandardParser.RULE_dropTableKeyAction, "DROPPRIMARYKEY", "DROPFOREIGNKEYqty_fk");
        assertRuleTexts(drops, SQLStandardParser.RULE_dropTableConstraintDefinition, "DROPCONSTRAINTarea_check");
    }

    @Test
    void recognizesOracleParenthesizedDropColumns() {
        for (String suffix : List.of("", " CASCADE", " CASCADE CONSTRAINTS")) {
            var tree = parseCompleteSelect("ALTER TABLE parcel_cache DROP (old_hub, old_zone)" + suffix);
            assertRuleTexts(tree, SQLStandardParser.RULE_alterTableAction, "DROP(old_hub,old_zone)" + suffix.replace(" ", ""));
            assertRuleTexts(tree, SQLStandardParser.RULE_oracleDropColumnList, "(old_hub,old_zone)");
            assertRuleTexts(tree, SQLStandardParser.RULE_columnName, "old_hub", "old_zone");
            if (suffix.isEmpty()) {
                assertRuleTexts(tree, SQLStandardParser.RULE_oracleDropColumnCascade);
            } else {
                assertRuleTexts(tree, SQLStandardParser.RULE_oracleDropColumnCascade, suffix.replace(" ", ""));
            }
            assertRuleTexts(tree, SQLStandardParser.RULE_anyWordsWithProperty);
            Assertions.assertNull(tree.anyWord());
        }

        var single = parseCompleteSelect("ALTER TABLE parcel_cache DROP COLUMN IF EXISTS old_hub RESTRICT");
        assertRuleTexts(single, SQLStandardParser.RULE_dropColumnDefinition, "DROPCOLUMNIFEXISTSold_hubRESTRICT");
        assertRuleTexts(single, SQLStandardParser.RULE_oracleDropColumnList);
        assertRuleTexts(single, SQLStandardParser.RULE_dropBehaviour, "RESTRICT");
    }

    @Test
    void recognizesInformixAddConstraintWithTrailingNameBeforeAnotherAction() {
        var tree = parseCompleteSelect(makeParser("""
            ALTER TABLE archive.shipment_log ADD CONSTRAINT PRIMARY KEY (shipment_no) CONSTRAINT shipment_pk,
              ADD COLUMN inspected_on DATE
            """, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL));
        assertRuleTexts(tree, SQLStandardParser.RULE_alterTableAction,
            "ADDCONSTRAINTPRIMARYKEY(shipment_no)CONSTRAINTshipment_pk", "ADDCOLUMNinspected_onDATE");
        assertRuleTexts(tree, SQLStandardParser.RULE_addTableConstraintDefinition, "ADDCONSTRAINTPRIMARYKEY(shipment_no)CONSTRAINTshipment_pk");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableConstraint, "PRIMARYKEY(shipment_no)");
        assertRuleTexts(tree, SQLStandardParser.RULE_constraintNameDefinition, "CONSTRAINTshipment_pk");
        assertRuleTexts(tree, SQLStandardParser.RULE_addColumnDefinition, "ADDCOLUMNinspected_onDATE");
        assertRuleTexts(tree, SQLStandardParser.RULE_anyWordsWithProperty);
        assertRuleTexts(tree, SQLStandardParser.RULE_anyWordWithAnyValue);
        Assertions.assertNull(tree.anyWord());
    }

    @Test
    void recognizesInformixAddConstraintKinds() {
        var tree = parseCompleteSelect(makeParser("""
            ALTER TABLE archive.shipment_log
              ADD CONSTRAINT UNIQUE (bay_no),
              ADD CONSTRAINT FOREIGN KEY (depot_no, bay_no) REFERENCES depots (code, bay) ON DELETE CASCADE
                CONSTRAINT "Depot Bay FK",
              ADD CONSTRAINT CHECK (gross_weight >= 0) CONSTRAINT "Weight Check"
            """, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL));
        assertRuleTexts(tree, SQLStandardParser.RULE_tableConstraint, "UNIQUE(bay_no)",
            "FOREIGNKEY(depot_no,bay_no)REFERENCESdepots(code,bay)ONDELETECASCADE", "CHECK(gross_weight>=0)");
        assertRuleTexts(tree, SQLStandardParser.RULE_constraintName, "\"Depot Bay FK\"", "\"Weight Check\"");
        assertRuleTexts(tree, SQLStandardParser.RULE_anyWordsWithProperty);
        Assertions.assertNull(tree.anyWord());
    }

    @Test
    void recognizesInformixConstraintNamePositionInAddRegardlessOfDialect() {
        String prefix = "ALTER TABLE archive.shipment_log ";
        var shared = parseCompleteSelect(prefix + "ADD CONSTRAINT UNIQUE (bay_no) CONSTRAINT bay_unique");
        assertRuleTexts(shared, SQLStandardParser.RULE_constraintName, "bay_unique");

        for (String action : List.of(
            "ADD CONSTRAINT UNIQUE (bay_no) CONSTRAINT",
            "ADD CONSTRAINT UNIQUE (bay_no) CONSTRAINT bay_unique CONSTRAINT other_unique",
            "ADD CONSTRAINT FOREIGN KEY (bay_no) CONSTRAINT bay_fk",
            "MODIFY CONSTRAINT UNIQUE (bay_no) CONSTRAINT bay_unique"
        )) {
            var parser = makeParser(prefix + action);
            parser.sqlQuery();
            Assertions.assertTrue(parser.getNumberOfSyntaxErrors() > 0 || parser.getInputStream().LA(1) != Token.EOF, action);
        }

        var standard = parseCompleteSelect(prefix + "ADD CONSTRAINT bay_unique UNIQUE (bay_no)");
        assertRuleTexts(standard, SQLStandardParser.RULE_constraintName, "bay_unique");
        assertRuleTexts(standard, SQLStandardParser.RULE_tableConstraint, "UNIQUE(bay_no)");
    }

    @Test
    void distinguishesAlterTablePartitionListsFromFollowingActions() {
        var actions = parseCompleteSelect("""
            ALTER TABLE fleet.stock DROP PARTITION p0, `lock`, LOCK = NONE,
              ANALYZE PARTITION p1, p2, FORCE, TRUNCATE PARTITION ALL
            """);
        assertRuleTexts(actions, SQLStandardParser.RULE_alterTableAction,
            "DROPPARTITIONp0,`lock`", "LOCK=NONE", "ANALYZEPARTITIONp1,p2", "FORCE", "TRUNCATEPARTITIONALL");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterDropPartitionAction, "DROPPARTITIONp0,`lock`");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterPartitionMaintenanceAction, "ANALYZEPARTITIONp1,p2", "TRUNCATEPARTITIONALL");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterPartitionName, "p0", "`lock`", "p1", "p2");
        assertRuleTexts(actions, SQLStandardParser.RULE_indexLockOption, "LOCK=NONE");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterTableForceAction, "FORCE");
        assertRuleTexts(actions, SQLStandardParser.RULE_anyWordsWithProperty);

        var storage = parseCompleteSelect("""
            ALTER TABLE fleet.stock IMPORT PARTITION p0, p1 TABLESPACE, DISCARD PARTITION ALL TABLESPACE,
              COALESCE PARTITION 2, REMOVE PARTITIONING
            """);
        assertRuleTexts(storage, SQLStandardParser.RULE_alterTableTablespaceAction,
            "IMPORTPARTITIONp0,p1TABLESPACE", "DISCARDPARTITIONALLTABLESPACE");
        assertRuleTexts(storage, SQLStandardParser.RULE_alterAllPartitions, "ALL");
        assertRuleTexts(storage, SQLStandardParser.RULE_alterPartitionCount, "2");
        assertRuleTexts(storage, SQLStandardParser.RULE_alterRemovePartitioningAction, "REMOVEPARTITIONING");
    }

    @Test
    void recognizesAlterTablePartitionDefinitionsAndExchangeTarget() {
        var actions = parseCompleteSelect("""
            ALTER TABLE fleet.stock ADD PARTITION (PARTITION p2 VALUES LESS THAN (20) ENGINE = InnoDB,
              PARTITION p3 VALUES LESS THAN MAXVALUE),
              REORGANIZE PARTITION p2, p3 INTO (PARTITION split VALUES LESS THAN (30)),
              EXCHANGE PARTITION split WITH TABLE archive.stock_buffer WITHOUT VALIDATION
            """);
        var statement = (SQLStandardParser.AlterTableStatementContext) Trees.findAllRuleNodes(
            actions, SQLStandardParser.RULE_alterTableStatement).iterator().next();
        Assertions.assertEquals("fleet.stock", statement.tableName().getText());
        Assertions.assertEquals(3, statement.alterTableAction().size());
        assertRuleTexts(statement.alterTableAction(0), SQLStandardParser.RULE_mysqlPartitionDefinition,
            "PARTITIONp2VALUESLESSTHAN(20)ENGINE=InnoDB", "PARTITIONp3VALUESLESSTHANMAXVALUE");
        assertRuleTexts(statement.alterTableAction(1), SQLStandardParser.RULE_alterPartitionNameList, "p2,p3");
        assertRuleTexts(statement.alterTableAction(1), SQLStandardParser.RULE_mysqlPartitionDefinition, "PARTITIONsplitVALUESLESSTHAN(30)");
        var exchange = statement.alterTableAction(2).alterExchangePartitionAction();
        Assertions.assertEquals("archive.stock_buffer", exchange.tableName().getText());
        assertRuleTexts(exchange, SQLStandardParser.RULE_alterExchangePartitionValidation, "WITHOUTVALIDATION");

        var repartition = parseCompleteSelect("""
            ALTER TABLE fleet.stock PARTITION BY RANGE COLUMNS (qty) (PARTITION p0 VALUES LESS THAN (20))
            """);
        assertRuleTexts(repartition, SQLStandardParser.RULE_alterPartitionByAction,
            "PARTITIONBYRANGECOLUMNS(qty)(PARTITIONp0VALUESLESSTHAN(20))");
        assertRuleTexts(repartition, SQLStandardParser.RULE_mysqlPartitionBound, "VALUESLESSTHAN(20)");
    }

    @Test
    void recognizesSchemaPathsAndTypedDatabaseOptions() {
        var schema = parseCompleteSelect("""
            CREATE SCHEMA app.archive DEFAULT COLLATE = utf8mb4_bin AUTHORIZATION archivist PATH core, audit
            """);
        assertRuleTexts(schema, SQLStandardParser.RULE_schemaName, "app.archive");
        assertRuleTexts(schema, SQLStandardParser.RULE_schemaAuthorizationIdentifier, "archivist");
        assertRuleTexts(schema, SQLStandardParser.RULE_schemaPathClause, "PATHcore,audit");
        assertRuleTexts(schema, SQLStandardParser.RULE_mysqlDatabaseOption, "DEFAULTCOLLATE=utf8mb4_bin");

        var database = parseCompleteSelect(
            "CREATE DATABASE ledger DEFAULT CHARACTER SET = utf8mb4 COLLATE utf8mb4_bin ENCRYPTION = 'Y'");
        assertRuleTexts(database, SQLStandardParser.RULE_mysqlDatabaseOption,
            "DEFAULTCHARACTERSET=utf8mb4", "COLLATEutf8mb4_bin", "ENCRYPTION='Y'");
        assertRuleTexts(database, SQLStandardParser.RULE_containerStatementTail);
        assertRuleTexts(parseCompleteSelect("CREATE SCHEMA ledger DEFAULT CHARACTER SET utf8mb4"),
            SQLStandardParser.RULE_schemaCharacterSetSpecification, "DEFAULTCHARACTERSETutf8mb4");
    }

    @Test
    void recognizesSequenceOptionsAndSynonymTargets() {
        var creation = parseCompleteSelect("""
            CREATE SEQUENCE app.stock_seq AS bigint INCREMENT BY -1 START WITH 90 NO MINVALUE MAXVALUE 100
            CACHE 5 NO CYCLE OWNED BY app.stock.id
            """);
        assertRuleTexts(creation, SQLStandardParser.RULE_sequenceOption,
            "INCREMENTBY-1", "STARTWITH90", "NOMINVALUE", "MAXVALUE100", "CACHE5", "NOCYCLE");
        assertRuleTexts(creation, SQLStandardParser.RULE_sequenceOwnership, "OWNEDBYapp.stock.id");
        assertRuleTexts(creation, SQLStandardParser.RULE_ddlStatementTail);
        var alteration = parseCompleteSelect("ALTER SEQUENCE app.stock_seq RESTART WITH 10 NOCACHE KEEP OWNED BY NONE");
        assertRuleTexts(alteration, SQLStandardParser.RULE_sequenceOption, "RESTARTWITH10", "NOCACHE", "KEEP");
        assertRuleTexts(alteration, SQLStandardParser.RULE_sequenceOwnedByNone, "NONE");
        assertRuleTexts(alteration, SQLStandardParser.RULE_ddlStatementTail);

        var synonym = parseCompleteSelect("CREATE OR REPLACE PUBLIC SYNONYM stock_alias FOR app.stock");
        assertRuleTexts(synonym, SQLStandardParser.RULE_publicSynonymModifier, "PUBLIC");
        assertRuleTexts(synonym, SQLStandardParser.RULE_createObjectKind, "SYNONYM");
        assertRuleTexts(synonym, SQLStandardParser.RULE_synonymTarget, "FORapp.stock");
        assertRuleTexts(synonym, SQLStandardParser.RULE_ddlStatementTail);
    }

    @Test
    void ownsRemoteDatabaseLinkOnTheSynonymTarget() {
        var synonym = parseCompleteSelect(
            "CREATE PUBLIC SYNONYM route_alias FOR dispatch.routes@remote.reporting.example");
        assertRuleTexts(synonym, SQLStandardParser.RULE_publicSynonymModifier, "PUBLIC");
        assertRuleTexts(synonym, SQLStandardParser.RULE_synonymTarget, "FORdispatch.routes@remote.reporting.example");
        assertRuleTexts(synonym, SQLStandardParser.RULE_synonymDatabaseLink, "@remote.reporting.example");
        assertRuleTexts(synonym, SQLStandardParser.RULE_ddlStatementTail);
    }

    @Test
    void recognizesAlterSessionAndSystemActions() {
        var setting = parseCompleteSelect("ALTER SESSION SET current_schema = app");
        assertRuleTexts(setting, SQLStandardParser.RULE_alterParameterAssignment, "current_schema=app");
        assertRuleTexts(setting, SQLStandardParser.RULE_variableAssignmentStatement);
        var parallel = parseCompleteSelect("ALTER SESSION FORCE PARALLEL QUERY PARALLEL 4");
        assertRuleTexts(parallel, SQLStandardParser.RULE_alterParallelMode, "PARALLELQUERY");
        assertRuleTexts(parseCompleteSelect("ALTER SESSION ENABLE RESUMABLE TIMEOUT 60 NAME 'load'"),
            SQLStandardParser.RULE_alterResumableMode, "ENABLERESUMABLETIMEOUT60NAME'load'");
        assertRuleTexts(parseCompleteSelect("ALTER SESSION CLOSE DATABASE LINK app.archive_link"),
            SQLStandardParser.RULE_alterSessionStatement, "ALTERSESSIONCLOSEDATABASELINKapp.archive_link");

        var system = parseCompleteSelect("ALTER SYSTEM SET application_name = 'client' SCOPE = BOTH SID = '*'");
        assertRuleTexts(system, SQLStandardParser.RULE_alterParameterAssignment, "application_name='client'");
        assertRuleTexts(system, SQLStandardParser.RULE_alterSystemParameterOption, "SCOPE=BOTH", "SID='*'");
        assertRuleTexts(parseCompleteSelect("ALTER SYSTEM RESET work_mem"), SQLStandardParser.RULE_alterSystemStatement,
            "ALTERSYSTEMRESETwork_mem");
        assertRuleTexts(parseCompleteSelect("ALTER SYSTEM ENABLE DISTRIBUTED RECOVERY"),
            SQLStandardParser.RULE_alterEnableDisable, "ENABLE");
        assertRuleTexts(parseCompleteSelect("ALTER SYSTEM CHECKPOINT LOCAL"), SQLStandardParser.RULE_alterSystemStatement,
            "ALTERSYSTEMCHECKPOINTLOCAL");
    }

    @Test
    void recognizesCrossAndOuterApplyWithoutReservingApply() {
        for (String mode : List.of("CROSS", "OUTER")) {
            var tree = parseCompleteSelect("SELECT a.id FROM stock s " + mode + " APPLY (SELECT s.id) a");
            assertRuleTexts(tree, SQLStandardParser.RULE_applyJoinTerm, mode + "APPLY(SELECTs.id)a");
            assertRuleTexts(tree, SQLStandardParser.RULE_crossJoinTerm);
        }
        var ordinary = parseCompleteSelect("SELECT apply.id FROM stock apply CROSS JOIN pending p");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_applyJoinTerm);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_correlationSpecification, "apply", "p");
    }

    @Test
    void recognizesHavingBeforeGroupingAndMySqlRollup() {
        var reordered = parseCompleteSelect("SELECT id FROM stock HAVING id > 0 GROUP BY id");
        assertRuleTexts(reordered, SQLStandardParser.RULE_havingClause, "HAVINGid>0");
        assertRuleTexts(reordered, SQLStandardParser.RULE_groupByClause, "GROUPBYid");
        var rollup = parseCompleteSelect("SELECT id FROM stock GROUP BY id WITH ROLLUP ORDER BY id");
        assertRuleTexts(rollup, SQLStandardParser.RULE_groupByClause, "GROUPBYidWITHROLLUP");
        assertRuleTexts(rollup, SQLStandardParser.RULE_groupByRollupSuffix, "WITHROLLUP");
        assertRuleTexts(rollup, SQLStandardParser.RULE_orderByClause, "ORDERBYid");
    }

    @Test
    void recognizesSelectPrefixBoundsAndMySqlModifiers() {
        var skipFirst = parseCompleteSelect("SELECT SKIP page_start FIRST ? id FROM stock");
        assertRuleTexts(skipFirst, SQLStandardParser.RULE_selectSkipClause, "SKIPpage_start");
        assertRuleTexts(skipFirst, SQLStandardParser.RULE_selectFirstClause, "FIRST?");
        assertRuleTexts(skipFirst, SQLStandardParser.RULE_selectList, "id");
        var limit = parseCompleteSelect("SELECT LIMIT 5 id FROM stock ORDER BY id LIMIT 2");
        assertRuleTexts(limit, SQLStandardParser.RULE_selectFirstClause, "LIMIT5");
        assertRuleTexts(limit, SQLStandardParser.RULE_limitClause, "LIMIT2");

        var mysql = parseCompleteSelect("SELECT STRAIGHT_JOIN SQL_NO_CACHE id FROM stock");
        assertRuleTexts(mysql, SQLStandardParser.RULE_selectStraightJoinClause, "STRAIGHT_JOIN");
        assertRuleTexts(mysql, SQLStandardParser.RULE_selectMySqlModifier, "SQL_NO_CACHE");
        assertRuleTexts(parseCompleteSelect("SELECT SQL_CALC_FOUND_ROWS * FROM stock"),
            SQLStandardParser.RULE_selectMySqlModifier, "SQL_CALC_FOUND_ROWS");
        assertRuleTexts(parseCompleteSelect("SELECT sQl_CaChE id FROM stock"),
            SQLStandardParser.RULE_selectMySqlModifier, "sQl_CaChE");
        assertRuleTexts(parseCompleteSelect("SELECT DISTINCTROW id FROM stock"), SQLStandardParser.RULE_distinctRowClause, "DISTINCTROW");
    }

    @Test
    void preservesOrdinaryColumnReferencesThatLookLikeSelectModifiers() {
        var first = parseCompleteSelect("SELECT first item FROM stock");
        assertRuleTexts(first, SQLStandardParser.RULE_selectFirstClause);
        assertRuleTexts(first, SQLStandardParser.RULE_selectList, "firstitem");
        var skip = parseCompleteSelect("SELECT skip item FROM stock");
        assertRuleTexts(skip, SQLStandardParser.RULE_selectSkipClause);
        assertRuleTexts(skip, SQLStandardParser.RULE_selectList, "skipitem");
        var cache = parseCompleteSelect("SELECT sql_cache + 1 FROM stock");
        assertRuleTexts(cache, SQLStandardParser.RULE_selectMySqlModifier);
        assertRuleTexts(cache, SQLStandardParser.RULE_selectList, "sql_cache+1");
        var distinct = parseCompleteSelect("SELECT distinctrow.id FROM stock distinctrow");
        assertRuleTexts(distinct, SQLStandardParser.RULE_setQuantifier);
        assertRuleTexts(distinct, SQLStandardParser.RULE_selectList, "distinctrow.id");
    }

    @Test
    void keepsContextualSelectKeywordsAvailableAsNames() {
        for (String word : List.of("distinctrow", "sql_cache", "sql_calc_found_rows", "sql_no_cache")) {
            var projection = parseCompleteSelect("SELECT " + word + " FROM stock");
            assertRuleTexts(projection, SQLStandardParser.RULE_columnReference, word);
            assertRuleTexts(projection, SQLStandardParser.RULE_selectMySqlModifier);
            assertRuleTexts(projection, SQLStandardParser.RULE_distinctRowClause);

            var qualified = parseCompleteSelect("SELECT t." + word + " AS " + word + " FROM " + word + " t");
            assertRuleTexts(qualified, SQLStandardParser.RULE_columnReference, "t." + word);
            assertRuleTexts(qualified, SQLStandardParser.RULE_tableName, word);
        }

        assertRuleTexts(parseCompleteSelect("SELECT sql_cache_extra FROM stock"),
            SQLStandardParser.RULE_columnReference, "sql_cache_extra");
        assertRuleTexts(parseCompleteSelect("SELECT \"sql_cache\" FROM stock"),
            SQLStandardParser.RULE_columnReference, "\"sql_cache\"");
        assertRuleTexts(parseCompleteSelect("SELECT SQL_CACHE"), SQLStandardParser.RULE_columnReference, "SQL_CACHE");
        assertRuleTexts(parseCompleteSelect("SELECT SKIP sql_cache id FROM stock"),
            SQLStandardParser.RULE_selectPrefixBound, "sql_cache");
        assertRuleTexts(parseCompleteSelect("SELECT EXTRACT(sql_cache FROM ts) FROM stock"),
            SQLStandardParser.RULE_extractField, "sql_cache");
    }

    @Test
    void keepsContextualLockFileAndConflictKeywordsAvailableAsNames() {
        var select = parseCompleteSelect("""
            SELECT wait, nowait, skip, locked, share, outfile, dumpfile, analyse, conflict, duplicate
            FROM share conflict
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_columnReference,
            "wait", "nowait", "skip", "locked", "share", "outfile", "dumpfile", "analyse", "conflict", "duplicate");
        assertRuleTexts(select, SQLStandardParser.RULE_tableName, "share");
        assertRuleTexts(select, SQLStandardParser.RULE_correlationName, "conflict");
        assertRuleTexts(select, SQLStandardParser.RULE_selectSkipClause);
        assertRuleTexts(select, SQLStandardParser.RULE_queryLockClause);
    }

    @Test
    void keepsJdbcDateTimeMarkersAsOrdinaryIdentifiersOutsideEscapes() {
        var select = parseCompleteSelect("""
            SELECT d, t, ts, {d '2026-01-02'}, {T '12:30:01'}, {Ts '2026-01-02 12:30:01'} FROM items
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_columnReference, "d", "t", "ts");
        assertRuleTexts(select, SQLStandardParser.RULE_jdbcDatetimeEscape,
            "{d'2026-01-02'}", "{T'12:30:01'}", "{Ts'2026-01-02 12:30:01'}");
    }

    @Test
    void recognizesStreamingWindowGraceAndFinalEmission() {
        var tumbling = parseCompleteSelect("""
            SELECT id FROM events WINDOW TUMBLING (SIZE 5 MINUTES, GRACE PERIOD 2 MINUTES)
            WHERE active GROUP BY id EMIT FINAL
            """);
        assertRuleTexts(tumbling, SQLStandardParser.RULE_streamingWindowClause, "WINDOWTUMBLING(SIZE5MINUTES,GRACEPERIOD2MINUTES)");
        assertRuleTexts(tumbling, SQLStandardParser.RULE_streamingWindowGracePeriod, "GRACEPERIOD2MINUTES");
        assertRuleTexts(tumbling, SQLStandardParser.RULE_whereClause, "WHEREactive");
        assertRuleTexts(tumbling, SQLStandardParser.RULE_emitFinalMode, "FINAL");
        var session = parseCompleteSelect("SELECT id FROM events WINDOW SESSION (2 HOURS) EMIT CHANGES");
        assertRuleTexts(session, SQLStandardParser.RULE_streamingWindowClause, "WINDOWSESSION(2HOURS)");
        assertRuleTexts(session, SQLStandardParser.RULE_emitChangesClause, "EMITCHANGES");
        var hopping = parseCompleteSelect("SELECT id FROM events WINDOW HOPPING (SIZE 5 MINUTES, ADVANCE BY 1 MINUTE, GRACE PERIOD 0 SECONDS)");
        assertRuleTexts(hopping, SQLStandardParser.RULE_streamingWindowDuration, "5MINUTES", "1MINUTE", "0SECONDS");
        assertRuleTexts(parseCompleteSelect("SELECT 1 EMIT FINAL"), SQLStandardParser.RULE_emitChangesClause, "EMITFINAL");
        assertRuleTexts(parseCompleteSelect("SELECT id FROM events WINDOW tumbling AS (ORDER BY id)"),
            SQLStandardParser.RULE_streamingWindowClause);
    }

    @Test
    void recognizesSelectFileAndTemporaryTableDestinations() {
        var outfile = parseCompleteSelect("""
            SELECT id INTO OUTFILE 'stock.csv' CHARACTER SET utf8mb4
            FIELDS TERMINATED BY ',' OPTIONALLY ENCLOSED BY '"' ESCAPED BY '!'
            LINES STARTING BY '>' TERMINATED BY ';' FROM stock
            """);
        var projection = Assertions.assertInstanceOf(SQLStandardParser.QuerySpecificationContext.class,
            Trees.findAllRuleNodes(outfile, SQLStandardParser.RULE_querySpecification).iterator().next());
        Assertions.assertNotNull(projection.selectFileIntoClause());
        assertRuleTexts(outfile, SQLStandardParser.RULE_selectFileCharacterSet, "CHARACTERSETutf8mb4");
        assertRuleTexts(outfile, SQLStandardParser.RULE_selectFieldsTerminated, "TERMINATEDBY','");
        assertRuleTexts(outfile, SQLStandardParser.RULE_selectFieldsEnclosed, "OPTIONALLYENCLOSEDBY'\"'");
        assertRuleTexts(outfile, SQLStandardParser.RULE_selectFieldsEscaped, "ESCAPEDBY'!'");
        assertRuleTexts(outfile, SQLStandardParser.RULE_selectLinesStarting, "STARTINGBY'>'");
        assertRuleTexts(outfile, SQLStandardParser.RULE_selectLinesTerminated, "TERMINATEDBY';'");
        assertRuleTexts(outfile, SQLStandardParser.RULE_fromClause, "FROMstock");

        var dump = parseCompleteSelect("SELECT id FROM stock ORDER BY id INTO DUMPFILE 'stock.bin'");
        var select = dump.sqlQueryBody().explainableSqlQueryBody().directSqlDataStatement().selectStatement();
        Assertions.assertNotNull(select.selectFileIntoClause());
        assertRuleTexts(dump, SQLStandardParser.RULE_selectDumpfileTarget, "DUMPFILE'stock.bin'");
        assertRuleTexts(parseCompleteSelect("SELECT id FROM stock INTO TEMP staged_stock WITH NO LOG"),
            SQLStandardParser.RULE_selectTempIntoClause, "INTOTEMPstaged_stockWITHNOLOG");
        assertRuleTexts(parseCompleteSelect("SELECT id INTO outfile FROM stock"),
            SQLStandardParser.RULE_selectIntoClause, "INTOoutfile");
    }

    @Test
    void recognizesProcedureAnalyseAfterRowLimiting() {
        var tree = parseCompleteSelect("SELECT id FROM stock ORDER BY id LIMIT 2 PROCEDURE ANALYSE(10, 1000)");
        assertRuleTexts(tree, SQLStandardParser.RULE_limitClause, "LIMIT2");
        assertRuleTexts(tree, SQLStandardParser.RULE_procedureAnalyseClause, "PROCEDUREANALYSE(10,1000)");
        assertRuleTexts(parseCompleteSelect("SELECT id FROM stock PROCEDURE ANALYSE()"),
            SQLStandardParser.RULE_procedureAnalyseClause, "PROCEDUREANALYSE()");
    }

    @Test
    void recognizesSnowflakeTemporalSourcesBeforeTheirAliases() {
        var tree = parseCompleteSelect("""
            SELECT old_t.id, new_t.id
            FROM snapshots BEFORE(STATEMENT => 'query-id') AS old_t
            FULL OUTER JOIN snapshots AT(OFFSET => -60 * 5) AS new_t ON old_t.id = new_t.id
            """);
        var sources = List.copyOf(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_nonjoinedTableReference));
        Assertions.assertEquals(2, sources.size());
        var previous = Assertions.assertInstanceOf(SQLStandardParser.NonjoinedTableReferenceContext.class, sources.getFirst());
        var current = Assertions.assertInstanceOf(SQLStandardParser.NonjoinedTableReferenceContext.class, sources.getLast());
        Assertions.assertEquals("BEFORE(STATEMENT=>'query-id')", previous.tableTemporalBeforeAlias().getText());
        Assertions.assertEquals("ASold_t", previous.correlationSpecification().getText());
        Assertions.assertEquals("AT(OFFSET=>-60*5)", current.tableTemporalBeforeAlias().getText());
        Assertions.assertEquals("ASnew_t", current.correlationSpecification().getText());
        assertRuleTexts(tree, SQLStandardParser.RULE_joinCondition, "ONold_t.id=new_t.id");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableReferenceHints);

        var changes = parseCompleteSelect("""
            SELECT * FROM snapshots CHANGES(INFORMATION => APPEND_ONLY)
            AT(TIMESTAMP => $ts1) END(TIMESTAMP => $ts2)
            """);
        assertRuleTexts(changes, SQLStandardParser.RULE_snowflakeTimeTravelStart, "AT(TIMESTAMP=>$ts1)");
        assertRuleTexts(changes, SQLStandardParser.RULE_snowflakeTimeTravelEnd, "END(TIMESTAMP=>$ts2)");
        assertRuleTexts(changes, SQLStandardParser.RULE_snowflakeTemporalVariable, "$ts1", "$ts2");
        assertRuleTexts(changes, SQLStandardParser.RULE_tableReferenceHints);
    }

    @Test
    void recognizesVersionedMergeSourcesAndBigQuerySystemTime() {
        var merge = parseCompleteSelect("""
            MERGE INTO target_table AS t USING source_table VERSION AS OF 5 AS s
            ON t.id = s.id WHEN MATCHED THEN UPDATE SET t.value = s.value
            """);
        var using = Trees.findAllRuleNodes(merge, SQLStandardParser.RULE_mergeUsing).iterator().next();
        assertRuleTexts(using, SQLStandardParser.RULE_databricksVersionAsOf, "VERSIONASOF5");
        assertRuleTexts(using, SQLStandardParser.RULE_tableReferenceHints);

        var correlated = parseCompleteSelect("""
            SELECT o.id FROM orders AS o
            WHERE o.id IN (SELECT i.id FROM snapshots AS i FOR SYSTEM_TIME AS OF o.snapshot_time)
            """);
        var tables = List.copyOf(Trees.findAllRuleNodes(correlated, SQLStandardParser.RULE_nonjoinedTableReference));
        Assertions.assertEquals(2, tables.size());
        assertRuleTexts(tables.getFirst(), SQLStandardParser.RULE_bigQuerySystemTimeAsOf);
        assertRuleTexts(tables.getLast(), SQLStandardParser.RULE_bigQuerySystemTimeAsOf, "FORSYSTEM_TIMEASOFo.snapshot_time");
        assertRuleTexts(tables.getLast(), SQLStandardParser.RULE_correlationSpecification, "ASi");
        assertRuleTexts(tables.getLast(), SQLStandardParser.RULE_tableReferenceHints);

        var alias = parseCompleteSelect("SELECT changes.cols FROM snapshots changes(cols)");
        assertRuleTexts(alias, SQLStandardParser.RULE_correlationSpecification, "changes(cols)");
        assertRuleTexts(alias, SQLStandardParser.RULE_tableTemporalBeforeAlias);
        var lock = parseCompleteSelect("SELECT id FROM snapshots FOR UPDATE");
        assertRuleTexts(lock, SQLStandardParser.RULE_bigQuerySystemTimeAsOf);
        assertRuleTexts(lock, SQLStandardParser.RULE_queryLockClause, "FORUPDATE");
    }

    @Test
    void recognizesViewModifiersCommentsAndStorage() {
        var secure = parseCompleteSelect("""
            CREATE OR REPLACE SECURE VIEW app.v (id COMMENT 'identifier', label)
            COMMENT = 'report' AS SELECT 1, 'x'
            """);
        assertRuleTexts(secure, SQLStandardParser.RULE_viewSecureModifier, "SECURE");
        assertRuleTexts(secure, SQLStandardParser.RULE_viewColumnWithComment, "idCOMMENT'identifier'");
        assertRuleTexts(secure, SQLStandardParser.RULE_viewComment, "COMMENT='report'");
        assertRuleTexts(parseCompleteSelect("CREATE OR REPLACE NO FORCE VIEW app.v AS SELECT 1"),
            SQLStandardParser.RULE_viewForceOption, "NOFORCE");

        var temp = parseCompleteSelect("CREATE TEMP VIEW v WITH (security_invoker = TRUE) AS SELECT 1");
        assertRuleTexts(temp, SQLStandardParser.RULE_viewTemporaryModifier, "TEMP");
        assertRuleTexts(temp, SQLStandardParser.RULE_viewOption, "security_invoker=TRUE");
        var materialized = parseCompleteSelect("""
            CREATE MATERIALIZED VIEW IF NOT EXISTS app.mv BACKUP NO AUTO REFRESH YES
            USING heap WITH (fillfactor = 70) TABLESPACE fast AS SELECT 1 WITH NO DATA
            """);
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewBackupOption, "BACKUPNO");
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewAutoRefreshOption, "AUTOREFRESHYES");
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewAccessMethod, "USINGheap");
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewStorageParameters, "WITH(fillfactor=70)");
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewTablespace, "TABLESPACEfast");
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewDataClause, "WITHNODATA");

        var recursive = parseCompleteSelect("CREATE RECURSIVE VIEW levels (n) AS SELECT 1 UNION ALL SELECT n + 1 FROM levels");
        assertRuleTexts(recursive, SQLStandardParser.RULE_viewColumnList, "n");
        assertRuleTexts(recursive, SQLStandardParser.RULE_unionTerm, "UNIONALLSELECTn+1FROMlevels");
        for (String editing : List.of(
            "CREATE RECURSIVE VIEW levels AS SELECT 1",
            "CREATE RECURSIVE MATERIALIZED VIEW levels (n) AS SELECT 1",
            "CREATE VIEW v USING heap AS SELECT 1"
        )) {
            assertRuleTexts(parseCompleteSelect(editing), SQLStandardParser.RULE_createViewStatement, editing.replace(" ", ""));
        }
    }

    @Test
    void recognizesAlterColumnChangeModifyAndExistenceClauses() {
        var change = parseCompleteSelect("ALTER TABLE stock CHANGE COLUMN IF EXISTS old_label label VARCHAR(100) NOT NULL AFTER id");
        assertRuleTexts(change, SQLStandardParser.RULE_changeColumnDefinition, "CHANGECOLUMNIFEXISTSold_labellabelVARCHAR(100)NOTNULLAFTERid");
        assertRuleTexts(change, SQLStandardParser.RULE_alterTypedColumnSpec, "labelVARCHAR(100)NOTNULLAFTERid");
        assertRuleTexts(change, SQLStandardParser.RULE_alterColumnPosition, "AFTERid");
        var modify = parseCompleteSelect("ALTER TABLE stock MODIFY (label NOT NULL, quantity BIGINT)");
        assertRuleTexts(modify, SQLStandardParser.RULE_modifyColumnSpec, "labelNOTNULL", "quantityBIGINT");
        assertRuleTexts(parseCompleteSelect("ALTER TABLE stock MODIFY COLUMN quantity BIGINT NOT NULL FIRST"),
            SQLStandardParser.RULE_alterColumnPosition, "FIRST");
        var actions = parseCompleteSelect("ALTER TABLE stock ADD COLUMN IF NOT EXISTS live BOOLEAN, ALTER COLUMN IF EXISTS live SET DEFAULT TRUE");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterColumnExistence, "IFNOTEXISTS", "IFEXISTS");
        assertRuleTexts(actions, SQLStandardParser.RULE_addColumnDefinition, "ADDCOLUMNIFNOTEXISTSliveBOOLEAN");
        assertRuleTexts(actions, SQLStandardParser.RULE_alterColumnDefinition, "ALTERCOLUMNIFEXISTSliveSETDEFAULTTRUE");
    }

    @Test
    void recognizesTopLevelTsqlConditionalsAndBareExecuteArguments() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        var branch = parseCompleteSelect(makeParser("IF 1 = 1 BEGIN SELECT 1 END ELSE SELECT 2", tsql));
        assertRuleTexts(branch, SQLStandardParser.RULE_topLevelTsqlIf, "IF1=1BEGINSELECT1ENDELSESELECT2");
        assertRuleTexts(branch, SQLStandardParser.RULE_nativeProceduralCondition, "1=1");
        assertRuleTexts(branch, SQLStandardParser.RULE_selectStatement, "SELECT1", "SELECT2");
        assertNotAcceptedWithoutRecovery(makeParser("IF 1 = 1 SELECT 1 ELSE SELECT 2"), "non-T-SQL top-level IF");

        var execute = parseCompleteSelect(makeParser("EXEC dbo.calculate @input = 1, @result = @answer OUTPUT", tsql));
        assertRuleTexts(execute, SQLStandardParser.RULE_executeArgument, "@input=1", "@result=@answerOUTPUT");
        assertRuleTexts(execute, SQLStandardParser.RULE_executeOutputMode, "OUTPUT");
        assertRuleTexts(parseCompleteSelect("CALL calculate(1)"), SQLStandardParser.RULE_callStatementParams, "(1)");
    }

    @Test
    void recognizesBareCallBindsAsStatementArguments() {
        var parameters = createCallParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC);
        for (String name : List.of(
            "recount_lane", "dispatch.recount_lane", "east.routing.dispatch.recount_lane",
            "\"dispatch.ops\".\"recount_lane\"", "[dispatch].[recount_lane]"
        )) {
            var tree = parseCompleteSelect(makeParser("CALL " + name + " :lane_no, :shift_no", parameters));
            var call = tree.sqlQueryBody().explainableSqlQueryBody().callStatement();
            Assertions.assertEquals(name, call.qualifiedName().getText());
            Assertions.assertEquals(tree.getText(), call.getText());
            var arguments = call.executeArgumentList();
            assertRuleTexts(arguments, SQLStandardParser.RULE_executeArgument, ":lane_no", ":shift_no");
            assertRuleTexts(arguments, SQLStandardParser.RULE_namedParameter, ":lane_no", ":shift_no");
            assertRuleTexts(parseCompleteSelect(makeParser("CALL " + name + " (:lane_no, 37)", parameters)),
                SQLStandardParser.RULE_callStatementParams, "(:lane_no,37)");
        }
        assertRuleTexts(parseCompleteSelect("CALL dispatch.recount_lane"), SQLStandardParser.RULE_callStatementParams);
        assertRuleTexts(parseCompleteSelect("CALL dispatch.recount_lane()"), SQLStandardParser.RULE_callStatementParams, "()");
        assertRuleTexts(parseCompleteSelect("CALL dispatch.recount_lane("), SQLStandardParser.RULE_callStatementParams, "(");

        var parser = makeParser("CALL dispatch.recount_lane ?; SELECT 1", parameters);
        var script = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), () -> script.toStringTree(parser));
        assertRuleTexts(script, SQLStandardParser.RULE_executeArgumentList, "?");
        assertRuleTexts(script, SQLStandardParser.RULE_selectStatement, "SELECT1");

        for (String invalid : List.of(
            "CALL dispatch.recount_lane :lane_no,",
            "CALL :lane_no"
        )) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid, parameters), invalid);
        }
    }

    @Test
    void ownsBareCallExpressionsOutputBindsAndOmittedSchema() {
        var parameters = createCallParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC);
        var tree = parseCompleteSelect(makeParser(
            "CALL routing..recount_lane 37, lower('X'), :lane_no + 1, :shift_no OUT", parameters));
        var call = tree.sqlQueryBody().explainableSqlQueryBody().callStatement();
        Assertions.assertEquals("routing..recount_lane", call.callOmittedSchemaName().getText());
        assertRuleTexts(call, SQLStandardParser.RULE_executeArgument, "37", "lower('X')", ":lane_no+1", ":shift_noOUT");
        assertRuleTexts(call, SQLStandardParser.RULE_executeOutputMode, "OUT");
        String invalid = "CALL dispatch.recount_lane 37 OUT";
        assertNotAcceptedWithoutRecovery(makeParser(invalid, parameters), invalid);
    }

    @Test
    void validatesTsqlExecuteOutputOperands() {
        var parameters = createCallParameters(SQLDialectFeatures.ProceduralSyntaxFamily.TSQL);
        var tree = parseCompleteSelect(makeParser("""
            EXEC dispatch.recount_lane @last_lane OUTPUT, @lane = @saved OUTPUT, :lane_no OUTPUT,
                 ? OUT, @shift = :shift_no OUTPUT, @next = ? OUT, @input = 37
            """, parameters));
        var call = tree.sqlQueryBody().explainableSqlQueryBody().callStatement();
        Assertions.assertEquals(tree.getText(), call.getText());
        assertRuleTexts(call, SQLStandardParser.RULE_executeArgument,
            "@last_laneOUTPUT", "@lane=@savedOUTPUT", ":lane_noOUTPUT", "?OUT", "@shift=:shift_noOUTPUT", "@next=?OUT", "@input=37");
        assertRuleTexts(call, SQLStandardParser.RULE_rowValueConstructorElement, "@last_lane", "@saved", ":lane_no", "?", ":shift_no", "?", "37");
        assertRuleTexts(call, SQLStandardParser.RULE_executeOutputMode, "OUTPUT", "OUTPUT", "OUTPUT", "OUT", "OUTPUT", "OUT");

        for (String operand : List.of("37 OUTPUT", "'closed' OUT", "lane_no OUTPUT", "@lane = 37 OUTPUT",
            "@lane = @saved + 1 OUTPUT", "@lane OUTPUT OUTPUT")) {
            String invalid = "EXEC dispatch.recount_lane " + operand;
            assertNotAcceptedWithoutRecovery(makeParser(invalid, parameters), invalid);
        }
    }

    @Test
    void recognizesTsqlDeclarationsAndTableVariableReturns() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        for (String declaration : List.of("@amount AS INT = 2", "amount INT", "amount AS INT", "@amount AS")) {
            String sql = "DECLARE " + declaration;
            var scalar = parseWithSameStructure(sql, makeParser(sql, tsql));
            assertRuleTexts(scalar, SQLStandardParser.RULE_variableDeclaration, declaration.replace(" ", ""));
        }
        String tableSql = "DECLARE @results AS TABLE (id INT)";
        var table = parseWithSameStructure(tableSql, makeParser(tableSql, tsql));
        assertRuleTexts(table, SQLStandardParser.RULE_localRelationDeclaration, "DECLARE@resultsASTABLE(idINT)");
        assertRuleTexts(table, SQLStandardParser.RULE_variableDeclaration);
        String blockSql = "BEGIN DECLARE amount AS INT; DECLARE pending AS; END";
        var block = parseWithSameStructure(blockSql, makeParser(blockSql, tsql));
        assertRuleTexts(block, SQLStandardParser.RULE_localTypedVariable, "amountASINT", "pendingAS");
        var routine = parseCompleteSelect(makeParser("""
            CREATE FUNCTION dbo.make_rows() RETURNS @results TABLE (id INT NOT NULL)
            AS BEGIN RETURN; END
            """, tsql));
        assertRuleTexts(routine, SQLStandardParser.RULE_routineTableReturnDefinition, "@resultsTABLE(idINTNOTNULL)");
        assertRuleTexts(routine, SQLStandardParser.RULE_columnConstraintNotNull, "NOTNULL");
    }

    @Test
    void recognizesTsqlInlineTableReturnsWithoutAColumnDeclaration() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        for (String head : List.of("CREATE", "ALTER", "CREATE OR ALTER")) {
            var statement = parseCompleteSelect(makeParser(
                head + " FUNCTION dbo.current_stock() RETURNS TABLE AS RETURN (SELECT 1 AS sku)", tsql));
            assertRuleTexts(statement, SQLStandardParser.RULE_routineReturnClause, "RETURNSTABLE");
            assertRuleTexts(statement, SQLStandardParser.RULE_routineInlineTableReturn, "TABLE");
            assertRuleTexts(statement, SQLStandardParser.RULE_routineTableReturnDefinition);
            assertRuleTexts(statement, SQLStandardParser.RULE_ddlStatementTail);
        }
        var declared = parseCompleteSelect("CREATE FUNCTION lookup() RETURNS TABLE (sku INT) AS 'select 1'");
        assertRuleTexts(declared, SQLStandardParser.RULE_routineResultList, "(skuINT)");
        assertRuleTexts(declared, SQLStandardParser.RULE_routineInlineTableReturn);
    }

    @Test
    void ownsOracleExceptionAlternativesAndHandlers() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsOracleBlockStatements() {
                return true;
            }
        };
        var block = parseCompleteSelect(makeTypedLiteralParser("""
            BEGIN NULL;
            EXCEPTION
                WHEN app.retry_error OR invalid_state THEN log_failure;
                WHEN OTHERS THEN NULL;
            END
            """, features));
        assertRuleTexts(block, SQLStandardParser.RULE_oracleExceptionName, "app.retry_error", "invalid_state", "OTHERS");
        assertRuleTexts(block, SQLStandardParser.RULE_oracleExceptionHandler,
            "WHENapp.retry_errorORinvalid_stateTHENlog_failure;", "WHENOTHERSTHENNULL;");
        assertRuleTexts(block, SQLStandardParser.RULE_oracleBlockImplicitCall, "log_failure");
        assertRuleTexts(block, SQLStandardParser.RULE_proceduralCondition);

        var postgres = parseCompleteSelect("BEGIN SELECT 1; EXCEPTION WHEN SQLSTATE '22000' THEN SELECT 2; END");
        assertRuleTexts(postgres, SQLStandardParser.RULE_proceduralCondition, "SQLSTATE'22000'");
        assertRuleTexts(postgres, SQLStandardParser.RULE_oracleExceptionHandler);
    }

    @Test
    void recognizesOracleBlockDeclarationsAssignmentsAndCalls() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsOracleBlockStatements() {
                return true;
            }
        };
        var block = parseCompleteSelect(makeTypedLiteralParser("""
            DECLARE base CONSTANT NUMBER NOT NULL := 3;
                    amount NUMBER NOT NULL DEFAULT 0;
            BEGIN
                amount := base + 1;
                inventory.record_amount(amount);
                inventory.flush;
                NULL;
            END
            """, features));
        assertRuleTexts(block, SQLStandardParser.RULE_oracleRestrictedVariableDeclaration,
            "baseCONSTANTNUMBERNOTNULL:=3", "amountNUMBERNOTNULLDEFAULT0");
        assertRuleTexts(block, SQLStandardParser.RULE_oracleBlockAssignment, "amount:=base+1");
        assertRuleTexts(block, SQLStandardParser.RULE_oracleBlockImplicitCall, "inventory.record_amount(amount)", "inventory.flush");
        assertRuleTexts(block, SQLStandardParser.RULE_oracleBlockNullStatement, "NULL");
        assertNotAcceptedWithoutRecovery(makeTypedLiteralParser(
            "DECLARE base CONSTANT NUMBER; BEGIN NULL; END", features), "Oracle constant without an initializer");
        var generic = parseCompleteSelect("DECLARE base CONSTANT NUMBER := 3; BEGIN base := 4; NULL; vendor_action; END");
        assertRuleTexts(generic, SQLStandardParser.RULE_oracleRestrictedVariableDeclaration, "baseCONSTANTNUMBER:=3");
        assertRuleTexts(generic, SQLStandardParser.RULE_oracleBlockAssignment, "base:=4");
        assertRuleTexts(generic, SQLStandardParser.RULE_oracleBlockNullStatement, "NULL");
        assertRuleTexts(generic, SQLStandardParser.RULE_oracleBlockImplicitCall);
        assertRuleTexts(generic, SQLStandardParser.RULE_proceduralStatementTokens, "vendor_action");
    }

    @Test
    void recognizesOracleHierarchyAndSiblingOrder() {
        var features = vendorExpressionFeatures(VendorExpressionSyntax.ORACLE_OPERATORS);
        var tree = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT id FROM staff WHERE active = 1 START WITH parent_id IS NULL
            CONNECT BY NOCYCLE PRIOR id = parent_id ORDER SIBLINGS BY id
            """, features));
        assertRuleTexts(tree, SQLStandardParser.RULE_whereClause, "WHEREactive=1");
        assertRuleTexts(tree, SQLStandardParser.RULE_oracleStartWithClause, "STARTWITHparent_idISNULL");
        assertRuleTexts(tree, SQLStandardParser.RULE_oracleConnectByClause, "CONNECTBYNOCYCLEPRIORid=parent_id");
        assertRuleTexts(tree, SQLStandardParser.RULE_oracleConnectNoCycle, "NOCYCLE");
        assertRuleTexts(tree, SQLStandardParser.RULE_orderByClause, "ORDERSIBLINGSBYid");
        var reverse = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT id FROM staff CONNECT BY PRIOR id = parent_id START WITH parent_id IS NULL
            """, features));
        assertRuleTexts(reverse, SQLStandardParser.RULE_oracleHierarchyClause, "CONNECTBYPRIORid=parent_idSTARTWITHparent_idISNULL");
        var ordinary = parseCompleteSelect("SELECT connect.id FROM staff connect");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_oracleHierarchyClause);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_correlationSpecification, "connect");
    }

    @Test
    void recognizesBareFromQueriesWithJoinsAndCtes() {
        var joined = parseCompleteSelect("FROM stock s JOIN tags t ON s.id = t.id");
        assertRuleTexts(joined, SQLStandardParser.RULE_fromFirstQuery, "FROMstocksJOINtagstONs.id=t.id");
        assertRuleTexts(joined, SQLStandardParser.RULE_joinCondition, "ONs.id=t.id");
        assertRuleTexts(joined, SQLStandardParser.RULE_selectList);
        var with = parseCompleteSelect("WITH q AS (FROM stock) FROM q AS copied");
        assertRuleTexts(with, SQLStandardParser.RULE_fromFirstQuery, "FROMstock", "FROMqAScopied");
        assertRuleTexts(with, SQLStandardParser.RULE_correlationSpecification, "AScopied");
        assertNotAcceptedWithoutRecovery(makeParser("FROM stock WHERE id > 0"), "FROM without a pipe cannot own WHERE");
    }

    @Test
    void recognizesWhereAndSelectPipelineStages() {
        var from = parseCompleteSelect(
            "FROM stock qualify |> WHERE qualify.id > 0 |> SELECT DISTINCT qualify.id preferring |> WHERE preferring > 1"
        );
        assertRuleTexts(from, SQLStandardParser.RULE_fromFirstQuery, "FROMstockqualify");
        assertRuleTexts(from, SQLStandardParser.RULE_correlationSpecification, "qualify");
        assertRuleTexts(from, SQLStandardParser.RULE_pipeWhereStage, "|>WHEREqualify.id>0", "|>WHEREpreferring>1");
        assertRuleTexts(from, SQLStandardParser.RULE_pipeSelectStage, "|>SELECTDISTINCTqualify.idpreferring");
        assertRuleTexts(from, SQLStandardParser.RULE_asClause, "preferring");

        var select = parseCompleteSelect(
            "SELECT 1 AS id |> WHERE id > 0 |> SELECT ALL id ORDER BY id FETCH FIRST 2 ROWS ONLY"
        );
        var pipeline = Trees.findAllRuleNodes(select, SQLStandardParser.RULE_queryPipeline).iterator().next();
        var tail = Trees.findAllRuleNodes(select, SQLStandardParser.RULE_queryResultTail).iterator().next();
        Assertions.assertInstanceOf(SQLStandardParser.QueryExpressionContext.class, pipeline.getParent());
        Assertions.assertSame(pipeline.getParent(), tail.getParent());
        assertRuleTexts(pipeline, SQLStandardParser.RULE_querySpecification, "SELECT1ASid");
        assertRuleTexts(pipeline, SQLStandardParser.RULE_pipeSelectStage, "|>SELECTALLid");
        assertRuleTexts(tail, SQLStandardParser.RULE_orderByClause, "ORDERBYid");
        assertRuleTexts(tail, SQLStandardParser.RULE_fetchClause, "FETCHFIRST2ROWSONLY");

        var ordinary = parseCompleteSelect("SELECT 1 AS id ORDER BY id FETCH FIRST 2 ROWS ONLY");
        var ordinaryExpression = Trees.findAllRuleNodes(ordinary, SQLStandardParser.RULE_queryExpression).iterator().next();
        Assertions.assertInstanceOf(SQLStandardParser.NonJoinQueryTermContext.class, ordinaryExpression.getChild(0));
        Assertions.assertInstanceOf(SQLStandardParser.QueryResultTailContext.class, ordinaryExpression.getChild(1));

        var values = parseCompleteSelect("VALUES (1), (2) |> SELECT *");
        assertRuleTexts(values, SQLStandardParser.RULE_tableValueConstructor, "VALUES(1),(2)");
        assertRuleTexts(values, SQLStandardParser.RULE_pipeSelectStage, "|>SELECT*");
    }

    @Test
    void preservesPipeBoundariesAndRequiresStagePayloads() {
        var lexer = new SQLStandardLexer(CharStreams.fromString("|> |>> | 2 || | >"));
        Assertions.assertEquals(List.of(
            SQLStandardLexer.PipeArrow, SQLStandardLexer.PostgreSQLRangeGeometryOperator, SQLStandardLexer.VerticalBar,
            SQLStandardLexer.UnsignedInteger, SQLStandardLexer.ConcatenationOperator,
            SQLStandardLexer.VerticalBar, SQLStandardLexer.GreaterThanOperator
        ), lexer.getAllTokens().stream().filter(token -> token.getChannel() == Token.DEFAULT_CHANNEL).map(Token::getType).toList());

        var select = parseCompleteSelect("SELECT 1 | 2 AS bits, 'a'||'b' AS label |> WHERE bits > 0 |> SELECT label");
        assertRuleTexts(select, SQLStandardParser.RULE_bitwiseOperation, "|2");
        assertRuleTexts(select, SQLStandardParser.RULE_concatenationOperation, "||'b'");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeWhereStage, "|>WHEREbits>0");

        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsClickHouseSelectModifiers() {
                return true;
            }
        };
        var prewhereAlias = parseCompleteSelect(makeTypedLiteralParser("FROM stock prewhere |> SELECT prewhere.id", features));
        assertRuleTexts(prewhereAlias, SQLStandardParser.RULE_correlationSpecification, "prewhere");
        var prewhereClause = parseCompleteSelect(makeTypedLiteralParser(
            "SELECT id FROM stock PREWHERE id > 0 |> SELECT id", features
        ));
        assertRuleTexts(prewhereClause, SQLStandardParser.RULE_clickHousePrewhereClause, "PREWHEREid>0");
        assertRuleTexts(prewhereClause, SQLStandardParser.RULE_correlationSpecification);

        for (String invalid : List.of(
            "FROM stock | > SELECT id",
            "FROM stock |> WHERE |> SELECT id",
            "FROM stock |> SELECT",
            "FROM stock |> SELECT DISTINCT",
            "FROM stock |> SELECT id, |> WHERE id > 0",
            "FROM stock |> SELECT id QUALIFY id > 0"
        )) {
            assertNotAcceptedWithoutRecovery(makeParser(invalid), invalid);
        }
    }

    @Test
    void distinguishesPipelineSortAndLimitFromTheOuterTail() {
        var select = parseCompleteSelect("""
            SELECT 1 AS id |> SELECT id AS kept |> ORDER BY kept DESC
            |> LIMIT 2 OFFSET 1 |> WHERE kept > 0 ORDER BY kept FETCH FIRST 1 ROW ONLY
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_pipeOrderStage, "|>ORDERBYkeptDESC");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeLimitStage, "|>LIMIT2OFFSET1");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeWhereStage, "|>WHEREkept>0");
        assertRuleTexts(select, SQLStandardParser.RULE_queryResultTail, "ORDERBYkeptFETCHFIRST1ROWONLY");
        assertNotAcceptedWithoutRecovery(makeParser("SELECT 1 |> LIMIT |> SELECT 2"), "missing pipe limit");
    }

    @Test
    void recognizesParenthesizedPipelineSeedsAndAliasStages() {
        var select = parseCompleteSelect("""
            (SELECT 1 AS id UNION ALL SELECT 2) original
            |> WHERE original.id > 0 |> AS renamed (kept) |> SELECT renamed.kept
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_pipeParenthesizedSeed, "(SELECT1ASidUNIONALLSELECT2)original");
        assertRuleTexts(select, SQLStandardParser.RULE_correlationSpecification, "original");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeAliasStage, "|>ASrenamed(kept)");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeSelectStage, "|>SELECTrenamed.kept");
        var ordinary = parseCompleteSelect("(SELECT 1) UNION ALL SELECT 2");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_pipeParenthesizedSeed);
        var nested = parseCompleteSelect("SELECT x.id FROM (SELECT 1 AS id |> WHERE id > 0) x");
        assertRuleTexts(nested, SQLStandardParser.RULE_queryPipeline, "SELECT1ASid|>WHEREid>0");
    }

    @Test
    void recognizesPipeJoinSetCallSamplingAndPivotOperators() {
        var select = parseCompleteSelect("""
            FROM stock |> JOIN tags ON stock.id = tags.id
            |> UNION ALL BY NAME (SELECT 1 AS id), (SELECT 2 AS id)
            |> CALL expand_ids(1) AS expanded |> TABLESAMPLE SYSTEM (20 PERCENT)
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_pipeJoinStage, "|>JOINtagsONstock.id=tags.id");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeSetOperationStage, "|>UNIONALLBYNAME(SELECT1ASid),(SELECT2ASid)");
        assertRuleTexts(select, SQLStandardParser.RULE_correspondingSpec, "BYNAME");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeCallStage, "|>CALLexpand_ids(1)ASexpanded");
        assertRuleTexts(select, SQLStandardParser.RULE_pipeSampleStage, "|>TABLESAMPLESYSTEM(20PERCENT)");
        var pivot = parseCompleteSelect("""
            FROM stock |> PIVOT (COUNT(id) FOR category IN ('x', 'y')) AS p
            |> UNPIVOT (amount FOR category IN (x, y)) AS u
            """);
        assertRuleTexts(pivot, SQLStandardParser.RULE_pipePivotStage, "|>PIVOT(COUNT(id)FORcategoryIN('x','y'))ASp");
        assertRuleTexts(pivot, SQLStandardParser.RULE_pipeUnpivotStage, "|>UNPIVOT(amountFORcategoryIN(x,y))ASu");
        assertNotAcceptedWithoutRecovery(makeParser("FROM stock |> JOIN"), "missing pipe join source");
    }

    @Test
    void recognizesScopedMysqlIndexHintsAndSqlServerTableHints() {
        var mysql = parseCompleteSelect("""
            SELECT s.id FROM stock s USE INDEX FOR JOIN (idx_join) IGNORE KEY FOR GROUP BY (idx_group)
            FORCE INDEX FOR ORDER BY (idx_sort) WHERE s.id > 0 ORDER BY s.id
            """);
        assertRuleTexts(mysql, SQLStandardParser.RULE_mysqlIndexHintScope, "FORJOIN", "FORGROUPBY", "FORORDERBY");
        assertRuleTexts(mysql, SQLStandardParser.RULE_mysqlIndexHintName, "idx_join", "idx_group", "idx_sort");
        assertRuleTexts(mysql, SQLStandardParser.RULE_orderByClause, "ORDERBYs.id");
        var sqlServer = parseCompleteSelect("""
            SELECT s.id FROM stock AS s WITH (NOLOCK, INDEX (idx_stock)) JOIN tags t ON s.id = t.id
            """);
        assertRuleTexts(sqlServer, SQLStandardParser.RULE_sqlServerTableHint, "NOLOCK", "INDEX(idx_stock)");
        assertRuleTexts(sqlServer, SQLStandardParser.RULE_joinCondition, "ONs.id=t.id");
        var ordinary = parseCompleteSelect("SELECT nolock.id FROM stock nolock");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_sqlServerTableHints);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_correlationSpecification, "nolock");
    }

    @Test
    void recognizesReferentialActionsAndUniqueConstraintOptions() {
        var foreign = parseCompleteSelect("""
            CREATE TABLE entry (
                number INT DEFAULT ON NULL 1 NOT NULL,
                CONSTRAINT fk FOREIGN KEY (number) REFERENCES main (id) MATCH SIMPLE
                    ON UPDATE RESTRICT ON DELETE SET NULL DEFERRABLE INITIALLY DEFERRED
            )
            """);
        assertRuleTexts(foreign, SQLStandardParser.RULE_defaultOnNull, "ONNULL");
        assertRuleTexts(foreign, SQLStandardParser.RULE_matchType, "SIMPLE");
        assertRuleTexts(foreign, SQLStandardParser.RULE_referentialAction, "RESTRICT", "SETNULL");
        assertRuleTexts(foreign, SQLStandardParser.RULE_tableConstraintDeferrability, "DEFERRABLE");
        assertRuleTexts(foreign, SQLStandardParser.RULE_constraintCheckTime, "INITIALLYDEFERRED");
        var unique = parseCompleteSelect("""
            CREATE TABLE entry (
                id INT UNIQUE NULLS DISTINCT, payload INT, code INT,
                CONSTRAINT uq UNIQUE NULLS NOT DISTINCT (code) INCLUDE (payload)
                    WITH (fillfactor = 70) USING INDEX TABLESPACE fast NOT DEFERRABLE
            )
            """);
        assertRuleTexts(unique, SQLStandardParser.RULE_uniqueConstraintNulls, "NULLSDISTINCT", "NULLSNOTDISTINCT");
        assertRuleTexts(unique, SQLStandardParser.RULE_uniqueConstraintIndexOptions,
            "INCLUDE(payload)WITH(fillfactor=70)USINGINDEXTABLESPACEfast");
        assertRuleTexts(unique, SQLStandardParser.RULE_tableConstraintDeferrability, "NOTDEFERRABLE");
    }

    @Test
    void recognizesColumnIdentityDefinitionsAndAlterations() {
        var create = parseCompleteSelect("""
            CREATE TABLE stock (id BIGINT GENERATED BY DEFAULT AS IDENTITY (START WITH 10 INCREMENT BY 2 NO CYCLE),
                legacy_id BIGINT SERIAL DEFAULT VALUE, serial SERIAL)
            """);
        assertRuleTexts(create, SQLStandardParser.RULE_columnIdentityDefinition,
            "GENERATEDBYDEFAULTASIDENTITY(STARTWITH10INCREMENTBY2NOCYCLE)");
        assertRuleTexts(create, SQLStandardParser.RULE_sequenceOption, "STARTWITH10", "INCREMENTBY2", "NOCYCLE");
        assertRuleTexts(create, SQLStandardParser.RULE_columnSerialDefault, "SERIALDEFAULTVALUE");
        var alter = parseCompleteSelect("""
            ALTER TABLE stock ALTER COLUMN id ADD GENERATED ALWAYS AS IDENTITY,
                ALTER COLUMN id SET GENERATED BY DEFAULT SET INCREMENT BY 4 RESTART WITH -2,
                ALTER COLUMN legacy_id DROP IDENTITY IF EXISTS
            """);
        assertRuleTexts(alter, SQLStandardParser.RULE_addColumnIdentity, "ADDGENERATEDALWAYSASIDENTITY");
        assertRuleTexts(alter, SQLStandardParser.RULE_setColumnIdentityGeneration, "SETGENERATEDBYDEFAULT");
        assertRuleTexts(alter, SQLStandardParser.RULE_setColumnIdentityOption, "SETINCREMENTBY4");
        assertRuleTexts(alter, SQLStandardParser.RULE_restartColumnIdentity, "RESTARTWITH-2");
        assertRuleTexts(alter, SQLStandardParser.RULE_dropColumnIdentity, "DROPIDENTITYIFEXISTS");
    }

    @Test
    void recognizesIndexClusteringNullFilteringAndOnlineOptions() {
        var clustered = parseCompleteSelect("CREATE UNIQUE CLUSTERED INDEX ids ON stock (id)");
        assertRuleTexts(clustered, SQLStandardParser.RULE_createIndexClustering, "CLUSTERED");
        assertRuleTexts(clustered, SQLStandardParser.RULE_createIndexKey, "id");
        var filtered = parseCompleteSelect("CREATE NULL_FILTERED INDEX filtered_keys ON stock (id)");
        assertRuleTexts(filtered, SQLStandardParser.RULE_createIndexNullFilter, "NULL_FILTERED");
        var create = parseCompleteSelect("CREATE INDEX clustered ON stock (id) ALGORITHM = INPLACE LOCK NONE");
        assertRuleTexts(create, SQLStandardParser.RULE_createIndexClustering);
        assertRuleTexts(create, SQLStandardParser.RULE_indexAlgorithmOption, "ALGORITHM=INPLACE");
        assertRuleTexts(create, SQLStandardParser.RULE_indexLockOption, "LOCKNONE");
        var drop = parseCompleteSelect("DROP INDEX ids ON stock LOCK = DEFAULT ALGORITHM COPY");
        assertRuleTexts(drop, SQLStandardParser.RULE_indexLockOption, "LOCK=DEFAULT");
        assertRuleTexts(drop, SQLStandardParser.RULE_indexAlgorithmOption, "ALGORITHMCOPY");
    }

    @Test
    void ownsStandaloneMysqlFulltextAndSpatialIndexKinds() {
        for (String kind : List.of("FULLTEXT", "SPATIAL")) {
            var statement = parseCompleteSelect("CREATE " + kind + " INDEX idx ON stock (data_value)");
            assertRuleTexts(statement, SQLStandardParser.RULE_mysqlStandaloneIndexKind, kind);
            assertRuleTexts(statement, SQLStandardParser.RULE_createIndexKey, "data_value");
            assertRuleTexts(statement, SQLStandardParser.RULE_ddlStatementTail);
        }
        var ordinary = parseCompleteSelect("CREATE INDEX fulltext ON stock (data_value)");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_mysqlStandaloneIndexKind);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_qualifiedName, "fulltext", "stock");
    }

    @Test
    void ownsSortDirectionsOnTableConstraintKeys() {
        var create = parseCompleteSelect("""
            CREATE TABLE readings (sample_no INT, captured_at TIMESTAMP,
                PRIMARY KEY (sample_no ASC, captured_at DESC), UNIQUE (captured_at DESC, sample_no))
            """);
        assertRuleTexts(create, SQLStandardParser.RULE_uniqueConstraintKey,
            "sample_noASC", "captured_atDESC", "captured_atDESC", "sample_no");
        assertRuleTexts(create, SQLStandardParser.RULE_orderingSpecification, "ASC", "DESC", "DESC");
        assertRuleTexts(create, SQLStandardParser.RULE_ddlStatementTail);

        var alter = parseCompleteSelect("""
            ALTER TABLE readings ADD CONSTRAINT readings_pk PRIMARY KEY (sample_no ASC, captured_at DESC),
                ADD UNIQUE (captured_at DESC, sample_no), ADD COLUMN active BOOLEAN
            """);
        assertRuleTexts(alter, SQLStandardParser.RULE_uniqueConstraintKey,
            "sample_noASC", "captured_atDESC", "captured_atDESC", "sample_no");
        assertRuleTexts(alter, SQLStandardParser.RULE_addColumnDefinition, "ADDCOLUMNactiveBOOLEAN");
        assertRuleTexts(alter, SQLStandardParser.RULE_ddlStatementTail);

        String invalid = "CREATE TABLE readings (station_code INT, FOREIGN KEY (station_code) REFERENCES stations (code DESC))";
        assertNotAcceptedWithoutRecovery(makeParser(invalid), invalid);
    }

    @Test
    void ownsTheForeignKeyIndexNameSeparatelyFromTheConstraintAndColumns() {
        var create = parseCompleteSelect("""
            CREATE TABLE readings (station_code INT,
                CONSTRAINT station_fk FOREIGN KEY station_idx (station_code) REFERENCES stations (code))
            """);
        assertRuleTexts(create, SQLStandardParser.RULE_constraintName, "station_fk");
        assertRuleTexts(create, SQLStandardParser.RULE_foreignKeyIndexName, "station_idx");
        assertRuleTexts(create, SQLStandardParser.RULE_referencingColumns, "station_code");
        assertRuleTexts(create, SQLStandardParser.RULE_referencedTableAndColumns, "stations(code)");
        assertRuleTexts(create, SQLStandardParser.RULE_ddlStatementTail);

        var alter = parseCompleteSelect("""
            ALTER TABLE readings
                ADD CONSTRAINT station_fk FOREIGN KEY station_idx (station_code) REFERENCES stations (code),
                ADD FOREIGN KEY (backup_code) REFERENCES stations (code), ADD COLUMN active BOOLEAN
            """);
        assertRuleTexts(alter, SQLStandardParser.RULE_foreignKeyIndexName, "station_idx");
        assertRuleTexts(alter, SQLStandardParser.RULE_referencingColumns, "station_code", "backup_code");
        assertRuleTexts(alter, SQLStandardParser.RULE_addColumnDefinition, "ADDCOLUMNactiveBOOLEAN");
        assertRuleTexts(alter, SQLStandardParser.RULE_ddlStatementTail);
    }

    @Test
    void recognizesInlineIndexesAndClusteredConstraints() {
        var mysql = parseCompleteSelect("""
            CREATE TABLE entries (id INT, label VARCHAR(100), code VARCHAR(100),
                KEY label_key (label(12) DESC) COMMENT 'prefix', UNIQUE INDEX code_key USING btree (code(8)),
                FULLTEXT KEY search_labels (label))
            """);
        assertRuleTexts(mysql, SQLStandardParser.RULE_mysqlInlineIndexKind, "KEY", "UNIQUEINDEX", "FULLTEXTKEY");
        assertRuleTexts(mysql, SQLStandardParser.RULE_mysqlIndexPrefixLength, "(12)", "(8)");
        assertRuleTexts(mysql, SQLStandardParser.RULE_mysqlInlineIndexOption, "COMMENT'prefix'");
        var sqlServer = parseCompleteSelect("""
            CREATE TABLE entries (id INT, code VARCHAR(100) UNIQUE NONCLUSTERED,
                CONSTRAINT pk PRIMARY KEY CLUSTERED (id))
            """);
        assertRuleTexts(sqlServer, SQLStandardParser.RULE_createIndexClustering, "NONCLUSTERED", "CLUSTERED");
        assertRuleTexts(sqlServer, SQLStandardParser.RULE_uniqueConstraintDefinition, "PRIMARYKEYCLUSTERED(id)");
    }

    @Test
    void preservesNamedIndexKeyArgumentsWithoutInterpretingThem() {
        String sql = "CREATE INDEX stock_labels ON stock (label(12) DESC, (app.lower(code)))";
        var index = parseWithSameStructure(sql, makeParser(sql, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL));
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexKey, "label(12)DESC", "(app.lower(code))");
        assertRuleTexts(index, SQLStandardParser.RULE_functionCallExpression, "label(12)", "app.lower(code)");
    }

    @Test
    void recognizesBranchSessionCommandsAndDistinguishableBareSettings() {
        var start = parseCompleteSelect("BRANCH START 'region'.west WITH keep = true, phase = 'read'");
        assertRuleTexts(start, SQLStandardParser.RULE_branchSessionAction, "START");
        assertRuleTexts(start, SQLStandardParser.RULE_branchSessionName, "'region'.west");
        assertRuleTexts(start, SQLStandardParser.RULE_branchSessionOption, "keep=true", "phase='read'");
        assertRuleTexts(parseCompleteSelect("SESSION SHOW"), SQLStandardParser.RULE_branchSessionAction, "SHOW");
        assertRuleTexts(parseCompleteSelect("SET work_mem TO DEFAULT"), SQLStandardParser.RULE_setBareSettingStatement, "SETwork_memTODEFAULT");
        var client = parseCompleteSelect("SET work_mem = 10");
        assertRuleTexts(client, SQLStandardParser.RULE_setBareSettingStatement);
        assertRuleTexts(client, SQLStandardParser.RULE_variableAssignmentStatement, "SETwork_mem=10");
    }

    @Test
    void ownsAccountAuthenticationAndRoleOptionsInOneCreateUserRule() {
        var tsql = SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
        String accounts = """
            CREATE USER IF NOT EXISTS 'reader'@'localhost' IDENTIFIED BY RANDOM PASSWORD,
                service@host IDENTIFIED WITH caching_sha2_password AS 'fixture',
                report IDENTIFIED WITH caching_sha2_password BY 'example'
            """;
        var create = parseWithSameStructure(accounts, makeParser(accounts, tsql));
        assertRuleTexts(create, SQLStandardParser.RULE_createUserSpec, "'reader'@'localhost'IDENTIFIEDBYRANDOMPASSWORD",
            "service@hostIDENTIFIEDWITHcaching_sha2_passwordAS'fixture'",
            "reportIDENTIFIEDWITHcaching_sha2_passwordBY'example'");
        assertRuleTexts(create, SQLStandardParser.RULE_mysqlAccountHost, "@'localhost'", "@host");
        assertRuleTexts(create, SQLStandardParser.RULE_mysqlUserAuthentication,
            "IDENTIFIEDBYRANDOMPASSWORD", "IDENTIFIEDWITHcaching_sha2_passwordAS'fixture'",
            "IDENTIFIEDWITHcaching_sha2_passwordBY'example'");
        String plain = "CREATE USER reader";
        assertRuleTexts(parseWithSameStructure(plain, makeParser(plain, tsql)),
            SQLStandardParser.RULE_createUserSpec, "reader");
        String role = "CREATE USER reader WITH LOGIN";
        var standard = parseWithSameStructure(role, makeParser(role, tsql));
        assertRuleTexts(standard, SQLStandardParser.RULE_createUserStatement, "CREATEUSERreaderWITHLOGIN");
        assertRuleTexts(standard, SQLStandardParser.RULE_createRoleOptions, "WITHLOGIN");
        assertRuleTexts(parseCompleteSelect("CREATE GROUP readers WITH LOGIN"), SQLStandardParser.RULE_createGroupStatement,
            "CREATEGROUPreadersWITHLOGIN");
        for (String suffix : List.of("IDENTIFIED WITH", "IDENTIFIED BY")) {
            assertRuleTexts(parseCompleteSelect("CREATE USER service " + suffix), SQLStandardParser.RULE_mysqlUserAuthentication,
                suffix.replace(" ", ""));
        }
    }

    @Test
    void recognizesMixedDialectStatementsWithOneParserConfiguration() {
        var parser = makeParser("""
            CREATE USER reader WITH LOGIN;
            SET IDENTITY_INSERT stock ON;
            SELECT id FROM stock ORDER BY id WITH FILL SETTINGS max_threads = 2;
            ALTER TABLE stock CONVERT TO CHARACTER SET latin1 COLLATE = latin1_bin;
            EXPORT stock INTO LOCAL CSV FILE 'stock.csv';
            """, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL);
        var script = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), () -> script.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), () -> script.toStringTree(parser));
        assertRuleTexts(script, SQLStandardParser.RULE_anyUnexpected);
        assertRuleTexts(script, SQLStandardParser.RULE_createUserStatement, "CREATEUSERreaderWITHLOGIN");
        assertRuleTexts(script, SQLStandardParser.RULE_setIdentityInsertStatement, "SETIDENTITY_INSERTstockON");
        assertRuleTexts(script, SQLStandardParser.RULE_clickHouseWithFill, "WITHFILL");
        assertRuleTexts(script, SQLStandardParser.RULE_clickHouseSettingsClause, "SETTINGSmax_threads=2");
        assertRuleTexts(script, SQLStandardParser.RULE_alterTableCollation, "COLLATE=latin1_bin");
        assertRuleTexts(script, SQLStandardParser.RULE_exasolExportStatement, "EXPORTstockINTOLOCALCSVFILE'stock.csv'");
    }

    @Test
    void recognizesMysqlEventDefinersAndDropTargets() {
        var create = parseCompleteSelect("""
            CREATE DEFINER = 'scheduler'@'localhost' EVENT tasks.refresh_cache
            ON SCHEDULE EVERY 1 HOUR DO DELETE FROM cache WHERE expired = 1
            """);
        assertRuleTexts(create, SQLStandardParser.RULE_mysqlEventDefiner, "DEFINER='scheduler'@'localhost'");
        assertRuleTexts(create, SQLStandardParser.RULE_mysqlEventName, "tasks.refresh_cache");
        assertRuleTexts(create, SQLStandardParser.RULE_deleteStatement, "DELETEFROMcacheWHEREexpired=1");
        var drop = parseCompleteSelect("DROP EVENT IF EXISTS tasks.refresh_cache");
        assertRuleTexts(drop, SQLStandardParser.RULE_dropEventStatement, "DROPEVENTIFEXISTStasks.refresh_cache");
        assertRuleTexts(drop, SQLStandardParser.RULE_ifExistsSpec, "IFEXISTS");
    }

    @Test
    void recognizesCtasOptionsRowMovementAndSpannerInterleave() {
        var ctas = parseCompleteSelect("""
            CREATE TEMP TABLE copied USING heap WITH (fillfactor = 70) ON COMMIT PRESERVE ROWS TABLESPACE data_space
                AS SELECT id FROM stock WITH NO DATA
            """);
        assertRuleTexts(ctas, SQLStandardParser.RULE_createTableAccessMethod, "USINGheap");
        assertRuleTexts(ctas, SQLStandardParser.RULE_createTableStorageOptions, "WITH(fillfactor=70)");
        assertRuleTexts(ctas, SQLStandardParser.RULE_createTableOnCommit, "ONCOMMITPRESERVEROWS");
        assertRuleTexts(ctas, SQLStandardParser.RULE_createTableTablespace, "TABLESPACEdata_space");
        assertRuleTexts(ctas, SQLStandardParser.RULE_createTablePopulationClause, "WITHNODATA");
        var movement = parseCompleteSelect("CREATE TABLE stock (id INT) ENABLE ROW MOVEMENT");
        assertRuleTexts(movement, SQLStandardParser.RULE_createTableRowMovement, "ENABLEROWMOVEMENT");
        var interleave = parseCompleteSelect("""
            CREATE TABLE child (parent_id INT64, id INT64) PRIMARY KEY (parent_id, id DESC),
                INTERLEAVE IN PARENT parent_table ON DELETE CASCADE
            """);
        assertRuleTexts(interleave, SQLStandardParser.RULE_spannerTablePrimaryKey, "PRIMARYKEY(parent_id,idDESC)");
        assertRuleTexts(interleave, SQLStandardParser.RULE_spannerInterleaveClause, ",INTERLEAVEINPARENTparent_tableONDELETECASCADE");
        assertRuleTexts(interleave, SQLStandardParser.RULE_ddlStatementTail);
    }

    @Test
    void recognizesQuotedAndColumnListProjectionAliases() {
        var select = parseCompleteSelect("""
            SELECT amount AS 'total', rec AS item (id INT, label), extra AS (code, weight DECIMAL(8, 2))
            FROM stock ORDER BY amount
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_projectionQuotedAlias, "'total'");
        assertRuleTexts(select, SQLStandardParser.RULE_projectionAliasColumns, "(idINT,label)", "(code,weightDECIMAL(8,2))");
        assertRuleTexts(select, SQLStandardParser.RULE_asClause, "AS'total'", "ASitem(idINT,label)", "AS(code,weightDECIMAL(8,2))");
        var bare = parseCompleteSelect("SELECT amount 'total' FROM stock");
        assertRuleTexts(bare, SQLStandardParser.RULE_projectionQuotedAlias, "'total'");
    }

    @Test
    void recognizesTypedTableAliasesWithOrWithoutARelationName() {
        var select = parseCompleteSelect("""
            SELECT records.id FROM produce_records() AS records(id INT, name, amount DECIMAL(8, 2))
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_correlationSpecification, "ASrecords(idINT,name,amountDECIMAL(8,2))");
        assertRuleTexts(select, SQLStandardParser.RULE_typedCorrelationColumn, "idINT", "amountDECIMAL(8,2)");
        var unnamed = parseCompleteSelect("SELECT id FROM produce_records() AS (id INT)");
        assertRuleTexts(unnamed, SQLStandardParser.RULE_typedCorrelationColumns, "(idINT)");
        assertRuleTexts(unnamed, SQLStandardParser.RULE_correlationName);
    }

    @Test
    void recognizesAliasedParenthesizedFromGroups() {
        var select = parseCompleteSelect("SELECT g.id FROM (stock a, tags b) AS g WHERE g.id > 0");
        assertRuleTexts(select, SQLStandardParser.RULE_parenthesizedFromGroup, "(stocka,tagsb)");
        assertRuleTexts(select, SQLStandardParser.RULE_groupedFromTerm, "stocka", "tagsb");
        assertRuleTexts(select, SQLStandardParser.RULE_correlationSpecification, "a", "b", "ASg");
        assertRuleTexts(select, SQLStandardParser.RULE_whereClause, "WHEREg.id>0");
    }

    @Test
    void recognizesExtendedSourceNamesAndOptInUnparenthesizedSelects() {
        var names = parseCompleteSelect("""
            SELECT s.id FROM warehouse..stock s JOIN orders:owner.tags AS t ON s.id = t.id
            """);
        assertRuleTexts(names, SQLStandardParser.RULE_multipartTableSource, "warehouse..stock", "orders:owner.tags");
        assertRuleTexts(names, SQLStandardParser.RULE_multipartTableSeparator, "..", ":");
        assertRuleTexts(names, SQLStandardParser.RULE_joinCondition, "ONs.id=t.id");

        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsUnparenthesizedSelectSource() {
                return true;
            }
        };
        var select = parseCompleteSelect(makeTypedLiteralParser("SELECT item FROM SELECT 1 AS item", features));
        assertRuleTexts(select, SQLStandardParser.RULE_unparenthesizedSelectSource, "SELECT1ASitem");
        assertNotAcceptedWithoutRecovery(makeParser("SELECT item FROM SELECT 1 AS item"), "unparenthesized source gate");
    }

    @Test
    void treatsOptimizerHintsAsCommentsWithoutChangingSqlStructure() {
        var select = makeParser("""
            SELECT /*+ FIRST_ROWS(3) */ 1 UNION ALL
            SELECT --+ ALL_ROWS
                2
            """);
        parseWithSameStructure("SELECT 1 UNION ALL SELECT 2", select);
        var tokens = Assertions.assertInstanceOf(CommonTokenStream.class, select.getInputStream());
        var comments = tokens.getTokens().stream().filter(token -> token.getType() == SQLStandardLexer.Comment).toList();
        Assertions.assertEquals(List.of("/*+ FIRST_ROWS(3) */", "--+ ALL_ROWS"), comments.stream().map(Token::getText).toList());
        Assertions.assertTrue(comments.stream().allMatch(token -> token.getChannel() == Token.HIDDEN_CHANNEL));
        parseWithSameStructure("UPDATE stock SET id = 1", makeParser("UPDATE /*+ INDEX(stock) */ stock SET id = 1"));
    }

    @Test
    void keepsConfiguredNestedAndSlashCommentsOutsideSqlTokens() {
        var dialect = new BasicSQLDialect() {
            @Override
            public boolean supportsNestedComments() {
                return true;
            }

            @NotNull
            @Override
            public String[] getSingleLineComments() {
                return new String[]{"--", "//"};
            }
        };
        var parameters = createParameters(dialect);
        var parser = makeParser("SELECT 1 /* outer /* nested */ tail */ + 2 // before FROM\r\nFROM stock", parameters);
        var select = parseCompleteSelect(parser);
        assertRuleTexts(select, SQLStandardParser.RULE_derivedColumn, "1+2");
        assertRuleTexts(select, SQLStandardParser.RULE_fromClause, "FROMstock");
        var stream = Assertions.assertInstanceOf(CommonTokenStream.class, parser.getInputStream());
        Assertions.assertEquals(List.of("/* outer /* nested */ tail */", "// before FROM"),
            stream.getTokens().stream().filter(token -> token.getType() == SQLStandardLexer.Comment
                && token.getChannel() == Token.HIDDEN_CHANNEL).map(Token::getText).toList());
        var ordinary = new SQLStandardLexer(CharStreams.fromString("// label"));
        Assertions.assertTrue(ordinary.getAllTokens().stream().noneMatch(token -> token.getType() == SQLStandardLexer.Comment));
        var unterminated = new SQLStandardLexer(CharStreams.fromString("SELECT 1 /* outer /* nested */"), parameters);
        var errors = new SyntaxErrorCollector();
        unterminated.removeErrorListeners();
        unterminated.addErrorListener(errors);
        unterminated.getAllTokens();
        Assertions.assertFalse(errors.isEmpty(), "An unterminated outer block must not be silently accepted");
    }

    @Test
    void recognizesExclusionElementsPredicatesAndConstraintValidation() {
        var create = parseCompleteSelect("""
            CREATE TABLE bookings (room INT, period int4range, active BOOLEAN,
                CONSTRAINT no_overlap EXCLUDE USING gist (room WITH =, period WITH &&)
                    INCLUDE (active) WHERE (active = TRUE) DEFERRABLE)
            """);
        assertRuleTexts(create, SQLStandardParser.RULE_exclusionConstraintElement, "roomWITH=", "periodWITH&&");
        assertRuleTexts(create, SQLStandardParser.RULE_exclusionConstraintPredicate, "WHERE(active=TRUE)");
        assertRuleTexts(create, SQLStandardParser.RULE_tableConstraintDeferrability, "DEFERRABLE");
        var alter = parseCompleteSelect("""
            ALTER TABLE bookings ADD CONSTRAINT usable CHECK (room > 0) NOT VALID, VALIDATE CONSTRAINT usable
            """);
        assertRuleTexts(alter, SQLStandardParser.RULE_tableConstraintNotValid, "NOTVALID");
        assertRuleTexts(alter, SQLStandardParser.RULE_validateTableConstraintAction, "VALIDATECONSTRAINTusable");
    }

    @Test
    void recognizesSqlServerAlterTableDefaultConstraintOwners() {
        var alter = parseCompleteSelect("""
            ALTER TABLE dbo.stock
                ADD CONSTRAINT df_arrival DEFAULT (NEXT VALUE FOR dbo.arrival_seq) FOR arrival_no WITH VALUES,
                ADD DEFAULT -1 FOR retry_limit,
                ADD CONSTRAINT ck_retry CHECK (retry_limit >= 0),
                ALTER COLUMN retry_limit SET DEFAULT 0,
                ALTER COLUMN retry_limit DROP DEFAULT
            """);
        Assertions.assertNull(alter.anyWord());
        assertRuleTexts(alter, SQLStandardParser.RULE_anyWordsWithProperty);
        assertRuleTexts(alter, SQLStandardParser.RULE_alterTableAction,
            "ADDCONSTRAINTdf_arrivalDEFAULT(NEXTVALUEFORdbo.arrival_seq)FORarrival_noWITHVALUES",
            "ADDDEFAULT-1FORretry_limit", "ADDCONSTRAINTck_retryCHECK(retry_limit>=0)",
            "ALTERCOLUMNretry_limitSETDEFAULT0", "ALTERCOLUMNretry_limitDROPDEFAULT");
        assertRuleTexts(alter, SQLStandardParser.RULE_addSqlServerDefaultConstraint,
            "ADDCONSTRAINTdf_arrivalDEFAULT(NEXTVALUEFORdbo.arrival_seq)FORarrival_noWITHVALUES", "ADDDEFAULT-1FORretry_limit");
        var defaults = List.copyOf(Trees.findAllRuleNodes(alter, SQLStandardParser.RULE_addSqlServerDefaultConstraint));
        assertRuleTexts(defaults.get(0), SQLStandardParser.RULE_constraintName, "df_arrival");
        assertRuleTexts(defaults.get(0), SQLStandardParser.RULE_defaultClause, "DEFAULT(NEXTVALUEFORdbo.arrival_seq)");
        assertRuleTexts(defaults.get(0), SQLStandardParser.RULE_columnName, "arrival_no");
        assertRuleTexts(defaults.get(0), SQLStandardParser.RULE_sqlServerDefaultWithValues, "WITHVALUES");
        assertRuleTexts(defaults.get(1), SQLStandardParser.RULE_constraintName);
        assertRuleTexts(defaults.get(1), SQLStandardParser.RULE_defaultClause, "DEFAULT-1");
        assertRuleTexts(defaults.get(1), SQLStandardParser.RULE_columnName, "retry_limit");
        assertRuleTexts(defaults.get(1), SQLStandardParser.RULE_sqlServerDefaultWithValues);
        assertRuleTexts(alter, SQLStandardParser.RULE_addTableConstraintDefinition, "ADDCONSTRAINTck_retryCHECK(retry_limit>=0)");
        assertRuleTexts(alter, SQLStandardParser.RULE_setColumnDefaultClause, "SETDEFAULT0");
        assertRuleTexts(alter, SQLStandardParser.RULE_dropColumnDefaultClause, "DROPDEFAULT");
    }

    @Test
    void recognizesOracleTableConstraintStateSuffixes() {
        var alter = parseCompleteSelect("""
            ALTER TABLE stock
                ADD CONSTRAINT fk_bin FOREIGN KEY (bin_id) REFERENCES bins (id)
                    DEFERRABLE INITIALLY DEFERRED DISABLE NOVALIDATE,
                ADD CONSTRAINT pk_stock PRIMARY KEY (id) ENABLE VALIDATE,
                ADD CONSTRAINT ck_qty CHECK (qty >= 0) NOT VALID,
                VALIDATE CONSTRAINT ck_qty
            """);
        Assertions.assertNull(alter.anyWord());
        assertRuleTexts(alter, SQLStandardParser.RULE_anyWordsWithProperty);
        assertRuleTexts(alter, SQLStandardParser.RULE_tableConstraintDefinition,
            "CONSTRAINTfk_binFOREIGNKEY(bin_id)REFERENCESbins(id)DEFERRABLEINITIALLYDEFERREDDISABLENOVALIDATE",
            "CONSTRAINTpk_stockPRIMARYKEY(id)ENABLEVALIDATE", "CONSTRAINTck_qtyCHECK(qty>=0)NOTVALID");
        assertRuleTexts(alter, SQLStandardParser.RULE_oracleConstraintEnablement, "DISABLE", "ENABLE");
        assertRuleTexts(alter, SQLStandardParser.RULE_oracleConstraintValidation, "NOVALIDATE", "VALIDATE");
        assertRuleTexts(alter, SQLStandardParser.RULE_tableConstraintDeferrability, "DEFERRABLE");
        assertRuleTexts(alter, SQLStandardParser.RULE_constraintCheckTime, "INITIALLYDEFERRED");
        assertRuleTexts(alter, SQLStandardParser.RULE_tableConstraintNotValid, "NOTVALID");
        assertRuleTexts(alter, SQLStandardParser.RULE_validateTableConstraintAction, "VALIDATECONSTRAINTck_qty");
    }

    @Test
    void recognizesOracleInlineConstraintStateSuffixes() {
        var create = parseCompleteSelect("""
            CREATE TABLE stock (
                id INTEGER NOT NULL ENABLE,
                qty INTEGER CONSTRAINT ck_qty CHECK (qty >= 0) DISABLE,
                pending INTEGER NOT NULL ENABLE NOVALIDATE,
                bin_id INTEGER CONSTRAINT fk_bin REFERENCES bins (id) DEFERRABLE VALIDATE,
                novalidate INTEGER DEFAULT 0
            )
            """);
        Assertions.assertNull(create.anyWord());
        assertRuleTexts(create, SQLStandardParser.RULE_ddlStatementTail);
        assertRuleTexts(create, SQLStandardParser.RULE_anyWordWithAnyValue);
        assertRuleTexts(create, SQLStandardParser.RULE_columnConstraintDefinition,
            "NOTNULLENABLE", "CONSTRAINTck_qtyCHECK(qty>=0)DISABLE", "NOTNULLENABLENOVALIDATE",
            "CONSTRAINTfk_binREFERENCESbins(id)DEFERRABLEVALIDATE");
        assertRuleTexts(create, SQLStandardParser.RULE_oracleConstraintEnablement, "ENABLE", "DISABLE", "ENABLE");
        assertRuleTexts(create, SQLStandardParser.RULE_oracleConstraintValidation, "NOVALIDATE", "VALIDATE");
        assertRuleTexts(create, SQLStandardParser.RULE_constraintAttributes, "DEFERRABLE");
        assertRuleTexts(create, SQLStandardParser.RULE_columnName, "id", "qty", "pending", "bin_id", "id", "novalidate");
    }

    @Test
    void recognizesPrimaryKeyReplacementHashAndStorage() {
        var alter = parseCompleteSelect("""
            ALTER TABLE bookings ALTER PRIMARY KEY USING COLUMNS (room DESC, id)
            USING HASH WITH BUCKET_COUNT = 8 WITH (fillfactor = 70), ADD COLUMN active BOOLEAN
            """);
        assertRuleTexts(alter, SQLStandardParser.RULE_cockroachPrimaryKeyColumn, "roomDESC", "id");
        assertRuleTexts(alter, SQLStandardParser.RULE_cockroachPrimaryKeyBuckets, "WITHBUCKET_COUNT=8");
        assertRuleTexts(alter, SQLStandardParser.RULE_createIndexStorageClause, "WITH(fillfactor=70)");
        assertRuleTexts(alter, SQLStandardParser.RULE_addColumnDefinition, "ADDCOLUMNactiveBOOLEAN");
    }

    @Test
    void distinguishesLegacyGroupingDirectionsAndSortRollup() {
        var select = parseCompleteSelect("""
            SELECT category, region, COUNT(*) FROM sales
            GROUP BY category DESC, region ASC WITH ROLLUP
            ORDER BY category DESC WITH ROLLUP, region
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_groupingColumnReference, "categoryDESC", "regionASC");
        assertRuleTexts(select, SQLStandardParser.RULE_groupingSortDirection, "DESC", "ASC");
        assertRuleTexts(select, SQLStandardParser.RULE_groupByRollupSuffix, "WITHROLLUP");
        assertRuleTexts(select, SQLStandardParser.RULE_sortRollupSuffix, "WITHROLLUP");
        assertRuleTexts(select, SQLStandardParser.RULE_sortSpecification, "categoryDESCWITHROLLUP", "region");
    }

    @Test
    void ownsLiteralCollationOnTheSortItem() {
        var select = parseCompleteSelect("SELECT name, label FROM stock ORDER BY name COLLATE 'C' DESC, label COLLATE display_order");
        assertRuleTexts(select, SQLStandardParser.RULE_sortLiteralCollation, "COLLATE'C'");
        assertRuleTexts(select, SQLStandardParser.RULE_valueExpressionCollation, "COLLATEdisplay_order");
        assertRuleTexts(select, SQLStandardParser.RULE_sortSpecification, "nameCOLLATE'C'DESC", "labelCOLLATEdisplay_order");
    }

    @Test
    void recognizesRowsFromFunctionsAndOrdinality() {
        var combined = parseCompleteSelect("""
            SELECT s.i, r.n FROM stock AS s CROSS JOIN LATERAL
                ROWS FROM (generate_series(1, s.i), unnest(s.codes)) WITH ORDINALITY AS r(n, code, pos)
            """);
        assertRuleTexts(combined, SQLStandardParser.RULE_rowsFromTableFunction, "ROWSFROM(generate_series(1,s.i),unnest(s.codes))");
        assertRuleTexts(combined, SQLStandardParser.RULE_functionCallCore, "generate_series(1,s.i)", "unnest(s.codes)");
        assertRuleTexts(combined, SQLStandardParser.RULE_tableFunctionOrdinality, "WITHORDINALITY");
        assertRuleTexts(combined, SQLStandardParser.RULE_correlationSpecification, "ASs", "ASr(n,code,pos)");
        var offset = parseCompleteSelect("SELECT item FROM unnest(items) WITH OFFSET AS item");
        assertRuleTexts(offset, SQLStandardParser.RULE_functionCallExpression, "unnest(items)");
        assertRuleTexts(offset, SQLStandardParser.RULE_tableFunctionOrdinality, "WITHOFFSET");
        assertNotAcceptedWithoutRecovery(makeParser("SELECT * FROM ROWS FROM ()"), "ROWS FROM requires a function");
    }

    @Test
    void recognizesRepeatedLateralViewsWithColumnAliases() {
        var select = parseCompleteSelect("""
            SELECT s.id, tag, key_name FROM stock s
            LATERAL VIEW OUTER explode(s.tags) e AS tag
            LATERAL VIEW explode(s.labels) AS key_name, label_value
            WHERE s.id > 0
            """);
        assertRuleTexts(select, SQLStandardParser.RULE_lateralViewClause,
            "LATERALVIEWOUTERexplode(s.tags)eAStag", "LATERALVIEWexplode(s.labels)ASkey_name,label_value");
        assertRuleTexts(select, SQLStandardParser.RULE_lateralViewAlias, "e");
        assertRuleTexts(select, SQLStandardParser.RULE_lateralViewColumns, "tag", "key_name,label_value");
        assertRuleTexts(select, SQLStandardParser.RULE_whereClause, "WHEREs.id>0");
    }

    @Test
    void recognizesScalarValuesRowsAndFileSources() {
        var values = parseCompleteSelect("SELECT v.id FROM VALUES 1, 2, 3 AS v(id)");
        assertRuleTexts(values, SQLStandardParser.RULE_fromScalarValuesRow, "1", "2", "3");
        assertRuleTexts(values, SQLStandardParser.RULE_correlationSpecification, "ASv(id)");
        var singular = parseCompleteSelect("SELECT v.id FROM VALUE 1 AS v(id)");
        assertRuleTexts(singular, SQLStandardParser.RULE_fromValuesConstructor, "VALUE1");
        var ordinary = parseCompleteSelect("SELECT * FROM value(1) AS v");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_functionCallExpression, "value(1)");
        var file = parseCompleteSelect("SELECT e.id FROM 'events.parquet' AS e WHERE e.id > 0");
        assertRuleTexts(file, SQLStandardParser.RULE_fileTableSource, "'events.parquet'");
        assertRuleTexts(file, SQLStandardParser.RULE_correlationSpecification, "ASe");
        assertRuleTexts(file, SQLStandardParser.RULE_whereClause, "WHEREe.id>0");
    }

    @Test
    void recognizesXmlTablePassingAndColumns() {
        var tree = parseCompleteSelect("""
            SELECT x.* FROM manifests,
                XMLTABLE('/manifest/item' PASSING contents AS doc, config
                    COLUMNS pos FOR ORDINALITY, "Origin" VARCHAR(40) PATH '@origin' DEFAULT 'unknown') AS x
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTableSource, "XMLTABLE('/manifest/item'PASSINGcontentsASdoc,config"
            + "COLUMNSposFORORDINALITY,\"Origin\"VARCHAR(40)PATH'@origin'DEFAULT'unknown')");
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTablePassingArgument, "contentsASdoc", "config");
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTableColumnDefinition, "posFORORDINALITY",
            "\"Origin\"VARCHAR(40)PATH'@origin'DEFAULT'unknown'");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableColumnOrdinality, "FORORDINALITY");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableColumnPath, "PATH'@origin'");
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTableColumnDefault, "DEFAULT'unknown'");
        assertRuleTexts(tree, SQLStandardParser.RULE_correlationSpecification, "ASx");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableReferenceHints);
    }

    @Test
    void distinguishesTableSourcesFromOrdinaryJsonAndXmlCalls() {
        var tree = parseCompleteSelect("""
            SELECT XMLTABLE(payload), JSON_TABLE(payload)
            FROM XMLTABLE('/manifest/item') x, XMLTABLE(doc, config) y, JSON_TABLE(payload) j, app.XMLTABLE(payload) z
            """);
        assertRuleTexts(tree, SQLStandardParser.RULE_xmlTableSource, "XMLTABLE('/manifest/item')");
        assertRuleTexts(tree, SQLStandardParser.RULE_jsonTableSource);
        assertRuleTexts(tree, SQLStandardParser.RULE_functionCallExpression,
            "XMLTABLE(payload)", "JSON_TABLE(payload)", "XMLTABLE(doc,config)", "JSON_TABLE(payload)", "app.XMLTABLE(payload)");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableReferenceHints);
    }

    @Test
    void recognizesJoinModifiersAndStreamingJoinWindows() {
        var asof = parseCompleteSelect("SELECT * FROM trades ASOF LEFT JOIN prices ON trades.ts >= prices.ts");
        assertRuleTexts(asof, SQLStandardParser.RULE_asOfJoinModifier, "ASOF");
        assertRuleTexts(asof, SQLStandardParser.RULE_joinType, "LEFT");
        assertRuleTexts(asof, SQLStandardParser.RULE_joinCondition, "ONtrades.ts>=prices.ts");
        var hints = parseCompleteSelect("SELECT * FROM stock INNER HASH JOIN tags ON stock.id = tags.id OUTER LOOP JOIN notes ON tags.id = notes.id");
        assertRuleTexts(hints, SQLStandardParser.RULE_sqlServerJoinHint, "HASH", "LOOP");
        assertRuleTexts(hints, SQLStandardParser.RULE_joinType, "INNER", "OUTER");
        var window = parseCompleteSelect("""
            SELECT s.id FROM stock s JOIN tags WITHIN (1 HOUR, 15 MINUTES) GRACE PERIOD 5 MINUTES
            ON s.id = tags.id ON s.version = tags.version
            """);
        assertRuleTexts(window, SQLStandardParser.RULE_streamingJoinWindow, "WITHIN(1HOUR,15MINUTES)GRACEPERIOD5MINUTES");
        assertRuleTexts(window, SQLStandardParser.RULE_joinOnSpecification, "ONs.id=tags.idONs.version=tags.version");
        assertRuleTexts(window, SQLStandardParser.RULE_joinCondition, "ONs.id=tags.id", "ONs.version=tags.version");
        var alias = parseCompleteSelect("SELECT asof.id FROM stock asof");
        assertRuleTexts(alias, SQLStandardParser.RULE_correlationSpecification, "asof");
    }

    @Test
    void distinguishesRepeatedJoinConditionsFromInsertConflict() {
        var insert = parseCompleteSelect("""
            INSERT INTO result (id) SELECT a.id FROM alpha a JOIN beta b
            ON a.id = b.id ON a.version = b.version ON CONFLICT (id) DO NOTHING
            """);
        assertRuleTexts(insert, SQLStandardParser.RULE_joinCondition, "ONa.id=b.id", "ONa.version=b.version");
        assertRuleTexts(insert, SQLStandardParser.RULE_additionalJoinCondition, "ONa.version=b.version");
        assertRuleTexts(insert, SQLStandardParser.RULE_insertConflictClause, "ONCONFLICT(id)DONOTHING");
    }

    @Test
    void recognizesLeftSemiJoinAndClickHouseJoinStrictness() {
        var semi = parseCompleteSelect("SELECT a.id FROM alpha a LEFT SEMI JOIN beta b ON a.id = b.id");
        assertRuleTexts(semi, SQLStandardParser.RULE_semiJoinType, "LEFTSEMI");
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsClickHouseSelectModifiers() {
                return true;
            }
        };
        var global = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT a.id FROM alpha a GLOBAL ANY LEFT JOIN beta b ON a.id = b.id
            LEFT ALL JOIN gamma g ON g.id = a.id
            """, features));
        assertRuleTexts(global, SQLStandardParser.RULE_clickHouseGlobalJoin, "GLOBAL");
        assertRuleTexts(global, SQLStandardParser.RULE_clickHouseJoinStrictness, "ANY", "ALL");
        var alias = parseCompleteSelect("SELECT global.id FROM alpha global JOIN beta b ON global.id = b.id");
        assertRuleTexts(alias, SQLStandardParser.RULE_correlationSpecification, "global", "b");
        assertRuleTexts(alias, SQLStandardParser.RULE_clickHouseGlobalJoin);
    }

    @Test
    void recognizesArrayFetchAndCommaOuterJoins() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsClickHouseSelectModifiers() {
                return true;
            }
        };
        var clickHouse = parseCompleteSelect(makeTypedLiteralParser("""
            SELECT s.id FROM stock s LEFT ARRAY JOIN s.tags AS tag, s.labels AS label WHERE tag <> ''
            """, features));
        assertRuleTexts(clickHouse, SQLStandardParser.RULE_clickHouseArrayJoinTerm, "LEFTARRAYJOINs.tagsAStag,s.labelsASlabel");
        assertRuleTexts(clickHouse, SQLStandardParser.RULE_whereClause, "WHEREtag<>''");
        var fetch = parseCompleteSelect("SELECT a.id FROM alpha a JOIN FETCH inventory.beta b ON a.id = b.id");
        assertRuleTexts(fetch, SQLStandardParser.RULE_joinFetchModifier, "FETCH");
        var ordinary = parseCompleteSelect("SELECT f.id FROM alpha a JOIN fetch f ON a.id = f.id");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_joinFetchModifier);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_tableName, "alpha", "fetch");
        var commaOuter = parseCompleteSelect("SELECT a.id FROM alpha a, OUTER beta b WHERE a.id = b.id");
        assertRuleTexts(commaOuter, SQLStandardParser.RULE_fromClauseTerm, "OUTERbetab");
        assertRuleTexts(commaOuter, SQLStandardParser.RULE_outerCommaJoin, "OUTER");
        var doris = parseCompleteSelect("SELECT a.id FROM alpha a JOIN [SHUFFLE] beta b ON a.id = b.id");
        assertRuleTexts(doris, SQLStandardParser.RULE_dorisJoinHint, "[SHUFFLE]");
        assertRuleTexts(doris, SQLStandardParser.RULE_joinCondition, "ONa.id=b.id");
    }

    private static void assertNotAcceptedWithoutRecovery(@NotNull SQLStandardParser parser, @NotNull String sql) {
        var tree = parser.sqlQuery();
        Assertions.assertTrue(parser.getNumberOfSyntaxErrors() > 0 || parser.getInputStream().LA(1) != Token.EOF
            || tree.anyWord() != null || !Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyUnexpected).isEmpty()
            || !Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_ddlStatementTail).isEmpty(), sql);
    }

    @NotNull
    private static SQLStandardParser.SqlQueryContext parseWithSameStructure(@NotNull String sql, @NotNull SQLStandardParser configured) {
        var generic = makeParser(sql);
        var tree = parseCompleteSelect(generic);
        var configuredTree = parseCompleteSelect(configured);
        Assertions.assertEquals(tree.toStringTree(generic), configuredTree.toStringTree(configured), sql);
        return tree;
    }

    @Test
    void recognizesIndexKeysAndClausesWithoutAnOpaqueTail() {
        var index = parseCompleteSelect("""
            CREATE UNIQUE INDEX CONCURRENTLY IF NOT EXISTS ix_stock ON ONLY inventory.stock USING btree
              (label COLLATE app.label_collation app.label_ops DESC NULLS LAST, (qty + 1))
              INCLUDE (site) NULLS NOT DISTINCT WITH (fillfactor = 80) TABLESPACE fast_space WHERE active = TRUE
            """);
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexMethod, "USINGbtree");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexKey, "labelCOLLATEapp.label_collationapp.label_opsDESCNULLSLAST",
            "(qty+1)");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexKeyCollation, "COLLATEapp.label_collation");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexKeyOperatorClass, "app.label_ops");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexIncludeClause, "INCLUDE(site)");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexNullsClause, "NULLSNOTDISTINCT");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexStorageClause, "WITH(fillfactor=80)");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexTablespaceClause, "TABLESPACEfast_space");
        assertRuleTexts(index, SQLStandardParser.RULE_createIndexPredicate, "WHEREactive=TRUE");
        assertRuleTexts(index, SQLStandardParser.RULE_ddlStatementTail);
        assertRuleTexts(parseCompleteSelect("CREATE INDEX USING btree ON stock (id)"),
            SQLStandardParser.RULE_createIndexMethod, "USINGbtree");
        var editing = parseCompleteSelect("CREATE INDEX ix_stock ON inventory.stock (qty) WHERE");
        assertRuleTexts(editing, SQLStandardParser.RULE_tableName, "inventory.stock");
        assertRuleTexts(editing, SQLStandardParser.RULE_createIndexKey, "qty");
        assertRuleTexts(editing, SQLStandardParser.RULE_createIndexPredicate, "WHERE");
    }

    @Test
    void recognizesOptimizerOptionsAfterDmlClausesAndOnSetResults() {
        var update = parseCompleteSelect("UPDATE stock SET qty = 1 WHERE id = 2 OPTION (MAXDOP 2) RETURNING id");
        assertRuleTexts(update, SQLStandardParser.RULE_queryOptionClause, "OPTION(MAXDOP2)");
        assertRuleTexts(update, SQLStandardParser.RULE_dmlReturningClause, "RETURNINGid");
        var delete = parseCompleteSelect("DELETE s OUTPUT deleted.id FROM stock s WHERE s.id = 1 OPTION (LOOP JOIN)");
        assertRuleTexts(delete, SQLStandardParser.RULE_queryOptionClause, "OPTION(LOOPJOIN)");
        assertRuleTexts(delete, SQLStandardParser.RULE_correlationSpecification, "s");
        var merge = parseCompleteSelect("""
            MERGE INTO stock USING pending s ON stock.id = s.id WHEN MATCHED THEN DELETE
              OUTPUT deleted.id OPTION (HASH JOIN, OPTIMIZE FOR (@p = 1, @q UNKNOWN), TABLE HINT (s, INDEX(ix)))
            """);
        assertRuleTexts(merge, SQLStandardParser.RULE_dmlOutputClause, "OUTPUTdeleted.id");
        assertRuleTexts(merge, SQLStandardParser.RULE_queryOptionHint,
            "HASHJOIN", "OPTIMIZEFOR(@p=1,@qUNKNOWN)", "TABLEHINT(s,INDEX(ix))");
        var set = parseCompleteSelect("SELECT id FROM stock UNION SELECT id FROM pending ORDER BY id OPTION (RECOMPILE) LIMIT 2");
        assertRuleTexts(set, SQLStandardParser.RULE_queryResultTail, "ORDERBYidOPTION(RECOMPILE)LIMIT2");
        assertRuleTexts(set, SQLStandardParser.RULE_unionTerm, "UNIONSELECTidFROMpending");
    }

    @Test
    void keepsOptimizerOptionsInInsertQueriesAndOptionAvailableAsAnIdentifier() {
        var query = parseCompleteSelect("INSERT INTO stock SELECT id FROM pending OPTION (RECOMPILE)");
        assertRuleTexts(query, SQLStandardParser.RULE_queryResultTail, "OPTION(RECOMPILE)");
        var values = parseCompleteSelect("INSERT INTO stock VALUES (1) OPTION (RECOMPILE)");
        assertRuleTexts(values, SQLStandardParser.RULE_queryOptionClause, "OPTION(RECOMPILE)");
        var ordinary = parseCompleteSelect("SELECT option FROM stock option WHERE option.id = 1");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_queryOptionClause);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_correlationSpecification, "option");
        assertRuleTexts(parseCompleteSelect("SELECT option(1)"), SQLStandardParser.RULE_functionCallExpression, "option(1)");
    }

    @Test
    void recognizesQueryOutputFormatsBeforeOptimizerOptions() {
        var xml = parseCompleteSelect("""
            SELECT id FROM stock ORDER BY id
              FOR XML PATH('row'), ROOT('rows'), ELEMENTS XSINIL OPTION (RECOMPILE)
            """);
        assertRuleTexts(xml, SQLStandardParser.RULE_queryFormatClause, "FORXMLPATH('row'),ROOT('rows'),ELEMENTSXSINIL");
        assertRuleTexts(xml, SQLStandardParser.RULE_queryOptionClause, "OPTION(RECOMPILE)");
        assertRuleTexts(parseCompleteSelect("SELECT id FROM stock FOR JSON AUTO, INCLUDE_NULL_VALUES, WITHOUT_ARRAY_WRAPPER"),
            SQLStandardParser.RULE_queryJsonFormat, "JSONAUTO,INCLUDE_NULL_VALUES,WITHOUT_ARRAY_WRAPPER");
        assertRuleTexts(parseCompleteSelect("SELECT id FROM stock FOR BROWSE"),
            SQLStandardParser.RULE_queryFormatClause, "FORBROWSE");
    }

    @Test
    void ownsSerializationBeforeASetOperatorOnTheSelectOperand() {
        var select = parseCompleteSelect("""
            SELECT 1 FOR XML RAW('bay'), BINARY BASE64
            UNION ALL SELECT 2 FOR JSON PATH, WITHOUT_ARRAY_WRAPPER
            INTERSECT SELECT 3 FOR XML EXPLICIT, TYPE
            """);
        var formats = List.copyOf(Trees.findAllRuleNodes(select, SQLStandardParser.RULE_queryFormatClause));
        Assertions.assertEquals(3, formats.size());
        Assertions.assertInstanceOf(SQLStandardParser.QuerySpecificationContext.class, formats.get(0).getParent());
        Assertions.assertInstanceOf(SQLStandardParser.QuerySpecificationContext.class, formats.get(1).getParent());
        Assertions.assertInstanceOf(SQLStandardParser.QueryResultTailContext.class, formats.get(2).getParent());
        assertRuleTexts(select, SQLStandardParser.RULE_queryFormatClause,
            "FORXMLRAW('bay'),BINARYBASE64", "FORJSONPATH,WITHOUT_ARRAY_WRAPPER", "FORXMLEXPLICIT,TYPE");
        assertRuleTexts(select, SQLStandardParser.RULE_unionTerm,
            "UNIONALLSELECT2FORJSONPATH,WITHOUT_ARRAY_WRAPPERINTERSECTSELECT3");

        var grouped = parseCompleteSelect("(SELECT 1 FOR BROWSE) EXCEPT SELECT 2");
        var inner = Trees.findAllRuleNodes(grouped, SQLStandardParser.RULE_queryFormatClause).iterator().next();
        Assertions.assertInstanceOf(SQLStandardParser.QuerySpecificationContext.class, inner.getParent());
        assertRuleTexts(grouped, SQLStandardParser.RULE_exceptTerm, "EXCEPTSELECT2");
    }

    @Test
    void recognizesLockAndReadModesOnQueryResults() {
        for (String mode : List.of(
            "FOR UPDATE OF orders.total, app.shipments WAIT 5 SKIP LOCKED",
            "FOR SHARE NOWAIT",
            "FOR NO KEY UPDATE WAIT 2 NOWAIT",
            "FOR KEY SHARE",
            "FOR READ ONLY",
            "FOR FETCH ONLY"
        )) {
            var tree = parseCompleteSelect("SELECT id FROM orders WHERE id > 0 " + mode);
            assertRuleTexts(tree, SQLStandardParser.RULE_queryLockClause, mode.replace(" ", ""));
            assertRuleTexts(tree, SQLStandardParser.RULE_queryResultTail, mode.replace(" ", ""));
            assertRuleTexts(tree, SQLStandardParser.RULE_whereClause, "WHEREid>0");
        }

        var before = parseCompleteSelect("SELECT id FROM orders FOR UPDATE ORDER BY id FETCH FIRST 5 ROWS WITH TIES");
        var beforeTail = Trees.findAllRuleNodes(before, SQLStandardParser.RULE_queryResultTail).iterator().next();
        Assertions.assertEquals("FORUPDATE", beforeTail.getChild(0).getText());
        Assertions.assertEquals("ORDERBYid", beforeTail.getChild(1).getText());
        Assertions.assertEquals("FETCHFIRST5ROWSWITHTIES", beforeTail.getChild(2).getText());
        assertRuleTexts(before, SQLStandardParser.RULE_queryIsolationClause);

        var after = parseCompleteSelect("SELECT id FROM orders ORDER BY id LIMIT 5 FOR UPDATE");
        var afterTail = Trees.findAllRuleNodes(after, SQLStandardParser.RULE_queryResultTail).iterator().next();
        Assertions.assertEquals("ORDERBYid", afterTail.getChild(0).getText());
        Assertions.assertEquals("LIMIT5", afterTail.getChild(1).getText());
        Assertions.assertEquals("FORUPDATE", afterTail.getChild(2).getText());
    }

    @Test
    void recognizesDb2IsolationAndOptimizeFor() {
        for (String level : List.of("UR", "RS", "RR", "CS")) {
            var tree = parseCompleteSelect("SELECT id FROM orders ORDER BY id FETCH FIRST 5 ROWS WITH " + level
                + " FOR READ ONLY OPTIMIZE FOR 5 ROWS");
            var tail = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_queryResultTail).iterator().next();
            Assertions.assertEquals("ORDERBYid", tail.getChild(0).getText());
            Assertions.assertEquals("FETCHFIRST5ROWS", tail.getChild(1).getText());
            Assertions.assertEquals("WITH" + level, tail.getChild(2).getText());
            Assertions.assertEquals("FORREADONLY", tail.getChild(3).getText());
            Assertions.assertEquals("OPTIMIZEFOR5ROWS", tail.getChild(4).getText());
            assertRuleTexts(tree, SQLStandardParser.RULE_queryIsolationClause, "WITH" + level);
            assertRuleTexts(tree, SQLStandardParser.RULE_queryOptimizeClause, "OPTIMIZEFOR5ROWS");
        }

        var set = parseCompleteSelect("SELECT 1 UNION (SELECT 2 WITH RR) UNION SELECT 3 OPTIMIZE FOR 2 ROWS WITH UR");
        assertRuleTexts(set, SQLStandardParser.RULE_queryResultTail, "WITHRR", "OPTIMIZEFOR2ROWSWITHUR");
        assertRuleTexts(set, SQLStandardParser.RULE_unionTerm, "UNION(SELECT2WITHRR)", "UNIONSELECT3");
        assertRuleTexts(parseCompleteSelect("SELECT id FROM orders WITH UR FOR READ ONLY"),
            SQLStandardParser.RULE_queryResultTail, "WITHURFORREADONLY");
    }

    @Test
    void preservesAliasesNearQueryLocksAndOptimizerClauses() {
        var tree = parseCompleteSelect("SELECT optimize.rs optimize FROM orders optimize FOR SHARE");
        assertRuleTexts(tree, SQLStandardParser.RULE_asClause, "optimize");
        assertRuleTexts(tree, SQLStandardParser.RULE_correlationSpecification, "optimize");
        assertRuleTexts(tree, SQLStandardParser.RULE_queryLockClause, "FORSHARE");

        var predicate = parseCompleteSelect("SELECT id FROM orders WHERE id > 0 OPTIMIZE FOR 5 ROWS");
        assertRuleTexts(predicate, SQLStandardParser.RULE_queryOptimizeClause, "OPTIMIZEFOR5ROWS");
        assertRuleTexts(predicate, SQLStandardParser.RULE_whereClause, "WHEREid>0");
    }

    @Test
    void recognizesPreferenceTermsAndOperandLocalPartitioning() {
        var update = parseCompleteSelect("""
            UPDATE stock SET qty = s.qty FROM pending s WHERE stock.id = s.id
              PREFERRING HIGH s.score PLUS LOW stock.cost PRIOR TO HIGH stock.rank
              ORDER BY stock.id LIMIT 2 OPTION (MAXDOP 2) RETURNING stock.id
            """);
        assertRuleTexts(update, SQLStandardParser.RULE_preferringClause, "PREFERRINGHIGHs.scorePLUSLOWstock.costPRIORTOHIGHstock.rank");
        assertRuleTexts(update, SQLStandardParser.RULE_preferencePriorTo, "HIGHs.score", "LOWstock.costPRIORTOHIGHstock.rank");
        assertRuleTexts(update, SQLStandardParser.RULE_queryOptionClause, "OPTION(MAXDOP2)");
        var delete = parseCompleteSelect("DELETE FROM stock PREFERRING INVERSE (HIGH score PLUS LOW cost)");
        assertRuleTexts(delete, SQLStandardParser.RULE_preferenceInverse, "INVERSE(HIGHscorePLUSLOWcost)");
        assertRuleTexts(parseCompleteSelect("SELECT 1 PREFERRING HIGH 1"), SQLStandardParser.RULE_preferringClause, "PREFERRINGHIGH1");
        var query = parseCompleteSelect("SELECT id FROM stock PREFERRING HIGH score PARTITION BY (zone, lane) GROUP BY id");
        assertRuleTexts(query, SQLStandardParser.RULE_preferencePartitionBy, "PARTITIONBY(zone,lane)");
        assertRuleTexts(query, SQLStandardParser.RULE_groupByClause, "GROUPBYid");
        var ordinary = parseCompleteSelect("SELECT preferring.high AS low FROM stock preferring");
        assertRuleTexts(ordinary, SQLStandardParser.RULE_preferringClause);
        assertRuleTexts(ordinary, SQLStandardParser.RULE_correlationSpecification, "preferring");
    }

    @Test
    void recognizesViewQueryReplacementsAndStructuredSuffixes() {
        var alter = parseCompleteSelect("ALTER VIEW app.v AS SELECT id FROM app.stock");
        assertRuleTexts(alter, SQLStandardParser.RULE_alterViewStatement, "ALTERVIEWapp.vASSELECTidFROMapp.stock");
        assertRuleTexts(alter, SQLStandardParser.RULE_alterNamedObjectStatement);
        var replace = parseCompleteSelect("REPLACE VIEW app.v (c) AS WITH q AS (SELECT id FROM app.stock) SELECT id FROM q");
        assertRuleTexts(replace, SQLStandardParser.RULE_viewColumnList, "c");
        assertRuleTexts(replace, SQLStandardParser.RULE_withClause, "WITHqAS(SELECTidFROMapp.stock)");
        assertRuleTexts(parseCompleteSelect("ALTER VIEW app.v OWNER TO reader"),
            SQLStandardParser.RULE_alterNamedObjectStatement, "ALTERVIEWapp.vOWNERTOreader");
        var readOnly = parseCompleteSelect("CREATE VIEW app.v AS SELECT id FROM app.stock WITH READ ONLY");
        assertRuleTexts(readOnly, SQLStandardParser.RULE_directSubqueryExpression, "SELECTidFROMapp.stock");
        assertRuleTexts(readOnly, SQLStandardParser.RULE_viewReadOnlyClause, "WITHREADONLY");
        var materialized = parseCompleteSelect("""
            CREATE MATERIALIZED VIEW app.v AS WITH q AS (SELECT id FROM app.stock) SELECT id FROM q WITH NO DATA
            """);
        assertRuleTexts(materialized, SQLStandardParser.RULE_directSubqueryExpression,
            "WITHqAS(SELECTidFROMapp.stock)SELECTidFROMq", "SELECTidFROMapp.stock");
        assertRuleTexts(materialized, SQLStandardParser.RULE_viewDataClause, "WITHNODATA");
        var check = parseCompleteSelect("CREATE OR REPLACE VIEW app.v AS SELECT id FROM app.stock WITH LOCAL CHECK OPTION");
        assertRuleTexts(check, SQLStandardParser.RULE_directSubqueryExpression, "SELECTidFROMapp.stock");
        assertRuleTexts(check, SQLStandardParser.RULE_levelsClause, "LOCAL");
        assertRuleTexts(parseCompleteSelect("REPLACE INTO app.stock (id) VALUES (1)"),
            SQLStandardParser.RULE_insertStatement, "REPLACEINTOapp.stock(id)VALUES(1)");
    }

    @Test
    void recognizesWhereOrderAndLimitWithoutFrom() {
        var tree = parseCompleteSelect("SELECT 1 WHERE TRUE ORDER BY 1 LIMIT 2");
        assertRuleTexts(tree, SQLStandardParser.RULE_whereClause, "WHERETRUE");
        assertRuleTexts(tree, SQLStandardParser.RULE_orderByClause, "ORDERBY1");
        assertRuleTexts(tree, SQLStandardParser.RULE_limitClause, "LIMIT2");
        assertRuleTexts(parseCompleteSelect("SELECT 1 ORDER BY 1"), SQLStandardParser.RULE_orderByClause, "ORDERBY1");
        assertRuleTexts(parseCompleteSelect("SELECT 1 LIMIT ALL"), SQLStandardParser.RULE_limitClause, "LIMITALL");
        assertRuleTexts(parseCompleteSelect("SELECT x FROM t LIMIT ALL"), SQLStandardParser.RULE_limitClause, "LIMITALL");
    }

    @Test
    void recognizesLateralValuesOnlyAndAliasedJoinSources() {
        assertRuleTexts(parseCompleteSelect("SELECT d.id FROM LATERAL (SELECT 1 AS id) AS d"),
            SQLStandardParser.RULE_fromClause, "FROMLATERAL(SELECT1ASid)ASd");
        var values = parseCompleteSelect("SELECT v.id FROM VALUES (1), (2) AS v(id), another_table");
        assertRuleTexts(values, SQLStandardParser.RULE_fromValuesConstructor, "VALUES(1),(2)");
        assertRuleTexts(values, SQLStandardParser.RULE_fromClauseTerm, "another_table");
        assertRuleTexts(parseCompleteSelect("SELECT t.id FROM ONLY (inventory.stock) AS t"),
            SQLStandardParser.RULE_onlyTableReference, "ONLY(inventory.stock)");
        var joined = parseCompleteSelect("SELECT j.id FROM (stock s JOIN inventory i ON s.id = i.id) AS j");
        assertRuleTexts(joined, SQLStandardParser.RULE_parenthesizedJoinedTable, "(stocksJOINinventoryiONs.id=i.id)");
        assertRuleTexts(joined, SQLStandardParser.RULE_correlationSpecification, "s", "i", "ASj");
    }

    @Test
    void recognizesCreateTableAsQueryWithoutColumnDefinitions() {
        var tree = parseCompleteSelect("CREATE TABLE t AS WITH c AS (SELECT 1 AS x) SELECT x FROM c");
        assertRuleTexts(tree, SQLStandardParser.RULE_createTableAsQuery, "ASWITHcAS(SELECT1ASx)SELECTxFROMc");
        assertRuleTexts(tree, SQLStandardParser.RULE_tableElementList);
        assertRuleTexts(tree, SQLStandardParser.RULE_ddlStatementTail);
    }

    @Test
    void recognizesAlterTableDropActionsWithoutDropBehavior() {
        var tree = parseCompleteSelect("ALTER TABLE t DROP COLUMN IF EXISTS a, DROP CONSTRAINT c");
        assertRuleTexts(tree, SQLStandardParser.RULE_dropColumnDefinition, "DROPCOLUMNIFEXISTSa");
        assertRuleTexts(tree, SQLStandardParser.RULE_dropTableConstraintDefinition, "DROPCONSTRAINTc");
        assertRuleTexts(tree, SQLStandardParser.RULE_dropBehaviour);
    }

    @Test
    void keepsPostgreSqlColonEqualsInitializersInsideTheDollarQuotedBlock() {
        for (String operator : List.of(":=", "=")) {
            var parser = makeParser("""
                CREATE OR REPLACE FUNCTION ac_scope_left(input_1 int, input_2 int)
                RETURNS int LANGUAGE plpgsql AS $left$
                DECLARE
                    _tmp_left int %s 1; -- initializer
                    result int;
                BEGIN
                    SELECT input_1 + input_2 + _tmp_left INTO result;
                    RETURN result;
                END;
                $left$;
                """.formatted(operator));
            var tree = parser.sqlQueries();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), () -> tree.toStringTree(parser));
            Assertions.assertEquals(1, tree.sqlQuery().size());
            assertRuleTexts(tree, SQLStandardParser.RULE_anyUnexpected);
            assertRuleTexts(tree, SQLStandardParser.RULE_routineBodyTokens);
            assertRuleTexts(tree, SQLStandardParser.RULE_localTypedVariable, "_tmp_leftint" + operator + "1", "resultint");
            assertRuleTexts(tree, SQLStandardParser.RULE_selectIntoClause, "INTOresult");
            var block = (SQLStandardParser.ProceduralBlockContext) Trees.findAllRuleNodes(
                tree, SQLStandardParser.RULE_proceduralBlock).iterator().next();
            Assertions.assertNotNull(block.proceduralDeclarations());
            Assertions.assertEquals("1", block.proceduralDeclarations().proceduralDeclaration(0)
                .localVariableDeclaration().localVariableDeclarationContents().localTypedVariable(0).valueExpression().getText());
        }
    }

    @Test
    void keepsTypedAndUntypedDeclarationInitializersInTheirOwnNodes() {
        SQLStandardParser parser = makeParser("CREATE PROCEDURE p AS BEGIN " +
            "DECLARE typed_value numeric DEFAULT 1; DECLARE untyped_value DEFAULT 2; " +
            "SELECT typed_value + untyped_value; END");
        var tree = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_localVariableDeclarationContents).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_localTypedVariable).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueExpression).stream()
            .filter(value -> value.getParent() instanceof SQLStandardParser.LocalTypedVariableContext ||
                value.getParent() instanceof SQLStandardParser.LocalVariableDeclarationContentsContext).count());
    }

    @Test
    void separatesRoutineParametersResultsAndPostBodyExtensions() {
        SQLStandardParser parser = makeParser(
            "CREATE FUNCTION f(x int) RETURNS TABLE (result int, text) AS $body$ SELECT x; $body$ LANGUAGE sql");
        var tree = parser.sqlQuery();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        var definition = (SQLStandardParser.RoutineDefinitionContext) Trees.findAllRuleNodes(
            tree, SQLStandardParser.RULE_routineDefinition).iterator().next();
        Assertions.assertEquals(1, definition.routineSignature().routineArgument().size());
        Assertions.assertNotNull(definition.routinePreamble().routineReturnClause());
        Assertions.assertEquals(2, definition.routinePreamble().routineReturnClause()
            .routineResultList().routineResultField().size());
        Assertions.assertNotNull(definition.routineTrailing().routineBody());
        Assertions.assertEquals(1, definition.routineTrailing().routineDefinitionExtension().size());

        SQLStandardParser firebird = makeParser(
            "CREATE PROCEDURE p(x int) RETURNS (result int) AS BEGIN SELECT result; END",
            SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL);
        var firebirdTree = firebird.sqlQuery();
        Assertions.assertEquals(0, firebird.getNumberOfSyntaxErrors(), firebirdTree.toStringTree(firebird));
        var returnClauses = Trees.findAllRuleNodes(firebirdTree, SQLStandardParser.RULE_routineReturnClause);
        Assertions.assertEquals(1, returnClauses.size());
        var output = (SQLStandardParser.RoutineReturnClauseContext) returnClauses.iterator().next();
        Assertions.assertEquals("result", output.routineResultList().routineResultField(0).identifier().getText());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(firebirdTree, SQLStandardParser.RULE_routineSignature).size());
    }

    @Test
    void doesNotConfuseTableFunctionsWithCreateTable() {
        SQLStandardParser parser = makeParser("CREATE TABLE FUNCTION dataset.f(x INT64) AS (SELECT x)");
        var tree = parser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_createNamedObjectStatement).size());
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_createTableStatement).isEmpty());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_directSqlDataStatement).size());
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
    }

    @Test
    void recognizesParenthesizedTableFunctionSqlWhileTyping() {
        SQLStandardParser complete = makeParser(
            "CREATE TABLE FUNCTION dataset.qa_table_fn(x INT64) AS (SELECT x FROM rects3rects)"
        );
        var tree = complete.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_directSqlDataStatement).size());
        Assertions.assertEquals(0, complete.getNumberOfSyntaxErrors());

        SQLStandardParser unfinished = makeParser("CREATE TABLE FUNCTION dataset.qa_table_fn(x INT64) AS (SELECT x FROM rects3");
        Assertions.assertEquals(1, Trees.findAllRuleNodes(unfinished.sqlQuery(), SQLStandardParser.RULE_directSqlDataStatement).size());
    }

    @Test
    void retainsStatementKindWhileTyping() {
        assertPartialStatement("CREATE FUNCTION", SQLStandardParser.RULE_createNamedObjectStatement);
        assertPartialStatement("CREATE FUNCTION f(", SQLStandardParser.RULE_createNamedObjectStatement);
        assertPartialStatement("CREATE PROCEDURE s.p() AS BEGIN SELECT", SQLStandardParser.RULE_createNamedObjectStatement);
        assertPartialStatement("CREATE TRIGGER t BEFORE INSERT ON", SQLStandardParser.RULE_createTriggerStatement);
        assertPartialStatement("DO $body$ BEGIN SELECT", SQLStandardParser.RULE_anonymousBlockStatement);
        assertPartialStatement("EXECUTE BLOCK AS BEGIN", SQLStandardParser.RULE_anonymousBlockStatement);
    }

    @Test
    void retainsNestedBlockKindsWhileTyping() {
        SQLStandardParser parser = makeParser("DO $body$ BEGIN IF x THEN SELECT");
        var tree = parser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anonymousBlockStatement).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralBlock).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralIf).size());
    }

    @Test
    void parsesCursorAndLocalTableStatements() {
        for (GrammarCase testCase : CASES) {
            if (testCase.name().contains("declared cursor") || testCase.name().contains("local table variable") ||
                testCase.name().contains("declared session temporary table") || testCase.name().contains("temporary table inside routine") ||
                testCase.name().contains("separate cursor statements")) {
                assertAccepted(testCase.sql());
            }
        }
    }

    @Test
    void preservesProceduralDeclarationAndSqlNodes() {
        SQLStandardParser parser = makeParser("CREATE PROCEDURE p AS BEGIN DECLARE @items TABLE (id int); " +
            "DECLARE c CURSOR FOR SELECT id FROM @items; OPEN c; FETCH c INTO x; CLOSE c; SELECT id FROM @items; END");
        var tree = parser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_localRelationDeclaration).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_cursorDeclaration).size());
        Assertions.assertEquals(3, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_cursorOperation).size());
        Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_directSqlDataStatement).size() >= 2);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
    }

    @Test
    void reusesVariableAssignmentRuleInsideProceduralBody() {
        SQLStandardParser parser = makeParser("CREATE PROCEDURE p AS BEGIN DECLARE x int; SET x = 1; SELECT x; END");
        var tree = parser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_variableAssignmentStatement).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_variableAssignment).size());
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());
    }

    @Test
    void parsesNativeSqlServerControlFlow() {
        String sql = "CREATE OR ALTER PROC p AS BEGIN DECLARE @n int; " +
            "WHILE @n < 2 BEGIN IF @n = 0 BEGIN SELECT id FROM tab; END " +
            "ELSE BEGIN SELECT id FROM tab; END; SET @n = 1; END; SELECT id FROM tab; END";
        SQLStandardParser parser = makeParser(sql, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralIf).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralLoop).size());
        Assertions.assertEquals(3, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_directSqlDataStatement).size());
    }

    @Test
    void parsesIndividuallyTypedLocalVariablesAndSharedTypeDeclarations() {
        SQLStandardParser tsql = makeParser(
            "CREATE OR ALTER PROC p AS BEGIN DECLARE @first int = 1, @second varchar(20) = @first; " +
                "SELECT @second; END", SQLDialectFeatures.ProceduralSyntaxFamily.TSQL);
        var tsqlTree = tsql.sqlQuery();
        Assertions.assertEquals(0, tsql.getNumberOfSyntaxErrors(), tsqlTree.toStringTree(tsql));
        Assertions.assertEquals(Token.EOF, tsql.getInputStream().LA(1));
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tsqlTree, SQLStandardParser.RULE_localTypedVariable).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tsqlTree, SQLStandardParser.RULE_directSqlDataStatement).size());
        Assertions.assertTrue(Trees.findAllRuleNodes(tsqlTree, SQLStandardParser.RULE_proceduralStatementTokens).isEmpty());

        SQLStandardParser shared = makeParser("CREATE PROCEDURE p() BEGIN " +
            "DECLARE first_value, second_value int DEFAULT 0; SELECT second_value; END");
        var sharedTree = shared.sqlQuery();
        Assertions.assertEquals(0, shared.getNumberOfSyntaxErrors(), sharedTree.toStringTree(shared));
        Assertions.assertEquals(Token.EOF, shared.getInputStream().LA(1));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(sharedTree, SQLStandardParser.RULE_localVariableDeclarationContents).size());
        Assertions.assertTrue(Trees.findAllRuleNodes(sharedTree, SQLStandardParser.RULE_localTypedVariable).isEmpty());
    }

    @Test
    void parsesNativeFirebirdControlFlowAndDeclarations() {
        String sql = "EXECUTE BLOCK AS DECLARE VARIABLE n INTEGER = 0; BEGIN " +
            "WHILE (n < 2) DO BEGIN IF (n = 0) THEN BEGIN SELECT id FROM tab INTO :n; END " +
            "ELSE BEGIN SELECT id FROM tab INTO :n; END; SELECT id FROM tab INTO :n; END; " +
            "SELECT id FROM tab INTO :n; END";
        SQLStandardParser parser = makeParser(sql, SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_firebirdBlock).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_declaredLocalVariable).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralIf).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralLoop).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_directSqlDataStatement).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_selectStatement).size(),
            tree.toStringTree(parser));
    }

    @Test
    void parsesFirebirdSelectIntoTarget() {
        SQLStandardParser parser = makeParser("EXECUTE BLOCK AS BEGIN SELECT id FROM tab INTO :n; END",
            SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), tree.toStringTree(parser));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_selectStatement).size());
    }

    @Test
    void trailingIntoIsNotASelectClauseOutsideEnabledDialects() {
        for (SQLDialectFeatures.ProceduralSyntaxFamily family : List.of(
            SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC, SQLDialectFeatures.ProceduralSyntaxFamily.TSQL)) {
            SQLStandardParser parser = makeParser("SELECT id FROM tab INTO target", family);
            var tree = parser.sqlQuery();
            Assertions.assertTrue(Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_selectIntoClause).isEmpty(),
                tree.toStringTree(parser));
        }
        SQLStandardParser firebird = makeParser("SELECT id FROM tab INTO :n",
            SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL);
        var firebirdTree = firebird.sqlQuery();
        Assertions.assertTrue(Trees.findAllRuleNodes(firebirdTree, SQLStandardParser.RULE_selectIntoClause).isEmpty(),
            firebirdTree.toStringTree(firebird));
    }

    @Test
    void parsesNativeSingleStatementArmsAndIncompleteBlocks() {
        SQLStandardParser tsql = makeParser(
            "CREATE OR ALTER PROC p AS BEGIN IF 1 = 1 SELECT 1; ELSE SELECT 2; WHILE 1 < 2 SELECT 3; END",
            SQLDialectFeatures.ProceduralSyntaxFamily.TSQL
        );
        var tsqlTree = tsql.sqlQuery();
        Assertions.assertEquals(0, tsql.getNumberOfSyntaxErrors(), tsqlTree.toStringTree(tsql));
        Assertions.assertEquals(3, Trees.findAllRuleNodes(tsqlTree, SQLStandardParser.RULE_directSqlDataStatement).size());

        SQLStandardParser firebird = makeParser(
            "EXECUTE BLOCK AS DECLARE VARIABLE n INTEGER; BEGIN " +
                "IF (1 = 1) THEN SELECT id FROM tab INTO :n; ELSE SELECT id FROM tab INTO :n; END",
            SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL
        );
        var firebirdTree = firebird.sqlQuery();
        Assertions.assertEquals(0, firebird.getNumberOfSyntaxErrors(), firebirdTree.toStringTree(firebird));
        Assertions.assertEquals(2, Trees.findAllRuleNodes(firebirdTree, SQLStandardParser.RULE_directSqlDataStatement).size(),
            firebirdTree.toStringTree(firebird));
        Assertions.assertEquals(2, Trees.findAllRuleNodes(firebirdTree, SQLStandardParser.RULE_selectStatement).size());

        assertPartialNativeControlFlow("CREATE OR ALTER PROC p AS BEGIN IF @n = 1 BEGIN SELECT",
            SQLDialectFeatures.ProceduralSyntaxFamily.TSQL, SQLStandardParser.RULE_proceduralIf);
        assertPartialNativeControlFlow("EXECUTE BLOCK AS BEGIN WHILE (1 = 1) DO BEGIN SELECT",
            SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL, SQLStandardParser.RULE_proceduralLoop);
    }

    @Test
    void retainsPartialNumericTypeArgumentsWhileTyping() {
        for (String type : List.of("numeric(", "numeric(10,")) {
            SQLStandardParser parser = makeParser("CREATE FUNCTION f(amount " + type);
            var tree = parser.sqlQuery();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
            Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_routineArgument).size());
            var types = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_dataType);
            Assertions.assertEquals(1, types.size(), tree.toStringTree(parser));
            Assertions.assertEquals(type, types.iterator().next().getText());
            Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_typeArguments).size());
        }
    }

    @TestFactory
    @NotNull
    Stream<DynamicTest> keepsTwoRoutineParametersSeparateFromTypeArgumentsAndModifiers() {
        return Stream.concat(
            Stream.of("numeric(10,2)", "app.amount_type", "double precision", "character varying(20)",
                "LARGE OBJECT", "int(10) UNSIGNED")
                .flatMap(type -> Stream.of("IN first_value " + type + ", OUT second_value int", type + ", int")
                    .map(parameters -> Map.entry(type, parameters))),
            Stream.of(
                Map.entry("double precision", "IN double precision, int"),
                Map.entry("LONG RAW", "LONG RAW, int"),
                Map.entry("timestamp without time zone", "value timestamp without time zone, int")
            )
        ).map(testCase -> {
            String type = testCase.getKey();
            String parameters = testCase.getValue();
            return DynamicTest.dynamicTest(parameters, () -> {
                SQLStandardParser parser = type.endsWith("UNSIGNED")
                    ? makeParserWithTypes("(" + parameters + ")", Set.of("UNSIGNED"), List.of("INT"))
                    : makeParserWithTypes("(" + parameters + ")", Set.of(),
                        List.of("DOUBLE PRECISION", "LONG RAW", "LARGE OBJECT", "DOUBLE", "LONG", "LARGE"));
                var signature = parser.routineSignature();
                Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), signature.toStringTree(parser));
                Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), parameters);
                Assertions.assertEquals(2, signature.routineArgument().size(), signature.toStringTree(parser));
                Assertions.assertEquals(type.replace(" ", "").replace("UNSIGNED", ""),
                    signature.routineArgument(0).dataType().getText(), parameters);
                Assertions.assertEquals("int", signature.routineArgument(1).dataType().getText(), parameters);
                Assertions.assertEquals(type.endsWith("UNSIGNED") ? 1 : 0,
                    signature.routineArgument(0).typeModifier().size(), parameters);
            });
        });
    }

    @Test
    void distinguishesKnownMultiwordTypesFromNamedArguments() {
        for (String parameters : List.of("(double precision, result text)", "(LONG RAW, amount RAW)")) {
            SQLStandardParser parser = makeParserWithTypes(parameters, Set.of(),
                List.of("DOUBLE PRECISION", "DOUBLE", "LONG RAW", "LONG", "RAW", "TEXT"));
            var signature = parser.routineSignature();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), signature.toStringTree(parser));
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
            Assertions.assertEquals(2, signature.routineArgument().size(), signature.toStringTree(parser));
            Assertions.assertNull(signature.routineArgument(0).identifier(), parameters);
            Assertions.assertNotNull(signature.routineArgument(1).identifier(), parameters);
            Assertions.assertEquals(1, Trees.findAllRuleNodes(signature.routineArgument(0).dataType(),
                SQLStandardParser.RULE_typeModifier).size(), parameters);
        }
    }

    @Test
    void acceptsModesAfterOracleParameterNamesWithoutConfusingTypeOnlyArguments() {
        SQLStandardParser parser = makeParserWithModifiers(
            "CREATE PROCEDURE p(p_value IN OUT NOCOPY NUMBER, p_other OUT VARCHAR2, IN double precision)",
            Set.of(), Set.of("IN", "OUT", "NOCOPY"),
            List.of("NUMBER", "VARCHAR2", "DOUBLE", "DOUBLE PRECISION"));
        var tree = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_createNamedObjectStatement).size());
        var arguments = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_routineArgument).stream()
            .map(node -> (SQLStandardParser.RoutineArgumentContext) node).toList();
        Assertions.assertEquals(3, arguments.size(), tree.toStringTree(parser));
        Assertions.assertEquals("p_value", arguments.get(0).identifier().getText());
        Assertions.assertEquals("INOUTNOCOPY", arguments.get(0).signatureModifier().stream()
            .map(node -> node.getText()).collect(java.util.stream.Collectors.joining()));
        Assertions.assertEquals("NUMBER", arguments.get(0).dataType().getText());
        Assertions.assertEquals("p_other", arguments.get(1).identifier().getText());
        Assertions.assertEquals("OUT", arguments.get(1).signatureModifier(0).getText());
        Assertions.assertEquals("VARCHAR2", arguments.get(1).dataType().getText());
        Assertions.assertNull(arguments.get(2).identifier());
        Assertions.assertEquals("IN", arguments.get(2).signatureModifier(0).getText());
        Assertions.assertEquals("doubleprecision", arguments.get(2).dataType().getText());

        SQLStandardParser incomplete = makeParserWithModifiers("p_value OUT)", Set.of(),
            Set.of("IN", "OUT", "NOCOPY"), List.of("NUMBER"));
        var unfinished = incomplete.routineArgument();
        Assertions.assertNull(unfinished.identifier(), unfinished.toStringTree(incomplete));
        Assertions.assertEquals("OUT", incomplete.getInputStream().LT(1).getText());
    }

    @Test
    void acceptsSnowflakeModesAfterParameterNames() {
        SQLStandardParser parser = makeParserWithModifiers("(arg INPUT NUMBER, result OUTPUT VARCHAR2)",
            Set.of(), Set.of("INPUT", "OUTPUT"), List.of("NUMBER", "VARCHAR2"));
        var signature = parser.routineSignature();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), signature.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        Assertions.assertEquals(2, signature.routineArgument().size());
        Assertions.assertEquals("arg", signature.routineArgument(0).identifier().getText());
        Assertions.assertEquals("INPUT", signature.routineArgument(0).signatureModifier(0).getText());
        Assertions.assertEquals("NUMBER", signature.routineArgument(0).dataType().getText());
        Assertions.assertEquals("result", signature.routineArgument(1).identifier().getText());
        Assertions.assertEquals("OUTPUT", signature.routineArgument(1).signatureModifier(0).getText());
    }

    @Test
    void preservesQualifiedAndQuotedArgumentNamesAndModifierOrder() {
        SQLStandardParser parser = makeParserWithTypes(
            "(\"result\" app.amount_type, amount CHARACTER VARYING(20), value INT(10) UNSIGNED)",
            Set.of("UNSIGNED"), List.of("INT", "CHARACTER VARYING", "CHARACTER"));
        var signature = parser.routineSignature();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), signature.toStringTree(parser));
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        Assertions.assertEquals(3, signature.routineArgument().size());
        Assertions.assertEquals("\"result\"", signature.routineArgument(0).identifier().getText());
        Assertions.assertEquals("app.amount_type", signature.routineArgument(0).dataType().getText());
        Assertions.assertEquals("CHARACTERVARYING(20)", signature.routineArgument(1).dataType().getText());
        Assertions.assertEquals("INT(10)", signature.routineArgument(2).dataType().getText());
        Assertions.assertEquals("UNSIGNED", signature.routineArgument(2).typeModifier(0).getText());

        SQLStandardParser inline = makeParserWithTypes("(INT UNSIGNED, result TEXT)",
            Set.of("UNSIGNED"), List.of("INT", "TEXT"));
        var inlineSignature = inline.routineSignature();
        Assertions.assertEquals(0, inline.getNumberOfSyntaxErrors(), inlineSignature.toStringTree(inline));
        Assertions.assertEquals(Token.EOF, inline.getInputStream().LA(1));
        Assertions.assertEquals(2, inlineSignature.routineArgument().size());
        Assertions.assertNull(inlineSignature.routineArgument(0).identifier());
        Assertions.assertEquals("INTUNSIGNED", inlineSignature.routineArgument(0).dataType().getText());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(inlineSignature.routineArgument(0).dataType(),
            SQLStandardParser.RULE_typeModifier).size());
    }

    @TestFactory
    @NotNull
    Stream<DynamicTest> keepsNamedTupleFieldsInsideTheFirstParameterType() {
        return Stream.of(
            "Tuple(id Int32, label String)",
            "Tuple(payload Tuple(x Int32, y String), amount Decimal(10,2))",
            "app.Tuple(id Int32, label String)",
            "\"Tuple\"(\"id\" Int32, \"label\" String)"
        ).map(type -> DynamicTest.dynamicTest(type, () -> {
            String parameters = "(item " + type + ", next_value int)";
            SQLStandardParser parser = makeParser(parameters);
            var signature = parser.routineSignature();
            Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), signature.toStringTree(parser));
            Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1), parameters);
            Assertions.assertEquals(parameters.replace(" ", ""), signature.getText(), signature.toStringTree(parser));
            Assertions.assertEquals(2, signature.routineArgument().size(), signature.toStringTree(parser));
            Assertions.assertEquals(type.replace(" ", ""), signature.routineArgument(0).dataType().getText(), parameters);
            Assertions.assertEquals("int", signature.routineArgument(1).dataType().getText(), parameters);
            Assertions.assertFalse(Trees.findAllRuleNodes(signature.routineArgument(0).dataType(),
                SQLStandardParser.RULE_typeArguments).isEmpty(), parameters);
        }));
    }

    @Test
    void retainsUnfinishedNamedTupleAsATypeWhileTyping() {
        SQLStandardParser parser = makeParser("CREATE FUNCTION f(item Tuple(id Int32,");
        var tree = parser.sqlQuery();
        Assertions.assertEquals(Token.EOF, parser.getInputStream().LA(1));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_routineArgument).size());
        var types = Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_dataType);
        Assertions.assertFalse(types.isEmpty(), tree.toStringTree(parser));
        Assertions.assertTrue(types.iterator().next().getText().startsWith("Tuple("), tree.toStringTree(parser));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(types.iterator().next(), SQLStandardParser.RULE_typeArguments).size());
    }

    @Test
    void parsesAccessControlObjectPrivilegesAndTargets() {
        SQLStandardParser parser = makeParser("""
            GRANT SELECT (badge_code, zone_id), UPDATE (zone_id)
                ON TABLE registry.badges, catalog..archive TO GROUP depot_reader, PUBLIC WITH GRANT OPTION;
            GRANT SELECT ON function TO granted;
            GRANT SET, ALTER SYSTEM ON PARAMETER work_mem TO depot_owner;
            GRANT USAGE ON FOREIGN DATA WRAPPER postgres_fdw TO depot_owner;
            GRANT EXECUTE ON ALL PROCEDURES IN SCHEMA registry, archive TO depot_reader;
            REVOKE GRANT OPTION FOR SELECT ON LARGE OBJECT 123, 456 FROM depot_reader GRANTED BY CURRENT_ROLE RESTRICT;
            """);
        var script = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), script.toStringTree(parser));
        Assertions.assertEquals(6, script.sqlQuery().size());

        var grant = script.sqlQuery(0).sqlQueryBody().sqlAccessControlStatement().accessGrantStatement();
        var privileges = grant.accessObjectPrivileges().accessPrivilegeList().accessPrivilege();
        Assertions.assertEquals(List.of("SELECT(badge_code,zone_id)", "UPDATE(zone_id)"),
            privileges.stream().map(privilege -> privilege.getText()).toList());
        var target = grant.accessObjectPrivileges().accessPrivilegeTarget().accessNamedTarget();
        Assertions.assertEquals("TABLE", target.accessNamedTargetKind().getText());
        Assertions.assertEquals("catalog..archive", target.accessNamedTargetItem(1).accessObjectName().getText());
        Assertions.assertEquals("GROUPdepot_reader,PUBLIC", grant.accessGranteeList().getText());
        Assertions.assertEquals("WITHGRANTOPTION", grant.accessGrantOption().getText());

        var implicitGrant = script.sqlQuery(1).sqlQueryBody().sqlAccessControlStatement().accessGrantStatement();
        var implicitTarget = implicitGrant.accessObjectPrivileges().accessPrivilegeTarget().accessNamedTarget();
        Assertions.assertNull(implicitTarget.accessNamedTargetKind());
        Assertions.assertEquals("function", implicitTarget.getText());
        var allInSchema = script.sqlQuery(4).sqlQueryBody().sqlAccessControlStatement().accessGrantStatement()
            .accessObjectPrivileges().accessPrivilegeTarget().accessAllInSchemaTarget();
        Assertions.assertEquals("ALLPROCEDURESINSCHEMAregistry,archive", allInSchema.getText());

        var revoke = script.sqlQuery(5).sqlQueryBody().sqlAccessControlStatement().accessRevokeStatement();
        Assertions.assertEquals("GRANTOPTIONFOR", revoke.accessRevokeGrantOption().getText());
        Assertions.assertEquals("LARGEOBJECT123,456",
            revoke.accessObjectPrivileges().accessPrivilegeTarget().accessLargeObjectTarget().getText());
        Assertions.assertEquals("GRANTEDBYCURRENT_ROLE", revoke.accessGrantor().getText());
        Assertions.assertEquals("RESTRICT", revoke.accessRevokeBehavior().getText());
    }

    @Test
    void parsesAccessControlRoutineSignatures() {
        SQLStandardParser parser = makeParser("""
            GRANT EXECUTE ON ROUTINE registry.rollup(
                IN item bigint, OUT "current weight" DOUBLE PRECISION, INOUT state registry.route_state,
                VARIADIC bins text[], timestamp(3) without time zone, numeric(10,2)
            ), registry.reset(), registry.rebuild TO depot_reader
            """);
        var query = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), query.toStringTree(parser));
        var target = query.sqlQuery(0).sqlQueryBody().sqlAccessControlStatement().accessGrantStatement()
            .accessObjectPrivileges().accessPrivilegeTarget().accessRoutineTarget();
        var arguments = target.accessRoutineReference(0).accessRoutineSignature().accessRoutineArgument();
        Assertions.assertEquals(6, arguments.size());
        Assertions.assertEquals("IN", arguments.get(0).accessRoutineArgumentMode().getText());
        Assertions.assertEquals("\"current weight\"", arguments.get(1).accessRoutineArgumentName().getText());
        Assertions.assertEquals("DOUBLEPRECISION", arguments.get(1).accessRoutineArgumentType().getText());
        Assertions.assertEquals("registry.route_state", arguments.get(2).accessRoutineArgumentType().getText());
        Assertions.assertEquals("VARIADIC", arguments.get(3).accessRoutineArgumentMode().getText());
        Assertions.assertEquals("text[]", arguments.get(3).accessRoutineArgumentType().getText());
        Assertions.assertNull(arguments.get(4).accessRoutineArgumentName());
        Assertions.assertEquals("numeric(10,2)", arguments.get(5).accessRoutineArgumentType().getText());
        Assertions.assertEquals("()", target.accessRoutineReference(1).accessRoutineSignature().getText());
        Assertions.assertNull(target.accessRoutineReference(2).accessRoutineSignature());
    }

    @Test
    void parsesAccessControlMembershipAndDefaultActions() {
        SQLStandardParser parser = makeParser("""
            GRANT usage, depot_writer TO shift_runner WITH SET TRUE GRANTED BY depot_owner;
            REVOKE INHERIT OPTION FOR depot_reader FROM shift_runner CASCADE;
            ALTER DEFAULT PRIVILEGES FOR USER depot_owner, shift_owner IN SCHEMA registry, archive
                GRANT ALL PRIVILEGES ON LARGE OBJECTS TO shift_runner WITH GRANT OPTION;
            ALTER DEFAULT PRIVILEGES REVOKE GRANT OPTION FOR SELECT ON TABLES FROM depot_reader CASCADE;
            ALTER DEFAULT PRIVILEGES GRANT depot_reader TO shift_runner WITH ADMIN OPTION;
            """);
        var script = parser.sqlQueries();
        String context = script.toStringTree(parser);
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), context);
        Assertions.assertEquals(5, script.sqlQuery().size());

        var grant = script.sqlQuery(0).sqlQueryBody().sqlAccessControlStatement().accessGrantStatement();
        Assertions.assertNull(grant.accessObjectPrivileges());
        Assertions.assertEquals("usage,depot_writer", grant.accessRoleList().getText());
        Assertions.assertEquals("WITHSETTRUE", grant.accessRoleGrantOption().getText());
        Assertions.assertEquals("GRANTEDBYdepot_owner", grant.accessGrantor().getText());

        var revoke = script.sqlQuery(1).sqlQueryBody().sqlAccessControlStatement().accessRevokeStatement();
        Assertions.assertNull(revoke.accessObjectPrivileges());
        Assertions.assertEquals("INHERITOPTIONFOR", revoke.accessRevokeRoleOption().getText());
        Assertions.assertEquals("CASCADE", revoke.accessRevokeBehavior().getText());

        var defaults = script.sqlQuery(2).sqlQueryBody().sqlAccessControlStatement().alterDefaultPrivilegesStatement();
        Assertions.assertEquals("FORUSERdepot_owner,shift_owner", defaults.accessDefaultRoleClause().getText());
        Assertions.assertEquals("INSCHEMAregistry,archive", defaults.accessDefaultSchemaClause().getText());
        Assertions.assertEquals("LARGEOBJECTS", defaults.accessGrantStatement().accessObjectPrivileges().accessDefaultTarget().getText());
        var defaultRevoke = script.sqlQuery(3).sqlQueryBody().sqlAccessControlStatement().alterDefaultPrivilegesStatement();
        Assertions.assertEquals("GRANTOPTIONFOR", defaultRevoke.accessRevokeStatement().accessRevokeGrantOption().getText());
        var defaultMembership = script.sqlQuery(4).sqlQueryBody().sqlAccessControlStatement().alterDefaultPrivilegesStatement();
        Assertions.assertEquals("depot_reader", defaultMembership.accessGrantStatement().accessRoleList().getText());
    }

    @Test
    void rejectsMalformedAccessControlClauses() {
        for (String sql : List.of(
            "GRANT SELECT ON badges FROM depot_reader",
            "REVOKE SELECT ON badges TO depot_reader",
            "GRANT SELECT () ON badges TO depot_reader",
            "GRANT UPDATE (zone_id,) ON badges TO depot_reader",
            "GRANT EXECUTE ON FUNCTION f(bigint,) TO depot_reader",
            "GRANT EXECUTE ON FUNCTION f(IN) TO depot_reader",
            "GRANT EXECUTE ON FUNCTION f(*) TO depot_reader",
            "GRANT EXECUTE ON FUNCTION f(bigint ORDER BY bigint) TO depot_reader",
            "GRANT EXECUTE ON FUNCTION f(numeric(10,)) TO depot_reader",
            "GRANT SELECT ON ALL SCHEMAS IN SCHEMA registry TO depot_reader",
            "GRANT SELECT ON LARGE OBJECT 123, label TO depot_reader",
            "GRANT SELECT ON badges TO depot_reader WITH ADMIN OPTION",
            "REVOKE ADMIN OPTION FOR SELECT ON badges FROM depot_reader",
            "GRANT depot_reader TO shift_runner WITH GRANT OPTION",
            "REVOKE GRANT OPTION FOR depot_reader FROM shift_runner",
            "GRANT depot_reader TO shift_runner,",
            "GRANT depot_reader TO shift_runner unexpected",
            "ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLE badges TO depot_reader",
            "ALTER DEFAULT PRIVILEGES GRANT EXECUTE ON PROCEDURES TO depot_reader",
            "ALTER DEFAULT PRIVILEGES GRANT SELECT ON TABLES TO depot_reader GRANTED BY depot_owner",
            "ALTER DEFAULT PRIVILEGES REVOKE depot_reader FROM shift_runner GRANTED BY depot_owner",
            "EXPLAIN GRANT SELECT ON badges TO depot_reader"
        )) {
            SQLStandardParser parser = makeParser(sql);
            var query = parser.sqlQueries();
            Assertions.assertTrue(parser.getNumberOfSyntaxErrors() > 0, () -> query.toStringTree(parser));
        }
    }

    @Test
    void preservesAccessControlWordsAsIdentifiersAndOtherAlterStatements() {
        SQLStandardParser parser = makeParser("""
            SELECT grant, revoke, privileges, granted, admin, inherit, routine, parameter, tablespace FROM grant;
            ALTER TABLE registry.badges RENAME COLUMN badge_code TO serial_no;
            """);
        var script = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), script.toStringTree(parser));
        Assertions.assertTrue(Trees.findAllRuleNodes(script, SQLStandardParser.RULE_sqlAccessControlStatement).isEmpty());
        Assertions.assertEquals(9, Trees.findAllRuleNodes(script, SQLStandardParser.RULE_selectSublist).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(script, SQLStandardParser.RULE_alterTableStatement).size());
    }

    @Test
    void inspectsFollowingSeparatorAtCursorBoundary() {
        Assertions.assertTrue(inspectAtCaret("SELECT a|, b FROM t").predictedWords().contains("AS"));
        Assertions.assertFalse(inspectAtCaret("SELECT a,| b FROM t").predictedWords().contains("AS"));
        Assertions.assertFalse(inspectAtCaret("UPDATE t SET a|= 1").predictedWords().contains("CAST"));
        Assertions.assertTrue(inspectAtCaret("UPDATE t SET a=| 1").predictedWords().contains("CAST"));
        var updateEquals = inspectAtCaret("UPDATE t SET a=|");
        Assertions.assertEquals(updateEquals, inspectAtCaret("UPDATE t SET a= |"));
        Assertions.assertTrue(updateEquals.expectingColumnReference());
        Assertions.assertEquals(inspectAtCaret("UPDATE t SET a=1,|"), inspectAtCaret("UPDATE t SET a=1, |"));
        var beforeWhere = inspectAtCaret("UPDATE t SET a=| WHERE a=2");
        Assertions.assertTrue(beforeWhere.predictedWords().contains("CAST"));
        Assertions.assertEquals(beforeWhere, inspectAtCaret("UPDATE t SET a= | WHERE a=2"));
        var commaBeforeWhere = inspectAtCaret("UPDATE t SET a=1,| WHERE a=2");
        Assertions.assertTrue(commaBeforeWhere.expectingColumnReference());
        Assertions.assertEquals(commaBeforeWhere, inspectAtCaret("UPDATE t SET a=1, | WHERE a=2"));

        var selectComma = inspectAtCaret("SELECT a,| FROM t");
        Assertions.assertFalse(selectComma.expectingColumnName());
        Assertions.assertTrue(selectComma.predictedWords().contains("CAST"));
        var selectCommaSpace = inspectAtCaret("SELECT a, | FROM t");
        Assertions.assertEquals(selectComma, selectCommaSpace);
        Assertions.assertEquals(inspectAtCaret("SELECT COALESCE(x,|y) FROM t"),
            inspectAtCaret("SELECT COALESCE(x, |y) FROM t"));
        var openParen = inspectAtCaret("SELECT COALESCE(|x, y) FROM t");
        Assertions.assertTrue(openParen.expectingColumnReference());
        Assertions.assertEquals(openParen, inspectAtCaret("SELECT COALESCE( |x, y) FROM t"));
        var closeParen = inspectAtCaret("SELECT COALESCE(x, y)| FROM t");
        Assertions.assertTrue(closeParen.predictedWords().contains("AS"));
        Assertions.assertEquals(closeParen, inspectAtCaret("SELECT COALESCE(x, y) | FROM t"));

        Assertions.assertEquals(inspectAtCaret("SELECT x FROM t WHERE x=|"),
            inspectAtCaret("SELECT x FROM t WHERE x= |"));
        var plus = inspectAtCaret("SELECT x +| y FROM t");
        Assertions.assertTrue(plus.predictedWords().contains("CAST"));
        Assertions.assertEquals(plus, inspectAtCaret("SELECT x + | y FROM t"));
        var lessThan = inspectAtCaret("SELECT x FROM t WHERE x<| y");
        Assertions.assertTrue(lessThan.predictedWords().contains("CAST"));
        Assertions.assertEquals(lessThan, inspectAtCaret("SELECT x FROM t WHERE x< | y"));
        Assertions.assertEquals(inspectAtCaret("SELECT CAST(x AS INT)::|"),
            inspectAtCaret("SELECT CAST(x AS INT):: |"));
        Assertions.assertEquals(inspectAtCaret("SELECT x FROM t WHERE x=:|p"),
            inspectAtCaret("SELECT x FROM t WHERE x=: |p"));
        Assertions.assertTrue(inspectAtCaret("SELECT a FROM t;|").predictedWords().isEmpty());
        Assertions.assertTrue(inspectAtCaret("SELECT a FROM t; |").predictedWords().isEmpty());
    }

    @NotNull
    private static LSMInspections.SyntaxInspectionResult inspectAtCaret(@NotNull String marked) {
        int position = marked.indexOf('|');
        SQLStandardParser parser = makeParser(marked.substring(0, position) + marked.substring(position + 1));
        var tree = parser.sqlQueries();
        tree.fixup(parser);
        return new LSMInspections(BasicSQLDialect.INSTANCE, tree).prepareAbstractSyntaxInspection(position);
    }

    private static void assertPartialNativeControlFlow(
        @NotNull String sql, @NotNull SQLDialectFeatures.ProceduralSyntaxFamily family, int rule
    ) {
        SQLStandardParser parser = makeParser(sql, family);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(parser.sqlQuery(), rule).size(), sql);
    }

    @Test
    void distinguishesPrefixedTemporaryTableFromHashCommentByDialect() {
        String sql = "CREATE PROCEDURE p AS BEGIN CREATE TABLE #scratch (id int); SELECT id FROM #scratch; END";
        LSMAnalyzerParameters parameters = createParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC, false);
        var parser = makeParser(sql, parameters);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_createTableStatement).size());
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors());

        LSMAnalyzerParameters hashComments = createParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC, true);
        var comment = new SQLStandardLexer(CharStreams.fromString("#scratch"), hashComments).nextToken();
        Assertions.assertEquals(Token.HIDDEN_CHANNEL, comment.getChannel());
    }

    private static void assertPartialStatement(@NotNull String sql, int statementRule) {
        SQLStandardParser parser = makeParser(sql);
        var tree = parser.sqlQuery();
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, statementRule).size(), sql);
    }

    @NotNull
    private static SQLStandardParser makeParser(@NotNull String sql) {
        return makeParser(sql, SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC);
    }

    @NotNull
    private static SQLStandardParser makeParserWithTypes(
        @NotNull String sql, @NotNull Set<String> extraModifiers, @NotNull Collection<String> knownTypes
    ) {
        return makeParserWithModifiers(sql, extraModifiers, Set.of("IN", "OUT"), knownTypes);
    }

    @NotNull
    private static SQLStandardParser makeParserWithModifiers(
        @NotNull String sql, @NotNull Set<String> extraTypeModifiers,
        @NotNull Set<String> signatureModifiers, @NotNull Collection<String> knownTypes
    ) {
        var dialect = new BasicSQLDialect() {
            @Override
            public Collection<String> getDataTypes(@Nullable org.jkiss.dbeaver.model.DBPDataSource dataSource) {
                return knownTypes;
            }

            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    public Set<String> getTypeModifierKeywords() {
                        var modifiers = new java.util.HashSet<>(SQLDialectFeatures.Default.getInstance().getTypeModifierKeywords());
                        modifiers.addAll(extraTypeModifiers);
                        return Set.copyOf(modifiers);
                    }

                    @Override
                    public Set<String> getSignatureModifierKeywords() {
                        return signatureModifiers;
                    }
                };
            }
        };
        return makeParser(sql, createParameters(dialect));
    }

    @NotNull
    private static SQLStandardParser makeParser(@NotNull String sql, @NotNull SQLDialectFeatures.ProceduralSyntaxFamily family) {
        return makeParser(sql, createParameters(family, false));
    }

    private static SQLStandardParser makeParser(@NotNull String sql, @NotNull LSMAnalyzerParameters parameters) {
        return new SQLStandardTestAnalyzer(parameters).prepare(sql, null);
    }

    @NotNull
    private static LSMAnalyzerParameters createParameters(
        @NotNull SQLDialectFeatures.ProceduralSyntaxFamily family, boolean hashComments
    ) {
        var dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return new String[0][];
            }

            @NotNull
            @Override
            public String[] getSingleLineComments() {
                return hashComments ? new String[]{"#"} : new String[0];
            }

            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @NotNull
                    @Override
                    public SQLDialectFeatures.ProceduralSyntaxFamily getProceduralSyntaxFamily() {
                        return family;
                    }

                    @NotNull
                    @Override
                    public SQLDialectFeatures.TrailingSelectIntoSupport getTrailingSelectIntoSupport() {
                        return family == SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL
                            ? SQLDialectFeatures.TrailingSelectIntoSupport.PROCEDURAL : SQLDialectFeatures.TrailingSelectIntoSupport.NONE;
                    }
                };
            }
        };
        return createParameters(dialect);
    }

    private static LSMAnalyzerParameters createParameters(@NotNull SQLDialect dialect) {
        var preferences = new SimplePreferenceStore() {
            @Override
            public void save() {
                // In-memory test preferences.
            }
        };
        var syntaxManager = new SQLSyntaxManager(preferences);
        syntaxManager.init(dialect, preferences);
        return LSMAnalyzerParameters.forDialect(dialect, syntaxManager);
    }

    @NotNull
    private static LSMAnalyzerParameters createCallParameters(@NotNull SQLDialectFeatures.ProceduralSyntaxFamily family) {
        var dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return new String[][]{{"[", "]"}, {"\"", "\""}};
            }

            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @NotNull
                    @Override
                    public SQLDialectFeatures.ProceduralSyntaxFamily getProceduralSyntaxFamily() {
                        return family;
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
        preferences.setValue(ModelPreferences.SQL_PARAMETERS_ENABLED, true);
        preferences.setValue(ModelPreferences.SQL_ANONYMOUS_PARAMETERS_ENABLED, true);
        var syntaxManager = new SQLSyntaxManager(preferences);
        syntaxManager.init(dialect, preferences);
        return LSMAnalyzerParameters.forDialect(dialect, syntaxManager);
    }

    private static void assertAccepted(@NotNull String sql) {
        LSMAnalyzerParameters parameters = createParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC, false);
        var errors = new SQLStandardTestAnalyzer.Errors();
        var parser = new SQLStandardTestAnalyzer(parameters).prepare(sql, errors);
        ((CommonTokenStream) parser.getInputStream()).fill();
        var tree = parser.sqlQueries();

        Assertions.assertTrue(errors.isEmpty(), () -> errors.describe() + "\n" + tree.toStringTree(parser));
    }

    private record GrammarCase(@NotNull String name, @NotNull String sql) {
    }

    private static final class SyntaxErrorCollector extends BaseErrorListener {
        private final List<String> errors = new ArrayList<>();

        @Override
        public void syntaxError(
            @NotNull Recognizer<?, ?> recognizer,
            @Nullable Object offendingSymbol,
            int line,
            int charPositionInLine,
            @NotNull String message,
            @Nullable RecognitionException exception
        ) {
            errors.add("line " + line + ":" + charPositionInLine + " " + message);
        }

        boolean isEmpty() {
            return errors.isEmpty();
        }

        @NotNull
        String describe() {
            return String.join("\n", errors);
        }
    }
}
