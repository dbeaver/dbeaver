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
package org.jkiss.dbeaver.model.sql.semantics.model.ddl;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableValueModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSEntity;

import java.util.*;

public class SQLQueryTableCreateModel extends SQLQueryModelContent {

    private record LikeSource(
        @NotNull SQLQueryRowsTableDataModel table,
        @Nullable SQLQueryLexicalScope columnScope,
        @NotNull List<SQLQueryValueExpression> columnExpressions
    ) {
    }

    @Nullable
    private final SQLQueryComplexName tableName;
    @NotNull
    private final List<SQLQueryColumnSpec> columns;
    @NotNull
    private final List<SQLQueryTableConstraintSpec> constraints;
    @Nullable
    private final SQLQueryRowsSourceModel sourceQuery;
    @NotNull
    private final List<LikeSource> likeSources;

    private SQLQueryTableCreateModel(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryComplexName tableName,
        @NotNull List<SQLQueryColumnSpec> columns,
        @NotNull List<SQLQueryTableConstraintSpec> constraints,
        @Nullable SQLQueryRowsSourceModel sourceQuery,
        @NotNull List<LikeSource> likeSources
    ) {
        super(syntaxNode.getRealInterval(), syntaxNode);
        this.tableName = tableName;
        this.columns = List.copyOf(columns);
        this.constraints = List.copyOf(constraints);
        this.sourceQuery = sourceQuery;
        this.likeSources = List.copyOf(likeSources);

        this.columns.forEach(super::registerSubnode);
        this.constraints.forEach(super::registerSubnode);
        if (sourceQuery != null) {
            this.registerSubnode(sourceQuery);
        }
        for (LikeSource source : this.likeSources) {
            this.registerSubnode(source.table());
            source.columnExpressions().forEach(super::registerSubnode);
            if (source.columnScope() != null) {
                this.registerLexicalScope(source.columnScope());
            }
        }
    }

    @Nullable
    public SQLQueryComplexName getTableName() {
        return this.tableName;
    }

    @NotNull
    public List<SQLQueryColumnSpec> getColumns() {
        return this.columns;
    }

    @NotNull
    public List<SQLQueryTableConstraintSpec> getConstraints() {
        return this.constraints;
    }

    @Override
    public void resolveObjectAndRowsReferences(@NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics) {
        if (this.sourceQuery != null) {
            this.sourceQuery.resolveRowSources(context, statistics);
        }
        for (LikeSource source : this.likeSources) {
            source.table().resolveRowSources(context, statistics);
        }
        for (SQLQueryColumnSpec columnSpec : this.columns) {
            columnSpec.resolveDeclaredType(context, statistics);
        }
        if (this.tableName != null && this.tableName.isNotClassified() && !this.tableName.parts.isEmpty()) {

            SQLQuerySymbolOrigin nameOrigin = new SQLQuerySymbolOrigin.DbObjectRef(context, RelationalObjectType.TYPE_TABLE);
            if (this.tableName.invalidPartsCount > 0) {
                SQLQuerySemanticUtils.performPartialResolution(
                    context,
                    statistics,
                    this.tableName,
                    nameOrigin,
                    SQLQuerySymbolOrigin.DbObjectFilterMode.TABLE,
                    SQLQuerySymbolClass.ERROR
                );
                statistics.appendError(this.getSyntaxNode(), "Invalid table name");
            } else {
                List<DBSEntity> realTables = context.getConnectionInfo().findRealTables(statistics.getMonitor(), this.tableName.stringParts);
                DBSEntity realTable = realTables.size() == 1 ? realTables.getFirst() : null;

                if (realTable != null) {
                    SQLQuerySemanticUtils.setNamePartsDefinition(
                        context, this.tableName, realTable, nameOrigin, SQLQuerySymbolOrigin.DbObjectFilterMode.TABLE
                    );
                } else {
                    SQLQuerySemanticUtils.performPartialResolution(
                        context,
                        statistics,
                        this.tableName,
                        nameOrigin,
                        SQLQuerySymbolOrigin.DbObjectFilterMode.TABLE,
                        SQLQuerySymbolClass.TABLE
                    );
                }
            }


            SQLQueryRowsTableValueModel virtualTableRows = new SQLQueryRowsTableValueModel(this.getSyntaxNode(), Collections.emptyList(), false);

            List<SQLQueryResultColumn> columns = new ArrayList<>(this.columns.size());
            for (SQLQueryColumnSpec columnSpec : this.columns) {
                SQLQuerySymbolEntry columnNameEntry = columnSpec.getColumnName();
                SQLQuerySymbol columnName;
                if (columnNameEntry != null) {
                    columnName = columnNameEntry.getSymbol();
                    if (columnNameEntry.isNotClassified()) {
                        columnName.setDefinition(columnNameEntry);
                        columnName.setSymbolClass(SQLQuerySymbolClass.COLUMN);
                    }
                } else {
                    columnName = new SQLQuerySymbol("?");
                }

                columns.add(new SQLQueryResultColumn(
                    columns.size(), columnName, virtualTableRows, null, null,
                    columnSpec.getDeclaredColumnType()
                ));
            }
            SQLQueryRowsDataContext tableContext = context.makeTuple(null, columns, Collections.emptyList());

            for (SQLQueryColumnSpec columnSpec : this.columns) {
                if (!columnSpec.tryResolveRelations(context, tableContext, statistics)) {
                    return;
                }
            }

            for (SQLQueryTableConstraintSpec constraintSpec : this.constraints) {
                if (!constraintSpec.tryResolveRelations(context, tableContext, statistics)) {
                    return;
                }
            }

        }

    }

    @Override
    public boolean tryResolveValueRelations(@NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics) {
        for (LikeSource source : this.likeSources) {
            SQLQueryLexicalScope columnScope = source.columnScope();
            if (columnScope == null) {
                continue;
            }
            if (!source.table().tryResolveValueRelations(context, statistics)) {
                return false;
            }
            // Each LIKE list sees only its own source, even inside a mixed table element list.
            SQLQueryRowsDataContext sourceData = source.table().getRowsDataContext();
            for (SQLQueryValueExpression expression : source.columnExpressions()) {
                expression.resolveRowSources(sourceData.getRowsSources(), statistics);
                if (!expression.tryResolveValueRelations(sourceData, statistics)) {
                    return false;
                }
            }
            columnScope.setSymbolsOrigin(new SQLQuerySymbolOrigin.RowsDataRef(sourceData));
        }
        return this.sourceQuery == null || this.sourceQuery.tryResolveValueRelations(context, statistics);
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, T arg) {
        return visitor.visitCreateTable(this, arg);
    }

    @NotNull
    public static SQLQueryTableCreateModel recognize(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode node) {
        SQLQueryComplexName tableName = recognizer.collectTableName(node);

        LinkedList<SQLQueryColumnSpec> columns = new LinkedList<>();
        LinkedList<SQLQueryTableConstraintSpec> constraints = new LinkedList<>();
        List<LikeSource> likeSources = new ArrayList<>();

        STMTreeNode likeClause = node.findFirstChildOfName(STMKnownRuleNames.createTableLikeClause);
        if (likeClause != null) {
            likeSources.add(recognizeLikeSource(recognizer, likeClause));
        }
        STMTreeNode elementsNode = node.findFirstChildOfName(STMKnownRuleNames.tableElementList);
        if (elementsNode != null) {
            for (STMTreeNode elementNode : elementsNode.findChildrenOfName(STMKnownRuleNames.tableElement)) {
                STMTreeNode payloadNode = elementNode.findFirstNonErrorChild();
                if (payloadNode != null) {
                    switch (payloadNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_columnDefinition ->
                            columns.addLast(SQLQueryColumnSpec.recognize(recognizer, payloadNode));
                        case SQLStandardParser.RULE_tableConstraintDefinition ->
                            constraints.addLast(SQLQueryTableConstraintSpec.recognize(recognizer, payloadNode));
                        case SQLStandardParser.RULE_createTableLikeClause ->
                            likeSources.add(recognizeLikeSource(recognizer, payloadNode));
                    }
                }
            }
        }
        STMTreeNode asQuery = node.findFirstChildOfName(STMKnownRuleNames.createTableAsQuery);
        STMTreeNode query = asQuery == null ? null : asQuery.findFirstChildOfName(STMKnownRuleNames.directSubqueryExpression);
        SQLQueryRowsSourceModel source = query == null ? null : recognizer.collectQueryExpression(query);
        return new SQLQueryTableCreateModel(node, tableName, columns, constraints, source, likeSources);
    }

    @NotNull
    private static LikeSource recognizeLikeSource(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode clause) {
        STMTreeNode tableName = clause.findFirstChildOfName(STMKnownRuleNames.tableName);
        SQLQueryRowsTableDataModel table = tableName == null
            ? new SQLQueryRowsTableDataModel(clause, null, true)
            : recognizer.collectTableReference(tableName, true);
        STMTreeNode columns = clause.findFirstChildOfName(STMKnownRuleNames.createTableLikeColumns);
        if (columns == null) {
            return new LikeSource(table, null, List.of());
        }
        STMTreeNode selectList = columns.findFirstChildOfName(STMKnownRuleNames.selectList);
        if (selectList == null) {
            return new LikeSource(table, null, List.of());
        }

        try (var holder = recognizer.openScope()) {
            holder.lexicalScope.setInterval(columns.getRealInterval());
            List<SQLQueryValueExpression> expressions = new ArrayList<>();
            for (STMTreeNode item : selectList.findChildrenOfName(STMKnownRuleNames.selectSublist)) {
                STMTreeNode derivedColumn = item.findFirstChildOfName(STMKnownRuleNames.derivedColumn);
                STMTreeNode expression = derivedColumn == null ? null : derivedColumn.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                if (expression != null) {
                    expressions.add(recognizer.collectValueExpression(expression, holder.lexicalScope));
                }
            }
            return new LikeSource(table, holder.lexicalScope, List.copyOf(expressions));
        }
    }
}
