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
import java.util.Deque;
import java.util.List;

/**
 * DBNFileSystems
 */
public class DBNFileSystems extends DBNNode implements DBNNodeWithCache, DBPHiddenObject {

    private DBNFileSystem[] children;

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
        for (DBNFileSystem fsNode : children) {
            DBFVirtualFileSystem fs = fsNode.getFileSystem();
            if ((type == null || fs.getType().equals(type)) && fs.getId().equals(id)) {
                return fsNode;
            }
        }
        return null;
    }

    public DBNFileSystemRoot getRootFolder(@NotNull DBRProgressMonitor monitor, @NotNull String id) throws DBException {
        Throwable firstError = null;
        for (DBNFileSystem fsNode : ArrayUtils.safeArray(getChildren(monitor))) {
            try {
                DBNFileSystemRoot rootFolder = fsNode.getChild(monitor, id);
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
    @Override
    public DBNFileSystem[] getChildren(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (children == null && !monitor.isForceCacheUsage()) {
            try {
                this.children = readChildNodes(monitor, children);
            } catch (DBException e) {
                this.children = new DBNFileSystem[0];
                throw e;
            }
        }
        return children;
    }

    protected DBNFileSystem[] readChildNodes(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBNFileSystem[] mergeWith
    ) throws DBException {
        monitor.beginTask("Read available file systems", 1);
        List<DBNFileSystem> result = new ArrayList<>();
        DBFFileSystemManager fileSystemManager = getFileSystemManager();

        for (DBFVirtualFileSystem fs : fileSystemManager.getVirtualFileSystems(monitor)) {
            DBNFileSystem newChild = null;
            if (mergeWith != null) {
                for (DBNFileSystem oldFS : mergeWith) {
                    if (equalsFS(fs, oldFS.getFileSystem())) {
                        newChild = oldFS;
                        break;
                    }
                }
            }
            if (newChild == null) {
                newChild = new DBNFileSystem(this, fs);
            }
            result.add(newChild);
        }

        result.sort((o1, o2) -> o1.getNodeDisplayName().compareToIgnoreCase(o2.getNodeDisplayName()));
        monitor.done();
        return result.toArray(new DBNFileSystem[0]);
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

    private boolean equalsFS(DBFVirtualFileSystem fs1, DBFVirtualFileSystem fs2) {
        return fs1.getType().equals(fs2.getType()) && fs1.getId().equals(fs2.getId());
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
            DBNFileSystem[] fileSystems = getChildren(monitor);
            if (fileSystems != null) {
                for (DBNFileSystem fsNode : fileSystems) {
                    DBFVirtualFileSystem fs = fsNode.getFileSystem();
                    if (scheme.equalsIgnoreCase(fs.getType()) && authority.equals(fs.getId()) && fs.supportsExactPathUris()) {
                        return findExactNodeByPath(monitor, fsNode, uri);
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
        @NotNull DBNFileSystem fsNode,
        @NotNull URI uri
    ) throws DBException {
        Path path = fsNode.getFileSystem().getPathByURI(monitor, uri);
        Path rootPath = path.getRoot();
        DBNFileSystemRoot[] roots = fsNode.getChildren(monitor);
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
            for (DBNFileSystem fs : children) {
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
    public DBNFileSystem[] getCachedChildren() {
        return children;
    }

    @Override
    public void setCachedChildren(DBNNode[] children) {
        // ignore
    }
}
