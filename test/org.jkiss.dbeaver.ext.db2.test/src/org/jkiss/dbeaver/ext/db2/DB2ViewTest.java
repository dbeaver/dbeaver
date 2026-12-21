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
package org.jkiss.dbeaver.ext.db2;

import org.jkiss.dbeaver.ext.db2.model.DB2DataSource;
import org.jkiss.dbeaver.ext.db2.model.DB2Schema;
import org.jkiss.dbeaver.ext.db2.model.DB2View;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.struct.DBSDataManipulator;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.sql.ResultSet;
import java.sql.SQLException;

public class DB2ViewTest extends DBeaverUnitTest {
    @Test
    public void lookupUsesInsertEventAvailableOnServer() throws SQLException {
        DB2DataSource source = Mockito.mock(DB2DataSource.class);
        DB2Schema schema = new DB2Schema(source, "S");
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(Mockito.mock(JDBCPreparedStatement.class));
        schema.getViewCache().prepareLookupStatement(session, schema, null, null);
        Mockito.when(source.isAtLeastV10_1()).thenReturn(true);
        schema.getViewCache().prepareLookupStatement(session, schema, null, "V");
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        Mockito.verify(session, Mockito.times(2)).prepareStatement(query.capture());
        Assertions.assertTrue(query.getAllValues().getFirst().contains("TR.TRIGEVENT = 'I'"));
        Assertions.assertTrue(query.getAllValues().getLast().contains("TR.EVENTINSERT = 'Y'"));
    }

    @Test
    public void insteadOfInsertOverridesReadOnlyView() throws SQLException {
        DB2Schema schema = new DB2Schema(Mockito.mock(DB2DataSource.class), "S");
        ResultSet row = Mockito.mock(ResultSet.class);
        Mockito.when(row.getString("READONLY")).thenReturn("Y");
        Mockito.when(row.getString("IS_INSERTABLE")).thenReturn("N", "Y");
        Assertions.assertFalse(new DB2View(monitor, schema, row).isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        Assertions.assertTrue(new DB2View(monitor, schema, row).isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
    }
}
