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
package org.jkiss.dbeaver.tools.sql;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNLocalFolder;
import org.jkiss.dbeaver.model.navigator.DBNNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Tracks explicit SQL script targets and derives folder check states from matching connections.
 */
public final class SQLScriptDataSourceSelection {
    private final Set<DBNLocalFolder> foldersWithCheckedChildren = new HashSet<>();
    private final Set<DBNLocalFolder> foldersWithUncheckedChildren = new HashSet<>();

    private Set<DBNDataSource> selected = Set.of();

    // Use the logical folder path even if the viewer has not loaded the row yet.
    public void update(
        @NotNull DBNDataSource[] dataSources,
        @Nullable DBNNode changed,
        boolean checked,
        @NotNull Predicate<DBNDataSource> isVisible
    ) {
        foldersWithCheckedChildren.clear();
        foldersWithUncheckedChildren.clear();
        Set<DBNDataSource> next = new LinkedHashSet<>();
        List<DBNLocalFolder> path = new ArrayList<>();
        for (DBNDataSource dataSource : dataSources) {
            if (!isVisible.test(dataSource)) {
                continue;
            }
            path.clear();
            DBNNode parent = dataSource.getParentNode();
            while (parent instanceof DBNLocalFolder folder) {
                path.add(folder);
                parent = folder.getLogicalParent();
            }
            boolean affected = changed == dataSource || changed instanceof DBNLocalFolder && path.contains(changed);
            if (affected ? checked : selected.contains(dataSource)) {
                next.add(dataSource);
                foldersWithCheckedChildren.addAll(path);
            } else {
                foldersWithUncheckedChildren.addAll(path);
            }
        }
        selected = next;
    }

    public boolean isChecked(@NotNull DBNNode element) {
        return element instanceof DBNLocalFolder ? foldersWithCheckedChildren.contains(element) : selected.contains(element);
    }

    public boolean isGrayed(@NotNull DBNNode element) {
        return foldersWithCheckedChildren.contains(element) && foldersWithUncheckedChildren.contains(element);
    }

    public boolean isEmpty() {
        return selected.isEmpty();
    }

    @NotNull
    public List<DBNDataSource> getSelectedDataSources() {
        return List.copyOf(selected);
    }
}
