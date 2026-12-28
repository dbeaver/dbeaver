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
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.exec.DBCTransactionStateProvider;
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
import org.mockito.Mockito;

import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

class DatabaseTransferProducerTest extends DBeaverUnitTest {

    public interface QueryResults extends DBSDataContainer, DBPAdaptable, DBPContextProvider {
    }

    /** A transaction manager that can also report transactions started through SQL. */
    public interface StatefulManager extends DBCTransactionManager, DBCTransactionStateProvider {
    }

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
    void repeatedExportInsideExplicitBeginPreservesAutoCommitAndUserTransaction() throws DBException {
        var manager = useStatefulManager(DBCTransactionStateProvider.State.OPEN);
        var point = Mockito.mock(DBCTransactionStateProvider.Savepoint.class);
        Mockito.when(manager.createSavepoint()).thenReturn(point);

        export();
        export();

        var order = Mockito.inOrder(manager, point, results);
        for (int i = 0; i < 2; i++) {
            order.verify(manager).createSavepoint();
            order.verify(results).readData(Mockito.any(), Mockito.any(), Mockito.same(consumer), Mockito.isNull(),
                Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
            order.verify(point).rollback();
            order.verify(point).close();
        }
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
    }

    @Test
    void manualTransactionWithoutSavepointsIsNeverRolledBack() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        final var context = useTransaction(manager);
        Mockito.when(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS)).thenReturn(true);

        export();

        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
        Mockito.verify(context, Mockito.never()).close();
    }

    @Test
    void failedCountWithoutSavepointStopsBeforeReadingAndPreservesChanges() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        useTransaction(manager);
        failCount();

        Assertions.assertThrows(DBException.class, this::export);

        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(results, Mockito.never()).readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
    }

    @Test
    void failedCountRollsBackToSavepointAndContinuesReading() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        useTransaction(manager);
        DBCSavepoint point = Mockito.mock(DBCSavepoint.class);
        Mockito.when(manager.supportsSavepoints()).thenReturn(true);
        Mockito.when(manager.setSavepoint(Mockito.same(monitor), Mockito.anyString())).thenReturn(point);
        failCount();

        export();

        var order = Mockito.inOrder(manager, results);
        order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        order.verify(results).readData(Mockito.any(), Mockito.any(), Mockito.same(consumer), Mockito.isNull(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt());
        order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
        order.verify(manager).releaseSavepoint(monitor, point);
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.isNull());
    }

    @Test
    void onlyUnsupportedSavepointReleaseIsIgnored() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        useTransaction(manager);
        var point = Mockito.mock(DBCSavepoint.class);
        Mockito.when(manager.supportsSavepoints()).thenReturn(true);
        Mockito.when(manager.setSavepoint(Mockito.same(monitor), Mockito.anyString())).thenReturn(point);
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.doThrow(new DBCException("Unsupported release", new SQLFeatureNotSupportedException()))
            .doThrow(new DBCFeatureNotSupportedException())
            .doThrow(new DBCException("Release failed"))
            .when(manager).releaseSavepoint(monitor, point);

        Assertions.assertDoesNotThrow(this::export);
        Assertions.assertDoesNotThrow(this::export);
        var error = Assertions.assertThrows(DBCException.class, this::export);

        Assertions.assertEquals("Release failed", error.getMessage());
        Mockito.verify(manager, Mockito.times(3)).rollback(Mockito.any(), Mockito.same(point));
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.isNull());
    }

    @Test
    void cancellationDuringReadOnlyRollsBackToSavepoint() throws DBException {
        var manager = useStatefulManager(DBCTransactionStateProvider.State.OPEN);
        Mockito.when(manager.isAutoCommit()).thenReturn(false);
        var point = Mockito.mock(DBCTransactionStateProvider.Savepoint.class);
        Mockito.when(manager.createSavepoint()).thenReturn(point);
        Mockito.when(results.readData(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()))
            .thenThrow(new DBInterruptedException("Canceled"));

        Assertions.assertThrows(DBInterruptedException.class, this::export);

        Mockito.verify(point).rollback();
        Mockito.verify(point).close();
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
    }

    @Test
    void onlyIdleConnectionStartsAndCleansUpLobTransaction() throws DBException {
        var manager = useStatefulManager(DBCTransactionStateProvider.State.IDLE);

        Assertions.assertDoesNotThrow(this::export);

        Mockito.verify(manager, Mockito.never()).createSavepoint();
        var order = Mockito.inOrder(manager);
        order.verify(manager).setAutoCommit(monitor, false);
        order.verify(manager).rollback(Mockito.any(), Mockito.isNull());
        order.verify(manager).setAutoCommit(monitor, true);
    }

    @Test
    void unknownStateDoesNotAllowChangingAutoCommit() throws DBException {
        var manager = useStatefulManager(DBCTransactionStateProvider.State.UNKNOWN);

        export();

        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
    }

    @Test
    void abortedTransactionIsLeftForTheUserToRecover() throws DBException {
        var manager = useStatefulManager(DBCTransactionStateProvider.State.FAILED);

        Assertions.assertThrows(DBCException.class, this::export);

        Mockito.verify(manager, Mockito.never()).createSavepoint();
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
    }

    @Test
    void failedSavepointCreationNeverFallsBackToFullRollback() throws DBException {
        var manager = useStatefulManager(DBCTransactionStateProvider.State.OPEN);
        Mockito.when(manager.createSavepoint()).thenThrow(new DBCException("Cannot create savepoint"));

        Assertions.assertThrows(DBCException.class, this::export);

        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.any());
        Mockito.verify(manager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
    }

    @Test
    void isolatedConnectionIsClosedEvenIfRollbackFails() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        var isolated = useTransaction(manager);
        var editor = dataSource.getDefaultContext();
        settings.setOpenNewConnections(true);
        Mockito.when(results.getExecutionContext()).thenReturn(editor);
        Mockito.doReturn(isolated).when(dataSource)
            .openIsolatedContext(Mockito.same(monitor), Mockito.anyString(), Mockito.same(editor));
        Mockito.when(manager.isAutoCommit()).thenReturn(true);
        Mockito.doThrow(new DBCException("Rollback failed")).when(manager).rollback(Mockito.any(), Mockito.isNull());

        Assertions.assertThrows(DBCException.class, this::export);

        Mockito.verify(manager).setAutoCommit(monitor, false);
        Mockito.verify(manager, Mockito.never()).setAutoCommit(monitor, true);
        Mockito.verify(isolated).close();
    }

    @Test
    void fetchedRowsDoNotAccessTheTransactionManager() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        useTransaction(manager);
        settings.setOpenNewConnections(true);
        settings.setFetchedRowsPolicy(new DatabaseProducerSettings.FetchedRowsPolicy(false, false));

        export();

        Mockito.verifyNoInteractions(manager);
    }

    @Test
    void waitsForRollbackOnTheSameContext() throws Exception {
        var transactions = useStatefulManager(DBCTransactionStateProvider.State.IDLE);

        assertWaitsForRollback(transactions, otherSource(results.getExecutionContext()));

        Mockito.verify(transactions, Mockito.times(2)).rollback(Mockito.any(), Mockito.isNull());
    }

    @Test
    void serializesRowCountSavepointsOnManualConnections() throws Exception {
        var manager = Mockito.mock(DBCTransactionManager.class);
        var second = otherSource(useTransaction(manager));
        var point = Mockito.mock(DBCSavepoint.class);
        Mockito.when(manager.supportsSavepoints()).thenReturn(true);
        Mockito.when(manager.setSavepoint(Mockito.any(), Mockito.anyString())).thenReturn(point);
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(second.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);

        assertWaitsForRollback(manager, second);

        var order = Mockito.inOrder(manager);
        for (int i = 0; i < 2; i++) {
            order.verify(manager).setSavepoint(Mockito.any(), Mockito.anyString());
            order.verify(manager).rollback(Mockito.any(), Mockito.same(point));
            order.verify(manager).releaseSavepoint(Mockito.any(), Mockito.same(point));
        }
        Mockito.verify(manager, Mockito.never()).rollback(Mockito.any(), Mockito.isNull());
    }

    @Test
    void autoCommitRowCountsCanRunConcurrentlyWithoutReadTransactions() throws DBException {
        var manager = Mockito.mock(DBCTransactionManager.class);
        var second = otherSource(useTransaction(manager));
        Mockito.when(manager.isAutoCommit()).thenReturn(true);
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(second.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(results.countData(Mockito.any(), Mockito.any(), Mockito.isNull(), Mockito.anyLong())).thenAnswer(invocation -> {
            Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () -> exportOther(second, new VoidProgressMonitor()));
            return 0L;
        });

        export();

        Mockito.verify(second).countData(Mockito.any(), Mockito.any(), Mockito.isNull(), Mockito.anyLong());
        Mockito.verify(manager, Mockito.never()).setSavepoint(Mockito.any(), Mockito.anyString());
    }

    private void assertWaitsForRollback(@NotNull DBCTransactionManager transactions, @NotNull QueryResults second) throws Exception {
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
            }).doNothing().when(transactions).rollback(Mockito.any(), Mockito.any());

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
        final var transactions = useStatefulManager(DBCTransactionStateProvider.State.IDLE);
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
        Mockito.verify(transactions, Mockito.never()).setAutoCommit(Mockito.same(waiting), Mockito.anyBoolean());
    }

    @Test
    void restoresAutoCommitAndReleasesContextAfterReadFailure() throws DBException {
        var transactions = useStatefulManager(DBCTransactionStateProvider.State.IDLE);
        var failure = new DBException("Read failed");
        Mockito.when(results.readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
        )).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, this::export));
        Mockito.verify(transactions).setAutoCommit(monitor, true);

        // A retry on the same thread could re-enter a leaked lock.
        var second = otherSource(results.getExecutionContext());
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () -> exportOther(second, new VoidProgressMonitor()));
    }

    private void failCount() throws DBException {
        Mockito.when(results.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)).thenReturn(true);
        Mockito.when(results.countData(Mockito.any(), Mockito.any(), Mockito.isNull(), Mockito.anyLong()))
            .thenThrow(new DBException("Count failed"));
    }

    @NotNull
    private StatefulManager useStatefulManager(@NotNull DBCTransactionStateProvider.State state) throws DBException {
        var manager = Mockito.mock(StatefulManager.class);
        useTransaction(manager);
        Mockito.when(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS)).thenReturn(true);
        Mockito.when(manager.isAutoCommit()).thenReturn(true);
        Mockito.when(manager.getTransactionState()).thenReturn(state);
        return manager;
    }

    @NotNull
    private StreamExecutionContext useTransaction(@NotNull DBCTransactionManager manager) {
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
