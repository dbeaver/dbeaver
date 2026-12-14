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
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.fs.DBFUtils;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystemRoot;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.navigator.DBNLazyNode;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.nio.file.Path;

/**
 * DBNFileSystemRoot
 */
public class DBNFileSystemRoot extends DBNPathBase implements DBNLazyNode
{
    private static final Log log = Log.getLog(DBNFileSystemRoot.class);

    private volatile DBFVirtualFileSystemRoot root;
    private Path path;

    public DBNFileSystemRoot(@NotNull DBNNode parentNode, @NotNull DBFVirtualFileSystemRoot root) {
        super(parentNode);
        this.root = root;
    }

    @NotNull
    public DBFVirtualFileSystemRoot getRoot() {
        return root;
    }

    @Override
    public boolean isDisposed() {
        return root == null || super.isDisposed();
    }

    @Override
    protected void dispose(boolean reflect) {
        this.root = null;
        super.dispose(reflect);
    }

    @Override
    public boolean supportsRename() {
        return false;
    }

    @NotNull
    @Override
    public String getNodeType() {
        return DBFUtils.DBVFS_NODE_TYPE + ".folder";
    }

    @NotNull
    @Override
    public String getNodeTypeLabel() {
        return ModelMessages.fs_folder;
    }

    @NotNull
    @Override
    @Property(id = DBConstants.PROP_ID_NAME, viewable = true, order = 1)
    public String getNodeDisplayName() {
        return root.getName();
    }

    @NotNull
    @Override
    public String getNodeId() {
        return getParentNode() instanceof DBNFileSystems ? root.getFileSystem().getId() : super.getNodeId();
    }

    @Nullable
    @Override
    public DBPImage getNodeIcon() {
        if (getParentNode() instanceof DBNFileSystems) {
            var descriptor = DBWorkbench.getPlatform().getFileSystemRegistry().getFileSystemProvider(root.getFileSystem().getProviderId());
            if (descriptor != null && descriptor.getIcon() != null) {
                return descriptor.getIcon();
            }
            return root.getRootIcon();
        }
        return DBIcon.TREE_FOLDER_CONSTRAINT;
    }

    @Override
    public boolean isDirectory() {
        return true;
    }

    @Nullable
    @Override
    public DBNNode refreshNode(@NotNull DBRProgressMonitor monitor, @Nullable Object source) throws DBException {
        this.path = null;
        return super.refreshNode(monitor, source);
    }

    @Nullable
    @Override
    public synchronized Path getPath() {
        DBFVirtualFileSystemRoot currentRoot = root;
        if (currentRoot == null) {
            return null;
        }
        if (path == null) {
            try {
                path = currentRoot.getRootPath(new VoidProgressMonitor());
            } catch (DBException e) {
                log.error("Error resolving file system root", e);
                path = Path.of(".nonexistentfolder");
            }
        }
        return path;
    }

    @Override
    protected synchronized void setPath(Path path) {
        this.path = path;
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        DBFVirtualFileSystemRoot currentRoot = root;
        if (currentRoot == null) {
            return null;
        }
        if (adapter.isInstance(currentRoot)) {
            return adapter.cast(currentRoot);
        }
        return super.getAdapter(adapter);
    }

    @NotNull
    @Override
    public String toString() {
        return root.getRootId() + "@" + root.getFileSystem().getId() + "->" + super.toString();
    }
}
