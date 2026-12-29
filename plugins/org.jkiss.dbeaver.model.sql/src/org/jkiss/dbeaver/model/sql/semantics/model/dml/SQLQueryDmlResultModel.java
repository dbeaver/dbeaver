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
package org.jkiss.dbeaver.model.sql.semantics.model.dml;

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbol;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionDummyContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryTupleRefEntry;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTupleReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueVariableExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsLocalTableModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

/** Result of RETURNING or OUTPUT; its input rows are supplied by the owning DML statement. */
public final class SQLQueryDmlResultModel extends SQLQueryRowsSourceModel {
    enum Operation { INSERT, UPDATE, DELETE, MERGE }

    public interface Provider {
        @NotNull
        List<SQLQueryDmlResultModel> getResultClauses();

        @Nullable
        default SQLQueryDmlResultModel getReturning() {
            return this.getResultClauses().stream().filter(result -> !result.output).findFirst().orElse(null);
        }
    }

    private record Item(
        @Nullable SQLQueryValueExpression expression, @Nullable SQLQuerySymbolEntry alias,
        @Nullable SQLQueryTupleRefEntry star, boolean action
    ) {
    }

    private final boolean output;
    @NotNull
    private final List<Item> items;
    @NotNull
    private final List<SQLQuerySymbolEntry> aliases;
    @NotNull
    private final SQLQueryLexicalScope projectionScope;
    @Nullable
    private final SQLQueryRowsTableDataModel destination;
    @NotNull
    private final List<SQLQuerySymbolEntry> destinationColumns;
    @NotNull
    private final List<SQLQueryValueExpression> destinationVariables;
    @Nullable
    private SQLQueryRowsSourceModel target;
    @Nullable
    private SQLQueryRowsSourceContext projectionSources;
    @Nullable
    private SQLQueryRowsSourceContext destinationSources;

    private SQLQueryDmlResultModel(
        @NotNull STMTreeNode syntax, boolean output, @NotNull List<Item> items,
        @NotNull List<SQLQuerySymbolEntry> aliases, @NotNull SQLQueryLexicalScope projectionScope,
        @Nullable SQLQueryRowsTableDataModel destination, @NotNull List<SQLQuerySymbolEntry> destinationColumns,
        @NotNull List<SQLQueryValueExpression> destinationVariables
    ) {
        super(syntax, destination);
        this.output = output;
        this.items = List.copyOf(items);
        this.aliases = List.copyOf(aliases);
        this.projectionScope = projectionScope;
        this.destination = destination;
        this.destinationColumns = List.copyOf(destinationColumns);
        this.destinationVariables = List.copyOf(destinationVariables);
        this.registerLexicalScope(projectionScope);
        for (Item item : items) {
            if (item.expression() != null) {
                this.registerSubnode(item.expression());
            }
        }
        destinationVariables.forEach(this::registerSubnode);
    }

    @NotNull
    static List<SQLQueryDmlResultModel> recognizeClauses(
        @NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode statement, @NotNull Operation operation
    ) {
        STMTreeNode outputParent = operation == Operation.INSERT
            ? statement.findFirstChildOfName(STMKnownRuleNames.insertColumnsAndSource) : statement;
        STMTreeNode output = child(outputParent, STMKnownRuleNames.dmlOutputClause);
        STMTreeNode returning = child(statement, STMKnownRuleNames.dmlReturningClause);
        List<SQLQueryDmlResultModel> result = new ArrayList<>(2);
        if (output != null) {
            result.add(recognize(recognizer, output, true, operation));
        }
        if (returning != null) {
            result.add(recognize(recognizer, returning, false, operation));
        }
        return List.copyOf(result);
    }

    @NotNull
    private static SQLQueryDmlResultModel recognize(
        @NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode syntax, boolean output, @NotNull Operation operation
    ) {
        List<Item> items = new ArrayList<>();
        List<SQLQuerySymbolEntry> aliases = new ArrayList<>(2);
        List<SQLQueryValueExpression> destinationVariables = new ArrayList<>();
        STMTreeNode into = child(syntax, output ? STMKnownRuleNames.outputInto : STMKnownRuleNames.returningInto);
        STMTreeNode aliasList = child(syntax, STMKnownRuleNames.returningAliases);
        STMTreeNode keyword = syntax.findFirstNonErrorChild();
        SQLQueryLexicalScope scope;
        try (var holder = recognizer.openScope()) {
            scope = holder.lexicalScope;
            int begin = aliasList != null ? aliasList.getRealInterval().b + 1
                : keyword == null ? syntax.getRealInterval().a : keyword.getRealInterval().b + 1;
            scope.setInterval(Interval.of(begin, into == null ? syntax.getRealInterval().b + 1 : into.getRealInterval().a - 1));
            for (STMTreeNode wrapper : syntax.findChildrenOfName(output ? STMKnownRuleNames.dmlOutputItem : STMKnownRuleNames.dmlResultItem)) {
                STMTreeNode resultItem = output ? child(wrapper, STMKnownRuleNames.dmlResultItem) : wrapper;
                boolean action = output && resultItem == null && child(wrapper, STMKnownRuleNames.DOLLAR_TERM) != null;
                STMTreeNode item = resultItem == null ? wrapper : resultItem;
                STMTreeNode expressionNode = child(item, STMKnownRuleNames.valueExpression);
                 STMTreeNode columnAlias = child(item, STMKnownRuleNames.asClause);
                STMTreeNode starNode = child(item, STMKnownRuleNames.ASTERISK_TERM);
                SQLQueryValueExpression expression = expressionNode == null ? null : recognizer.collectValueExpression(expressionNode, scope);
                SQLQueryTupleRefEntry star = starNode == null ? null : new SQLQueryTupleRefEntry(starNode);
                if (star != null) {
                    recognizer.registerScopeItem(star);
                } else if (expression instanceof SQLQueryValueTupleReferenceExpression tuple && tuple.getTupleRefEntry() != null) {
                    recognizer.registerScopeItem(tuple.getTupleRefEntry());
                }
                 items.add(new Item(expression, recognizer.collectProjectionAlias(columnAlias), star, action));
            }
        }
        STMTreeNode aliasAnchor = keyword == null ? syntax : keyword;
        if (output) {
            if (operation != Operation.DELETE) {
                aliases.add(new SQLQuerySymbolEntry(aliasAnchor, "INSERTED", "inserted", null));
            }
            if (operation != Operation.INSERT) {
                aliases.add(new SQLQuerySymbolEntry(aliasAnchor, "DELETED", "deleted", null));
            }
        } else {
            boolean explicitOld = false;
            boolean explicitNew = false;
            if (aliasList != null) {
                for (STMTreeNode alias : aliasList.findChildrenOfName(STMKnownRuleNames.returningAlias)) {
                    STMTreeNode name = child(alias, STMKnownRuleNames.identifier);
                    STMTreeNode role = alias.findFirstNonErrorChild();
                    if (name != null && role != null) {
                        boolean old = "OLD".equalsIgnoreCase(role.getTextContent());
                        explicitOld |= old;
                        explicitNew |= !old;
                        SQLQuerySymbolEntry entry = recognizer.collectIdentifier(name, null);
                        if (entry != null) {
                            aliases.add(entry);
                        }
                    }
                }
            }
            if (!explicitOld) {
                aliases.add(new SQLQuerySymbolEntry(aliasAnchor, "OLD", "old", null));
            }
            if (!explicitNew) {
                aliases.add(new SQLQuerySymbolEntry(aliasAnchor, "NEW", "new", null));
            }
            if (into != null) {
                for (STMTreeNode item : into.findChildrenOfName(STMKnownRuleNames.returningTarget)) {
                    STMTreeNode value = item.findFirstNonErrorChild();
                    if (value == null) {
                        continue;
                    }
                    if (value.getNodeName().equals(STMKnownRuleNames.qualifiedName)) {
                        destinationVariables.add(new SQLQueryValueReferenceExpression(value, false, recognizer.collectQualifiedName(value)));
                    } else if (value.getNodeName().equals(STMKnownRuleNames.variableExpression)) {
                        destinationVariables.add(recognizer.collectKnownValueExpression(value, null));
                    } else {
                        collectHostParameter(recognizer, child(value, STMKnownRuleNames.parameterName), destinationVariables);
                        collectHostParameter(recognizer,
                            child(child(value, STMKnownRuleNames.indicatorParameter), STMKnownRuleNames.parameterName), destinationVariables);
                    }
                }
            }
        }
        STMTreeNode name = output ? child(into, STMKnownRuleNames.tableName) : null;
        STMTreeNode columns = output ? child(into, STMKnownRuleNames.columnNameList) : null;
        return new SQLQueryDmlResultModel(syntax, output, items, aliases, scope,
            name == null ? null : recognizer.collectTableReference(name, false),
            columns == null ? List.of() : recognizer.collectColumnNameList(columns), destinationVariables);
    }

    private static void collectHostParameter(
        @NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode parameter,
        @NotNull List<SQLQueryValueExpression> destinationVariables
    ) {
        STMTreeNode name = child(parameter, STMKnownRuleNames.identifier);
        if (name != null && parameter != null) {
            destinationVariables.add(new SQLQueryValueVariableExpression(
                parameter, recognizer.collectIdentifier(name, null),
                SQLQueryValueVariableExpression.VariableExpressionKind.CLIENT_PARAMETER, parameter.getTextContent()
            ));
        }
    }

    @Nullable
    private static STMTreeNode child(@Nullable STMTreeNode node, @NotNull String name) {
        return node == null ? null : node.findFirstChildOfName(name);
    }

    void resolveInput(
        @NotNull SQLQueryRowsSourceContext outer, @NotNull SQLQueryRowsSourceContext visible,
        @Nullable SQLQueryRowsSourceModel target, @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.target = target;
        SQLQueryRowsSourceContext pseudoRows = outer.reset();
        if (target != null) {
            for (SQLQuerySymbolEntry alias : this.aliases) {
                alias.getSymbol().setDefinition(alias);
                alias.getSymbol().setSymbolClass(SQLQuerySymbolClass.TABLE_ALIAS);
                pseudoRows = pseudoRows.replaceWithAlias(target, target, alias);
            }
        }
        // Pseudo-rows are qualified aliases, not extra copies of the unqualified target columns.
        // An actual relation named OLD or NEW keeps precedence over the implicit name.
        this.projectionSources = this.output ? visible.combine(pseudoRows) : pseudoRows.combine(visible);
        this.destinationSources = outer.reset();
        this.resolveRowSources(outer, statistics);
    }

    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsSourceContext projection = this.projectionSources == null ? context : this.projectionSources;
        SQLQueryRowsSourceContext destinationContext = this.destinationSources == null ? context : this.destinationSources;
        for (Item item : this.items) {
            if (item.expression() != null) {
                item.expression().resolveRowSources(projection, statistics);
            }
        }
        if (this.destination != null) {
            this.destination.resolveRowSources(destinationContext, statistics);
        }
        for (SQLQueryValueExpression variable : this.destinationVariables) {
            variable.resolveRowSources(destinationContext, statistics);
        }
        return context.reset();
    }

    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext input = this.projectionSources == null ? context
            : this.projectionSources.makeTuple(context.getColumnsList(), context.getPseudoColumnsList());
        this.projectionScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(input));
        List<SQLQueryResultColumn> columns = new ArrayList<>();
        boolean projectionArityKnown = !this.items.isEmpty() && !this.getSyntaxNode().hasErrorChildren();
        for (Item item : this.items) {
            if (item.star() != null) {
                if (this.target != null && this.target.isResolved()) {
                    SQLQueryRowsDataContext targetData = this.target.getRowsDataContext();
                    item.star().setOrigin(new SQLQuerySymbolOrigin.ExpandableRowsTupleRef(item.star().getSyntaxNode(), targetData, null));
                    projectionArityKnown &= appendWildcardColumns(columns, this.target, targetData);
                } else {
                    projectionArityKnown = false;
                }
                continue;
            }
            SQLQueryValueExpression expression = item.expression();
            if (expression != null && !expression.tryResolveValueRelations(input, statistics)) {
                projectionArityKnown = false;
                break;
            }
            if (expression instanceof SQLQueryValueTupleReferenceExpression tuple) {
                SQLQueryRowsSourceModel source = tuple.getTupleSource();
                if (source != null && source.isResolved()) {
                    projectionArityKnown &= appendWildcardColumns(columns, source, source.getRowsDataContext());
                } else {
                    projectionArityKnown = false;
                }
                continue;
            }
            projectionArityKnown &= expression != null || item.action();
            SQLQuerySymbol name = expression == null ? null : expression.getColumnNameIfTrivialExpression();
            if (item.alias() != null) {
                name = item.alias().getSymbol();
                name.setDefinition(item.alias());
                name.setSymbolClass(SQLQuerySymbolClass.COLUMN_DERIVED);
            }
            var underlying = expression == null || item.alias() != null ? null : expression.getColumnIfTrivialExpression();
            columns.add(underlying != null ? underlying.withNewIndex(columns.size()) : new SQLQueryResultColumn(
                columns.size(), name == null ? new SQLQuerySymbol(item.action() ? "$action" : "?") : name,
                this, null, null, item.action() ? SQLQueryExprType.STRING : expression == null ? SQLQueryExprType.UNKNOWN : expression.getValueType()
            ));
        }
        if (this.destination != null) {
            if (projectionArityKnown) {
                this.checkOutputArity(columns.size(), statistics);
            }
            SQLQueryRowsDataContext destinationData = this.destination.getRowsDataContext();
            var origin = new SQLQuerySymbolOrigin.ColumnNameFromRowsData(destinationData);
            for (SQLQuerySymbolEntry name : this.destinationColumns) {
                var column = destinationData.resolveColumn(statistics.getMonitor(), name.getName());
                if (name.isNotClassified() && (column != null || !destinationData.getRowsSources().hasUnresolvedSource())) {
                    SQLQuerySemanticUtils.propagateColumnDefinition(name, column, statistics, origin);
                }
            }
        }
        if (this.destinationSources != null) {
            SQLQueryRowsDataContext variables = this.destinationSources.makeEmptyTuple();
            for (SQLQueryValueExpression variable : this.destinationVariables) {
                if (!variable.tryResolveValueRelations(variables, statistics)) {
                    break;
                }
            }
        }
        return this.getRowsSources().makeTuple(this, List.copyOf(columns), List.of());
    }

    private void checkOutputArity(int projectionArity, @NotNull SQLQueryRecognitionContext statistics) {
        int destinationArity = this.destinationColumns.size();
        if (destinationArity == 0 || projectionArity == destinationArity) {
            return;
        }
        STMTreeNode into = child(this.getSyntaxNode(), STMKnownRuleNames.outputInto);
        STMTreeNode columnList = child(into, STMKnownRuleNames.columnNameList);
        // A complete list alternates column names and commas; the grammar also accepts incomplete lists.
        if (into != null && !into.hasErrorChildren() && columnList != null && !columnList.hasErrorChildren()
            && columnList.getChildCount() == 2 * destinationArity - 1) {
            statistics.appendError(columnList, "OUTPUT INTO column count mismatch: projection has " + projectionArity
                + ", destination list has " + destinationArity);
        }
    }

    private static boolean appendWildcardColumns(
        @NotNull List<SQLQueryResultColumn> columns,
        @NotNull SQLQueryRowsSourceModel source,
        @NotNull SQLQueryRowsDataContext rows
    ) {
        for (SQLQueryResultColumn column : rows.getColumnsList()) {
            columns.add(column.withNewIndex(columns.size()));
        }
        // Missing metadata can leave an empty tuple, and synthetic tables have guessed columns.
        return !rows.getColumnsList().isEmpty() && hasReliableWildcardSource(source);
    }

    private static boolean hasReliableWildcardSource(@NotNull SQLQueryRowsSourceModel source) {
        return switch (source) {
            case SQLQueryRowsCorrelatedSourceModel alias -> hasReliableWildcardSource(alias.getSource());
            case SQLQueryRowsTableDataModel table when table.getTable() != null ->
                !SQLQueryConnectionDummyContext.isDummyObject(table.getTable());
            case SQLQueryRowsTableDataModel table -> table.getReferencedSource() instanceof SQLQueryRowsLocalTableModel;
            case SQLQueryRowsLocalTableModel table -> true;
            default -> false;
        };
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitDmlResult(this, arg);
    }
}
