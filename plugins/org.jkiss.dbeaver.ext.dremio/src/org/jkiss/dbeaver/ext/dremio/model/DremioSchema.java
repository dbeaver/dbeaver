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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.dremio.DremioConstants;
import org.jkiss.dbeaver.ext.generic.model.GenericCatalog;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericView;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPQualifiedObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.meta.Association;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Represents a Dremio space, source, or nested folder in the catalog hierarchy.
 * Dremio exposes nested folders as flat dot-separated JDBC schemas; this class models
 * each path segment as a hierarchical node while preserving the original JDBC schema name
 * for metadata queries.
 */
public class DremioSchema extends GenericSchema implements DBPQualifiedObject {

    @Nullable
    private final DremioSchema parentSchema;
    @NotNull
    private final List<String> pathSegments;
    @NotNull
    private final List<DremioSchema> subFolders = new ArrayList<>();
    @Nullable
    private String rawSchemaName;
    private boolean directSchema;

    public DremioSchema(
        @NotNull GenericDataSource dataSource,
        @Nullable GenericCatalog catalog,
        @Nullable DremioSchema parentSchema,
        @NotNull String segmentName,
        @NotNull List<String> pathSegments
    ) {
        super(dataSource, catalog, segmentName);
        this.parentSchema = parentSchema;
        this.pathSegments = List.copyOf(pathSegments);
    }

    @Nullable
    public DremioSchema getParentSchema() {
        return parentSchema;
    }

    public boolean isRoot() {
        return parentSchema == null;
    }

    @Override
    public DBSObject getParentObject() {
        return parentSchema != null ? parentSchema : super.getParentObject();
    }

    @NotNull
    public List<String> getPathSegments() {
        return pathSegments;
    }

    @Nullable
    public String getRawSchemaName() {
        return rawSchemaName;
    }

    public boolean isDirectSchema() {
        return directSchema;
    }

    void markDirectSchema(@NotNull String rawSchemaName) {
        this.rawSchemaName = rawSchemaName;
        this.directSchema = true;
    }

    @NotNull
    @Property(viewable = true, order = 2)
    public String getPath() {
        return rawSchemaName != null ? rawSchemaName : String.join(".", pathSegments);
    }

    @NotNull
    @Association
    public List<DremioSchema> getSubFolders() {
        return Collections.unmodifiableList(subFolders);
    }

    void addSubFolder(@NotNull DremioSchema child) {
        subFolders.add(child);
    }

    void sortSubFoldersRecursively() {
        subFolders.sort(DBUtils.nameComparatorIgnoreCase());
        for (DremioSchema child : subFolders) {
            child.sortSubFoldersRecursively();
        }
    }

    @Nullable
    public DremioSchema getSubFolder(@NotNull String name) {
        for (DremioSchema child : subFolders) {
            if (child.getName().equals(name)) {
                return child;
            }
        }
        for (DremioSchema child : subFolders) {
            if (child.getName().equalsIgnoreCase(name)) {
                return child;
            }
        }
        return null;
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
        return DremioPathUtils.formatQualifiedPath(getDataSource(), pathSegments);
    }

    @NotNull
    String getQualifiedTableName(@NotNull DBPEvaluationContext context, @NotNull String name) {
        return getFullyQualifiedName(context) + "." + DBUtils.getQuotedIdentifier(getDataSource(), name);
    }

    @Override
    public List<? extends GenericTableBase> getTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!directSchema) {
            return Collections.emptyList();
        }
        return super.getTables(monitor);
    }

    @Override
    public List<? extends GenericTable> getPhysicalTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!directSchema) {
            return Collections.emptyList();
        }
        return super.getPhysicalTables(monitor);
    }

    @Override
    public List<? extends GenericView> getViews(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!directSchema) {
            return Collections.emptyList();
        }
        return super.getViews(monitor);
    }

    @Override
    public Collection<? extends DBSObject> getChildren(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!directSchema) {
            return getSubFolders();
        }
        List<? extends GenericTableBase> tables = getTables(monitor);
        if (CommonUtils.isEmpty(subFolders)) {
            return tables;
        }
        List<DBSObject> children = new ArrayList<>(subFolders.size() + (tables == null ? 0 : tables.size()));
        children.addAll(subFolders);
        if (tables != null) {
            children.addAll(tables);
        }
        return children;
    }

    @Override
    public DBSObject getChild(@NotNull DBRProgressMonitor monitor, @NotNull String childName) throws DBException {
        DremioSchema folder = getSubFolder(childName);
        if (folder != null) {
            return folder;
        }
        if (!directSchema) {
            return null;
        }
        return super.getChild(monitor, childName);
    }

    @Override
    public boolean isSystem() {
        return isRoot() && DremioConstants.SYSTEM_SCHEMAS.contains(getName().toUpperCase(Locale.ENGLISH));
    }
}
