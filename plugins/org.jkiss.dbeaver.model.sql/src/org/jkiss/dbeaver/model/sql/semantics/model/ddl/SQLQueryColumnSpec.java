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
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class SQLQueryColumnSpec extends SQLQueryNodeModel {

    private static final Map<String, SQLQueryColumnConstraintKind> constraintKindByNodeName = Map.of(
        STMKnownRuleNames.columnConstraintNullable, SQLQueryColumnConstraintKind.NULLABLE,
        STMKnownRuleNames.columnConstraintNotNull, SQLQueryColumnConstraintKind.NOT_NULL,
        STMKnownRuleNames.columnConstraintUnique, SQLQueryColumnConstraintKind.UNIQUE,
        STMKnownRuleNames.columnConstraintPrimaryKey, SQLQueryColumnConstraintKind.PRIMARY_KEY,
        STMKnownRuleNames.referencesSpecification, SQLQueryColumnConstraintKind.REFERENCES,
        STMKnownRuleNames.checkConstraintDefinition, SQLQueryColumnConstraintKind.CHECK
    );

    @Nullable
    private final SQLQuerySymbolEntry columnName;
    @Nullable
    private final SQLQueryModelRecognizer.TypeReference typeReference;
    @Nullable
    private SQLQueryExprType declaredType;
    @Nullable
    private final SQLQueryValueExpression defaultValueExpression;
    @Nullable
    private final SQLQueryValueExpression updateValueExpression;
    @NotNull
    private final List<SQLQueryColumnConstraintSpec> constraints;

    private SQLQueryColumnSpec(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQuerySymbolEntry columnName,
        @Nullable SQLQueryModelRecognizer.TypeReference typeReference,
        @Nullable SQLQueryValueExpression defaultValueExpression,
        @Nullable SQLQueryValueExpression updateValueExpression,
        @NotNull List<SQLQueryColumnConstraintSpec> constraints
    ) {
        super(syntaxNode.getRealInterval(), syntaxNode, defaultValueExpression, updateValueExpression);
        this.columnName = columnName;
        this.typeReference = typeReference;
        this.defaultValueExpression = defaultValueExpression;
        this.updateValueExpression = updateValueExpression;
        this.constraints = List.copyOf(constraints);

        this.constraints.forEach(this::registerSubnode);
    }

    @Nullable
    public SQLQuerySymbolEntry getColumnName() {
        return this.columnName;
    }

    @Nullable
    public String getTypeName() {
        return this.typeReference == null ? null : this.typeReference.spelling();
    }

    @NotNull
    public List<String> getTypeModifiers() {
        return this.typeReference == null ? List.of() : this.typeReference.modifiers();
    }

    @NotNull
    public SQLQueryExprType getDeclaredColumnType() {
        if (this.declaredType != null) {
            return this.declaredType;
        }
        if (this.typeReference == null) {
            return SQLQueryExprType.UNKNOWN;
        }
        return SQLQueryExprType.withModifiers(
            SQLQueryExprType.forExplicitTypeRef(this.typeReference.spelling()),
            this.typeReference.modifiers()
        );
    }

    @NotNull
    public SQLQueryExprType resolveDeclaredType(
        @NotNull SQLQueryRowsSourceContext rowsContext,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.declaredType == null) {
            this.declaredType = this.typeReference == null
                ? SQLQueryExprType.UNKNOWN
                : SQLQuerySemanticUtils.resolveTypeReference(rowsContext, statistics, this.typeReference);
        }
        return this.declaredType;
    }

    @Nullable
    public SQLQueryValueExpression getDefaultValueExpression() {
        return this.defaultValueExpression;
    }

    @Nullable
    public SQLQueryValueExpression getUpdateValueExpression() {
        return this.updateValueExpression;
    }

    @NotNull
    public List<SQLQueryColumnConstraintSpec> getConstraints() {
        return this.constraints;
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, T arg) {
        return visitor.visitColumnSpec(this, arg);
    }

    /**
     * Propagate semantics context and establish relations through the query model
     */
    public boolean tryResolveRelations(
        @NotNull SQLQueryRowsSourceContext rowsContext,
        @Nullable SQLQueryRowsDataContext tableDataContext,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (tableDataContext != null && (
            !resolveValueRelations(this.defaultValueExpression, tableDataContext, statistics) ||
            !resolveValueRelations(this.updateValueExpression, tableDataContext, statistics)
        )) {
            return false;
        }
        for (SQLQueryColumnConstraintSpec constraintSpec : this.constraints) {
            if (!constraintSpec.tryResolveRelations(rowsContext, tableDataContext, statistics)) {
                return false;
            }
        }
        return true;
    }

    private static boolean resolveValueRelations(
        @Nullable SQLQueryValueExpression expression,
        @NotNull SQLQueryRowsDataContext tableDataContext,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (expression == null) {
            return true;
        }
        expression.resolveRowSources(tableDataContext.getRowsSources(), statistics);
        return expression.tryResolveValueRelations(tableDataContext, statistics);
    }

    @NotNull
    public static SQLQueryColumnSpec recognize(@NotNull SQLQueryModelRecognizer recognizer, @NotNull STMTreeNode node) {
        SQLQuerySymbolEntry columnName = Optional.ofNullable(node.findFirstChildOfName(STMKnownRuleNames.columnName))
            .map(n -> recognizer.collectIdentifier(n, null))
            .orElse(null);
        SQLQueryModelRecognizer.TypeReference typeReference = node.findFirstChildOfName(STMKnownRuleNames.dataType) == null
            ? null : recognizer.collectTypeReference(node);

        SQLQueryValueExpression defaultValueExpr = null;
        SQLQueryValueExpression updateValueExpr = null;
        LinkedList<SQLQueryColumnConstraintSpec> constraints = new LinkedList<>();
        for (STMTreeNode attribute : node.findChildrenOfName(STMKnownRuleNames.columnAttribute)) {
            STMTreeNode subnode = attribute.findFirstNonErrorChild();
            if (subnode == null) {
                continue;
            }
            String ruleName = subnode.getNodeName();
            if (ruleName.equals(STMKnownRuleNames.defaultClause)) {
                STMTreeNode expression = subnode.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                if (defaultValueExpr == null && expression != null) {
                    defaultValueExpr = recognizer.collectValueExpression(expression, null);
                }
                continue;
            }
            if (ruleName.equals(STMKnownRuleNames.onUpdateClause)) {
                STMTreeNode expression = subnode.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                if (updateValueExpr == null && expression != null) {
                    updateValueExpr = recognizer.collectValueExpression(expression, null);
                }
                continue;
            }
            if (!ruleName.equals(STMKnownRuleNames.columnConstraintDefinition)) {
                continue;
            }

            SQLQueryComplexName constraintName = Optional.ofNullable(
                subnode.findFirstChildOfName(STMKnownRuleNames.constraintNameDefinition)
            ).map(n -> n.findFirstChildOfName(STMKnownRuleNames.constraintName))
                .map(recognizer::collectQualifiedName)
                .orElse(null);

            STMTreeNode constraintNode = Optional.ofNullable(subnode.findFirstChildOfName(STMKnownRuleNames.columnConstraint))
                .map(STMTreeNode::findFirstNonErrorChild).orElse(null);
            SQLQueryColumnConstraintKind constraintKind;
            SQLQueryRowsTableDataModel referencedTable = null;
            List<SQLQuerySymbolEntry> referencedColumns = null;
            SQLQueryValueExpression checkExpression = null;
            if (constraintNode != null) {
                constraintKind = constraintKindByNodeName.get(constraintNode.getNodeName());
                switch (constraintKind) {
                    case CHECK ->
                        checkExpression = recognizer.collectValueExpression(constraintNode, null);
                    case REFERENCES -> {
                        STMTreeNode refNode = constraintNode.findFirstChildOfName(STMKnownRuleNames.referencedTableAndColumns);
                        if (refNode != null) {
                            referencedTable = recognizer.collectTableReference(refNode, true);
                            referencedColumns = recognizer.collectColumnNameList(refNode);
                        }
                    }
                }
            } else {
                constraintKind = SQLQueryColumnConstraintKind.UNKNOWN;
            }
            constraints.addLast(new SQLQueryColumnConstraintSpec(subnode, constraintName, constraintKind, referencedTable, referencedColumns, checkExpression));
        }

        return new SQLQueryColumnSpec(node, columnName, typeReference, defaultValueExpr, updateValueExpr, constraints);
    }

}
