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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.model.GenericCatalog;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.model.DBUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts Dremio's flat list of dot-separated JDBC schema names into a hierarchical
 * tree of {@link DremioSchema} root spaces/sources and nested folders.
 */
public final class DremioSchemaTreeBuilder {

    private DremioSchemaTreeBuilder() {
    }

    @NotNull
    public static List<GenericSchema> buildTree(
        @NotNull GenericDataSource dataSource,
        @Nullable GenericCatalog catalog,
        @NotNull Collection<String> rawSchemaNames,
        @Nullable Map<String, DremioSchema> flatIndex
    ) {
        Map<String, DremioSchema> roots = new LinkedHashMap<>();
        Map<DremioSchema, Map<String, DremioSchema>> childrenByParent = new LinkedHashMap<>();
        List<String> knownHomeSpaces = DremioPathUtils.extractKnownHomeSpaces(rawSchemaNames);

        for (String rawName : rawSchemaNames) {
            List<String> segments = DremioPathUtils.splitSchemaPath(rawName, knownHomeSpaces);
            if (segments.isEmpty()) {
                continue;
            }

            DremioSchema current = null;
            List<String> prefix = new ArrayList<>(segments.size());
            for (String segment : segments) {
                prefix.add(segment);
                if (current == null) {
                    DremioSchema existingRoot = roots.get(segment);
                    if (existingRoot == null) {
                        existingRoot = new DremioSchema(dataSource, catalog, null, segment, prefix);
                        roots.put(segment, existingRoot);
                    }
                    current = existingRoot;
                } else {
                    Map<String, DremioSchema> childMap = childrenByParent.computeIfAbsent(
                        current,
                        k -> new LinkedHashMap<>()
                    );
                    DremioSchema existingChild = childMap.get(segment);
                    if (existingChild == null) {
                        existingChild = new DremioSchema(dataSource, catalog, current, segment, prefix);
                        childMap.put(segment, existingChild);
                        current.addSubFolder(existingChild);
                    }
                    current = existingChild;
                }
            }

            if (current != null) {
                current.markDirectSchema(rawName);
                if (flatIndex != null) {
                    flatIndex.put(rawName, current);
                    String joined = String.join(".", segments);
                    flatIndex.putIfAbsent(joined, current);
                }
            }
        }

        List<DremioSchema> sortedRoots = new ArrayList<>(roots.values());
        sortedRoots.sort(DBUtils.nameComparatorIgnoreCase());
        for (DremioSchema root : sortedRoots) {
            root.sortSubFoldersRecursively();
        }

        return new ArrayList<>(sortedRoots);
    }
}
