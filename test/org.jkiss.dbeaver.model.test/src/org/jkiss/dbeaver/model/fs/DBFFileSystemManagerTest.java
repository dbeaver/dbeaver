/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.fs.event.DBFEvent;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystems;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithReturn;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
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

    @Test
    void scopedRefreshKeepsUnchangedProviderAndItsNavigatorNode() throws Exception {
        var drive = Mockito.mock(DBFFileSystemProvider.class);
        var other = Mockito.mock(DBFFileSystemProvider.class);
        var driveDescriptor = descriptor("drive", drive);
        var otherDescriptor = descriptor("other", other);
        Mockito.when(registry.getFileSystemProviders()).thenReturn(new DBFFileSystemDescriptor[]{driveDescriptor, otherDescriptor});

        var originalDrive = directFileSystem("Before rename");
        var renamedDrive = directFileSystem("After rename");
        var otherFs = fileSystem("other");
        Mockito.when(otherFs.getId()).thenReturn("account");
        Mockito.when(otherFs.getFileSystemDisplayName()).thenReturn("Other account");
        Mockito.when(drive.getAvailableFileSystems(monitor, container))
            .thenReturn(new DBFVirtualFileSystem[]{originalDrive})
            .thenReturn(new DBFVirtualFileSystem[]{renamedDrive})
            .thenReturn(new DBFVirtualFileSystem[0]);
        Mockito.when(other.getAvailableFileSystems(monitor, container)).thenReturn(new DBFVirtualFileSystem[]{otherFs});

        var platform = platform();
        var workspace = Mockito.mock(DBPWorkspace.class);
        Mockito.when(workspace.getFileSystemManager()).thenReturn(manager);
        var model = new DBNModel(platform, workspace);
        model.initialize();
        var navigator = new DBNFileSystems(model.getRoot());
        model.getRoot().getExtraNodes().add(navigator);
        var ui = synchronousUI();
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            workbench.when(DBWorkbench::getPlatformUI).thenReturn(ui);
            var event = new DBFEvent(DBFEvent.Action.REFRESH, "drive");

            manager.handleFileSystemEvent(event);
            navigator.refreshFromCache();
            Mockito.verifyNoInteractions(drive, other);

            DBNNode[] initialNodes = navigator.getChildren(monitor);
            assertEquals(2, initialNodes.length);
            var driveNode = initialNodes[0];
            var otherNode = initialNodes[1];
            assertSame(originalDrive, DBNFileSystems.getNodeFileSystem(driveNode));
            assertSame(otherFs, DBNFileSystems.getNodeFileSystem(otherNode));

            manager.handleFileSystemEvent(event);
            navigator.refreshFromCache();
            DBNNode[] refreshedNodes = navigator.getCachedChildren();
            assertEquals("After rename", refreshedNodes[0].getNodeDisplayName());
            assertTrue(driveNode.isDisposed());
            assertSame(otherNode, refreshedNodes[1]);
            Mockito.verify(drive, Mockito.times(2)).getAvailableFileSystems(monitor, container);
            Mockito.verify(other).getAvailableFileSystems(monitor, container);
            Mockito.verify(originalDrive).close();
            Mockito.verify(otherFs, Mockito.never()).close();

            manager.handleFileSystemEvent(event);
            navigator.refreshFromCache();
            assertEquals(List.of(otherNode), List.of(navigator.getCachedChildren()));
            assertTrue(refreshedNodes[0].isDisposed());
            Mockito.verify(renamedDrive).close();
            Mockito.verify(other, Mockito.times(1)).getAvailableFileSystems(monitor, container);
            Mockito.verify(otherFs, Mockito.never()).close();

            manager.handleFileSystemEvent(new DBFEvent(DBFEvent.Action.REFRESH));
            Mockito.verify(drive, Mockito.times(4)).getAvailableFileSystems(monitor, container);
            Mockito.verify(other, Mockito.times(2)).getAvailableFileSystems(monitor, container);
            Mockito.verify(otherFs).close();
        } finally {
            model.dispose();
        }
    }

    @Test
    void failedScopedRefreshInvalidatesOnlyTheChangedProvider() throws DBException {
        var drive = Mockito.mock(DBFFileSystemProvider.class);
        var other = Mockito.mock(DBFFileSystemProvider.class);
        var driveDescriptor = descriptor("drive", drive);
        var otherDescriptor = descriptor("other", other);
        Mockito.when(registry.getFileSystemProviders()).thenReturn(new DBFFileSystemDescriptor[]{driveDescriptor, otherDescriptor});
        var failure = new DBException("Cannot reload the provider");
        var driveFs = fileSystem("drive");
        Mockito.when(drive.getAvailableFileSystems(monitor, container))
            .thenReturn(new DBFVirtualFileSystem[]{driveFs})
            .thenThrow(failure);
        var otherFs = fileSystem("other");
        Mockito.when(other.getAvailableFileSystems(monitor, container)).thenReturn(new DBFVirtualFileSystem[]{otherFs});
        var platform = platform();
        var ui = synchronousUI();
        URI driveUri = URI.create("drive://drive-account/file");
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            workbench.when(DBWorkbench::getPlatformUI).thenReturn(ui);

            assertTrue(manager.reloadFileSystems(monitor));
            manager.handleFileSystemEvent(new DBFEvent(DBFEvent.Action.REFRESH, "drive"));
            assertEquals(List.of(otherFs), List.copyOf(manager.getVirtualFileSystems(monitor)));
            assertSame(failure, assertThrows(DBException.class, () -> manager.getPathFromURI(monitor, driveUri)).getCause());
            Mockito.verify(drive, Mockito.never()).supportsUnconfiguredFileSystems();
            Mockito.verify(other).getAvailableFileSystems(monitor, container);
        }
    }

    @NotNull
    private DBPPlatformUI synchronousUI() throws DBException {
        var ui = Mockito.mock(DBPPlatformUI.class);
        Mockito.when(ui.runWithMonitor(Mockito.any())).thenAnswer(invocation ->
            invocation.<DBRRunnableWithReturn<?>>getArgument(0).runTask(monitor));
        return ui;
    }

    @NotNull
    private static DBFVirtualFileSystem directFileSystem(@NotNull String name) {
        // Both interfaces supply a default close() method.
        var fs = Mockito.mock(DBFVirtualFileSystem.class, Mockito.withSettings()
            .mockMaker(MockMakers.SUBCLASS)
            .extraInterfaces(DBFVirtualFileSystemRoot.class));
        var root = (DBFVirtualFileSystemRoot) fs;
        Mockito.when(fs.getId()).thenReturn("account");
        Mockito.when(fs.getProviderId()).thenReturn("drive");
        Mockito.when(root.getFileSystem()).thenReturn(fs);
        Mockito.when(root.getName()).thenReturn(name);
        return fs;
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
        Mockito.when(registry.getFileSystemProvider(id)).thenReturn(descriptor);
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
