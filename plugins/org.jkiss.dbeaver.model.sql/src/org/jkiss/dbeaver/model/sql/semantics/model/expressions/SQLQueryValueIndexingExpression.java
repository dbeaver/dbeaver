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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Describes arrays
 */
public class SQLQueryValueIndexingExpression extends SQLQueryValueExpression {

    private static final Log log = Log.getLog(SQLQueryValueIndexingExpression.class);

    @NotNull
    private final SQLQueryValueExpression owner;
    @NotNull
    private final List<IndexStep> steps;
    @NotNull
    private final List<SQLQueryValueExpression> operands;

    public record IndexStep(
        boolean slice,
        @Nullable SQLQueryValueExpression indexOrLowerBound,
        @Nullable SQLQueryValueExpression upperBound
    ) {
    }
    
    public SQLQueryValueIndexingExpression(
        @NotNull Interval region,
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryValueExpression owner,
        @NotNull List<IndexStep> steps
    ) {
        this(region, syntaxNode, owner, steps, collectOperands(owner, steps));
    }

    private SQLQueryValueIndexingExpression(
        @NotNull Interval region,
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryValueExpression owner,
        @NotNull List<IndexStep> steps,
        @NotNull List<SQLQueryValueExpression> operands
    ) {
        super(region, syntaxNode, operands.toArray(SQLQueryValueExpression[]::new));
        this.owner = owner;
        this.steps = List.copyOf(steps);
        this.operands = operands;
    }

    @NotNull
    private static List<SQLQueryValueExpression> collectOperands(
        @NotNull SQLQueryValueExpression owner,
        @NotNull List<IndexStep> steps
    ) {
        List<SQLQueryValueExpression> operands = new ArrayList<>();
        operands.add(owner);
        for (IndexStep step : steps) {
            if (step.indexOrLowerBound() != null) {
                operands.add(step.indexOrLowerBound());
            }
            if (step.upperBound() != null) {
                operands.add(step.upperBound());
            }
        }
        return List.copyOf(operands);
    }

    @NotNull
    public List<SQLQueryValueExpression> getOperands() {
        return this.operands;
    }

    @NotNull
    public SQLQueryValueExpression getMemberOwner() {
        return this.owner;
    }

    @Override
    protected void resolveRowSourcesImpl(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        for (SQLQueryValueExpression operand : this.operands) {
            operand.resolveRowSources(context, statistics);
        }
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.resolveTypeImpl(statistics);
        return this.type;
    }

    private void resolveTypeImpl(@NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryExprType type = this.owner.getValueType();
        boolean[] slicingDepthSpec = new boolean[this.steps.size()];
        for (int i = 0; i < slicingDepthSpec.length; i++) {
            slicingDepthSpec[i] = this.steps.get(i).slice();
        }
        try {
            type = type.findIndexedItemType(statistics.getMonitor(), slicingDepthSpec.length, slicingDepthSpec);
        } catch (DBException e) {
            // TODO statistics.appendError(null, null);
            log.debug(e);
            type = null;
        }

        this.type = type != null ? type : SQLQueryExprType.UNKNOWN;
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueIndexingExpr(this, arg);
    }
    
}
