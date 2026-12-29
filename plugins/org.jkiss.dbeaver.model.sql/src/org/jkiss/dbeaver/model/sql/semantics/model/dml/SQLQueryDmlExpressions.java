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
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

/** Expressions whose completion scope is independent of the DML target row. */
record SQLQueryDmlExpressions(@NotNull SQLQueryLexicalScope scope, @NotNull List<SQLQueryValueExpression> values) {
    @Nullable
    static SQLQueryDmlExpressions recognizePortionBounds(@NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode portion) {
        if (portion == null) {
            return null;
        }
        List<STMTreeNode> bounds = portion.findChildrenOfName(STMKnownRuleNames.valueExpression);
        if (bounds.isEmpty()) {
            return null;
        }
        try (var holder = recognizer.openScope()) {
            holder.lexicalScope.setInterval(Interval.of(bounds.getFirst().getRealInterval().a, bounds.getLast().getRealInterval().b + 1));
            return new SQLQueryDmlExpressions(holder.lexicalScope,
                bounds.stream().map(bound -> recognizer.collectValueExpression(bound, holder.lexicalScope)).toList());
        }
    }

    @Nullable
    static SQLQueryDmlExpressions recognizeLimit(
        @NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode limit, @Nullable STMTreeNode next
    ) {
        if (limit == null) {
            return null;
        }
        STMTreeNode keyword = limit.findFirstNonErrorChild();
        try (var holder = recognizer.openScope()) {
            int begin = keyword == null ? limit.getRealInterval().a : keyword.getRealInterval().b + 1;
            holder.lexicalScope.setInterval(Interval.of(begin, next == null ? Integer.MAX_VALUE : next.getRealInterval().a - 1));
            return new SQLQueryDmlExpressions(holder.lexicalScope, List.of(recognizer.collectValueExpression(limit, holder.lexicalScope)));
        }
    }

    void resolveRows(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        for (SQLQueryValueExpression expression : this.values) {
            expression.resolveRowSources(context, statistics);
        }
    }

    boolean tryResolveValues(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        for (SQLQueryValueExpression expression : this.values) {
            if (!expression.tryResolveValueRelations(context, statistics)) {
                return false;
            }
        }
        this.scope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context));
        return true;
    }
}
