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
package org.jkiss.dbeaver.model.navigator.fs;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPHiddenObject;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.fs.DBFFileSystemContainer;
import org.jkiss.dbeaver.model.fs.DBFFileSystemManager;
import org.jkiss.dbeaver.model.fs.DBFUtils;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystem;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystemRoot;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.navigator.DBNEvent;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNNodeWithCache;
import org.jkiss.dbeaver.model.navigator.DBNUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.HttpUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.List;

/**
 * DBNFileSystems
 */
public class DBNFileSystems extends DBNNode implements DBNNodeWithCache, DBPHiddenObject {

    private DBNNode[] children;

    public DBNFileSystems(DBNNode parentNode) {
        super(parentNode);
    }

    @Override
    protected void dispose(boolean reflect) {
        super.dispose(reflect);
        this.disposeFileSystems();
    }

    @NotNull
    @Override
    public String getNodeType() {
        return DBFUtils.DBVFS_NODE_TYPE;
    }

    @NotNull
    @Override
    public String getNodeId() {
        return DBFUtils.DBVFS_NODE_TYPE;
    }

    @NotNull
    @Override
    public String getNodeTypeLabel() {
        return ModelMessages.fs_root;
    }

    @NotNull
    @Override
    @Property(id = DBConstants.PROP_ID_NAME, viewable = true, order = 1)
    public String getNodeDisplayName() {
        return "Remote file systems";
    }

    @NotNull
    @Override
    public String getName() {
        return DBFUtils.DBVFS_NODE_TYPE;
    }

    @Nullable
    @Override
//    @Property(viewable = false, order = 100)
    public String getNodeDescription() {
        return "All virtual file systems";
    }

    @Nullable
    @Override
    public DBPImage getNodeIcon() {
        return DBIcon.TREE_FILE;
    }

    @Override
    public boolean allowsChildren() {
        return true;
    }

    public DBNFileSystem getFileSystem(@Nullable String type, @NotNull String id) {
        if (children == null) {
            return null;
        }
        for (DBNNode child : children) {
            if (child instanceof DBNFileSystem group) {
                DBFVirtualFileSystem fs = group.getFileSystem();
                if ((type == null || fs.getType().equals(type)) && fs.getId().equals(id)) {
                    return group;
                }
            }
        }
        return null;
    }

    /** Returns the filesystem represented by a top-level connection node. */
    @Nullable
    public static DBFVirtualFileSystem getNodeFileSystem(@Nullable DBNNode node) {
        if (node == null || node.isDisposed()) {
            return null;
        }
        return switch (node) {
            case DBNFileSystem group -> group.getFileSystem();
            case DBNFileSystemRoot root when root.getParentNode() instanceof DBNFileSystems -> root.getRoot().getFileSystem();
            default -> null;
        };
    }

    public DBNFileSystemRoot getRootFolder(@NotNull DBRProgressMonitor monitor, @NotNull String id) throws DBException {
        Throwable firstError = null;
        for (DBNNode child : ArrayUtils.safeArray(getChildren(monitor))) {
            try {
                DBNFileSystemRoot rootFolder = switch (child) {
                    case DBNFileSystem group -> group.getChild(monitor, id);
                    case DBNFileSystemRoot root when id.equals(root.getRoot().getRootId()) -> root;
                    default -> null;
                };
                if (rootFolder != null) {
                    return rootFolder;
                }
            } catch (Throwable e) {
                firstError = e;
            }
        }
        if (firstError != null) {
            if (firstError instanceof DBException dbe) {
                throw dbe;
            }
            throw new DBException("Error reading file system roots", firstError);
        }
        return null;
    }

    @Nullable
    public DBNFileSystemRoot getRootFolder(
        @NotNull DBRProgressMonitor monitor,
        @NotNull String type,
        @NotNull String fileSystemId,
        @NotNull String rootId
    ) throws DBException {
        for (DBNNode child : ArrayUtils.safeArray(getChildren(monitor))) {
            DBFVirtualFileSystem fs = getNodeFileSystem(child);
            if (fs == null || !type.equals(fs.getType()) || !fileSystemId.equals(fs.getId())) {
                continue;
            }
            if (child instanceof DBNFileSystemRoot root) {
                return rootId.equals(root.getRoot().getRootId()) ? root : null;
            }
            DBNFileSystem group = (DBNFileSystem) child;
            group.getChildren(monitor);
            return group.getRoot(rootId);
        }
        return null;
    }

    @Nullable
    @Override
    public DBNNode[] getChildren(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (children == null && !monitor.isForceCacheUsage()) {
            try {
                this.children = readChildNodes(monitor, children);
            } catch (DBException e) {
                this.children = new DBNNode[0];
                throw e;
            }
        }
        return children;
    }

    @NotNull
    protected DBNNode[] readChildNodes(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBNNode[] mergeWith
    ) throws DBException {
        monitor.beginTask("Read available file systems", 1);
        try {
            return createChildNodes(getFileSystemManager().getVirtualFileSystems(monitor), mergeWith);
        } finally {
            monitor.done();
        }
    }

    @NotNull
    private DBNNode[] createChildNodes(
        @NotNull Collection<DBFVirtualFileSystem> fileSystems,
        @Nullable DBNNode[] previousChildren
    ) {
        List<DBNNode> result = new ArrayList<>();
        for (DBFVirtualFileSystem fs : fileSystems) {
            DBNNode newChild = null;
            if (previousChildren != null) {
                for (DBNNode oldNode : previousChildren) {
                    if (fs == getNodeFileSystem(oldNode)) {
                        newChild = oldNode;
                        break;
                    }
                }
            }
            if (newChild == null) {
                // A filesystem which is itself a root is mounted directly, with no intermediate node.
                newChild = fs instanceof DBFVirtualFileSystemRoot root
                    ? new DBNFileSystemRoot(this, root)
                    : new DBNFileSystem(this, fs);
            }
            result.add(newChild);
        }

        result.sort((o1, o2) -> o1.getNodeDisplayName().compareToIgnoreCase(o2.getNodeDisplayName()));
        return result.toArray(DBNNode[]::new);
    }

    @NotNull
    private DBFFileSystemManager getFileSystemManager() {
        DBFFileSystemContainer fsContainer = getOwnerProjectOrNull();
        if (fsContainer == null) {
            // Root - use workspace
            fsContainer = getModel().getModelWorkspace();
            if (fsContainer == null) {
                // Global workspace
                fsContainer = DBWorkbench.getPlatform().getWorkspace();
            }
        }
        return fsContainer.getFileSystemManager();
    }

    @Nullable
    public DBNPathBase findNodeByPath(@NotNull DBRProgressMonitor monitor, @NotNull String path) throws DBException {
        return findNodeByPath(monitor, path, false);
    }

    @Nullable
    public DBNPathBase findNodeByPath(
        @NotNull DBRProgressMonitor monitor,
        @NotNull String path,
        boolean shortPath
    ) throws DBException {
        DBNNode curPath = null;
        URI uri;
        try {
            uri = new URI(path);
        } catch (URISyntaxException e) {
            throw new DBException("Bad path: " + path, e);
        }
        // Keep the legacy query lookup against the existing cache, before loading candidates for exact URIs.
        String fsId = HttpUtils.parseQuery(uri.getRawQuery()).get(DBFFileSystemManager.QUERY_PARAM_FS_ID);
        if (fsId != null) {
            curPath = getFileSystem(uri.getScheme(), fsId);
        }

        String scheme = uri.getScheme();
        String authority = uri.getAuthority();
        if (scheme != null && authority != null) {
            DBNNode[] fileSystems = getChildren(monitor);
            if (fileSystems != null) {
                for (DBNNode node : fileSystems) {
                    DBFVirtualFileSystem fs = getNodeFileSystem(node);
                    if (fs != null && scheme.equalsIgnoreCase(fs.getType()) && authority.equals(fs.getId()) && fs.supportsExactPathUris()) {
                        var roots = node instanceof DBNFileSystemRoot root ? new DBNFileSystemRoot[]{root}
                            : ((DBNFileSystem) node).getChildren(monitor);
                        return findExactNodeByPath(monitor, roots, fs.getPathByURI(monitor, uri));
                    }
                }
            }
        }

        String plainPath = uri.getSchemeSpecificPart();
        int divPos = plainPath.lastIndexOf('?');
        if (divPos != -1) {
            // Cut off query part
            plainPath = plainPath.substring(0, divPos);
        }
        for (String name : plainPath.split("/")) {
            if (name.isEmpty()) {
                continue;
            }
            {
                if (curPath == null) {
                    this.getChildren(monitor);
                    if (!shortPath) {
                        curPath = this.getFileSystem(uri.getScheme(), name);
                    } else {
                        curPath = this.getRootFolder(monitor, name);
                    }
                } else if (curPath instanceof DBNFileSystem fsNode) {
                    fsNode.getChildren(monitor);
                    curPath = fsNode.getRoot(name);
                } else {
                    DBNPathBase pathNode = (DBNPathBase) curPath;
                    pathNode.getChildren(monitor);
                    curPath = pathNode.getChild(name);
                }
                if (curPath == null) {
                    return null;
                }
            }
        }
        return curPath instanceof DBNPathBase ? (DBNPathBase) curPath : null;
    }

    @Nullable
    private DBNPathBase findExactNodeByPath(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBNFileSystemRoot[] roots,
        @NotNull Path path
    ) throws DBException {
        Path rootPath = path.getRoot();
        if (rootPath == null || roots == null) {
            return null;
        }
        for (DBNFileSystemRoot root : roots) {
            if (rootPath.equals(root.getPath())) {
                // Walk the provider's absolute prefixes so IDs and escaped names survive at every level.
                Deque<Path> descendants = new ArrayDeque<>();
                for (Path childPath = path; !rootPath.equals(childPath); childPath = childPath.getParent()) {
                    descendants.addFirst(childPath);
                }
                DBNPathBase node = root;
                for (Path childPath : descendants) {
                    if (monitor.isCanceled()) {
                        return null;
                    }
                    node.getChildren(monitor);
                    node = node.getChild(childPath);
                    if (node == null) {
                        return null;
                    }
                }
                return node;
            }
        }
        return null;
    }

    @Override
    public boolean isManageable() {
        return true;
    }

    @Nullable
    @Override
    public DBNNode refreshNode(@NotNull DBRProgressMonitor monitor, @Nullable Object source) throws DBException {
        refreshFileSystems(monitor);
        return this;
    }

    /** Updates an initialized navigator after the manager has handled a filesystem event. */
    public void refreshFromCache() {
        DBNNode[] previousChildren = children;
        if (previousChildren == null) {
            return;
        }
        DBNNode[] updatedChildren = createChildNodes(getFileSystemManager().getCachedVirtualFileSystems(), previousChildren);
        children = updatedChildren;
        List<DBNNode> retained = Arrays.asList(updatedChildren);
        for (DBNNode oldNode : previousChildren) {
            if (!retained.contains(oldNode)) {
                DBNUtils.disposeNode(oldNode, false);
            }
        }
        getModel().fireNodeUpdate(this, this, DBNEvent.NodeChange.REFRESH);
    }

    private void refreshFileSystems(DBRProgressMonitor monitor) throws DBException {
        boolean childrenLoaded = children != null;
        if (childrenLoaded) {
            disposeFileSystems();
        }
        getFileSystemManager().reloadFileSystems(monitor);
        if (childrenLoaded) {
            children = readChildNodes(monitor, null);
            getModel().fireNodeUpdate(this, this, DBNEvent.NodeChange.REFRESH);
        }
    }

    private void disposeFileSystems() {
        if (children != null) {
            for (DBNNode fs : children) {
                DBNUtils.disposeNode(fs, false);
            }
            children = null;
        }
    }

    @Override
    public boolean isHidden() {
        return true;
    }

    @NotNull
    @Override
    public String toString() {
        return "FileSystems(" + getParentNode()  +")";
    }

    @Override
    public boolean needsInitialization() {
        return children == null;
    }

    @Override
    @Nullable
    public DBNNode[] getCachedChildren() {
        return children;
    }

    @Override
    public void setCachedChildren(DBNNode[] children) {
        // ignore
    }
}
