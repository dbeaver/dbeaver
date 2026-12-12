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

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystem;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystemRoot;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystems;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithReturn;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

public class EFSNIOFileSystemTest extends DBeaverUnitTest {

    @Test
    public void cachedLookupDoesNotEnterModalContext() throws DBException {
        assertStoreResolution(true, true);
    }

    @Test
    public void uncachedFileSystemsLoadWithMonitor() throws DBException {
        assertStoreResolution(false, false);
    }

    @Test
    public void uncachedRootsLoadWithMonitor() throws DBException {
        assertStoreResolution(true, false);
    }

    private void assertStoreResolution(boolean fileSystemsLoaded, boolean rootsLoaded) throws DBException {
        DBPPlatform platform = Mockito.mock(DBPPlatform.class, Mockito.RETURNS_DEEP_STUBS);
        DBPPlatformUI platformUI = Mockito.mock(DBPPlatformUI.class);
        DBFVirtualFileSystem fileSystem = Mockito.mock(DBFVirtualFileSystem.class);
        DBFVirtualFileSystemRoot root = Mockito.mock(DBFVirtualFileSystemRoot.class);
        Path rootPath = Path.of("cloud-root");
        URI uri = URI.create("dbvfs://test-project/test/storage/root?folder/test%20query.sql");

        var navigator = platform.getNavigatorModel();
        var workspace = platform.getWorkspace();
        Mockito.when(navigator.getRoot().getParentNode()).thenReturn(null);
        Mockito.when(navigator.getRoot().getModel()).thenReturn(navigator);
        Mockito.when(navigator.getModelWorkspace()).thenReturn(workspace);
        DBNFileSystems fileSystems = new DBNFileSystems(navigator.getRoot());
        Mockito.when(navigator.getRoot().getExtraNode(DBNFileSystems.class)).thenReturn(fileSystems);
        Mockito.when(platform.getWorkspace().getFileSystemManager().getVirtualFileSystems(Mockito.any()))
            .thenAnswer(invocation -> {
                Assertions.assertFalse(invocation.<DBRProgressMonitor>getArgument(0).isForceCacheUsage());
                return List.of(fileSystem);
            });
        Mockito.when(fileSystem.getType()).thenReturn("test");
        Mockito.when(fileSystem.getId()).thenReturn("storage");
        Mockito.when(fileSystem.getRootFolders(Mockito.any())).thenAnswer(invocation -> {
            Assertions.assertFalse(invocation.<DBRProgressMonitor>getArgument(0).isForceCacheUsage());
            return List.of(root);
        });
        Mockito.when(root.getRootId()).thenReturn("root");
        Mockito.when(root.getRootPath(Mockito.any())).thenReturn(rootPath);
        Mockito.when(platformUI.runWithMonitor(Mockito.any())).thenAnswer(invocation ->
            invocation.<DBRRunnableWithReturn<?>>getArgument(0).runTask(new VoidProgressMonitor()));

        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            workbench.when(DBWorkbench::getPlatformUI).thenReturn(platformUI);
            if (fileSystemsLoaded) {
                fileSystems.getChildren(new VoidProgressMonitor());
            }
            if (rootsLoaded) {
                fileSystems.getFileSystem("test", "storage").getChildren(new VoidProgressMonitor());
            }

            EFSNIOFileSystem efs = new EFSNIOFileSystem();
            for (int i = 0; i < 2; i++) {
                EFSNIOFileStore store = Assertions.assertInstanceOf(EFSNIOFileStore.class, efs.getStore(uri));
                Assertions.assertEquals(rootPath.resolve("folder/test query.sql"), store.getPath());
                Assertions.assertEquals(uri, store.toURI());
            }
            Mockito.verify(platformUI, Mockito.times(rootsLoaded ? 0 : 1)).runWithMonitor(Mockito.any());
            Mockito.verify(fileSystem).getRootFolders(Mockito.any());
            Mockito.verify(platform.getWorkspace().getFileSystemManager()).getVirtualFileSystems(Mockito.any());
        }
    }
}
