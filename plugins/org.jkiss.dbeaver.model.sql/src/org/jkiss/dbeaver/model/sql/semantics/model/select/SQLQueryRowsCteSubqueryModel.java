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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes subquery of a common table expression
 */
public class SQLQueryRowsCteSubqueryModel extends SQLQueryRowsSourceModel {
    @Nullable
    public final SQLQuerySymbolEntry subqueryName;
    @NotNull
    public final List<SQLQuerySymbolEntry> columNames;
    @Nullable
    public final SQLQueryRowsSourceModel source;
    @Nullable
    private final SQLQueryLexicalScope sourceTailScope;
    @Nullable
    private final TraversalClause search;
    @Nullable
    private final TraversalClause cycle;

    @NotNull
    public static SQLQueryRowsCteSubqueryModel recognize(
        @NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode syntax, @Nullable SQLQueryRowsSourceModel source
    ) {
        STMTreeNode name = syntax.findFirstChildOfName(STMKnownRuleNames.queryName);
        STMTreeNode columns = syntax.findFirstChildOfName(STMKnownRuleNames.columnNameList);
        STMTreeNode body = syntax.findFirstChildOfName(STMKnownRuleNames.subquery);
        STMTreeNode close = body == null ? null : body.findFirstChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
        SQLQueryLexicalScope scope = null;
        if (close != null && source != null && source.getInterval().b + 1 < close.getRealInterval().a) {
            scope = new SQLQueryLexicalScope();
            scope.setInterval(Interval.of(source.getInterval().b + 1, close.getRealInterval().a - 1));
        }
        return new SQLQueryRowsCteSubqueryModel(syntax, name == null ? null : recognizer.collectIdentifier(name, null),
            columns == null ? List.of() : recognizer.collectColumnNameList(columns), source, scope,
            collectTraversalClause(recognizer, syntax.findFirstChildOfName(STMKnownRuleNames.cteSearchClause)),
            collectTraversalClause(recognizer, syntax.findFirstChildOfName(STMKnownRuleNames.cteCycleClause)));
    }

    @Nullable
    private static TraversalClause collectTraversalClause(@NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode node) {
        if (node == null) {
            return null;
        }
        STMTreeNode names = node.findFirstChildOfName(STMKnownRuleNames.columnNameList);
        return new TraversalClause(
            names == null ? List.of() : recognizer.collectColumnNameList(names),
            node.findChildrenOfName(STMKnownRuleNames.columnName).stream()
                .map(column -> recognizer.collectIdentifier(column, null)).filter(Objects::nonNull).toList(),
            node.findChildrenOfName(STMKnownRuleNames.valueExpression).stream()
                .map(expression -> recognizer.collectValueExpression(expression, null)).toList()
        );
    }

    private SQLQueryRowsCteSubqueryModel(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQuerySymbolEntry subqueryName,
        @NotNull List<SQLQuerySymbolEntry> columNames,
        @Nullable SQLQueryRowsSourceModel source,
        @Nullable SQLQueryLexicalScope sourceTailScope,
        @Nullable TraversalClause search,
        @Nullable TraversalClause cycle
    ) {
        super(syntaxNode, source);
        this.subqueryName = subqueryName;
        this.columNames = columNames;
        this.source = source;
        this.sourceTailScope = sourceTailScope;
        this.search = search;
        this.cycle = cycle;
        if (cycle != null) {
            cycle.markValues().forEach(this::registerSubnode);
        }
        
        if (sourceTailScope != null) {
            this.registerLexicalScope(sourceTailScope);
        }
    }

    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.subqueryName != null) {
            if (this.subqueryName.isNotClassified()) {
                this.subqueryName.getSymbol().setDefinition(this.subqueryName);
                if (this.subqueryName.isNotClassified()) {
                    this.subqueryName.getSymbol().setSymbolClass(SQLQuerySymbolClass.TABLE_ALIAS);
                }
            }
        }
        if (this.source != null) {
            this.source.resolveRowSources(context, statistics);
        }
        if (this.cycle != null) {
            for (SQLQueryValueExpression markValue : this.cycle.markValues()) {
                markValue.resolveRowSources(context, statistics);
            }
        }
        return context.reset();
    }

    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.source != null) {
            this.setTailOrigin(this.source.getTailOrigin());
            if (this.sourceTailScope != null && this.source.getTailOrigin() != null) {
                this.sourceTailScope.setSymbolsOrigin(this.source.getTailOrigin());
            }

            SQLQueryRowsDataContext rows = this.columNames.isEmpty() ? this.source.getRowsDataContext()
                : SQLQueryRowsCorrelatedSourceModel.prepareColumnsCorrelation(this.source.getRowsDataContext(), this.columNames, this);
            if (this.search == null && this.cycle == null) {
                return rows;
            }
            List<SQLQueryResultColumn> columns = new ArrayList<>(rows.getColumnsList());
            appendTraversalColumns(this.search, false, rows, columns, statistics);
            appendTraversalColumns(this.cycle, true, rows, columns, statistics);
            return this.getRowsSources().makeTuple(this, List.copyOf(columns), rows.getPseudoColumnsList());
        } else {
            return context.getRowsSources().makeEmptyTuple();
        }
    }

    private void appendTraversalColumns(
        @Nullable TraversalClause clause, boolean cycle, @NotNull SQLQueryRowsDataContext rows,
        @NotNull List<SQLQueryResultColumn> columns, @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (clause == null) {
            return;
        }
        var origin = new SQLQuerySymbolOrigin.ColumnNameFromRowsData(rows);
        for (SQLQuerySymbolEntry input : clause.inputs()) {
            var column = rows.resolveColumn(statistics.getMonitor(), input.getName());
            if (input.isNotClassified() && (column != null || !rows.getRowsSources().hasUnresolvedSource())) {
                SQLQuerySemanticUtils.propagateColumnDefinition(input, column, statistics, origin);
            }
        }
        SQLQueryExprType markerType = SQLQueryExprType.BOOLEAN;
        if (cycle && !clause.markValues().isEmpty()) {
            SQLQueryRowsDataContext values = this.getRowsSources().makeEmptyTuple();
            for (SQLQueryValueExpression value : clause.markValues()) {
                if (!value.tryResolveValueRelations(values, statistics)) {
                    return;
                }
            }
            markerType = clause.markValues().getFirst().getValueType();
        }
        for (int i = 0; i < clause.outputs().size(); i++) {
            SQLQuerySymbolEntry name = clause.outputs().get(i);
            if (name.isNotClassified()) {
                name.getSymbol().setDefinition(name);
                name.getSymbol().setSymbolClass(SQLQuerySymbolClass.COLUMN_DERIVED);
            }
            // Sequence and path types are dialect-dependent composite values.
            columns.add(new SQLQueryResultColumn(columns.size(), name.getSymbol(), this, null, null,
                cycle && i == 0 ? markerType : SQLQueryExprType.UNKNOWN));
        }
    }

    private record TraversalClause(
        @NotNull List<SQLQuerySymbolEntry> inputs, @NotNull List<SQLQuerySymbolEntry> outputs,
        @NotNull List<SQLQueryValueExpression> markValues
    ) {
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T node) {
        return visitor.visitRowsCteSubquery(this, node);
    }
}
