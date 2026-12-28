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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer.TypeReference;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

public class SQLQueryValueArrayConstructorExpression extends SQLQueryValueFlattenedExpression {
    @Nullable
    private final SQLQuerySymbolEntry arrayKeyword;
    @Nullable
    private final TypeReference declaredType;

    public SQLQueryValueArrayConstructorExpression(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQuerySymbolEntry arrayKeyword,
        @NotNull List<SQLQueryValueExpression> elements
    ) {
        this(syntaxNode, arrayKeyword, elements, null);
    }

    public SQLQueryValueArrayConstructorExpression(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQuerySymbolEntry arrayKeyword,
        @NotNull List<SQLQueryValueExpression> elements,
        @Nullable TypeReference declaredType
    ) {
        super(syntaxNode, elements);
        this.arrayKeyword = arrayKeyword;
        this.declaredType = declaredType;
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.arrayKeyword != null && this.arrayKeyword.isNotClassified()) {
            this.arrayKeyword.getSymbol().setSymbolClass(SQLQuerySymbolClass.RESERVED);
        }
        if (this.declaredType != null) {
            return SQLQuerySemanticUtils.resolveTypeReference(context.getRowsSources(), statistics, this.declaredType);
        }
        return SQLQueryExprType.forSynthesizedArray(STMKnownRuleNames.ARRAY_TERM,
            this.arrayKeyword == null ? () -> SQLQuerySymbolClass.TYPE : this.arrayKeyword, this.inferElementType());
    }

    @NotNull
    private SQLQueryExprType inferElementType() {
        SQLQueryExprType elementType = null;
        for (SQLQueryValueExpression element : this.getOperands()) {
            if (element instanceof SQLQueryValueConstantExpression
                && STMKnownRuleNames.nullSpecification.equals(element.getSyntaxNode().getNodeName())) {
                continue;
            }
            SQLQueryExprType next = element.getValueType();
            if (next == SQLQueryExprType.UNKNOWN) {
                return SQLQueryExprType.UNKNOWN;
            }
            elementType = elementType == null ? next : SQLQueryExprType.tryCombineIfMatches(elementType, next);
            if (elementType == null) {
                return SQLQueryExprType.UNKNOWN;
            }
        }
        return elementType == null ? SQLQueryExprType.UNKNOWN : elementType;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueArrayConstructorExpr(this, arg);
    }
}
