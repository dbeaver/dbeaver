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
package org.jkiss.dbeaver.model.sql;

import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueAggregateCallExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueAggregateCallExpression.Quantifier;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueConstantExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFlattenedExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueListaggOverflowExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueNullTreatmentExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueJsonNavigationExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueOperatorExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueSpecialCallExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueSubqueryExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTupleElementExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueWindowExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryWindowSpecification;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryGroupingModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryGroupingModel.Kind;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQuerySelectionResultColumnSpec;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Cross-dialect fixtures for structures documented by at least five database engines.
 * A fixture illustrates the shared syntax shape, not the set of functions or modifier combinations accepted
 * by each server. All statements are recognized with the shared editor dialect and are not executed.
 */
public class SQLQueryAggregateWindowModelTest extends DBeaverUnitTest {

    @Test
    void emptyInListsRetainBooleanType() {
        String sql = "SELECT 1 IN (), 1 NOT IN ()";
        var model = recognize(sql);
        Assertions.assertEquals(DBPDataKind.BOOLEAN, selectExpression(model, sql, "1 IN ()").getValueType().getDataKind());
        Assertions.assertEquals(DBPDataKind.BOOLEAN, selectExpression(model, sql, "1 NOT IN ()").getValueType().getDataKind());
    }

    @Test
    void scalarOperatorsKeepPrecedenceAndResolveTheirOperands() {
        String expression = "1 + 6 DIV 2";
        String sql = "SELECT " + expression;
        var addition = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(recognize(sql), sql, expression));
        Assertions.assertEquals("+", addition.getOperator().getTextContent());
        var division = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, addition.getOperands().getLast());
        Assertions.assertEquals("DIV", division.getOperator().getTextContent());
        Assertions.assertEquals(List.of("6", "2"), texts(division.getOperands()));
    }

    @Test
    void distanceIsNumericBeforeComparison() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsPostgreSQLSymbolicOperators() {
                return true;
            }
        };
        String expression = "x <-> y < 3";
        String sql = "SELECT " + expression + " FROM (SELECT 1 AS x, 2 AS y) items";
        var model = recognize(sql, features);
        var comparison = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(model, sql, expression));
        Assertions.assertEquals(DBPDataKind.BOOLEAN, comparison.getValueType().getDataKind());
        var distance = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, comparison.getOperands().getFirst());
        Assertions.assertEquals(DBPDataKind.NUMERIC, distance.getValueType().getDataKind());
        Assertions.assertEquals("<->", distance.getOperator().getTextContent());
        Assertions.assertEquals(List.of("x", "y"), texts(distance.getOperands()));
    }

    @Test
    void postgreSqlExistenceKeepsOperandsUnderComparison() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsPostgreSQLSymbolicOperators() {
                return true;
            }
        };
        String expression = "doc ? 'key' = TRUE";
        String sql = "SELECT " + expression + " FROM (SELECT '{}' AS doc) items";
        var model = recognize(sql, features);
        var comparison = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(model, sql, expression));
        var exists = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, comparison.getOperands().getFirst());
        Assertions.assertEquals(DBPDataKind.BOOLEAN, exists.getValueType().getDataKind());
        Assertions.assertEquals("?", exists.getOperator().getTextContent());
        Assertions.assertEquals(List.of("doc", "'key'"), texts(exists.getOperands()));
        assertInputColumn(model, sql, sql.indexOf("doc"), 0);
    }

    @Test
    void oraclePriorBindsToItsOperandAndRetainsItsType() {
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public Set<VendorExpressionSyntax> getVendorExpressionSyntax() {
                return Set.of(VendorExpressionSyntax.ORACLE_OPERATORS);
            }
        };
        String expression = "PRIOR a + 1 ^= b";
        String sql = "SELECT " + expression + " FROM (SELECT 2 AS a, 3 AS b) items";
        var model = recognize(sql, features);
        var comparison = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(model, sql, expression));
        Assertions.assertEquals(DBPDataKind.BOOLEAN, comparison.getValueType().getDataKind());
        Assertions.assertEquals("^=", comparison.getOperator().getTextContent());
        var addition = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, comparison.getOperands().getFirst());
        Assertions.assertEquals("+", addition.getOperator().getTextContent());
        var prior = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, addition.getOperands().getFirst());
        Assertions.assertEquals(SQLQueryValueOperatorExpression.Kind.PRIOR, prior.getKind());
        Assertions.assertEquals("PRIOR", prior.getOperator().getTextContent());
        Assertions.assertEquals(List.of("a"), texts(prior.getOperands()));
        Assertions.assertEquals(DBPDataKind.NUMERIC, prior.getValueType().getDataKind());
        assertInputColumn(model, sql, sql.indexOf("a +"), 0);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "CAST('[1,2)' AS int4range) << CAST('[3,4)' AS int4range); <<; UNKNOWN",
        "CAST('(1,1)' AS point) >> CAST('(0,0)' AS point); >>; UNKNOWN",
        "CAST('(1,1)' AS point) ~= CAST('(1,1)' AS point); ~=; BOOLEAN",
        "CAST('(1,1)' AS point) <=> CAST('(1,1)' AS point); <=>; NUMERIC",
        "CAST('[1,2)' AS int4range) -|- CAST('[2,3)' AS int4range); -|-; BOOLEAN",
        "4 << 1; <<; NUMERIC",
        "CAST(4 AS bigint) >> 1; >>; UNKNOWN",
        "B'010' << 1; <<; BINARY",
        "CAST('010' AS bit(3)) >> 1; >>; UNKNOWN",
        "a << b; <<; UNKNOWN",
        "CAST('[1,2)' AS int4range) << b; <<; UNKNOWN",
        "4.5 >> 1; >>; UNKNOWN"
    })
    void postgreSqlSymbolicOperatorsUseOnlyKnownTypesWithoutMetadata(
        @NotNull String expression, @NotNull String token, @NotNull DBPDataKind expectedType
    ) {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsPostgreSQLSymbolicOperators() {
                return true;
            }
        };
        String sql = "SELECT " + expression + " FROM items";
        var operator = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class,
            selectExpression(recognize(sql, features), sql, expression));
        Assertions.assertEquals(token, operator.getOperator().getTextContent());
        int tokenStart = expression.indexOf(" " + token + " ");
        Assertions.assertEquals(List.of(expression.substring(0, tokenStart), expression.substring(tokenStart + token.length() + 2)),
            texts(operator.getOperands()));
        Assertions.assertEquals(expectedType, operator.getValueType().getDataKind());
    }

    @Test
    void sharedXorGroupsAndBeforeOrAndBangBeforeComparison() {
        String expression = "!a <=> 1 AND b XOR c OR d";
        String sql = "SELECT " + expression + " FROM (SELECT 0 AS a, TRUE AS b, FALSE AS c, TRUE AS d) items";
        var model = recognize(sql);
        var or = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(model, sql, expression));
        var xor = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, or.getOperands().getFirst());
        Assertions.assertEquals(DBPDataKind.BOOLEAN, xor.getValueType().getDataKind());
        Assertions.assertEquals(List.of("!a <=> 1 AND b", "c"), texts(xor.getOperands()));
        var and = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, xor.getOperands().getFirst());
        var comparison = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, and.getOperands().getFirst());
        Assertions.assertEquals("<=>", comparison.getOperator().getTextContent());
        Assertions.assertEquals(DBPDataKind.BOOLEAN, comparison.getValueType().getDataKind());
        var bang = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, comparison.getOperands().getFirst());
        Assertions.assertEquals("!", bang.getOperator().getTextContent());
        Assertions.assertEquals(List.of("a"), texts(bang.getOperands()));
        assertInputColumn(model, sql, sql.indexOf("a <=>"), 0);
    }

    @Test
    void sharedInfixRegexRetainsBothInputOperands() {
        String expression = "a NOT RLIKE pat";
        String sql = "SELECT " + expression + " FROM (SELECT 'text' AS a, 'pattern' AS pat) items";
        var model = recognize(sql);
        var operator = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(model, sql, expression));
        Assertions.assertEquals("NOT RLIKE", operator.getOperator().getTextContent());
        Assertions.assertEquals(List.of("a", "pat"), texts(operator.getOperands()));
        Assertions.assertEquals(DBPDataKind.BOOLEAN, operator.getValueType().getDataKind());
        assertInputColumn(model, sql, sql.indexOf("a NOT"), 0);
        assertInputColumn(model, sql, sql.indexOf("pat FROM"), 1);
    }

    @Test
    void mysqlMatchScoreAndItsComparisonRemainDistinctUnderLogicalAnd() {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsMatchAgainst() {
                return true;
            }

            @Override
            public boolean usesDoubleAmpersandForLogicalAnd() {
                return true;
            }
        };
        String matchText = "MATCH(title, body) AGAINST ('book' IN BOOLEAN MODE)";
        String expression = matchText + " > 0 && id = 1";
        String sql = "SELECT " + expression + " FROM (SELECT 'title' AS title, 'body' AS body, 1 AS id) items";
        var model = recognize(sql, features);
        var and = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, selectExpression(model, sql, expression));
        Assertions.assertEquals(DBPDataKind.BOOLEAN, and.getValueType().getDataKind());
        Assertions.assertEquals(List.of(matchText + " > 0", "id = 1"), texts(and.getOperands()));
        var comparison = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, and.getOperands().getFirst());
        var match = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, comparison.getOperands().getFirst());
        Assertions.assertEquals(DBPDataKind.NUMERIC, match.getValueType().getDataKind());
        Assertions.assertEquals(List.of("title", "body", "'book'"), texts(match.getOperands()));
        assertInputColumn(model, sql, sql.indexOf("title, body"), 0);
    }

    @Test
    void matchPredicatesResolveValueOperandsAndRecoverWithoutThem() {
        String expression = "body MATCH_ANY pattern";
        String incomplete = "items.body MATCH";
        String sql = "SELECT " + expression + ", " + incomplete + " FROM (SELECT 'text' AS body, 'term' AS pattern) items";
        var model = recognize(sql);
        Assertions.assertEquals(DBPDataKind.BOOLEAN, selectExpression(model, sql, expression).getValueType().getDataKind());
        var unfinishedMatch = selectExpression(model, sql, incomplete);
        Assertions.assertEquals(DBPDataKind.BOOLEAN, unfinishedMatch.getValueType().getDataKind());
        Assertions.assertEquals(incomplete, unfinishedMatch.getExprContent());
        assertInputColumn(model, sql, sql.indexOf("pattern,"), 1);
        assertInputColumn(model, sql, sql.indexOf(incomplete) + "items.".length(), 0);
    }

    @ParameterizedTest
    @CsvSource({
        "MATCH, false, UNKNOWN, scalarSubquery",
        "MATCH, true, NUMERIC, scalarSubquery",
        "MATCH UNIQUE FULL, false, UNKNOWN, tableSubquery",
        "MATCH UNIQUE FULL, true, UNKNOWN, tableSubquery",
        "MATCH_ANY, false, NUMERIC, scalarSubquery",
        "MATCH_ANY, true, NUMERIC, scalarSubquery"
    })
    void matchSubqueryUsesDialectSemanticsOnlyWhenDirectAndUnmodified(
        @NotNull String operator, boolean scalarBareMatch, @NotNull DBPDataKind expectedType, @NotNull String syntaxOwner
    ) {
        var features = new AbstractSQLDialectFeatures() {
            @Override
            public boolean usesScalarSubqueryForBareMatch() {
                return scalarBareMatch;
            }
        };
        String nested = "(SELECT term FROM (SELECT 2 AS term) rhs)";
        String subquery = "(SELECT " + nested + ")";
        String expression = "body " + operator + " " + subquery;
        String sql = "SELECT " + expression + " FROM (SELECT 1 AS body) items";
        var model = recognize(sql, features);
        var match = selectExpression(model, sql, expression);
        assertLocation(match, sql, expression);
        Assertions.assertEquals(DBPDataKind.BOOLEAN, match.getValueType().getDataKind());
        var operand = Assertions.assertInstanceOf(SQLQueryValueSubqueryExpression.class, model.findNodeContaining(sql.indexOf(subquery)));
        assertLocation(operand, sql, subquery);
        Assertions.assertEquals(syntaxOwner, operand.getSyntaxNode().getParentNode().getNodeName());
        Assertions.assertEquals(expectedType, operand.getValueType().getDataKind());
        var inner = Assertions.assertInstanceOf(SQLQueryValueSubqueryExpression.class, model.findNodeContaining(sql.indexOf(nested)));
        Assertions.assertEquals(DBPDataKind.NUMERIC, inner.getValueType().getDataKind());
        var term = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("term FROM")));
        Assertions.assertNotNull(term.getColumnIfTrivialExpression());
    }

    @Test
    void matchKeepsSubqueryAndArithmeticInTheSameValueOperand() {
        String expression = "1 MATCH (SELECT 2) + 1";
        String sql = "SELECT " + expression;
        var model = recognize(sql);
        var match = selectExpression(model, sql, expression);
        assertLocation(match, sql, expression);
        Assertions.assertEquals(DBPDataKind.BOOLEAN, match.getValueType().getDataKind());
        var operand = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class, model.findNodeContaining(sql.lastIndexOf("+")));
        assertLocation(operand, sql, "(SELECT 2) + 1");
        var subquery = Assertions.assertInstanceOf(SQLQueryValueSubqueryExpression.class, operand.getOperands().getFirst());
        Assertions.assertEquals(DBPDataKind.NUMERIC, subquery.getValueType().getDataKind());
    }

    @Test
    void specialStringCallRetainsOperandRoles() {
        String expression = "SUBSTRING(s FROM 1 FOR 2)";
        String sql = "SELECT " + expression + " FROM (SELECT 'text' AS s) items";
        var model = recognize(sql);
        var call = Assertions.assertInstanceOf(SQLQueryValueSpecialCallExpression.StringCall.class, selectExpression(model, sql, expression));
        Assertions.assertEquals(List.of(SQLQueryValueSpecialCallExpression.Role.SOURCE,
            SQLQueryValueSpecialCallExpression.Role.START, SQLQueryValueSpecialCallExpression.Role.LENGTH),
            call.getArguments().stream().map(SQLQueryValueSpecialCallExpression.Argument::role).toList());
        assertInputColumn(model, sql, sql.indexOf("s FROM"), 0);
    }

    @Test
    void hexadecimalLiteralRetainsTheDialectTypeAndSpelling() {
        String expression = "0xCAFE";
        String sql = "SELECT " + expression;
        var features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public DBPDataKind getHexadecimalLiteralDataKind() {
                return DBPDataKind.BINARY;
            }
        };
        var value = selectExpression(recognize(sql, features), sql, expression);
        Assertions.assertEquals(DBPDataKind.BINARY, value.getValueType().getDataKind());
        assertLocation(value, sql, expression);
        Assertions.assertEquals(DBPDataKind.UNKNOWN, selectExpression(recognize(sql), sql, expression).getValueType().getDataKind());
    }

    @Test
    void xmlAndJsonCallsRetainTheirOperandRoles() {
        String element = "XMLELEMENT(NAME label, v)";
        String parse = "XMLPARSE(DOCUMENT v)";
        String json = "JSON_OBJECTAGG(k:v)";
        String sql = "SELECT " + element + ", " + parse + ", " + json + " FROM (SELECT 'key' AS k, 'text' AS v) items";
        var model = recognize(sql);
        var xml = Assertions.assertInstanceOf(SQLQueryValueSpecialCallExpression.XmlCall.class, selectExpression(model, sql, element));
        var name = xml.getArguments().getFirst();
        Assertions.assertEquals(SQLQueryValueSpecialCallExpression.Role.XML_ELEMENT_NAME, name.role());
        Assertions.assertEquals("label", name.label().getTextContent());
        Assertions.assertNull(name.value());
        Assertions.assertEquals(List.of("v"), texts(xml.getOperands()));
        var parsed = Assertions.assertInstanceOf(SQLQueryValueSpecialCallExpression.XmlCall.class, selectExpression(model, sql, parse));
        Assertions.assertEquals(SQLQueryValueSpecialCallExpression.Role.SOURCE, parsed.getArguments().getFirst().role());
        var aggregate = Assertions.assertInstanceOf(SQLQueryValueSpecialCallExpression.JsonConstructorCall.class,
            selectExpression(model, sql, json));
        Assertions.assertEquals(List.of(SQLQueryValueSpecialCallExpression.Role.KEY, SQLQueryValueSpecialCallExpression.Role.VALUE),
            aggregate.getArguments().stream().map(SQLQueryValueSpecialCallExpression.Argument::role).toList());
        Assertions.assertEquals(List.of("k", "v"), texts(aggregate.getOperands()));
        assertInputColumn(model, sql, sql.indexOf("k:v"), 0);
        assertInputColumn(model, sql, sql.indexOf("k:v") + 2, 1);
    }

    @Test
    void colonNavigationRetainsKeyWithoutAColumnReference() {
        String expression = "doc:field";
        String sql = "SELECT " + expression + " FROM (SELECT 'text' AS doc) items";
        var model = recognize(sql);
        var navigation = Assertions.assertInstanceOf(SQLQueryValueJsonNavigationExpression.class, selectExpression(model, sql, expression));
        Assertions.assertEquals("field", navigation.getLiteralKey().getTextContent());
        Assertions.assertEquals(List.of("doc"), texts(navigation.getOperands()));
        assertInputColumn(model, sql, sql.indexOf("doc:field"), 0);
    }

    @Test
    void parenthesizedColonOperandResolvesAsAnExpression() {
        String expression = "doc:(field)";
        String sql = "SELECT " + expression + " FROM (SELECT 'text' AS doc, 'name' AS field) items";
        var model = recognize(sql);
        var navigation = Assertions.assertInstanceOf(SQLQueryValueJsonNavigationExpression.class, selectExpression(model, sql, expression));
        Assertions.assertNull(navigation.getLiteralKey());
        Assertions.assertEquals(List.of("doc", "field"), texts(navigation.getOperands()));
        assertInputColumn(model, sql, sql.indexOf("field)"), 1);
    }

    @Test
    void tupleOrdinalsKeepTheirReceiverAndSourceRange() {
        String expression = "entries[1].2.1";
        String sql = "SELECT " + expression + " FROM (SELECT ARRAY[1] AS entries) items";
        var model = recognize(sql);
        var outer = Assertions.assertInstanceOf(SQLQueryValueTupleElementExpression.class, selectExpression(model, sql, expression));
        var inner = Assertions.assertInstanceOf(SQLQueryValueTupleElementExpression.class, outer.getReceiver());
        Assertions.assertEquals("1", outer.getOrdinal());
        Assertions.assertEquals("2", inner.getOrdinal());
        int receiverStart = sql.indexOf("entries[1]");
        Assertions.assertEquals(Interval.of(receiverStart, receiverStart + "entries[1]".length() - 1), inner.getReceiver().getInterval());
        assertLocation(outer, sql, expression);
        assertLocation(inner, sql, "entries[1].2");
    }

    @Test
    void tupleOrdinalResolvesTheSelectedFieldType() {
        String expression = "ROW(1, 'label').2";
        String sql = "SELECT " + expression;
        var element = Assertions.assertInstanceOf(SQLQueryValueTupleElementExpression.class,
            selectExpression(recognize(sql), sql, expression));
        Assertions.assertEquals(DBPDataKind.STRING, element.getValueType().getDataKind());
    }

    @Test
    void positionalAndOrdinalLookupsUseRowOrderAndRejectInvalidPositions() throws DBException {
        String expression = "items";
        String sql = "SELECT items FROM (SELECT 1 AS z, 'label' AS a) items";
        var type = selectExpression(recognize(sql), sql, expression).getValueType();
        var monitor = new VoidProgressMonitor();
        Assertions.assertEquals(DBPDataKind.NUMERIC, type.getPositionalMemberType(monitor, 0).getDataKind());
        Assertions.assertEquals(DBPDataKind.NUMERIC, type.getOrdinalMemberType(monitor, 1).getDataKind());
        Assertions.assertEquals(DBPDataKind.STRING, type.getOrdinalMemberType(monitor, -1).getDataKind());
        Assertions.assertNull(type.getPositionalMemberType(monitor, -1));
        Assertions.assertNull(type.getOrdinalMemberType(monitor, 0));
        Assertions.assertNull(type.getOrdinalMemberType(monitor, 3));
        Assertions.assertNull(type.getOrdinalMemberType(monitor, -3));
        Assertions.assertNull(SQLQueryExprType.NUMERIC.getPositionalMemberType(monitor, 0));
        Assertions.assertNull(SQLQueryExprType.NUMERIC.getOrdinalMemberType(monitor, -1));
    }

    @Test
    void negativeTupleOrdinalAndArrayProjectionPreserveFieldTypes() throws Exception {
        String expression = "ROW(1, 'label').-1";
        String arrayProjection = "ARRAY[ROW(1, 'label')].-1";
        String sql = "SELECT " + expression + ", " + arrayProjection;
        var model = recognize(sql);
        Assertions.assertEquals(DBPDataKind.STRING, selectExpression(model, sql, expression).getValueType().getDataKind());
        var array = selectExpression(model, sql, arrayProjection).getValueType();
        Assertions.assertEquals(DBPDataKind.ARRAY, array.getDataKind());
        var field = array.findIndexedItemType(new VoidProgressMonitor(), 1, null);
        Assertions.assertNotNull(field);
        Assertions.assertEquals(DBPDataKind.STRING, field.getDataKind());
    }

    /**
     * Ordinary and star arguments:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-AGGREGATES">PostgreSQL</a>,
     * <a href="https://dev.mysql.com/doc/refman/8.4/en/aggregate-functions.html">MySQL</a>,
     * <a href="https://www.sqlite.org/lang_aggfunc.html">SQLite</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/count-transact-sql">SQL Server</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/COUNT.html">Oracle</a>.
     */
    @Test
    void ordinaryAggregateAndStarHaveDifferentArgumentShapes() {
        String expression = "SUM(x)";
        String starExpression = "COUNT(*)";
        String sql = "SELECT " + expression + ", " + starExpression + " FROM items";
        var model = recognize(sql);
        var sum = assertAggregate(model, sql, expression);
        Assertions.assertEquals(List.of("x"), texts(sum.getOperands()), sql);
        Assertions.assertFalse(sum.isStar(), sql);
        var count = assertAggregate(model, sql, starExpression);
        Assertions.assertTrue(count.isStar(), sql);
        Assertions.assertEquals(List.of(), count.getOperands(), sql);
    }

    /**
     * Aggregate argument quantifiers:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-AGGREGATES">PostgreSQL</a>,
     * <a href="https://dev.mysql.com/doc/refman/8.4/en/aggregate-functions.html">MySQL (DISTINCT)</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/sum-transact-sql">SQL Server</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/Aggregate-Functions.html">Oracle</a>,
     * <a href="https://www.firebirdsql.org/docs/chunk/en/refdocs/fblangref50/fblangref50-aggfuncs-general.html">Firebird</a>,
     * <a href="https://h2database.com/html/functions-aggregate.html">H2</a>.
     */
    @Test
    void distinctAndAllAreModifiersNotArguments() {
        String sql = "SELECT COUNT(DISTINCT x), SUM(ALL y) FROM items";
        var model = recognize(sql);
        var distinct = assertAggregate(model, sql, "COUNT(DISTINCT x)");
        Assertions.assertEquals(Quantifier.DISTINCT, distinct.getQuantifier(), sql);
        Assertions.assertEquals(List.of("x"), texts(distinct.getOperands()), sql);
        var all = assertAggregate(model, sql, "SUM(ALL y)");
        Assertions.assertEquals(Quantifier.ALL, all.getQuantifier(), sql);
        Assertions.assertEquals(List.of("y"), texts(all.getOperands()), sql);
    }

    /**
     * A searched CASE is an expression operand of DISTINCT COUNT:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-AGGREGATES">PostgreSQL</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/COUNT.html">Oracle</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/count-transact-sql">SQL Server</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/r_COUNT.html">Redshift</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/aggregate_functions#count">BigQuery</a>.
     */
    @Test
    void distinctAggregateRetainsSearchedCaseAsOneArgument() {
        String argument = "CASE WHEN k > 0 THEN x END";
        String call = "COUNT(DISTINCT " + argument + ")";
        String sql = "SELECT " + call + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var aggregate = assertAggregate(model, sql, call);
        Assertions.assertEquals(Quantifier.DISTINCT, aggregate.getQuantifier(), sql);
        Assertions.assertEquals(1, aggregate.getOperands().size(), sql);
        assertSyntax(aggregate.getSyntaxNode(), STMKnownRuleNames.functionCallOperand, argument);
        assertInputColumn(model, sql, sql.indexOf("k > 0"), 1);
        assertInputColumn(model, sql, sql.indexOf("x END"), 0);
    }

    /**
     * Aggregate-local ordering:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-AGGREGATES">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/lang_aggfunc.html">SQLite 3.44+</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/aggregates.html#order-by-clause-in-aggregate-functions">DuckDB</a>,
     * <a href="https://trino.io/docs/current/functions/aggregate.html#ordering-during-aggregation">Trino</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/aggregate-function-calls">BigQuery</a>.
     */
    @Test
    void aggregateAndQueryOrderKeysBelongToDifferentNodes() {
        String call = "ARRAY_AGG(x ORDER BY k DESC)";
        String sql = "SELECT k, " + call + " AS collected FROM items GROUP BY k ORDER BY k";
        var model = recognize(sql);
        var aggregate = assertAggregate(model, sql, call);
        Assertions.assertEquals(List.of("x"), texts(aggregate.getOperands()), sql);
        assertModifier(aggregate, STMKnownRuleNames.aggregateOrderByClause, "ORDER BY k DESC");
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var queryOrder = assertSyntax(projection.getSyntaxNode(), STMKnownRuleNames.orderByClause, "ORDER BY k");
        Assertions.assertTrue(queryOrder.getRealInterval().a > aggregate.getInterval().b, sql);
    }

    /**
     * Keyword separator:
     * <a href="https://dev.mysql.com/doc/refman/8.4/en/aggregate-functions.html#function_group-concat">MySQL</a>,
     * <a href="https://mariadb.com/docs/server/reference/sql-functions/aggregate-functions/group_concat">MariaDB</a>,
     * <a href="https://docs.pingcap.com/tidb/stable/aggregate-group-by-functions/">TiDB</a>,
     * <a href="https://docs.starrocks.io/docs/sql-reference/sql-functions/aggregate-functions/group_concat/">StarRocks</a>,
     * <a href="https://docs.singlestore.com/cloud/reference/sql-reference/aggregate-functions/group-concat/">SingleStore</a>.
     */
    @Test
    void keywordSeparatorIsSeparateFromOrderingAndArguments() {
        String call = "GROUP_CONCAT(x ORDER BY k SEPARATOR ';')";
        String sql = "SELECT " + call + " FROM items";
        var aggregate = assertAggregate(recognize(sql), sql, call);
        Assertions.assertEquals(List.of("x"), texts(aggregate.getOperands()), sql);
        assertModifier(aggregate, STMKnownRuleNames.aggregateOrderByClause, "ORDER BY k");
        assertModifier(aggregate, STMKnownRuleNames.separatorClause, "SEPARATOR ';'");
    }

    /**
     * Ordered-set aggregates:
     * <a href="https://www.postgresql.org/docs/19/functions-aggregate.html">PostgreSQL</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/PERCENTILE_CONT.html">Oracle</a>,
     * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=functions-percentile-cont">Db2</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/functions/percentile_cont">Snowflake</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/r_PERCENTILE_CONT.html">Redshift</a>.
     */
    @Test
    void withinGroupRetainsDirectArgumentAndOrderedInput() {
        String call = "PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY x)";
        String sql = "SELECT " + call + " FROM (SELECT 1 AS x) items";
        var model = recognize(sql);
        var aggregate = assertAggregate(model, sql, call);
        Assertions.assertEquals(List.of("0.5"), texts(aggregate.getOperands()), sql);
        assertModifier(aggregate, STMKnownRuleNames.withinGroupClause, "WITHIN GROUP (ORDER BY x)");
        assertInputColumn(model, sql, sql.indexOf("ORDER BY x") + "ORDER BY ".length(), 0);
    }

    /**
     * Ordered aggregate followed by a partition-only window:
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/LISTAGG.html">Oracle</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/functions/listagg">Snowflake</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/r_WF_LISTAGG.html">Redshift</a>,
     * <a href="https://docs.exasol.com/db/latest/sql_references/functions/alphabeticallistfunctions/listagg.htm">Exasol</a>,
     * <a href="https://docs.actian.com/actianingres/12.1/SQLRef/Aggregate_Functions.htm">Ingres</a>.
     */
    @Test
    void orderedAggregateAndWindowOwnDifferentModifiers() {
        String call = "LISTAGG(x, ',') WITHIN GROUP (ORDER BY x)";
        String over = "OVER (PARTITION BY k)";
        String sql = "SELECT " + call + " " + over + " FROM items";
        var model = recognize(sql);
        var window = assertWindow(model, sql, call + " " + over, over);
        var aggregate = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class, window.getCall(), sql);
        assertLocation(aggregate, sql, call);
        assertModifier(aggregate, STMKnownRuleNames.withinGroupClause, "WITHIN GROUP (ORDER BY x)");
    }

    /**
     * Aggregate input filtering:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-AGGREGATES">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/lang_aggfunc.html">SQLite</a>,
     * <a href="https://duckdb.org/docs/stable/sql/query_syntax/filter.html">DuckDB</a>,
     * <a href="https://trino.io/docs/current/functions/aggregate.html#filtering-during-aggregation">Trino</a>,
     * <a href="https://www.firebirdsql.org/docs/chunk/en/refdocs/fblangref50/fblangref50-aggfuncs.html">Firebird</a>.
     */
    @Test
    void filterBindsToTheAggregateInput() {
        String call = "SUM(x) FILTER (WHERE k > 0)";
        String sql = "SELECT " + call + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var aggregate = assertAggregate(model, sql, call);
        Assertions.assertEquals(List.of("x"), texts(aggregate.getOperands()), sql);
        assertModifier(aggregate, STMKnownRuleNames.filterClause, "FILTER (WHERE k > 0)");
        assertInputColumn(model, sql, sql.indexOf("k > 0"), 1);
    }

    @Test
    void duckDbFilterShorthandBindsToTheAggregateInput() {
        String filter = "FILTER (k > 0)";
        String call = "SUM(x) " + filter;
        String over = "OVER (PARTITION BY k)";
        String sql = "SELECT " + call + " " + over + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var window = assertWindow(model, sql, call + " " + over, over);
        var aggregate = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class, window.getCall(), sql);
        Assertions.assertEquals(List.of("x"), texts(aggregate.getOperands()), sql);
        assertModifier(aggregate, STMKnownRuleNames.filterClause, filter);
        assertInputColumn(model, sql, sql.indexOf("k > 0"), 1);
    }

    @Test
    void bigQueryCountStarKeepsItsFilterOutsideTheArgumentList() {
        String call = "COUNT(* WHERE k > 0)";
        String sql = "SELECT " + call + " FROM (SELECT 2 AS k) items";
        var model = recognize(sql);
        var aggregate = assertAggregate(model, sql, call);
        Assertions.assertTrue(aggregate.isStar(), sql);
        Assertions.assertEquals(Quantifier.NONE, aggregate.getQuantifier(), sql);
        Assertions.assertEquals(List.of(), aggregate.getOperands(), sql);
        assertModifier(aggregate, STMKnownRuleNames.inCallFilterClause, "WHERE k > 0");
        int whereOffset = sql.indexOf("WHERE");
        var filterScope = aggregate.getModifiers().getFirst().findLexicalScope(whereOffset);
        Assertions.assertNotNull(filterScope, sql);
        Assertions.assertNotSame(aggregate.findLexicalScope(whereOffset), filterScope, sql);
        assertInputColumn(model, sql, sql.indexOf("k > 0"), 0);
    }

    @Test
    void withinDistinctKeysAreSeparateFromArgumentsOrderingAndFilter() {
        String keys = "WITHIN DISTINCT (k, j)";
        String order = "WITHIN GROUP (ORDER BY x)";
        String filter = "FILTER (WHERE j > 0)";
        String call = "LISTAGG(x) " + keys + " " + order + " " + filter;
        String sql = "SELECT " + call + " FROM (SELECT 1 AS x, 2 AS k, 3 AS j) items";
        var model = recognize(sql);
        var aggregate = assertAggregate(model, sql, call);
        Assertions.assertEquals(Quantifier.NONE, aggregate.getQuantifier(), sql);
        Assertions.assertEquals(List.of("x"), texts(aggregate.getOperands()), sql);
        Assertions.assertEquals(List.of(keys, order, filter), texts(aggregate.getModifiers()), sql);
        assertModifier(aggregate, STMKnownRuleNames.withinDistinctClause, keys);
        assertInputColumn(model, sql, sql.indexOf("k, j"), 1);
        assertInputColumn(model, sql, sql.indexOf("j)"), 2);
    }

    /**
     * Windowed aggregate input filtering:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html">SQLite</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html#aggregate-window-functions">DuckDB</a>,
     * <a href="https://www.firebirdsql.org/docs/chunk/en/refdocs/fblangref50/fblangref50-aggfuncs.html">Firebird</a>,
     * <a href="https://teiid.github.io/teiid-documents/master/content/reference/r_window-functions.html">Teiid</a>.
     */
    @Test
    void filterBelongsToTheWrappedAggregateNotTheWindow() {
        String call = "SUM(x) FILTER (WHERE k > 0)";
        String over = "OVER (PARTITION BY k)";
        String sql = "SELECT " + call + " " + over + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var window = assertWindow(model, sql, call + " " + over, over);
        var aggregate = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class, window.getCall(), sql);
        assertModifier(aggregate, STMKnownRuleNames.filterClause, "FILTER (WHERE k > 0)");
        assertInputColumn(model, sql, sql.indexOf("k > 0"), 1);
        assertInputColumn(model, sql, sql.indexOf("k)"), 1);
    }

    /**
     * Inline windows with partition and order expressions:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://dev.mysql.com/doc/refman/8.4/en/window-functions-usage.html">MySQL</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/select-over-clause-transact-sql">SQL Server</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/Analytic-Functions.html">Oracle</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/window-function-calls">BigQuery</a>.
     */
    @Test
    void inlineWindowOwnsPartitionAndOrdering() {
        String over = "OVER (PARTITION BY k ORDER BY x)";
        String call = "RANK() " + over;
        String sql = "SELECT " + call + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var window = assertWindow(model, sql, call, over);
        Assertions.assertEquals(List.of(), window.getCall().getOperands(), sql);
        assertSyntax(window.getSyntaxNode(), STMKnownRuleNames.aggregateOrderByClause, "ORDER BY x");
        assertInputColumn(model, sql, sql.indexOf("k ORDER"), 1);
        assertInputColumn(model, sql, sql.indexOf("x)"), 0);
    }

    @ParameterizedTest
    @CsvSource({"FIRST, FIRST", "last, LAST"})
    void nthValueRetainsFromModifier(@NotNull String written, @NotNull String expected) {
        String expression = "NTH_VALUE(x, 2) FROM " + written + " IGNORE NULLS OVER (ORDER BY x)";
        String sql = "SELECT " + expression + " FROM (SELECT 1 AS x) items";
        var model = recognize(sql);
        var window = Assertions.assertInstanceOf(SQLQueryValueWindowExpression.class, selectExpression(model, sql, expression));
        assertLocation(window, sql, expression);
        Assertions.assertEquals(SQLQueryValueWindowExpression.From.valueOf(expected), window.getFrom());
        Assertions.assertEquals(List.of("x", "2"), texts(window.getCall().getOperands()));
        Assertions.assertEquals(List.of("IGNORE NULLS", "OVER (ORDER BY x)"), texts(window.getModifiers()));
        assertInputColumn(model, sql, sql.indexOf("x)"), 0);
    }

    @Test
    void sparkWindowDistributesAndSortsByInputColumns() {
        String over = "OVER (DISTRIBUTE BY k SORT BY x DESC NULLS LAST)";
        String expression = "RANK() " + over;
        String sql = "SELECT " + expression + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var window = assertWindow(model, sql, expression, over);
        var specification = Assertions.assertInstanceOf(SQLQueryWindowSpecification.class, window.getModifiers().getFirst());
        Assertions.assertNull(specification.getBaseReference());
        assertInputColumn(model, sql, sql.indexOf("k SORT"), 1);
        assertInputColumn(model, sql, sql.indexOf("x DESC"), 0);
    }

    /**
     * Named-window references:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://dev.mysql.com/doc/refman/8.4/en/window-functions-named-windows.html">MySQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html">SQLite</a>,
     * <a href="https://trino.io/docs/current/sql/select.html#window-clause">Trino</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/select-window-transact-sql">SQL Server 2022+, compatibility 160+</a>.
     * The declaration is omitted here to isolate recognition of the reference.
     */
    @Test
    void namedWindowReferenceIsNotAnInlineSpecification() {
        String sql = "SELECT SUM(x) OVER w FROM items";
        var window = assertWindow(recognize(sql), sql, "SUM(x) OVER w", "OVER w");
        Assertions.assertEquals(List.of(), namedNodes(window.getSyntaxNode(), "windowSpecification"), sql);
    }

    /**
     * Distinct input in a window aggregate:
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/aggregate_functions#count">BigQuery</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html#distinct-arguments">DuckDB</a>,
     * <a href="https://trino.io/docs/current/release/release-467.html">Trino 467+</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/COUNT.html">Oracle</a>,
     * <a href="https://hive.apache.org/docs/latest/language/languagemanual-windowingandanalytics/">Hive 2.1+</a>.
     */
    @Test
    void windowedDistinctStaysOnTheAggregate() {
        String call = "COUNT(DISTINCT x)";
        String over = "OVER (PARTITION BY k)";
        String sql = "SELECT " + call + " " + over + " FROM items";
        var window = assertWindow(recognize(sql), sql, call + " " + over, over);
        var count = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class, window.getCall(), sql);
        Assertions.assertEquals(Quantifier.DISTINCT, count.getQuantifier(), sql);
        Assertions.assertEquals(List.of("x"), texts(count.getOperands()), sql);
    }

    /**
     * Numeric {@code ROWS} bounds:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html">SQLite</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/select-over-clause-transact-sql">SQL Server</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/window-function-calls">BigQuery</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/c_Window_functions.html">Redshift</a>.
     */
    @Test
    void rowsFrameRetainsBothBounds() {
        assertFrame("ROWS BETWEEN 2 PRECEDING AND CURRENT ROW", "2 PRECEDING", "CURRENT ROW");
    }

    /**
     * Numeric {@code RANGE} bounds:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html#range-framing">DuckDB</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/window-function-calls">BigQuery</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/functions-window-syntax">Snowflake</a>,
     * <a href="https://docs.aws.amazon.com/athena/latest/ug/engine-versions-reference-0003.html">Athena v3</a>.
     */
    @Test
    void rangeFrameRetainsNumericOffset() {
        assertFrame("RANGE BETWEEN 7 PRECEDING AND CURRENT ROW", "7 PRECEDING", "CURRENT ROW");
    }

    /**
     * Temporal {@code RANGE} bounds (with a temporal order key):
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html#range-framing">DuckDB</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/functions-window-syntax">Snowflake</a>,
     * <a href="https://docs.influxdata.com/influxdb3/core/reference/sql/functions/window/">InfluxDB 3 SQL</a>,
     * <a href="https://docs.nvidia.com/heavyai/sql/data-manipulation-dml/window-functions">HeavyDB</a>.
     */
    @Test
    void rangeFrameRetainsIntervalOffset() {
        assertFrame("RANGE INTERVAL '3' HOUR PRECEDING", "INTERVAL '3' HOUR PRECEDING");
    }

    /**
     * Peer-group bounds:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html">SQLite</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html#groups-framing">DuckDB</a>,
     * <a href="https://trino.io/docs/current/sql/select.html#window-clause">Trino</a>,
     * <a href="https://docs.exasol.com/db/latest/sql_references/functions/analyticfunctions.htm">Exasol</a>.
     */
    @Test
    void groupsFrameRetainsPeerGroupOffset() {
        assertFrame("GROUPS BETWEEN 1 PRECEDING AND CURRENT ROW", "1 PRECEDING", "CURRENT ROW");
    }

    /**
     * Frame exclusion:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html#the_exclude_clause">SQLite</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html#exclude-clause">DuckDB</a>,
     * <a href="https://docs.exasol.com/db/latest/sql_references/functions/analyticfunctions.htm">Exasol</a>,
     * <a href="https://github.com/trinodb/trino/blob/484/core/trino-grammar/src/main/antlr4/io/trino/grammar/sql/SqlBase.g4">Trino 484 grammar</a>.
     */
    @Test
    void exclusionBelongsToTheFrame() {
        var frame = assertFrame("ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW EXCLUDE TIES",
            "UNBOUNDED PRECEDING", "CURRENT ROW");
        assertSyntax(frame, "windowFrameExclusion", "EXCLUDE TIES");
    }

    /**
     * Post-window filtering:
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/query-syntax#qualify_clause">BigQuery</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/constructs/qualify">Snowflake</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/r_QUALIFY_clause.html">Redshift</a>,
     * <a href="https://duckdb.org/docs/stable/sql/query_syntax/qualify.html">DuckDB</a>,
     * <a href="https://docs.databricks.com/aws/en/sql/language-manual/sql-ref-syntax-qry-select-qualify">Databricks</a>.
     */
    @Test
    void qualifyBelongsToTheProjectionAndCanBindItsAlias() {
        String over = "OVER (ORDER BY x)";
        String call = "ROW_NUMBER() " + over;
        String filter = "QUALIFY rn = 1 AND ROW_NUMBER( ) " + over + " = 1 AND COUNT( *) > 0";
        String sql = "SELECT " + call + " AS rn FROM (SELECT 1 AS x) items GROUP BY x " + filter;
        var model = recognize(sql);
        assertWindow(model, sql, call, over);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var qualify = projection.getQualifyClause();
        Assertions.assertNotNull(qualify, sql);
        assertSyntax(projection.getSyntaxNode(), STMKnownRuleNames.qualifyClause, filter);
        var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("rn")), sql);
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column, sql);
        Assertions.assertSame(projection.getRowsDataContext().getColumnsList().getFirst().symbol, column.symbol, sql);
        assertInputColumn(model, sql, sql.lastIndexOf("ORDER BY x") + "ORDER BY ".length(), 0);

        var inputColumns = projection.getFromSource().getRowsDataContext().getColumnsList();
        for (String operandStart : List.of("ROW_NUMBER(", "COUNT(")) {
            int offset = sql.lastIndexOf(operandStart) + operandStart.length();
            var origin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
                model.findLexicalContext(offset).symbolsOrigin(), sql);
            Assertions.assertEquals(inputColumns, origin.getRowsDataContext().getColumnsList(), sql);
        }
    }

    /**
     * The outer QUALIFY can see its alias; a scalar subquery owns its aggregate and input scope.
     * @see #qualifyBelongsToTheProjectionAndCanBindItsAlias()
     */
    @Test
    void qualifyKeepsASubqueryAggregateInItsOwnQueryBlock() {
        String sql = "SELECT ROW_NUMBER() OVER () AS rn QUALIFY rn > (SELECT MAX( y) FROM (SELECT 0 AS y) thresholds)";
        var model = recognize(sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var alias = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("rn")), sql
        );
        var column = alias.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column, sql);
        Assertions.assertSame(projection.getRowsDataContext().getColumnsList().getFirst().symbol, column.symbol, sql);

        int operandOffset = sql.indexOf("MAX(") + "MAX(".length();
        var origin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
            model.findLexicalContext(operandOffset).symbolsOrigin(), sql);
        var inputColumns = origin.getRowsDataContext().getColumnsList();
        var operand = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(operandOffset + 1), sql
        );
        var operandColumn = operand.getColumnIfTrivialExpression();
        Assertions.assertNotNull(operandColumn, sql);
        Assertions.assertTrue(inputColumns.stream().anyMatch(input -> input.symbol == operandColumn.symbol), sql);
    }

    /**
     * Named-window declarations:
     * <a href="https://www.postgresql.org/docs/19/sql-select.html#SQL-WINDOW">PostgreSQL</a>,
     * <a href="https://dev.mysql.com/doc/refman/8.4/en/window-functions-named-windows.html">MySQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html">SQLite</a>,
     * <a href="https://trino.io/docs/current/sql/select.html#window-clause">Trino</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/select-window-transact-sql">SQL Server 2022+, compatibility 160+</a>.
     */
    @Test
    void queryDeclaresNamedWindowSeparatelyFromItsUse() {
        String sql = "SELECT SUM(x) OVER w FROM (SELECT 1 AS x, 2 AS k) items WINDOW w AS (PARTITION BY k)";
        var model = recognize(sql);
        var window = assertWindow(model, sql, "SUM(x) OVER w", "OVER w");
        var reference = Assertions.assertInstanceOf(SQLQueryWindowSpecification.class, window.getModifiers().getFirst(), sql);
        Assertions.assertEquals("w", reference.getDirectReference().getTextContent(), sql);
        Assertions.assertNull(reference.getBaseReference(), sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var clause = projection.getWindowClause();
        Assertions.assertNotNull(clause, sql);
        var declaration = Assertions.assertInstanceOf(SQLQueryWindowSpecification.class, clause.getOperands().getFirst(), sql);
        Assertions.assertEquals("w", declaration.getDeclarationName().getTextContent(), sql);
        Assertions.assertTrue(declaration.getInterval().a > window.getInterval().b, sql);
        assertInputColumn(model, sql, sql.lastIndexOf("k"), 1);
    }

    /**
     * Deriving a window from a named definition:
     * <a href="https://www.postgresql.org/docs/19/sql-expressions.html#SYNTAX-WINDOW-FUNCTIONS">PostgreSQL</a>,
     * <a href="https://www.sqlite.org/windowfunctions.html#window_chaining">SQLite</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/window-function-calls">BigQuery</a>,
     * <a href="https://www.firebirdsql.org/docs/chunk/en/refdocs/fblangref50/fblangref50-windowfuncs.html">Firebird</a>,
     * <a href="https://docs.exasol.com/db/latest/sql_references/functions/analyticfunctions.htm">Exasol</a>.
     */
    @Test
    void derivedWindowKeepsBaseAndLocalOrderingSeparate() {
        String over = "OVER (w ORDER BY x)";
        String sql = "SELECT SUM(x) " + over + " FROM (SELECT 1 AS x, 2 AS k) items "
            + "WINDOW base AS (PARTITION BY k), w AS (base)";
        var model = recognize(sql);
        var window = assertWindow(model, sql, "SUM(x) " + over, over);
        var spec = assertSyntax(window.getSyntaxNode(), "windowSpecification", "w ORDER BY x");
        assertSyntax(spec, STMKnownRuleNames.aggregateOrderByClause, "ORDER BY x");
        var reference = Assertions.assertInstanceOf(SQLQueryWindowSpecification.class, window.getModifiers().getFirst(), sql);
        Assertions.assertNull(reference.getDirectReference(), sql);
        Assertions.assertEquals("w", reference.getBaseReference().getTextContent(), sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var declaration = Assertions.assertInstanceOf(SQLQueryWindowSpecification.class,
            projection.getWindowClause().getOperands().get(1), sql);
        Assertions.assertEquals("w", declaration.getDeclarationName().getTextContent(), sql);
        Assertions.assertEquals("base", declaration.getBaseReference().getTextContent(), sql);
        assertInputColumn(model, sql, sql.indexOf("x) FROM"), 0);
        assertInputColumn(model, sql, sql.indexOf("k),"), 1);
    }

    /**
     * Null treatment inside the call:
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/navigation_functions">BigQuery</a>,
     * <a href="https://duckdb.org/docs/stable/sql/functions/window_functions.html">DuckDB</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/FIRST_VALUE.html">Oracle</a>,
     * <a href="https://www.ibm.com/docs/en/informix-servers/14.10.0?topic=expressions-first-value-function">Informix</a>,
     * <a href="https://github.com/StarRocks/starrocks/blob/main/fe/fe-grammar/src/main/antlr/com/starrocks/grammar/StarRocks.g4">StarRocks grammar</a>.
     */
    @ParameterizedTest
    @CsvSource({"IGNORE", "RESPECT"})
    void navigationNullTreatmentInsideCallIsNotAnArgument(@NotNull SQLQueryValueNullTreatmentExpression.Mode mode) {
        String treatment = mode.name() + " NULLS";
        String call = "FIRST_VALUE(x " + treatment + ")";
        String over = "OVER (ORDER BY k)";
        String sql = "SELECT " + call + " " + over + " FROM (SELECT 1 AS x, 2 AS k) items";
        var model = recognize(sql);
        var window = assertWindow(model, sql, call + " " + over, over);
        assertLocation(window.getCall(), sql, call);
        Assertions.assertEquals(List.of("x"), texts(window.getCall().getOperands()), sql);
        Assertions.assertFalse(window.getCall() instanceof SQLQueryValueAggregateCallExpression, sql);
        Assertions.assertEquals(List.of(treatment), texts(window.getCall().getModifiers()), sql);
        var modifier = Assertions.assertInstanceOf(
            SQLQueryValueNullTreatmentExpression.class, window.getCall().getModifiers().getFirst(), sql
        );
        assertLocation(modifier, sql, treatment);
        Assertions.assertEquals(mode, modifier.getMode(), sql);
        Assertions.assertFalse(modifier.isPostfix(), sql);
        Assertions.assertSame(modifier.getSyntaxNode(), assertSyntax(window.getCall().getSyntaxNode(), "nullTreatment", treatment), sql);
        assertInputColumn(model, sql, sql.indexOf("x " + treatment), 0);
    }

    /**
     * Null treatment after the call:
     * <a href="https://www.postgresql.org/docs/19/functions-window.html">PostgreSQL 19</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/first-value-transact-sql">SQL Server 2022+</a>,
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/FIRST_VALUE.html">Oracle</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/functions/first_value">Snowflake</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/r_WF_first_value.html">Redshift</a>.
     */
    @ParameterizedTest
    @CsvSource({"IGNORE", "RESPECT"})
    void navigationNullTreatmentAfterCallIsNotPartOfTheWindowSpecification(@NotNull SQLQueryValueNullTreatmentExpression.Mode mode) {
        String treatment = mode.name() + " NULLS";
        String call = "FIRST_VALUE(x) " + treatment;
        String over = "OVER (ORDER BY k)";
        String sql = "SELECT " + call + " " + over + " FROM items";
        var window = assertWindow(recognize(sql), sql, call + " " + over, over);
        assertLocation(window.getCall(), sql, call);
        Assertions.assertEquals(List.of("x"), texts(window.getCall().getOperands()), sql);
        Assertions.assertFalse(window.getCall() instanceof SQLQueryValueAggregateCallExpression, sql);
        Assertions.assertEquals(List.of(treatment), texts(window.getCall().getModifiers()), sql);
        var modifier = Assertions.assertInstanceOf(
            SQLQueryValueNullTreatmentExpression.class, window.getCall().getModifiers().getFirst(), sql
        );
        assertLocation(modifier, sql, treatment);
        Assertions.assertEquals(mode, modifier.getMode(), sql);
        Assertions.assertTrue(modifier.isPostfix(), sql);
        Assertions.assertSame(modifier.getSyntaxNode(), assertSyntax(window.getCall().getSyntaxNode(), "nullTreatment", treatment), sql);
    }

    /**
     * Concatenation overflow:
     * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/26/sqlrf/LISTAGG.html">Oracle</a>,
     * <a href="https://h2database.com/html/functions-aggregate.html#listagg">H2</a>,
     * <a href="https://hsqldb.org/doc/guide/dataaccess-chapt.html">HSQLDB</a>,
     * <a href="https://trino.io/docs/current/functions/aggregate.html#listagg">Trino</a>,
     * <a href="https://docs.exasol.com/db/latest/sql_references/functions/alphabeticallistfunctions/listagg.htm">Exasol</a>.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ON OVERFLOW ERROR | ERROR | OMITTED",
        "ON OVERFLOW TRUNCATE | TRUNCATE | OMITTED",
        "ON OVERFLOW TRUNCATE '...' WITH COUNT | TRUNCATE | WITH_COUNT",
        "ON OVERFLOW TRUNCATE WITHOUT COUNT | TRUNCATE | WITHOUT_COUNT"
    })
    void listaggOverflowIsSeparateFromTheDelimiterAndOrdering(
        @NotNull String overflow,
        @NotNull SQLQueryValueListaggOverflowExpression.Mode mode,
        @NotNull SQLQueryValueListaggOverflowExpression.CountMode countMode
    ) {
        String call = "LISTAGG(x, ',' " + overflow + ") WITHIN GROUP (ORDER BY x)";
        String sql = "SELECT " + call + " FROM items";
        var aggregate = assertAggregate(recognize(sql), sql, call);
        Assertions.assertEquals(List.of("x", "','"), texts(aggregate.getOperands()), sql);
        var modifier = Assertions.assertInstanceOf(SQLQueryValueListaggOverflowExpression.class, aggregate.getModifiers().getFirst(), sql);
        assertLocation(modifier, sql, overflow);
        Assertions.assertEquals(mode, modifier.getMode(), sql);
        Assertions.assertEquals(countMode, modifier.getCountMode(), sql);
        if (countMode == SQLQueryValueListaggOverflowExpression.CountMode.WITH_COUNT) {
            var filler = Assertions.assertInstanceOf(SQLQueryValueConstantExpression.class, modifier.getFiller(), sql);
            assertLocation(filler, sql, "'...'");
            Assertions.assertEquals(List.of(filler), modifier.getOperands(), sql);
        } else {
            Assertions.assertNull(modifier.getFiller(), sql);
            Assertions.assertTrue(modifier.getOperands().isEmpty(), sql);
        }
        assertModifier(aggregate, "listaggOverflowClause", overflow);
        assertModifier(aggregate, STMKnownRuleNames.withinGroupClause, "WITHIN GROUP (ORDER BY x)");
    }

    /**
     * Explicit grouping sets, rollup, and cube:
     * <a href="https://www.postgresql.org/docs/19/queries-table-expressions.html#QUERIES-GROUPING-SETS">PostgreSQL</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/query-syntax#group_by_grouping_sets">BigQuery</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/constructs/group-by-grouping-sets">Snowflake</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/select-group-by-transact-sql">SQL Server</a>,
     * <a href="https://duckdb.org/docs/stable/sql/query_syntax/grouping_sets.html">DuckDB</a>.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "GROUPING_SETS | groupingSets | GROUPING SETS ((x, k), ROLLUP(k, x), ())",
        "ROLLUP | rollup | ROLLUP(x, k)",
        "CUBE | cube | CUBE(x, k)"
    })
    void groupedQueryRetainsSubtotalStructure(@NotNull Kind kind, @NotNull String rule, @NotNull String element) {
        String grouping = "GROUP BY cube, 2, (x) + k, " + element;
        String sql = "SELECT x, k, SUM(y) FROM (SELECT 1 AS x, 2 AS k, 3 AS y, 4 AS cube) items " + grouping;
        var model = recognize(sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var clause = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, projection.getGroupByClause(), sql);
        assertLocation(clause, sql, grouping);
        Assertions.assertEquals(Kind.CLAUSE, clause.getKind(), sql);
        Assertions.assertEquals(List.of("cube", "2", "(x) + k", element), texts(clause.getOperands()), sql);
        Assertions.assertFalse(clause.getOperands().get(2) instanceof SQLQueryGroupingModel, sql);
        var subtotal = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, clause.getOperands().getLast(), sql);
        Assertions.assertEquals(kind, subtotal.getKind(), sql);
        Assertions.assertSame(assertSyntax(clause.getSyntaxNode(), rule, element), subtotal.getSyntaxNode(), sql);
        if (kind == Kind.GROUPING_SETS) {
            Assertions.assertEquals(List.of("(x, k)", "ROLLUP(k, x)", "()"), texts(subtotal.getOperands()), sql);
            var pair = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, subtotal.getOperands().get(0), sql);
            Assertions.assertEquals(Kind.SET, pair.getKind(), sql);
            Assertions.assertEquals(List.of("x", "k"), texts(pair.getOperands()), sql);
            var nestedRollup = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, subtotal.getOperands().get(1), sql);
            Assertions.assertEquals(Kind.ROLLUP, nestedRollup.getKind(), sql);
            Assertions.assertEquals(List.of("k", "x"), texts(nestedRollup.getOperands()), sql);
            var emptySet = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, subtotal.getOperands().get(2), sql);
            Assertions.assertEquals(Kind.SET, emptySet.getKind(), sql);
            Assertions.assertTrue(emptySet.getOperands().isEmpty(), sql);
        } else {
            Assertions.assertEquals(List.of("x", "k"), texts(subtotal.getOperands()), sql);
        }
        assertInputColumn(model, sql, sql.indexOf("BY cube") + "BY ".length(), 3);
        int pairOffset = sql.indexOf("x, k)", subtotal.getInterval().a);
        assertInputColumn(model, sql, pairOffset, 0);
        assertInputColumn(model, sql, pairOffset + "x, ".length(), 1);
    }

    /**
     * Infer grouping keys from the nonaggregate select items:
     * <a href="https://duckdb.org/docs/stable/sql/query_syntax/groupby.html#group-by-all">DuckDB</a>,
     * <a href="https://docs.cloud.google.com/bigquery/docs/reference/standard-sql/query-syntax#group_by_all">BigQuery</a>,
     * <a href="https://docs.snowflake.com/en/sql-reference/constructs/group-by">Snowflake</a>,
     * <a href="https://docs.databricks.com/aws/en/sql/language-manual/sql-ref-syntax-qry-select-groupby">Databricks</a>,
     * <a href="https://docs.aws.amazon.com/redshift/latest/dg/r_GROUP_BY_clause.html">Redshift</a>.
     */
    @Test
    void groupByAllRetainsItsOwnGroupingForm() {
        String sql = "SELECT k, SUM(x) FROM items GROUP BY ALL HAVING SUM(x) > 0 ORDER BY k";
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, recognize(sql).getQueryModel(), sql);
        var clause = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, projection.getGroupByClause(), sql);
        assertLocation(clause, sql, "GROUP BY ALL");
        Assertions.assertEquals(Kind.ALL, clause.getKind(), sql);
        Assertions.assertFalse(clause.isDistinct(), sql);
        Assertions.assertTrue(clause.getOperands().isEmpty(), sql);
        assertSyntax(clause.getSyntaxNode(), STMKnownRuleNames.groupByAll, "ALL");
        assertSyntax(projection.getSyntaxNode(), STMKnownRuleNames.havingClause, "HAVING SUM(x) > 0");
        assertSyntax(projection.getSyntaxNode(), STMKnownRuleNames.orderByClause, "ORDER BY k");
    }

    @Test
    void groupByDistinctRetainsGroupingSetsAndKeys() {
        String sql = "SELECT k, SUM(x) FROM (SELECT 1 AS x, 2 AS k) items GROUP BY DISTINCT GROUPING SETS ((k), ())";
        var model = recognize(sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var clause = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, projection.getGroupByClause());
        Assertions.assertEquals(Kind.CLAUSE, clause.getKind());
        Assertions.assertTrue(clause.isDistinct());
        var sets = Assertions.assertInstanceOf(SQLQueryGroupingModel.class, clause.getOperands().getFirst());
        Assertions.assertEquals(Kind.GROUPING_SETS, sets.getKind());
        Assertions.assertFalse(sets.isDistinct());
        assertInputColumn(model, sql, sql.lastIndexOf("k)"), 1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {"LIMIT 2; 1", "LIMIT 2 OFFSET 1; 2", "LIMIT 1, 2; 2"})
    void clickHouseLimitByResolvesKeysIndependentlyOfGlobalLimit(@NotNull String limit, int boundsCount) {
        String perKey = limit + " BY items.k, x + 1";
        String sql = "SELECT k FROM (SELECT 1 AS x, 2 AS k) items ORDER BY x " + perKey + " LIMIT 10";
        var model = recognize(sql, new AbstractSQLDialectFeatures() {
            @Override
            public boolean supportsLimitBy() {
                return true;
            }
        });
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var limitBy = Assertions.assertInstanceOf(SQLQueryValueFlattenedExpression.class, projection.getLimitByClause());
        assertLocation(limitBy, sql, perKey);
        Assertions.assertEquals(boundsCount + 1, limitBy.getOperands().size());
        Assertions.assertEquals("items.k, x + 1", limitBy.getOperands().getLast().getExprContent());
        assertSyntax(limitBy.getSyntaxNode(), STMKnownRuleNames.limitByKeys, "items.k, x + 1");
        Assertions.assertNotNull(projection.getRowLimitClause());
        assertLocation(projection.getRowLimitClause(), sql, "LIMIT 10");
        assertInputColumn(model, sql, sql.indexOf("k, x"), 1);
        assertInputColumn(model, sql, sql.indexOf("x +"), 0);
    }

    @Test
    void ksqlDbHoppingWindowAndEmitChangesAreQueryClauses() {
        String hopping = "WINDOW HOPPING (SIZE 20 SECONDS, ADVANCE BY 5 SECONDS)";
        String sql = "SELECT k, COUNT(*) FROM (SELECT 1 AS k) events " + hopping +
            " WHERE k > 0 GROUP BY k EMIT CHANGES LIMIT 5";
        var model = recognize(sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        Assertions.assertNull(projection.getWindowClause());
        Assertions.assertNotNull(projection.getStreamingWindowClause());
        assertLocation(projection.getStreamingWindowClause(), sql, hopping);
        assertSyntax(projection.getSyntaxNode(), STMKnownRuleNames.emitChangesClause, "EMIT CHANGES");
        Assertions.assertTrue(projection.isEmitChanges());
        Assertions.assertNotNull(projection.getRowLimitClause());
        assertLocation(projection.getRowLimitClause(), sql, "LIMIT 5");
        assertInputColumn(model, sql, sql.indexOf("k >"), 0);
    }

    @NotNull
    private static SQLQueryModel recognize(@NotNull String sql) {
        return recognize(sql, BasicSQLDialect.INSTANCE);
    }

    @NotNull
    private static SQLQueryModel recognize(@NotNull String sql, @NotNull SQLDialectFeatures features) {
        return recognize(sql, new BasicSQLDialect() {
            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return features;
            }
        });
    }

    @NotNull
    private static SQLQueryModel recognize(@NotNull String sql, @NotNull SQLDialect dialect) {
        var syntax = new SQLSyntaxManager();
        syntax.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        var context = new SQLQueryRecognitionContext(new VoidProgressMonitor(), null, false, false, syntax, dialect);
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model, sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        Assertions.assertEquals(sql, projection.getSyntaxNode().getTextContent(), sql);
        for (var node : syntaxSubtree(projection.getSyntaxNode())) {
            Assertions.assertFalse(node instanceof ErrorNode || node.getNodeName().equals("anyUnexpected"),
                () -> "Unexpected syntax: " + node.getTextContent() + " in " + sql);
        }
        return model;
    }

    @NotNull
    private static SQLQueryValueAggregateCallExpression assertAggregate(
        @NotNull SQLQueryModel model, @NotNull String sql, @NotNull String call
    ) {
        var aggregate = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class, selectExpression(model, sql, call), sql);
        assertLocation(aggregate, sql, call);
        return aggregate;
    }

    @NotNull
    private static SQLQueryValueWindowExpression assertWindow(
        @NotNull SQLQueryModel model, @NotNull String sql, @NotNull String call, @NotNull String over
    ) {
        var window = Assertions.assertInstanceOf(SQLQueryValueWindowExpression.class, selectExpression(model, sql, call), sql);
        assertLocation(window, sql, call);
        Assertions.assertEquals(List.of(over), texts(window.getModifiers()), sql);
        assertSyntax(window.getSyntaxNode(), STMKnownRuleNames.overClause, over);
        return window;
    }

    private static void assertLocation(@NotNull SQLQueryValueExpression expression, @NotNull String sql, @NotNull String text) {
        int start = sql.indexOf(text);
        Assertions.assertTrue(start >= 0, sql);
        Assertions.assertEquals(Interval.of(start, start + text.length() - 1), expression.getInterval(), sql);
        Assertions.assertEquals(text, expression.getExprContent(), sql);
    }

    @NotNull
    private static List<String> texts(@NotNull List<SQLQueryValueExpression> expressions) {
        return expressions.stream().map(SQLQueryValueExpression::getExprContent).toList();
    }

    private static void assertModifier(
        @NotNull SQLQueryValueAggregateCallExpression aggregate, @NotNull String rule, @NotNull String text
    ) {
        var nodes = aggregate.getModifiers().stream().map(SQLQueryValueExpression::getSyntaxNode)
            .filter(node -> node.getNodeName().equals(rule)).map(STMTreeNode::getTextContent).toList();
        Assertions.assertEquals(List.of(text), nodes, aggregate.getExprContent());
    }

    @NotNull
    private static STMTreeNode assertFrame(@NotNull String frame, @NotNull String... bounds) {
        String over = "OVER (ORDER BY ts " + frame + ")";
        String call = "SUM(x) " + over;
        String sql = "SELECT " + call + " FROM items";
        var window = assertWindow(recognize(sql), sql, call, over);
        var node = assertSyntax(window.getSyntaxNode(), "windowFrame", frame);
        Assertions.assertEquals(List.of(bounds), namedNodes(node, "windowFrameBound").stream()
            .map(STMTreeNode::getTextContent).toList(), sql);
        return node;
    }

    private static void assertInputColumn(@NotNull SQLQueryModel model, @NotNull String sql, int offset, int index) {
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(offset), sql);
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column, sql);
        Assertions.assertSame(projection.getFromSource().getRowsDataContext().getColumnsList().get(index).symbol, column.symbol, sql);
    }

    @NotNull
    private static SQLQueryValueExpression selectExpression(@NotNull SQLQueryModel model, @NotNull String sql, @NotNull String text) {
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
        int start = sql.indexOf(text);
        for (var item : projection.getResult().getSublists()) {
            if (item instanceof SQLQuerySelectionResultColumnSpec column) {
                var expression = column.getValueExpression();
                if (expression != null && expression.getInterval().a == start) {
                    return expression;
                }
            }
        }
        return Assertions.fail("No projected expression at " + start + ": " + sql);
    }

    @NotNull
    private static STMTreeNode assertSyntax(@NotNull STMTreeNode owner, @NotNull String rule, @NotNull String text) {
        var matches = namedNodes(owner, rule).stream().filter(n -> n.getTextContent().equals(text)).toList();
        Assertions.assertEquals(1, matches.size(), () -> "Expected " + rule + " for " + text + " in " + owner.getTextContent());
        return matches.getFirst();
    }

    @NotNull
    private static List<STMTreeNode> namedNodes(@NotNull STMTreeNode root, @NotNull String rule) {
        return syntaxSubtree(root).stream().filter(n -> n.getNodeName().equals(rule)).toList();
    }

    @NotNull
    private static List<STMTreeNode> syntaxSubtree(@NotNull STMTreeNode root) {
        var result = new ArrayList<STMTreeNode>();
        var remaining = new ArrayDeque<STMTreeNode>();
        remaining.push(root);
        while (!remaining.isEmpty()) {
            var node = remaining.pop();
            result.add(node);
            for (var child : node.getChildren().reversed()) {
                remaining.push(child);
            }
        }
        return result;
    }
}
