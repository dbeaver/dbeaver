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
package org.jkiss.dbeaver.model.impl.data;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionSource;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ExecuteInsertBatchImplTest {

    private static final String[] COLUMNS = {"id", "name", "note"};
    // A row with this value cannot reuse a statement, like ClickHouse rows with arrays
    private static final Object INLINE_VALUE = new Object();

    private final DBCSession session = Mockito.mock(DBCSession.class);
    private final DBSTable table = Mockito.mock(DBSTable.class);
    private final DBPDataSourceInfo dataSourceInfo = Mockito.mock(DBPDataSourceInfo.class);
    private final SQLDialect dialect = Mockito.mock(SQLDialect.class);
    private final DBDAttributeBinding[] attributes = new DBDAttributeBinding[COLUMNS.length];
    private final Map<DBCStatement, Map<Integer, Object>> parameters = new HashMap<>();
    private final List<List<Object>> insertedRows = new ArrayList<>();

    @BeforeEach
    public void setUp() throws Exception {
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class);
        Mockito.when(dataSource.getInfo()).thenReturn(dataSourceInfo);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        Mockito.when(session.getDataSource()).thenReturn(dataSource);
        Mockito.when(session.getProgressMonitor()).thenReturn(Mockito.mock(DBRProgressMonitor.class));
        Mockito.when(session.prepareStatement(
            Mockito.any(), Mockito.anyString(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean()
        )).thenAnswer(invocation -> createStatement(invocation.getArgument(1)));
        Mockito.when(table.getFullyQualifiedName(Mockito.any())).thenReturn("test");

        DBDValueHandler valueHandler = Mockito.mock(DBDValueHandler.class);
        Mockito.doAnswer(invocation -> {
            DBCStatement statement = invocation.getArgument(1);
            parameters.get(statement).put(invocation.getArgument(3), invocation.getArgument(4));
            return null;
        }).when(valueHandler).bindValueObject(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt(), Mockito.any());
        for (int i = 0; i < COLUMNS.length; i++) {
            attributes[i] = Mockito.mock(DBDAttributeBinding.class);
            Mockito.when(attributes[i].getFullyQualifiedName(Mockito.any())).thenReturn(COLUMNS[i]);
            Mockito.when(attributes[i].getValueHandler()).thenReturn(valueHandler);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    public void keepsValuesInTheirColumnsWhenNullsDiffer(boolean supportsBatches) throws Exception {
        assertInserted(
            supportsBatches,
            new Object[]{1, "a", "x"},
            new Object[]{2, null, "y"},
            new Object[]{3, "c", null},
            new Object[]{4, null, null},
            new Object[]{5, "e", "z"}
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    public void keepsValuesAfterRowWithoutValues(boolean supportsBatches) throws Exception {
        Mockito.when(dialect.supportsInsertAllDefaultValuesStatement()).thenReturn(true);
        assertInserted(
            supportsBatches,
            new Object[]{null, null, null},
            new Object[]{1, "a", "x"},
            new Object[]{2, "b", "y"}
        );
    }

    @Test
    public void keepsValuesInTheirColumnsWhenSomeRowCannotReuseStatement() throws Exception {
        assertInserted(
            true,
            new Object[]{1, "a", "x"},
            new Object[]{2, null, "y"},
            new Object[]{3, null, INLINE_VALUE}
        );
    }

    private void assertInserted(boolean supportsBatches, @NotNull Object[]... rows) throws Exception {
        Mockito.when(dataSourceInfo.supportsBatchUpdates()).thenReturn(supportsBatches);
        try (var batch = new ExecuteInsertBatchImpl(
            attributes, null, true, session, Mockito.mock(DBCExecutionSource.class), table, false
        ) {
            @Override
            protected boolean isStatementReusable(@NotNull Object[] attributeValues) {
                return !Arrays.asList(attributeValues).contains(INLINE_VALUE);
            }
        }) {
            for (Object[] row : rows) {
                batch.add(row);
            }
            batch.execute(session, Map.of());
        }
        Assertions.assertEquals(Arrays.stream(rows).map(Arrays::asList).toList(), insertedRows);
    }

    /**
     * Creates a statement that keeps its parameters between executions, like JDBC drivers do.
     */
    @NotNull
    private DBCStatement createStatement(@NotNull String query) throws DBCException {
        DBCStatement statement = Mockito.mock(DBCStatement.class);
        Map<Integer, Object> values = new HashMap<>();
        parameters.put(statement, values);
        Mockito.when(statement.getSession()).thenReturn(session);
        Mockito.when(statement.getQueryString()).thenReturn(query);
        Mockito.when(statement.executeStatement()).thenAnswer(invocation -> {
            insertedRows.add(readRow(query, values));
            return false;
        });
        List<List<Object>> batch = new ArrayList<>();
        Mockito.doAnswer(invocation -> batch.add(readRow(query, values))).when(statement).addToBatch();
        Mockito.when(statement.executeStatementBatch()).thenAnswer(invocation -> {
            insertedRows.addAll(batch);
            return new long[batch.size()];
        });
        return statement;
    }

    /**
     * Reads the row that the database would get: parameters go to the columns listed in the query, other columns are NULL.
     */
    @NotNull
    private static List<Object> readRow(@NotNull String query, @NotNull Map<Integer, Object> values) {
        Object[] row = new Object[COLUMNS.length];
        int columnsStart = query.indexOf('(');
        if (columnsStart >= 0) {
            String[] columns = query.substring(columnsStart + 1, query.indexOf(')')).split(",");
            for (int i = 0; i < columns.length; i++) {
                row[Arrays.asList(COLUMNS).indexOf(columns[i])] = values.get(i);
            }
        }
        return Arrays.asList(row);
    }
}
