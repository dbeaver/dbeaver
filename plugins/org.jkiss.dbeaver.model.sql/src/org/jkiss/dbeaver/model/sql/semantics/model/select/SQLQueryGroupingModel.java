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

import org.antlr.v4.runtime.Token;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFlattenedExpression;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Preserves the written grouping structure and the value expressions within it.
 */
public final class SQLQueryGroupingModel extends SQLQueryValueFlattenedExpression {

    public enum Kind {
        CLAUSE, ALL, GROUPING_SETS, ROLLUP, CUBE, SET
    }

    @NotNull
    private final Kind kind;
    private final boolean distinct;

    private SQLQueryGroupingModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull Kind kind,
        @NotNull List<SQLQueryValueExpression> operands,
        boolean distinct
    ) {
        super(syntaxNode, List.copyOf(operands));
        this.kind = kind;
        this.distinct = distinct;
    }

    @NotNull
    public Kind getKind() {
        return this.kind;
    }

    public boolean isDistinct() {
        return this.distinct;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitValueGroupingExpr(this, arg);
    }

    @NotNull
    static SQLQueryGroupingModel recognize(
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryLexicalScope scope,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        Kind kind = switch (syntaxNode.getNodeKindId()) {
            case SQLStandardParser.RULE_groupByClause ->
                syntaxNode.findFirstChildOfName(STMKnownRuleNames.groupByAll) == null ? Kind.CLAUSE : Kind.ALL;
            case SQLStandardParser.RULE_groupingSets -> Kind.GROUPING_SETS;
            case SQLStandardParser.RULE_rollup -> Kind.ROLLUP;
            case SQLStandardParser.RULE_cube -> Kind.CUBE;
            case SQLStandardParser.RULE_groupingSet -> Kind.SET;
            default -> throw new IllegalArgumentException("Unrecognized grouping element: " + syntaxNode.getNodeName());
        };
        List<SQLQueryValueExpression> operands = new ArrayList<>();
        if (kind != Kind.SET) {
            STMTreeNode list = syntaxNode.findFirstChildOfName(STMKnownRuleNames.groupingElementList);
            if (list != null) {
                for (STMTreeNode element : list.findChildrenOfName(STMKnownRuleNames.groupingElement)) {
                    STMTreeNode content = element.findFirstNonErrorChild();
                    if (content != null) {
                        operands.add(content.getNodeKindId() == SQLStandardParser.RULE_groupingColumnReference
                            ? recognizeKey(content, scope, recognizer)
                            : recognize(content, scope, recognizer));
                    }
                }
            }
        }
        boolean distinct = kind == Kind.CLAUSE &&
            syntaxNode.findNonErrorChildren().stream().anyMatch(child ->
                child.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.DISTINCT);
        return new SQLQueryGroupingModel(syntaxNode, kind, operands, distinct);
    }

    @NotNull
    private static SQLQueryValueExpression recognizeKey(
        @NotNull STMTreeNode key,
        @NotNull SQLQueryLexicalScope scope,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        // A parenthesized value is a grouping set only when it is the entire grouping element.
        // Expressions such as (x) + y must remain ordinary grouping keys.
        STMTreeNode node = key;
        while (node.getChildCount() == 1) {
            node = node.getChildNode(0);
        }
        if (node.getNodeKindId() == SQLStandardParser.RULE_valueRefNestedExpr) {
            STMTreeNode first = node.findFirstChildOfName(STMKnownRuleNames.valueExpression);
            if (first != null) {
                List<SQLQueryValueExpression> operands = new ArrayList<>();
                operands.add(recognizer.collectValueExpression(first, scope));
                STMTreeNode tail = node.findFirstChildOfName(STMKnownRuleNames.parenthesizedRowTail);
                if (tail != null) {
                    for (STMTreeNode item : tail.findChildrenOfName(STMKnownRuleNames.rowValueConstructorElement)) {
                        operands.add(recognizer.collectValueExpression(item, scope));
                    }
                }
                return new SQLQueryGroupingModel(node, Kind.SET, operands, false);
            }
        }
        return recognizer.collectValueExpression(key, scope);
    }
}
