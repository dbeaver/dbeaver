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
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.dialect.SQLStandardAnalyzer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.stm.STMErrorListener;
import org.jkiss.dbeaver.model.stm.STMSource;
import org.jkiss.dbeaver.model.stm.STMTreeRuleNode;
import org.jkiss.junit.DBeaverUnitTest;
import org.jkiss.utils.Pair;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

public class LSMAnalyzerImplTest extends DBeaverUnitTest {
    private static final LSMAnalyzerParameters PARAMETERS = createParameters();

    private static LSMAnalyzerParameters createParameters() {
        SimplePreferenceStore preferences = new SimplePreferenceStore() {
            @Override
            public void save() {
                // In-memory test preferences.
            }
        };
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager(preferences);
        syntaxManager.init(BasicSQLDialect.INSTANCE, preferences);
        return LSMAnalyzerParameters.forDialect(BasicSQLDialect.INSTANCE, syntaxManager);
    }

    @Test
    public void doesNotForwardErrorsFromFailedSllAttempt() {
        CountingErrorListener listener = new CountingErrorListener();
        SQLStandardAnalyzer analyzer = new ForcedFallbackAnalyzer(PARAMETERS);

        STMTreeRuleNode tree = parse(analyzer, STMSource.fromString("SELECT 1"), listener);
        Assertions.assertEquals("SELECT", tree.start.getText());
        Assertions.assertEquals(0, listener.errorCount);
    }

    @Test
    public void usesOnlySllWhenItSucceeds() {
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("SELECT 1"), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL), analyzer.predictions);
        Assertions.assertEquals(0, analyzer.reusedParserCount);
        Assertions.assertEquals(0, listener.errorCount);
    }

    @Test
    public void fallsBackWhenSllHitsParserError() {
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("(SELECT 1"), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(1, analyzer.reusedParserCount);
        Assertions.assertTrue(listener.errorCount > 0);
    }

    @Test
    public void fallsBackToFreshParserWhenTokenReuseIsUnsupported() {
        CountingErrorListener listener = new CountingErrorListener();
        NoReuseAnalyzer analyzer = new NoReuseAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("(SELECT 1"), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(2, analyzer.prepareParserCount);
    }

    @Test
    public void fallsBackWhenSllLeavesTrailingTokens() {
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer,
            STMSource.fromString("SELECT * FROM Table1 t WHERE t.id = 1 ) extra"),
            listener
        );
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(1, analyzer.reusedParserCount);
    }

    @Test
    public void reusesTokenStreamWhenSourceComesFromReader() throws Exception {
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer,
            STMSource.fromReader(new StringReader("(SELECT 1")),
            listener
        );
        Assertions.assertEquals(1, analyzer.reusedParserCount);
    }

    @Test
    public void fallsBackWhenSllCannotTokenizeInput() {
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("DROP TABLE foo^"), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(0, analyzer.reusedParserCount);
        Assertions.assertEquals(1, listener.errorCount);
    }

    @Test
    public void reportsSameLexerErrorEventsAsFreshLexer() {
        for (String sql : List.of(
            "DROP TABLE foo^^",
            "SELECT !x FROM t",
            "SELECT \\ FROM t",
            "SELECT café FROM t",
            ") SELECT ^",
            "^1 ^2 ^3"
        )) {
            List<ErrorEvent> tracked = parseErrors(new TrackingAnalyzer(PARAMETERS), sql);
            List<ErrorEvent> fresh = parseErrors(new NoReuseAnalyzer(PARAMETERS), sql);

            Assertions.assertEquals(fresh, tracked, sql);
            Assertions.assertFalse(tracked.isEmpty(), sql);
        }
    }

    @Test
    public void reportsLexerErrorsWithFreshLexerState() throws Exception {
        String sql = "DROP TABLE foo^^";
        for (STMSource source : List.of(
            STMSource.fromString(sql),
            STMSource.fromReader(new StringReader(sql))
        )) {
            RecordingErrorListener listener = new RecordingErrorListener();
            TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

            parse(analyzer, source, listener);
            Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
            Assertions.assertEquals(0, analyzer.reusedParserCount);
            Assertions.assertEquals(List.of(14, 15), lexerStreamIndexes(listener));
            Assertions.assertEquals(List.of(14, 15), listener.errors.stream().map(ErrorEvent::charPositionInLine).toList());
        }
    }

    @Test
    public void reportsLexerErrorsAtOffsetWithFreshLexerState() {
        RecordingErrorListener listener = new RecordingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer, new OffsetSource("xxxxxDROP TABLE foo^^", 5), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(0, analyzer.reusedParserCount);
        Assertions.assertEquals(List.of(19, 20), lexerStreamIndexes(listener));
    }

    @Test
    public void reportsLexerErrorsToConsoleWhenNoListenerIsProvided() {
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("DROP TABLE foo^"), null);
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(0, analyzer.reusedParserCount);
    }

    @Test
    public void relexesWhenTokenReuseIsUnsupportedAndLexerFails() {
        RecordingErrorListener listener = new RecordingErrorListener();
        NoReuseAnalyzer analyzer = new NoReuseAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("DROP TABLE foo^"), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(2, analyzer.prepareParserCount);
        Assertions.assertEquals(1, listener.errors.size());
    }

    @Test
    public void relexesWhenSourceComesFromReaderAndLexerFails() throws Exception {
        RecordingErrorListener listener = new RecordingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        parse(analyzer,
            STMSource.fromReader(new StringReader("DROP TABLE foo^")),
            listener
        );
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(0, analyzer.reusedParserCount);
        Assertions.assertEquals(List.of(14), lexerStreamIndexes(listener));
    }

    @Test
    public void fallsBackToFreshParserWhenSourceComesFromReader() throws Exception {
        CountingErrorListener listener = new CountingErrorListener();
        NoReuseAnalyzer analyzer = new NoReuseAnalyzer(PARAMETERS);

        parse(analyzer,
            STMSource.fromReader(new StringReader("(SELECT 1")),
            listener
        );
        Assertions.assertEquals(List.of(PredictionMode.SLL, PredictionMode.LL), analyzer.predictions);
        Assertions.assertEquals(2, analyzer.prepareParserCount);
    }

    @Test
    public void keepsSubclassParserConfigurationOnFallback() {
        CountingErrorListener listener = new CountingErrorListener();
        CustomParserAnalyzer analyzer = new CustomParserAnalyzer(PARAMETERS);

        parse(analyzer, STMSource.fromString("(SELECT 1"), listener);
        Assertions.assertEquals(List.of("CustomSQLStandardParser", "CustomSQLStandardParser"), analyzer.parsers);
    }

    @Test
    public void preservesSourceStartOffsetWhenTokenReuseIsUnsupported() {
        CountingErrorListener listener = new CountingErrorListener();
        NoReuseAnalyzer analyzer = new NoReuseAnalyzer(PARAMETERS);

        STMTreeRuleNode tree = parse(analyzer, new OffsetSource("xxxxx(SELECT 1", 5), listener);
        Assertions.assertEquals("(SELECT 1", tree.getTextContent());
    }

    @Test
    public void doesNotLeakSllLexerErrorsToPreconfiguredListeners() {
        CountingErrorListener externalListener = new CountingErrorListener();
        CountingErrorListener callerListener = new CountingErrorListener();
        ListenerConfiguringAnalyzer analyzer = new ListenerConfiguringAnalyzer(PARAMETERS, externalListener);

        parse(analyzer, STMSource.fromString("DROP TABLE foo^"), callerListener);
        Assertions.assertEquals(1, callerListener.errorCount);
        Assertions.assertEquals(1, externalListener.errorCount);
    }

    @Test
    public void acceptsTrailingSemicolonWithoutLlFallbackOrAdvancingSource() {
        for (String sql : List.of("SELECT 1;", "SELECT 1;   ", "SELECT 1; -- comment\n")) {
            CountingErrorListener listener = new CountingErrorListener();
            TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);
            OffsetSource source = new OffsetSource(sql, 0);

            STMTreeRuleNode tree = parse(analyzer, source, listener);
            Assertions.assertEquals(List.of(PredictionMode.SLL), analyzer.predictions, sql);
            Assertions.assertEquals(0, analyzer.reusedParserCount, sql);
            Assertions.assertEquals(0, listener.errorCount, sql);
            Assertions.assertEquals(1, countErrorChildren(tree, SQLStandardLexer.Semicolon), sql);
            Assertions.assertEquals(sql.indexOf(';') + 1, source.getStream().index(), sql);
        }
    }

    @Test
    public void acceptsTrailingSemicolonWithoutAdvancingReaderSource() throws Exception {
        for (String sql : List.of("SELECT 1; -- comment", "SELECT 1; /* comment */", "SELECT 1;   \n")) {
            CountingErrorListener listener = new CountingErrorListener();
            TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);
            STMSource source = STMSource.fromReader(new StringReader(sql));

            STMTreeRuleNode tree = parse(analyzer, source, listener);
            Assertions.assertEquals(List.of(PredictionMode.SLL), analyzer.predictions, sql);
            Assertions.assertEquals(0, analyzer.reusedParserCount, sql);
            Assertions.assertEquals(0, listener.errorCount, sql);
            Assertions.assertEquals(1, countErrorChildren(tree, SQLStandardLexer.Semicolon), sql);
            Assertions.assertEquals(sql.indexOf(';') + 1, source.getStream().index(), sql);
        }
    }

    @Test
    public void doesNotLexTrailingInputAfterSemicolon() {
        for (String sql : List.of("SELECT 1; ^", "SELECT 1; -- bad^")) {
            RecordingErrorListener listener = new RecordingErrorListener();
            TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);
            OffsetSource source = new OffsetSource(sql, 0);

            STMTreeRuleNode tree = parse(analyzer, source, listener);
            Assertions.assertEquals(List.of(PredictionMode.SLL), analyzer.predictions, sql);
            Assertions.assertEquals(0, analyzer.reusedParserCount, sql);
            Assertions.assertEquals(0, listener.errors.size(), sql);
            Assertions.assertEquals(1, countErrorChildren(tree, SQLStandardLexer.Semicolon), sql);
            Assertions.assertEquals(9, source.getStream().index(), sql);
        }
    }

    @Test
    public void preservesBufferedTrailingTokensWhenAcceptingSemicolon() {
        String sql = "DO $body$ BEGIN SELECT 1; END; $body$;\n";
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);

        STMTreeRuleNode tree = parse(analyzer, STMSource.fromString(sql), listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL), analyzer.predictions);
        Assertions.assertEquals(1, countErrorChildren(tree, SQLStandardLexer.Semicolon));
        int errorNodeCount = 0;
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (tree.getChild(i) instanceof ErrorNode) {
                errorNodeCount++;
            }
        }
        Assertions.assertEquals(2, errorNodeCount);
    }

    @Test
    public void doesNotLookPastTrailingSemicolon() {
        CountingErrorListener listener = new CountingErrorListener();
        TrackingAnalyzer analyzer = new TrackingAnalyzer(PARAMETERS);
        OffsetSource source = new OffsetSource("SELECT 1; SELECT 2", 0);

        STMTreeRuleNode tree = parse(analyzer, source, listener);
        Assertions.assertEquals(List.of(PredictionMode.SLL), analyzer.predictions);
        Assertions.assertEquals(0, analyzer.reusedParserCount);
        Assertions.assertEquals(0, listener.errorCount);
        Assertions.assertEquals(1, countErrorChildren(tree, SQLStandardLexer.Semicolon));
        Assertions.assertEquals(9, source.getStream().index());
    }

    private static int countErrorChildren(STMTreeRuleNode tree, int tokenType) {
        int count = 0;
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (tree.getChild(i) instanceof ErrorNode errorNode && errorNode.getSymbol().getType() == tokenType) {
                count++;
            }
        }
        return count;
    }


    @NotNull
    private static STMTreeRuleNode parse(
        @NotNull SQLStandardAnalyzer analyzer,
        @NotNull STMSource source,
        @Nullable STMErrorListener listener
    ) {
        STMTreeRuleNode tree = analyzer.parseSqlQueryTree(source, listener);
        Assertions.assertNotNull(tree);
        return tree;
    }

    private static List<ErrorEvent> parseErrors(SQLStandardAnalyzer analyzer, String sql) {
        RecordingErrorListener listener = new RecordingErrorListener();
        analyzer.parseSqlQueryTree(STMSource.fromString(sql), listener);
        return listener.errors;
    }

    private static List<Integer> lexerStreamIndexes(@NotNull RecordingErrorListener listener) {
        return listener.errors.stream()
            .filter(ErrorEvent::lexer)
            .map(ErrorEvent::streamIndex)
            .toList();
    }

    private static final class TrackingAnalyzer extends SQLStandardAnalyzer {
        private final List<PredictionMode> predictions = new ArrayList<>();
        private int reusedParserCount;

        private TrackingAnalyzer(@NotNull LSMAnalyzerParameters parameters) {
            super(parameters);
        }

        @Override
        protected boolean usesStandardSllParsing() {
            return true;
        }

        @NotNull
        @Override
        protected STMTreeRuleNode parseSqlQueryImpl(@NotNull SQLStandardParser parser) {
            predictions.add(parser.getInterpreter().getPredictionMode());
            return super.parseSqlQueryImpl(parser);
        }

        @NotNull
        @Override
        protected SQLStandardParser createParser(
            @NotNull TokenStream tokenStream,
            @NotNull LSMAnalyzerParameters parameters
        ) {
            reusedParserCount++;
            return new SQLStandardParser(tokenStream, parameters);
        }
    }

    private static final class NoReuseAnalyzer extends SQLStandardAnalyzer {
        private final List<PredictionMode> predictions = new ArrayList<>();
        private int prepareParserCount;

        private NoReuseAnalyzer(@NotNull LSMAnalyzerParameters parameters) {
            super(parameters);
        }

        @NotNull
        @Override
        protected STMTreeRuleNode parseSqlQueryImpl(@NotNull SQLStandardParser parser) {
            predictions.add(parser.getInterpreter().getPredictionMode());
            return super.parseSqlQueryImpl(parser);
        }

        @Nullable
        @Override
        protected SQLStandardParser createParser(
            @NotNull TokenStream tokenStream,
            @NotNull LSMAnalyzerParameters parameters
        ) {
            return null;
        }

        @NotNull
        @Override
        protected SQLStandardParser prepareParser(
            @NotNull STMSource source,
            @Nullable STMErrorListener errorListener
        ) {
            prepareParserCount++;
            return super.prepareParser(source, errorListener);
        }
    }

    private static final class ForcedFallbackAnalyzer extends SQLStandardAnalyzer {
        private ForcedFallbackAnalyzer(@NotNull LSMAnalyzerParameters parameters) {
            super(parameters);
        }

        @NotNull
        @Override
        protected SQLStandardParser createParser(
            @NotNull TokenStream tokenStream,
            @NotNull LSMAnalyzerParameters parameters
        ) {
            return new SQLStandardParser(tokenStream, parameters);
        }

        @NotNull
        @Override
        protected STMTreeRuleNode parseSqlQueryImpl(@NotNull SQLStandardParser parser) {
            if (parser.getInterpreter().getPredictionMode() == PredictionMode.SLL) {
                parser.notifyErrorListeners("Forced SLL failure");
            }
            return super.parseSqlQueryImpl(parser);
        }
    }

    private static final class CustomSQLStandardParser extends SQLStandardParser {
        private CustomSQLStandardParser(
            @NotNull TokenStream input,
            @NotNull LSMAnalyzerParameters parameters
        ) {
            super(input, parameters);
        }
    }

    private static final class CustomParserAnalyzer extends SQLStandardAnalyzer {
        private final List<String> parsers = new ArrayList<>();

        private CustomParserAnalyzer(@NotNull LSMAnalyzerParameters parameters) {
            super(parameters);
        }

        @NotNull
        @Override
        protected Pair<SQLStandardLexer, SQLStandardParser> createParser(
            @NotNull STMSource source,
            @NotNull LSMAnalyzerParameters parameters
        ) {
            SQLStandardLexer lexer = createLexer(source, parameters);
            SQLStandardParser parser = new CustomSQLStandardParser(new CommonTokenStream(lexer), parameters);
            return new Pair<>(lexer, parser);
        }

        @NotNull
        @Override
        protected STMTreeRuleNode parseSqlQueryImpl(@NotNull SQLStandardParser parser) {
            parsers.add(parser.getClass().getSimpleName());
            return super.parseSqlQueryImpl(parser);
        }
    }

    private static final class ListenerConfiguringAnalyzer extends SQLStandardAnalyzer {
        private final STMErrorListener extraListener;

        private ListenerConfiguringAnalyzer(
            @NotNull LSMAnalyzerParameters parameters,
            @NotNull STMErrorListener extraListener
        ) {
            super(parameters);
            this.extraListener = extraListener;
        }

        @NotNull
        @Override
        protected Pair<SQLStandardLexer, SQLStandardParser> createParser(
            @NotNull STMSource source,
            @NotNull LSMAnalyzerParameters parameters
        ) {
            SQLStandardLexer lexer = createLexer(source, parameters);
            lexer.addErrorListener(extraListener);
            SQLStandardParser parser = new SQLStandardParser(new CommonTokenStream(lexer), parameters);
            parser.addErrorListener(extraListener);
            return new Pair<>(lexer, parser);
        }
    }

    private static final class OffsetSource implements STMSource {
        private final CharStream stream;

        private OffsetSource(@NotNull String text, int offset) {
            this.stream = CharStreams.fromString(text);
            this.stream.seek(offset);
        }

        @Override
        public CharStream getStream() {
            return stream;
        }
    }

    private record ErrorEvent(
        boolean lexer,
        int streamIndex,
        int line,
        int charPositionInLine,
        @NotNull String message
    ) {
    }

    private static final class RecordingErrorListener extends BaseErrorListener implements STMErrorListener {
        private final List<ErrorEvent> errors = new ArrayList<>();

        @Override
        public void syntaxError(
            @NotNull Recognizer<?, ?> recognizer,
            @Nullable Object offendingSymbol,
            int line,
            int charPositionInLine,
            @NotNull String msg,
            @Nullable RecognitionException e
        ) {
            boolean lexer = recognizer instanceof Lexer;
            int streamIndex = lexer ? ((Lexer) recognizer).getInputStream().index() : -1;
            errors.add(new ErrorEvent(lexer, streamIndex, line, charPositionInLine, msg));
        }
    }

    private static final class CountingErrorListener extends BaseErrorListener implements STMErrorListener {
        private int errorCount;

        @Override
        public void syntaxError(
            @NotNull Recognizer<?, ?> recognizer,
            @Nullable Object offendingSymbol,
            int line,
            int charPositionInLine,
            @NotNull String msg,
            @Nullable RecognitionException e
        ) {
            errorCount++;
        }
    }
}
