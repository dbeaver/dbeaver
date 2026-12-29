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
package org.jkiss.dbeaver.model.sql.semantics.model.dml;

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSetOperationModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes DELETE statement
 */
public class SQLQueryDeleteModel extends SQLQueryModelContent implements SQLQueryDmlResultModel.Provider {

    @Nullable
    private final SQLQueryValueExpression whereClause;
    @Nullable
    private final SQLQueryValueExpression preferringClause;
    @Nullable
    private final SQLQueryValueExpression orderBy;
    @Nullable
    private final SQLQueryDmlExpressions rowLimit;
    @Nullable
    private final SQLQueryDmlExpressions portion;
    @Nullable
    private final SQLQueryRowsSourceModel rowsSource;
    @Nullable
    private final SQLQueryRowsSourceModel usingRows;
    @Nullable
    private final SQLQueryRowsSourceModel fromRows;
    private final boolean implicitJoinedTarget;
    @NotNull
    private final List<SQLQueryComplexName> namedTargets;
    @NotNull
    private List<SQLQueryRowsSourceModel> resolvedTargets = List.of();
    private boolean standaloneTarget;
    @Nullable
    private final SQLQueryLexicalScope usingScope;
    @Nullable
    private final SQLQueryLexicalScope sourceScope;
    @Nullable
    private final SQLQueryLexicalScope conditionsScope;
    @Nullable
    private final SQLQueryLexicalScope tailScope;
    @Nullable
    private final Interval optionRegion;
    @NotNull
    private final List<SQLQueryDmlResultModel> resultClauses;

    private SQLQueryDeleteModel(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryRowsSourceModel rowsSource,
        @Nullable SQLQueryRowsSourceModel usingRows,
        @Nullable SQLQueryRowsSourceModel fromRows,
        boolean implicitJoinedTarget,
        @NotNull List<SQLQueryComplexName> namedTargets,
        @Nullable SQLQueryLexicalScope usingScope,
        @Nullable SQLQueryValueExpression whereClause,
        @Nullable SQLQueryValueExpression preferringClause,
        @Nullable SQLQueryValueExpression orderBy,
        @Nullable SQLQueryDmlExpressions rowLimit,
        @Nullable SQLQueryDmlExpressions portion,
        @Nullable SQLQueryLexicalScope sourceScope,
        @Nullable SQLQueryLexicalScope conditionsScope,
        @Nullable SQLQueryLexicalScope tailScope,
        @Nullable Interval optionRegion,
        @NotNull List<SQLQueryDmlResultModel> resultClauses
    ) {
        super(syntaxNode.getRealInterval(), syntaxNode, rowsSource, usingRows, fromRows, whereClause, preferringClause, orderBy);
        this.whereClause = whereClause;
        this.preferringClause = preferringClause;
        this.orderBy = orderBy;
        this.rowLimit = rowLimit;
        this.portion = portion;
        this.rowsSource = rowsSource;
        this.usingRows = usingRows;
        this.fromRows = fromRows;
        this.implicitJoinedTarget = implicitJoinedTarget;
        this.namedTargets = namedTargets;
        this.usingScope = usingScope;
        if (usingScope != null) {
            this.registerLexicalScope(usingScope);
        }
        this.sourceScope = sourceScope;
        this.conditionsScope = conditionsScope;
        if (conditionsScope != null) {
            this.registerLexicalScope(conditionsScope);
        }
        this.tailScope = tailScope;
        this.optionRegion = optionRegion;
        this.resultClauses = resultClauses;
        resultClauses.forEach(this::registerSubnode);
        this.registerExpressions(rowLimit);
        this.registerExpressions(portion);
    }

    private void registerExpressions(@Nullable SQLQueryDmlExpressions expressions) {
        if (expressions != null) {
            this.registerLexicalScope(expressions.scope());
            expressions.values().forEach(this::registerSubnode);
        }
    }

    @NotNull
    public static SQLQueryModelContent recognize(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode node) {
        STMTreeNode targetNode = node.findFirstChildOfName(STMKnownRuleNames.deleteTarget);
        STMTreeNode tableNameNode = targetNode == null ? null : targetNode.findFirstChildOfName(STMKnownRuleNames.tableName);
        STMTreeNode aliasNode = targetNode == null ? null : targetNode.findFirstChildOfName(STMKnownRuleNames.correlationName);
        STMTreeNode usingNode = node.findFirstChildOfName(STMKnownRuleNames.deleteUsingClause);
        STMTreeNode joined = node.findFirstChildOfName(STMKnownRuleNames.joinedTable);
        STMTreeNode fromNode = node.findFirstChildOfName(STMKnownRuleNames.fromClause);
        STMTreeNode named = node.findFirstChildOfName(STMKnownRuleNames.deleteNamedTargets);
        STMTreeNode whereClauseNode = node.findFirstChildOfName(STMKnownRuleNames.whereClause);
        STMTreeNode preferringNode = node.findFirstChildOfName(STMKnownRuleNames.preferringClause);
        STMTreeNode orderNode = node.findFirstChildOfName(STMKnownRuleNames.orderByClause);
        STMTreeNode limitNode = node.findFirstChildOfName(STMKnownRuleNames.limitClause);
        STMTreeNode portionNode = node.findFirstChildOfName(STMKnownRuleNames.forPortionClause);
        STMTreeNode option = node.findFirstChildOfName(STMKnownRuleNames.queryOptionClause);
        STMTreeNode returning = node.findFirstChildOfName(STMKnownRuleNames.dmlReturningClause);
        STMTreeNode followingLimit = option == null ? returning : option;
        STMTreeNode nextTail = limitNode == null ? followingLimit : limitNode;

        SQLQueryRowsSourceModel rowsSource;
        SQLQueryLexicalScope sourceScope;
        List<SQLQueryComplexName> namedTargets;
        try (SQLQueryModelRecognizer.LexicalScopeHolder holder = recognizer.openScope()) {
            sourceScope = holder.lexicalScope;
            rowsSource = tableNameNode == null ? null : recognizer.collectTableReference(tableNameNode, false);
            namedTargets = named == null ? List.of() : named.findChildrenOfName(STMKnownRuleNames.deleteNamedTarget).stream()
                .map(target -> target.findFirstChildOfName(STMKnownRuleNames.qualifiedName)).filter(Objects::nonNull)
                .map(recognizer::collectQualifiedName).filter(Objects::nonNull).toList();

            STMTreeNode fromKeyword = node.findFirstChildOfName(STMKnownRuleNames.FROM_TERM);
            STMTreeNode target = named == null ? targetNode : named;
            int from = target != null ? target.getRealInterval().a
                : fromKeyword == null ? node.getRealInterval().b + 1 : fromKeyword.getRealInterval().b + 1;
            STMTreeNode following = firstPresent(joined, fromNode, portionNode, usingNode, whereClauseNode, preferringNode, orderNode, nextTail);
            int to = target != null ? target.getRealInterval().b
                : following == null ? Integer.MAX_VALUE : following.getRealInterval().a - 1;
            sourceScope.setInterval(Interval.of(from, to));
        }

        SQLQuerySymbolEntry alias = aliasNode == null ? null : recognizer.collectIdentifier(aliasNode, null);

        if (alias != null && rowsSource != null) {
            rowsSource = new SQLQueryRowsCorrelatedSourceModel(targetNode, rowsSource, alias, List.of());
        }

        SQLQueryRowsSourceModel usingRows = usingNode == null ? null : recognizer.collectQueryExpression(usingNode);
        STMTreeNode relation = joined == null ? fromNode : joined;
        SQLQueryRowsSourceModel fromRows = relation == null ? null : recognizer.collectQueryExpression(relation);
        SQLQueryLexicalScope usingScope = null;
        if (usingNode != null) {
            STMTreeNode keyword = usingNode.findFirstNonErrorChild();
            if (keyword != null) {
                usingScope = new SQLQueryLexicalScope();
                STMTreeNode next = firstPresent(whereClauseNode, preferringNode, orderNode, nextTail);
                usingScope.setInterval(Interval.of(keyword.getRealInterval().b + 1,
                    next == null ? Integer.MAX_VALUE : next.getRealInterval().a - 1));
            }
        }
        SQLQueryLexicalScope tailScope;
        SQLQueryLexicalScope conditionsScope;
        SQLQueryValueExpression whereClauseExpr;
        SQLQueryValueExpression preferringExpr;
        SQLQueryValueExpression orderBy;
        SQLQueryDmlExpressions rowLimit = SQLQueryDmlExpressions.recognizeLimit(recognizer, limitNode, followingLimit);
        SQLQueryDmlExpressions portion = SQLQueryDmlExpressions.recognizePortionBounds(recognizer, portionNode);
        STMTreeNode firstCondition = firstPresent(whereClauseNode, preferringNode, orderNode);
        if (firstCondition != null) {
            try (SQLQueryModelRecognizer.LexicalScopeHolder holder = recognizer.openScope()) {
                conditionsScope = holder.lexicalScope;
                whereClauseExpr = whereClauseNode == null ? null : recognizer.collectValueExpression(whereClauseNode, conditionsScope);
                preferringExpr = preferringNode == null ? null : recognizer.collectPreferringClause(preferringNode, conditionsScope);
                orderBy = orderNode == null ? null : recognizer.collectValueExpression(orderNode, conditionsScope);
            }
            STMTreeNode conditionKeyword = firstCondition.findFirstNonErrorChild();
            int from = conditionKeyword == null ? firstCondition.getRealInterval().a : conditionKeyword.getRealInterval().b + 1;
            int to = nextTail == null ? Integer.MAX_VALUE : nextTail.getRealInterval().a - 1;
            conditionsScope.setInterval(Interval.of(from, to));
            tailScope = nextTail == null ? conditionsScope : null;
        } else {
            whereClauseExpr = null;
            preferringExpr = null;
            orderBy = null;
            conditionsScope = null;
            tailScope = nextTail != null || relation != null || portionNode != null ? null : usingScope == null ? sourceScope : usingScope;
        }

        if (rowLimit != null && followingLimit == null) {
            tailScope = rowLimit.scope();
        }
        Interval optionRegion = option == null ? null : Interval.of(option.getRealInterval().a,
            returning == null ? Integer.MAX_VALUE : returning.getRealInterval().a - 1);
        return new SQLQueryDeleteModel(node, rowsSource, usingRows, fromRows, joined != null, namedTargets, usingScope, whereClauseExpr,
            preferringExpr, orderBy, rowLimit, portion, sourceScope, conditionsScope, tailScope, optionRegion,
            SQLQueryDmlResultModel.recognizeClauses(recognizer, node, SQLQueryDmlResultModel.Operation.DELETE));
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeContaining(int position) {
        return isInOptionRegion(position) ? null : super.findChildNodeContaining(position);
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        return isInOptionRegion(position) ? null : super.findChildNodeForLexicalContext(position);
    }

    private boolean isInOptionRegion(int position) {
        return this.optionRegion != null && this.optionRegion.a <= position && position <= this.optionRegion.b;
    }

    @Nullable
    private static STMTreeNode firstPresent(@Nullable STMTreeNode... nodes) {
        for (STMTreeNode node : nodes) {
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    @Nullable
    public SQLQueryValueExpression getCondition() {
        return this.whereClause;
    }

    @Nullable
    public SQLQueryValueExpression getPreferringClause() {
        return this.preferringClause;
    }
    
    @Nullable
    public SQLQueryRowsSourceModel getRowsSource() {
        return this.resolvedTargets.isEmpty() ? this.rowsSource : this.resolvedTargets.getFirst();
    }

    @NotNull
    public List<SQLQueryRowsSourceModel> getResolvedTargets() {
        return this.resolvedTargets;
    }

    @Nullable
    public SQLQueryRowsSourceModel getUsingRows() {
        return this.usingRows;
    }

    @NotNull
    @Override
    public List<SQLQueryDmlResultModel> getResultClauses() {
        return this.resultClauses;
    }

    @Override
    public void resolveObjectAndRowsReferences(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryRowsSourceContext fromContext = this.fromRows == null ? null : this.fromRows.resolveRowSources(context, statistics);
        SQLQueryRowsSourceContext usingContext = this.usingRows == null ? null : this.usingRows.resolveRowSources(context, statistics);
        SQLQueryRowsSourceContext references = fromContext == null ? usingContext
            : usingContext == null ? fromContext : fromContext.combine(usingContext);
        List<SQLQueryRowsSourceModel> targets = new ArrayList<>();
        SQLQueryRowsSourceContext targetContext = null;
        if (this.implicitJoinedTarget && this.fromRows != null) {
            SQLQueryRowsSourceModel leftmost = this.fromRows;
            while (leftmost instanceof SQLQueryRowsSetOperationModel join) {
                leftmost = join.getLeft();
            }
            targets.add(leftmost);
        } else if (references != null && !this.namedTargets.isEmpty()) {
            for (SQLQueryComplexName name : this.namedTargets) {
                SQLQueryRowsSourceModel target = resolveNamedTarget(name, references);
                if (target != null) {
                    targets.add(target);
                } else if (!references.hasUnresolvedSource()) {
                    statistics.appendError(name.syntaxNode, "DELETE target is not a FROM or USING item");
                }
            }
        } else if (this.rowsSource != null) {
            SQLQueryRowsSourceModel target = null;
            if (references != null && this.rowsSource instanceof SQLQueryRowsTableDataModel table && table.getName() != null) {
                // In MySQL's DELETE FROM alias USING ... spelling the name may denote a USING item.
                target = resolveNamedTarget(table.getName(), references);
            }
            if (target == null) {
                target = this.rowsSource;
                targetContext = target.resolveRowSources(context, statistics);
            }
            targets.add(target);
        }
        this.resolvedTargets = List.copyOf(targets);
        this.standaloneTarget = targetContext != null;

        if (this.sourceScope != null) {
            this.sourceScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsSourceRef(
                this.standaloneTarget ? targetContext : references == null ? context : references));
        }

        SQLQueryRowsSourceContext conditionContext = targetContext == null ? references == null ? context : references
            : references == null ? targetContext : targetContext.combine(references);
        if (this.usingScope != null) {
            this.usingScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsSourceRef(context));
        }
        if (this.whereClause != null) {
            this.whereClause.resolveRowSources(conditionContext, statistics);
        }
        if (this.preferringClause != null) {
            this.preferringClause.resolveRowSources(conditionContext, statistics);
        }
        if (this.orderBy != null) {
            this.orderBy.resolveRowSources(conditionContext, statistics);
        }
        if (this.rowLimit != null) {
            this.rowLimit.resolveRows(context, statistics);
        }
        if (this.portion != null) {
            this.portion.resolveRows(context, statistics);
        }
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            result.resolveInput(context, conditionContext, this.getRowsSource(), statistics);
        }
    }

    @Nullable
    private static SQLQueryRowsSourceModel resolveNamedTarget(
        @NotNull SQLQueryComplexName name, @NotNull SQLQueryRowsSourceContext references
    ) {
        var target = references.findReferencedSourceExact(name);
        if (target == null) {
            return null;
        }
        SQLQuerySemanticUtils.setNamePartsDefinition(name, target, new SQLQuerySymbolOrigin.RowsSourceRef(references));
        return target.source;
    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryRowsDataContext rowsContext;
        if (this.fromRows != null && !this.fromRows.tryResolveValueRelations(context, statistics)) {
            return false;
        }
        if (this.standaloneTarget && this.rowsSource != null) {
            if (!this.rowsSource.tryResolveValueRelations(context, statistics)) {
                return false;
            }
            rowsContext = this.rowsSource.getRowsDataContext();
        } else {
            rowsContext = context;
        }
        if (this.fromRows != null) {
            SQLQueryRowsDataContext from = this.fromRows.getRowsDataContext();
            rowsContext = rowsContext == context ? from : rowsContext.combine(from);
        }

        if (this.usingRows != null) {
            if (!this.usingRows.tryResolveValueRelations(context, statistics)) {
                return false;
            }
            SQLQueryRowsDataContext using = this.usingRows.getRowsDataContext();
            rowsContext = rowsContext == context ? using : rowsContext.combine(using);
        }
        if (this.whereClause != null && !this.whereClause.tryResolveValueRelations(rowsContext, statistics)
            || this.preferringClause != null && !this.preferringClause.tryResolveValueRelations(rowsContext, statistics)
            || this.orderBy != null && !this.orderBy.tryResolveValueRelations(rowsContext, statistics)
            || this.rowLimit != null && !this.rowLimit.tryResolveValues(context, statistics)
            || this.portion != null && !this.portion.tryResolveValues(context, statistics)) {
            return false;
        }

        if (this.conditionsScope != null) {
            this.conditionsScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(rowsContext));
        }

        if (this.tailScope != null) {
            this.setTailOrigin(this.tailScope.getSymbolsOrigin());
        }
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            if (!result.tryResolveValueRelations(rowsContext, statistics)) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitTableStatementDelete(this, arg);
    }
}
