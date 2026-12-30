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
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

/** Positional access to a tuple field, such as {@code records[1].2}. */
public final class SQLQueryValueTupleElementExpression extends SQLQueryValueExpression {
    private static final Log log = Log.getLog(SQLQueryValueTupleElementExpression.class);

    @NotNull
    private final SQLQueryValueExpression receiver;
    @NotNull
    private final String ordinal;

    public SQLQueryValueTupleElementExpression(
        @NotNull Interval range,
        @NotNull STMTreeNode syntax,
        @NotNull STMTreeNode step,
        @NotNull SQLQueryValueExpression receiver
    ) {
        super(range, syntax, receiver);
        this.receiver = receiver;
        this.ordinal = step.getTextContent().substring(1);
    }

    @NotNull
    @Override
    public String getExprContent() {
        STMTreeNode syntax = this.getSyntaxNode();
        int start = syntax.getRealInterval().a;
        Interval range = this.getInterval();
        return syntax.getTextContent().substring(range.a - start, range.b - start + 1);
    }

    @NotNull
    public SQLQueryValueExpression getReceiver() {
        return this.receiver;
    }

    @NotNull
    public String getOrdinal() {
        return this.ordinal;
    }

    @Override
    protected void resolveRowSourcesImpl(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        this.receiver.resolveRowSources(context, statistics);
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        try {
            int position = Integer.parseInt(this.ordinal);
            SQLQueryExprType receiverType = this.receiver.getValueType();
            var monitor = statistics.getMonitor();
            if (receiverType.getDataKind() == DBPDataKind.ARRAY) {
                SQLQueryExprType element = receiverType.findIndexedItemType(monitor, 1, null);
                SQLQueryExprType field = element == null ? null : element.getOrdinalMemberType(monitor, position);
                if (field != null) {
                    return SQLQueryExprType.forSynthesizedArray(field.getDisplayName() + "[]",
                        () -> SQLQuerySymbolClass.TYPE, field);
                }
            } else {
                SQLQueryExprType field = receiverType.getOrdinalMemberType(monitor, position);
                if (field != null) {
                    return field;
                }
            }
        } catch (NumberFormatException ignored) {
            // An ordinal larger than any possible field count cannot resolve.
        } catch (DBException e) {
            log.debug(e);
        }
        return SQLQueryExprType.UNKNOWN;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueTupleElementExpr(this, arg);
    }
}
