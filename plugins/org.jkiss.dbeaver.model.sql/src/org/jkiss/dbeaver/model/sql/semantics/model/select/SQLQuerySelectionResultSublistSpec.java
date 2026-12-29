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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryComplexName;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SourceResolutionResult;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Describes a fragment of the selection result
 */
public abstract class SQLQuerySelectionResultSublistSpec extends SQLQueryNodeModel {

    record StarModifiers(
        @NotNull List<SQLQuerySymbolEntry> excluded,
        @NotNull List<SQLQueryComplexName> qualifiedExcluded,
        @NotNull List<StarReplacement> replacements
    ) {
    }

    record StarReplacement(@NotNull SQLQuerySymbolEntry target, @NotNull SQLQueryValueExpression expression) {
    }

    @Nullable
    private final StarModifiers starModifiers;

    protected SQLQuerySelectionResultSublistSpec(@NotNull STMTreeNode syntaxNode) {
        this(syntaxNode, null);
    }

    SQLQuerySelectionResultSublistSpec(@NotNull STMTreeNode syntaxNode, @Nullable StarModifiers starModifiers) {
        super(syntaxNode.getRealInterval(), syntaxNode);
        this.starModifiers = starModifiers;
        if (starModifiers != null) {
            for (StarReplacement replacement : starModifiers.replacements()) {
                this.registerSubnode(replacement.expression());
            }
        }
    }

    @Nullable
    @Override
    public abstract SQLQuerySymbolClass getAssociatedSymbolClass();

    protected abstract void collectColumns(
        @NotNull SQLQueryRowsDataContext knownValues,
        @NotNull SQLQueryRowsProjectionModel rowsSourceModel,
        @NotNull SQLQueryRecognitionContext statistics,
        @NotNull LinkedList<SQLQueryResultColumn> resultColumns
    );

    protected void collectStarColumns(
        @Nullable SQLQueryRowsDataContext starValues,
        @NotNull SQLQueryRowsDataContext queryInput,
        @NotNull SQLQueryRowsProjectionModel rowsSourceModel,
        @NotNull SQLQueryRecognitionContext statistics,
        @NotNull LinkedList<SQLQueryResultColumn> resultColumns
    ) {
        List<SQLQueryResultColumn> columns = starValues == null ? List.of() : starValues.getColumnsList();
        if (this.starModifiers == null) {
            this.collectForeignColumns(columns, rowsSourceModel, resultColumns);
            return;
        }

        SQLDialect dialect = queryInput.getRowsSources().getDialect();
        SQLQuerySymbolOrigin origin = starValues == null ? null : new SQLQuerySymbolOrigin.ColumnNameFromRowsData(starValues);
        Map<String, SQLQueryResultColumn> namedColumns = indexStarColumns(dialect, columns);

        Set<String> excluded = new HashSet<>();
        for (SQLQuerySymbolEntry target : this.starModifiers.excluded()) {
            String key = SQLUtils.identifierToCanonicalForm(dialect, target.getName(), true, false);
            this.bindStarTarget(target, namedColumns.get(key), origin, statistics);
            excluded.add(key);
        }

        if (!this.starModifiers.qualifiedExcluded().isEmpty() && !columns.isEmpty()) {
            Set<SQLQueryResultColumn> qualifiedExcluded = resolveQualifiedStarExclusions(
                this.starModifiers.qualifiedExcluded(), columns, queryInput, statistics
            );
            if (!qualifiedExcluded.isEmpty()) {
                columns = columns.stream().filter(column -> !qualifiedExcluded.contains(column)).toList();
                namedColumns = indexStarColumns(dialect, columns);
            }
        }

        Map<String, SQLQueryExprType> replacements = new HashMap<>();
        for (StarReplacement replacement : this.starModifiers.replacements()) {
            String key = SQLUtils.identifierToCanonicalForm(dialect, replacement.target().getName(), true, false);
            SQLQueryResultColumn target = excluded.contains(key) ? null : namedColumns.get(key);
            this.bindStarTarget(replacement.target(), target, origin, statistics);

            // Replacement operands see the original SELECT input, including excluded columns.
            SQLQueryValueExpression expression = replacement.expression();
            expression.resolveRowSources(queryInput.getRowsSources(), statistics);
            if (expression.tryResolveValueRelations(queryInput, statistics) && target != null) {
                replacements.put(key, expression.getValueType());
            }
        }

        for (SQLQueryResultColumn column : columns) {
            String name = column.symbol.getName();
            String key = name.equals("?") ? null : SQLUtils.identifierToCanonicalForm(dialect, name, true, false);
            if (!excluded.contains(key)) {
                SQLQueryExprType replacementType = replacements.get(key);
                resultColumns.add(new SQLQueryResultColumn(
                    resultColumns.size(), column.symbol, rowsSourceModel,
                    replacementType == null ? column.realSource : null,
                    replacementType == null ? column.realAttr : null,
                    replacementType == null ? column.type : replacementType
                ));
            }
        }
    }

    @NotNull
    private static Map<String, SQLQueryResultColumn> indexStarColumns(
        @NotNull SQLDialect dialect,
        @NotNull List<SQLQueryResultColumn> columns
    ) {
        Map<String, SQLQueryResultColumn> namedColumns = new HashMap<>();
        for (SQLQueryResultColumn column : columns) {
            String name = column.symbol.getName();
            if (!name.equals("?")) {
                namedColumns.putIfAbsent(SQLUtils.identifierToCanonicalForm(dialect, name, true, false), column);
            }
        }
        return namedColumns;
    }

    @NotNull
    private static Set<SQLQueryResultColumn> resolveQualifiedStarExclusions(
        @NotNull List<SQLQueryComplexName> targets,
        @NotNull List<SQLQueryResultColumn> columns,
        @NotNull SQLQueryRowsDataContext queryInput,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        Set<SQLQueryResultColumn> excluded = new HashSet<>();
        for (SQLQueryComplexName name : targets) {
            SQLQueryComplexName qualifier = name.trimEnd();
            if (qualifier == null || name.invalidPartsCount != 0) {
                continue;
            }
            SourceResolutionResult source = queryInput.getRowsSources().findReferencedSourceExact(qualifier);
            if (source == null || !source.source.isResolved()) {
                continue;
            }
            SQLQuerySymbolEntry target = name.parts.getLast();
            SQLQueryResultColumn column = source.source.getRowsDataContext().resolveColumn(statistics.getMonitor(), target.getName());
            // A resolved name can still refer to a column outside this wildcard's expansion.
            if (column != null && columns.contains(column)) {
                SQLQuerySemanticUtils.setNamePartsDefinition(qualifier, source, new SQLQuerySymbolOrigin.RowsDataRef(queryInput));
                var origin = new SQLQuerySymbolOrigin.ColumnRefFromReferencedContext(source);
                SQLQuerySemanticUtils.propagateColumnDefinition(target, column, statistics, origin);
                excluded.add(column);
            }
        }
        return excluded;
    }

    private void bindStarTarget(
        @NotNull SQLQuerySymbolEntry target,
        @Nullable SQLQueryResultColumn column,
        @Nullable SQLQuerySymbolOrigin origin,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (column != null) {
            SQLQuerySemanticUtils.propagateColumnDefinition(target, column, statistics, origin);
        } else if (origin != null) {
            // Input metadata may be unavailable; an unmatched modifier never adds a result column.
            target.setOrigin(origin);
        }
    }

    protected void collectForeignColumns(
        @NotNull List<SQLQueryResultColumn> foreignColumns,
        @NotNull SQLQueryRowsProjectionModel rowsSourceModel,
        @NotNull LinkedList<SQLQueryResultColumn> resultColumns
    ) {
        for (SQLQueryResultColumn c : foreignColumns) {
            resultColumns.addLast(
                new SQLQueryResultColumn(resultColumns.size(), c.symbol, rowsSourceModel, c.realSource, c.realAttr, c.type)
            );
        }
    }
}
