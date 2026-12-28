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
package org.jkiss.dbeaver.model.sql.semantics.model.expressions;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryLocalVariableInfo;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryLocalVariablesContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

public final class SQLQueryValueLambdaExpression extends SQLQueryValueFlattenedExpression {
    @NotNull
    private final List<SQLQueryLocalVariableInfo> parameters;
    @Nullable
    private final SQLQueryValueExpression body;

    public SQLQueryValueLambdaExpression(
        @NotNull STMTreeNode node,
        @NotNull SQLQueryLexicalScope scope,
        @NotNull List<SQLQuerySymbolEntry> parameters,
        @Nullable SQLQueryValueExpression body
    ) {
        super(node, body == null ? List.of() : List.of(body), scope);
        this.body = body;
        this.parameters = parameters.stream().map(parameter -> new SQLQueryLocalVariableInfo(
            parameter, SQLDialectFeatures.LocalVariableKind.VALUE, SQLQueryExprType.UNKNOWN, null, true, true
        )).toList();
    }

    @Override
    protected void resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        super.resolveRowSourcesImpl(this.withParameters(context), statistics);
    }

    @NotNull
    private SQLQueryRowsSourceContext withParameters(@NotNull SQLQueryRowsSourceContext context) {
        SQLQueryLocalVariablesContext locals = context.getLocalVariables().withNestedBlock();
        for (SQLQueryLocalVariableInfo binding : this.parameters) {
            SQLQuerySymbolEntry parameter = binding.declaration();
            if (parameter.isNotClassified()) {
                parameter.setDefinition(binding);
            }
            locals = locals.withLocalVariable(binding);
        }
        return context.withLocalVariables(locals);
    }

    @NotNull
    private SQLQueryRowsDataContext withParameters(@NotNull SQLQueryRowsDataContext context) {
        return new SQLQueryRowsDataContext(
            this.withParameters(context.getRowsSources()), context.getColumnsList(), context.getPseudoColumnsList(), context.getJoinInfo()
        );
    }

    boolean tryResolveBody(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRowsDataContext queryInput,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext bodyContext = this.withParameters(context);
        this.setOperandScopesOrigin(bodyContext);
        return this.body == null || this.body.tryResolveContextAwareValueRelations(
            bodyContext, context == queryInput ? bodyContext : this.withParameters(queryInput), statistics
        );
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueLambdaExpr(this, arg);
    }
}
