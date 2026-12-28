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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbol;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFlattenedExpression;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Describes a table constructed by VALUES clause
 */
public class SQLQueryRowsTableValueModel extends SQLQueryRowsSourceModel {
    @NotNull
    private final List<SQLQueryValueFlattenedExpression> rows;
    private final boolean isIncomplete;
    
    public SQLQueryRowsTableValueModel(
        @NotNull STMTreeNode syntaxNode,
        @NotNull List<SQLQueryValueFlattenedExpression> rows,
        boolean isIncomplete
    ) {
        super(syntaxNode, rows.toArray(SQLQueryValueFlattenedExpression[]::new));
        this.rows = rows;
        this.isIncomplete = isIncomplete;
    }

    /**
     * Returns one expression per VALUES row, in SQL order.
     */
    @NotNull
    public List<SQLQueryValueFlattenedExpression> getValues() {
        return this.rows;
    }

    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        return this.isIncomplete ? context.resetAsUnresolved() : context.reset();
    }

    @NotNull
    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context,
        @NotNull SQLQueryRecognitionContext statistics
    ) {
        SQLQueryRowsSourceContext rowSources = this.getRowsSources();
        SQLQueryRowsDataContext emptyTuple = rowSources.makeEmptyTuple();
        boolean firstRowResolved = false;
        for (SQLQueryValueFlattenedExpression row : this.rows) {
            row.resolveRowSources(rowSources, statistics);
            if (!row.tryResolveValueRelations(emptyTuple, statistics)) {
                if (!firstRowResolved) {
                    return emptyTuple;
                }
                break;
            }
            firstRowResolved = true;
        }

        int columnCount = this.rows.isEmpty() ? 0 : this.rows.getFirst().getOperands().size();
        List<SQLQueryResultColumn> resultColumns = new ArrayList<>(columnCount);
        for (int i = 0; i < columnCount; i++) {
            resultColumns.add(new SQLQueryResultColumn(
                i, new SQLQuerySymbol("?"), this, null, null, SQLQueryExprType.UNKNOWN
            ));
        }
        return rowSources.makeTuple(this, List.copyOf(resultColumns), Collections.emptyList());
    }

    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return visitor.visitRowsTableValue(this, arg);
    }
}
