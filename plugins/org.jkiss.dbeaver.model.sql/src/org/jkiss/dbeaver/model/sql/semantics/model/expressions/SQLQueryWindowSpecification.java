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

/** A written window specification or reference, with its local value operands. */
public class SQLQueryWindowSpecification extends SQLQueryValueFlattenedExpression {

    @Nullable
    private final STMTreeNode declarationName;
    @Nullable
    private final STMTreeNode directReference;
    @Nullable
    private final STMTreeNode baseReference;

    public SQLQueryWindowSpecification(
        @NotNull STMTreeNode syntax,
        @Nullable STMTreeNode declarationName,
        @Nullable STMTreeNode directReference,
        @Nullable STMTreeNode baseReference,
        @NotNull List<SQLQueryValueExpression> operands,
        @Nullable SQLQueryLexicalScope operandScope
    ) {
        super(syntax, operands, operandScope);
        this.declarationName = declarationName;
        this.directReference = directReference;
        this.baseReference = baseReference;
    }

    // TODO Bind direct and base references to query-local WINDOW declarations and resolve inheritance.
    // Window names are not column references; only the written value operands use the input context.
    @Nullable
    public STMTreeNode getDeclarationName() {
        return this.declarationName;
    }

    @Nullable
    public STMTreeNode getDirectReference() {
        return this.directReference;
    }

    @Nullable
    public STMTreeNode getBaseReference() {
        return this.baseReference;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueWindowSpecification(this, arg);
    }
}
