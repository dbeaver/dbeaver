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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer.TypeReference;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Reserved call forms do not use positional routine-overload lookup. */
public abstract class SQLQueryValueSpecialCallExpression extends SQLQueryValueFunctionExpression {
    public enum Role {
        SOURCE, START, LENGTH, REPLACEMENT, TRIM_CHARACTER, XML_VALUE, XML_ELEMENT_NAME,
        DOCUMENT, PATH, PASSING_VALUE, DEFAULT_VALUE, KEY, VALUE, ELEMENT
    }

    public record Argument(
        @NotNull Role role, @NotNull STMTreeNode syntax, @Nullable SQLQueryValueExpression value, @Nullable STMTreeNode label
    ) {
    }

    @NotNull
    private final List<Argument> arguments;
    @Nullable
    private final TypeReference returning;
    @NotNull
    private final SQLQueryExprType defaultType;
    private final boolean aggregate;
    @NotNull
    private final List<SQLQueryLexicalScope> argumentScopes;

    private SQLQueryValueSpecialCallExpression(
        @NotNull STMTreeNode node, @NotNull Arguments arguments, @Nullable TypeReference returning,
        @NotNull SQLQueryExprType defaultType, boolean aggregate, @NotNull List<SQLQueryValueExpression> modifiers
    ) {
        super(node, null, arguments.values.stream().map(Argument::value).filter(Objects::nonNull).toList(),
            modifiers, false, false);
        this.arguments = List.copyOf(arguments.values);
        this.returning = returning;
        this.defaultType = defaultType;
        this.aggregate = aggregate;
        this.argumentScopes = List.copyOf(arguments.scopes);
        this.argumentScopes.forEach(this::registerLexicalScope);
    }

    @NotNull
    public List<Argument> getArguments() {
        return this.arguments;
    }

    @Nullable
    public TypeReference getReturning() {
        return this.returning;
    }

    @Override
    public boolean isAggregateCall() {
        return this.aggregate;
    }

    @NotNull
    @Override
    protected SQLQueryExprType resolveValueTypeImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        return this.returning == null ? this.defaultType
            : SQLQuerySemanticUtils.resolveTypeReference(context.getRowsSources(), statistics, this.returning);
    }

    @Override
    protected void setOperandScopesOrigin(@NotNull SQLQueryRowsDataContext context) {
        this.argumentScopes.forEach(scope -> scope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(context)));
    }

    public static final class StringCall extends SQLQueryValueSpecialCallExpression {
        private StringCall(@NotNull STMTreeNode node, @NotNull Arguments arguments) {
            super(node, arguments, null, spelling(node).equals("CONVERT") ? SQLQueryExprType.UNKNOWN : SQLQueryExprType.STRING,
                false, List.of());
        }

        @NotNull
        public static StringCall recognize(@NotNull STMTreeNode node, @NotNull SQLQueryModelRecognizer recognizer) {
            Arguments arguments = new Arguments(recognizer);
            for (STMTreeNode child : node.findNonErrorChildren()) {
                Role role = switch (child.getNodeKindId()) {
                    case SQLStandardParser.RULE_specialCallSource -> Role.SOURCE;
                    case SQLStandardParser.RULE_specialCallStart -> Role.START;
                    case SQLStandardParser.RULE_specialCallLength -> Role.LENGTH;
                    case SQLStandardParser.RULE_specialCallReplacement -> Role.REPLACEMENT;
                    case SQLStandardParser.RULE_specialCallTrimCharacter -> Role.TRIM_CHARACTER;
                    default -> null;
                };
                if (role != null) {
                    arguments.add(role, node, child, child.findFirstNonErrorChild(), null);
                }
            }
            return new StringCall(node, arguments);
        }

        @Nullable
        @Override
        protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
            return visitor.visitValueStringCallExpr(this, arg);
        }
    }

    public static final class XmlCall extends SQLQueryValueSpecialCallExpression {
        private XmlCall(@NotNull STMTreeNode node, @NotNull Arguments arguments, @Nullable TypeReference returning) {
            super(node, arguments, returning, SQLQueryExprType.forExplicitTypeRef("XML"), false, List.of());
        }

        @NotNull
        public static XmlCall recognize(@NotNull STMTreeNode node, @NotNull SQLQueryModelRecognizer recognizer) {
            Arguments arguments = new Arguments(recognizer);
            for (STMTreeNode child : node.findNonErrorChildren()) {
                switch (child.getNodeKindId()) {
                    case SQLStandardParser.RULE_xmlForestItem ->
                        arguments.add(Role.XML_VALUE, node, child, child.findFirstNonErrorChild(),
                            child.findFirstChildOfName(rule(SQLStandardParser.RULE_identifier)));
                    case SQLStandardParser.RULE_specialCallSource ->
                        arguments.add(Role.SOURCE, node, child, child.findFirstNonErrorChild(), null);
                    case SQLStandardParser.RULE_xmlElementName ->
                        arguments.values.add(new Argument(Role.XML_ELEMENT_NAME, child, null, child.findFirstNonErrorChild()));
                    case SQLStandardParser.RULE_xmlElementContent ->
                        arguments.add(Role.XML_VALUE, node, child, child.findFirstNonErrorChild(), null);
                    default -> { }
                }
            }
            return new XmlCall(node, arguments, returnType(node, recognizer));
        }

        @Nullable
        @Override
        protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
            return visitor.visitValueXmlCallExpr(this, arg);
        }
    }

    public static final class JsonQueryCall extends SQLQueryValueSpecialCallExpression {
        private JsonQueryCall(@NotNull STMTreeNode node, @NotNull Arguments arguments, @Nullable TypeReference returning) {
            super(node, arguments, returning, switch (spelling(node)) {
                case "JSON_EXISTS" -> SQLQueryExprType.BOOLEAN;
                case "JSON_VALUE" -> SQLQueryExprType.STRING;
                default -> SQLQueryExprType.UNKNOWN;
            }, false, List.of());
        }

        @NotNull
        public static JsonQueryCall recognize(@NotNull STMTreeNode node, @NotNull SQLQueryModelRecognizer recognizer) {
            Arguments arguments = new Arguments(recognizer);
            for (STMTreeNode child : node.findNonErrorChildren()) {
                switch (child.getNodeKindId()) {
                    case SQLStandardParser.RULE_jsonDocument ->
                        arguments.add(Role.DOCUMENT, node, child, child.findFirstNonErrorChild(), null);
                    case SQLStandardParser.RULE_jsonPath ->
                        arguments.add(Role.PATH, node, child, child.findFirstNonErrorChild(), null);
                    case SQLStandardParser.RULE_jsonPassingArgument ->
                        arguments.add(Role.PASSING_VALUE, node, child, child.findFirstNonErrorChild(),
                            child.findFirstChildOfName(rule(SQLStandardParser.RULE_identifier)));
                    case SQLStandardParser.RULE_jsonBehaviorClause -> {
                        STMTreeNode value = child.findFirstChildOfName(rule(SQLStandardParser.RULE_specialCallSource));
                        if (value != null) {
                            arguments.add(Role.DEFAULT_VALUE, child, value, value.findFirstNonErrorChild(), null);
                        }
                    }
                    default -> { }
                }
            }
            return new JsonQueryCall(node, arguments, returnType(node, recognizer));
        }

        @Nullable
        @Override
        protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
            return visitor.visitValueJsonQueryCallExpr(this, arg);
        }
    }

    public static final class JsonConstructorCall extends SQLQueryValueSpecialCallExpression {
        private JsonConstructorCall(
            @NotNull STMTreeNode node, @NotNull Arguments arguments, @Nullable TypeReference returning,
            @NotNull List<SQLQueryValueExpression> modifiers
        ) {
            super(node, arguments, returning, SQLQueryExprType.UNKNOWN, spelling(node).endsWith("AGG"), modifiers);
        }

        @NotNull
        public static JsonConstructorCall recognize(@NotNull STMTreeNode node, @NotNull SQLQueryModelRecognizer recognizer) {
            Arguments arguments = new Arguments(recognizer);
            for (STMTreeNode child : node.findNonErrorChildren()) {
                if (child.getNodeKindId() == SQLStandardParser.RULE_jsonKeyValue) {
                    List<STMTreeNode> values = child.findChildrenOfName(rule(SQLStandardParser.RULE_valueExpression));
                    STMTreeNode colonKey = child.findFirstChildOfName(rule(SQLStandardParser.RULE_mapValueKey));
                    if (colonKey != null) {
                        arguments.add(Role.KEY, child, colonKey, colonKey.findFirstNonErrorChild(), null);
                        if (!values.isEmpty()) {
                            arguments.add(Role.VALUE, child, values.getFirst(), values.getFirst(), null);
                        }
                    } else {
                        if (!values.isEmpty()) {
                            arguments.add(Role.KEY, child, values.getFirst(), values.getFirst(), null);
                        }
                        if (values.size() > 1) {
                            arguments.add(Role.VALUE, child, values.getLast(), values.getLast(), null);
                        }
                    }
                } else if (child.getNodeKindId() == SQLStandardParser.RULE_functionCallOperand) {
                    arguments.add(Role.ELEMENT, node, child, child.findFirstNonErrorChild(), null);
                }
            }
            STMTreeNode options = node.findFirstChildOfName(rule(SQLStandardParser.RULE_jsonConstructorOptions));
            STMTreeNode order = node.findFirstChildOfName(rule(SQLStandardParser.RULE_aggregateOrderByClause));
            return new JsonConstructorCall(node, arguments, options == null ? null : returnType(options, recognizer),
                order == null ? List.of() : List.of(recognizer.collectValueExpression(order, null)));
        }

        @Nullable
        @Override
        protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
            return visitor.visitValueJsonConstructorCallExpr(this, arg);
        }
    }

    @Nullable
    private static TypeReference returnType(@NotNull STMTreeNode node, @NotNull SQLQueryModelRecognizer recognizer) {
        STMTreeNode clause = node.findFirstChildOfName(rule(SQLStandardParser.RULE_jsonReturningClause));
        STMTreeNode target = (clause == null ? node : clause).findFirstChildOfName(rule(SQLStandardParser.RULE_castTarget));
        return target == null ? null : recognizer.collectTypeReference(target);
    }

    @NotNull
    private static String spelling(@NotNull STMTreeNode node) {
        STMTreeNode head = node.findFirstNonErrorChild();
        return head == null ? "" : head.getTextContent().toUpperCase(Locale.ROOT);
    }

    @NotNull
    private static String rule(int id) {
        return SQLStandardParser.ruleNames[id];
    }

    private static final class Arguments {
        @NotNull
        private final SQLQueryModelRecognizer recognizer;
        @NotNull
        private final List<Argument> values = new ArrayList<>();
        @NotNull
        private final List<SQLQueryLexicalScope> scopes = new ArrayList<>();

        private Arguments(@NotNull SQLQueryModelRecognizer recognizer) {
            this.recognizer = recognizer;
        }

        private void add(
            @NotNull Role role, @NotNull STMTreeNode parent, @NotNull STMTreeNode slot,
            @Nullable STMTreeNode value, @Nullable STMTreeNode label
        ) {
            List<STMTreeNode> siblings = parent.findNonErrorChildren();
            int i = siblings.indexOf(slot);
            int start = i > 0 ? siblings.get(i - 1).getRealInterval().b + 1 : slot.getRealInterval().a;
            int end = i >= 0 && i + 1 < siblings.size()
                ? siblings.get(i + 1).getRealInterval().a : parent.getRealInterval().b + 1;
            if (value != null && value != slot) {
                for (STMTreeNode child : slot.findNonErrorChildren()) {
                    if (child.getRealInterval().a > value.getRealInterval().b) {
                        // Do not extend the value scope into AS labels or other trailing options.
                        end = child.getRealInterval().a;
                        break;
                    }
                }
            }
            try (var holder = this.recognizer.openScope()) {
                holder.lexicalScope.setInterval(new Interval(start, Math.max(start, end)));
                SQLQueryValueExpression operand = value == null ? null : this.recognizer.collectExpressionOperand(value, holder.lexicalScope);
                this.values.add(new Argument(role, slot, operand, label));
                this.scopes.add(holder.lexicalScope);
            }
        }
    }
}
