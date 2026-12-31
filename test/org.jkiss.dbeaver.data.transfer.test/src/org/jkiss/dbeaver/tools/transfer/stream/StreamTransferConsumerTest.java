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
package org.jkiss.dbeaver.tools.transfer.stream;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDContent;
import org.jkiss.dbeaver.model.data.DBDContentStorage;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.data.DBDValueHandlerProvider;
import org.jkiss.dbeaver.model.exec.DBCAttributeMetaData;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCResultSetMetaData;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.fs.DBFAbortableOutputStream;
import org.jkiss.dbeaver.model.fs.DBFFileSystemManager;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.tools.transfer.IDataTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.processor.FailedExportFileCleanerProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.spi.FileSystemProvider;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class StreamTransferConsumerTest {

    private final StreamConsumerSettings settings = new StreamConsumerSettings();
    private final DBSDataContainer source = Mockito.mock(DBSDataContainer.class);
    private final DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
    private final DBCSession session = Mockito.mock(DBCSession.class);
    private final DBCResultSet resultSet = Mockito.mock(DBCResultSet.class);

    @BeforeEach
    void setUp() throws DBCException {
        Mockito.when(source.getName()).thenReturn("source");
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class);
        Mockito.when(dataSource.getContainer()).thenReturn(Mockito.mock(DBPDataSourceContainer.class));
        Mockito.when(dataSource.getInfo()).thenReturn(Mockito.mock(DBPDataSourceInfo.class));
        Mockito.when(session.getDataSource()).thenReturn(dataSource);
        Mockito.when(session.getProgressMonitor()).thenReturn(monitor);
        DBCResultSetMetaData metaData = Mockito.mock(DBCResultSetMetaData.class);
        Mockito.when(resultSet.getMeta()).thenReturn(metaData);
        Mockito.when(metaData.getAttributes()).thenReturn(List.of());
        settings.setOutputFilePattern("export.txt");
        settings.setOutputEncoding(StandardCharsets.UTF_8.name());
    }

    @Test
    void explicitFormatTakesPrecedenceOverNativeNumbersWhenCopying() throws DBException {
        settings.setOutputClipboard(true);
        var consumer = new StreamTransferConsumer();
        var exporter = Mockito.mock(IStreamDataExporter.class);
        Map<String, Object> properties = Map.of("format", "UI", ModelPreferences.RESULT_NATIVE_NUMERIC_FORMAT, true);
        var parameters = new IDataTransferConsumer.TransferParameters(false, false);
        consumer.initTransfer(source, settings, parameters, exporter, properties, null);
        consumer.fetchStart(session, resultSet, 0, 0);

        var site = ArgumentCaptor.forClass(IStreamDataExporterSite.class);
        Mockito.verify(exporter).init(site.capture());
        assertEquals(DBDDisplayFormat.UI, site.getValue().getExportFormat());
        assertFalse(site.getValue().getProperties().containsKey(ModelPreferences.RESULT_NATIVE_NUMERIC_FORMAT));
    }

    @Test
    void retryAfterFailedTransferInitializesNewExporterAndHeader() throws Exception {
        settings.setOutputClipboard(true);
        StreamTransferConsumer consumer = new StreamTransferConsumer();

        IStreamDataExporter firstExporter = Mockito.mock(IStreamDataExporter.class);
        IDataTransferConsumer.TransferParameters parameters = new IDataTransferConsumer.TransferParameters(false, false);
        consumer.initTransfer(source, settings, parameters, firstExporter, Map.of(), null);
        consumer.fetchStart(session, resultSet, 0, 0);
        consumer.finishTransfer(new VoidProgressMonitor(), new DBException("Invalid query"), null, false);

        IStreamDataExporter retryExporter = Mockito.mock(IStreamDataExporter.class);
        consumer.initTransfer(source, settings, parameters, retryExporter, Map.of(), null);
        consumer.fetchStart(session, resultSet, 0, 0);

        Mockito.verify(firstExporter).dispose();
        Mockito.verify(retryExporter).init(Mockito.any());
        Mockito.verify(retryExporter).exportHeader(session);
    }

    @Test
    void commitsCompleteZipAfterExporterDisposes(@TempDir @NotNull Path directory) throws Exception {
        settings.setCompressResults(true);
        StagedStream stream = new StagedStream();
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        IStreamDataExporter exporter = Mockito.mock(IStreamDataExporter.class);
        IStreamDataExporterSite site = start(consumer, exporter, stream);
        site.getWriter().write("data");
        Mockito.doAnswer(invocation -> {
            site.getWriter().write(" footer");
            return null;
        }).when(exporter).exportFooter(monitor);
        Mockito.doAnswer(invocation -> {
            site.getOutputStream().close();
            assertNull(stream.published);
            return null;
        }).when(exporter).dispose();

        consumer.finishTransfer(monitor, false);

        assertEquals(1, stream.closeCalls);
        assertEquals(0, stream.abortCalls);
        try (ZipFile zip = new ZipFile(Files.write(directory.resolve("export.zip"), stream.published).toFile());
             var entry = zip.getInputStream(zip.getEntry("export.txt"))) {
            assertEquals("data footer", new String(entry.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void abortsWithoutFinalizingZipAfterTransferError() throws Exception {
        settings.setCompressResults(true);
        StagedStream stream = new StagedStream();
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        IStreamDataExporter exporter = Mockito.mock(IStreamDataExporter.class);
        start(consumer, exporter, stream).getWriter().write("partial");

        consumer.finishTransfer(monitor, new DBException("Read failed"), null, false);

        assertAborted(stream);
        assertEquals(0, stream.stagedWrites);
        Mockito.verify(exporter, Mockito.never()).exportFooter(monitor);
        Mockito.verify(exporter).dispose();
    }

    @Test
    void abortsIfCancellationArrivesDuringFinalization() throws Exception {
        StagedStream stream = new StagedStream();
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        IStreamDataExporter exporter = Mockito.mock(IStreamDataExporter.class);
        start(consumer, exporter, stream).getWriter().write("data");
        Mockito.doAnswer(invocation -> {
            Mockito.when(monitor.isCanceled()).thenReturn(true);
            return null;
        }).when(exporter).dispose();

        assertThrows(DBInterruptedException.class, () -> consumer.finishTransfer(monitor, false));

        assertAborted(stream);
    }

    @Test
    void abortsIfPrintWriterSuppressedAnIoFailure() throws Exception {
        StagedStream stream = new StagedStream();
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        IStreamDataExporterSite site = start(consumer, Mockito.mock(IStreamDataExporter.class), stream);
        stream.failWrite = true;
        site.getWriter().println("data");
        stream.failWrite = false;

        assertThrows(DBException.class, () -> consumer.finishTransfer(monitor, false));

        assertAborted(stream);
    }

    @Test
    void abortsIfFinalZipBytesCannotBeFlushed() throws Exception {
        settings.setCompressResults(true);
        StagedStream stream = new StagedStream();
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        IStreamDataExporter exporter = Mockito.mock(IStreamDataExporter.class);
        start(consumer, exporter, stream).getWriter().write("data");
        Mockito.doAnswer(invocation -> {
            stream.failWrite = true;
            return null;
        }).when(exporter).dispose();

        assertThrows(DBException.class, () -> consumer.finishTransfer(monitor, false));

        assertAborted(stream);
    }

    @Test
    void propagatesCommitFailureWithoutRetryingClose() throws Exception {
        StagedStream stream = new StagedStream();
        IOException closeFailure = new IOException("Commit failed");
        stream.closeFailure = closeFailure;
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        start(consumer, Mockito.mock(IStreamDataExporter.class), stream).getWriter().write("data");

        DBException failure = assertThrows(DBException.class, () -> consumer.finishTransfer(monitor, false));
        consumer.finishTransfer(monitor, failure, null, false);

        assertArrayEquals(new Throwable[] {closeFailure}, failure.getSuppressed());
        assertEquals(1, stream.closeCalls);
        assertEquals(1, stream.abortCalls);
        assertNull(stream.published);
    }

    @Test
    void cancellationKeepsPreviouslyCommittedSplitFile() throws Exception {
        settings.setSplitOutFiles(true);
        settings.setMaxOutFileSize(1);
        StagedStream first = new StagedStream();
        StagedStream second = new StagedStream();
        FileSystemProvider provider = Mockito.mock(FileSystemProvider.class);
        Path firstPath = mockNewOutputPath(provider, first);
        Path secondPath = mockNewOutputPath(provider, second);
        StreamTransferConsumer consumer = Mockito.spy(new StreamTransferConsumer());
        Mockito.doReturn(firstPath, secondPath).when(consumer).makeOutputFile(monitor);
        IStreamDataExporter exporter = Mockito.mock(IStreamDataExporter.class);
        IStreamDataExporterSite site = start(consumer, exporter, null);
        Mockito.doAnswer(invocation -> {
            site.getWriter().write("row");
            return null;
        }).when(exporter).exportRow(Mockito.eq(session), Mockito.eq(resultSet), Mockito.any());

        consumer.fetchRow(session, resultSet);
        consumer.fetchRow(session, resultSet);
        Mockito.when(monitor.isCanceled()).thenReturn(true);
        DBInterruptedException canceled = assertThrows(DBInterruptedException.class, () -> consumer.finishTransfer(monitor, false));
        new FailedExportFileCleanerProcessor().processError(monitor, canceled, consumer, null, Map.of());

        assertEquals(1, first.closeCalls);
        assertEquals(0, first.abortCalls);
        assertArrayEquals("row".getBytes(StandardCharsets.UTF_8), first.published);
        assertAborted(second);
        assertEquals(List.of(firstPath), consumer.getOutputFiles());
        Mockito.verify(provider, Mockito.never()).deleteIfExists(Mockito.any());
    }

    @Test
    void abortsWhenOpeningStagedOutputFails() {
        settings.setOutputEncodingBOM(true);
        StagedStream stream = new StagedStream();
        stream.failWrite = true;

        assertThrows(DBCException.class, () -> start(new StreamTransferConsumer(), Mockito.mock(IStreamDataExporter.class), stream));

        assertAborted(stream);
    }

    @Test
    void stagedProviderDoesNotGetCreateDeleteProbe() throws Exception {
        FileSystemProvider provider = Mockito.mock(
            FileSystemProvider.class, Mockito.withSettings().extraInterfaces(DBFAbortableOutputStream.Provider.class)
        );
        Path file = mockNewOutputPath(provider, new StagedStream());
        Path directory = Mockito.mock(Path.class);
        FileSystem fileSystem = file.getFileSystem();
        Mockito.when(directory.getFileSystem()).thenReturn(fileSystem);
        Mockito.when(directory.resolve("export.txt")).thenReturn(file);
        DBPProject project = Mockito.mock(DBPProject.class);
        DBFFileSystemManager manager = Mockito.mock(DBFFileSystemManager.class);
        Mockito.when(project.getFileSystemManager()).thenReturn(manager);
        Mockito.when(manager.getPathFromString(monitor, settings.getOutputFolder())).thenReturn(directory);
        StreamTransferConsumer consumer = new StreamTransferConsumer();
        var parameters = new IDataTransferConsumer.TransferParameters(false, false);
        consumer.initTransfer(source, settings, parameters, Mockito.mock(IStreamDataExporter.class), Map.of(), project);

        assertSame(file, consumer.makeOutputFile(monitor));

        Mockito.verify(provider, Mockito.never()).newByteChannel(Mockito.eq(file), Mockito.any());
        Mockito.verify(provider, Mockito.never()).delete(file);
    }

    @Test
    void createsUsingTheOriginalNameWhenTheStagedDestinationDoesNotExist() throws Exception {
        var target = new StagedDestination();
        Mockito.when(target.namedFile.toRealPath()).thenThrow(new NoSuchFileException("export.txt"));
        var stream = new StagedStream();
        Mockito.when(target.provider.newOutputStream(target.namedFile, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW))
            .thenReturn(stream);

        target.consumer.fetchStart(session, resultSet, 0, 0);
        target.consumer.finishTransfer(monitor, false);

        assertEquals(1, stream.closeCalls);
        assertEquals(List.of(target.namedFile), target.consumer.getOutputFiles());
    }

    @Test
    void propagatesAmbiguousStagedDestinationInsteadOfTryingToCreateIt() throws Exception {
        var target = new StagedDestination();
        var ambiguous = new FileSystemException("export.txt", null, "Ambiguous name");
        Mockito.when(target.namedFile.toRealPath()).thenThrow(ambiguous);

        DBCException error = assertThrows(DBCException.class, () -> target.consumer.fetchStart(session, resultSet, 0, 0));

        assertSame(ambiguous, error.getCause());
        Mockito.verify(target.provider, Mockito.never()).newOutputStream(Mockito.any(), Mockito.any(), Mockito.any());
    }

    @Test
    void appendReadsAndReplacesTheSamePinnedFile() throws Exception {
        settings.setDataFileConflictBehavior(StreamConsumerSettings.DataFileConflictBehavior.APPEND);
        IAppendableDataExporter exporter = Mockito.mock(IAppendableDataExporter.class);
        var target = new StagedDestination(exporter);
        Path exactFile = mockPath(target.provider);
        Mockito.when(target.namedFile.toRealPath()).thenReturn(exactFile);
        Mockito.when(target.provider.readAttributes(exactFile, BasicFileAttributes.class))
            .thenReturn(Mockito.mock(BasicFileAttributes.class));
        Mockito.when(exporter.isAppendSupported()).thenReturn(true);
        Mockito.when(exporter.shouldTruncateOutputFileBeforeExport()).thenReturn(true);
        Mockito.doAnswer(invocation -> {
            IStreamDataExporterSite site = invocation.getArgument(0);
            assertSame(exactFile, site.getOutputFile());
            return null;
        }).when(exporter).importData(Mockito.any());
        var stream = new StagedStream();
        Mockito.when(target.provider.newOutputStream(exactFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
            .thenReturn(stream);

        target.consumer.fetchStart(session, resultSet, 0, 0);
        target.consumer.finishTransfer(monitor, false);

        Mockito.verify(exporter).importData(Mockito.any());
        assertEquals(1, stream.closeCalls);
        assertEquals(List.of(exactFile), target.consumer.getOutputFiles());
    }

    @Test
    void stagesLobUnderANewNameWhenTheOriginalNameExists() throws Exception {
        var target = new LobDestination();

        target.fetchRow();
        Mockito.verify(target.export.provider, Mockito.never())
            .newOutputStream(Mockito.eq(target.newLob), Mockito.any(), Mockito.any());
        Mockito.verify(target.exporter).exportRow(
            Mockito.eq(session), Mockito.eq(resultSet), Mockito.argThat(row -> row.length == 1 && row[0] == target.newLob)
        );
        target.export.consumer.finishTransfer(monitor, false);

        assertArrayEquals(new byte[]{1, 2, 3}, target.sidecar.published);
        assertNotNull(target.main.published);
        assertArrayEquals(new byte[]{4, 5, 6}, target.previousSidecar.published);
        Mockito.verify(target.export.provider, Mockito.never()).deleteIfExists(Mockito.any());
    }

    @Test
    void preservesThePreviousExportAndLobIfTheMainCommitFails() throws Exception {
        var target = new LobDestination();
        byte[] previousExport = {7, 8, 9};
        target.main.published = previousExport;
        target.main.closeFailure = new IOException("Main upload failed");

        target.fetchRow();
        assertThrows(DBException.class, () -> target.export.consumer.finishTransfer(monitor, false));

        assertArrayEquals(new byte[]{1, 2, 3}, target.sidecar.published);
        assertEquals(1, target.main.closeCalls);
        assertEquals(1, target.main.abortCalls);
        assertArrayEquals(previousExport, target.main.published);
        assertArrayEquals(new byte[]{4, 5, 6}, target.previousSidecar.published);
        Mockito.verify(target.export.provider, Mockito.never()).deleteIfExists(target.exactLob);
    }

    @Test
    void abortsTheNewLobAndMainOutputIfTheLobWriteFails() throws Exception {
        var target = new LobDestination();

        target.fetchRow();
        target.sidecar.failWrite = true;
        assertThrows(DBException.class, () -> target.export.consumer.finishTransfer(monitor, false));

        assertAborted(target.sidecar);
        assertAborted(target.main);
        Mockito.verify(target.export.provider, Mockito.never()).deleteIfExists(Mockito.any());
    }

    @Test
    void doesNotOpenStagedLobOnCancellation() throws Exception {
        var target = new LobDestination();

        target.fetchRow();
        Mockito.when(monitor.isCanceled()).thenReturn(true);
        assertThrows(DBInterruptedException.class, () -> target.export.consumer.finishTransfer(monitor, false));

        assertAborted(target.main);
        Mockito.verify(target.export.provider, Mockito.never())
            .newOutputStream(Mockito.eq(target.newLob), Mockito.any(), Mockito.any());
    }

    @NotNull
    private IStreamDataExporterSite start(
        @NotNull StreamTransferConsumer consumer,
        @NotNull IStreamDataExporter exporter,
        @Nullable OutputStream stream
    ) throws DBException {
        var parameters = new IDataTransferConsumer.TransferParameters(false, false, stream);
        consumer.initTransfer(source, settings, parameters, exporter, Map.of(), null);
        consumer.fetchStart(session, resultSet, 0, 0);
        var site = ArgumentCaptor.forClass(IStreamDataExporterSite.class);
        Mockito.verify(exporter).init(site.capture());
        return site.getValue();
    }

    @NotNull
    private static Path mockNewOutputPath(@NotNull FileSystemProvider provider, @NotNull StagedStream stream) throws IOException {
        Path path = mockPath(provider);
        Mockito.doThrow(new NoSuchFileException("export.txt")).when(provider).checkAccess(path);
        Mockito.when(provider.newOutputStream(path, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW)).thenReturn(stream);
        return path;
    }

    @NotNull
    private static Path mockPath(@NotNull FileSystemProvider provider) {
        FileSystem fileSystem = Mockito.mock(FileSystem.class);
        Path path = Mockito.mock(Path.class);
        Mockito.when(path.getFileSystem()).thenReturn(fileSystem);
        Mockito.when(fileSystem.provider()).thenReturn(provider);
        return path;
    }

    private static void assertAborted(@NotNull StagedStream stream) {
        assertEquals(0, stream.closeCalls);
        assertEquals(1, stream.abortCalls);
        assertNull(stream.published);
    }

    private class StagedDestination {
        private final FileSystemProvider provider = Mockito.mock(
            FileSystemProvider.class, Mockito.withSettings().extraInterfaces(DBFAbortableOutputStream.Provider.class)
        );
        private final Path directory = mockPath(provider);
        private final Path namedFile = mockPath(provider);
        private final StreamTransferConsumer consumer = new StreamTransferConsumer();

        StagedDestination() throws DBException {
            this(Mockito.mock(IStreamDataExporter.class));
        }

        StagedDestination(@NotNull IStreamDataExporter exporter) throws DBException {
            Mockito.when(directory.resolve("export.txt")).thenReturn(namedFile);
            Mockito.when(namedFile.getFileName()).thenReturn(Path.of("export.txt"));
            DBPProject project = Mockito.mock(DBPProject.class);
            DBFFileSystemManager manager = Mockito.mock(DBFFileSystemManager.class);
            Mockito.when(project.getFileSystemManager()).thenReturn(manager);
            Mockito.when(manager.getPathFromString(monitor, settings.getOutputFolder())).thenReturn(directory);
            var parameters = new IDataTransferConsumer.TransferParameters(false, false);
            consumer.initTransfer(source, settings, parameters, exporter, Map.of(), project);
        }
    }

    private class LobDestination {
        private final IStreamDataExporter exporter = Mockito.mock(IStreamDataExporter.class);
        private final StagedDestination export;
        private final StagedStream main = new StagedStream();
        private final StagedStream sidecar = new StagedStream();
        private final StagedStream previousSidecar = new StagedStream();
        private final Path exactLob;
        private final Path newLob;

        LobDestination() throws Exception {
            settings.setLobExtractType(StreamConsumerSettings.LobExtractType.FILES);
            settings.setBlobFileConflictBehavior(StreamConsumerSettings.BlobFileConflictBehavior.OVERWRITE);
            settings.setDataFileConflictBehavior(StreamConsumerSettings.DataFileConflictBehavior.OVERWRITE);
            export = new StagedDestination(exporter);
            Path exactMain = mockPath(export.provider);
            Mockito.when(export.namedFile.toRealPath()).thenReturn(exactMain);
            Mockito.when(exactMain.getFileName()).thenReturn(Path.of("export.txt"));
            Mockito.when(export.provider.readAttributes(exactMain, BasicFileAttributes.class))
                .thenReturn(Mockito.mock(BasicFileAttributes.class));
            Mockito.when(export.provider.newOutputStream(exactMain, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
                .thenReturn(main);
            Path lobDirectory = mockPath(export.provider);
            Path namedLob = mockPath(export.provider);
            exactLob = mockPath(export.provider);
            newLob = mockPath(export.provider);
            previousSidecar.published = new byte[]{4, 5, 6};
            Mockito.when(export.directory.resolve("files")).thenReturn(lobDirectory);
            Mockito.when(lobDirectory.resolve("export.txt-1.data")).thenReturn(namedLob);
            Mockito.when(namedLob.getFileName()).thenReturn(Path.of("export.txt-1.data"));
            Mockito.when(namedLob.toRealPath()).thenReturn(exactLob);
            Mockito.when(export.provider.newOutputStream(exactLob, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING))
                .thenReturn(previousSidecar);
            Mockito.when(lobDirectory.resolve(Mockito.argThat((String name) -> name != null
                && name.startsWith("export.txt-1-") && name.endsWith(".data")))).thenReturn(newLob);
            Mockito.when(export.provider.newOutputStream(newLob, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW))
                .thenReturn(sidecar);

            var attribute = Mockito.mock(DBCAttributeMetaData.class);
            Mockito.when(attribute.getDataKind()).thenReturn(DBPDataKind.BINARY);
            DBCResultSetMetaData metaData = resultSet.getMeta();
            Mockito.doReturn(List.of(attribute)).when(metaData).getAttributes();
            DBPDataSource dataSource = Mockito.mock(
                DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBDValueHandlerProvider.class)
            );
            DBPDataSource originalDataSource = session.getDataSource();
            DBPDataSourceContainer container = originalDataSource.getContainer();
            DBPDataSourceInfo info = originalDataSource.getInfo();
            Mockito.when(dataSource.getContainer()).thenReturn(container);
            Mockito.when(dataSource.getInfo()).thenReturn(info);
            Mockito.when(session.getDataSource()).thenReturn(dataSource);
            var valueHandler = Mockito.mock(DBDValueHandler.class);
            Mockito.when(((DBDValueHandlerProvider) dataSource).getValueHandler(dataSource, session, attribute)).thenReturn(valueHandler);
            var content = Mockito.mock(DBDContent.class);
            var storage = Mockito.mock(DBDContentStorage.class);
            Mockito.when(content.getContents(monitor)).thenReturn(storage);
            Mockito.when(storage.getContentStream()).thenReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
            Mockito.when(valueHandler.fetchValueObject(session, resultSet, attribute, 0)).thenReturn(content);
        }

        void fetchRow() throws DBCException {
            export.consumer.fetchStart(session, resultSet, 0, 0);
            export.consumer.fetchRow(session, resultSet);
        }
    }

    private static class StagedStream extends OutputStream implements DBFAbortableOutputStream {
        private final ByteArrayOutputStream stage = new ByteArrayOutputStream();
        private byte[] published;
        private IOException closeFailure;
        private boolean failWrite;
        private int stagedWrites;
        private int closeCalls;
        private int abortCalls;

        @Override
        public void write(int value) throws IOException {
            if (failWrite) {
                throw new IOException("Staging write failed");
            }
            stagedWrites++;
            stage.write(value);
        }

        @Override
        public void close() throws IOException {
            closeCalls++;
            if (closeFailure != null) {
                throw closeFailure;
            }
            if (abortCalls == 0) {
                published = stage.toByteArray();
            }
        }

        @Override
        public void abort() {
            abortCalls++;
            stage.reset();
        }
    }
}
