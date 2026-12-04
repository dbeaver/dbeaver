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
package org.jkiss.dbeaver.model.sql.semantics.model.select;

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

public final class SQLQueryRowsProjectionDistinctModel extends SQLQueryNodeModel {

    private record KeyEntry(@NotNull SQLQueryValueExpression expression, boolean bareColumn) {
    }

    @NotNull
    private final List<KeyEntry> keys;
    @NotNull
    private final List<SQLQueryValueExpression> keyExpressions;
    @NotNull
    private final SQLQueryLexicalScope scope;

    private SQLQueryRowsProjectionDistinctModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull List<KeyEntry> keys,
        @NotNull List<SQLQueryValueExpression> keyExpressions,
        @NotNull SQLQueryLexicalScope scope
    ) {
        super(syntaxNode.getRealInterval(), syntaxNode, keyExpressions.toArray(SQLQueryValueExpression[]::new));
        this.keys = List.copyOf(keys);
        this.keyExpressions = List.copyOf(keyExpressions);
        this.scope = scope;
        this.registerLexicalScope(scope);
    }

    @NotNull
    public List<SQLQueryValueExpression> getKeyExpressions() {
        return this.keyExpressions;
    }

    @NotNull
    static SQLQueryRowsProjectionDistinctModel recognize(@NotNull STMTreeNode syntaxNode, @NotNull SQLQueryModelRecognizer recognizer) {
        try (SQLQueryModelRecognizer.LexicalScopeHolder holder = recognizer.openScope()) {
            List<KeyEntry> keys = new ArrayList<>();
            List<SQLQueryValueExpression> keyExpressions = new ArrayList<>();
            for (STMTreeNode keyNode : syntaxNode.findNonErrorChildren()) {
                if (keyNode.getNodeKindId() == SQLStandardParser.RULE_distinctOnExpression) {
                    STMTreeNode expressionNode = keyNode.findFirstNonErrorChild();
                    if (expressionNode != null) {
                        SQLQueryValueExpression expression = recognizer.collectValueExpression(expressionNode, holder.lexicalScope);
                        keys.add(new KeyEntry(expression, isBareColumn(keyNode, expression)));
                        keyExpressions.add(expression);
                    }
                }
            }
            STMTreeNode leftParen = syntaxNode.findFirstChildOfName(STMKnownRuleNames.LEFT_PAREN_TERM);
            int end = syntaxNode.getRealInterval().b;
            int start = leftParen == null ? end + 1 : leftParen.getRealInterval().b + 1;
            holder.lexicalScope.setInterval(Interval.of(start, end));
            return new SQLQueryRowsProjectionDistinctModel(syntaxNode, keys, keyExpressions, holder.lexicalScope);
        }
    }

    private static boolean isBareColumn(@NotNull STMTreeNode key, @NotNull SQLQueryValueExpression expression) {
        if (expression instanceof SQLQueryValueReferenceExpression reference) {
            var name = reference.getName();
            // Recognition can unwrap a reference; compare against the full key instead of the resulting model's interval.
            return name != null && name.parts.size() == 1 && name.invalidPartsCount == 0 && name.endingPeriodNode == null
                && key.getRealInterval().equals(name.parts.getFirst().getSyntaxNode().getRealInterval());
        }
        return false;
    }

    void resolveRowSources(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        for (KeyEntry key : this.keys) {
            key.expression().resolveRowSources(context, statistics);
        }
    }

    boolean tryResolveKeys(
        @NotNull SQLQueryRowsDataContext input,
        @NotNull SQLQueryRowsDataContext projected,
        boolean aliasesVisible,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext bareKeyContext = aliasesVisible ? projected.combine(input) : input;
        for (KeyEntry key : this.keys) {
            if (!key.expression().tryResolveValueRelations(key.bareColumn() ? bareKeyContext : input, statistics)) {
                return false;
            }
        }
        // Use the widest valid completion context because a key may still be incomplete.
        this.scope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(bareKeyContext));
        return true;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitRowsProjectionDistinct(this, arg);
    }
}
