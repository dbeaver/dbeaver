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

import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.fs.DBFAbortableOutputStream;
import org.jkiss.dbeaver.model.fs.DBFUtils;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOFile;
import org.jkiss.dbeaver.model.fs.nio.EFSNIOFileSystemRoot;
import org.jkiss.dbeaver.model.navigator.fs.DBNPath;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.spi.FileSystemProvider;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DBNFileDropTest {
    @Test
    void navigatorDropReplacesPinnedItemWithoutDeletingIt(@TempDir @NotNull Path localDirectory) throws Exception {
        var target = new StagedDestination(true);
        Path sourceFile = Files.writeString(localDirectory.resolve("report.sql"), "new content");
        var source = Mockito.mock(DBNNode.class);
        Mockito.when(source.getAdapter(Path.class)).thenReturn(sourceFile);
        Mockito.when(source.getNodeDisplayName()).thenReturn("report.sql");

        Path folderPath = Mockito.mock(Path.class);
        Mockito.when(folderPath.getFileSystem()).thenReturn(target.fileSystem);
        Mockito.when(folderPath.resolve("report.sql")).thenReturn(target.namedFile);
        DBNPath folder = Mockito.spy(new DBNPath(null, folderPath));
        Mockito.doReturn(true).when(folder).isDirectory();
        Mockito.doReturn(folder).when(folder).refreshNode(Mockito.any(), Mockito.eq(folder));
        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        DBPPlatformUI ui = Mockito.mock(DBPPlatformUI.class);
        Mockito.when(ui.confirmAction(Mockito.anyString(), Mockito.anyString())).thenReturn(true);

        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            workbench.when(DBWorkbench::getPlatformUI).thenReturn(ui);
            folder.dropNodes(new VoidProgressMonitor(), List.of(source));
        }

        assertEquals("new content", target.stream.published);
        assertFalse(target.stream.aborted);
        assertTrue(Files.exists(sourceFile));
        Mockito.verify(target.provider).newOutputStream(target.exactFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
        target.verifyNothingDeleted();
    }

    @Test
    void externalDropLeavesExistingItemIntactWhenTheSourceReadFails() throws Exception {
        var target = new StagedDestination(true);
        var file = new EFSNIOFile(Mockito.mock(EFSNIOFileSystemRoot.class), target.namedFile);
        var sourceFailure = new IOException("Source read failed");
        InputStream input = new InputStream() {
            private boolean first = true;

            @Override
            public int read() throws IOException {
                if (first) {
                    first = false;
                    return 'a';
                }
                throw sourceFailure;
            }
        };

        CoreException error = assertThrows(CoreException.class, () -> file.setContents(input, true, false, new NullProgressMonitor()));

        assertSame(sourceFailure, error.getStatus().getException());
        assertEquals(1, target.stream.staged.size());
        assertTrue(target.stream.aborted);
        assertEquals("previous content", target.stream.published);
        target.verifyNothingDeleted();
    }

    @Test
    void canceledDropDoesNotPublishANewItem() throws Exception {
        var target = new StagedDestination(false);
        var monitor = new NullProgressMonitor();
        var input = new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override
            public int read(@NotNull byte[] b, int off, int len) {
                monitor.setCanceled(true);
                return super.read(b, off, len);
            }
        };

        assertThrows(OperationCanceledException.class, () -> DBFUtils.copyFile(
            RuntimeUtils.makeMonitor(monitor), input, target.namedFile));

        assertTrue(target.stream.aborted);
        assertNull(target.stream.published);
        Mockito.verify(target.provider).newOutputStream(target.namedFile, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW);
        target.verifyNothingDeleted();
    }

    @Test
    void sourceCloseFailureAbortsBeforeReplacingTheExistingItem() throws Exception {
        var target = new StagedDestination(true);
        var sourceFailure = new IOException("Source close failed");
        var input = new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override
            public void close() throws IOException {
                throw sourceFailure;
            }
        };

        assertSame(sourceFailure, assertThrows(IOException.class, () ->
            DBFUtils.copyFile(new VoidProgressMonitor(), input, target.namedFile)));

        assertTrue(target.stream.aborted);
        assertEquals("previous content", target.stream.published);
        target.verifyNothingDeleted();
    }

    private static class StagedDestination {
        private final FileSystemProvider provider = Mockito.mock(
            FileSystemProvider.class, Mockito.withSettings().extraInterfaces(DBFAbortableOutputStream.Provider.class));
        private final FileSystem fileSystem = Mockito.mock(FileSystem.class);
        private final Path namedFile = Mockito.mock(Path.class);
        private final Path exactFile = Mockito.mock(Path.class);
        private final StagedStream stream = new StagedStream();

        StagedDestination(boolean exists) throws IOException {
            Mockito.when(fileSystem.provider()).thenReturn(provider);
            Mockito.when(fileSystem.getSeparator()).thenReturn("/");
            Mockito.when(namedFile.getFileSystem()).thenReturn(fileSystem);
            Mockito.when(exactFile.getFileSystem()).thenReturn(fileSystem);
            if (exists) {
                stream.published = "previous content";
                Mockito.when(namedFile.toRealPath()).thenReturn(exactFile);
                Mockito.when(provider.newOutputStream(exactFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
                    .thenReturn(stream);
            } else {
                Mockito.when(namedFile.toRealPath()).thenThrow(new NoSuchFileException("report.sql"));
                Mockito.when(provider.newOutputStream(namedFile, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW))
                    .thenReturn(stream);
            }
        }

        void verifyNothingDeleted() throws IOException {
            Mockito.verify(provider, Mockito.never()).deleteIfExists(Mockito.any());
            Mockito.verify(provider, Mockito.never()).delete(Mockito.any());
        }
    }

    private static class StagedStream extends OutputStream implements DBFAbortableOutputStream {
        private final ByteArrayOutputStream staged = new ByteArrayOutputStream();
        private String published;
        private boolean aborted;

        @Override
        public void write(int b) {
            staged.write(b);
        }

        @Override
        public void close() {
            if (!aborted) {
                published = staged.toString(StandardCharsets.UTF_8);
            }
        }

        @Override
        public void abort() {
            aborted = true;
        }
    }
}
