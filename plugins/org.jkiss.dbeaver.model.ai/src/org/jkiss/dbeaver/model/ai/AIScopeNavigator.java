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
package org.jkiss.dbeaver.model.ai;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.navigator.DBNBrowseSettings;
import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseFolder;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseItem;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNProject;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.UnfilteredMetadataMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityType;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.registry.DataSourceNavigatorSettings;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.function.ThrowableFunction;

import java.util.ArrayList;
import java.util.List;

/** An isolated view of the objects available for AI scope selection. */
public final class AIScopeNavigator extends DBNModel {
    public enum Type { FOLDER, CATALOG, SCHEMA, TABLE, VIEW }

    public record ScopeItem(@NotNull DBNDatabaseNode node, @NotNull Type type) {
        @NotNull
        public DBSObject object() {
            return node.getObject();
        }
    }

    private DataSourceNavigatorSettings settings;
    private boolean showSystemObjects;

    public AIScopeNavigator(@NotNull DBPWorkspace workspace, @NotNull DBNBrowseSettings settings) {
        super(workspace.getPlatform(), workspace);
        this.settings = new DataSourceNavigatorSettings(settings);
        showSystemObjects = settings.isShowSystemObjects();
        // Saved system objects must remain resolvable even when hidden from the tree.
        this.settings.setShowSystemObjects(true);
        setModelAuthContext(workspace.getAuthContext());
        initialize();
    }

    @NotNull
    @Override
    public List<? extends DBPProject> getModelProjects() {
        // Attach projects lazily when their connections are requested.
        return List.of();
    }

    public boolean isShowSystemObjects() {
        return showSystemObjects;
    }

    // A view change invalidates node paths, so keep the nodes alive until the operation finishes.
    @NotNull
    public synchronized <T> T withConnection(
        @NotNull DBPDataSourceContainer connection,
        @Nullable DBNBrowseSettings view,
        @NotNull ThrowableFunction<DBNDataSource, T, DBException> operation
    ) throws DBException {
        var previous = settings;
        boolean previousShowSystem = showSystemObjects;
        if (view != null) {
            var next = new DataSourceNavigatorSettings(view);
            showSystemObjects = next.isShowSystemObjects();
            next.setShowSystemObjects(true);
            applySettings(next);
        }
        try {
            return operation.apply(getConnectionNode(connection));
        } catch (DBException | RuntimeException e) {
            showSystemObjects = previousShowSystem;
            applySettings(previous);
            throw e;
        }
    }

    private void applySettings(@NotNull DataSourceNavigatorSettings next) {
        if (!settings.equals(next)) {
            var root = getRoot();
            for (DBNProject project : List.copyOf(root.getProjects())) {
                root.removeProject(project.getProject());
            }
            settings = next;
        }
    }

    @NotNull
    private DBNDataSource getConnectionNode(@NotNull DBPDataSourceContainer connection) throws DBException {
        var project = connection.getProject();
        var root = getRoot();
        // Session projects may be replaced during a permissions refresh.
        for (DBNProject node : List.copyOf(root.getProjects())) {
            var previous = node.getProject();
            if (getModelWorkspace().getProjectById(previous.getId()) != previous) {
                root.removeProject(previous);
            }
        }
        DBNProject projectNode = root.getProjectNode(project);
        if (projectNode == null) {
            projectNode = root.addProject(project, false);
        }
        DBNDataSource node = projectNode.getDatabases().getDataSource(connection);
        if (node == null) {
            throw new DBException("Cannot resolve AI scope connection");
        }
        return node;
    }

    @NotNull
    public static List<ScopeItem> getScopeChildren(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBNDatabaseNode parent
    ) throws DBException {
        DBNDatabaseNode[] children = parent.getChildren(
            monitor instanceof UnfilteredMetadataMonitor ? monitor : new UnfilteredMetadataMonitor(monitor)
        );
        if (monitor.isCanceled()) {
            throw new DBInterruptedException("AI scope loading canceled");
        }
        if (ArrayUtils.isEmpty(children)) {
            return List.of();
        }
        List<ScopeItem> items = new ArrayList<>();
        for (DBNDatabaseNode child : children) {
            if (child instanceof DBNDatabaseFolder folder && isScopeFolder(folder)) {
                items.add(new ScopeItem(folder, Type.FOLDER));
            } else if (child instanceof DBNDatabaseItem item) {
                DBSObject object = item.getObject();
                Type type = getType(object);
                if (type != null && !DBUtils.isHiddenObject(object)) {
                    items.add(new ScopeItem(item, type));
                }
            }
        }
        return items;
    }

    public static boolean isScopeFolder(@NotNull DBNDatabaseFolder folder) {
        var childrenClass = folder.getChildrenClass();
        return childrenClass != null && DBNDatabaseNode.isEntityOrContainer(childrenClass);
    }

    @Nullable
    public static Type getType(@NotNull DBSObject object) {
        if (object instanceof DBSCatalog) {
            return Type.CATALOG;
        }
        if (object instanceof DBSSchema) {
            return Type.SCHEMA;
        }
        if (object instanceof DBSEntity entity) {
            if (entity.getEntityType() == DBSEntityType.TABLE) {
                return Type.TABLE;
            }
            if (entity.getEntityType() == DBSEntityType.VIEW) {
                return Type.VIEW;
            }
        }
        return null;
    }

    @NotNull
    @Override
    protected DBNBrowseSettings getBrowseSettings(@NotNull DBPDataSourceContainer source) {
        return settings;
    }

    @Override
    protected boolean isObjectFilteringEnabled() {
        return false;
    }
}
