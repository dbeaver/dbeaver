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

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.fs.DBFFileSystemManager;
import org.jkiss.dbeaver.model.fs.DBFResourceAdapter;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystem;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystemRoot;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOFile;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOFileStore;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOFileSystem;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOFileSystemRoot;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOListener;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystemRoot;
import org.jkiss.dbeaver.model.navigator.fs.DBNFileSystems;
import org.jkiss.dbeaver.model.navigator.fs.DBNPath;
import org.jkiss.dbeaver.model.rcp.RCPProject;
import org.jkiss.dbeaver.model.runtime.LocalCacheProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.spi.FileSystemProvider;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DBNExactPathTest {
    private final DBPWorkspace workspace = Mockito.mock(
        DBPWorkspace.class, Mockito.withSettings().extraInterfaces(DBFResourceAdapter.class));
    private final DBPPlatform platform = Mockito.mock(DBPPlatform.class);
    private final DBNModel model = new DBNModel(platform, workspace);
    private final DBFVirtualFileSystem fs = Mockito.mock(
        DBFVirtualFileSystem.class, Mockito.withSettings().extraInterfaces(DBFVirtualFileSystemRoot.class));
    private final DBFVirtualFileSystemRoot fsRoot = (DBFVirtualFileSystemRoot) fs;
    private final FileSystem nio = Mockito.mock(FileSystem.class);
    private final FileSystemProvider provider = Mockito.mock(FileSystemProvider.class);
    private final VoidProgressMonitor monitor = new VoidProgressMonitor();
    private final IProject eclipseProject = Mockito.mock(IProject.class);
    private final Path rootPath = path("", null, "testfs://account/");
    private DBNFileSystems fileSystems;
    private DBNFileSystemRoot root;

    @BeforeEach
    void setUp() throws DBException {
        var manager = Mockito.mock(DBFFileSystemManager.class);
        var project = Mockito.mock(RCPProject.class);
        Mockito.when(project.getEclipseProject()).thenReturn(eclipseProject);
        Mockito.when(eclipseProject.getName()).thenReturn("test-project");
        Mockito.when(workspace.getProject("test-project")).thenReturn(project);
        Mockito.when(workspace.getActiveProject()).thenReturn(project);
        Mockito.when(workspace.getFileSystemManager()).thenReturn(manager);
        Mockito.when(platform.getWorkspace()).thenReturn(workspace);
        Mockito.when(platform.getNavigatorModel()).thenReturn(model);
        Mockito.when(nio.provider()).thenReturn(provider);
        Mockito.when(fs.getType()).thenReturn("testfs");
        Mockito.when(fs.getId()).thenReturn("account");
        Mockito.when(fs.supportsExactPathUris()).thenReturn(true);
        Mockito.when(fsRoot.getFileSystem()).thenReturn(fs);
        Mockito.when(fsRoot.getRootId()).thenReturn("account");
        Mockito.when(fsRoot.getRootPath(Mockito.any())).thenReturn(rootPath);
        Mockito.when(manager.getVirtualFileSystems(Mockito.any())).thenReturn(List.of(fs));

        model.initialize();
        fileSystems = new DBNFileSystems(model.getRoot());
        model.getRoot().getExtraNodes().clear();
        model.getRoot().getExtraNodes().add(fileSystems);
        root = (DBNFileSystemRoot) fileSystems.getChildren(monitor)[0];
    }

    @AfterEach
    void tearDown() {
        model.dispose();
    }

    @Test
    void navigatorAndEditorUrisRoundTripSameNamedFiles() throws Exception {
        Path first = path("a + b.sql", rootPath, "testfs://account/a%20+%20b.sql?ids=first");
        Path second = path("a + b.sql", rootPath, "testfs://account/a%20+%20b.sql?ids=second");
        list(rootPath, first, second);
        URI firstUri = first.toUri();
        URI secondUri = second.toUri();
        Mockito.when(fs.getPathByURI(Mockito.any(), Mockito.eq(firstUri))).thenReturn(first);
        Mockito.when(fs.getPathByURI(Mockito.any(), Mockito.eq(secondUri))).thenReturn(second);
        root.getChildren(monitor);

        var firstNode = root.getChild(first);
        var secondNode = root.getChild(second);
        assertNotEquals(firstNode.getNodeUri(), secondNode.getNodeUri());
        assertSame(firstNode, model.getNodeByPath(monitor, firstNode.getNodeUri()));
        assertSame(secondNode, model.getNodeByPath(monitor, secondNode.getNodeUri()));

        URI firstResource = resource(first).getLocationURI();
        URI secondResource = resource(second).getLocationURI();
        assertNotEquals(firstResource, secondResource);
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            var efs = new EFSNIOFileSystem();
            assertSame(first, assertInstanceOf(EFSNIOFileStore.class, efs.getStore(firstResource)).getPath());
            assertSame(second, assertInstanceOf(EFSNIOFileStore.class, efs.getStore(secondResource)).getPath());
            workbench.verify(DBWorkbench::getPlatformUI, Mockito.never());
        }
    }

    @Test
    void legacyEditorUriUsesTheSameFormatAndPathResolution() {
        Mockito.when(fs.supportsExactPathUris()).thenReturn(false);
        Path file = path("shared.sql", rootPath, "testfs://account/shared.sql");
        Mockito.when(rootPath.resolve("shared.sql")).thenReturn(file);
        URI location = resource(file).getLocationURI();
        assertEquals(URI.create("dbvfs://test-project/testfs/account/account/?%2Fshared.sql"), location);
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            assertSame(file, assertInstanceOf(EFSNIOFileStore.class, new EFSNIOFileSystem().getStore(location)).getPath());
        }
    }

    @Test
    void resourceCreationInvalidatesOnlyTheExactParent() throws Exception {
        Path first = path("folder", rootPath, "testfs://account/folder?ids=first");
        Path second = path("folder", rootPath, "testfs://account/folder?ids=second");
        Path created = path("new.sql", second, "testfs://account/folder/new.sql?ids=second,");
        list(rootPath, first, second);
        list(first);
        list(second);
        root.getChildren(monitor);
        var firstFolder = root.getChild(first);
        var secondFolder = root.getChild(second);
        var firstChildren = firstFolder.getChildren(monitor);
        assertNotNull(secondFolder.getChildren(monitor));

        new DBFResourceListener(fileSystems).resourceChanged(resource(created), EFSNIOListener.Action.CREATE);

        var cacheOnly = new LocalCacheProgressMonitor(monitor);
        assertSame(firstChildren, firstFolder.getChildren(cacheOnly));
        assertNull(secondFolder.getChildren(cacheOnly));
    }

    @Test
    void nodesHeldBySelectionDoNotAdaptAfterFileSystemRefresh() {
        var adapter = (DBFResourceAdapter) workspace;
        var childPath = path("file.sql", rootPath, "testfs://account/file.sql?ids=file");
        var child = new DBNPath(root, childPath);
        var rootResource = resource(rootPath);
        var childResource = resource(childPath);
        Mockito.when(adapter.adaptResource(fsRoot, rootPath, IResource.class)).thenReturn(rootResource);
        Mockito.when(adapter.adaptResource(fsRoot, childPath, IResource.class)).thenReturn(childResource);
        assertSame(rootResource, root.getAdapter(IResource.class));
        assertSame(childResource, child.getAdapter(IResource.class));

        Mockito.when(workspace.getFileSystemManager().getCachedVirtualFileSystems()).thenReturn(List.of());
        fileSystems.refreshFromCache();

        assertTrue(root.isDisposed());
        assertNull(root.getAdapter(IResource.class));
        assertNull(child.getAdapter(IResource.class));
        assertNull(root.getAdapter(Path.class));
        assertNull(child.getAdapter(Path.class));
        Mockito.verify(adapter, Mockito.never()).adaptResource(Mockito.isNull(), Mockito.any(), Mockito.eq(IResource.class));
    }

    @NotNull
    private Path path(@NotNull String name, @Nullable Path parent, @NotNull String uri) {
        Path path = Mockito.mock(Path.class);
        Mockito.when(path.getFileName()).thenReturn(Path.of(name));
        Mockito.when(path.getParent()).thenReturn(parent);
        Mockito.when(path.getFileSystem()).thenReturn(nio);
        Mockito.when(path.toUri()).thenReturn(URI.create(uri));
        return path;
    }

    private void list(@NotNull Path directory, @NotNull Path... children) throws IOException {
        var attrs = Mockito.mock(BasicFileAttributes.class);
        Mockito.when(attrs.isDirectory()).thenReturn(true);
        Mockito.when(provider.readAttributes(directory, BasicFileAttributes.class)).thenReturn(attrs);
        Mockito.when(provider.newDirectoryStream(Mockito.eq(directory), Mockito.any())).thenAnswer(invocation -> new DirectoryStream<Path>() {
            @NotNull
            @Override
            public Iterator<Path> iterator() {
                return List.of(children).iterator();
            }

            @Override
            public void close() {
            }
        });
    }

    @NotNull
    private EFSNIOFile resource(@NotNull Path file) {
        return new EFSNIOFile(new EFSNIOFileSystemRoot(eclipseProject, fsRoot, "testfs/account/account"), file);
    }
}
