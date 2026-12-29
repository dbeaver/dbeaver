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
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCrossJoinModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSetOperationModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.*;
import java.util.stream.Stream;

/**
 * Describes UPDATE statement
 */
public class SQLQueryUpdateModel extends SQLQueryModelContent implements SQLQueryDmlResultModel.Provider {
    @Nullable
    private final SQLQueryRowsSourceModel targetRows;
    @Nullable
    private final SQLQueryComplexName fromAliasTargetName;
    @Nullable
    private SQLQueryRowsSourceModel fromAliasTarget;
    @Nullable
    private final List<SQLQueryUpdateSetClauseModel> setClauseList;
    @Nullable
    private final SQLQueryRowsSourceModel sourceRows;
    private final int preSetFromScopeEnd;
    @Nullable
    private final SQLQueryValueExpression whereClause;
    @Nullable
    private final SQLQueryValueExpression preferringClause;
    @Nullable
    private final SQLQueryValueExpression orderByClause;
    @Nullable
    private final SQLQueryDmlExpressions portion;
    @Nullable
    private final SQLQueryDmlExpressions rowLimit;
    @NotNull
    private final List<SQLQueryLexicalScope> targetGapScopes;
    @Nullable
    private final SQLQueryLexicalScope conditionsScope;
    @Nullable
    private final SQLQueryLexicalScope tailScope;
    @Nullable
    private final Interval optionRegion;
    @NotNull
    private final List<SQLQueryDmlResultModel> resultClauses;

    private SQLQueryUpdateModel(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryRowsSourceModel targetRows,
        @Nullable SQLQueryComplexName fromAliasTargetName,
        @Nullable List<SQLQueryUpdateSetClauseModel> setClauseList,
        @Nullable SQLQueryRowsSourceModel sourceRows,
        int preSetFromScopeEnd,
        @Nullable SQLQueryValueExpression whereClause,
        @Nullable SQLQueryValueExpression preferringClause,
        @Nullable SQLQueryValueExpression orderByClause,
        @Nullable SQLQueryDmlExpressions portion,
        @Nullable SQLQueryDmlExpressions rowLimit,
        @NotNull List<SQLQueryLexicalScope> targetGapScopes,
        @Nullable SQLQueryLexicalScope conditionsScope,
        @Nullable SQLQueryLexicalScope tailScope,
        @Nullable Interval optionRegion,
        @NotNull List<SQLQueryDmlResultModel> resultClauses
    ) {
        super(syntaxNode.getRealInterval(), syntaxNode, targetRows, sourceRows, whereClause, preferringClause, orderByClause);
        this.targetRows = targetRows;
        this.fromAliasTargetName = fromAliasTargetName;
        this.setClauseList = setClauseList;
        this.sourceRows = sourceRows;
        this.preSetFromScopeEnd = preSetFromScopeEnd;
        this.whereClause = whereClause;
        this.preferringClause = preferringClause;
        this.orderByClause = orderByClause;
        this.portion = portion;
        this.rowLimit = rowLimit;
        this.targetGapScopes = targetGapScopes;
        this.conditionsScope = conditionsScope;
        this.tailScope = tailScope;
        this.optionRegion = optionRegion;
        this.resultClauses = resultClauses;
        resultClauses.forEach(this::registerSubnode);
        this.registerExpressions(portion);
        this.registerExpressions(rowLimit);

        if (setClauseList != null) {
            for (SQLQueryUpdateSetClauseModel clause : setClauseList) {
                this.registerSubnode(clause);
            }
        }
        // Parsed `SET a.BAT=1`/`SET @value=1` targets own their symbols; only missing targets use UPDATE gaps.
        for (SQLQueryLexicalScope scope : targetGapScopes) {
            this.registerLexicalScope(scope);
        }
        if (conditionsScope != null) {
            this.registerLexicalScope(conditionsScope);
        }
    }

    private void registerExpressions(@Nullable SQLQueryDmlExpressions expressions) {
        if (expressions != null) {
            this.registerLexicalScope(expressions.scope());
            expressions.values().forEach(this::registerSubnode);
        }
    }

    @NotNull
    public static SQLQueryModelContent recognize(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode node) {
        STMTreeNode targetTableNode = node.findFirstChildOfName(STMKnownRuleNames.tableReference);
        SQLQueryRowsSourceModel targetSet = targetTableNode == null ? null : recognizer.collectQueryExpression(targetTableNode);
        for (STMTreeNode item : node.findChildrenOfName(STMKnownRuleNames.updateTargetTerm)) {
            STMTreeNode reference = item.findFirstChildOfName(STMKnownRuleNames.tableReference);
            if (reference != null) {
                SQLQueryRowsSourceModel next = recognizer.collectQueryExpression(reference);
                targetSet = targetSet == null ? next : new SQLQueryRowsCrossJoinModel(
                    Interval.of(targetSet.getInterval().a, item.getRealInterval().b), item, targetSet, next, null, false);
            }
        }

        SQLQueryLexicalScope tailScope;
        STMTreeNode setTermNode = node.findFirstChildOfName(STMKnownRuleNames.SET_TERM);
        STMTreeNode fromBeforeSet = node.findFirstChildOfName(STMKnownRuleNames.updateFromBeforeSet);
        STMTreeNode fromAfterSet = node.findFirstChildOfName(STMKnownRuleNames.fromClause);
        STMTreeNode whereClauseNode = node.findFirstChildOfName(STMKnownRuleNames.whereClause);
        STMTreeNode preferringNode = node.findFirstChildOfName(STMKnownRuleNames.preferringClause);
        STMTreeNode orderByClauseNode = node.findFirstChildOfName(STMKnownRuleNames.orderByClause);
        STMTreeNode limitClauseNode = node.findFirstChildOfName(STMKnownRuleNames.limitClause);
        STMTreeNode output = node.findFirstChildOfName(STMKnownRuleNames.dmlOutputClause);
        STMTreeNode option = node.findFirstChildOfName(STMKnownRuleNames.queryOptionClause);
        STMTreeNode returning = node.findFirstChildOfName(STMKnownRuleNames.dmlReturningClause);
        STMTreeNode followingLimit = option == null ? returning : option;
        SQLQueryDmlExpressions portion = SQLQueryDmlExpressions.recognizePortionBounds(
            recognizer, node.findFirstChildOfName(STMKnownRuleNames.forPortionClause));
        SQLQueryDmlExpressions rowLimit = SQLQueryDmlExpressions.recognizeLimit(recognizer, limitClauseNode, followingLimit);
        // Inclusive caret offsets: `SET x=1| WHERE` is still in SET; `SET x=1 |WHERE` starts the keyword.
        // No following clause means the last editor scope remains open past the parsed text.
        int endOfAssignments = Stream.of(fromAfterSet, whereClauseNode, preferringNode, orderByClauseNode, limitClauseNode, output, followingLimit)
            .filter(Objects::nonNull).mapToInt(n -> n.getRealInterval().a - 1).min().orElse(Integer.MAX_VALUE);
        // Missing SET targets end on the caret before the next clause, not on its keyword.
        int endOfTargetGap = endOfAssignments;

        List<SQLQueryUpdateSetClauseModel> setClauseList = new ArrayList<>();
        List<SQLQueryLexicalScope> targetGapScopes = new ArrayList<>();
        STMTreeNode setClauseListNode = node.findFirstChildOfName(STMKnownRuleNames.setClauseList);
        String commaTerm = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.Comma);
        List<STMTreeNode> children = setClauseListNode == null ? Collections.emptyList() : setClauseListNode.getChildren();
        List<STMTreeNode> clauses = setClauseListNode == null
            ? Collections.emptyList() : setClauseListNode.findChildrenOfName(STMKnownRuleNames.setClause);
        if (setTermNode != null && (clauses.isEmpty() || !hasSetTarget(clauses.getFirst()))) {
            // `SET|` with no parsed target starts here and ends at the next assignment comma or statement clause.
            STMTreeNode nextComma = findNextComma(children, 0, commaTerm);
            addTargetGap(targetGapScopes, setTermNode.getRealInterval().b + 1,
                nextComma == null ? endOfTargetGap : Math.min(endOfTargetGap, nextComma.getRealInterval().a),
                clauses.isEmpty() ? null : clauses.getFirst(), nextComma != null);
        }
        if (setClauseListNode != null) {
            // `SET a=1, b=2` separates clauses; commas in `SET (a,b)=(1,2)` stay inside one clause.
            for (int i = 0; i < children.size(); i++) {
                STMTreeNode child = children.get(i);
                if (STMKnownRuleNames.setClause.equals(child.getNodeName())) {
                    // `SET a=1|, b=2`: the preceding clause owns the caret at comma.a, not after it.
                    int end = endOfAssignments;
                    if (i + 1 < children.size() && commaTerm.equals(children.get(i + 1).getNodeName())) {
                        end = children.get(i + 1).getRealInterval().a;
                    }
                    setClauseList.add(SQLQueryUpdateSetClauseModel.recognize(recognizer, child, end));
                } else if (commaTerm.equals(child.getNodeName())) {
                    STMTreeNode nextClause = i + 1 < children.size() ? children.get(i + 1) : null;
                    if (!hasSetTarget(nextClause)) {
                        // `SET a=1,|  , c=3`: with no `=`, only target completion applies up to the next comma.
                        STMTreeNode nextComma = findNextComma(children, i + 1, commaTerm);
                        addTargetGap(targetGapScopes, child.getRealInterval().b + 1,
                            nextComma == null ? endOfTargetGap : Math.min(endOfTargetGap, nextComma.getRealInterval().a),
                            nextClause, nextComma != null);
                    }
                }
            }
        }

        STMTreeNode fromClauseNode = fromBeforeSet == null
            ? fromAfterSet
            : fromBeforeSet.findFirstChildOfName(STMKnownRuleNames.fromClause);
        SQLQueryRowsSourceModel sourceSet = fromClauseNode == null ? null : recognizer.collectQueryExpression(fromClauseNode);
        SQLQueryComplexName fromAliasTargetName = null;
        // A bare target covers the whole reference; modifiers such as ONLY still name a table.
        if (fromBeforeSet != null && targetSet instanceof SQLQueryRowsTableDataModel table && targetTableNode != null
            && targetTableNode.getRealInterval().equals(table.getInterval())) {
            SQLQueryComplexName name = table.getName();
            if (name != null && name.parts.size() == 1 && name.invalidPartsCount == 0 && name.endingPeriodNode == null) {
                fromAliasTargetName = name;
            }
        }
        int preSetFromScopeEnd = fromBeforeSet != null && setTermNode != null
            ? setTermNode.getRealInterval().a - 1
            : Integer.MAX_VALUE;

        SQLQueryValueExpression whereClauseExpr;
        SQLQueryValueExpression preferringExpr;
        SQLQueryValueExpression orderByExpr;

        SQLQueryLexicalScope conditionsScope;

        STMTreeNode conditionsNode = whereClauseNode != null ? whereClauseNode : preferringNode != null ? preferringNode : orderByClauseNode;
        if (conditionsNode != null) {
            try (SQLQueryModelRecognizer.LexicalScopeHolder holder = recognizer.openScope()) {
                conditionsScope = holder.lexicalScope;
                whereClauseExpr = whereClauseNode == null ? null : recognizer.collectValueExpression(whereClauseNode, conditionsScope);
                preferringExpr = preferringNode == null ? null : recognizer.collectPreferringClause(preferringNode, conditionsScope);
                orderByExpr = orderByClauseNode == null ? null : recognizer.collectValueExpression(orderByClauseNode, conditionsScope);
            }
            // Start after the first input-row clause keyword.
            STMTreeNode lastConditionKwNode = conditionsNode.findFirstNonErrorChild();
            int from = lastConditionKwNode != null ? lastConditionKwNode.getRealInterval().b + 2 : conditionsNode.getRealInterval().a;
            int to;
            if (limitClauseNode != null) {
                to = limitClauseNode.getRealInterval().a;
                tailScope = null;
            } else if (followingLimit != null) {
                to = followingLimit.getRealInterval().a - 1;
                tailScope = null;
            } else {
                to = Integer.MAX_VALUE;
                tailScope = conditionsScope;
            }
            conditionsScope.setInterval(Interval.of(from, to));
        } else {
            whereClauseExpr = null;
            preferringExpr = null;
            orderByExpr = null;
            conditionsScope = null;
            if (limitClauseNode != null || fromAfterSet != null || output != null || followingLimit != null) {
                tailScope = null;
            } else {
                // At `SET a=1,|` EOF, the empty target gap wins over the preceding RHS scope.
                SQLQueryLexicalScope clauseTail = setClauseList.isEmpty() ? null : setClauseList.getLast().getLastScope();
                SQLQueryLexicalScope gapTail = targetGapScopes.isEmpty() ? null : targetGapScopes.getLast();
                tailScope = gapTail != null && (clauseTail == null ||
                    gapTail.getInterval().a > setClauseList.getLast().getInterval().b) ? gapTail : clauseTail;
            }
        }
        if (rowLimit != null && followingLimit == null) {
            tailScope = rowLimit.scope();
        }
        Interval optionRegion = option == null ? null : Interval.of(option.getRealInterval().a,
            returning == null ? Integer.MAX_VALUE : returning.getRealInterval().a - 1);
        return new SQLQueryUpdateModel(node, targetSet, fromAliasTargetName, setClauseList, sourceSet, preSetFromScopeEnd,
            whereClauseExpr, preferringExpr, orderByExpr,
            portion, rowLimit, targetGapScopes, conditionsScope, tailScope, optionRegion,
            SQLQueryDmlResultModel.recognizeClauses(recognizer, node, SQLQueryDmlResultModel.Operation.UPDATE));
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeContaining(int position) {
        return isInOptionRegion(position) ? null : super.findChildNodeContaining(position);
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        if (isInOptionRegion(position)) {
            return null;
        }
        SQLQueryNodeModel child = super.findChildNodeForLexicalContext(position);
        // Open-ended FROM/join scopes must not take precedence over a SET target gap.
        return child == this.sourceRows && position > this.preSetFromScopeEnd ? null : child;
    }

    private boolean isInOptionRegion(int position) {
        return this.optionRegion != null && this.optionRegion.a <= position && position <= this.optionRegion.b;
    }

    private static boolean hasSetTarget(@Nullable STMTreeNode clause) {
        return clause != null && (clause.findFirstChildOfName(STMKnownRuleNames.setTarget) != null ||
            clause.findFirstChildOfName(STMKnownRuleNames.setTargetList) != null);
    }

    @Nullable
    private static STMTreeNode findNextComma(@NotNull List<STMTreeNode> children, int from, @NotNull String commaTerm) {
        for (int i = from; i < children.size(); i++) {
            if (commaTerm.equals(children.get(i).getNodeName())) {
                return children.get(i);
            }
        }
        return null;
    }

    private static void addTargetGap(
        @NotNull List<SQLQueryLexicalScope> gaps, int start, int end, @Nullable STMTreeNode followingClause,
        boolean boundedByComma
    ) {
        if (followingClause != null) {
            STMTreeNode first = followingClause.findFirstNonErrorChild();
            // Between assignment commas even unknown text is target-side; otherwise stop before unknown text/keywords.
            if (!boundedByComma && first != null && first.getNodeKindId() == SQLStandardParser.RULE_anyUnexpected &&
                !first.getTextContent().isEmpty()) {
                end = Math.min(end, first.getRealInterval().a - 1);
            }
            // A missing target never extends past `=` into the RHS scope.
            STMTreeNode equals = followingClause.findFirstChildOfName(
                SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.EqualsOperator));
            if (equals != null) {
                end = Math.min(end, equals.getRealInterval().a - 1);
            }
        }
        // Adjacent tokens can leave no caret position in the gap; avoid registering an inverted interval.
        if (start <= end) {
            SQLQueryLexicalScope gap = new SQLQueryLexicalScope();
            gap.setInterval(Interval.of(start, end));
            gaps.add(gap);
        }
    }

    /** Returns the target written after UPDATE, including its name when it refers to a FROM alias. */
    @Nullable
    public SQLQueryRowsSourceModel getTargetRows() {
        return targetRows;
    }

    @Nullable
    public List<SQLQueryUpdateSetClauseModel> getSetClauseList() {
        return setClauseList;
    }

    @Nullable
    public SQLQueryRowsSourceModel getSourceRows() {
        return sourceRows;
    }

    @Nullable
    public SQLQueryValueExpression getWhereClause() {
        return whereClause;
    }

    @Nullable
    public SQLQueryValueExpression getPreferringClause() {
        return this.preferringClause;
    }

    @Nullable
    public SQLQueryValueExpression getOrderByClause() {
        return orderByClause;
    }

    @NotNull
    @Override
    public List<SQLQueryDmlResultModel> getResultClauses() {
        return this.resultClauses;
    }

    @Override
    public void resolveObjectAndRowsReferences(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryRowsSourceContext outer = context;
        SQLQueryRowsSourceContext sourceContext = null;
        if (this.sourceRows != null && this.fromAliasTargetName != null) {
            sourceContext = this.sourceRows.resolveRowSources(outer, statistics);
            this.fromAliasTarget = resolveFromAliasTarget(this.fromAliasTargetName, this.sourceRows, sourceContext);
        }

        SQLQueryRowsSourceModel target = this.fromAliasTarget == null ? this.targetRows : this.fromAliasTarget;
        SQLQueryRowsSourceContext targetContext;
        if (this.fromAliasTarget != null) {
            targetContext = this.fromAliasTarget.getRowsSources();
        } else if (target != null) {
            targetContext = target.resolveRowSources(context, statistics);
        } else {
            targetContext = context;
        }

        if (target != null && this.setClauseList != null) {
            for (SQLQueryUpdateSetClauseModel updateSetClauseModel : this.setClauseList) {
                for (SQLQueryValueExpression valueExpression : updateSetClauseModel.targets) {
                    valueExpression.resolveRowSources(targetContext, statistics);
                }
            }
        }

        if (sourceContext == null) {
            sourceContext = this.sourceRows == null ? context : this.sourceRows.resolveRowSources(context, statistics);
        }

        if (this.fromAliasTarget != null) {
            context = sourceContext;
        } else if (targetContext != context || sourceContext != context) {
            context = targetContext.combine(sourceContext);
        }

        if (this.setClauseList != null) {
            for (SQLQueryUpdateSetClauseModel setClauseModel : this.setClauseList) {
                // resolve source value expressions against combined participating sets
                for (SQLQueryValueExpression valueExpression : setClauseModel.sources) {
                    valueExpression.resolveRowSources(context, statistics);
                }
            }
        }

        if (this.whereClause != null) {
            this.whereClause.resolveRowSources(context, statistics);
        }
        if (this.preferringClause != null) {
            this.preferringClause.resolveRowSources(context, statistics);
        }
        if (this.orderByClause != null) {
            this.orderByClause.resolveRowSources(context, statistics);
        }
        if (this.portion != null) {
            this.portion.resolveRows(outer, statistics);
        }
        if (this.rowLimit != null) {
            this.rowLimit.resolveRows(outer, statistics);
        }
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            result.resolveInput(outer, context, target, statistics);
        }
    }

    @Nullable
    private static SQLQueryRowsSourceModel resolveFromAliasTarget(
        @NotNull SQLQueryComplexName name,
        @NotNull SQLQueryRowsSourceModel from,
        @NotNull SQLQueryRowsSourceContext fromContext
    ) {
        var target = fromContext.findReferencedSourceExact(name);
        if (target == null || target.aliasOrNull == null) {
            return null;
        }

        // The context keeps one entry per alias. Check the FROM items for other declarations of this name.
        Deque<SQLQueryRowsSourceModel> pending = new ArrayDeque<>();
        pending.push(from);
        String aliasName = name.stringParts.getFirst().toLowerCase();
        boolean found = false;
        while (!pending.isEmpty()) {
            SQLQueryRowsSourceModel source = pending.pop();
            if (source instanceof SQLQueryRowsSetOperationModel join) {
                pending.push(join.getLeft());
                SQLQueryRowsSourceModel right = join.getRight();
                if (right != null) {
                    pending.push(right);
                }
            } else if (source instanceof SQLQueryRowsCorrelatedSourceModel aliased
                && aliased.getAlias().getName().toLowerCase().equals(aliasName)) {
                if (source != target.source || found) {
                    return null;
                }
                found = true;
            }
        }
        if (!found) {
            return null;
        }

        SQLQuerySemanticUtils.setNamePartsDefinition(name, target, new SQLQuerySymbolOrigin.RowsSourceRef(fromContext));
        return target.source;
    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryRowsDataContext outer = context;
        if (this.fromAliasTarget != null && this.sourceRows != null && !this.sourceRows.tryResolveValueRelations(context, statistics)) {
            return false;
        }
        SQLQueryRowsSourceModel target = this.fromAliasTarget == null ? this.targetRows : this.fromAliasTarget;
        SQLQueryRowsDataContext targetContext;
        if (target != null) {
            if (this.fromAliasTarget == null && !target.tryResolveValueRelations(context, statistics)) {
                return false;
            }
            targetContext = target.getRowsDataContext();

            // `UPDATE t a JOIN u b SET |` draws target proposals from both updated row sources.
            SQLQuerySymbolOrigin.UpdateTarget targetOrigin = new SQLQuerySymbolOrigin.UpdateTarget(targetContext);
            for (SQLQueryLexicalScope scope : this.targetGapScopes) {
                scope.setSymbolsOrigin(targetOrigin);
            }
            if (this.setClauseList != null) {
                for (SQLQueryUpdateSetClauseModel updateSetClauseModel : this.setClauseList) {
                    SQLQueryLexicalScope targetScope = updateSetClauseModel.getTargetScope();
                    if (targetScope != null) {
                        targetScope.setSymbolsOrigin(targetOrigin);
                    }
                    // resolve target columns against target set
                    for (SQLQueryValueExpression valueExpression : updateSetClauseModel.targets) {
                        if (!valueExpression.tryResolveValueRelations(targetContext, statistics)) {
                            return false;
                        }
                    }
                }
            }
        } else {
            // leave target column names as unresolved
            targetContext = context;
        }

        SQLQueryRowsDataContext sourceContext = context;
        if (this.sourceRows != null) {
            if (this.fromAliasTarget == null && !this.sourceRows.tryResolveValueRelations(context, statistics)) {
                return false;
            }
            sourceContext = this.sourceRows.getRowsDataContext();
        }
        
        if (this.fromAliasTarget != null) {
            context = sourceContext;
        } else if (targetContext != context || sourceContext != context) {
            context = targetContext.combine(sourceContext);
        }

        // `SET a.BAT = | FROM u` uses the combined target/FROM context, unlike the target before `=`.
        SQLQuerySymbolOrigin.RowsDataRef sourceOrigin = new SQLQuerySymbolOrigin.RowsDataRef(context);
        if (this.setClauseList != null) {
            for (SQLQueryUpdateSetClauseModel setClauseModel : this.setClauseList) {
                SQLQueryLexicalScope sourceScope = setClauseModel.getSourceScope();
                if (sourceScope != null) {
                    sourceScope.setSymbolsOrigin(sourceOrigin);
                }
                // resolve source value expressions against combined participating sets
                for (SQLQueryValueExpression valueExpression : setClauseModel.sources) {
                    if (!valueExpression.tryResolveValueRelations(context, statistics)) {
                        return false;
                    }
                }
            }
        }
        
        if (this.whereClause != null) {
            if (!this.whereClause.tryResolveValueRelations(context, statistics)) {
                return false;
            }
        }
        if (this.preferringClause != null && !this.preferringClause.tryResolveValueRelations(context, statistics)) {
            return false;
        }
        if (this.orderByClause != null) {
            if (!this.orderByClause.tryResolveValueRelations(context, statistics)) {
                return false;
            }
        }

        if (this.conditionsScope != null) {
            this.conditionsScope.setSymbolsOrigin(sourceOrigin);
        }

        if (this.portion != null && !this.portion.tryResolveValues(outer, statistics)
            || this.rowLimit != null && !this.rowLimit.tryResolveValues(outer, statistics)) {
            return false;
        }
        if (this.tailScope != null) {
            this.setTailOrigin(this.tailScope.getSymbolsOrigin());
        }
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            if (!result.tryResolveValueRelations(context, statistics)) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitTableStatementUpdate(this, arg);
    }
}
