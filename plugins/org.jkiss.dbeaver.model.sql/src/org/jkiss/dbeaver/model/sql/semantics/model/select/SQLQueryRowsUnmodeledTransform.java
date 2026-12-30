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
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsDataContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

/** Retains the bound input of a recognized transform without assuming that the output has its columns. */
public final class SQLQueryRowsUnmodeledTransform extends SQLQueryRowsSourceModel {
    @NotNull
    private final SQLQueryRowsSourceModel input;

    public SQLQueryRowsUnmodeledTransform(@NotNull STMTreeNode syntax, @NotNull SQLQueryRowsSourceModel input) {
        super(Interval.of(input.getInterval().a, syntax.getRealInterval().b), syntax, input);
        this.input = input;
    }

    @Nullable
    @Override
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        return position < this.getSyntaxNode().getRealInterval().a ? super.findChildNodeForLexicalContext(position) : null;
    }

    @NotNull
    @Override
    protected SQLQueryRowsSourceContext resolveRowSourcesImpl(
        @NotNull SQLQueryRowsSourceContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        this.input.resolveRowSources(context, statistics);
        return context.resetAsUnresolved();
    }

    @NotNull
    @Override
    protected SQLQueryRowsDataContext resolveRowDataImpl(
        @NotNull SQLQueryRowsDataContext context, @NotNull SQLQueryRecognitionContext statistics
    ) {
        return this.getRowsSources().makeEmptyTuple();
    }

    @Nullable
    @Override
    protected <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @Nullable T arg) {
        return visitor.visitRowsUnmodeledTransform(this, arg);
    }
}
