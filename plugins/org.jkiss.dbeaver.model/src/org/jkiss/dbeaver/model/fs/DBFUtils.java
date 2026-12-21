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

package org.jkiss.dbeaver.model.fs;

import org.eclipse.core.runtime.OperationCanceledException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceFolder;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.auth.SMSessionContext;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.registry.fs.FileSystemProviderRegistry;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.DataSourceUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.IOUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Virtual file system utils
 */
public class DBFUtils {

    private static final Log log = Log.getLog(DBFUtils.class);

    public static final String DBVFS_NODE_TYPE = "dbvfs";
    public static final String PRODUCT_FEATURE_MULTI_FS = "multi-fs";
    private static final String FILE_DATABASES_FOLDER = "File databases";

    private static volatile Boolean SUPPORT_MULTI_FS = null;

    private static final Map<FileSystem, String> fileSystemIdCache = new IdentityHashMap<>();

    private static final Map<String, FileSystem> externalFileSystemBySchema = new ConcurrentHashMap<>();

    public static boolean supportsMultiFileSystems(@NotNull DBPProject project) {
        if (SUPPORT_MULTI_FS == null) {
            SUPPORT_MULTI_FS = DBWorkbench.getPlatform().getApplication().hasProductFeature(PRODUCT_FEATURE_MULTI_FS);
            if (SUPPORT_MULTI_FS == null) {
                SUPPORT_MULTI_FS = false;
            }
        }
        return SUPPORT_MULTI_FS;
    }

    @NotNull
    public static Path resolvePathFromString(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBPProject project,
        @NotNull String pathOrUri
    ) throws DBException {
        if (project != null) {
            return project.getFileSystemManager().getPathFromString(monitor, pathOrUri);
        } else {
            return Path.of(pathOrUri);
        }
    }

    @NotNull
    public static Path resolvePathFromURI(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBPProject project,
        @NotNull URI uri
    ) throws DBException {
        if (project != null) {
            return project.getFileSystemManager().getPathFromURI(monitor, uri);
        } else {
            return Path.of(uri);
        }
    }

    @NotNull
    public static Path resolvePathFromString(
        @NotNull DBRRunnableContext runnableContext,
        @Nullable DBPProject project,
        @NotNull String pathOrUri
    ) throws DBException {
        if (!IOUtils.isLocalFile(pathOrUri) && project != null && DBFUtils.supportsMultiFileSystems(project)) {
            try {
                Path[] result = new Path[1];
                runnableContext.run(true, true, monitor -> {
                    try {
                        result[0] = project.getFileSystemManager().getPathFromString(monitor, pathOrUri);
                    } catch (DBException e) {
                        throw new InvocationTargetException(e);
                    }
                });
                return result[0];
            } catch (InvocationTargetException e) {
                throw new DBException("Error getting path", e.getTargetException());
            } catch (InterruptedException e) {
                throw new DBException("Canceled");
            }
        } else {
            if (pathOrUri.startsWith("file:")) {
                try {
                    return Path.of(new URI(pathOrUri));
                } catch (URISyntaxException e) {
                    log.debug(e);
                }
            }
            return Path.of(pathOrUri);
        }
    }

    public static String convertPathToString(@NotNull Path path) {
        return IOUtils.isLocalPath(path) ? path.toString() : DBFUtils.getUriFromPath(path).toString();
    }

    /**
     * Copies a file, using staged writes instead of NIO's delete-and-copy fallback for foreign providers.
     * Copies within one provider keep that provider's native behavior.
     */
    public static void copyFile(@NotNull DBRProgressMonitor monitor, @NotNull Path source, @NotNull Path target) throws IOException {
        var targetProvider = target.getFileSystem().provider();
        if (targetProvider instanceof DBFAbortableOutputStream.Provider && targetProvider != source.getFileSystem().provider()) {
            checkCopyCanceled(monitor);
            copyFile(monitor, Files.newInputStream(source), target);
        } else {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Copies and closes the source stream. For staged providers, publishes only after the source has been read and closed.
     */
    public static void copyFile(@NotNull DBRProgressMonitor monitor, @NotNull InputStream source, @NotNull Path target) throws IOException {
        OutputStream output = null;
        try {
            try (source) {
                if (!(target.getFileSystem().provider() instanceof DBFAbortableOutputStream.Provider)) {
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
                checkCopyCanceled(monitor);
                // Pin the replacement to the existing item rather than deleting it or resolving its name again.
                Path destination;
                StandardOpenOption option;
                try {
                    destination = target.toRealPath();
                    option = StandardOpenOption.TRUNCATE_EXISTING;
                } catch (NoSuchFileException e) {
                    destination = target;
                    option = StandardOpenOption.CREATE_NEW;
                }
                checkCopyCanceled(monitor);
                output = Files.newOutputStream(destination, StandardOpenOption.WRITE, option);
                byte[] buffer = new byte[IOUtils.DEFAULT_BUFFER_SIZE];
                for (;;) {
                    checkCopyCanceled(monitor);
                    int count = source.read(buffer);
                    if (count < 0) {
                        break;
                    }
                    output.write(buffer, 0, count);
                }
            }
            checkCopyCanceled(monitor);
            output.close();
        } catch (IOException | RuntimeException | Error failure) {
            if (output instanceof DBFAbortableOutputStream staged) {
                try {
                    staged.abort();
                } catch (IOException | RuntimeException cleanupFailure) {
                    if (cleanupFailure != failure) {
                        failure.addSuppressed(cleanupFailure);
                    }
                }
            }
            throw failure;
        }
    }

    private static void checkCopyCanceled(@NotNull DBRProgressMonitor monitor) {
        if (monitor.isCanceled() || Thread.currentThread().isInterrupted()) {
            throw new OperationCanceledException("File copy was canceled");
        }
    }

    public static URI getUriFromPath(Path path) {
        URI uri = path.toUri();
        String fileSystemId = getFileSystemId(path.getFileSystem());
        if (!CommonUtils.isEmpty(fileSystemId)) {
            try {
                if (!CommonUtils.isEmpty(uri.getAuthority())) {
                    uri = new URI(
                        uri.getScheme(),
                        uri.getAuthority(),
                        uri.getPath(),
                        DBFFileSystemManager.QUERY_PARAM_FS_ID + "=" + fileSystemId,
                        null
                    );
                } else {
                    uri = new URI(
                        uri.getScheme(),
                        uri.getHost(),
                        uri.getPath(),
                        DBFFileSystemManager.QUERY_PARAM_FS_ID + "=" + fileSystemId,
                        null
                    );
                }
            } catch (URISyntaxException e) {
                log.debug("Error generating FS URI", e);
            }
        }
        return uri;
    }

    public static String getFileSystemId(FileSystem fs) {
        return fileSystemIdCache.get(fs);
    }

    public static void mapFileSystem(FileSystem fs, String id) {
        if (id == null) {
            fileSystemIdCache.remove(fs);
        } else {
            fileSystemIdCache.put(fs, id);
        }
    }

    /**
     * Create temporary connection. Useful in case of flat files.
     */
    @Nullable
    public static DBPDataSourceContainer createTemporaryDataSourceContainer(
        @NotNull String connectionName,
        @NotNull DBPProject project,
        @NotNull DBPDriver driver,
        @NotNull DBPConnectionConfiguration configuration
    ) {
        DBPDataSourceRegistry registry = project.getDataSourceRegistry();
        String connectionId = "file_database_" + CommonUtils.truncateString(CommonUtils.escapeIdentifier(configuration.getDatabaseName()),
            48) + "_" + UUID.randomUUID();
        Optional<? extends DBPDataSourceContainer> dataSourceContainerBox = registry.getDataSources().stream()
            .filter(dbpDataSourceContainer -> Objects.equals(
                configuration.getDatabaseName(),
                dbpDataSourceContainer.getExtension(DBConstants.PROP_ORIGINAL_FILE_PATH)
            ))
            .findAny();
        if (dataSourceContainerBox.isPresent()) {
            log.debug("Datasource to :" + configuration.getDatabaseName() + " already exists");
            return dataSourceContainerBox.get();
        }
        DBPDataSourceContainer dsContainer = registry.createDataSource(connectionId, driver, configuration);
        dsContainer.setExtension(DBConstants.PROP_ORIGINAL_FILE_PATH, configuration.getDatabaseName());
        connectionName = "File - " + CommonUtils.truncateString(connectionName, 64);
        dsContainer.setName(DataSourceUtils.generateUniqueDataSourceName(registry, connectionName, 1));
        dsContainer.setTemporary(true);
        DBPDataSourceFolder folder = registry.getFolder(FILE_DATABASES_FOLDER);
        dsContainer.setFolder(folder);
        dsContainer.setDescription("Temporary file datasource for " + configuration.getDatabaseName());

        try {
            registry.addDataSource(dsContainer);
        } catch (DBException e) {
            log.error(e);
            return null;
        }
        return dsContainer;
    }

    public static void move(@NotNull Path from, @NotNull Path to) throws IOException {
        if (IOUtils.isFileFromDefaultFS(to)) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        } else {
            // external fs may not support move
            Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
            Files.delete(from);
        }
    }

    @Nullable
    public static Path getPathFromURI(@NotNull String fileUriString) throws DBException {
        if (IOUtils.isLocalFile(fileUriString)) {
            return Path.of(fileUriString).toAbsolutePath();
        }

        URI fileUri = URI.create(fileUriString);
        if (!fileUri.isAbsolute() || fileUri.getScheme() == null) {
            return Path.of(fileUriString).toAbsolutePath();
        }
        FileSystem defaultFs = FileSystems.getDefault();
        if (defaultFs.provider().getScheme().equals(fileUri.getScheme())) {
            // default filesystem
            return defaultFs.provider().getPath(fileUri);
        } else {
            var externalFsProvider =
                FileSystemProviderRegistry.getInstance().getFileSystemProviderBySchema(fileUri.getScheme());
            if (externalFsProvider == null) {
                log.error("File system not found for scheme: " + fileUri.getScheme());
                return null;
            }

            DBFFileSystemProvider fileSystemProvider = externalFsProvider.getInstance();
            // Use provider's classloader because filesystem registered there as service
            ClassLoader fsClassloader = fileSystemProvider.getClass().getClassLoader();
            Map<String, ?> env = fileSystemProvider.prepareEnv(System.getenv());
            try {
                FileSystem externalFileSystem;
                if (externalFileSystemBySchema.containsKey(fileUri.getScheme())) {
                    externalFileSystem = externalFileSystemBySchema.get(fileUri.getScheme());
                } else {
                    externalFileSystem = FileSystems.newFileSystem(
                        fileUri,
                        env,
                        fsClassloader
                    );
                    externalFileSystemBySchema.put(fileUri.getScheme(), externalFileSystem);
                }
                Path path = externalFileSystem.provider().getPath(fileUri);
                return path;
            } catch (Exception e) {
                log.error("Failed to initialize path: " + fileUri, e);
            }
        }
        return null;
    }

    @NotNull
    public static SMSessionContext getSessionContext(@NotNull DBFFileSystemContainer fsContainer) throws DBException {
        if (fsContainer instanceof DBPProject project) {
            return project.getSessionContext();
        } else if (fsContainer instanceof DBPWorkspace workspace) {
            return workspace.getAuthContext();
        }
        throw new DBException("File system container '" + fsContainer + "' doesn't support session context");
    }
}
