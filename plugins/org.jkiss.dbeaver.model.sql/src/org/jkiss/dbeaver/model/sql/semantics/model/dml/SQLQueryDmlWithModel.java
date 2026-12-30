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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteSubqueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.utils.Pair;

import java.util.ArrayList;
import java.util.List;

/** Prefix CTE declarations and the DML statement they scope over. */
public final class SQLQueryDmlWithModel extends SQLQueryModelContent implements SQLQueryDmlResultModel.Provider {
    @NotNull
    private final SQLQueryModelContent statement;
    @NotNull
    private final List<SQLQueryRowsCteSubqueryModel> sequentialSubqueries;
    @Nullable
    private final SQLQueryRowsCteModel recursiveCtes;
    @Nullable
    private SQLQueryRowsSourceContext statementContext;

    private SQLQueryDmlWithModel(
        @NotNull STMTreeNode syntax,
        @NotNull STMTreeNode with,
        @NotNull SQLQueryModelContent statement,
        @NotNull List<SQLQueryRowsCteSubqueryModel> subqueries
    ) {
        super(syntax.getRealInterval(), syntax, statement);
        this.statement = statement;
        if (with.findFirstChildOfName(STMKnownRuleNames.RECURSIVE_TERM) != null) {
            this.recursiveCtes = new SQLQueryRowsCteModel(with, subqueries, null);
            this.sequentialSubqueries = List.of();
            this.registerSubnode(this.recursiveCtes);
        } else {
            this.recursiveCtes = null;
            this.sequentialSubqueries = List.copyOf(subqueries);
            this.sequentialSubqueries.forEach(this::registerSubnode);
        }
    }

    @NotNull
    public static SQLQueryDmlWithModel recognize(
        @NotNull SQLQueryModelRecognizer recognizer,
        @NotNull STMTreeNode syntax,
        @NotNull STMTreeNode with,
        @NotNull SQLQueryModelContent statement
    ) {
        List<SQLQueryRowsCteSubqueryModel> subqueries = new ArrayList<>();
        STMTreeNode list = with.findFirstChildOfName(STMKnownRuleNames.cteList);
        if (list != null) {
            for (STMTreeNode cte : list.findChildrenOfName(STMKnownRuleNames.with_list_element)) {
                STMTreeNode body = cte.findFirstChildOfName(STMKnownRuleNames.subquery);
                if (body == null) {
                    body = cte.findFirstChildOfName(STMKnownRuleNames.cteDmlSubquery);
                }
                SQLQueryRowsSourceModel source = body == null ? null : recognizer.collectQueryExpression(body);
                subqueries.add(SQLQueryRowsCteSubqueryModel.recognize(recognizer, cte, source));
            }
        }
        return new SQLQueryDmlWithModel(syntax, with, statement, subqueries);
    }

    @NotNull
    public SQLQueryModelContent getStatement() {
        return this.statement;
    }

    @NotNull
    @Override
    public List<SQLQueryDmlResultModel> getResultClauses() {
        return this.statement instanceof SQLQueryDmlResultModel.Provider provider ? provider.getResultClauses() : List.of();
    }

    @Override
    public void resolveObjectAndRowsReferences(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.recursiveCtes != null) {
            context = this.recursiveCtes.resolveRowSources(context, statistics);
        }
        // A nonrecursive CTE body can see preceding declarations, but not itself or later declarations.
        for (SQLQueryRowsCteSubqueryModel subquery : this.sequentialSubqueries) {
            subquery.resolveRowSources(context, statistics);
            if (subquery.subqueryName != null) {
                context = context.appendCteSources(List.of(Pair.of(subquery.subqueryName, subquery)));
            }
        }
        this.statementContext = context;
        this.statement.resolveObjectAndRowsReferences(context, statistics);
    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        if (this.recursiveCtes != null && !this.recursiveCtes.tryResolveValueRelations(context, statistics)) {
            return false;
        }
        for (SQLQueryRowsCteSubqueryModel subquery : this.sequentialSubqueries) {
            if (!subquery.tryResolveValueRelations(context, statistics)) {
                return false;
            }
        }
        SQLQueryRowsSourceContext scope = this.statementContext;
        return this.statement.tryResolveValueRelations(scope == null ? context : scope.makeEmptyTuple(), statistics);
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitDmlWith(this, arg);
    }
}
