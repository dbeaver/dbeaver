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
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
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
import org.mockito.Mockito;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

class DatabaseTransferProducerTest extends DBeaverUnitTest {

    public interface QueryResults extends DBSDataContainer, DBPAdaptable, DBPContextProvider {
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
    void waitsForRollbackOnTheSameContext() throws Exception {
        var context = transactionalContext();
        var transactions = (DBCTransactionManager) context;
        var rollingBack = new CountDownLatch(1);
        var finishRollback = new CountDownLatch(1);
        Mockito.doAnswer(invocation -> {
            rollingBack.countDown();
            Assertions.assertTrue(finishRollback.await(2, TimeUnit.SECONDS));
            return null;
        }).doNothing().when(transactions).rollback(Mockito.any(), Mockito.isNull());

        var second = otherSource(context);
        var requestedContext = new CountDownLatch(1);
        Mockito.when(second.getExecutionContext()).thenAnswer(invocation -> {
            requestedContext.countDown();
            return context;
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                export();
                return null;
            });
            Assertions.assertTrue(rollingBack.await(2, TimeUnit.SECONDS));
            var next = executor.submit(() -> {
                export(second, new VoidProgressMonitor());
                return null;
            });
            try {
                Assertions.assertTrue(requestedContext.await(1, TimeUnit.SECONDS));
                Assertions.assertThrows(TimeoutException.class, () -> next.get(200, TimeUnit.MILLISECONDS));
                finishRollback.countDown();
                next.get(1, TimeUnit.SECONDS);
            } finally {
                finishRollback.countDown();
                next.cancel(true);
            }
            first.get(1, TimeUnit.SECONDS);
        }
        Mockito.verify(transactions, Mockito.times(2)).rollback(Mockito.any(), Mockito.isNull());
    }

    @Test
    void cancelsWaitingTransferWithoutTouchingTheSharedTransaction() throws Exception {
        var context = transactionalContext();
        var second = otherSource(context);
        var waiting = Mockito.mock(DBRProgressMonitor.class);
        var reading = new CountDownLatch(1);
        var finishRead = new CountDownLatch(1);
        Mockito.when(results.readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
        )).thenAnswer(invocation -> {
            reading.countDown();
            Assertions.assertTrue(finishRead.await(2, TimeUnit.SECONDS));
            return null;
        });
        try (var executor = Executors.newSingleThreadExecutor();
             var independent = dataSource.openIsolatedContext(monitor, "Other connection", null)) {
            var first = executor.submit(() -> {
                export();
                return null;
            });
            try {
                Assertions.assertTrue(reading.await(1, TimeUnit.SECONDS));
                export(otherSource(independent), new VoidProgressMonitor());
                Mockito.when(waiting.isCanceled()).thenReturn(false, true);
                Assertions.assertThrows(DBInterruptedException.class, () -> export(second, waiting));
                Mockito.verify((DBCTransactionManager) context, Mockito.never())
                    .setAutoCommit(Mockito.same(waiting), Mockito.anyBoolean());
            } finally {
                finishRead.countDown();
            }
            first.get(1, TimeUnit.SECONDS);
        }
    }

    @Test
    void restoresAutoCommitAndReleasesContextAfterReadFailure() throws DBException {
        var context = transactionalContext();
        var transactions = (DBCTransactionManager) context;
        var failure = new DBException("Read failed");
        Mockito.when(results.readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.anyLong(), Mockito.anyLong(), Mockito.anyLong(), Mockito.anyInt()
        )).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, this::export));
        Mockito.verify(transactions).setAutoCommit(monitor, true);

        // A retry on the same thread could re-enter a leaked lock.
        var second = otherSource(context);
        Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () -> export(second, new VoidProgressMonitor()));
    }

    @NotNull
    private StreamExecutionContext transactionalContext() throws DBException {
        var source = Mockito.spy(dataSource);
        Mockito.when(source.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS)).thenReturn(true);
        Mockito.when(results.getDataSource()).thenReturn(source);
        var context = Mockito.mock(StreamExecutionContext.class, Mockito.withSettings()
            .spiedInstance(dataSource.getDefaultContext())
            .defaultAnswer(Mockito.CALLS_REAL_METHODS)
            .extraInterfaces(DBCTransactionManager.class));
        var transactions = (DBCTransactionManager) context;
        var autoCommit = new AtomicBoolean(true);
        Mockito.when(transactions.isSupportsTransactions()).thenReturn(true);
        Mockito.when(transactions.isAutoCommit()).thenAnswer(invocation -> autoCommit.get());
        Mockito.doAnswer(invocation -> {
            autoCommit.set(invocation.getArgument(1));
            return null;
        }).when(transactions).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
        Mockito.when(results.getExecutionContext()).thenReturn(context);
        return context;
    }

    @NotNull
    private QueryResults otherSource(@NotNull DBCExecutionContext context) {
        var other = Mockito.mock(QueryResults.class);
        var source = results.getDataSource();
        Mockito.when(other.getDataSource()).thenReturn(source);
        Mockito.when(other.getExecutionContext()).thenReturn(context);
        return other;
    }

    private void export(@NotNull QueryResults source, @NotNull DBRProgressMonitor progress) throws DBException {
        new DatabaseTransferProducer(source).transferData(progress, new StreamTransferConsumer(), null, settings, null, -1);
    }

    private void export() throws DBException {
        new DatabaseTransferProducer(results).transferData(monitor, consumer, null, settings, null, -1);
    }
}
