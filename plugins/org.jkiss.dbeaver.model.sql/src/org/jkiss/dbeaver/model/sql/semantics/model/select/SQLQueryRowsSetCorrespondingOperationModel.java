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
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySemanticUtils;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMTreeTermNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Represents INTERSECT, UNION, EXCEPT and MINUS operations.
 */
public class SQLQueryRowsSetCorrespondingOperationModel extends SQLQueryRowsSetOperationModel
    implements SQLQueryNodeModel.NodeSubtreeTraverseControl<SQLQueryRowsSourceModel, SQLQueryRowsDataContext> {

    @NotNull
    private final List<SQLQuerySymbolEntry> correspondingColumnNames;
    @NotNull
    private final SQLQueryRowsSetCorrespondingOperationKind kind;
    @NotNull
    private final ColumnMatching columnMatching;
    @Nullable
    private final SQLQueryLexicalScope matchingScope;

    private enum ColumnMatching {
        POSITIONAL, CORRESPONDING, STRICT_CORRESPONDING, BY_NAME
    }

    public SQLQueryRowsSetCorrespondingOperationModel(
        @NotNull Interval range,
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryRowsSourceModel left,
        @NotNull SQLQueryRowsSourceModel right,
        @NotNull List<SQLQuerySymbolEntry> correspondingColumnNames,
        @NotNull SQLQueryRowsSetCorrespondingOperationKind kind
    ) {
        this(range, syntaxNode, left, right, correspondingColumnNames, kind,
            correspondingColumnNames.isEmpty() ? ColumnMatching.POSITIONAL : ColumnMatching.CORRESPONDING, null);
    }

    private SQLQueryRowsSetCorrespondingOperationModel(
        @NotNull Interval range,
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryRowsSourceModel left,
        @NotNull SQLQueryRowsSourceModel right,
        @NotNull List<SQLQuerySymbolEntry> correspondingColumnNames,
        @NotNull SQLQueryRowsSetCorrespondingOperationKind kind,
        @NotNull ColumnMatching columnMatching,
        @Nullable SQLQueryLexicalScope matchingScope
    ) {
        super(range, syntaxNode, left, right);
        this.correspondingColumnNames = correspondingColumnNames;
        this.kind = kind;
        this.columnMatching = columnMatching;
        this.matchingScope = matchingScope;
        if (matchingScope != null) {
            this.registerLexicalScope(matchingScope);
        }
    }

    @NotNull
    public static SQLQueryRowsSetCorrespondingOperationModel recognize(
        @NotNull Interval range,
        @NotNull STMTreeNode syntaxNode,
        @NotNull SQLQueryRowsSourceModel left,
        @NotNull SQLQueryRowsSourceModel right,
        @NotNull SQLQueryRowsSetCorrespondingOperationKind kind,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        STMTreeNode spec = syntaxNode.findFirstChildOfName(STMKnownRuleNames.correspondingSpec);
        if (spec == null) {
            return new SQLQueryRowsSetCorrespondingOperationModel(range, syntaxNode, left, right, List.of(), kind);
        }
        ColumnMatching matching = ColumnMatching.CORRESPONDING;
        if (spec.findFirstNonErrorChild() instanceof STMTreeTermNode keyword) {
            if (keyword.getSymbol().getType() == SQLStandardParser.BY) {
                matching = ColumnMatching.BY_NAME;
            } else if (keyword.getTextContent().equalsIgnoreCase("STRICT")) {
                matching = ColumnMatching.STRICT_CORRESPONDING;
            }
        }
        STMTreeNode open = spec.findFirstChildOfName(STMKnownRuleNames.LEFT_PAREN_TERM);
        if (open == null) {
            return new SQLQueryRowsSetCorrespondingOperationModel(range, syntaxNode, left, right, List.of(), kind, matching, null);
        }
        try (var holder = recognizer.openScope()) {
            STMTreeNode close = spec.findLastChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
            int end = close == null ? spec.getRealInterval().b : close.getRealInterval().a;
            holder.lexicalScope.setInterval(Interval.of(open.getRealInterval().b + 1, end));
            STMTreeNode list = spec.findFirstChildOfName(STMKnownRuleNames.correspondingColumnList);
            List<SQLQuerySymbolEntry> names = list == null ? List.of()
                : recognizer.collectColumnNameList(list).stream().filter(Objects::nonNull).toList();
            return new SQLQueryRowsSetCorrespondingOperationModel(range, syntaxNode, left, right, names, kind, matching, holder.lexicalScope);
        }
    }

    @NotNull
    public SQLQueryRowsSetCorrespondingOperationKind getKind() {
        return this.kind;
    }

    @NotNull
    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.left.resolveRowSources(context, statistics);
        this.right.resolveRowSources(context, statistics);
        return context.reset();
    }

    @Override
    public boolean delayRestChildren() {
        // Recursive positional UNIONs publish the anchor shape before the recursive operand is resolved.
        return this.columnMatching == ColumnMatching.POSITIONAL;
    }

    @NotNull
    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsDataContext leftData = this.left.getRowsDataContext();
        if (this.columnMatching == ColumnMatching.POSITIONAL) {
            return leftData;
        }

        SQLDialect dialect = this.getRowsSources().getDialect();
        Map<String, SQLQueryResultColumn> leftColumns = indexNamedColumns(leftData, dialect);
        Map<String, SQLQueryResultColumn> rightColumns = indexNamedColumns(this.right.getRowsDataContext(), dialect);
        List<SQLQueryResultColumn> aligned = new ArrayList<>();
        // Keep the left shape for STRICT CORRESPONDING while either input may have incomplete column metadata.
        for (var entry : leftColumns.entrySet()) {
            SQLQueryResultColumn rightColumn = rightColumns.get(entry.getKey());
            if (rightColumn != null || this.columnMatching != ColumnMatching.CORRESPONDING) {
                aligned.add(this.combineColumns(aligned.size(), entry.getValue(), rightColumn));
            }
        }
        // BY NAME can retain one-sided columns in some dialects. This models the output shape for binding.
        if (this.columnMatching == ColumnMatching.BY_NAME) {
            for (var entry : rightColumns.entrySet()) {
                if (!leftColumns.containsKey(entry.getKey())) {
                    aligned.add(this.combineColumns(aligned.size(), null, entry.getValue()));
                }
            }
        }
        SQLQueryRowsDataContext result = this.getRowsSources().makeTuple(aligned, List.of());
        if (this.matchingScope != null || !this.correspondingColumnNames.isEmpty()) {
            var origin = new SQLQuerySymbolOrigin.ColumnNameFromRowsData(result);
            if (this.matchingScope != null) {
                this.matchingScope.setSymbolsOrigin(origin);
            }
            List<SQLQueryResultColumn> selected = new ArrayList<>();
            for (SQLQuerySymbolEntry name : this.correspondingColumnNames) {
                String key = SQLUtils.identifierToCanonicalForm(dialect, name.getName(), true, false);
                SQLQueryResultColumn leftColumn = leftColumns.get(key);
                SQLQueryResultColumn rightColumn = rightColumns.get(key);
                // Keep editor binding for a listed column even if only one input currently exposes it.
                SQLQueryResultColumn definition = leftColumn == null ? rightColumn : leftColumn;
                if (definition != null) {
                    if (name.isNotClassified()) {
                        SQLQuerySemanticUtils.propagateColumnDefinition(name, definition, statistics, origin);
                    }
                    selected.add(this.combineColumns(selected.size(), leftColumn, rightColumn));
                } else {
                    name.setOrigin(origin);
                }
            }
            result = this.getRowsSources().makeTuple(selected, List.of());
        }
        this.setTailOrigin(new SQLQuerySymbolOrigin.RowsDataRef(result));
        return result;
    }

    @NotNull
    private static Map<String, SQLQueryResultColumn> indexNamedColumns(
        @NotNull SQLQueryRowsDataContext data,
        @NotNull SQLDialect dialect
    ) {
        Map<String, SQLQueryResultColumn> columns = new LinkedHashMap<>();
        for (SQLQueryResultColumn column : data.getColumnsList()) {
            String name = column.symbol.getName();
            // Unnamed expressions share a placeholder; it is not a column name to align on.
            if (!name.equals("?")) {
                columns.putIfAbsent(SQLUtils.identifierToCanonicalForm(dialect, name, true, false), column);
            }
        }
        return columns;
    }

    @NotNull
    private SQLQueryResultColumn combineColumns(
        int index,
        @Nullable SQLQueryResultColumn left,
        @Nullable SQLQueryResultColumn right
    ) {
        SQLQueryResultColumn representative = left == null ? Objects.requireNonNull(right) : left;
        SQLQueryExprType type = left == null || right == null ? representative.type
            : SQLQueryExprType.tryCombineIfMatches(left.type, right.type);
        return new SQLQueryResultColumn(index, representative.symbol, this, null, null,
            type == null ? SQLQueryExprType.UNKNOWN : type);
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitRowsSetCorrespondingOp(this, arg);
    }
}

