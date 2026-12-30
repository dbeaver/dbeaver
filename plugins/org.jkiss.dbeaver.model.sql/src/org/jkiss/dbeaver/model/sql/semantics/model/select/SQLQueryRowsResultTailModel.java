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
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFlattenedExpression;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMTreeTermNode;

import java.util.ArrayList;
import java.util.List;

/** Result clauses outside a projection, such as ORDER BY on a set operation. */
public final class SQLQueryRowsResultTailModel extends SQLQueryRowsSourceModel {
    @NotNull
    private final SQLQueryRowsSourceModel resultQuery;
    @NotNull
    private final STMTreeNode tail;
    @NotNull
    private final List<SQLQueryRowsProjectionModel.ScopedClause> resultClauses;
    @Nullable
    private final SQLQueryRowsProjectionModel.ScopedClause rowLimiting;

    private SQLQueryRowsResultTailModel(
        @NotNull STMTreeNode syntax,
        @NotNull STMTreeNode tail,
        @NotNull SQLQueryRowsSourceModel resultQuery,
        @NotNull List<SQLQueryRowsProjectionModel.ScopedClause> resultClauses,
        @Nullable SQLQueryRowsProjectionModel.ScopedClause rowLimiting
    ) {
        super(isPipeStage(tail) ? Interval.of(resultQuery.getInterval().a, syntax.getRealInterval().b)
            : syntax.getRealInterval(), syntax, resultQuery);
        this.resultQuery = resultQuery;
        this.tail = tail;
        this.resultClauses = List.copyOf(resultClauses);
        this.rowLimiting = rowLimiting;
        SQLQueryRowsProjectionModel.registerNonBindingTailScopes(this, tail);
        for (var clause : resultClauses) {
            this.registerSubnode(clause.expression());
            this.registerLexicalScope(clause.scope());
        }
        if (rowLimiting != null) {
            this.registerSubnode(rowLimiting.expression());
            this.registerLexicalScope(rowLimiting.scope());
        }
    }

    @NotNull
    public SQLQueryRowsSourceModel getResultQuery() {
        return this.resultQuery;
    }

    @NotNull
    public static SQLQueryRowsResultTailModel recognize(
        @NotNull STMTreeNode syntax,
        @NotNull STMTreeNode tail,
        @NotNull SQLQueryRowsSourceModel source,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        List<SQLQueryRowsProjectionModel.ScopedClause> resultClauses = new ArrayList<>();
        SQLQueryRowsProjectionModel.ScopedClause rowLimiting = null;
        for (STMTreeNode clause : tail.findNonErrorChildren()) {
            switch (clause.getNodeKindId()) {
                case SQLStandardParser.RULE_queryRowLimiting, SQLStandardParser.RULE_pipeLimitClause ->
                    rowLimiting = SQLQueryRowsProjectionModel.recognizeRowLimiting(clause, recognizer);
                case SQLStandardParser.RULE_orderByClause, SQLStandardParser.RULE_limitByClause -> {
                    try (var holder = recognizer.openScope()) {
                        Interval keywords = SQLQueryRowsProjectionModel.findLeadingKeywordsInterval(clause);
                        Interval interval = clause.getRealInterval();
                        holder.lexicalScope.setInterval(Interval.of(keywords == null ? interval.a : keywords.b + 2, interval.b));
                        var expression = clause.getNodeKindId() == SQLStandardParser.RULE_orderByClause
                            ? recognizer.collectValueExpression(clause, holder.lexicalScope)
                            : new SQLQueryValueFlattenedExpression(clause, clause.findNonErrorChildren().stream()
                                .filter(node -> !(node instanceof STMTreeTermNode))
                                .map(node -> recognizer.collectValueExpression(node, holder.lexicalScope)).toList());
                        resultClauses.add(new SQLQueryRowsProjectionModel.ScopedClause(holder.lexicalScope, expression));
                    }
                }
                default -> { }
            }
        }
        return new SQLQueryRowsResultTailModel(syntax, tail, source, resultClauses, rowLimiting);
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeContaining(int position) {
        return this.boundTailChild(super.findChildNodeContaining(position), position);
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        return this.boundTailChild(super.findChildNodeForLexicalContext(position), position);
    }

    @Nullable
    private SQLQueryNodeModel boundTailChild(@Nullable SQLQueryNodeModel child, int position) {
        if (isPipeStage(this.tail) && child == this.resultQuery && position >= this.tail.getRealInterval().a) {
            return null;
        }
        return SQLQueryRowsProjectionModel.boundTailChild(child, this.tail, position);
    }

    private static boolean isPipeStage(@NotNull STMTreeNode tail) {
        return switch (tail.getNodeKindId()) {
            case SQLStandardParser.RULE_pipeOrderStage, SQLStandardParser.RULE_pipeLimitStage, SQLStandardParser.RULE_pipeSampleStage -> true;
            default -> false;
        };
    }

    @NotNull
    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsSourceContext resolved = this.resultQuery.resolveRowSources(context, statistics);
        for (var clause : this.resultClauses) {
            clause.expression().resolveRowSources(resolved, statistics);
        }
        if (this.rowLimiting != null) {
            this.rowLimiting.expression().resolveRowSources(context, statistics);
        }
        return resolved;
    }

    @NotNull
    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext result = this.resultQuery.getRowsDataContext();
        SQLQueryRowsDataContext projected = isPipeStage(this.tail) ? result
            : this.getRowsSources().makeTuple(this, result.getColumnsList(), List.of());
        var resultOrigin = new SQLQuerySymbolOrigin.RowsDataRef(projected);
        for (var clause : this.resultClauses) {
            if (!clause.expression().tryResolveValueRelations(projected, statistics)) {
                return result;
            }
            clause.scope().setSymbolsOrigin(resultOrigin);
        }
        if (this.rowLimiting != null) {
            if (this.rowLimiting.expression().tryResolveValueRelations(context, statistics)) {
                this.rowLimiting.scope().setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context));
            }
        } else {
            int resultEnd = this.resultClauses.isEmpty()
                ? this.resultQuery.getInterval().b : this.resultClauses.getLast().expression().getInterval().b;
            if (SQLQueryRowsProjectionModel.tailScopeEndAfter(this.tail, resultEnd) == Integer.MAX_VALUE) {
                this.setTailOrigin(resultOrigin);
            }
        }
        return result;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitRowsResultTail(this, arg);
    }
}
