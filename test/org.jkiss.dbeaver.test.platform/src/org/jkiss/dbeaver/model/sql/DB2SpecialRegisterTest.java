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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.data.DBDPseudoAttribute;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultPseudoColumn;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFunctionExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueKnownValueExpression;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class DB2SpecialRegisterTest extends DBeaverUnitTest {
    @Test
    void sharesTheGlobalDefinitionWithAndWithoutDatabaseMetadata() throws DBException {
        String sql = "SELECT CURRENT_TIMESTAMP, CURRENT_TIMESTAMP(3)";
        SQLDialect dialect = db2Dialect();
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        SQLQueryRecognitionContext dummyContext = new SQLQueryRecognitionContext(
            new VoidProgressMonitor(), null, false, false, syntaxManager, dialect);

        for (SQLQueryRecognitionContext context : List.of(recognitionContext(), dummyContext)) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model);
            Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
            List<SQLQueryResultPseudoColumn> definitions = model.getAllSymbols().stream()
                .filter(symbol -> symbol.getRawName().equals("CURRENT_TIMESTAMP"))
                .map(symbol -> Assertions.assertInstanceOf(SQLQueryResultPseudoColumn.class, symbol.getDefinition()))
                .toList();
            Assertions.assertEquals(2, definitions.size());
            Assertions.assertSame(definitions.getFirst(), definitions.getLast());
            SQLQueryValueKnownValueExpression expression = Assertions.assertInstanceOf(SQLQueryValueKnownValueExpression.class,
                model.findNodeContaining(sql.lastIndexOf("CURRENT_TIMESTAMP") + 1));
            Assertions.assertEquals(DBPDataKind.DATETIME, expression.getValueType().getDataKind());
        }
    }

    @Test
    void providesDescriptionsForAllRegisterSpellings() throws DBException {
        SQLDialectFeatures features = db2Dialect().getDialectFeatures();
        for (SQLDialectFeatures.GlobalVariableInfo variable : features.getGlobalVariables()) {
            String text = variable.description();
            Assertions.assertNotNull(text, variable.name());
            Assertions.assertFalse(text.isBlank() || text.startsWith("NLS missing message:"), variable.name());
        }
        Map<String, String> descriptions = Arrays.stream(features.getGlobalVariables())
            .collect(Collectors.toMap(SQLDialectFeatures.GlobalVariableInfo::name, SQLDialectFeatures.GlobalVariableInfo::description));
        Assertions.assertNotNull(descriptions.get("CURRENT TIMESTAMP"));
        Assertions.assertEquals(descriptions.get("CURRENT TIMESTAMP"), descriptions.get("CURRENT_TIMESTAMP"));
        Assertions.assertNotNull(descriptions.get("CLIENT ACCTNG"));
        Assertions.assertEquals(descriptions.get("CLIENT ACCTNG"), descriptions.get("CURRENT CLIENT_ACCTNG"));
    }

    @Test
    void recognizesBareSpecialRegistersAsGlobalPseudocolumns() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT CURRENT_DATE, CURRENT_TIME, CURRENT_TIMESTAMP, CURRENT_TIMEZONE,
                   CURRENT_PATH, CURRENT_SCHEMA, CURRENT_SERVER, LOCALTIMESTAMP, SYSDATE
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        Map<String, DBPDataKind> expected = Map.of(
            "CURRENT_DATE", DBPDataKind.DATETIME,
            "CURRENT_TIME", DBPDataKind.DATETIME,
            "CURRENT_TIMESTAMP", DBPDataKind.DATETIME,
            "CURRENT_TIMEZONE", DBPDataKind.NUMERIC,
            "CURRENT_PATH", DBPDataKind.STRING,
            "CURRENT_SCHEMA", DBPDataKind.STRING,
            "CURRENT_SERVER", DBPDataKind.STRING,
            "LOCALTIMESTAMP", DBPDataKind.DATETIME,
            "SYSDATE", DBPDataKind.DATETIME
        );
        List<SQLQuerySymbolEntry> definitions = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn)
            .toList();
        Assertions.assertEquals(expected.size(), definitions.size());
        for (SQLQuerySymbolEntry symbol : definitions) {
            SQLQueryResultPseudoColumn definition = (SQLQueryResultPseudoColumn) symbol.getDefinition();
            Assertions.assertEquals(DBDPseudoAttribute.PropagationPolicy.GLOBAL_VARIABLE, definition.propagationPolicy);
            Assertions.assertEquals(expected.get(definition.symbol.getName()), definition.type.getDataKind());
        }
    }

    @Test
    void recognizesMultiwordRegistersAndKeepsPrecisionAndAliasesOutsideTheName() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT DATE(current /* comment */ timestamp(3)) AS ts,
                   CURRENT TIMESTAMP() AS default_precision,
                   CURRENT_TIMESTAMP(12) AS max_precision,
                   LOCALTIMESTAMP(0) AS min_precision,
                   CURRENT LOCK TIMEOUT + 1 AS timeout,
                   CURRENT MAINTAINED TABLE TYPES FOR OPTIMIZATION AS table_types,
                   CLIENT ACCTNG AS accounting,
                   CURRENT TEMPORAL SYSTEM_TIME AS temporal
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        List<SQLQuerySymbolEntry> registers = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn)
            .toList();
        Assertions.assertEquals(8, registers.size());
        Assertions.assertTrue(registers.stream().anyMatch(symbol ->
            symbol.getName().equals("CURRENT TIMESTAMP") && symbol.getRawName().equals("current /* comment */ timestamp")));
        Assertions.assertTrue(registers.stream().anyMatch(symbol ->
            symbol.getName().equals("CLIENT ACCTNG") && symbol.getRawName().equals("CLIENT ACCTNG")));
    }

    @Test
    void recognizesReservedWordsInsideRegisterWithoutConsumingGroupBy() throws DBException {
        String register = "CURRENT DEFAULT TRANSFORM GROUP";
        String sql = "SELECT " + register + ", 1 FROM SYSIBM.SYSDUMMY1 GROUP BY IBMREQD";
        SQLDialect dialect = db2Dialect();
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        SQLQueryRecognitionContext context = new SQLQueryRecognitionContext(
            new VoidProgressMonitor(), null, false, false, syntaxManager, dialect);

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        SQLQueryValueKnownValueExpression expression = Assertions.assertInstanceOf(
            SQLQueryValueKnownValueExpression.class, model.findNodeContaining(sql.indexOf(register) + 1));
        Assertions.assertEquals(DBPDataKind.STRING, expression.getValueType().getDataKind());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol ->
            symbol.getName().equals(register) && symbol.getRawName().equals(register)));
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getName().equals("IBMREQD")));
    }

    @Test
    void rejectsNonLiteralAndOutOfRangePrecision() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT DATE(CURRENT TIMESTAMP(1 + 2)), CURRENT_TIMESTAMP(13), LOCALTIMESTAMP(col)
            """);

        Assertions.assertNotNull(model);
        Assertions.assertEquals(3, context.getProblems().size(), () -> context.getProblems().toString());
    }

    @Test
    void reportsUnsupportedPrecisionAndRecoversFollowingExpressions() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        String sql = "SELECT CURRENT DATE(3), CURRENT_TIMESTAMP, DATE('2026-01-01')";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);

        Assertions.assertNotNull(model);
        Assertions.assertEquals(
            List.of("This special register does not accept a precision suffix"),
            context.getProblems().stream().map(problem -> problem.getMessage()).toList()
        );
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol ->
            symbol.getName().equals("CURRENT_TIMESTAMP") && symbol.getDefinition() instanceof SQLQueryResultPseudoColumn));
        Assertions.assertInstanceOf(SQLQueryValueFunctionExpression.class, model.findNodeContaining(sql.lastIndexOf("DATE(")));
    }

    @Test
    void doesNotMatchMisspelledOrQuotedWords() throws DBException {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(recognitionContext(), """
            SELECT DATE(CURRENT TIMESTAMPx), DATE("CURRENT" TIMESTAMP)
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(model.getAllSymbols().stream()
            .noneMatch(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn));
    }

    @NotNull
    private static SQLQueryRecognitionContext recognitionContext() throws DBException {
        SQLDialect dialect = db2Dialect();
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBSObjectContainer.class));
        Mockito.when(dataSource.getContainer()).thenReturn(Mockito.mock(DBPDataSourceContainer.class));
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        DBCExecutionContext execution = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(dataSource);
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        return new SQLQueryRecognitionContext(new VoidProgressMonitor(), execution, true, false, syntaxManager, dialect);
    }

    @NotNull
    private static SQLDialect db2Dialect() throws DBException {
        SQLDialectMetadata metadata = DBWorkbench.getPlatform().getSQLDialectRegistry().getDialect("db2_luw");
        Assertions.assertNotNull(metadata, "Db2 LUW dialect must be registered");
        return metadata.createInstance();
    }
}
