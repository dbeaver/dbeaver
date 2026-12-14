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
package org.jkiss.dbeaver.model.navigator;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystemRoot;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOListener;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOResource;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystem;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystemRoot;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystems;
import org.jkiss.dbeaver.model.navigator.fs.DBNPathBase;
import org.jkiss.dbeaver.model.rcp.RCPProject;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.utils.CommonUtils;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;

public class DBFResourceListener implements EFSNIOListener {

    private static final Log log = Log.getLog(DBFResourceListener.class);

    private final DBNFileSystems fileSystems;

    public DBFResourceListener(DBNFileSystems fileSystems) {
        this.fileSystems = fileSystems;
    }

    @Override
    public void resourceChanged(@NotNull EFSNIOResource resource, @NotNull Action action) {
        if (!(fileSystems.getOwnerWorkspace().getActiveProject() instanceof RCPProject rcpProject) ||
            !CommonUtils.equalObjects(rcpProject.getEclipseProject(), resource.getProject())) {
            return;
        }
        DBNNode[] children = fileSystems.getCachedChildren();
        if (children == null) {
            return;
        }
        DBFVirtualFileSystemRoot dbfRoot = resource.getRoot().getRoot();

        for (DBNNode child : children) {
            var fs = DBNFileSystems.getNodeFileSystem(child);
            if (CommonUtils.equalObjects(fs, dbfRoot.getFileSystem())) {
                DBNFileSystemRoot rootNode = switch (child) {
                    case DBNFileSystem group -> group.getRoot(dbfRoot);
                    case DBNFileSystemRoot root when CommonUtils.equalObjects(root.getRoot(), dbfRoot) -> root;
                    default -> null;
                };
                if (rootNode != null) {
                    Path path = resource.getNioPath();
                    if (fs.supportsExactPathUris()) {
                        if (action == Action.CREATE || action == Action.DELETE) {
                            DBNPathBase parentNode = findCachedParent(rootNode, path);
                            if (parentNode != null && !parentNode.needsInitialization()) {
                                try {
                                    // A newly created path may not yet carry an item ID. Let the next listing supply it.
                                    parentNode.refreshNode(new VoidProgressMonitor(), this);
                                } catch (DBException e) {
                                    log.debug("Cannot refresh folder '" + parentNode.getNodeUri() + "'", e);
                                }
                            }
                        }
                        return;
                    }

                    String[] pathSegments = fs.getURISegments(path.toUri());
                    DBNPathBase parentNode = rootNode;
                    // NIO path format /[config-id]/root-id/folder1/file1
                    for (int i = 1; i < pathSegments.length - 1; i++) {
                        String itemName = pathSegments[i];
                        DBNPathBase childNode = parentNode.getChild(itemName);
                        if (childNode == null) {
                            log.debug("Cannot find child node '" + itemName + "' in '" + parentNode.getNodeUri() + "'");
                            return;
                        }
                        parentNode = childNode;
                    }

                    switch (action) {
                        case CREATE -> parentNode.addChildResource(path);
                        case DELETE -> parentNode.removeChildResource(path);
                        default -> {
                        }
                    }
                }
                break;
            }
        }
    }

    @Nullable
    private static DBNPathBase findCachedParent(@NotNull DBNFileSystemRoot root, @NotNull Path path) {
        Path rootPath = root.getPath();
        Deque<Path> parents = new ArrayDeque<>();
        Path parent = path.getParent();
        while (parent != null && !rootPath.equals(parent)) {
            parents.addFirst(parent);
            parent = parent.getParent();
        }
        if (parent == null) {
            return null;
        }
        DBNPathBase node = root;
        for (Path parentPath : parents) {
            node = node.getChild(parentPath);
            if (node == null) {
                return null;
            }
        }
        return node;
    }

}
