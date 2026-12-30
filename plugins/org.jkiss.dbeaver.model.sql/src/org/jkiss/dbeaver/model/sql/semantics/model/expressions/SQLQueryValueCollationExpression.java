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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSCollationProvider;

/** Collation syntax belongs to a value, but its name is not a column reference. */
public final class SQLQueryValueCollationExpression extends SQLQueryValueExpression {
    @NotNull
    private final SQLQueryValueExpression operand;

    @Nullable
    private final STMTreeNode collationName;

    public SQLQueryValueCollationExpression(
        @NotNull Interval range, @NotNull STMTreeNode syntax, @NotNull SQLQueryValueExpression operand
    ) {
        super(range, syntax, operand);
        this.operand = operand;
        this.collationName = syntax.findFirstChildOfName(STMKnownRuleNames.qualifiedName);
    }

    @NotNull
    public SQLQueryValueExpression getOperand() {
        return this.operand;
    }

    @Nullable
    public STMTreeNode getCollationName() {
        return this.collationName;
    }

    @Override
    protected void resolveRowSourcesImpl(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        this.operand.resolveRowSources(context, statistics);
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        // The current provider interface looks up single names in the active catalog, not schema-qualified collations.
        if (this.collationName != null && !this.collationName.hasErrorChildren()
            && this.collationName.getChildCount() == 1 && statistics.useRealMetadata()) {
            var executionContext = statistics.getExecutionContext();
            var defaults = executionContext == null ? null : executionContext.getContextDefaults();
            if (defaults != null && defaults.getDefaultCatalog() instanceof DBSCollationProvider provider) {
                String rawName = this.collationName.getTextContent();
                String name = context.getRowsSources().getDialect().getUnquotedIdentifier(rawName);
                if (!rawName.equalsIgnoreCase("DATABASE_DEFAULT") && !provider.isCollationSupported(statistics.getMonitor(), name)) {
                    statistics.appendError(this.collationName, "Unknown collation " + rawName);
                }
            }
        }
        return this.operand.getValueType();
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueCollationExpr(this, arg);
    }
}
