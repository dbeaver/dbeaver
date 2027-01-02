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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.dbeaver.ext.generic.model.GenericExecutionContext;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObjectType;
import org.jkiss.dbeaver.model.struct.DBSStructureAssistant;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class DremioQueryTest extends DBeaverUnitTest {
    private final DremioDataSource dataSource = mock(DremioDataSource.class);
    private final JDBCSession session = mock(JDBCSession.class);
    private final JDBCResultSet rows = mock(JDBCResultSet.class);

    @Test
    public void keepsOnlyTheDiagnosticAndPositionFromFlightErrors() {
        String sql = "select 'a\": b' as \"label\",\n p.missing from \"sales\" p";
        String diagnostic = "Column 'missing' not found in table 'p'\nstartLine 2\nstartColumn 2\nendLine 2\nendColumn 10";
        String details = diagnostic + "\nSQL Query " + sql;
        var error = new SQLException("Error while executing SQL \"" + sql + "\": " + details, "42000", 42);
        var cleaned = DremioJdbcFactory.cleanError(error, sql);
        assertEquals(diagnostic, cleaned.getMessage());
        assertEquals("42000", cleaned.getSQLState());
        assertEquals(42, cleaned.getErrorCode());
        assertSame(error, cleaned.getCause());
        var prepare = new SQLException("while preparing SQL: " + sql, new Exception(details));
        assertEquals(diagnostic, DremioJdbcFactory.cleanError(prepare, sql).getMessage());
        var other = new SQLException("Unexpected SQL Query text\nSQL Query select 1");
        assertSame(other, DremioJdbcFactory.cleanError(other, sql));
    }

    @Test
    public void readsZoneLessTimestampWithoutApplyingClientOffset() throws Exception {
        var settings = mock(DBDFormatSettings.class);
        var column = mock(DBSTypedObject.class);
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP);
        var midnight = Timestamp.valueOf("2026-07-01 00:00:00");
        when(rows.getObject(2)).thenReturn(Timestamp.valueOf("2026-06-30 22:00:00"));
        when(rows.getTimestamp(eq(2), argThat(cal -> cal.getTimeZone().getRawOffset() == 0))).thenReturn(midnight, null);
        var provider = new DremioMetaModel();
        var handler = provider.getValueHandler(dataSource, settings, column);
        assertNotNull(handler);
        assertEquals(midnight, handler.fetchValueObject(session, rows, column, 1));
        assertNull(handler.fetchValueObject(session, rows, column, 1));
        when(column.getTypeID()).thenReturn(Types.DATE);
        assertNull(provider.getValueHandler(dataSource, settings, column));
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP_WITH_TIMEZONE);
        assertNull(provider.getValueHandler(dataSource, settings, column));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void completionUsesFullPathForSearchAndInsertion() throws Exception {
        String path = "\"prod-catalog\".analytics.curated.v0";
        when(dataSource.getSQLDialect()).thenReturn(new DremioSQLDialect());
        when(dataSource.getMetaModel()).thenReturn(new DremioMetaModel());
        when(dataSource.getAdapter(DBSStructureAssistant.class)).thenCallRealMethod();
        var index = new HashMap<String, DremioSchema>();
        DremioSchemaTreeBuilder.buildTree(dataSource, null, List.of(path), index);
        var schema = index.get(path);
        when(dataSource.getSchema(path)).thenReturn(schema);
        var monitor = new VoidProgressMonitor();
        var context = mock(GenericExecutionContext.class);
        var metadata = mock(JDBCDatabaseMetaData.class);
        when(context.openSession(eq(monitor), any(), anyString())).thenReturn(session);
        when(session.getProgressMonitor()).thenReturn(monitor);
        when(session.getMetaData()).thenReturn(metadata);
        when(metadata.getTables(null, null, "order%", null)).thenReturn(rows);
        when(metadata.getTables(null, path, "order%", null)).thenReturn(rows);
        when(rows.next()).thenReturn(true, false, true, false);
        when(rows.getString(JDBCConstants.TABLE_SCHEM)).thenReturn(path);
        when(rows.getString(JDBCConstants.TABLE_NAME)).thenReturn("order-items");
        DBSStructureAssistant<GenericExecutionContext> assistant = dataSource.getAdapter(DBSStructureAssistant.class);
        var params = new DBSStructureAssistant.ObjectsSearchParams(new DBSObjectType[]{RelationalObjectType.TYPE_TABLE}, "order%");
        params.setGlobalSearch(true);
        var result = assistant.findObjectsByMask(monitor, context, params).getFirst();
        assertEquals(path + ".\"order-items\"", result.getFullyQualifiedName(DBPEvaluationContext.DML));
        params.setParentObject(schema);
        var scoped = assistant.findObjectsByMask(monitor, context, params).getFirst();
        assertSame(schema, scoped.getContainer());
        verify(metadata).getTables(null, path, "order%", null);
    }
}
