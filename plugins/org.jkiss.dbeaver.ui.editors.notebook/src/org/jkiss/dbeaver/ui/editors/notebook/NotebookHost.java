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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.notebook.NotebookCell;

import java.util.List;
import java.util.function.IntConsumer;

/** Provides cell operations and native SQL controls to the notebook view. */
public interface NotebookHost {
    @NotNull
    List<NotebookCell> cells();

    boolean isSqlNotebook();

    @NotNull
    NotebookCell insert(@Nullable NotebookCell before, @NotNull NotebookCell.Kind kind);

    boolean move(@NotNull NotebookCell cell, @Nullable NotebookCell before);

    boolean delete(@NotNull NotebookCell cell);

    void update(@NotNull NotebookCell cell, @NotNull String source);

    /** Create the native SQL cell, including its query editor and expandable results. */
    @NotNull
    Control createResult(@NotNull Composite parent, @NotNull NotebookCell cell, @NotNull IntConsumer heightChanged);
}
