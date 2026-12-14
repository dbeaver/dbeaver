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
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultPseudoColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;

/** A dialect-known scalar value, such as a special register. */
public class SQLQueryValueKnownValueExpression extends SQLQueryValueExpression {
    @NotNull
    private final SQLQuerySymbolEntry name;
    @Nullable
    private final SQLStandardParser.DialectKnownValuePrecisionContext precision;
    @Nullable
    private final SQLDialectFeatures.ValuePrecision precisionPolicy;

    public SQLQueryValueKnownValueExpression(
        @NotNull SQLStandardParser.DialectKnownValueContext syntax,
        @NotNull SQLQuerySymbolEntry name
    ) {
        super(syntax);
        this.name = name;
        this.precision = syntax.dialectKnownValuePrecision();
        this.precisionPolicy = syntax.value.precision();
    }

    private static void validatePrecision(
        @NotNull SQLStandardParser.DialectKnownValuePrecisionContext precision,
        @Nullable SQLDialectFeatures.ValuePrecision policy,
        @NotNull SQLQueryRecognitionContext recognitionContext
    ) {
        if (policy == null) {
            recognitionContext.appendError(precision, "This special register does not accept a precision suffix");
        } else if (precision.UnsignedInteger() != null) {
            if (!isPrecisionInRange(precision.UnsignedInteger().getText(), policy)) {
                recognitionContext.appendError(precision, "Precision must be between " + policy.min() + " and " + policy.max());
            }
        } else if (!precision.anyValue().isEmpty() || !policy.allowsEmpty()) {
            recognitionContext.appendError(precision, "Precision must be an unsigned integer literal");
        }
    }

    private static boolean isPrecisionInRange(@NotNull String text, @NotNull SQLDialectFeatures.ValuePrecision policy) {
        try {
            int value = Integer.parseInt(text);
            return value >= policy.min() && value <= policy.max();
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Override
    protected void resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.precision != null) {
            validatePrecision(this.precision, this.precisionPolicy, statistics);
        }
        SQLQueryResultPseudoColumn definition = context.getConnection().resolveGlobalPseudoColumn(this.name.getName());
        if (definition == null) {
            return SQLQueryExprType.UNKNOWN;
        } else {
            if (this.name.getDefinition() != definition) {
                this.name.setDefinition(definition);
            }
            return definition.type;
        }
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitValueKnownValueExpr(this, arg);
    }
}
