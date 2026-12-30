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
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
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
        private static final FiltersData<?> EMPTY = new FiltersData<>(null, null, null, null, null, null, null, null, null, null, null);

        @NotNull
        @SuppressWarnings("unchecked")
        public static <T> FiltersData<T> empty() {
            return (FiltersData<T>) EMPTY;
        }

        @NotNull
        public static <T> FiltersData<T> of(
            @Nullable T where, @Nullable T groupBy, @Nullable T having, @Nullable T orderBy, @Nullable T rowLimit
        ) {
            return new FiltersData<>(where, null, groupBy, having, null, orderBy, null, null, null, null, rowLimit);
        }

        @NotNull
        public static <T> FiltersData<T> ofLimit(@Nullable T rowLimit) {
            return rowLimit == null ? empty() : of(null, null, null, null, rowLimit);
        }

        @Nullable
        public final T whereClause;
        @Nullable
        private final T preferringClause;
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
        private final T prewhereClause;
        @Nullable
        private final T rowLimitClause;

        private FiltersData(
            @Nullable T where,
            @Nullable T preferring,
            @Nullable T groupBy,
            @Nullable T having,
            @Nullable T qualify,
            @Nullable T orderBy,
            @Nullable T window,
            @Nullable T streamingWindow,
            @Nullable T limitBy,
            @Nullable T prewhere,
            @Nullable T rowLimit
        ) {
            this.whereClause = where;
            this.preferringClause = preferring;
            this.groupByClause = groupBy;
            this.havingClause = having;
            this.qualifyClause = qualify;
            this.orderByClause = orderBy;
            this.windowClause = window;
            this.streamingWindowClause = streamingWindow;
            this.limitByClause = limitBy;
            this.prewhereClause = prewhere;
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
    @Nullable
    private final STMTreeNode resultTail;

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
            syntaxNode.getNodeKindId() == SQLStandardParser.RULE_pipeSelectStage
                ? Interval.of(syntaxNode.getParentNode().getRealInterval().a, syntaxNode.getRealInterval().b)
                : syntaxNode.getRealInterval(),
            syntaxNode,
            fromSource,
            result,
            filterExprs.whereClause,
            filterExprs.preferringClause,
            filterExprs.havingClause,
            filterExprs.groupByClause,
            filterExprs.qualifyClause,
            filterExprs.orderByClause,
            filterExprs.windowClause,
            filterExprs.streamingWindowClause,
            filterExprs.limitByClause,
            filterExprs.prewhereClause,
            distinctOn,
            filterExprs.rowLimitClause
        );
        this.result = result;
        this.selectListScope = selectListScope;
        this.fromSource = fromSource;
        this.filterExprs = filterExprs;
        this.filterScopes = filterScopes;
        this.distinctOn = distinctOn;
        this.resultTail = syntaxNode.findFirstChildOfName(STMKnownRuleNames.queryResultTail);

        registerNonBindingTailScopes(this, this.resultTail);
        this.registerLexicalScope(selectListScope);
        if (fromScope != null) {
            this.registerLexicalScope(fromScope);
        }
        Stream.of(
            filterScopes.whereClause,
            filterScopes.preferringClause,
            filterScopes.havingClause,
            filterScopes.groupByClause,
            filterScopes.qualifyClause,
            filterScopes.orderByClause,
            filterScopes.windowClause,
            filterScopes.streamingWindowClause,
            filterScopes.limitByClause,
            filterScopes.prewhereClause,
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
    public SQLQueryValueExpression getPrewhereClause() {
        return this.filterExprs.prewhereClause;
    }

    @Nullable
    public SQLQueryValueExpression getPreferringClause() {
        return this.filterExprs.preferringClause;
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
        return this.resultTail != null && this.resultTail.findFirstChildOfName(STMKnownRuleNames.emitChangesClause) != null;
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeContaining(int position) {
        return boundTailChild(super.findChildNodeContaining(position), this.resultTail, position);
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        SQLQueryNodeModel child = super.findChildNodeForLexicalContext(position);
        if (child == this.fromSource && this.getSyntaxNode().getNodeKindId() == SQLStandardParser.RULE_pipeSelectStage
            && position >= this.getSyntaxNode().getRealInterval().a) {
            return null;
        }
        return boundTailChild(child, this.resultTail, position);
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
        if (this.filterExprs.preferringClause != null) {
            this.filterExprs.preferringClause.resolveRowSources(resolvedContext, statistics);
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
        if (this.filterExprs.prewhereClause != null) {
            this.filterExprs.prewhereClause.resolveRowSources(resolvedContext, statistics);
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
        boolean pipeStage = this.getSyntaxNode().getNodeKindId() == SQLStandardParser.RULE_pipeSelectStage;
        SQLQueryRowsDataContext inputRows = this.fromSource.getRowsDataContext();
        SQLQueryRowsDataContext unresolvedResult = pipeStage ? inputRows : context.combine(inputRows);
        this.selectListScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(unresolvedResult));
        EnumSet<ProjectionAliasVisibilityScope> aliasVisibilities = this.getRowsSources().getDialect().getDialectFeatures().getProjectionAliasVisibilityScope();

        List<SQLQueryResultColumn> resultColumns = this.result.expandColumns(unresolvedResult, this, statistics);
        List<SQLQueryResultPseudoColumn> resultPseudoColumns = unresolvedResult.getPseudoColumnsList().stream()
            .filter(s -> s.propagationPolicy.projected).toList();
        SQLQueryRowsDataContext resolvedResult = this.getRowsSources().makeTuple(this, resultColumns, resultPseudoColumns);
        if (pipeStage) {
            this.setTailOrigin(new SQLQuerySymbolOrigin.RowsDataRef(resolvedResult));
            return resolvedResult;
        }
        if (this.filterExprs.rowLimitClause != null) {
            // Count and offset are evaluated without the rows or projection aliases of this SELECT.
            if (!this.filterExprs.rowLimitClause.tryResolveValueRelations(context, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.rowLimitClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context));
        }

        SQLQueryRowsDataContext filtersContext = unresolvedResult.combine(resolvedResult);
        SQLQueryRowsDataContext whereContext = aliasVisibilities.contains(ProjectionAliasVisibilityScope.WHERE)
            ? filtersContext : unresolvedResult;
        if (this.filterExprs.whereClause != null) {
            if (!this.filterExprs.whereClause.tryResolveContextAwareValueRelations(whereContext, unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.whereClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(whereContext));
        }
        if (this.filterExprs.preferringClause != null) {
            if (!this.filterExprs.preferringClause.tryResolveContextAwareValueRelations(whereContext, unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.preferringClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(whereContext));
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
        if (this.filterExprs.prewhereClause != null) {
            if (!this.filterExprs.prewhereClause.tryResolveValueRelations(unresolvedResult, statistics)) {
                return resolvedResult;
            }
            this.filterScopes.prewhereClause.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(unresolvedResult));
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

    @Nullable
    private static SQLQuerySelectionResultSublistSpec.StarModifiers collectStarModifiers(
        @NotNull STMTreeNode selectSublist,
        @NotNull SQLQueryLexicalScope scope,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        STMTreeNode modifiers = selectSublist.findFirstChildOfName(STMKnownRuleNames.selectStarModifiers);
        if (modifiers == null) {
            return null;
        }
        STMTreeNode exclusion = modifiers.findFirstChildOfName(STMKnownRuleNames.selectStarExclusion);
        List<SQLQuerySymbolEntry> excluded = exclusion == null ? List.of() : exclusion.findChildrenOfName(STMKnownRuleNames.identifier)
            .stream().map(n -> recognizer.collectIdentifier(n, null)).filter(Objects::nonNull).toList();
        List<SQLQueryComplexName> qualifiedExcluded = exclusion == null ? List.of()
            : exclusion.findChildrenOfName(STMKnownRuleNames.selectStarQualifiedExclusion)
                .stream().map(recognizer::collectQualifiedName).filter(Objects::nonNull).toList();

        List<SQLQuerySelectionResultSublistSpec.StarReplacement> replacements = new ArrayList<>();
        STMTreeNode replace = modifiers.findFirstChildOfName(STMKnownRuleNames.selectStarReplace);
        if (replace != null) {
            for (STMTreeNode replacement : replace.findChildrenOfName(STMKnownRuleNames.selectStarReplacement)) {
                STMTreeNode name = replacement.findFirstChildOfName(STMKnownRuleNames.identifier);
                STMTreeNode value = replacement.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                if (name != null && value != null) {
                    SQLQuerySymbolEntry target = recognizer.collectIdentifier(name, null);
                    SQLQueryValueExpression expression = recognizer.collectValueExpression(value, scope);
                    if (target != null && expression != null) {
                        replacements.add(new SQLQuerySelectionResultSublistSpec.StarReplacement(target, expression));
                    }
                }
            }
        }
        return new SQLQuerySelectionResultSublistSpec.StarModifiers(excluded, qualifiedExcluded, replacements);
    }

    @NotNull
    public static SQLQueryRowsSourceModel recognize(
        @NotNull STMTreeNode syntaxNode,
        @NotNull List<SQLQueryRowsSourceModel> sourceModels,
        @NotNull  SQLQueryModelRecognizer recognizer,
        @NotNull ProjectionModelCtor ctor
    ) {
        boolean pipeStage = syntaxNode.getNodeKindId() == SQLStandardParser.RULE_pipeSelectStage;
        STMTreeNode selectListNode = syntaxNode.findFirstChildOfName(pipeStage ? STMKnownRuleNames.pipeSelectList : STMKnownRuleNames.selectList);
        if (selectListNode == null) {
            log.debug("Invalid querySpecification: missing selectList");
            return SQLQueryExpressionMapper.makeEmptyRowsModel(syntaxNode);
        }

        List<STMTreeNode> selectSublists = selectListNode.findChildrenOfName(
            pipeStage ? STMKnownRuleNames.pipeSelectItem : STMKnownRuleNames.selectSublist
        );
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
                    switch (sublistNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_qualifiedSelectStar -> {
                            SQLQueryValueTupleReferenceExpression tupleRef = recognizer.collectQualifiedSelectStar(sublistNode);
                            if (tupleRef != null) {
                                if (tupleRef.getTupleRefEntry() != null) {
                                    recognizer.registerScopeItem(tupleRef.getTupleRefEntry());
                                }
                                resultModel.addTupleSpec(
                                    selectSublist, tupleRef, collectStarModifiers(selectSublist, selectListScope, recognizer)
                                );
                            }
                        }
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
                                     resultModel.addColumnSpec(sublistNode, expr, recognizer.collectProjectionAlias(asClauseNode));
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
                                var modifiers = collectStarModifiers(selectSublist, selectListScope, recognizer);
                                resultModel.addCompleteTupleSpec(modifiers == null ? sublistNode : selectSublist, tupleRefEntry, modifiers);
                            }
                        }
                    }
                }
            }
        }

        SQLQueryRowsSourceModel source = sourceModels.isEmpty()
            ? SQLQueryExpressionMapper.makeEmptyRowsModel(syntaxNode)
            : sourceModels.getFirst();
        if (pipeStage) {
            Interval keywords = findLeadingKeywordsInterval(syntaxNode);
            int listStart = selectListNode.getRealInterval().a;
            selectListScope.setInterval(Interval.of(keywords == null ? listStart : keywords.b + 1, syntaxNode.getRealInterval().b));
            return ctor.apply(
                syntaxNode, selectListScope, source, null, FiltersData.empty(), FiltersData.empty(), resultModel, null, null
            );
        }

        STMTreeNode setQuantifierNode = syntaxNode.findFirstChildOfName(STMKnownRuleNames.setQuantifier);
        STMTreeNode distinctOnNode = setQuantifierNode == null ? null : setQuantifierNode.findFirstChildOfName(STMKnownRuleNames.distinctOnClause);
        SQLQueryRowsProjectionDistinctModel distinctOn = distinctOnNode == null
            ? null : SQLQueryRowsProjectionDistinctModel.recognize(distinctOnNode, recognizer);
        // Header tokens do not belong to the SELECT-list completion scope.
        int headerEnd = selectKeywordNode.getRealInterval().b;
        for (String rule : List.of(
            STMKnownRuleNames.selectStraightJoinClause, STMKnownRuleNames.selectSkipClause, STMKnownRuleNames.selectFirstClause,
            STMKnownRuleNames.setQuantifier, STMKnownRuleNames.selectMySqlModifier, STMKnownRuleNames.topExpression, STMKnownRuleNames.selectValueShape
        )) {
            STMTreeNode headerPart = syntaxNode.findFirstChildOfName(rule);
            if (headerPart != null) {
                headerEnd = Math.max(headerEnd, headerPart.getRealInterval().b);
            }
        }
        int selectListStart = selectListNode.getRealInterval().a;
        int selectListScopeStart = selectListStart > headerEnd ? Math.min(headerEnd + 2, selectListStart) : headerEnd + 2;

        STMTreeNode tableExpr = syntaxNode.findFirstChildOfName(STMKnownRuleNames.tableExpression);
        STMTreeNode resultTail = findProjectionTail(syntaxNode);
        STMTreeNode modelNode = resultTail == null ? syntaxNode : resultTail.getParentNode();
        STMTreeNode rowLimitNode = findClause(resultTail, STMKnownRuleNames.queryRowLimiting);
        STMTreeNode optionNode = findClause(resultTail, STMKnownRuleNames.queryOptionClause);
        STMTreeNode formatNode = findClause(resultTail, STMKnownRuleNames.queryFormatClause);
        int scopeEnd = Stream.of(rowLimitNode, optionNode, formatNode)
            .filter(Objects::nonNull).mapToInt(node -> node.getRealInterval().a - 1).min().orElse(Integer.MAX_VALUE);
        ScopedClause rowLimit = rowLimitNode == null ? null : recognizeRowLimiting(rowLimitNode, recognizer);
        SQLQueryLexicalScope rowLimitScope = rowLimit == null ? null : rowLimit.scope();
        SQLQueryValueExpression rowLimitExpr = rowLimit == null ? null : rowLimit.expression();
        STMTreeNode orderBy = findClause(resultTail, STMKnownRuleNames.orderByClause);
        STMTreeNode limitBy = findClause(resultTail, STMKnownRuleNames.limitByClause);
        SQLQueryRowsProjectionModel projectionModel;
        if (tableExpr != null || orderBy != null || limitBy != null) {
            STMTreeNode firstClause = tableExpr == null ? resultTail : tableExpr;
            selectListScope.setInterval(Interval.of(selectListScopeStart, firstClause.getRealInterval().a - 1));
            STMTreeNode fromClause = findClause(tableExpr, STMKnownRuleNames.fromClause);
            SQLQueryLexicalScope fromScope = fromClause == null ? null : new SQLQueryLexicalScope();
            STMTreeNode[] filterNodes = new STMTreeNode[]{
                findClause(tableExpr, STMKnownRuleNames.whereClause),
                findClause(tableExpr, STMKnownRuleNames.selectPreferringClause),
                findClause(tableExpr, STMKnownRuleNames.groupByClause),
                findClause(tableExpr, STMKnownRuleNames.havingClause),
                findClause(tableExpr, STMKnownRuleNames.qualifyClause),
                orderBy,
                findClause(tableExpr, STMKnownRuleNames.windowClause),
                findClause(tableExpr, STMKnownRuleNames.streamingWindowClause),
                limitBy,
                findClause(tableExpr, STMKnownRuleNames.clickHousePrewhereClause)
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
                            case SQLStandardParser.RULE_selectPreferringClause ->
                                recognizer.collectPreferringClause(filterNode, exprScope.lexicalScope);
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
                        prevScopes[scopeIndex] = scopes[prevScopeIndex] == null ? selectListScope : scopes[prevScopeIndex];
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
                        leadingNode = fromClause;
                    } else {
                        leadingNode = filterNodes[i - 1];
                        if (leadingNode.getNodeKindId() == SQLStandardParser.RULE_selectPreferringClause) {
                            leadingNode = findClause(leadingNode, STMKnownRuleNames.preferringClause);
                        }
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
                    int clauseStart = leadingNode == null ? from - 1 : leadingNode.getRealInterval().a;
                    scope.setInterval(Interval.of(from, Math.min(to, tailScopeEndAfter(resultTail, clauseStart))));
                }
            }

            if (tailScope != null) {
                Interval region = tailScope.getInterval();
                int tailEnd = Math.min(region.b, scopeEnd);
                if (tailEnd != Integer.MAX_VALUE) {
                    tailScope.setInterval(Interval.of(region.a, tailEnd));
                    tailScope = null;
                }
            }

            projectionModel = ctor.apply(
                modelNode, selectListScope, source, fromScope,
                new FiltersData<>(filterExprs[0], filterExprs[1], filterExprs[2], filterExprs[3],
                    filterExprs[4], filterExprs[5], filterExprs[6], filterExprs[7], filterExprs[8], filterExprs[9], rowLimitExpr),
                new FiltersData<>(scopes[1], scopes[2], scopes[3], scopes[4], scopes[5], scopes[6], scopes[7],
                    scopes[8], scopes[9], scopes[10], rowLimitScope),
                resultModel, tailScope, distinctOn
            );
        } else {
            int tailEnd = Math.min(scopeEnd, tailScopeEndAfter(resultTail, selectListStart));
            int selectListEnd = tailEnd == Integer.MAX_VALUE ? syntaxNode.getRealInterval().b : tailEnd;
            selectListScope.setInterval(Interval.of(selectListScopeStart, selectListEnd));
            projectionModel = ctor.apply(
                modelNode, selectListScope, source, null,
                FiltersData.ofLimit(rowLimitExpr),
                FiltersData.ofLimit(rowLimitScope),
                resultModel, tailEnd == Integer.MAX_VALUE ? selectListScope : null, distinctOn
            );
        }

        return projectionModel;
    }

    @Nullable
    private static STMTreeNode findClause(@Nullable STMTreeNode owner, @NotNull String name) {
        return owner == null ? null : owner.findFirstChildOfName(name);
    }

    @Nullable
    private static STMTreeNode findProjectionTail(@NotNull STMTreeNode projection) {
        if (projection.getNodeKindId() == SQLStandardParser.RULE_selectStatementSingleRow) {
            return projection.findFirstChildOfName(STMKnownRuleNames.queryResultTail);
        }
        // Only a bare, single SELECT can reuse its query result's tail. Stop at set operators and parentheses.
        STMTreeNode child = projection;
        for (STMTreeNode parent = child.getParentNode(); parent != null; parent = child.getParentNode()) {
            switch (parent.getNodeKindId()) {
                case SQLStandardParser.RULE_simpleTable, SQLStandardParser.RULE_nonJoinQueryPrimary,
                    SQLStandardParser.RULE_queryPrimary, SQLStandardParser.RULE_nonJoinQueryTerm -> {
                    if (parent.getChildCount() != 1) {
                        return null;
                    }
                    child = parent;
                }
                case SQLStandardParser.RULE_queryExpression -> {
                    var children = parent.findNonErrorChildren();
                    return children.size() == 2 && children.getFirst() == child
                        && children.getLast().getNodeKindId() == SQLStandardParser.RULE_queryResultTail ? children.getLast() : null;
                }
                default -> {
                    return null;
                }
            }
        }
        return null;
    }

    private static boolean isNonBindingTailClause(@NotNull STMTreeNode clause) {
        return switch (clause.getNodeKindId()) {
            case SQLStandardParser.RULE_queryLockClause, SQLStandardParser.RULE_queryIsolationClause,
                SQLStandardParser.RULE_queryOptimizeClause, SQLStandardParser.RULE_clickHouseSettingsClause -> true;
            default -> false;
        };
    }

    static void registerNonBindingTailScopes(@NotNull SQLQueryNodeModel model, @Nullable STMTreeNode tail) {
        if (tail != null) {
            for (STMTreeNode clause : tail.getChildren()) {
                if (isNonBindingTailClause(clause)) {
                    // Even inside a subquery, these clauses do not inherit an enclosing query's scope.
                    SQLQueryLexicalScope scope = new SQLQueryLexicalScope();
                    scope.setInterval(clause.getRealInterval());
                    model.registerLexicalScope(scope);
                }
            }
        }
    }

    static int tailScopeEndAfter(@Nullable STMTreeNode tail, int position) {
        if (tail != null) {
            for (STMTreeNode clause : tail.getChildren()) {
                int start = clause.getRealInterval().a;
                if (start > position && isNonBindingTailClause(clause)) {
                    return start - 1;
                }
            }
        }
        return Integer.MAX_VALUE;
    }

    @Nullable
    static SQLQueryNodeModel boundTailChild(@Nullable SQLQueryNodeModel child, @Nullable STMTreeNode tail, int position) {
        // FROM and JOIN models can own completion scopes extending beyond their parsed intervals.
        return child != null && position <= tailScopeEndAfter(tail, child.getInterval().b) ? child : null;
    }

    record ScopedClause(@NotNull SQLQueryLexicalScope scope, @NotNull SQLQueryValueExpression expression) {
    }

    @NotNull
    static ScopedClause recognizeRowLimiting(@NotNull STMTreeNode rowLimiting, @NotNull SQLQueryModelRecognizer recognizer) {
        try (SQLQueryModelRecognizer.LexicalScopeHolder holder = recognizer.openScope()) {
            List<STMTreeNode> clauses = rowLimiting.getNodeKindId() == SQLStandardParser.RULE_pipeLimitClause
                ? List.of(rowLimiting) : rowLimiting.findNonErrorChildren();
            List<SQLQueryValueExpression> operands = new ArrayList<>();
            for (STMTreeNode clause : clauses) {
                for (STMTreeNode child : clause.findNonErrorChildren()) {
                    STMTreeNode expression = switch (child.getNodeKindId()) {
                        case SQLStandardParser.RULE_valueExpression -> child;
                        case SQLStandardParser.RULE_fetchCount -> child.findFirstNonErrorChild();
                        default -> null;
                    };
                    if (expression != null) {
                        operands.add(recognizer.collectValueExpression(expression, holder.lexicalScope));
                    }
                }
            }
            Interval region = rowLimiting.getRealInterval();
            STMTreeNode firstClause = rowLimiting.findFirstNonErrorChild();
            Interval keywords = firstClause == null ? null : findLeadingKeywordsInterval(firstClause);
            holder.lexicalScope.setInterval(Interval.of(keywords == null ? region.a : keywords.b + 1, region.b));
            STMTreeNode syntax = clauses.size() == 1 ? clauses.getFirst() : rowLimiting;
            return new ScopedClause(holder.lexicalScope, new SQLQueryValueFlattenedExpression(syntax, operands));
        }
    }

    @Nullable
    static Interval findLeadingKeywordsInterval(@NotNull STMTreeNode node) {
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
