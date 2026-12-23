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

package org.jkiss.dbeaver.registry;

import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.SubMonitor;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPNativeClientLocation;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.OSDescriptor;
import org.jkiss.dbeaver.registry.driver.DriverDescriptor;
import org.jkiss.dbeaver.registry.driver.DriverLibraryRepository;
import org.jkiss.dbeaver.registry.driver.DriverUtils;
import org.jkiss.dbeaver.runtime.WebUtils;
import org.jkiss.dbeaver.utils.ContentUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.*;
import java.net.URL;
import java.util.*;

/**
 * NativeClientDistributionDescriptor
 */
public class NativeClientDistributionDescriptor {
    private static final Log log = Log.getLog(NativeClientDistributionDescriptor.class);

    private final List<NativeClientFileDescriptor> files = new ArrayList<>();
    private final Set<String> supportedDrivers = new HashSet<>();
    private OSDescriptor os;
    private String targetPath;
    private String remotePath;
    private String resourcePath;

    public NativeClientDistributionDescriptor(IConfigurationElement config) {
        String osName = config.getAttribute(RegistryConstants.ATTR_OS);
        this.os = osName == null ? null : new OSDescriptor(
            osName,
            config.getAttribute(RegistryConstants.ATTR_ARCH));

        this.targetPath = config.getAttribute("targetPath");
        this.remotePath = config.getAttribute("remotePath");
        this.resourcePath = config.getAttribute("resourcePath");
        for (IConfigurationElement fileElement : config.getChildren("file")) {
            if (DriverUtils.matchesBundle(fileElement)) {
                this.files.add(new NativeClientFileDescriptor(fileElement));
            }
        }
        for (IConfigurationElement element : config.getChildren(RegistryConstants.TAG_DRIVER)) {
            supportedDrivers.add(element.getAttribute(RegistryConstants.ATTR_ID));
        }
    }

    public OSDescriptor getOs() {
        return os;
    }

    public boolean supports(@NotNull DBPDriver driver) {
        return supportedDrivers.isEmpty() || supportedDrivers.contains(driver.getId());
    }

    public String getTargetPath() {
        return targetPath;
    }

    public String getRemotePath() {
        return remotePath;
    }

    public String getResourcePath() {
        return resourcePath;
    }

    public boolean downloadFiles(@NotNull DBRProgressMonitor monitor, @NotNull DBPNativeClientLocation location)
        throws DBException, InterruptedException {
        File targetPath = location.getPath();
        List<NativeClientFileDescriptor> filesToDownload = new ArrayList<>();
        for (NativeClientFileDescriptor file : files) {
            String fileName = file.getName();
            File targetFile = new File(targetPath, fileName);
            if (!targetFile.isFile() || targetFile.length() == 0) {
                filesToDownload.add(file);
            }
        }

        if (filesToDownload.isEmpty()) {
            return true;
        }

        if (!targetPath.exists()) {
            if (!targetPath.mkdirs()) {
                throw new DBException("Can't create target folder '" + targetPath.getAbsolutePath() + "'");
            }
        }
        IProgressMonitor progress = RuntimeUtils.getNestedMonitor(monitor);
        SubMonitor batch = SubMonitor.convert(progress, location.getDisplayName(), filesToDownload.size());
        try {
            for (int i = 0; i < filesToDownload.size(); i++) {
                if (monitor.isCanceled()) {
                    throw new InterruptedException();
                }
                String fileName = filesToDownload.get(i).getName();
                String taskName = "Download local client file '" + fileName + "' (" + (i + 1) + "/" + filesToDownload.size() + ")";
                batch.setTaskName(taskName);
                downloadFile(RuntimeUtils.makeMonitor(batch.newChild(1)), targetPath, fileName, taskName);
            }
            batch.done();
            return true;
        } finally {
            progress.done();
        }
    }

    private void downloadFile(
        @NotNull DBRProgressMonitor monitor,
        @NotNull File targetPath,
        @NotNull String fileName,
        @NotNull String taskName
    ) throws DBException, InterruptedException {
        File targetFile = new File(targetPath, fileName);
        String fileRemotePath = remotePath + "/" + fileName;
        String localResourcePath = resourcePath + "/" + fileName;

        // Try to extract local resource file
        URL url = DataSourceProviderRegistry.getInstance().findResourceURL(localResourcePath);
        if (url != null) {
            try {
                url = FileLocator.toFileURL(url);
                File localFile = new File(url.getFile());
                if (localFile.isFile() && localFile.length() > 0) {
                    boolean copied = false;
                    try {
                        try (InputStream is = new FileInputStream(localFile); OutputStream os = new FileOutputStream(targetFile)) {
                            ContentUtils.copyStreams(is, localFile.length(), os, monitor);
                        }
                        if (monitor.isCanceled()) {
                            throw new InterruptedException();
                        }
                        copied = true;
                        return;
                    } catch (IOException e) {
                        log.debug("IO error copying resource file '" + localResourcePath + "'", e);
                    } finally {
                        if (!copied) {
                            deleteIncompleteFile(targetFile);
                        }
                    }
                }
            } catch (IOException ex) {
                log.debug("Error locating resource file '" + localResourcePath + "'", ex);
            }
        }
        // Try to download remote file
        if (fileRemotePath.startsWith(DriverLibraryRepository.PATH_PREFIX)) {
            fileRemotePath = fileRemotePath.substring(DriverLibraryRepository.PATH_PREFIX.length());
            String primarySource = DriverDescriptor.getDriversPrimarySource();
            if (!primarySource.endsWith("/") && !fileRemotePath.startsWith("/")) {
                primarySource += '/';
            }
            String externalURL = primarySource + fileRemotePath;
            boolean downloaded = false;
            try {
                if (WebUtils.downloadRemoteFile(monitor, taskName, externalURL, targetFile.toPath(), null) == 0) {
                    throw new IOException("Downloaded file is empty");
                }
                downloaded = true;
            } catch (IOException e) {
                throw new DBException("Error downloading file '" + fileName + "': " + e.getMessage(), e);
            } finally {
                if (!downloaded) {
                    deleteIncompleteFile(targetFile);
                }
            }
        }
    }

    private static void deleteIncompleteFile(@NotNull File file) {
        if (file.isFile() && !file.delete()) {
            log.warn("Error deleting incomplete client file '" + file.getAbsolutePath() + "'");
        }
    }

    @Override
    public String toString() {
        return os.toString();
    }
}
