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
package org.jkiss.dbeaver.tools.transfer.database;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPAdaptable;
import org.jkiss.dbeaver.model.DBPContextProvider;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCFeatureNotSupportedException;
import org.jkiss.dbeaver.model.exec.DBCSavepoint;
import org.jkiss.dbeaver.model.exec.DBCTransactionListener;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.stream.model.StreamDataSource;
import org.jkiss.dbeaver.tools.transfer.stream.model.StreamExecutionContext;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

class DatabaseTransferProducerTest extends DBeaverUnitTest {

    public interface QueryResults extends DBSDataContainer, DBPAdaptable, DBPContextProvider {
    }

    private final DBCTransactionManager manager = Mockito.mock(DBCTransactionManager.class, Mockito.CALLS_REAL_METHODS);
    private final DBCSavepoint point = Mockito.mock(DBCSavepoint.class);
    private final QueryResults results = Mockito.mock(QueryResults.class);
    private final SQLQueryContainer query = Mockito.mock(SQLQueryContainer.class);
    private final StreamTransferConsumer consumer = new StreamTransferConsumer();
    private final DatabaseProducerSettings settings = new DatabaseProducerSettings();
    private StreamDataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new StreamDataSource("source");
        Mockito.when(results.getAdapter(SQLQueryContainer.class)).thenReturn(query);
        Mockito.when(results.getDataSource()).thenReturn(dataSource);
        settings.setOpenNewConnections(false);
    }

    @AfterEach
    void tearDown() {
        dataSource.shutdown(monitor);
    }

    @Test
    void exportsWithEditorContextOnFirstAttemptAfterReconnect() throws DBException {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(container.connect(monitor, true, true)).thenReturn(true);
        Mockito.when(query.getDataSourceContainer()).thenReturn(container);
        Mockito.when(results.getDataSource()).thenReturn(null, dataSource);

        try (var editorContext = dataSource.openIsolatedContext(monitor, "SQL editor", null)) {
            Mockito.when(query.awaitExecutionContext(monitor)).thenReturn(editorContext);

            export();

            Mockito.verify(container).connect(monitor, true, true);
            Mockito.verify(results).readData(
                Mockito.any(), Mockito.argThat(session -> session.getExecutionContext() == editorContext),
                Mockito.same(consumer), Mockito.isNull(),
                Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
            );
        }
    }

    @Test
    void skipsWaitingWhenContextIsReady() throws DBException {
        Mockito.when(results.getExecutionContext()).thenReturn(dataSource.getDefaultContext());

        export();

        Mockito.verifyNoInteractions(query);
    }

    @Test
    void stopsBeforeReadingIfCanceledWhileWaitingForContext() throws DBException {
        Mockito.when(query.awaitExecutionContext(monitor)).thenAnswer(invocation -> {
            Mockito.when(monitor.isCanceled()).thenReturn(true);
            return dataSource.getDefaultContext();
        });

        Assertions.assertThrows(DBInterruptedException.class, this::export);
        Mockito.verify(results, Mockito.never()).readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
        );
    }

    @Test
    void repeatedExportLeavesSharedAutoCommitUntouchedEvenWithExplicitBegin() throws DBException {
        useSharedAutoCommit();

        export();
        export();

        Mockito.verify(results, Mockito.times(2)).readData(Mockito.any(), Mockito.any(), Mockito.same(consumer), Mockito.isNull(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
        verifySharedAutoCommitUntouched();
    }

    @Test
    void failedCountDoesNotRollBackSharedAutoCommitConnection() throws DBException {
        useSharedAutoCommit();
        failCount();

        Assertions.assertThrows(DBException.class, this::export);

        verifySharedAutoCommitUntouched();
        Mockito.verify(results, Mockito.never()).readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
    }

    @Test
    void failedReadDoesNotRollBackSharedAutoCommitConnection() throws DBException {
        useSharedAutoCommit();
        var failure = new DBException("Read failed");
        Mockito.when(results.readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt())).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, this::export));

        verifySharedAutoCommitUntouched();
    }

    @Test
    void manualTransactionWithoutSavepointsIsNeverRolledBack() throws DBException {
        final var context = useTransaction();
        Mockito.when(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS)).thenReturn(true);

        export();

        Mockito.verify(manager).supportsSavepoints();
        Mockito.verify(manager, Mockito.never()).setSavepoint(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
        Mockito.verify(context, Mockito.never()).close();
    }

    @Test
    void failedCountWithoutSavepointStopsBeforeReadingAndPreservesChanges() throws DBException {
        useTransaction();
        failCount();

        Assertions.assertThrows(DBException.class, this::export);

        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(results, Mockito.never()).readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
    }

    @Test
    void failedCountRollsBackToSavepointAndContinuesReading() throws DBException {
        useManualTransaction();
        failCount();

        export();

        var order = Mockito.inOrder(manager, results);
        order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        order.verify(results).readData(Mockito.any(), Mockito.any(), Mockito.same(consumer), Mockito.isNull(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
        order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        order.verify(manager).releaseSavepoint(monitor, point);
        verifyNoFullRollback();
    }

    @Test
    void failedCountRollbackIsNotRetriedOnClose() throws DBException {
        useManualTransaction();
        failCount();
        var error = new DBCException("Rollback failed");
        Mockito.doThrow(error).when(manager).rollback(Mockito.any(), Mockito.same(point));

        Assertions.assertSame(error, Assertions.assertThrows(DBCException.class, this::export));
        Mockito.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        Mockito.verify(manager).releaseSavepoint(monitor, point);
        verifyNoFullRollback();
    }

    @Test
    void successfulManualExportRollsBackBeforeReleasingItsSavepoint() throws DBException {
        useManualTransaction();

        export();

        var order = Mockito.inOrder(manager, results);
        order.verify(manager).setSavepoint(monitor, null);
        order.verify(results).readData(Mockito.any(), Mockito.any(), Mockito.same(consumer), Mockito.isNull(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
        order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        order.verify(manager).releaseSavepoint(monitor, point);
        verifyNoFullRollback();
    }

    @Test
    void skipsExpiredSavepointWhenConsumerCommitsSharedConnection() throws DBException {
        assertSavepointExpired(DBCTransactionListener::transactionCommitted);
    }

    @Test
    void skipsExpiredSavepointAfterFullRollback() throws DBException {
        assertSavepointExpired(listener -> listener.transactionRolledBack(null));
    }

    @Test
    void skipsExpiredSavepointWhenConsumerEnablesAutoCommit() throws DBException {
        assertSavepointExpired(listener -> listener.autoCommitChanged(true));
    }

    private void assertSavepointExpired(@NotNull Consumer<DBCTransactionListener> endTransaction) throws DBException {
        useManualTransaction();
        var listener = ArgumentCaptor.forClass(DBCTransactionListener.class);
        Mockito.doNothing().when(manager).addTransactionListener(listener.capture());
        Mockito.when(results.readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt())).thenAnswer(invocation -> {
                endTransaction.accept(listener.getValue());
                return null;
            });

        export();

        Mockito.verify(manager).removeTransactionListener(listener.getValue());
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).releaseSavepoint(Mockito.any(), Mockito.any());
    }

    @Test
    void unsupportedSavepointReleaseDoesNotFailExport() throws DBException {
        useManualTransaction();
        Mockito.doThrow(new DBCFeatureNotSupportedException(), new DBCException("Unsupported", new SQLFeatureNotSupportedException()))
            .when(manager).releaseSavepoint(monitor, point);

        export();
        export();

        Mockito.verify(manager, Mockito.times(2)).rollback(Mockito.any(), Mockito.same(point));
        Mockito.verify(manager, Mockito.times(2)).releaseSavepoint(monitor, point);
        verifyNoFullRollback();
    }

    @Test
    void failedSavepointReleaseDoesNotFallBackToFullRollback() throws DBException {
        useManualTransaction();
        var failure = new DBCException("Release failed");
        Mockito.doThrow(failure).when(manager).releaseSavepoint(monitor, point);

        Assertions.assertSame(failure, Assertions.assertThrows(DBCException.class, this::export));

        Mockito.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        verifyNoFullRollback();
    }

    @Test
    void failedSavepointRollbackRemainsThePrimaryErrorIfReleaseAlsoFails() throws DBException {
        useManualTransaction();
        var rollback = new DBCException("Rollback failed");
        var release = new DBCException("Release failed");
        Mockito.doThrow(rollback).when(manager).rollback(Mockito.any(), Mockito.same(point));
        Mockito.doThrow(release).when(manager).releaseSavepoint(monitor, point);

        Assertions.assertSame(rollback, Assertions.assertThrows(DBCException.class, this::export));
        Assertions.assertArrayEquals(new Throwable[] {release}, rollback.getSuppressed());
        verifyNoFullRollback();
    }

    @Test
    void cancellationDuringReadOnlyRollsBackToSavepoint() throws DBException {
        useManualTransaction();
        Mockito.when(results.readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()))
            .thenThrow(new DBInterruptedException("Canceled"));

        Assertions.assertThrows(DBInterruptedException.class, this::export);

        Mockito.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        Mockito.verify(manager).releaseSavepoint(monitor, point);
        verifyNoFullRollback();
    }

    @Test
    void failedSavepointCreationNeverFallsBackToFullRollback() throws DBException {
        useManualTransaction();
        Mockito.doThrow(new DBCException("Cannot create savepoint")).when(manager).setSavepoint(monitor, null);

        Assertions.assertThrows(DBCException.class, this::export);

        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
    }

    @Test
    void isolatedConnectionRollsBackBeforeRestoringAutoCommit() throws DBException {
        final var isolated = useIsolatedConnection();

        export();

        var order = Mockito.inOrder(manager, isolated);
        order.verify(manager).setAutoCommit(monitor, false);
        order.verify(manager).rollback(Mockito.any(), Mockito.isNull());
        order.verify(manager).setAutoCommit(monitor, true);
        order.verify(isolated).close();
        Mockito.verify(manager, Mockito.never()).setSavepoint(Mockito.any(), Mockito.any());
    }

    @Test
    void isolatedConnectionIsClosedEvenIfRollbackFails() throws DBException {
        final var isolated = useIsolatedConnection();
        Mockito.doThrow(new DBCException("Rollback failed")).when(manager).rollback(Mockito.any(), Mockito.isNull());

        Assertions.assertThrows(DBCException.class, this::export);

        Mockito.verify(manager).setAutoCommit(monitor, false);
        Mockito.verify(manager, Mockito.never()).setAutoCommit(monitor, true);
        Mockito.verify(isolated).close();
    }

    @Test
    void fetchedRowsDoNotAccessTheTransactionManager() throws DBException {
        useTransaction();
        settings.setOpenNewConnections(true);
        settings.setFetchedRowsPolicy(new DatabaseProducerSettings.FetchedRowsPolicy(false, false));

        export();

        Mockito.verifyNoInteractions(manager);
    }

    @Test
    void waitsForRollbackOnTheSameContext() throws Exception {
        useManualTransaction();

        assertWaitsForRollback(otherSource(results.getExecutionContext()));

        Mockito.verify(manager, Mockito.times(2)).rollback(Mockito.any(), Mockito.same(point));
        verifyNoFullRollback();
    }

    @Test
    void serializesRowCountSavepointsOnManualConnections() throws Exception {
        var second = otherSource(useTransaction());
        Mockito.when(manager.supportsSavepoints()).thenReturn(true);
        Mockito.when(manager.setSavepoint(Mockito.any(), Mockito.isNull())).thenReturn(point);
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(second.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);

        assertWaitsForRollback(second);

        var order = Mockito.inOrder(manager);
        for (int i = 0; i < 2; i++) {
            order.verify(manager).setSavepoint(Mockito.any(), Mockito.isNull());
            order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
            order.verify(manager).releaseSavepoint(Mockito.any(), Mockito.same(point));
        }
        verifyNoFullRollback();
    }

    @Test
    void autoCommitRowCountsCanRunConcurrentlyWithoutReadTransactions() throws DBException {
        var second = otherSource(useTransaction());
        Mockito.when(manager.isAutoCommit()).thenReturn(true);
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(second.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(results.countData(Mockito.any(), Mockito.any(), Mockito.isNull(), Mockito.anyLong())).thenAnswer(invocation -> {
            Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () -> exportOther(second, new VoidProgressMonitor()));
            return 0L;
        });

        export();

        Mockito.verify(second).countData(Mockito.any(), Mockito.any(), Mockito.isNull(), Mockito.anyLong());
        Mockito.verify(manager, Mockito.never()).setSavepoint(Mockito.any(), Mockito.any());
    }

    private void assertWaitsForRollback(@NotNull QueryResults second) throws Exception {
        var rollingBack = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var next = executor.submit(() -> {
                Assertions.assertTrue(rollingBack.await(2, TimeUnit.SECONDS));
                exportOther(second, new VoidProgressMonitor());
                return null;
            });
            Mockito.doAnswer(invocation -> {
                rollingBack.countDown();
                Mockito.verify(second, Mockito.timeout(1000)).getExecutionContext();
                Assertions.assertThrows(TimeoutException.class, () -> next.get(200, TimeUnit.MILLISECONDS));
                return null;
            }).doNothing().when(manager).rollback(Mockito.any(), Mockito.any());

            try {
                export();
                next.get(1, TimeUnit.SECONDS);
            } finally {
                next.cancel(true);
            }
        }
    }

    @Test
    void cancelsWaitingTransferWithoutTouchingTheSharedTransaction() throws DBException {
        useManualTransaction();
        var second = otherSource(results.getExecutionContext());
        var waiting = Mockito.mock(DBRProgressMonitor.class);
        Mockito.when(waiting.isCanceled()).thenReturn(false, false, true);
        Mockito.when(results.readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
        )).thenAnswer(invocation -> {
            Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                try (var independent = dataSource.openIsolatedContext(monitor, "Other connection", null)) {
                    exportOther(otherSource(independent), new VoidProgressMonitor());
                }
                Assertions.assertThrows(DBInterruptedException.class, () -> exportOther(second, waiting));
            });
            return null;
        });

        export();
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.same(waiting), Mockito.anyBoolean());
    }

    @Test
    void rollsBackToSavepointAndReleasesContextAfterReadFailure() throws DBException {
        useManualTransaction();
        var failure = new DBException("Read failed");
        Mockito.when(results.readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
        )).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, this::export));
        Mockito.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());

        // A retry on the same thread could re-enter a leaked lock.
        var second = otherSource(results.getExecutionContext());
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () -> exportOther(second, new VoidProgressMonitor()));
    }

    private void verifyNoFullRollback() throws DBCException {
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.isNull());
    }

    private void failCount() throws DBException {
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(results.countData(Mockito.any(), Mockito.any(), Mockito.isNull(), Mockito.anyLong()))
            .thenThrow(new DBException("Count failed"));
    }

    @NotNull
    private StreamExecutionContext useIsolatedConnection() throws DBException {
        var isolated = useTransaction();
        var editor = dataSource.getDefaultContext();
        settings.setOpenNewConnections(true);
        Mockito.when(results.getExecutionContext()).thenReturn(editor);
        Mockito.doReturn(isolated).when(dataSource)
            .openIsolatedContext(Mockito.same(monitor), Mockito.anyString(), Mockito.same(editor));
        Mockito.when(manager.isAutoCommit()).thenReturn(true);
        return isolated;
    }

    private void useSharedAutoCommit() throws DBCException {
        useTransaction();
        Mockito.when(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS)).thenReturn(true);
        Mockito.when(manager.isAutoCommit()).thenReturn(true);
    }

    private void verifySharedAutoCommitUntouched() throws DBCException {
        Mockito.verify(manager, Mockito.atLeastOnce()).isSupportsTransactions();
        Mockito.verify(manager, Mockito.atLeastOnce()).isAutoCommit();
        Mockito.verifyNoMoreInteractions(manager);
    }

    private void useManualTransaction() throws DBCException {
        useTransaction();
        Mockito.when(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS)).thenReturn(true);
        Mockito.when(manager.supportsSavepoints()).thenReturn(true);
        Mockito.when(manager.setSavepoint(Mockito.any(), Mockito.isNull())).thenReturn(point);
    }

    @NotNull
    private StreamExecutionContext useTransaction() {
        dataSource = Mockito.spy(dataSource);
        Mockito.when(results.getDataSource()).thenReturn(dataSource);
        var context = Mockito.mock(StreamExecutionContext.class, Mockito.withSettings().extraInterfaces(DBPAdaptable.class));
        Mockito.when(context.isConnected()).thenReturn(true);
        Mockito.when(context.getDataSource()).thenReturn(dataSource);
        Mockito.when(context.openSession(Mockito.any(), Mockito.any(), Mockito.anyString())).thenCallRealMethod();
        Mockito.when(((DBPAdaptable) context).getAdapter(DBCTransactionManager.class)).thenReturn(manager);
        Mockito.when(manager.isSupportsTransactions()).thenReturn(true);
        Mockito.when(results.getExecutionContext()).thenReturn(context);
        return context;
    }

    @NotNull
    private QueryResults otherSource(@NotNull DBCExecutionContext context) {
        var other = Mockito.mock(QueryResults.class);
        Mockito.when(other.getDataSource()).thenReturn(dataSource);
        Mockito.when(other.getExecutionContext()).thenReturn(context);
        return other;
    }

    private void exportOther(@NotNull QueryResults source, @NotNull DBRProgressMonitor progress) throws DBException {
        new DatabaseTransferProducer(source).transferData(progress, new StreamTransferConsumer(), null, settings, null, -1);
    }

    private void export() throws DBException {
        new DatabaseTransferProducer(results).transferData(monitor, consumer, null, settings, null, -1);
    }
}
