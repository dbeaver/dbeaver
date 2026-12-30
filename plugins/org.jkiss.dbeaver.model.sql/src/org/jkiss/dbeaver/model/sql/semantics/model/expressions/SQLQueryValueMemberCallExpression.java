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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolByDbObjectDefinition;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSEntityMethod;
import org.jkiss.dbeaver.model.struct.DBSTypedObjectEx;

import java.util.List;

/** Call on a value, not a call to a schema-qualified routine. */
public final class SQLQueryValueMemberCallExpression extends SQLQueryValueFlattenedExpression {
    private static final Log log = Log.getLog(SQLQueryValueMemberCallExpression.class);

    @Nullable
    private final SQLQuerySymbolEntry member;

    public SQLQueryValueMemberCallExpression(
        @NotNull Interval range, @NotNull STMTreeNode syntax, @NotNull List<SQLQueryValueExpression> operands,
        @NotNull SQLQueryLexicalScope scope, @Nullable SQLQuerySymbolEntry member
    ) {
        super(range, syntax, operands, scope);
        this.member = member;
    }

    @NotNull
    public SQLQueryValueExpression getReceiver() {
        return this.operands.getFirst();
    }

    @Nullable
    public SQLQuerySymbolEntry getMember() {
        return this.member;
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.member == null || !statistics.useRealMetadata()) {
            return this.unresolved();
        }
        var source = this.getReceiver().getValueType().getTypedDbObject();
        DBSDataType type = source instanceof DBSDataType dataType ? dataType
            : source instanceof DBSTypedObjectEx typed ? typed.getDataType() : null;
        if (type == null) {
            return this.unresolved();
        }
        try {
            var monitor = statistics.getMonitor();
            var methods = type.getMethods(monitor);
            if (methods == null) {
                return this.unresolved();
            }
            var dialect = context.getRowsSources().getDialect();
            DBSEntityMethod match = null;
            for (DBSEntityMethod method : methods) {
                String name = SQLUtils.identifierToCanonicalForm(dialect, method.getName(), false, true);
                if (name.equals(this.member.getName())) {
                    if (match != null) {
                        // Do not guess which overload is applicable without a matching signature.
                        return this.unresolved();
                    }
                    match = method;
                }
            }
            if (match != null) {
                if (this.member.getSymbol().getSymbolClass() == SQLQuerySymbolClass.UNKNOWN) {
                    this.member.setDefinition(new SQLQuerySymbolByDbObjectDefinition(match, SQLQuerySymbolClass.FUNCTION));
                }
                var resultType = match.getResultType();
                if (resultType != null) {
                    return SQLQueryExprType.forTypedObject(monitor, resultType, SQLQuerySymbolClass.TYPE);
                }
            }
        } catch (DBException e) {
            log.debug(e);
        }
        return this.unresolved();
    }

    @NotNull
    private SQLQueryExprType unresolved() {
        if (this.member != null && this.member.getSymbol().getSymbolClass() == SQLQuerySymbolClass.UNKNOWN) {
            this.member.getSymbol().setSymbolClass(SQLQuerySymbolClass.FUNCTION);
        }
        return SQLQueryExprType.UNKNOWN;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueMemberCallExpr(this, arg);
    }
}
