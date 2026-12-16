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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class ClickhouseSessionTest extends DBeaverUnitTest {
    @Test
    public void recognizesExplicitUrlSessions() {
        String url = "jdbc:clickhouse://localhost/db?";
        assertTrue(ClickhouseDataSource.hasSessionId(url + "clickhouse_setting_session_id=shared"));
        assertTrue(ClickhouseDataSource.hasSessionId(url + "ssl=true&clickhouse_setting_session_id=shared"));
        assertFalse(ClickhouseDataSource.hasSessionId(url + "other_clickhouse_setting_session_id=shared"));
        assertFalse(ClickhouseDataSource.hasSessionId(null));
    }

    @Test
    public void recognizesLegacyDriverSelections() {
        String proxy = "com.clickhouse.jdbc.ClickHouseDriver";
        assertTrue(ClickhouseDataSource.usesLegacyDriver(proxy, "jdbc:clickhouse://localhost/db?clickhouse.jdbc.v1=true"));
        assertTrue(ClickhouseDataSource.usesLegacyDriver(proxy, "jdbc:clickhouse://localhost/db?clickhouse.jdbc.v2=false"));
        assertTrue(ClickhouseDataSource.usesLegacyDriver("com.clickhouse.jdbc.DriverV1", null));
        assertEquals(Boolean.getBoolean("clickhouse.jdbc.v1"), ClickhouseDataSource.usesLegacyDriver(proxy, "jdbc:clickhouse://localhost/db"));
    }

    public interface DriverStatement extends PreparedStatement {
        @NotNull
        Settings getLocalSettings();
    }

    public static class Settings {
        private String id;

        public void setSessionId(@NotNull String id) {
            this.id = id;
        }
    }

    @NotNull
    private static DriverStatement statement() {
        DriverStatement statement = mock(DriverStatement.class);
        when(statement.getLocalSettings()).thenReturn(new Settings());
        return statement;
    }

    @Test
    public void isolatesScriptsAndConcurrentReadsOnOneConnection() throws SQLException, NoSuchMethodException {
        var source = mock(ClickhouseDataSource.class, CALLS_REAL_METHODS);
        source.configureScriptSettings(DriverStatement.class);
        var context = mock(JDBCExecutionContext.class);
        var connection = mock(Connection.class);
        when(context.getDataSource()).thenReturn(source);
        when(context.getConnection(monitor, true)).thenReturn(connection);
        var create = statement();
        var select = statement();
        var read = statement();
        var other = statement();
        when(connection.createStatement()).thenReturn(create, read, other);
        when(connection.prepareStatement(anyString())).thenReturn(select);
        try (var script = source.createConnection(monitor, context, DBCExecutionPurpose.USER_SCRIPT, "");
             var query = source.createConnection(monitor, context, DBCExecutionPurpose.USER, "");
             var second = source.createConnection(monitor, context, DBCExecutionPurpose.USER_SCRIPT, "");
             var firstStatement = script.createStatement();
             var concurrentRead = query.createStatement();
             var otherStatement = second.createStatement();
             var nextStatement = script.prepareStatement("SELECT * FROM xpto")) {
            assertNotNull(create.getLocalSettings().id);
            assertEquals(create.getLocalSettings().id, select.getLocalSettings().id);
            assertNull(read.getLocalSettings().id);
            assertNotNull(other.getLocalSettings().id);
            assertNotEquals(create.getLocalSettings().id, other.getLocalSettings().id);
        }
    }
}
