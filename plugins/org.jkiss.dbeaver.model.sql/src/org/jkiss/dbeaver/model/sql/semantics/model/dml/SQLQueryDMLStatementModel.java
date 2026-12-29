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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModelContent;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteSubqueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.List;

/**
 * Describes statements operating on tables (INSERT, UPDATE, DELETE).
 */
public abstract class SQLQueryDMLStatementModel extends SQLQueryModelContent {
    @Nullable
    private final SQLQueryRowsTableDataModel tableModel;
    @NotNull
    private final List<SQLQueryRowsCteSubqueryModel> ctes;

    public SQLQueryDMLStatementModel(
        @NotNull STMTreeNode syntaxNode,
        @Nullable SQLQueryRowsTableDataModel tableModel
    ) {
        this(syntaxNode, List.of(), tableModel);
    }

    SQLQueryDMLStatementModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull List<SQLQueryRowsCteSubqueryModel> ctes,
        @Nullable SQLQueryRowsTableDataModel tableModel,
        @Nullable SQLQueryNodeModel... children
    ) {
        super(ctes.isEmpty() ? syntaxNode.getRealInterval() : syntaxNode.getParentNode().getRealInterval(), syntaxNode, children);
        this.tableModel = tableModel;
        if (tableModel != null) {
            this.registerSubnode(tableModel);
        }
        this.ctes = ctes;
        ctes.forEach(this::registerSubnode);
    }

    @Nullable
    public SQLQueryRowsTableDataModel getTableModel() {
        return this.tableModel;
    }

    @Override
    public final void resolveObjectAndRowsReferences(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        if (this.tableModel != null) {
            context = this.tableModel.resolveRowSources(context, statistics);
        }
        this.resolveRowsReferencesImpl(context, statistics);
    }

    // Resolve the write target before introducing CTE aliases into the source scope.
    @NotNull
    protected final SQLQueryRowsSourceContext resolveCteSources(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        return SQLQueryRowsCteModel.resolveCteSources(ctes, context, statistics);
    }

    protected final boolean tryResolveCteValues(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        for (var cte : ctes) {
            if (!cte.tryResolveValueRelations(context, statistics)) {
                return false;
            }
        }
        return true;
    }

    protected abstract void resolveRowsReferencesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    );

}
