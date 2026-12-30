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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;

/** Oracle INSERT ALL/FIRST: one query feeds all destinations and their branch expressions. */
public final class SQLQueryMultiInsertModel extends SQLQueryModelContent {
    @Nullable
    private final SQLQueryRowsSourceModel source;
    @NotNull
    private final List<Destination> destinations;
    @NotNull
    private final List<ScopedValue> expressions;
    @Nullable
    private SQLQueryRowsSourceContext expressionSources;

    private SQLQueryMultiInsertModel(
        @NotNull STMTreeNode syntax, @Nullable SQLQueryRowsSourceModel source,
        @NotNull List<Destination> destinations, @NotNull List<ScopedValue> expressions
    ) {
        super(syntax.getRealInterval(), syntax, source);
        this.source = source;
        this.destinations = List.copyOf(destinations);
        this.expressions = List.copyOf(expressions);
        for (Destination destination : destinations) {
            this.registerSubnode(destination.table());
        }
        for (ScopedValue expression : expressions) {
            this.registerSubnode(expression.value());
            this.registerLexicalScope(expression.scope());
        }
    }

    @NotNull
    static SQLQueryMultiInsertModel recognize(
        @NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode syntax, @NotNull STMTreeNode multi
    ) {
        STMTreeNode query = multi.findFirstChildOfName(STMKnownRuleNames.directSubqueryExpression);
        var source = query == null ? null : recognizer.collectQueryExpression(query);
        List<Destination> destinations = new ArrayList<>();
        List<ScopedValue> expressions = new ArrayList<>();
        collectDestinations(recognizer, multi, destinations, expressions);
        for (STMTreeNode branch : multi.findChildrenOfName(STMKnownRuleNames.oracleInsertWhen)) {
            collectExpression(recognizer, branch.findFirstChildOfName(STMKnownRuleNames.searchCondition), expressions);
            collectDestinations(recognizer, branch, destinations, expressions);
        }
        STMTreeNode otherwise = multi.findFirstChildOfName(STMKnownRuleNames.oracleInsertElse);
        if (otherwise != null) {
            collectDestinations(recognizer, otherwise, destinations, expressions);
        }
        return new SQLQueryMultiInsertModel(syntax, source, destinations, expressions);
    }

    private static void collectDestinations(
        @NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode parent,
        @NotNull List<Destination> destinations, @NotNull List<ScopedValue> expressions
    ) {
        for (STMTreeNode into : parent.findChildrenOfName(STMKnownRuleNames.oracleInsertInto)) {
            STMTreeNode table = into.findFirstChildOfName(STMKnownRuleNames.tableName);
            STMTreeNode columns = into.findFirstChildOfName(STMKnownRuleNames.insertColumnList);
            if (table != null) {
                destinations.add(new Destination(recognizer.collectTableReference(table, false),
                    columns == null ? List.of() : recognizer.collectColumnNameList(columns)));
            }
            STMTreeNode values = into.findFirstChildOfName(STMKnownRuleNames.oracleInsertValues);
            STMTreeNode row = values == null ? null : values.findFirstChildOfName(STMKnownRuleNames.rowValueConstructorList);
            if (row != null) {
                for (STMTreeNode element : row.findChildrenOfName(STMKnownRuleNames.rowValueConstructorElement)) {
                    collectExpression(recognizer, element.findFirstChildOfName(STMKnownRuleNames.valueExpression), expressions);
                }
            }
        }
    }

    private static void collectExpression(
        @NotNull SQLQueryModelRecognizer recognizer, @Nullable STMTreeNode syntax, @NotNull List<ScopedValue> expressions
    ) {
        if (syntax != null) {
            try (var holder = recognizer.openScope()) {
                holder.lexicalScope.setInterval(syntax.getRealInterval());
                expressions.add(new ScopedValue(recognizer.collectValueExpression(syntax, holder.lexicalScope), holder.lexicalScope));
            }
        }
    }

    @Override
    public void resolveObjectAndRowsReferences(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.expressionSources = context.reset();
        if (this.source != null) {
            this.source.resolveRowSources(context, statistics);
        }
        for (Destination destination : this.destinations) {
            destination.table().resolveRowSources(context, statistics);
        }
        for (ScopedValue expression : this.expressions) {
            expression.value().resolveRowSources(this.expressionSources, statistics);
        }
    }

    @Override
    public boolean tryResolveValueRelations(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.source != null && !this.source.tryResolveValueRelations(context, statistics)) {
            return false;
        }
        // The destination expressions see the SELECT list, not the relations behind it or any destination.
        SQLQueryRowsDataContext projection = this.source == null || this.expressionSources == null ? context
            : this.expressionSources.makeTuple(this.source.getRowsDataContext().getColumnsList(), List.of());
        for (ScopedValue expression : this.expressions) {
            if (!expression.value().tryResolveValueRelations(projection, statistics)) {
                return false;
            }
            expression.scope().setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(projection));
        }
        for (Destination destination : this.destinations) {
            if (!destination.table().tryResolveValueRelations(context, statistics)) {
                return false;
            }
            var rows = destination.table().getRowsDataContext();
            var origin = new SQLQuerySymbolOrigin.ColumnNameFromRowsData(rows);
            for (SQLQuerySymbolEntry name : destination.columns()) {
                var column = rows.resolveColumn(statistics.getMonitor(), name.getName());
                if (name.isNotClassified() && (column != null || !rows.getRowsSources().hasUnresolvedSource())) {
                    SQLQuerySemanticUtils.propagateColumnDefinition(name, column, statistics, origin);
                }
            }
        }
        return true;
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitMultiInsert(this, arg);
    }

    private record Destination(@NotNull SQLQueryRowsTableDataModel table, @NotNull List<SQLQuerySymbolEntry> columns) {
    }

    private record ScopedValue(@NotNull SQLQueryValueExpression value, @NotNull SQLQueryLexicalScope scope) {
    }
}
