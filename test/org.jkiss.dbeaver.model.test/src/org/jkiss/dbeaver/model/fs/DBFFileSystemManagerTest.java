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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DBFFileSystemManagerTest {
    private final DBFRegistry registry = Mockito.mock(DBFRegistry.class);
    private final DBFFileSystemContainer container = Mockito.mock(DBFFileSystemContainer.class);
    private final DBFFileSystemManager manager = new DBFFileSystemManager(container);
    private final VoidProgressMonitor monitor = new VoidProgressMonitor();

    @AfterEach
    void removeListener() {
        manager.close();
    }

    @Test
    void failedProviderDoesNotBlockOtherProvidersAndCanRecoverOnReload() throws DBException {
        var unavailable = Mockito.mock(DBFFileSystemProvider.class);
        var healthy = Mockito.mock(DBFFileSystemProvider.class);
        var unavailableDescriptor = descriptor("unavailable", unavailable);
        var healthyDescriptor = descriptor("healthy", healthy);
        Mockito.when(registry.getFileSystemProviders()).thenReturn(new DBFFileSystemDescriptor[]{unavailableDescriptor, healthyDescriptor});
        var healthyFs = fileSystem("healthy");
        var recoveredFs = fileSystem("unavailable");
        var failure = new DBException("Cannot load configured test accounts");
        Mockito.when(unavailable.getAvailableFileSystems(monitor, container))
            .thenThrow(failure)
            .thenReturn(new DBFVirtualFileSystem[]{recoveredFs});
        Mockito.when(healthy.getAvailableFileSystems(monitor, container)).thenReturn(new DBFVirtualFileSystem[]{healthyFs});
        URI healthyUri = URI.create("healthy://account/file");
        URI unavailableUri = URI.create("unavailable://account/file");
        Path healthyPath = Path.of("healthy-file");
        Path recoveredPath = Path.of("recovered-file");
        Mockito.when(healthy.getPathByURI(monitor, healthyUri, new DBFVirtualFileSystem[]{healthyFs})).thenReturn(healthyPath);
        Mockito.when(unavailable.getPathByURI(monitor, unavailableUri, new DBFVirtualFileSystem[]{recoveredFs})).thenReturn(recoveredPath);

        var platform = platform();
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);

            assertFalse(manager.reloadFileSystems(monitor));
            assertEquals(List.of(healthyFs), List.copyOf(manager.getVirtualFileSystems(monitor)));
            assertSame(healthyPath, manager.getPathFromURI(monitor, healthyUri));
            assertSame(failure, assertThrows(DBException.class, () -> manager.getPathFromURI(monitor, unavailableUri)).getCause());
            Mockito.verify(unavailable, Mockito.never()).supportsUnconfiguredFileSystems();

            assertTrue(manager.reloadFileSystems(monitor));
            assertEquals(List.of(recoveredFs, healthyFs), List.copyOf(manager.getVirtualFileSystems(monitor)));
            assertSame(recoveredPath, manager.getPathFromURI(monitor, unavailableUri));
        }
    }

    @Test
    void aProviderThatCannotInstantiateDoesNotPreventInitialDiscovery() throws DBException {
        var broken = Mockito.mock(DBFFileSystemDescriptor.class);
        Mockito.when(broken.getId()).thenReturn("broken");
        var failure = new IllegalStateException("Cannot instantiate test provider");
        Mockito.when(broken.getInstance()).thenThrow(failure);
        Mockito.when(registry.getFileSystemProviderBySchema("broken")).thenReturn(broken);
        var healthy = Mockito.mock(DBFFileSystemProvider.class);
        var healthyDescriptor = descriptor("healthy", healthy);
        var healthyFs = fileSystem("healthy");
        Mockito.when(healthy.getAvailableFileSystems(monitor, container)).thenReturn(new DBFVirtualFileSystem[]{healthyFs});
        Mockito.when(registry.getFileSystemProviders()).thenReturn(new DBFFileSystemDescriptor[]{broken, healthyDescriptor});

        var platform = platform();
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);

            assertEquals(List.of(healthyFs), List.copyOf(manager.getVirtualFileSystems(monitor)));
            URI brokenUri = URI.create("broken://account/file");
            assertSame(failure, assertThrows(DBException.class, () -> manager.getPathFromURI(monitor, brokenUri)).getCause());
            Mockito.verify(broken).getInstance();
        }
    }

    @NotNull
    private DBPPlatform platform() {
        var platform = Mockito.mock(DBPPlatform.class);
        Mockito.when(platform.getFileSystemRegistry()).thenReturn(registry);
        return platform;
    }

    @NotNull
    private DBFFileSystemDescriptor descriptor(@NotNull String id, @NotNull DBFFileSystemProvider provider) {
        var descriptor = Mockito.mock(DBFFileSystemDescriptor.class);
        Mockito.when(descriptor.getId()).thenReturn(id);
        Mockito.when(descriptor.getInstance()).thenReturn(provider);
        Mockito.when(registry.getFileSystemProviderBySchema(id)).thenReturn(descriptor);
        return descriptor;
    }

    @NotNull
    private static DBFVirtualFileSystem fileSystem(@NotNull String providerId) {
        var fileSystem = Mockito.mock(DBFVirtualFileSystem.class);
        Mockito.when(fileSystem.getId()).thenReturn(providerId + "-account");
        Mockito.when(fileSystem.getProviderId()).thenReturn(providerId);
        return fileSystem;
    }
}
