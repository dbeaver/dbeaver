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
package org.jkiss.dbeaver.model.fs.nio;

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.filesystem.IFileStore;
import org.eclipse.core.filesystem.provider.FileSystem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystem;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystemRoot;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystems;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.LocalCacheProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.CommonUtils;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * NIOFileSystem
 *
 * URI format:  dbvfs://project-name/fs-type/fs-id/root-id
 *
 */
public class EFSNIOFileSystem extends FileSystem {

    public static final String DBVFS_FS_ID = "dbvfs";
    static final String EXACT_PATH_QUERY_PREFIX = "pathUri=";

    private static final Log log = Log.getLog(EFSNIOFileSystem.class);

    public EFSNIOFileSystem() {
    }

    @NotNull
    @Override
    public IFileStore getStore(@NotNull URI uri) {
        try {
            // EFS lookups also occur while painting editor tabs. Do not enter a nested
            // modal event loop when the file system and its roots are already loaded.
            IFileStore cachedStore = getFileStoreFromUri(new LocalCacheProgressMonitor(new VoidProgressMonitor()), uri);
            if (cachedStore != null) {
                return cachedStore;
            }
            return DBWorkbench.getPlatformUI().runWithMonitor(
                monitor -> getFileStoreFromUri(monitor, uri));
        } catch (Exception e) {
            if (e instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalArgumentException("Error while getting file store", e);
        }
    }

    // A null result means that the cache-only lookup needs file system initialization.
    @Nullable
    private static IFileStore getFileStoreFromUri(@NotNull DBRProgressMonitor monitor, @NotNull URI uri) {
        Path path = null;

        String projectName = CommonUtils.toString(uri.getHost(), uri.getAuthority());
        String[] vfsPath = CommonUtils.removeTrailingSlash(CommonUtils.removeLeadingSlash(uri.getPath()))
            .split("/");
        String query = uri.getRawQuery();
        if (!CommonUtils.isEmpty(projectName) && vfsPath.length == 3 && !CommonUtils.isEmpty(query)) {
            DBPProject project = DBWorkbench.getPlatform().getWorkspace().getProject(projectName);
            if (project != null) {
                String fsType = vfsPath[0];
                String fsId = vfsPath[1];
                String fsRootPath = vfsPath[2];

                DBNFileSystems fileSystemsNode = DBWorkbench.getPlatform().getNavigatorModel().getRoot().getExtraNode(DBNFileSystems.class);
                if (fileSystemsNode != null) {
                    try {
                        DBNFileSystemRoot fsNodeRoot = fileSystemsNode.getRootFolder(monitor, fsType, fsId, fsRootPath);
                        if (fsNodeRoot != null) {
                            var fileSystem = fsNodeRoot.getRoot().getFileSystem();
                            if (query.startsWith(EXACT_PATH_QUERY_PREFIX) && fileSystem.supportsExactPathUris()) {
                                URI pathUri = URI.create(URLDecoder.decode(
                                    query.substring(EXACT_PATH_QUERY_PREFIX.length()), StandardCharsets.UTF_8));
                                path = fileSystem.getPathByURI(monitor, pathUri);
                            } else {
                                String relPath = CommonUtils.removeLeadingSlash(uri.getQuery());
                                try {
                                    path = fsNodeRoot.getPath().resolve(URLDecoder.decode(relPath, StandardCharsets.UTF_8));
                                } catch (Exception e) {
                                    throw new IllegalArgumentException("Error resolving path '" + relPath + "'", e);
                                }
                            }
                        } else {
                            if (monitor.isForceCacheUsage()) {
                                DBNFileSystem fsNode = fileSystemsNode.getFileSystem(fsType, fsId);
                                if (fileSystemsNode.needsInitialization() || (fsNode != null && fsNode.needsInitialization())) {
                                    return null;
                                }
                            }
                            log.debug("File system '" + fsType + ":" + fsId + "' not found");
                        }
                    } catch (Exception e) {
                        if (e instanceof RuntimeException re) {
                            throw re;
                        }
                        throw new IllegalArgumentException("Error reading file systems", e);
                    }
                }
            }
        }

        if (path == null) {
            // throw new IllegalArgumentException("Invalid " + DBVFS_FS_ID + " URI: " + uri);
            log.debug("Invalid " + DBVFS_FS_ID + " URI: " + uri);
            return EFS.getNullFileSystem().getStore(uri);
        }
        return new EFSNIOFileStore(uri, path);
    }

    @Override
    public int attributes() {
        return EFS.ATTRIBUTE_OWNER_READ
               | EFS.ATTRIBUTE_OWNER_WRITE | EFS.ATTRIBUTE_OWNER_EXECUTE
               | EFS.ATTRIBUTE_GROUP_READ | EFS.ATTRIBUTE_GROUP_WRITE
               | EFS.ATTRIBUTE_GROUP_EXECUTE | EFS.ATTRIBUTE_OTHER_READ
               | EFS.ATTRIBUTE_OTHER_WRITE | EFS.ATTRIBUTE_OTHER_EXECUTE;
    }

    @Override
    public boolean canDelete() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }
}
