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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DatabaseTransferProducerTest extends DBeaverUnitTest {

    public interface QueryResults extends DBSDataContainer, DBPAdaptable, DBPContextProvider {
    }

    private final QueryResults results = mock(QueryResults.class);
    private final SQLQueryContainer query = mock(SQLQueryContainer.class);
    private final StreamTransferConsumer consumer = new StreamTransferConsumer();
    private final DatabaseProducerSettings settings = new DatabaseProducerSettings();
    private StreamDataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new StreamDataSource("source");
        when(results.getAdapter(SQLQueryContainer.class)).thenReturn(query);
        when(results.getDataSource()).thenReturn(dataSource);
        settings.setOpenNewConnections(false);
    }

    @AfterEach
    void tearDown() {
        dataSource.shutdown(monitor);
    }

    @Test
    void exportsWithEditorContextOnFirstAttemptAfterReconnect() throws DBException {
        DBPDataSourceContainer container = mock(DBPDataSourceContainer.class);
        when(container.connect(monitor, true, true)).thenReturn(true);
        when(query.getDataSourceContainer()).thenReturn(container);
        when(results.getDataSource()).thenReturn(null, dataSource);

        try (var editorContext = dataSource.openIsolatedContext(monitor, "SQL editor", null)) {
            when(query.awaitExecutionContext(monitor)).thenReturn(editorContext);

            export();

            verify(container).connect(monitor, true, true);
            verify(results).readData(
                any(), argThat(session -> session.getExecutionContext() == editorContext), same(consumer), isNull(),
                anyLong(), anyLong(), anyLong(), anyInt()
            );
        }
    }

    @Test
    void skipsWaitingWhenContextIsReady() throws DBException {
        when(results.getExecutionContext()).thenReturn(dataSource.getDefaultContext());

        export();

        verifyNoInteractions(query);
    }

    @Test
    void stopsBeforeReadingIfCanceledWhileWaitingForContext() throws DBException {
        when(query.awaitExecutionContext(monitor)).thenAnswer(invocation -> {
            when(monitor.isCanceled()).thenReturn(true);
            return dataSource.getDefaultContext();
        });

        assertThrows(DBInterruptedException.class, this::export);
        verify(results, never()).readData(any(), any(), any(), any(), anyLong(), anyLong(), anyLong(), anyInt());
    }

    private void export() throws DBException {
        new DatabaseTransferProducer(results).transferData(monitor, consumer, null, settings, null, -1);
    }
}
