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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbol;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;
import java.util.stream.Stream;

public class SQLQueryValueWindowExpression extends SQLQueryValueExpression {

    public enum From {
        FIRST, LAST
    }

    @NotNull
    private final SQLQueryValueFunctionExpression call;
    @NotNull
    private final List<SQLQueryValueExpression> modifiers;
    @Nullable
    private final From from;

    public SQLQueryValueWindowExpression(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryValueFunctionExpression call,
        @NotNull List<SQLQueryValueExpression> modifiers
    ) {
        this(syntaxNode, call, modifiers, null);
    }

    public SQLQueryValueWindowExpression(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryValueFunctionExpression call,
        @NotNull List<SQLQueryValueExpression> modifiers,
        @Nullable From from
    ) {
        super(syntaxNode, Stream.concat(Stream.of(call), modifiers.stream()).toArray(SQLQueryValueExpression[]::new));
        this.call = call;
        this.modifiers = List.copyOf(modifiers);
        this.from = from;
    }

    @NotNull
    public SQLQueryValueFunctionExpression getCall() {
        return this.call;
    }

    @NotNull
    public List<SQLQueryValueExpression> getModifiers() {
        return this.modifiers;
    }

    @Nullable
    public From getFrom() {
        return this.from;
    }

    @Nullable
    @Override
    public SQLQuerySymbolClass getAssociatedSymbolClass() {
        return this.call.getAssociatedSymbolClass();
    }

    @Nullable
    @Override
    public SQLQuerySymbol getColumnNameIfTrivialExpression() {
        return this.call.getColumnNameIfTrivialExpression();
    }

    @Override
    protected void resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.call.resolveRowSources(context, statistics);
        for (SQLQueryValueExpression modifier : this.modifiers) {
            modifier.resolveRowSources(context, statistics);
        }
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        return this.call.getValueType();
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueWindowExpr(this, arg);
    }
}
