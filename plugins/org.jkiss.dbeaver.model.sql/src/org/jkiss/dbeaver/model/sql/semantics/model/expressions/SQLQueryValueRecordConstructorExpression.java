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
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class SQLQueryValueRecordConstructorExpression extends SQLQueryValueFlattenedExpression {
    public enum Kind {
        ROW, STRUCT, MAP
    }

    @NotNull
    private final Kind kind;
    @Nullable
    private final SQLQuerySymbolEntry keyword;
    @NotNull
    private final Map<Integer, SQLQuerySymbolEntry> labels;
    @Nullable
    private final TypeReference declaredType;

    public SQLQueryValueRecordConstructorExpression(
        @NotNull STMTreeNode syntaxNode,
        @NotNull Kind kind,
        @Nullable SQLQuerySymbolEntry keyword,
        @NotNull List<SQLQueryValueExpression> operands,
        @NotNull Map<Integer, SQLQuerySymbolEntry> labels,
        @Nullable TypeReference declaredType
    ) {
        super(syntaxNode, operands);
        this.kind = kind;
        this.keyword = keyword;
        this.labels = Map.copyOf(labels);
        this.declaredType = declaredType;
    }

    @NotNull
    public Kind getKind() {
        return this.kind;
    }

    @Nullable
    public SQLQuerySymbolEntry getLabel(int operandIndex) {
        return this.declaredType == null
            ? this.labels.get(operandIndex)
            : operandIndex >= 0 && operandIndex < this.declaredType.fields().size()
                ? this.declaredType.fields().get(operandIndex).name() : null;
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.keyword != null && this.keyword.isNotClassified()) {
            this.keyword.getSymbol().setSymbolClass(SQLQuerySymbolClass.RESERVED);
        }
        if (this.declaredType != null) {
            return SQLQuerySemanticUtils.resolveTypeReference(context.getRowsSources(), statistics, this.declaredType);
        }
        if (this.kind == Kind.MAP) {
            return SQLQueryExprType.forExplicitTypeRef(this.kind.name());
        }
        var dialect = context.getRowsSources().getDialect();
        List<SQLQueryExprType.ConstructorMember> members = new ArrayList<>(this.operands.size());
        for (int i = 0; i < this.operands.size(); i++) {
            SQLQuerySymbolEntry label = this.labels.get(i);
            if (label != null && label.isNotClassified()) {
                label.getSymbol().setSymbolClass(SQLQuerySymbolClass.COMPOSITE_FIELD);
            }
            members.add(new SQLQueryExprType.ConstructorMember(
                label == null ? null : label.getName(), this.operands.get(i).getValueType()));
        }
        return SQLQueryExprType.forSynthesizedComposite(this.kind.name(), dialect, () -> SQLQuerySymbolClass.TYPE, members);
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueRecordConstructorExpr(this, arg);
    }
}
