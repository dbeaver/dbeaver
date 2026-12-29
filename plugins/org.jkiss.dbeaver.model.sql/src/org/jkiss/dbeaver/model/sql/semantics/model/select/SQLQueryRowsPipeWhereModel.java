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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

/** Filters the preceding pipeline result without changing its row shape. */
public final class SQLQueryRowsPipeWhereModel extends SQLQueryRowsSourceModel {
    @NotNull
    private final SQLQueryRowsSourceModel source;
    @Nullable
    private final SQLQueryValueExpression condition;
    @NotNull
    private final SQLQueryLexicalScope conditionScope;

    private SQLQueryRowsPipeWhereModel(
        @NotNull STMTreeNode syntax,
        @NotNull SQLQueryRowsSourceModel source,
        @Nullable SQLQueryValueExpression condition,
        @NotNull SQLQueryLexicalScope conditionScope
    ) {
        super(Interval.of(syntax.getParentNode().getRealInterval().a, syntax.getRealInterval().b), syntax, source, condition);
        this.source = source;
        this.condition = condition;
        this.conditionScope = conditionScope;
        this.registerLexicalScope(conditionScope);
    }

    @NotNull
    public SQLQueryRowsSourceModel getSource() {
        return this.source;
    }

    @NotNull
    public static SQLQueryRowsPipeWhereModel recognize(
        @NotNull STMTreeNode syntax, @NotNull SQLQueryRowsSourceModel source, @NotNull SQLQueryModelRecognizer recognizer
    ) {
        try (var holder = recognizer.openScope()) {
            STMTreeNode expression = syntax.findFirstChildOfName(STMKnownRuleNames.valueExpression);
            Interval keywords = SQLQueryRowsProjectionModel.findLeadingKeywordsInterval(syntax);
            Interval interval = syntax.getRealInterval();
            holder.lexicalScope.setInterval(Interval.of(keywords == null ? interval.a : keywords.b + 1, interval.b));
            return new SQLQueryRowsPipeWhereModel(
                syntax, source, expression == null ? null : recognizer.collectValueExpression(expression, holder.lexicalScope),
                holder.lexicalScope
            );
        }
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        SQLQueryNodeModel child = super.findChildNodeForLexicalContext(position);
        return child == this.source && position >= this.getSyntaxNode().getRealInterval().a ? null : child;
    }

    @NotNull
    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsSourceContext resolved = this.source.resolveRowSources(context, statistics);
        if (this.condition != null) {
            this.condition.resolveRowSources(resolved, statistics);
        }
        return resolved;
    }

    @NotNull
    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext rows = this.source.getRowsDataContext();
        if (this.condition == null || this.condition.tryResolveValueRelations(rows, statistics)) {
            var origin = new SQLQuerySymbolOrigin.RowsDataRef(rows);
            this.conditionScope.setSymbolsOrigin(origin);
            this.setTailOrigin(origin);
        }
        return rows;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitRowsPipeWhere(this, arg);
    }
}
