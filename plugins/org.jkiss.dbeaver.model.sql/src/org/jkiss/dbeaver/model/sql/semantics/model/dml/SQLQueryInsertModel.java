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
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Describes INSERT statement
 */
public class SQLQueryInsertModel extends SQLQueryDMLStatementModel implements SQLQueryDmlResultModel.Provider {
    @Nullable
    private final List<SQLQuerySymbolEntry> columnNames;
    @Nullable
    private final SQLQueryRowsSourceModel valuesRows;
    @Nullable
    private final SQLQueryLexicalScope columnsScope;
    @NotNull
    private final List<SQLQueryDmlResultModel> resultClauses;
    @Nullable
    private final SQLQuerySymbolEntry targetAlias;
    @Nullable
    private final SQLQuerySymbolEntry excluded;
    @Nullable
    private final IncomingRows incomingRows;
    @NotNull
    private final List<SQLQueryUpdateSetClauseModel> insertAssignments;
    @NotNull
    private final List<SQLQueryUpdateSetClauseModel> conflictAssignments;
    @NotNull
    private final List<ScopedValue> conflictExpressions;
    @Nullable
    private SQLQueryRowsSourceContext targetSources;
    @Nullable
    private SQLQueryRowsSourceContext conflictSources;

    @NotNull
    public static SQLQueryModelContent recognize(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode node) {
        STMTreeNode multi = node.findFirstChildOfName(STMKnownRuleNames.oracleMultiInsert);
        if (multi != null) {
            return SQLQueryMultiInsertModel.recognize(recognizer, node, multi);
        }
        STMTreeNode bulk = node.findFirstChildOfName(STMKnownRuleNames.insertBulk);
        STMTreeNode tableNameNode = (bulk == null ? node : bulk).findFirstChildOfName(STMKnownRuleNames.tableName);
        SQLQueryRowsTableDataModel tableModel = tableNameNode == null ? null : recognizer.collectTableReference(tableNameNode, false);
        STMTreeNode aliasNode = child(node.findFirstChildOfName(STMKnownRuleNames.insertTargetAlias), STMKnownRuleNames.correlationName);
        SQLQuerySymbolEntry targetAlias = aliasNode == null ? null : recognizer.collectIdentifier(aliasNode, null);

        List<SQLQuerySymbolEntry> columnNames;
        SQLQueryRowsSourceModel valuesRows;
        SQLQueryLexicalScope insertColumnsScope;

        STMTreeNode insertColumnsAndSource = node.findFirstChildOfName(STMKnownRuleNames.insertColumnsAndSource);
        if (insertColumnsAndSource != null) {
            STMTreeNode insertColumnList = insertColumnsAndSource.findFirstChildOfName(STMKnownRuleNames.insertColumnList);
            columnNames = insertColumnList == null ? null : recognizer.collectColumnNameList(insertColumnList);

            STMTreeNode valuesNode = insertColumnsAndSource.findFirstChildOfName(STMKnownRuleNames.directSubqueryExpression);
            if (valuesNode == null) {
                valuesNode = insertColumnsAndSource.findFirstChildOfName(STMKnownRuleNames.insertSingularValues);
            }
            valuesRows = valuesNode == null ? null : recognizer.collectQueryExpression(valuesNode);

            STMTreeNode columnsStart = insertColumnsAndSource.findFirstChildOfName(STMKnownRuleNames.LEFT_PAREN_TERM);
            if (columnsStart == null) {
                insertColumnsScope = null;
            } else {
                STMTreeNode columnsEnd = insertColumnsAndSource.findFirstChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
                int columnsScopeTo = columnsEnd != null ? columnsEnd.getRealInterval().b
                    : valuesNode == null ? insertColumnsAndSource.getRealInterval().b : valuesNode.getRealInterval().a - 1;
                insertColumnsScope = new SQLQueryLexicalScope();
                insertColumnsScope.setInterval(Interval.of(columnsStart.getRealInterval().a, columnsScopeTo));
            }
        } else {
            columnNames = bulk == null ? List.of() : collectBulkColumns(recognizer, bulk);
            valuesRows = null; // use default table?
            insertColumnsScope = null;
        }

        STMTreeNode set = child(insertColumnsAndSource, STMKnownRuleNames.insertSetSource);
        STMTreeNode conflict = node.findFirstChildOfName(STMKnownRuleNames.insertConflictClause);
        STMTreeNode inference = child(conflict, STMKnownRuleNames.insertConflictTarget);
        STMTreeNode pgAction = child(conflict, STMKnownRuleNames.DO_TERM);
        List<ScopedValue> expressions = new ArrayList<>();
        if (inference != null) {
            for (STMTreeNode key : inference.findChildrenOfName(STMKnownRuleNames.insertConflictIndexElement)) {
                STMTreeNode value = key.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                collectConflictExpression(recognizer, value == null ? key.findFirstNonErrorChild() : value, false, expressions);
            }
            collectConflictExpression(recognizer, child(inference, STMKnownRuleNames.whereClause), false, expressions);
        }
        collectConflictExpression(recognizer, child(conflict, STMKnownRuleNames.whereClause), true, expressions);
        STMTreeNode bulkOptions = child(bulk, STMKnownRuleNames.insertBulkOptions);
        if (bulkOptions != null) {
            for (STMTreeNode option : bulkOptions.findChildrenOfName(STMKnownRuleNames.insertBulkOption)) {
                for (STMTreeNode orderColumn : option.findChildrenOfName(STMKnownRuleNames.insertBulkOrderColumn)) {
                    collectConflictExpression(recognizer, orderColumn.findFirstChildOfName(STMKnownRuleNames.columnName), false, expressions);
                }
            }
        }
        STMTreeNode rowAliasNode = child(insertColumnsAndSource, STMKnownRuleNames.insertRowAlias);
        STMTreeNode rowAliasName = child(rowAliasNode, STMKnownRuleNames.correlationName);
        SQLQuerySymbolEntry rowAlias = rowAliasName == null ? null : recognizer.collectIdentifier(rowAliasName, null);
        STMTreeNode rowAliasColumns = child(rowAliasNode, STMKnownRuleNames.columnNameList);
        var incomingRows = rowAlias == null || rowAliasNode == null ? null : new IncomingRows(rowAliasNode, rowAlias,
            rowAliasColumns == null ? List.of() : recognizer.collectColumnNameList(rowAliasColumns));
        return new SQLQueryInsertModel(node, tableModel, columnNames, valuesRows, insertColumnsScope,
            SQLQueryDmlResultModel.recognizeClauses(recognizer, node, SQLQueryDmlResultModel.Operation.INSERT),
            targetAlias, pgAction == null ? null : new SQLQuerySymbolEntry(pgAction, "EXCLUDED", "excluded", null),
            incomingRows, collectAssignments(recognizer, set), collectAssignments(recognizer, conflict), expressions);
    }

    @NotNull
    private static List<SQLQuerySymbolEntry> collectBulkColumns(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode bulk) {
        List<SQLQuerySymbolEntry> columns = new ArrayList<>();
        for (STMTreeNode definition : bulk.findChildrenOfName(STMKnownRuleNames.insertBulkColumn)) {
            STMTreeNode name = definition.findFirstChildOfName(STMKnownRuleNames.columnName);
            SQLQuerySymbolEntry column = name == null ? null : recognizer.collectIdentifier(name, null);
            if (column != null) {
                columns.add(column);
            }
        }
        return List.copyOf(columns);
    }

    @Nullable
    private static STMTreeNode child(@Nullable STMTreeNode node, @NotNull String name) {
        return node == null ? null : node.findFirstChildOfName(name);
    }

    @NotNull
    private static List<SQLQueryUpdateSetClauseModel> collectAssignments(@NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode node) {
        STMTreeNode list = child(node, STMKnownRuleNames.setClauseList);
        return list == null ? List.of() : list.findChildrenOfName(STMKnownRuleNames.setClause).stream()
            .map(clause -> SQLQueryUpdateSetClauseModel.recognize(recognizer, clause, clause.getRealInterval().b + 1)).toList();
    }

    private static void collectConflictExpression(
        @NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode syntax, boolean action,
        @NotNull List<ScopedValue> expressions
    ) {
        if (syntax == null) {
            return;
        }
        try (var holder = recognizer.openScope()) {
            SQLQueryValueExpression expression;
            if (STMKnownRuleNames.columnName.equals(syntax.getNodeName())) {
                SQLQuerySymbolEntry name = recognizer.collectIdentifier(syntax, null);
                expression = name == null ? null
                    : new SQLQueryValueReferenceExpression(syntax, false, new SQLQueryComplexName(syntax, List.of(name), 0, null));
            } else if (STMKnownRuleNames.functionCallExpression.equals(syntax.getNodeName())) {
                expression = recognizer.collectKnownValueExpression(syntax, holder.lexicalScope);
            } else {
                expression = recognizer.collectValueExpression(syntax, holder.lexicalScope);
            }
            if (expression != null) {
                holder.lexicalScope.setInterval(syntax.getRealInterval());
                expressions.add(new ScopedValue(expression, holder.lexicalScope, action));
            }
        }
    }

    private SQLQueryInsertModel(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryRowsTableDataModel tableModel,
        @Nullable List<SQLQuerySymbolEntry> columnNames,
        @Nullable SQLQueryRowsSourceModel valuesRows,
        @Nullable SQLQueryLexicalScope columnsScope,
        @NotNull List<SQLQueryDmlResultModel> resultClauses,
        @Nullable SQLQuerySymbolEntry targetAlias,
        @Nullable SQLQuerySymbolEntry excluded,
        @Nullable IncomingRows incomingRows,
        @NotNull List<SQLQueryUpdateSetClauseModel> insertAssignments,
        @NotNull List<SQLQueryUpdateSetClauseModel> conflictAssignments,
        @NotNull List<ScopedValue> conflictExpressions
    ) {
        super(syntaxNode, tableModel);
        this.columnNames = columnNames;
        this.valuesRows = valuesRows;
        this.columnsScope = columnsScope;
        this.resultClauses = resultClauses;
        this.targetAlias = targetAlias;
        this.excluded = excluded;
        this.incomingRows = incomingRows;
        this.insertAssignments = insertAssignments;
        this.conflictAssignments = conflictAssignments;
        this.conflictExpressions = List.copyOf(conflictExpressions);
        if (incomingRows != null) {
            this.registerSubnode(incomingRows);
        }
        insertAssignments.forEach(this::registerSubnode);
        conflictAssignments.forEach(this::registerSubnode);
        for (ScopedValue expression : conflictExpressions) {
            this.registerSubnode(expression.expression());
            this.registerLexicalScope(expression.scope());
        }
        resultClauses.forEach(this::registerSubnode);
        if (valuesRows != null) {
            this.registerSubnode(valuesRows);
        }
        if (columnsScope != null) {
            this.registerLexicalScope(columnsScope);
        }
    }

    @Nullable
    public List<SQLQuerySymbolEntry> getColumnNames() {
        return this.columnNames;
    }

    @Nullable
    public SQLQueryRowsSourceModel getValuesRows() {
        return this.valuesRows;
    }

    @NotNull
    @Override
    public List<SQLQueryDmlResultModel> getResultClauses() {
        return this.resultClauses;
    }

    @Override
    protected void resolveRowsReferencesImpl(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        SQLQueryRowsSourceContext outer = context.reset();
        if (this.valuesRows != null) {
            this.valuesRows.resolveRowSources(outer, statistics);
        }
        var target = this.getTableModel();
        SQLQueryRowsSourceContext targetSources = this.targetAlias == null || target == null ? context
            : addAlias(context, target, this.targetAlias);
        SQLQueryRowsSourceContext conflictSources = this.excluded == null || target == null ? targetSources
            : targetSources.combine(addAlias(outer, target, this.excluded));
        if (this.incomingRows != null) {
            conflictSources = conflictSources.combine(this.incomingRows.resolveRowSources(outer, statistics));
        }
        this.targetSources = targetSources;
        this.conflictSources = conflictSources;
        resolveAssignments(this.insertAssignments, targetSources, targetSources, statistics);
        resolveAssignments(this.conflictAssignments, targetSources, conflictSources, statistics);
        for (ScopedValue value : this.conflictExpressions) {
            value.expression().resolveRowSources(value.action() ? conflictSources : targetSources, statistics);
        }
        for (SQLQueryDmlResultModel result : this.resultClauses) {
            result.resolveInput(outer, targetSources, target, statistics);
        }
    }

    @NotNull
    private static SQLQueryRowsSourceContext addAlias(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRowsSourceModel target, @NotNull SQLQuerySymbolEntry alias
    ) {
        alias.getSymbol().setDefinition(alias);
        alias.getSymbol().setSymbolClass(SQLQuerySymbolClass.TABLE_ALIAS);
        return context.replaceWithAlias(target, target, alias);
    }

    private static void resolveAssignments(
        @NotNull List<SQLQueryUpdateSetClauseModel> assignments, @NotNull SQLQueryRowsSourceContext target,
        @NotNull SQLQueryRowsSourceContext source, @NotNull SQLQueryRecognitionContext statistics
    ) {
        for (SQLQueryUpdateSetClauseModel assignment : assignments) {
            assignment.targets.forEach(expression -> expression.resolveRowSources(target, statistics));
            assignment.sources.forEach(expression -> expression.resolveRowSources(source, statistics));
        }
    }

    private static boolean bindAssignments(
        @NotNull List<SQLQueryUpdateSetClauseModel> assignments, @NotNull SQLQueryRowsDataContext target,
        @NotNull SQLQueryRowsDataContext source, @NotNull SQLQueryRecognitionContext statistics
    ) {
        for (SQLQueryUpdateSetClauseModel assignment : assignments) {
            if (assignment.getTargetScope() != null) {
                assignment.getTargetScope().setSymbolsOrigin(new SQLQuerySymbolOrigin.UpdateTarget(target));
            }
            if (assignment.getSourceScope() != null) {
                assignment.getSourceScope().setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(source));
            }
            for (SQLQueryValueExpression expression : assignment.targets) {
                if (!expression.tryResolveValueRelations(target, statistics)) {
                    return false;
                }
            }
            for (SQLQueryValueExpression expression : assignment.sources) {
                if (!expression.tryResolveValueRelations(source, statistics)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        if (this.getTableModel() != null) {
            if (!this.getTableModel().tryResolveValueRelations(context, statistics)) {
                return false;
            }
            SQLQueryRowsDataContext columnsContext = this.getTableModel().getRowsDataContext();
            var origin = new SQLQuerySymbolOrigin.ColumnNameFromRowsData(columnsContext);
            if (this.columnsScope != null) {
                this.columnsScope.setSymbolsOrigin(origin);
            }
            if (this.columnNames != null) {
                for (SQLQuerySymbolEntry columnName : this.columnNames) {
                    if (columnName.isNotClassified()) {
                        SQLQueryResultColumn column = columnsContext.resolveColumn(statistics.getMonitor(), columnName.getName());
                        if (column != null || !columnsContext.getRowsSources().hasUnresolvedSource()) {
                            SQLQuerySemanticUtils.propagateColumnDefinition(columnName, column, statistics, origin);
                        }
                    }
                }
            }

            if (this.valuesRows != null) {
                if (this.valuesRows.tryResolveValueRelations(context, statistics)) {
                    // TODO validate column tuples consistency
                } else {
                    return false;
                }
            }
            SQLQueryRowsDataContext targetContext = this.targetAlias == null || this.targetSources == null ? columnsContext
                : this.targetSources.makeTuple(columnsContext.getColumnsList(), columnsContext.getPseudoColumnsList());
            SQLQueryRowsDataContext conflictContext = (this.excluded == null && this.incomingRows == null) || this.conflictSources == null
                ? targetContext
                : this.conflictSources.makeTuple(columnsContext.getColumnsList(), columnsContext.getPseudoColumnsList());
            if (!bindAssignments(this.insertAssignments, targetContext, targetContext, statistics)) {
                return false;
            }
            if (this.incomingRows != null && !this.incomingRows.tryResolveValueRelations(
                this.prepareIncomingColumns(columnsContext, this.incomingRows, statistics), statistics)) {
                return false;
            }
            if (!bindAssignments(this.conflictAssignments, targetContext, conflictContext, statistics)) {
                return false;
            }
            for (ScopedValue value : this.conflictExpressions) {
                SQLQueryRowsDataContext expressionContext = value.action() ? conflictContext : targetContext;
                if (!value.expression().tryResolveValueRelations(expressionContext, statistics)) {
                    return false;
                }
                value.scope().setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(expressionContext));
            }
            for (SQLQueryDmlResultModel result : this.resultClauses) {
                if (!result.tryResolveValueRelations(targetContext, statistics)) {
                    return false;
                }
            }
        }
        return true;
    }

    @NotNull
    private SQLQueryRowsDataContext prepareIncomingColumns(
        @NotNull SQLQueryRowsDataContext target, @NotNull IncomingRows incoming, @NotNull SQLQueryRecognitionContext statistics
    ) {
        List<SQLQueryResultColumn> columns = new ArrayList<>();
        if (!this.insertAssignments.isEmpty()) {
            for (SQLQueryUpdateSetClauseModel assignment : this.insertAssignments) {
                for (SQLQueryValueExpression expression : assignment.targets) {
                    SQLQueryResultColumn column = expression.getColumnIfTrivialExpression();
                    var name = expression.getColumnNameIfTrivialExpression();
                    columns.add(column == null ? new SQLQueryResultColumn(columns.size(), name == null ? new SQLQuerySymbol("?") : name,
                        incoming, null, null, SQLQueryExprType.UNKNOWN) : column.withNewIndex(columns.size()));
                }
            }
        } else if (this.columnNames != null && !this.columnNames.isEmpty()) {
            for (SQLQuerySymbolEntry name : this.columnNames) {
                SQLQueryResultColumn column = target.resolveColumn(statistics.getMonitor(), name.getName());
                // Preserve column positions even when metadata for an earlier assignment is unavailable.
                columns.add(column == null ? new SQLQueryResultColumn(columns.size(), name.getSymbol(), incoming, null, null, SQLQueryExprType.UNKNOWN)
                    : column.withNewIndex(columns.size()));
            }
        } else {
            return target;
        }
        return target.getRowsSources().makeTuple(List.copyOf(columns), List.of());
    }

    /** A MySQL row alias projects the inserted target columns, optionally renamed by position. */
    private static final class IncomingRows extends SQLQueryRowsSourceModel {
        @NotNull
        private final SQLQuerySymbolEntry alias;
        @NotNull
        private final List<SQLQuerySymbolEntry> columns;

        private IncomingRows(@NotNull STMTreeNode syntax, @NotNull SQLQuerySymbolEntry alias, @NotNull List<SQLQuerySymbolEntry> columns) {
            super(syntax);
            this.alias = alias;
            this.columns = List.copyOf(columns);
        }

        @Override
        protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
            @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
        ) {
            return addAlias(context, this, this.alias);
        }

        @Override
        protected SQLQueryRowsDataContext resolveRowDataImpl(
            @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
        ) {
            return SQLQueryRowsCorrelatedSourceModel.prepareColumnsCorrelation(context, this.columns, this);
        }

        @Nullable
        @Override
        protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
            return null;
        }
    }

    private record ScopedValue(@NotNull SQLQueryValueExpression expression, @NotNull SQLQueryLexicalScope scope, boolean action) {
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitTableStatementInsert(this, arg);
    }
}
