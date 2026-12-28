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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbol;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.*;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.utils.ListNode;

public abstract class SQLQueryValueExpression extends SQLQueryNodeModel {

    @NotNull
    protected SQLQueryExprType type = SQLQueryExprType.UNKNOWN;
    @Nullable
    private final SQLQueryLexicalScope operandScope;

    public SQLQueryValueExpression(@NotNull STMTreeNode syntaxNode, @Nullable SQLQueryNodeModel ... subnodes) {
        this(syntaxNode.getRealInterval(), syntaxNode, subnodes);
    }

    public SQLQueryValueExpression(@NotNull Interval region, STMTreeNode syntaxNode, @Nullable SQLQueryNodeModel ... subnodes) {
        this(region, syntaxNode, null, subnodes);
    }

    protected SQLQueryValueExpression(
        @NotNull Interval region,
        @Nullable STMTreeNode syntaxNode,
        @Nullable SQLQueryLexicalScope operandScope,
        @Nullable SQLQueryNodeModel[] subnodes
    ) {
        super(region, syntaxNode, subnodes);
        this.operandScope = operandScope;
        if (operandScope != null) {
            this.registerLexicalScope(operandScope);
        }
    }

    @NotNull
    public String getExprContent() {
        return this.getSyntaxNode().getTextContent();
    }
    
    @NotNull
    public final SQLQueryExprType getValueType() {
        return type;
    }

    public boolean isAggregateCall() {
        return false;
    }

    @Nullable
    public SQLQuerySymbol getColumnNameIfTrivialExpression() {
        return null;
    }

    @Nullable
    public SQLQueryResultColumn getColumnIfTrivialExpression() {
        return null;
    }

    /**
     * Propagate information about available tables down the model and about actually referenced tables back up
     */
    public final void resolveRowSources(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.resolveRowSourcesImpl(context, statistics);
    }

    protected abstract void resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    );

    /**
     * Propagate information about values and row tuples across the query model
     */
    public final boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        return this.tryResolveContextAwareValueRelations(context, context, statistics);
    }

    /**
     * Resolve a clause that can see projection aliases while keeping aggregate and window operands in the query input.
     */
    public final boolean tryResolveContextAwareValueRelations(
        @NotNull SQLQueryRowsDataContext clauseContext,
        @NotNull SQLQueryRowsDataContext queryInput,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        var monitor = statistics.getMonitor();
        ListNode<SQLQueryValueExpression> stack = ListNode.of(this);
        while (stack != null && !monitor.isCanceled()) {
            SQLQueryValueExpression node = stack.data;
            if (node == null) {
                // Ordinary clause operands have already been visited.
                stack = stack.next;
                stack.data.resolveValueInScope(clauseContext, clauseContext, statistics);
                stack = stack.next;
                continue;
            }

            var children = node.getSubnodes();
            boolean aggregate = node.isAggregateCall();
            if (node instanceof SQLQueryValueLambdaExpression lambda) {
                if (!lambda.tryResolveBody(clauseContext, queryInput, statistics)) {
                    return false;
                }
                stack = stack.next;
            } else if (clauseContext != queryInput && (aggregate || node instanceof SQLQueryValueWindowExpression)) {
                // Switch before visiting the operands, so nothing is resolved twice.
                if (children != null) {
                    for (int i = children.size() - 1; i >= 0; i--) {
                        if (children.get(i) instanceof SQLQueryValueExpression child
                            && !child.tryResolveValueRelations(queryInput, statistics)) {
                            return false;
                        }
                    }
                }
                if (monitor.isCanceled()) {
                    return false;
                }
                node.resolveValueInScope(clauseContext, aggregate ? queryInput : clauseContext, statistics);
                stack = stack.next;
            } else if (children == null) {
                node.resolveValueInScope(clauseContext, clauseContext, statistics);
                stack = stack.next;
            } else {
                stack = ListNode.push(stack, null);
                for (SQLQueryNodeModel child : children) {
                    if (child instanceof SQLQueryValueExpression value) {
                        stack = ListNode.push(stack, value);
                    }
                }
            }
        }
        return stack == null && !monitor.isCanceled();
    }

    private void resolveValueInScope(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRowsDataContext operandContext,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.setOperandScopesOrigin(operandContext);
        this.resolveValueType(context, statistics);
    }

    protected void setOperandScopesOrigin(@NotNull SQLQueryRowsDataContext context) {
        if (this.operandScope != null) {
            this.operandScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context));
        }
    }

    /**
     * Propagate information about scalar values the query model
     */
    public final void resolveValueType(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        this.type = this.resolveValueTypeImpl(context, statistics);
    }

    @NotNull
    protected abstract SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    );
}

