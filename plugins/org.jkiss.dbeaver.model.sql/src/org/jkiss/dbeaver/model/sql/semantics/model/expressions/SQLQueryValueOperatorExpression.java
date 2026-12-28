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

import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;

import java.sql.Types;
import java.util.List;
import java.util.Objects;

/** An operator or predicate with a recognized result type. */
public class SQLQueryValueOperatorExpression extends SQLQueryValueFlattenedExpression {
    public enum Kind {
        PREDICATE, NUMERIC, CONCATENATION, CONDITIONAL, COLLATION, TIME_ZONE, DISTANCE, FULL_TEXT_MATCH, CONNECT_BY_ROOT,
        PRIOR, POSTGRESQL_SHIFT
    }

    private enum PostgreSQLShiftOperand {
        INTEGER, BIT_STRING, OTHER
    }

    @NotNull
    private final Kind kind;
    @Nullable
    private final STMTreeNode operator;

    public SQLQueryValueOperatorExpression(
        @NotNull Interval range,
        @NotNull STMTreeNode syntaxNode,
        @NotNull List<SQLQueryValueExpression> operands,
        @NotNull Kind kind,
        @Nullable STMTreeNode operator
    ) {
        super(range, syntaxNode, operands, null);
        this.kind = kind;
        this.operator = operator;
    }

    @NotNull
    public Kind getKind() {
        return this.kind;
    }

    @Nullable
    public STMTreeNode getOperator() {
        return this.operator;
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        return switch (this.kind) {
            case PREDICATE -> SQLQueryExprType.BOOLEAN;
            case DISTANCE, FULL_TEXT_MATCH -> SQLQueryExprType.NUMERIC;
            case NUMERIC -> this.operands.stream().allMatch(e -> e.getValueType().getDataKind() == DBPDataKind.NUMERIC)
                ? SQLQueryExprType.NUMERIC : SQLQueryExprType.UNKNOWN;
            case CONCATENATION -> this.operands.stream().allMatch(e -> e.getValueType().getDataKind() == DBPDataKind.STRING)
                ? SQLQueryExprType.STRING : SQLQueryExprType.UNKNOWN;
            case CONDITIONAL -> Objects.requireNonNullElse(
                SQLQueryExprType.tryCombineIfMatches(this.operands.get(1).getValueType(), this.operands.get(2).getValueType()),
                SQLQueryExprType.UNKNOWN
            );
            case COLLATION, CONNECT_BY_ROOT, PRIOR -> this.operands.getFirst().getValueType();
            case POSTGRESQL_SHIFT -> this.resolvePostgreSQLShiftType(context);
            case TIME_ZONE -> this.operands.size() > 1
                && this.operands.getFirst().getValueType().getDataKind() == DBPDataKind.DATETIME
                    ? SQLQueryExprType.DATETIME : SQLQueryExprType.UNKNOWN;
        };
    }

    @NotNull
    private SQLQueryExprType resolvePostgreSQLShiftType(@NotNull SQLQueryRowsDataContext context) {
        // The script dialect is available even when connection metadata is not.
        if (!context.getConnection().dialect.getDialectFeatures().supportsPostgreSQLSymbolicOperators()) {
            return SQLQueryExprType.UNKNOWN;
        }
        PostgreSQLShiftOperand leftKind = classifyPostgreSQLShiftOperand(this.operands.getFirst());
        PostgreSQLShiftOperand rightKind = classifyPostgreSQLShiftOperand(this.operands.getLast());
        if (rightKind == PostgreSQLShiftOperand.INTEGER) {
            return switch (leftKind) {
                case INTEGER -> SQLQueryExprType.NUMERIC;
                case BIT_STRING -> SQLQueryExprType.forPredefined(DBPDataKind.BINARY);
                default -> SQLQueryExprType.UNKNOWN;
            };
        }
        return SQLQueryExprType.UNKNOWN;
    }

    @NotNull
    private static PostgreSQLShiftOperand classifyPostgreSQLShiftOperand(@NotNull SQLQueryValueExpression operand) {
        SQLQueryExprType type = operand.getValueType();
        // Casts and column references have already resolved their types through the connection.
        // A broad kind alone cannot distinguish integers from decimals, or bit strings from byte arrays.
        DBSTypedObject typedObject = type.getTypedDbObject();
        if (typedObject != null) {
            return switch (typedObject.getTypeID()) {
                case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT ->
                    typedObject.getDataKind() == DBPDataKind.NUMERIC ? PostgreSQLShiftOperand.INTEGER : PostgreSQLShiftOperand.OTHER;
                case Types.BIT -> PostgreSQLShiftOperand.BIT_STRING;
                default -> PostgreSQLShiftOperand.OTHER;
            };
        }
        if (operand instanceof SQLQueryValueConstantExpression constant) {
            STMTreeNode literal = constant.getSyntaxNode().findFirstNonErrorChild();
            if (literal != null && literal.getPayload() instanceof Token token
                && (token.getType() == SQLStandardLexer.BitStringLiteral || token.getType() == SQLStandardLexer.HexStringLiteral)) {
                return PostgreSQLShiftOperand.BIT_STRING;
            }
            if (type == SQLQueryExprType.NUMERIC && constant.getValueString().chars().allMatch(Character::isDigit)) {
                return PostgreSQLShiftOperand.INTEGER;
            }
        }
        if (operand instanceof SQLQueryValueOperatorExpression operation) {
            if (operation.kind == Kind.POSTGRESQL_SHIFT) {
                return switch (type.getDataKind()) {
                    case NUMERIC -> PostgreSQLShiftOperand.INTEGER;
                    case BINARY -> PostgreSQLShiftOperand.BIT_STRING;
                    default -> PostgreSQLShiftOperand.OTHER;
                };
            }
            if (operation.kind == Kind.NUMERIC && operation.operands.size() == 1 && operation.operator != null
                && ("+".equals(operation.operator.getTextContent()) || "-".equals(operation.operator.getTextContent()))
                && classifyPostgreSQLShiftOperand(operation.operands.getFirst()) == PostgreSQLShiftOperand.INTEGER) {
                return PostgreSQLShiftOperand.INTEGER;
            }
        }
        return PostgreSQLShiftOperand.OTHER;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueOperatorExpr(this, arg);
    }
}
