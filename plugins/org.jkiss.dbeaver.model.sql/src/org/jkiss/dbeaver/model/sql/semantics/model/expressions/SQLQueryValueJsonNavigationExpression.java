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

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

/** JSON navigation is not SQL member access: a bare colon key is not a column reference. */
public final class SQLQueryValueJsonNavigationExpression extends SQLQueryValueFlattenedExpression {
    @NotNull
    private final String operator;
    @Nullable
    private final STMTreeNode literalKey;

    private SQLQueryValueJsonNavigationExpression(
        @NotNull Interval range, @NotNull STMTreeNode syntax, @NotNull SQLQueryValueExpression owner,
        @NotNull String operator, @Nullable STMTreeNode literalKey, @Nullable SQLQueryValueExpression operand,
        @Nullable SQLQueryLexicalScope operandScope
    ) {
        super(range, syntax, operand == null ? List.of(owner) : List.of(owner, operand), operandScope);
        this.operator = operator;
        this.literalKey = literalKey;
    }

    @NotNull
    public static SQLQueryValueJsonNavigationExpression recognize(
        @NotNull Interval range, @NotNull STMTreeNode syntax, @NotNull SQLQueryValueExpression owner,
        @NotNull SQLQueryModelRecognizer recognizer, @Nullable SQLQueryLexicalScope scope
    ) {
        STMTreeNode op = syntax.findFirstNonErrorChild();
        String operator = op == null ? "" : op.getTextContent();
        STMTreeNode operand = syntax.findLastNonErrorChild();
        if (operand == op) {
            operand = null;
        }
        if (operand != null && operand.getNodeKindId() == SQLStandardParser.RULE_colonExpressionOperand) {
            try (var holder = recognizer.openScope()) {
                Interval keyRange = operand.getRealInterval();
                holder.lexicalScope.setInterval(new Interval(keyRange.a + 1, keyRange.b));
                STMTreeNode value = operand.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                return new SQLQueryValueJsonNavigationExpression(range, syntax, owner, operator, null,
                    value == null ? null : recognizer.collectExpressionOperand(value, holder.lexicalScope), holder.lexicalScope);
            }
        }
        boolean literal = ":".equals(operator) && operand != null && operand.getNodeKindId() == SQLStandardParser.RULE_identifier;
        return new SQLQueryValueJsonNavigationExpression(range, syntax, owner, operator, literal ? operand : null,
            operand == null || literal ? null : recognizer.collectExpressionOperand(operand, scope), null);
    }

    @NotNull
    public String getOperator() {
        return this.operator;
    }

    @Nullable
    public STMTreeNode getLiteralKey() {
        return this.literalKey;
    }

    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        // Operators such as ->> can be overloaded. Infer a result only for a known JSON receiver.
        SQLQueryExprType ownerType = this.operands.getFirst().getValueType();
        String name = ownerType.getDisplayName();
        if (!"JSON".equalsIgnoreCase(name) && !"JSONB".equalsIgnoreCase(name)) {
            return SQLQueryExprType.UNKNOWN;
        }
        return switch (this.operator) {
            case "->>", "#>>" -> SQLQueryExprType.STRING;
            case "->", "#>" -> ownerType;
            default -> SQLQueryExprType.UNKNOWN;
        };
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueJsonNavigationExpr(this, arg);
    }
}
