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
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.stm.LSMInspections;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public class SQLStandardGrammarAcceptanceTest extends DBeaverUnitTest {
    private static final List<GrammarCase> CASES = List.of(
        new GrammarCase("object privileges",
            "GRANT SELECT, UPDATE (title) ON TABLE music.album, music.track TO reader, editor WITH GRANT OPTION;"),
        new GrammarCase("grant option", "REVOKE GRANT OPTION FOR SELECT ON music.album FROM reader CASCADE;"),
        new GrammarCase("schema privileges", "GRANT USAGE ON SCHEMA music TO PUBLIC;"),
        new GrammarCase("wildcard privileges", "GRANT ALL PRIVILEGES ON music.* TO reader;"),
        new GrammarCase("role membership", "GRANT reporting TO reader; REVOKE reporting FROM reader;"),
        new GrammarCase("show tables", "SHOW TABLES FROM music LIKE 'album%';"),
        new GrammarCase("show columns", "SHOW FULL COLUMNS FROM music.album WHERE name = 'title';"),
        new GrammarCase("show definition", "SHOW CREATE TABLE music.album;"),
        new GrammarCase("show grants", "SHOW GRANTS FOR reader;"),
        new GrammarCase("metadata keywords as names", "SELECT tables, columns, privileges FROM information_schema.tables;"),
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
        new GrammarCase("dbeaver#36541 LEFT JOIN LATERAL", """
            SELECT * FROM prt1 t1 LEFT JOIN LATERAL
              (SELECT t2.a AS t2a, t3.a AS t3a, least(t1.a,t2.a,t3.b) FROM prt1 t2 JOIN prt2 t3 ON (t2.a = t3.b)) ss
              ON t1.a = ss.t2a WHERE t1.b = 0 ORDER BY t1.a;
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
                   -EXTRACT(DAY FROM ts) + 1, vendor extension(x), -vendor extension(x),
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
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyWordsWithPropertyBased).size(), context);
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_anyWordsWithPropertySignedBased).size(), context);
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
        parser.setProfile(true);
        var tree = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_routineDefinition).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralIf).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralLoop).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralBlock).size());
        Assertions.assertEquals(4, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_proceduralDeclaration).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_createTableStatement).size());
        Assertions.assertEquals(6, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_insertStatement).size());
        // Assert prediction work, not wall-clock time: this used to look through nearly the entire 533-token input.
        long maximumLookahead = Arrays.stream(parser.getParseInfo().getDecisionInfo())
            .filter(info -> {
                int rule = parser.getATN().decisionToState.get(info.decision).ruleIndex;
                return rule == SQLStandardParser.RULE_proceduralStatements ||
                    rule == SQLStandardParser.RULE_proceduralStatement || rule == SQLStandardParser.RULE_proceduralCondition;
            })
            .mapToLong(info -> info.LL_MaxLook).max().orElse(0);
        Assertions.assertTrue(maximumLookahead < 64, () -> "Procedural lookahead: " + maximumLookahead);
    }

    @Test
    void keepsTypedAndUntypedDeclarationInitializersInTheirOwnNodes() {
        SQLStandardParser parser = makeParser("CREATE PROCEDURE p AS BEGIN " +
            "DECLARE typed_value numeric DEFAULT 1; DECLARE untyped_value DEFAULT 2; " +
            "SELECT typed_value + untyped_value; END");
        var tree = parser.sqlQueries();
        Assertions.assertEquals(0, parser.getNumberOfSyntaxErrors(), tree.toStringTree(parser));
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_localVariableDeclaration).size());
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_localTypedVariable).size());
        Assertions.assertEquals(2, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_valueExpression).stream()
            .filter(value -> value.getParent() instanceof SQLStandardParser.LocalTypedVariableContext ||
                value.getParent() instanceof SQLStandardParser.LocalVariableDeclarationContext).count());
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
        Assertions.assertEquals(1, Trees.findAllRuleNodes(sharedTree, SQLStandardParser.RULE_localVariableDeclaration).size());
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
        Assertions.assertEquals(1, Trees.findAllRuleNodes(tree, SQLStandardParser.RULE_localVariableDeclaration).size());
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
        SQLStandardLexer lexer = new SQLStandardLexer(CharStreams.fromString(sql), parameters);
        var parser = new SQLStandardParser(new CommonTokenStream(lexer), parameters);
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
        var lexer = new SQLStandardLexer(CharStreams.fromString(sql), parameters);
        lexer.removeErrorListeners();
        var parser = new SQLStandardParser(new CommonTokenStream(lexer), parameters);
        parser.removeErrorListeners();
        return parser;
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

    private static void assertAccepted(@NotNull String sql) {
        var lexerErrors = new SyntaxErrorCollector();
        LSMAnalyzerParameters parameters = createParameters(SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC, false);
        var lexer = new SQLStandardLexer(CharStreams.fromString(sql), parameters);
        lexer.removeErrorListeners();
        lexer.addErrorListener(lexerErrors);

        var tokens = new CommonTokenStream(lexer);
        tokens.fill();

        var parserErrors = new SyntaxErrorCollector();
        var parser = new SQLStandardParser(tokens, parameters);
        parser.removeErrorListeners();
        parser.addErrorListener(parserErrors);
        var tree = parser.sqlQueries();

        Assertions.assertAll(
            () -> Assertions.assertTrue(lexerErrors.isEmpty(), () -> "Lexer errors:\n" + lexerErrors.describe()),
            () -> Assertions.assertTrue(parserErrors.isEmpty(),
                () -> "Parser errors:\n" + parserErrors.describe() + "\n" + tree.toStringTree(parser))
        );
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
