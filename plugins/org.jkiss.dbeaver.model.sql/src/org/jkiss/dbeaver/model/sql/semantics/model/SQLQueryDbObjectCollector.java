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
package org.jkiss.dbeaver.model.sql.semantics.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.struct.DirectObjectReference;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolByDbObjectDefinition;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolDefinition;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionDummyContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.*;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.*;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.*;
import org.jkiss.dbeaver.model.sql.semantics.model.programmaticals.SQLQueryRoutineStatementModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.*;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.SQLQueryVariableDeclarationStatement;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectReference;
import org.jkiss.dbeaver.model.struct.DBSObjectType;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;

import java.util.*;
import java.util.function.Consumer;

/**
 * Collects objects from resolved symbols and model nodes without invoking recognition again.
 */
final class SQLQueryDbObjectCollector implements SQLQueryNodeModelVisitor<Void, Void> {
    private static final List<DBSObjectType> OBJECT_TYPES = List.of(
        RelationalObjectType.TYPE_SYNONYM,
        RelationalObjectType.TYPE_VIEW,
        RelationalObjectType.TYPE_TABLE,
        RelationalObjectType.TYPE_SCHEMA,
        RelationalObjectType.TYPE_CATALOG,
        RelationalObjectType.TYPE_TABLE_COLUMN,
        RelationalObjectType.TYPE_INDEX,
        RelationalObjectType.TYPE_CONSTRAINT,
        RelationalObjectType.TYPE_PROCEDURE,
        RelationalObjectType.TYPE_SEQUENCE,
        RelationalObjectType.TYPE_TRIGGER,
        RelationalObjectType.TYPE_DATA_TYPE,
        RelationalObjectType.TYPE_PACKAGE
    );

    @NotNull
    private final Set<Class<? extends DBSObject>> objectTypes;
    @NotNull
    private final Set<DBSObject> objects = new HashSet<>();
    @Nullable
    private final Set<STMTreeNode> accountedNames;

    private SQLQueryDbObjectCollector(@NotNull Set<Class<? extends DBSObject>> objectTypes, boolean trackNames) {
        this.objectTypes = objectTypes;
        this.accountedNames = trackNames ? new HashSet<>() : null;
    }

    @NotNull
    static DBSObjectReference[] collect(
        @NotNull SQLQueryModel model,
        @NotNull Set<Class<? extends DBSObject>> objectTypes,
        @Nullable Consumer<String> unresolvedTable
    ) {
        if (objectTypes.isEmpty() && unresolvedTable == null) {
            return new DBSObjectReference[0];
        }

        SQLQueryDbObjectCollector collector = new SQLQueryDbObjectCollector(objectTypes, unresolvedTable != null);
        Set<SQLQuerySymbolDefinition> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        model.getAllSymbols().forEach(entry -> collector.collectDefinition(entry, seen));

        Set<SQLQueryNodeModel> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<SQLQueryNodeModel> pending = new ArrayDeque<>();
        pending.add(model);
        while (!pending.isEmpty()) {
            SQLQueryNodeModel node = pending.removeFirst();
            if (visited.add(node)) {
                node.apply(collector, null);
                if (node.getSubnodes() != null) {
                    pending.addAll(node.getSubnodes());
                }
            }
        }

        if (unresolvedTable != null) {
            collector.reportUnresolvedTables(model, unresolvedTable);
        }
        return collector.objects.stream()
            .map(SQLQueryDbObjectCollector::makeReference)
            .toArray(DBSObjectReference[]::new);
    }

    @NotNull
    private static DBSObjectReference makeReference(@NotNull DBSObject object) {
        DBSObject container = object.getParentObject();
        if (container == null) {
            container = Objects.requireNonNullElse(object.getDataSource(), object);
        }
        return new DirectObjectReference(container, getObjectType(object), object);
    }

    private void collectDefinition(@Nullable SQLQuerySymbolDefinition definition, @NotNull Set<SQLQuerySymbolDefinition> seen) {
        while (definition != null && seen.add(definition)) {
            switch (definition) {
                case SQLQuerySymbolByDbObjectDefinition dbDefinition -> this.add(dbDefinition.getDbObject());
                case SQLQueryRowsTableDataModel table -> this.collectTable(table);
                case SQLQueryObjectDataModel object -> this.add(object.getObject());
                case SQLQuerySymbolEntry entry -> {
                    definition = entry.getDefinition();
                    continue;
                }
                default -> {
                }
            }
            break;
        }
    }

    private void collectTable(@NotNull SQLQueryRowsTableDataModel table) {
        this.add(table.getImmediateTargetObject());
        this.add(table.getTable());
        var name = table.getName();
        if (accountedNames != null && name != null && (table.getReferencedSource() != null
            || table.getTable() != null && !SQLQueryConnectionDummyContext.isDummyObject(table.getTable()))) {
            accountedNames.add(name.syntaxNode);
        }
    }

    private void reportUnresolvedTables(@NotNull SQLQueryModel model, @NotNull Consumer<String> unresolvedTable) {
        // Some statements (e.g. SHOW) have no rows model. Check coverage by occurrence, not by
        // name: the same spelling can be a CTE in one scope and a physical table in another.
        for (var node : STMUtils.expandSubtree(model.getSyntaxNode(), null, Set.of(STMKnownRuleNames.tableName))) {
            if (node instanceof SQLStandardParser.TableNameContext table && !accountedNames.contains(table)) {
                // Definition targets are described by SQLObjectOperationRecognizer.
                var parent = table.getParent();
                if (parent instanceof SQLStandardParser.CreateTableStatementContext
                    || parent instanceof SQLStandardParser.CreateViewStatementContext
                    || parent instanceof SQLStandardParser.AlterTableStatementContext
                    || parent instanceof SQLStandardParser.DropTableStatementContext
                    || parent instanceof SQLStandardParser.DropViewStatementContext) {
                    continue;
                }
                unresolvedTable.accept(table.getText());
            }
        }
    }

    private void collectType(@Nullable SQLQueryExprType type) {
        if (type != null && type.getTypedDbObject() instanceof DBSObject object) {
            this.add(object);
        }
    }

    private void add(@Nullable DBSObject object) {
        if (object != null && !SQLQueryConnectionDummyContext.isDummyObject(object)
            && this.objectTypes.stream().anyMatch(type -> type.isInstance(object))) {
            this.objects.add(object);
        }
    }

    @NotNull
    private static DBSObjectType getObjectType(@NotNull DBSObject object) {
        for (DBSObjectType type : OBJECT_TYPES) {
            if (type.getTypeClass().isInstance(object)) {
                return type == RelationalObjectType.TYPE_TABLE_COLUMN && object.getParentObject() instanceof DBSView
                    ? RelationalObjectType.TYPE_VIEW_COLUMN : type;
            }
        }
        return RelationalObjectType.TYPE_UNKNOWN;
    }

    @Override
    public Void visitRowsTableData(@NotNull SQLQueryRowsTableDataModel tableData, @Nullable Void arg) {
        this.collectTable(tableData);
        return null;
    }

    @Override
    public Void visitObjectReference(@NotNull SQLQueryObjectDataModel objectReference, @Nullable Void arg) {
        this.add(objectReference.getObject());
        return null;
    }

    @Override
    public Void visitRowsSelectIntoResult(@NotNull SQLQuerySelectIntoResultModel selectInto, @Nullable Void arg) {
        // Both children are registered; don't dispatch the result query again via the visitor's default.
        return null;
    }

    @Override
    public Void visitValueFunctionExpr(@NotNull SQLQueryValueFunctionExpression function, @Nullable Void arg) {
        this.add(function.getProcedure());
        return null;
    }

    @Override
    public Void visitValueAggregateCallExpr(@NotNull SQLQueryValueAggregateCallExpression aggregate, @Nullable Void arg) {
        return this.visitValueFunctionExpr(aggregate, arg);
    }

    @Override
    public Void visitValueTypeCastExpr(@NotNull SQLQueryValueTypeCastExpression cast, @Nullable Void arg) {
        this.collectType(cast.getValueType());
        return null;
    }

    @Override
    public Void visitColumnSpec(@NotNull SQLQueryColumnSpec column, @Nullable Void arg) {
        this.collectType(column.getDeclaredColumnType());
        return null;
    }

    @Override
    public Void visitVariableDeclarationStatement(
        @NotNull SQLQueryVariableDeclarationStatement statement, @Nullable Void arg
    ) {
        statement.getDeclarations().forEach(declaration -> this.collectType(declaration.getType()));
        return null;
    }

    @Override
    public Void visitRoutineStatement(@NotNull SQLQueryRoutineStatementModel routine, @Nullable Void arg) {
        routine.getArguments().forEach(argument -> this.collectType(argument.resolvedType()));
        routine.getReturnTypes().forEach(this::collectType);
        routine.getReturnTableTypes().forEach(this::collectType);
        return null;
    }

    @Override
    public Void visitVariableClause(@NotNull SQLQueryVariableClause clause, @Nullable Void arg) {
        this.collectType(clause.getType());
        return null;
    }

    // Other nodes need only their registered children and symbol entries.

    @Override
    public Void visitAlterTable(@NotNull SQLQueryTableAlterModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitTableStatementDrop(@NotNull SQLQueryTableDropModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitColumnConstraintSpec(@NotNull SQLQueryColumnConstraintSpec node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitTableConstraintSpec(@NotNull SQLQueryTableConstraintSpec node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitTableStatementInsert(@NotNull SQLQueryInsertModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitTableStatementUpdate(@NotNull SQLQueryUpdateModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitTableStatementDelete(@NotNull SQLQueryDeleteModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsProjectionInto(@NotNull SQLQuerySelectIntoModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueSubqueryExpr(@NotNull SQLQueryValueSubqueryExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueFlatExpr(@NotNull SQLQueryValueFlattenedExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueArrayConstructorExpr(@NotNull SQLQueryValueArrayConstructorExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueListaggOverflowExpr(@NotNull SQLQueryValueListaggOverflowExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueNullTreatmentExpr(@NotNull SQLQueryValueNullTreatmentExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueOperatorExpr(@NotNull SQLQueryValueOperatorExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueWindowExpr(@NotNull SQLQueryValueWindowExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueWindowSpecification(@NotNull SQLQueryWindowSpecification node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueGroupingExpr(@NotNull SQLQueryGroupingModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueVariableExpr(@NotNull SQLQueryValueVariableExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueTargetRefExpr(@NotNull SQLQueryValueTargetReferenceExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueTupleRefExpr(@NotNull SQLQueryValueTupleReferenceExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueReferenceExpr(@NotNull SQLQueryValueReferenceExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueMemberReferenceExpr(@NotNull SQLQueryValueMemberExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueIndexingExpr(@NotNull SQLQueryValueIndexingExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueConstantExpr(@NotNull SQLQueryValueConstantExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitValueKnownValueExpr(@NotNull SQLQueryValueKnownValueExpression node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitSelectionResult(@NotNull SQLQuerySelectionResultModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitSelectionModel(@NotNull SQLQueryModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsTableValue(@NotNull SQLQueryRowsTableValueModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsTableProc(@NotNull SQLQueryRowsTableProcModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsCrossJoin(@NotNull SQLQueryRowsCrossJoinModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsCorrelatedSource(@NotNull SQLQueryRowsCorrelatedSourceModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsNaturalJoin(@NotNull SQLQueryRowsNaturalJoinModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsProjection(@NotNull SQLQueryRowsProjectionModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsProjectionDistinct(@NotNull SQLQueryRowsProjectionDistinctModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsSetCorrespondingOp(@NotNull SQLQueryRowsSetCorrespondingOperationModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitSelectCompleteTupleSpec(@NotNull SQLQuerySelectionResultCompleteTupleSpec node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitSelectTupleSpec(@NotNull SQLQuerySelectionResultTupleSpec node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitSelectColumnSpec(@NotNull SQLQuerySelectionResultColumnSpec node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsCte(@NotNull SQLQueryRowsCteModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsCteSubquery(@NotNull SQLQueryRowsCteSubqueryModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitTableStatementUpdateSetClause(@NotNull SQLQueryUpdateSetClauseModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitObjectStatementDrop(@NotNull SQLQueryObjectDropModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitCreateTable(@NotNull SQLQueryTableCreateModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitAlterTableAction(@NotNull SQLQueryTableAlterActionSpec node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitRowsProjectionIntoTargetsList(
        @NotNull SQLQuerySelectIntoModel.SQLQuerySelectIntoTargetsList node, @Nullable Void arg
    ) {
        return null;
    }

    @Override
    public Void visitCallStatement(@NotNull SQLQueryCallModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitCommand(@NotNull SQLCommandModel node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitCommandVariable(@NotNull SQLCommandModel.VariableNode node, @Nullable Void arg) {
        return null;
    }

    @Override
    public Void visitVariableStatement(@NotNull SQLQueryVariableStatementModel node, @Nullable Void arg) {
        return null;
    }
}
