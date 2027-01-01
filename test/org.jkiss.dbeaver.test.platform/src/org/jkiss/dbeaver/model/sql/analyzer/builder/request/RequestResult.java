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
package org.jkiss.dbeaver.model.sql.analyzer.builder.request;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.DBPKeywordType;
import org.jkiss.dbeaver.model.DBPNamedObject;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionAnalyzer;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionContext;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionProposalBase;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionRequest;
import org.jkiss.dbeaver.model.sql.parser.SQLParserContext;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionAnalyzer;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionContext;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionProposal;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.tracking.SQLScriptVariablesTracker;
import org.jkiss.utils.Pair;
import org.junit.jupiter.api.Assertions;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RequestResult {
    private final DBPDataSource dataSource;
    private boolean searchProcedures;
    private boolean suggestFunctionsInFromAndJoin;
    private boolean validateFunctions = true;

    public RequestResult(@NotNull DBPDataSource dataSource) {
        this.dataSource = dataSource;
    }

    @NotNull
    public RequestResult setSearchProcedures(boolean searchProcedures) {
        this.searchProcedures = searchProcedures;
        return this;
    }

    @NotNull
    public RequestResult setSuggestFunctionsInFromAndJoin(boolean suggestFunctionsInFromAndJoin) {
        this.suggestFunctionsInFromAndJoin = suggestFunctionsInFromAndJoin;
        return this;
    }

    @NotNull
    public RequestResult setValidateFunctions(boolean validateFunctions) {
        this.validateFunctions = validateFunctions;
        return this;
    }

    @NotNull
    public List<SQLCompletionProposalBase> request(@NotNull String sql) throws DBException {
        return request(sql, true);
    }

    @NotNull
    public List<SQLCompletionProposalBase> request(@NotNull String sql, boolean simpleMode) throws DBException {
        final SQLCompletionRequest request = prepareCompletionRequest(sql, simpleMode);

        final SQLCompletionAnalyzer analyzer = new SQLCompletionAnalyzer(request);
        analyzer.setCheckNavigatorNodes(false);
        analyzer.runAnalyzer(new VoidProgressMonitor());
        return analyzer.getProposals();
    }

    /**
     * Returns the list of proposals that semantic autocompletion engine returns for the provided text in simple mode
     */
    public Set<String> requestNewStrings(@NotNull String sql) throws DBException {
        return this.requestNewStrings(sql, true);
    }

    /**
     * Returns the list of proposals that semantic autocompletion engine returns for the provided text
     */
    public Set<String> requestNewStrings(@NotNull String sql, boolean simpleMode) throws DBException {
        var r = this.requestNewInternal(sql, simpleMode);
        return proposalStrings(r);
    }

    /** Semantic proposals for a caret in one query, including their item kinds. */
    @NotNull
    public List<? extends SQLQueryCompletionProposal> requestNewProposals(@NotNull String sql) throws DBException {
        return this.requestNewInternal(sql, true).getSecond();
    }

    /** An unchanged query model can serve completion at multiple offsets without being parsed again. */
    public record PreparedQuery(
        @NotNull String text,
        @NotNull SQLQueryModel model,
        @NotNull List<SQLQueryRecognitionProblemInfo> problems
    ) {
    }

    @NotNull
    public PreparedQuery prepareQuery(@NotNull String text) {
        SQLCompletionRequest request = this.prepareCompletionRequest(text + "|", true);
        return this.recognizeQuery(request, new VoidProgressMonitor());
    }

    @NotNull
    public List<? extends SQLQueryCompletionProposal> requestNewProposals(@NotNull PreparedQuery query, int offset) throws DBException {
        if (offset < 0 || offset > query.text().length()) {
            throw new IllegalArgumentException("Completion offset is outside the prepared query");
        }
        String marked = query.text().substring(0, offset) + "|" + query.text().substring(offset);
        SQLCompletionRequest request = this.prepareCompletionRequest(marked, true);
        Assertions.assertEquals(query.text(), request.getActiveQuery().getText());
        SQLQueryCompletionAnalyzer analyzer = getSqlQueryCompletionAnalyzer(query.text(), query.model(), request,
            request.getContext().getDataSource().getSQLDialect());
        try {
            analyzer.run(new VoidProgressMonitor());
        } catch (InvocationTargetException | InterruptedException e) {
            throw new DBException("Error while preparing completion proposals", e);
        }
        return analyzer.getResult();
    }

    /** Semantic proposals for a caret in a script, preserving the active statement's document offset. */
    @NotNull
    public Set<String> requestNewScriptStrings(@NotNull String script) throws DBException {
        return proposalStrings(this.requestNewScriptInternal(script));
    }

    @NotNull
    public List<? extends SQLQueryCompletionProposal> requestNewScriptProposals(@NotNull String script) throws DBException {
        return this.requestNewScriptInternal(script).getSecond();
    }

    @NotNull
    private static Set<String> proposalStrings(
        @NotNull Pair<SQLCompletionRequest, List<? extends SQLQueryCompletionProposal>> r
    ) {
        return r.getSecond().stream().map(p -> {
            try {
                if (p.getReplacementLength() > 0) {
                    String originalString = r.getFirst().getDocument().get(p.getReplacementOffset(), p.getReplacementLength());
                    String replacementFragment = p.getReplacementString().substring(0, originalString.length());
                    if (originalString.equals(replacementFragment) && replacementFragment.endsWith(".")) {
                        return p.getReplacementString().substring(replacementFragment.length());
                    } else {
                        return p.getReplacementString();
                    }
                } else {
                    return p.getReplacementString();
                }
            } catch (BadLocationException e) {
                throw new RuntimeException(e);
            }
        }).collect(Collectors.toSet());
    }

    @NotNull
    private Pair<SQLCompletionRequest, List<? extends SQLQueryCompletionProposal>> requestNewScriptInternal(
        @NotNull String script
    ) throws DBException {
        SQLCompletionRequest request = prepareCompletionRequest(script, true);
        SQLParserContext parserContext = new SQLParserContext(
            this.dataSource, request.getContext().getSyntaxManager(), request.getContext().getRuleManager(), request.getDocument()
        );
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            parserContext, 0, request.getDocument().getLength(), false, false, false, true
        );
        SQLScriptElement active = SQLScriptParser.extractQueryAtPos(parserContext, request.getDocumentOffset(), false);
        Assertions.assertInstanceOf(SQLQuery.class, active, "No active SQL query in script: " + script);
        SQLQuery query = (SQLQuery) active;
        SQLCompletionRequest scriptRequest = new SQLCompletionRequest(
            request.getContext(), request.getDocument(), request.getDocumentOffset(), query, true
        );

        SQLDialect dialect = this.dataSource.getSQLDialect();
        DBRProgressMonitor monitor = new VoidProgressMonitor();
        SQLQueryRecognitionContext recognitionContext = new SQLQueryRecognitionContext(
            monitor, request.getContext().getExecutionContext(), true, this.validateFunctions,
            request.getContext().getSyntaxManager(), dialect
        );
        SQLScriptVariablesTracker variablesTracker = SQLScriptVariablesTracker.create(dialect.getScriptVariableScope());
        variablesTracker.trackElements(elements);
        if (!variablesTracker.usesReconciledElements()) {
            for (SQLScriptElement element : elements) {
                if (element.getOffset() >= query.getOffset()) {
                    break;
                }
                if (element instanceof SQLQuery earlier && earlier.hasVariableKeyword()) {
                    var earlierVariables = variablesTracker.getVisibleVariablesAt(recognitionContext, earlier.getOffset());
                    recognitionContext.reset();
                    SQLQueryModel earlierModel = SQLQueryModelRecognizer.recognizeQuery(
                        recognitionContext, earlier.getOriginalText(), earlierVariables
                    );
                    if (earlierModel != null) {
                        variablesTracker.acceptAnalysisResult(earlier, earlierModel);
                    }
                }
            }
        }
        var visibleVariables = variablesTracker.getVisibleVariablesAt(recognitionContext, query.getOffset());
        recognitionContext.reset();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            recognitionContext, query.getOriginalText(), visibleVariables
        );
        Assertions.assertNotNull(model, script);
        SQLDocumentSyntaxContext documentContext = new SQLDocumentSyntaxContext();
        SQLDocumentScriptItemSyntaxContext item = documentContext.registerScriptItemContext(
            query.getOriginalText(), model, query.getOffset(), query.getLength(), false
        );
        SQLQueryCompletionAnalyzer analyzer = new SQLQueryCompletionAnalyzer(
            m -> SQLQueryCompletionContext.prepareCompletionContext(
                new SQLScriptItemAtOffset(query.getOffset(), item), scriptRequest.getDocumentOffset(),
                scriptRequest.getContext().getExecutionContext(), dialect
            ),
            scriptRequest,
            scriptRequest::getDocumentOffset
        );
        try {
            analyzer.run(monitor);
        } catch (InvocationTargetException | InterruptedException e) {
            throw new DBException("Error while preparing script completion proposals", e);
        }
        return Pair.of(scriptRequest, analyzer.getResult());
    }

    @NotNull
    private Pair<SQLCompletionRequest, List<? extends SQLQueryCompletionProposal>> requestNewInternal(
        @NotNull String sql,
        boolean simpleMode
    ) throws DBException {
        final SQLCompletionRequest request = prepareCompletionRequest(sql, simpleMode);
        final String queryText = request.getActiveQuery().getText();
        final DBRProgressMonitor monitor = new VoidProgressMonitor();

        SQLQueryModel queryModel = this.recognizeQuery(request, monitor).model();
        SQLDialect dialect = request.getContext().getDataSource().getSQLDialect();
        final SQLQueryCompletionAnalyzer analyzer = getSqlQueryCompletionAnalyzer(queryText, queryModel, request, dialect);
        try {
            analyzer.run(monitor);
        } catch (InvocationTargetException | InterruptedException e) {
            throw new DBException("Error while preparing completion proposals", e);
        }
        return Pair.of(request, analyzer.getResult());
    }

    @NotNull
    private PreparedQuery recognizeQuery(@NotNull SQLCompletionRequest request, @NotNull DBRProgressMonitor monitor) {
        String queryText = request.getActiveQuery().getText();
        SQLQueryRecognitionContext recognitionContext = new SQLQueryRecognitionContext(
            monitor,
            request.getContext().getExecutionContext(),
            true,
            this.validateFunctions,
            request.getContext().getSyntaxManager(),
            request.getContext().getDataSource().getSQLDialect()
        );
        recognitionContext.reset();
        SQLDialect dialect = request.getContext().getDataSource().getSQLDialect();
        SQLScriptVariablesTracker variablesTracker = SQLScriptVariablesTracker.create(dialect.getScriptVariableScope());
        SQLQuery query = new SQLQuery(null, queryText);
        variablesTracker.trackElements(List.of(query));
        var visibleVariables = variablesTracker.getVisibleVariablesAt(recognitionContext, 0);
        recognitionContext.reset();
        SQLQueryModel queryModel = SQLQueryModelRecognizer.recognizeQuery(recognitionContext, queryText, visibleVariables);
        Assertions.assertNotNull(queryModel);
        return new PreparedQuery(queryText, queryModel, List.copyOf(recognitionContext.getProblems()));
    }

    @NotNull
    private static SQLQueryCompletionAnalyzer getSqlQueryCompletionAnalyzer(
        String queryText,
        SQLQueryModel queryModel,
        SQLCompletionRequest request,
        SQLDialect dialect
    ) {
        SQLDocumentSyntaxContext documentContext = new SQLDocumentSyntaxContext();
        SQLDocumentScriptItemSyntaxContext scriptItemContext = documentContext.registerScriptItemContext(
            queryText,
            queryModel,
            0,
            queryText.length(),
            false
        );
        final SQLQueryCompletionAnalyzer analyzer = new SQLQueryCompletionAnalyzer(
            m -> SQLQueryCompletionContext.prepareCompletionContext(
                new SQLScriptItemAtOffset(0, scriptItemContext),
                request.getDocumentOffset(),
                request.getContext().getExecutionContext(),
                dialect
            ),
            request,
            request::getDocumentOffset
        );
        return analyzer;
    }

    @NotNull
    private SQLCompletionRequest prepareCompletionRequest(@NotNull String sql, boolean simpleMode) {
        final DBCExecutionContext executionContext = mock(DBCExecutionContext.class);
        when(executionContext.getDataSource()).thenReturn(dataSource);

        final SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dataSource.getSQLDialect(), dataSource.getContainer().getPreferenceStore());

        final SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);
        ruleManager.loadRules(dataSource, false);

        final Pair<String, Integer> cursor = getCursorFromQuery(sql);

        final Document document = new Document();
        document.set(cursor.getFirst());

        final SQLCompletionContext context = new CompletionContext(
            dataSource,
            syntaxManager,
            ruleManager,
            executionContext,
            searchProcedures,
            suggestFunctionsInFromAndJoin
        );

        final SQLCompletionRequest request = new SQLCompletionRequest(
            context,
            document,
            cursor.getSecond(),
            new SQLQuery(context.getDataSource(), cursor.getFirst()),
            simpleMode
        );
        return request;
    }

    @NotNull
    private static Pair<String, Integer> getCursorFromQuery(@NotNull String sql) {
        final int cursor = sql.indexOf('|');
        if (cursor < 0) {
            throw new IllegalArgumentException("Can't locate cursor in query");
        }
        return new Pair<>(sql.substring(0, cursor) + sql.substring(cursor + 1), cursor);
    }

    private static class CompletionContext implements SQLCompletionContext {
        private final DBPDataSource dataSource;
        private final SQLSyntaxManager syntaxManager;
        private final SQLRuleManager ruleManager;
        private final DBCExecutionContext executionContext;
        private final boolean searchProcedures;
        private final boolean suggestFunctionsInFromAndJoin;

        private CompletionContext(
            DBPDataSource dataSource,
            SQLSyntaxManager syntaxManager,
            SQLRuleManager ruleManager,
            DBCExecutionContext executionContext,
            boolean searchProcedures,
            boolean suggestFunctionsInFromAndJoin
        ) {
            this.dataSource = dataSource;
            this.syntaxManager = syntaxManager;
            this.ruleManager = ruleManager;
            this.executionContext = executionContext;
            this.searchProcedures = searchProcedures;
            this.suggestFunctionsInFromAndJoin = suggestFunctionsInFromAndJoin;
        }

        @Override
        public DBPDataSource getDataSource() {
            return dataSource;
        }

        @Override
        public DBCExecutionContext getExecutionContext() {
            return executionContext;
        }

        @Override
        public SQLSyntaxManager getSyntaxManager() {
            return syntaxManager;
        }

        @Override
        public SQLRuleManager getRuleManager() {
            return ruleManager;
        }

        @Override
        public boolean isUseFQNames() {
            return false;
        }

        @Override
        public boolean isReplaceWords() {
            return false;
        }

        @Override
        public boolean isShowServerHelp() {
            return false;
        }

        @Override
        public boolean isUseShortNames() {
            return false;
        }

        @Override
        public int getInsertCase() {
            return PROPOSAL_CASE_DEFAULT;
        }

        @Override
        public boolean isSearchProcedures() {
            return searchProcedures;
        }

        @Override
        public boolean isSuggestFunctionsInFromAndJoin() {
            return suggestFunctionsInFromAndJoin;
        }

        @Override
        public boolean isSearchInsideNames() {
            return false;
        }

        @Override
        public boolean isSortAlphabetically() {
            return false;
        }

        @Override
        public boolean isSearchGlobally() {
            return false;
        }

        @Override
        public boolean isHideDuplicates() {
            return false;
        }

        @Override
        public boolean isShowValues() {
            return true;
        }

        @Override
        public boolean isForceQualifiedColumnNames() {
            return false;
        }

        @Override
        public SQLCompletionProposalBase createProposal(
            @NotNull SQLCompletionRequest request,
            @NotNull String displayString,
            @NotNull String replacementString,
            int cursorPosition,
            @Nullable DBPImage image,
            @NotNull DBPKeywordType proposalType,
            @Nullable String description,
            @Nullable DBPNamedObject object,
            @NotNull Map<String, Object> params
        ) {
            return new SQLCompletionProposalBase(
                request,
                displayString,
                replacementString,
                cursorPosition,
                image,
                proposalType,
                description,
                object,
                params
            );
        }
    }
}
