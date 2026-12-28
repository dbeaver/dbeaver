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
package org.jkiss.dbeaver.model.sql.semantics.model.select;

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProjectionAliasVisibilityScope;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultPseudoColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryTupleRefEntry;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFlattenedExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTupleReferenceExpression;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMTreeTermNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Describes SELECT clause
 */
public class SQLQueryRowsProjectionModel extends SQLQueryRowsSourceModel {

    private static final Log log = Log.getLog(SQLQueryRowsProjectionModel.class);

    public static class FiltersData<T> {

        @NotNull
        private static final FiltersData<?> EMPTY = new FiltersData<>(null, null, null, null, null, null, null, null, null);

        @NotNull
        @SuppressWarnings("unchecked")
        public static <T> FiltersData<T> empty() {
            return (FiltersData<T>) EMPTY;
        }

        @NotNull
        public static <T> FiltersData<T> of(
            @Nullable T where, @Nullable T groupBy, @Nullable T having, @Nullable T orderBy, @Nullable T rowLimit
        ) {
            return new FiltersData<>(where, groupBy, having, null, orderBy, null, null, null, rowLimit);
        }

        @NotNull
        public static <T> FiltersData<T> ofLimit(@Nullable T rowLimit) {
            return rowLimit == null ? empty() : of(null, null, null, null, rowLimit);
        }

        @Nullable
        public final T whereClause;
        @Nullable
        public final T groupByClause;
        @Nullable
        public final T havingClause;
        @Nullable
        public final T qualifyClause;
        @Nullable
        public final T orderByClause;
        @Nullable
        public final T windowClause;
        @Nullable
        private final T streamingWindowClause;
        @Nullable
        private final T limitByClause;
        @Nullable
        private final T rowLimitClause;

        private FiltersData(
            @Nullable T where,
            @Nullable T groupBy,
            @Nullable T having,
            @Nullable T qualify,
            @Nullable T orderBy,
            @Nullable T window,
            @Nullable T streamingWindow,
            @Nullable T limitBy,
            @Nullable T rowLimit
        ) {
            this.whereClause = where;
            this.groupByClause = groupBy;
            this.havingClause = having;
            this.qualifyClause = qualify;
            this.orderByClause = orderBy;
            this.windowClause = window;
            this.streamingWindowClause = streamingWindow;
            this.limitByClause = limitBy;
            this.rowLimitClause = rowLimit;
        }
    }

    @NotNull
    private final SQLQueryLexicalScope selectListScope;
    @NotNull
    private final SQLQueryRowsSourceModel fromSource; // from tableExpression
    @NotNull
    private final SQLQuerySelectionResultModel result; // selectList

    @NotNull
    private final FiltersData<SQLQueryValueExpression> filterExprs;
    @NotNull
    private final FiltersData<SQLQueryLexicalScope> filterScopes;

    @Nullable
    private final SQLQueryLexicalScope fromScope;
    @Nullable
    private final SQLQueryLexicalScope tailScope;
    @Nullable
    private final SQLQueryRowsProjectionDistinctModel distinctOn;

    public SQLQueryRowsProjectionModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryLexicalScope selectListScope,
        @NotNull SQLQueryRowsSourceModel fromSource,
        @Nullable SQLQueryLexicalScope fromScope,
        @NotNull FiltersData<SQLQueryValueExpression> filterExprs,
        @NotNull FiltersData<SQLQueryLexicalScope> filterScopes,
        @NotNull SQLQuerySelectionResultModel result,
        @Nullable SQLQueryLexicalScope tailScope,
        @Nullable SQLQueryRowsProjectionDistinctModel distinctOn
    ) {
        super(
            syntaxNode,
            fromSource,
            result,
            filterExprs.whereClause,
            filterExprs.havingClause,
            filterExprs.groupByClause,
            filterExprs.qualifyClause,
            filterExprs.orderByClause,
            filterExprs.windowClause,
            filterExprs.streamingWindowClause,
            filterExprs.limitByClause,
            distinctOn,
            filterExprs.rowLimitClause
        );
        this.result = result;
        this.selectListScope = selectListScope;
        this.fromSource = fromSource;
        this.filterExprs = filterExprs;
        this.filterScopes = filterScopes;
        this.distinctOn = distinctOn;

        this.registerLexicalScope(selectListScope);
        if (fromScope != null) {
            this.registerLexicalScope(fromScope);
        }
        Stream.of(
            filterScopes.whereClause,
            filterScopes.havingClause,
            filterScopes.groupByClause,
            filterScopes.qualifyClause,
            filterScopes.orderByClause,
            filterScopes.windowClause,
            filterScopes.streamingWindowClause,
            filterScopes.limitByClause,
            filterScopes.rowLimitClause
        ).filter(Objects::nonNull).forEach(this::registerLexicalScope);

        this.fromScope = fromScope;
        this.tailScope = tailScope;
    }

    @NotNull
    public SQLQueryRowsSourceModel getFromSource() {
        return fromSource;
    }

    @NotNull
    public SQLQuerySelectionResultModel getResult() {
        return result;
    }

    @Nullable
    public SQLQueryValueExpression getWhereClause() {
        return this.filterExprs.whereClause;
    }

    @Nullable
    public SQLQueryValueExpression getHavingClause() {
        return this.filterExprs.havingClause;
    }

    @Nullable
    public SQLQueryValueExpression getQualifyClause() {
        return this.filterExprs.qualifyClause;
    }

    @Nullable
    public SQLQueryValueExpression getGroupByClause() {
        return this.filterExprs.groupByClause;
    }

    @Nullable
    public SQLQueryValueExpression getOrderByClause() {
        return this.filterExprs.orderByClause;
    }

    @Nullable
    public SQLQueryRowsProjectionDistinctModel getDistinctOnClause() {
        return this.distinctOn;
    }

    @Nullable
    public SQLQueryValueExpression getRowLimitClause() {
        return this.filterExprs.rowLimitClause;
    }

    @Nullable
    public SQLQueryValueExpression getLimitByClause() {
        return this.filterExprs.limitByClause;
    }

    @Nullable
    public SQLQueryValueExpression getStreamingWindowClause() {
        return this.filterExprs.streamingWindowClause;
    }

    public boolean isEmitChanges() {
        STMTreeNode table = this.getSyntaxNode().findFirstChildOfName(STMKnownRuleNames.tableExpression);
        return table != null && table.findFirstChildOfName(STMKnownRuleNames.emitChangesClause) != null;
    }

    /**
     * TODO Expose query-local window declarations to navigation and window-name completion.
     * Until then only the value operands are resolved, using the query input.
     */
    @Nullable
    public SQLQueryValueFlattenedExpression getWindowClause() {
        return (SQLQueryValueFlattenedExpression) this.filterExprs.windowClause;
    }

    @NotNull
    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.fromScope != null) {
            this.fromScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsSourceRef(context));
        }

        SQLQueryRowsSourceContext resolvedContext = this.fromSource.resolveRowSources(context, statistics).setCteSourcesFrom(context);

        if (this.filterExprs.whereClause != null) {
            this.filterExprs.whereClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.havingClause != null) {
            this.filterExprs.havingClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.groupByClause != null) {
            this.filterExprs.groupByClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.qualifyClause != null) {
            this.filterExprs.qualifyClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.windowClause != null) {
            this.filterExprs.windowClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.streamingWindowClause != null) {
            this.filterExprs.streamingWindowClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.orderByClause != null) {
            this.filterExprs.orderByClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.limitByClause != null) {
            this.filterExprs.limitByClause.resolveRowSources(resolvedContext, statistics);
        }
        if (this.distinctOn != null) {
            this.distinctOn.resolveRowSources(resolvedContext, statistics);
        }
        if (this.filterExprs.rowLimitClause != null) {
            this.filterExprs.rowLimitClause.resolveRowSources(context, statistics);
        }
        return resolvedContext.reset();
    }

    @NotNull
    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext unresolvedResult = context.combine(this.fromSource.getRowsDataContext());
        this.selectListScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(unresolvedResult));
        EnumSet<ProjectionAliasVisibilityScope> aliasVisibilities = this.getRowsSources().getDialect().getDialectFeatures().getProjectionAliasVisibilityScope();

        List<SQLQueryResultColumn> resultColumns = this.result.expandColumns(unresolvedResult, this, statistics);
        List<SQLQueryResultPseudoColumn> resultPseudoColumns = unresolvedResult.getPseudoColumnsList().stream()
            .filter(s -> s.propagationPolicy.projected).toList();
        SQLQueryRowsDataContext resolvedResult = this.getRowsSources().makeTuple(this, resultColumns, resultPseudoColumns);
        if (this.filterExprs.rowLimitClause != null) {
            // Count and offset are evaluated without the rows or projection aliases of this SELECT.
            if (!this.filterExprs.rowLimitClause.tryResolveValueRelations(context, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.rowLimitClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context));
        }

        SQLQueryRowsDataContext filtersContext = unresolvedResult.combine(resolvedResult);
        if (this.filterExprs.whereClause != null) {
            SQLQueryRowsDataContext clauseCtx = aliasVisibilities.contains(ProjectionAliasVisibilityScope.WHERE)
                ? filtersContext
                : unresolvedResult;
            boolean resolved = clauseCtx == unresolvedResult
                ? this.filterExprs.whereClause.tryResolveValueRelations(clauseCtx, statistics)
                : this.filterExprs.whereClause.tryResolveContextAwareValueRelations(clauseCtx, unresolvedResult, statistics);
            if (!resolved) {
                return resolvedResult;
            }
            this.filterScopes.whereClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(clauseCtx));
        }
        if (this.filterExprs.havingClause != null) {
            SQLQueryRowsDataContext clauseCtx = aliasVisibilities.contains(ProjectionAliasVisibilityScope.HAVING)
                ? filtersContext
                : unresolvedResult;
            boolean resolved = clauseCtx == unresolvedResult
                ? this.filterExprs.havingClause.tryResolveValueRelations(clauseCtx, statistics)
                : this.filterExprs.havingClause.tryResolveContextAwareValueRelations(clauseCtx, unresolvedResult, statistics);
            if (!resolved) {
                return resolvedResult;
            }
            this.filterScopes.havingClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(clauseCtx));
        }
        if (this.filterExprs.groupByClause != null) { // TODO consider dropping certain pseudocolumns
            SQLQueryRowsDataContext clauseCtx = aliasVisibilities.contains(ProjectionAliasVisibilityScope.GROUP_BY)
                ? filtersContext
                : unresolvedResult;
            boolean resolved = clauseCtx == unresolvedResult
                ? this.filterExprs.groupByClause.tryResolveValueRelations(clauseCtx, statistics)
                : this.filterExprs.groupByClause.tryResolveContextAwareValueRelations(clauseCtx, unresolvedResult, statistics);
            if (!resolved) {
                return resolvedResult;
            }
            this.filterScopes.groupByClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(clauseCtx));
        }
        if (this.distinctOn != null) {
            boolean aliasesVisible = aliasVisibilities.contains(ProjectionAliasVisibilityScope.DISTINCT_ON);
            if (!this.distinctOn.tryResolveKeys(unresolvedResult, resolvedResult, aliasesVisible, statistics)) {
                return resolvedResult;
            }
        }
        if (this.filterExprs.windowClause != null) {
            if (!this.filterExprs.windowClause.tryResolveValueRelations(unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.windowClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(unresolvedResult));
        }
        if (this.filterExprs.streamingWindowClause != null) {
            if (!this.filterExprs.streamingWindowClause.tryResolveValueRelations(unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.streamingWindowClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(unresolvedResult));
        }
        if (this.filterExprs.qualifyClause != null) {
            if (!this.filterExprs.qualifyClause.tryResolveContextAwareValueRelations(filtersContext, unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.qualifyClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(filtersContext));
        }
        if (this.filterExprs.orderByClause != null) {
            SQLQueryRowsDataContext clauseCtx = aliasVisibilities.contains(ProjectionAliasVisibilityScope.ORDER_BY)
                ? filtersContext
                : unresolvedResult;
            boolean resolved = clauseCtx == unresolvedResult
                ? this.filterExprs.orderByClause.tryResolveValueRelations(clauseCtx, statistics)
                : this.filterExprs.orderByClause.tryResolveContextAwareValueRelations(clauseCtx, unresolvedResult, statistics);
            if (!resolved) {
                return resolvedResult;
            }
            this.filterScopes.orderByClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(clauseCtx));
        }
        if (this.filterExprs.limitByClause != null) {
            // Per-key limits use SELECT columns and projection aliases, like ClickHouse's ORDER BY.
            if (!this.filterExprs.limitByClause.tryResolveContextAwareValueRelations(filtersContext, unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.limitByClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(filtersContext));
        }

        if (this.tailScope != null) {
            this.setTailOrigin(this.tailScope == this.fromScope ? this.fromSource.getTailOrigin() : this.tailScope.getSymbolsOrigin());
        }

        return resolvedResult;
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitRowsProjection(this, arg);
    }

    public static SQLQueryRowsSourceModel recognize(
        @NotNull STMTreeNode n,
        @NotNull List<SQLQueryRowsSourceModel> sourceModels,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        return recognize(n, sourceModels, recognizer, SQLQueryRowsProjectionModel::new);
    }

    @FunctionalInterface
    public interface ProjectionModelCtor {
        @NotNull
        SQLQueryRowsProjectionModel apply(
            @NotNull STMTreeNode syntaxNode,
            @NotNull SQLQueryLexicalScope selectListScope,
            @NotNull SQLQueryRowsSourceModel fromSource,
            @Nullable SQLQueryLexicalScope fromScope,
            @NotNull FiltersData<SQLQueryValueExpression> filterExprs,
            @NotNull FiltersData<SQLQueryLexicalScope> filterScopes,
            @NotNull SQLQuerySelectionResultModel result,
            @Nullable SQLQueryLexicalScope tailScope,
            @Nullable SQLQueryRowsProjectionDistinctModel distinctOn
        );
    }

    @NotNull
    public static SQLQueryRowsSourceModel recognize(
        @NotNull STMTreeNode syntaxNode,
        @NotNull List<SQLQueryRowsSourceModel> sourceModels,
        @NotNull  SQLQueryModelRecognizer recognizer,
        @NotNull ProjectionModelCtor ctor
    ) {
        STMTreeNode selectListNode = syntaxNode.findFirstChildOfName(STMKnownRuleNames.selectList);
        if (selectListNode == null) {
            log.debug("Invalid querySpecification: missing selectList");
            return SQLQueryExpressionMapper.makeEmptyRowsModel(syntaxNode);
        }

        List<STMTreeNode> selectSublists = selectListNode.findChildrenOfName(STMKnownRuleNames.selectSublist);
        SQLQuerySelectionResultModel resultModel = new SQLQuerySelectionResultModel(selectListNode, selectSublists.size());

        SQLQueryLexicalScope selectListScope;
        STMTreeNode selectKeywordNode;
        try (SQLQueryModelRecognizer.LexicalScopeHolder selectListScopeHolder = recognizer.openScope()) {
            selectListScope = selectListScopeHolder.lexicalScope;
            selectKeywordNode = syntaxNode.findFirstChildOfName(STMKnownRuleNames.SELECT_TERM);
            if (selectKeywordNode == null) {
                log.debug("SELECT keyword is missing in projection model");
                return SQLQueryExpressionMapper.makeEmptyRowsModel(syntaxNode);
            }

            for (STMTreeNode selectSublist : selectSublists) {
                STMTreeNode sublistNode = selectSublist.findFirstNonErrorChild();
                if (sublistNode != null) {
                    switch (sublistNode.getNodeKindId()) { // selectSublist: (Asterisk|derivedColumn)? anyUnexpected??;
                        case SQLStandardParser.RULE_derivedColumn -> {
                            // derivedColumn: valueExpression (asClause)?; asClause: (AS)? columnName;
                            STMTreeNode exprNode = sublistNode.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                            SQLQueryValueExpression expr = exprNode == null
                                ? null
                                : recognizer.collectValueExpression(exprNode, selectListScope);
                            if (expr instanceof SQLQueryValueTupleReferenceExpression tupleRef) {
                                if (tupleRef.getTupleRefEntry() != null) {
                                    recognizer.registerScopeItem(tupleRef.getTupleRefEntry());
                                }
                                resultModel.addTupleSpec(sublistNode, tupleRef);
                            } else {
                                STMTreeNode asClauseNode = sublistNode.findLastChildOfName(STMKnownRuleNames.asClause);
                                if (asClauseNode != null) {
                                    STMTreeNode columnNameNode = asClauseNode.findLastChildOfName(STMKnownRuleNames.columnName);
                                    SQLQuerySymbolEntry asColumnName = columnNameNode == null
                                        ? null
                                        : recognizer.collectIdentifier(columnNameNode, null);
                                    resultModel.addColumnSpec(sublistNode, expr, asColumnName);
                                } else {
                                    resultModel.addColumnSpec(sublistNode, expr);
                                }
                            }
                        }
                        case SQLStandardParser.RULE_anyUnexpected -> {
                            // TODO register these pieces in the lexical scope?
                            // error in query text, ignoring it
                        }
                        default -> {
                            if (STMKnownRuleNames.ASTERISK_TERM.equals(sublistNode.getNodeName())) {
                                SQLQueryTupleRefEntry tupleRefEntry = new SQLQueryTupleRefEntry(sublistNode);
                                recognizer.registerScopeItem(tupleRefEntry);
                                resultModel.addCompleteTupleSpec(sublistNode, tupleRefEntry);
                            }
                        }
                    }
                }
            }
        }

        STMTreeNode setQuantifierNode = syntaxNode.findFirstChildOfName(STMKnownRuleNames.setQuantifier);
        STMTreeNode distinctOnNode = setQuantifierNode == null ? null : setQuantifierNode.findFirstChildOfName(STMKnownRuleNames.distinctOnClause);
        SQLQueryRowsProjectionDistinctModel distinctOn = distinctOnNode == null
            ? null : SQLQueryRowsProjectionDistinctModel.recognize(distinctOnNode, recognizer);
        // keyword itself should not be included to the scope
        // antlr give us interval end as the pos of the last symbol of the keyword
        // so, move completion context to the place after the keyword and space
        int selectListScopeStart = (setQuantifierNode != null ? setQuantifierNode : selectKeywordNode).getRealInterval().b + 2;

        SQLQueryRowsSourceModel source = sourceModels.isEmpty()
            ? SQLQueryExpressionMapper.makeEmptyRowsModel(syntaxNode)
            : sourceModels.get(0);
        STMTreeNode tableExpr = syntaxNode.findFirstChildOfName(STMKnownRuleNames.tableExpression);
        STMTreeNode rowLimitNode = (tableExpr == null ? syntaxNode : tableExpr).findFirstChildOfName(STMKnownRuleNames.fetchClause);
        if (rowLimitNode == null && tableExpr != null) {
            rowLimitNode = tableExpr.findFirstChildOfName(STMKnownRuleNames.limitClause);
        }
        int scopeEnd = rowLimitNode == null ? Integer.MAX_VALUE : rowLimitNode.getRealInterval().a - 1;
        SQLQueryLexicalScope rowLimitScope = null;
        SQLQueryValueExpression rowLimitExpr = null;
        if (rowLimitNode != null) {
            try (SQLQueryModelRecognizer.LexicalScopeHolder holder = recognizer.openScope()) {
                rowLimitScope = holder.lexicalScope;
                List<SQLQueryValueExpression> operands = new ArrayList<>();
                for (STMTreeNode child : rowLimitNode.findNonErrorChildren()) {
                    STMTreeNode expression = switch (child.getNodeKindId()) {
                        case SQLStandardParser.RULE_valueExpression -> child;
                        case SQLStandardParser.RULE_fetchCount -> child.findFirstNonErrorChild();
                        default -> null;
                    };
                    if (expression != null) {
                        operands.add(recognizer.collectValueExpression(expression, rowLimitScope));
                    }
                }
                Interval region = rowLimitNode.getRealInterval();
                Interval keywords = findLeadingKeywordsInterval(rowLimitNode);
                rowLimitScope.setInterval(Interval.of(keywords == null ? region.a : keywords.b + 1, region.b));
                rowLimitExpr = new SQLQueryValueFlattenedExpression(rowLimitNode, operands);
            }
        }
        SQLQueryRowsProjectionModel projectionModel;
        if (tableExpr != null) {
            selectListScope.setInterval(Interval.of(selectListScopeStart, tableExpr.getRealInterval().a - 1));
            SQLQueryLexicalScope fromScope = new SQLQueryLexicalScope();
            STMTreeNode[] filterNodes = new STMTreeNode[]{
                tableExpr.findFirstChildOfName(STMKnownRuleNames.whereClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.groupByClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.havingClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.qualifyClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.orderByClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.windowClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.streamingWindowClause),
                tableExpr.findFirstChildOfName(STMKnownRuleNames.limitByClause)
            };
            // Dialects can place WINDOW on either side of QUALIFY.
            int[] clauseOrder = IntStream.range(0, filterNodes.length).filter(i -> filterNodes[i] != null).boxed()
                .sorted(Comparator.comparingInt(i -> filterNodes[i].getRealInterval().a)).mapToInt(Integer::intValue).toArray();
            SQLQueryValueExpression[] filterExprs = new SQLQueryValueExpression[filterNodes.length];
            SQLQueryLexicalScope[] scopes = new SQLQueryLexicalScope[filterNodes.length + 1];
            SQLQueryLexicalScope[] prevScopes = new SQLQueryLexicalScope[filterNodes.length + 1];
            STMTreeNode[] nextScopeNodes = new STMTreeNode[filterNodes.length + 1];
            {
                scopes[0] = fromScope;
                prevScopes[0] = selectListScope;
                int prevScopeIndex = 0;
                for (int position = 0; position < clauseOrder.length; position++) {
                    int i = clauseOrder[position];
                    STMTreeNode filterNode = filterNodes[i];
                    int scopeIndex = i + 1;
                    try (SQLQueryModelRecognizer.LexicalScopeHolder exprScope = recognizer.openScope()) {
                        filterExprs[i] = switch (filterNode.getNodeKindId()) {
                            case SQLStandardParser.RULE_groupByClause ->
                                SQLQueryGroupingModel.recognize(filterNode, exprScope.lexicalScope, recognizer);
                            case SQLStandardParser.RULE_windowClause ->
                                recognizer.collectWindowClause(filterNode, exprScope.lexicalScope);
                            case SQLStandardParser.RULE_streamingWindowClause, SQLStandardParser.RULE_limitByClause ->
                                new SQLQueryValueFlattenedExpression(filterNode, filterNode.findNonErrorChildren().stream()
                                    .filter(child -> !(child instanceof STMTreeTermNode))
                                    .map(child -> recognizer.collectValueExpression(child, exprScope.lexicalScope))
                                    .toList());
                            default -> recognizer.collectValueExpression(filterNode, exprScope.lexicalScope);
                        };
                        nextScopeNodes[prevScopeIndex] = filterNode;
                        scopes[scopeIndex] = exprScope.lexicalScope;
                        prevScopes[scopeIndex] = scopes[prevScopeIndex];
                        prevScopeIndex = scopeIndex;
                    }
                }
            }
            SQLQueryLexicalScope tailScope = null;
            for (int position = 0; position <= clauseOrder.length; position++) {
                int i = position == 0 ? 0 : clauseOrder[position - 1] + 1;
                SQLQueryLexicalScope scope = scopes[i];
                if (scope != null) {
                    tailScope = scope;

                    Interval leadingKeywordInterval = null;
                    STMTreeNode leadingNode;
                    if (i == 0) {
                        leadingNode = tableExpr.findFirstNonErrorChild();
                    } else {
                        leadingNode = filterNodes[i - 1];
                    }
                    if (leadingNode != null) {
                        leadingKeywordInterval = findLeadingKeywordsInterval(leadingNode);
                    }

                    int from;
                    if (leadingKeywordInterval != null) {
                        // interval end points to the last keyword character
                        // so we need to assume this last character and space after to find next position
                        from = leadingKeywordInterval.b + 2;
                    } else {
                        from = prevScopes[i].getInterval().b;
                    }
                    int to = nextScopeNodes[i] != null ? nextScopeNodes[i].getRealInterval().a : Integer.MAX_VALUE;
                    scope.setInterval(Interval.of(from, to));
                }
            }

            if (rowLimitNode != null && tailScope != null) {
                tailScope.setInterval(Interval.of(tailScope.getInterval().a, scopeEnd));
                tailScope = null;
            }

            projectionModel = ctor.apply(
                syntaxNode, selectListScope, source, fromScope,
                new FiltersData<>(filterExprs[0], filterExprs[1], filterExprs[2], filterExprs[3],
                    filterExprs[4], filterExprs[5], filterExprs[6], filterExprs[7], rowLimitExpr),
                new FiltersData<>(scopes[1], scopes[2], scopes[3], scopes[4], scopes[5], scopes[6], scopes[7], scopes[8], rowLimitScope),
                resultModel, tailScope, distinctOn
            );
        } else {
            int selectListEnd = rowLimitNode == null ? syntaxNode.getRealInterval().b : scopeEnd;
            selectListScope.setInterval(Interval.of(selectListScopeStart, selectListEnd));
            projectionModel = ctor.apply(
                syntaxNode, selectListScope, source, null,
                FiltersData.ofLimit(rowLimitExpr),
                FiltersData.ofLimit(rowLimitScope),
                resultModel, rowLimitNode == null ? selectListScope : null, distinctOn
            );
        }

        return projectionModel;
    }

    @Nullable
    private static Interval findLeadingKeywordsInterval(@NotNull STMTreeNode node) {
        Iterator<STMTreeNode> it = node.getChildren().iterator();
        if (it.hasNext() && it.next() instanceof STMTreeTermNode t1) {
            Interval i = t1.getRealInterval();
            int from = i.a;
            int to = i.b;
            while (it.hasNext() && it.next() instanceof STMTreeTermNode t) {
                to = t.getRealInterval().b;
            }
            return Interval.of(from, to);
        } else {
            return null;
        }
    }
}
