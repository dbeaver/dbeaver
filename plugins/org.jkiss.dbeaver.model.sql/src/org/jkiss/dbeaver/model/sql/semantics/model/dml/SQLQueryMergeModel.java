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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

/** Target, source, and conditional actions of a MERGE statement. */
public final class SQLQueryMergeModel extends SQLQueryModelContent implements SQLQueryDmlResultModel.Provider {
    @Nullable
    private final SQLQueryRowsSourceModel target;
    @Nullable
    private final SQLQueryRowsSourceModel source;
    @NotNull
    private final List<ScopedExpression> expressions;
    @NotNull
    private final List<Branch> branches;
    @NotNull
    private final List<SQLQueryDmlResultModel> resultClauses;

    private SQLQueryMergeModel(
        @NotNull STMTreeNode syntax,
        @Nullable SQLQueryRowsSourceModel target,
        @Nullable SQLQueryRowsSourceModel source,
        @NotNull List<ScopedExpression> expressions,
        @NotNull List<Branch> branches,
        @NotNull List<SQLQueryDmlResultModel> resultClauses
    ) {
        super(syntax.getRealInterval(), syntax, target, source);
        this.target = target;
        this.source = source;
        this.expressions = List.copyOf(expressions);
        this.branches = List.copyOf(branches);
        this.resultClauses = resultClauses;
        resultClauses.forEach(this::registerSubnode);
        for (ScopedExpression expression : expressions) {
            this.registerSubnode(expression.expression());
            this.registerLexicalScope(expression.scope());
        }
        for (Branch branch : branches) {
            branch.assignments().forEach(this::registerSubnode);
        }
    }

    @NotNull
    public static SQLQueryMergeModel recognize(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode node) {
        STMTreeNode targetNode = node.findFirstChildOfName(STMKnownRuleNames.mergeTarget);
        STMTreeNode targetName = findChild(targetNode, STMKnownRuleNames.tableName);
        SQLQueryRowsSourceModel target = targetName == null ? null : recognizer.collectTableReference(targetName, false);
        STMTreeNode correlation = findChild(targetNode, STMKnownRuleNames.correlationSpecification);
        if (correlation != null && target != null) {
            STMTreeNode aliasNode = correlation.findFirstChildOfName(STMKnownRuleNames.correlationName);
            var alias = aliasNode == null ? null : recognizer.collectIdentifier(aliasNode, null);
            if (alias != null) {
                target = new SQLQueryRowsCorrelatedSourceModel(targetNode, target, alias, List.of());
            }
        }

        STMTreeNode sourceRef = findChild(node.findFirstChildOfName(STMKnownRuleNames.mergeUsing), STMKnownRuleNames.tableReference);
        SQLQueryRowsSourceModel source = sourceRef == null ? null : recognizer.collectQueryExpression(sourceRef);
        List<ScopedExpression> expressions = new ArrayList<>();
        List<Branch> branches = new ArrayList<>();
        collectClauseExpression(recognizer, node.findFirstChildOfName(STMKnownRuleNames.mergeOn), Visibility.BOTH, expressions);
        for (STMTreeNode branch : node.findChildrenOfName(STMKnownRuleNames.mergeWhenClause)) {
            STMTreeNode side = branch.findFirstChildOfName(STMKnownRuleNames.mergeMatchSide);
            STMTreeNode sideName = side == null ? null : side.findLastNonErrorChild();
            Visibility visibility = branch.findFirstChildOfName(STMKnownRuleNames.NOT_TERM) == null ? Visibility.BOTH
                : sideName != null && "SOURCE".equalsIgnoreCase(sideName.getTextContent())
                    ? Visibility.TARGET : Visibility.SOURCE;
            collectClauseExpression(recognizer, branch.findFirstChildOfName(STMKnownRuleNames.mergeBranchPredicate), visibility, expressions);

            STMTreeNode update = branch.findFirstChildOfName(STMKnownRuleNames.mergeUpdate);
            STMTreeNode insert = branch.findFirstChildOfName(STMKnownRuleNames.mergeInsert);
            STMTreeNode assignments = findChild(update, STMKnownRuleNames.setClauseList);
            STMTreeNode columns = findChild(insert, STMKnownRuleNames.insertColumnList);
            STMTreeNode values = findChild(insert, STMKnownRuleNames.tableValueConstructor);
            collectClauseExpression(recognizer, findChild(update, STMKnownRuleNames.mergeActionWhere), visibility, expressions);
            collectClauseExpression(recognizer, findChild(findChild(update, STMKnownRuleNames.mergeDeleteWhere),
                STMKnownRuleNames.mergeActionWhere), visibility, expressions);
            collectClauseExpression(recognizer, findChild(insert, STMKnownRuleNames.mergeActionWhere), visibility, expressions);
            if (values != null) {
                for (STMTreeNode row : values.findChildrenOfName(STMKnownRuleNames.rowValueConstructor)) {
                    STMTreeNode list = row.findFirstChildOfName(STMKnownRuleNames.rowValueConstructorList);
                    for (STMTreeNode element : (list == null ? row : list).findChildrenOfName(STMKnownRuleNames.rowValueConstructorElement)) {
                        collectClauseExpression(recognizer, element, visibility, expressions);
                    }
                }
            }
            branches.add(new Branch(
                visibility,
                assignments == null ? List.of() : assignments.findChildrenOfName(STMKnownRuleNames.setClause).stream()
                    .map(clause -> SQLQueryUpdateSetClauseModel.recognize(recognizer, clause, clause.getRealInterval().b + 1)).toList(),
                columns == null ? List.of() : recognizer.collectColumnNameList(columns)
            ));
        }
        return new SQLQueryMergeModel(node, target, source, expressions, branches,
            SQLQueryDmlResultModel.recognizeClauses(recognizer, node, SQLQueryDmlResultModel.Operation.MERGE));
    }

    @NotNull
    @Override
    public List<SQLQueryDmlResultModel> getResultClauses() {
        return this.resultClauses;
    }

    @Nullable
    private static STMTreeNode findChild(@Nullable STMTreeNode parent, @NotNull String name) {
        return parent == null ? null : parent.findFirstChildOfName(name);
    }

    private static void collectClauseExpression(
        @NotNull SQLQueryModelRecognizer recognizer,
        @Nullable STMTreeNode clause,
        @NotNull Visibility visibility,
        @NotNull List<ScopedExpression> expressions
    ) {
        STMTreeNode expression = findChild(clause, STMKnownRuleNames.valueExpression);
        if (expression != null) {
            try (var holder = recognizer.openScope()) {
                Interval region = expression.getRealInterval();
                holder.lexicalScope.setInterval(region);
                expressions.add(new ScopedExpression(
                    recognizer.collectValueExpression(expression, holder.lexicalScope), holder.lexicalScope, visibility
                ));
            }
        }
    }

    @Override
    public void resolveObjectAndRowsReferences(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryRowsSourceContext targetContext = this.target == null ? context : this.target.resolveRowSources(context, statistics);
        SQLQueryRowsSourceContext sourceContext = this.source == null ? context : this.source.resolveRowSources(context, statistics);
        SQLQueryRowsSourceContext matching = this.target == null ? sourceContext
            : this.source == null ? targetContext : targetContext.combine(sourceContext);
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            result.resolveInput(context, matching, this.target, statistics);
        }
        for (ScopedExpression expression : this.expressions) {
            expression.expression().resolveRowSources(expression.visibility().select(targetContext, sourceContext, matching), statistics);
        }
        for (Branch branch : this.branches) {
            SQLQueryRowsSourceContext visible = branch.visibility().select(targetContext, sourceContext, matching);
            for (SQLQueryUpdateSetClauseModel assignment : branch.assignments()) {
                assignment.targets.forEach(expression -> expression.resolveRowSources(targetContext, statistics));
                assignment.sources.forEach(expression -> expression.resolveRowSources(visible, statistics));
            }
        }
    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        if (this.target != null && !this.target.tryResolveValueRelations(context, statistics)
            || this.source != null && !this.source.tryResolveValueRelations(context, statistics)) {
            return false;
        }
        SQLQueryRowsDataContext targetContext = this.target == null ? context : this.target.getRowsDataContext();
        SQLQueryRowsDataContext sourceContext = this.source == null ? context : this.source.getRowsDataContext();
        SQLQueryRowsDataContext matching = this.target == null ? sourceContext
            : this.source == null ? targetContext : targetContext.combine(sourceContext);
        for (ScopedExpression expression : this.expressions) {
            SQLQueryRowsDataContext visible = expression.visibility().select(targetContext, sourceContext, matching);
            if (!expression.expression().tryResolveValueRelations(visible, statistics)) {
                return false;
            }
            expression.scope().setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(visible));
        }
        for (Branch branch : this.branches) {
            SQLQueryRowsDataContext visible = branch.visibility().select(targetContext, sourceContext, matching);
            for (SQLQueryUpdateSetClauseModel assignment : branch.assignments()) {
                if (assignment.getTargetScope() != null) {
                    assignment.getTargetScope().setSymbolsOrigin(new SQLQuerySymbolOrigin.UpdateTarget(targetContext));
                }
                if (assignment.getSourceScope() != null) {
                    assignment.getSourceScope().setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(visible));
                }
                for (SQLQueryValueExpression expression : assignment.targets) {
                    if (!expression.tryResolveValueRelations(targetContext, statistics)) {
                        return false;
                    }
                }
                for (SQLQueryValueExpression expression : assignment.sources) {
                    if (!expression.tryResolveValueRelations(visible, statistics)) {
                        return false;
                    }
                }
            }
            if (this.target != null) {
                var origin = new SQLQuerySymbolOrigin.ColumnNameFromRowsData(targetContext);
                for (SQLQuerySymbolEntry name : branch.columns()) {
                    if (name.isNotClassified()) {
                        var column = targetContext.resolveColumn(statistics.getMonitor(), name.getName());
                        if (column != null || !targetContext.getRowsSources().hasUnresolvedSource()) {
                            SQLQuerySemanticUtils.propagateColumnDefinition(name, column, statistics, origin);
                        }
                    }
                }
            }
        }
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            if (!result.tryResolveValueRelations(matching, statistics)) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitMerge(this, arg);
    }

    private enum Visibility {
        BOTH, TARGET, SOURCE;

        @NotNull
        <T> T select(@NotNull T target, @NotNull T source, @NotNull T both) {
            return switch (this) {
                case BOTH -> both;
                case TARGET -> target;
                case SOURCE -> source;
            };
        }
    }

    private record ScopedExpression(
        @NotNull SQLQueryValueExpression expression, @NotNull SQLQueryLexicalScope scope, @NotNull Visibility visibility
    ) {
    }

    private record Branch(
        @NotNull Visibility visibility,
        @NotNull List<SQLQueryUpdateSetClauseModel> assignments,
        @NotNull List<SQLQuerySymbolEntry> columns
    ) {
    }
}
