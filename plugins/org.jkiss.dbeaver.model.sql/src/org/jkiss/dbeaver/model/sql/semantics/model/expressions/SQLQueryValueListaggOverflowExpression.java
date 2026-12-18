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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

public class SQLQueryValueListaggOverflowExpression extends SQLQueryValueFlattenedExpression {

    public enum Mode {
        ERROR, TRUNCATE
    }

    public enum CountMode {
        OMITTED, WITH_COUNT, WITHOUT_COUNT
    }

    @NotNull
    private final Mode mode;
    @NotNull
    private final CountMode countMode;
    @Nullable
    private final SQLQueryValueExpression filler;

    public SQLQueryValueListaggOverflowExpression(
        @NotNull STMTreeNode syntaxNode,
        @NotNull Mode mode,
        @NotNull CountMode countMode,
        @Nullable SQLQueryValueExpression filler,
        @NotNull SQLQueryLexicalScope operandScope
    ) {
        super(syntaxNode, filler == null ? List.of() : List.of(filler), operandScope);
        this.mode = mode;
        this.countMode = countMode;
        this.filler = filler;
    }

    @NotNull
    public Mode getMode() {
        return this.mode;
    }

    @NotNull
    public CountMode getCountMode() {
        return this.countMode;
    }

    @Nullable
    public SQLQueryValueExpression getFiller() {
        return this.filler;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueListaggOverflowExpr(this, arg);
    }
}
