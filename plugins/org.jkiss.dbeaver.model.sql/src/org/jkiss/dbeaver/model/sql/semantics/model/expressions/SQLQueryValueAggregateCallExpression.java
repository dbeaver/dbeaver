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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryComplexName;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

public class SQLQueryValueAggregateCallExpression extends SQLQueryValueFunctionExpression {

    public enum Quantifier {
        NONE, ALL, DISTINCT, UNIQUE
    }

    @NotNull
    private final Quantifier quantifier;
    private final boolean star;
    private final boolean unambiguousArgumentList;

    public SQLQueryValueAggregateCallExpression(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryComplexName procName,
        @NotNull List<SQLQueryValueExpression> operands,
        @NotNull List<SQLQueryValueExpression> modifiers,
        @NotNull Quantifier quantifier,
        boolean star,
        @Nullable SQLQueryLexicalScope operandScope
    ) {
        super(syntaxNode, procName, operands, modifiers, false, false, operandScope);
        this.quantifier = quantifier;
        this.star = star;
        // WITHIN GROUP can supply ordered-set inputs or only define ordering, depending on the callable.
        this.unambiguousArgumentList = this.getModifiers().stream()
            .noneMatch(modifier -> modifier.getSyntaxNode().getNodeName().equals(STMKnownRuleNames.withinGroupClause));
    }

    @NotNull
    public Quantifier getQuantifier() {
        return this.quantifier;
    }

    public boolean isStar() {
        return this.star;
    }

    @Override
    public boolean isAggregateCall() {
        return true;
    }

    @Override
    protected boolean hasUnambiguousArgumentList() {
        return this.unambiguousArgumentList && super.hasUnambiguousArgumentList();
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueAggregateCallExpr(this, arg);
    }
}
