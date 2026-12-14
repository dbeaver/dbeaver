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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.fs.event.DBFEvent;
import org.jkiss.dbeaver.model.fs.event.DBFEventListener;
import org.jkiss.dbeaver.model.fs.event.DBFEventManager;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.IOUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class DBFFileSystemManager implements DBFEventListener {
    public static final String QUERY_PARAM_FS_ID = "fs";
    public static final Pattern URI_SCHEME_PREFIX = Pattern.compile("[a-z\\d]+:/.+", Pattern.CASE_INSENSITIVE);

    private static final Log log = Log.getLog(DBFFileSystemManager.class);
    private Map<FileSystemKey, DBFVirtualFileSystem> dbfFileSystems;
    private Map<String, DBException> providerFailures = Map.of();
    @NotNull
    private final DBFFileSystemContainer fsContainer;

    public DBFFileSystemManager(@NotNull DBFFileSystemContainer fsContainer) {
        this.fsContainer = fsContainer;
        DBFEventManager.getInstance().addListener(this);
    }

    /** Reloads the available filesystems, returning false if any provider failed. */
    public synchronized boolean reloadFileSystems(@NotNull DBRProgressMonitor monitor) throws DBException {
        Map<FileSystemKey, DBFVirtualFileSystem> oldFileSystems = dbfFileSystems;
        dbfFileSystems = null;
        providerFailures = Map.of();
        if (oldFileSystems != null) {
            closeFileSystems(oldFileSystems.values());
        }
        Map<FileSystemKey, DBFVirtualFileSystem> fsList = new LinkedHashMap<>();
        Map<String, DBException> failures = new LinkedHashMap<>();
        var fsRegistry = DBWorkbench.getPlatform().getFileSystemRegistry();
        try {
            for (DBFFileSystemDescriptor descriptor : fsRegistry.getFileSystemProviders()) {
                loadFileSystems(monitor, descriptor, fsList, failures);
            }
        } catch (DBInterruptedException | RuntimeException e) {
            closeFileSystems(fsList.values());
            throw e;
        }
        providerFailures = failures;
        dbfFileSystems = fsList;
        return failures.isEmpty();
    }

    private synchronized void reloadProvider(@NotNull DBRProgressMonitor monitor, @NotNull String providerId) throws DBException {
        if (dbfFileSystems == null) {
            // A manager that has not discovered any filesystems will see the new configuration on first use.
            return;
        }
        Map<FileSystemKey, DBFVirtualFileSystem> fsList = new LinkedHashMap<>();
        for (var entry : dbfFileSystems.entrySet()) {
            if (providerId.equals(entry.getKey().providerId())) {
                closeFileSystem(entry.getValue());
            } else {
                fsList.put(entry.getKey(), entry.getValue());
            }
        }
        Map<String, DBException> failures = new LinkedHashMap<>(providerFailures);
        failures.remove(providerId);
        try {
            var descriptor = DBWorkbench.getPlatform().getFileSystemRegistry().getFileSystemProvider(providerId);
            if (descriptor != null) {
                loadFileSystems(monitor, descriptor, fsList, failures);
            }
        } catch (DBInterruptedException | OperationCanceledException e) {
            // The account configuration has already changed. Do not serve its old entries or fallback credentials.
            failures.put(providerId, new DBException("File system reload was canceled", e));
            throw e;
        } finally {
            providerFailures = failures;
            dbfFileSystems = fsList;
        }
    }

    private void loadFileSystems(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBFFileSystemDescriptor descriptor,
        @NotNull Map<FileSystemKey, DBFVirtualFileSystem> fileSystems,
        @NotNull Map<String, DBException> failures
    ) throws DBInterruptedException {
        if (monitor.isCanceled()) {
            throw new DBInterruptedException("File system reload was canceled");
        }
        try {
            var provider = descriptor.getInstance();
            for (DBFVirtualFileSystem fs : provider.getAvailableFileSystems(monitor, fsContainer)) {
                fileSystems.put(new FileSystemKey(fs.getProviderId(), fs.getId()), fs);
            }
        } catch (DBInterruptedException | OperationCanceledException e) {
            throw e;
        } catch (DBException | RuntimeException e) {
            DBException failure = new DBException("Error loading file systems from provider '" + descriptor.getId() + "'", e);
            failures.put(descriptor.getId(), failure);
            log.warn(failure.getMessage(), e);
        }
    }

    private static void closeFileSystems(@NotNull Collection<DBFVirtualFileSystem> fileSystems) {
        for (DBFVirtualFileSystem fileSystem : fileSystems) {
            closeFileSystem(fileSystem);
        }
    }

    private static void closeFileSystem(@NotNull DBFVirtualFileSystem fileSystem) {
        try {
            fileSystem.close();
        } catch (IOException | RuntimeException e) {
            log.debug("Error closing virtual FS", e);
        }
    }

    @NotNull
    public Path getPathFromString(DBRProgressMonitor monitor, String pathOrUri) throws DBException {
        if (URI_SCHEME_PREFIX.matcher(pathOrUri).matches()) {
            return getPathFromURI(monitor, URI.create(pathOrUri));
        } else {
            return Path.of(pathOrUri);
        }
    }

    @NotNull
    public synchronized Path getPathFromURI(DBRProgressMonitor monitor, URI uri) throws DBException {
        if (IOUtils.isLocalURI(uri)) {
            return Path.of(uri);
        }
        String fsType = uri.getScheme();
        if (CommonUtils.isEmpty(fsType)) {
            throw new DBException("File system type not present in the file uri: " + uri);
        }

        DBFFileSystemDescriptor fsProvider = DBWorkbench.getPlatform().getFileSystemRegistry()
            .getFileSystemProviderBySchema(fsType);
        if (fsProvider == null) {
            throw new DBException("File system schema '" + fsType + "' not recognized");
        }

        if (dbfFileSystems == null) {
            reloadFileSystems(monitor);
        }
        DBException failure = providerFailures.get(fsProvider.getId());
        if (failure != null) {
            // A load failure is not an unconfigured provider; do not resolve with fallback credentials.
            throw failure;
        }
        DBFVirtualFileSystem[] fsCandidates = dbfFileSystems.values().stream()
            .filter(fs -> fs.getProviderId().equals(fsProvider.getId())).toArray(DBFVirtualFileSystem[]::new);
        var provider = fsProvider.getInstance();
        if (ArrayUtils.isEmpty(fsCandidates) && provider.supportsUnconfiguredFileSystems()) {
            Path path = DBFUtils.getPathFromURI(uri.toString());
            if (path == null) {
                throw new DBException("File system URI '" + uri + "' is not recognized");
            }
            return path;
        }
        return provider.getPathByURI(monitor, uri, fsCandidates);
    }

    @NotNull
    public synchronized Collection<DBFVirtualFileSystem> getVirtualFileSystems(DBRProgressMonitor monitor) throws DBException {
        if (dbfFileSystems == null) {
            reloadFileSystems(monitor);
        }
        return dbfFileSystems.values();
    }

    /** Returns the current snapshot without discovering filesystems. */
    @NotNull
    public synchronized Collection<DBFVirtualFileSystem> getCachedVirtualFileSystems() {
        return dbfFileSystems == null ? List.of() : List.copyOf(dbfFileSystems.values());
    }

    @Override
    public void handleFileSystemEvent(@NotNull DBFEvent event) {
        try {
            String providerId = event.providerId();
            if (providerId == null) {
                DBWorkbench.getPlatformUI().runWithMonitor(this::reloadFileSystems);
            } else {
                DBWorkbench.getPlatformUI().runWithMonitor(monitor -> {
                    reloadProvider(monitor, providerId);
                    return null;
                });
            }
        } catch (DBException | OperationCanceledException e) {
            log.error(e);
        }
    }

    public void close() {
        DBFEventManager.getInstance().removeListener(this);
    }

    private record FileSystemKey(@NotNull String providerId, @NotNull String id) {
    }

}
