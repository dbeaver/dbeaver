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

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPAdaptable;
import org.jkiss.dbeaver.model.DBPContextProvider;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.stream.model.StreamDataSource;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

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

    private void export() throws DBException {
        new DatabaseTransferProducer(results).transferData(monitor, consumer, null, settings, null, -1);
    }
}
