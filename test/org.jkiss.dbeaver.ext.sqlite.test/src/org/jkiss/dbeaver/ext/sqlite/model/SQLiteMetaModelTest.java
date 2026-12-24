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
package org.jkiss.dbeaver.ext.sqlite.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.sql.JDBCType;
import java.sql.SQLException;

public class SQLiteMetaModelTest extends DBeaverUnitTest {

    @ParameterizedTest
    @CsvSource({
        "NVARCHAR,      VARCHAR, 120,        NVARCHAR, 120",
        "NVARCHAR(120), VARCHAR, 2000000000, NVARCHAR, 120",
        "VARCHAR,       VARCHAR, 255,        VARCHAR,  255",
        "VARCHAR,       VARCHAR, 1,          VARCHAR,  1",
        "NVARCHAR,      VARCHAR, 2000000000, NVARCHAR, -1",
        "VARCHAR,       VARCHAR, 0,          VARCHAR,  -1",
        "TEXT,          VARCHAR, 2000000000, TEXT,     -1",
        "INTEGER,       BIGINT,  10,         INTEGER,  -1"
    })
    public void readsDeclaredColumnLength(
        @NotNull String typeName,
        @NotNull JDBCType jdbcType,
        long columnSize,
        @NotNull String expectedTypeName,
        long expectedLength
    ) {
        GenericTableColumn column = new SQLiteMetaModel().createTableColumnImpl(
            monitor, null, Mockito.mock(GenericTableBase.class), "Name", typeName,
            jdbcType.getVendorTypeNumber(), 0, 1, columnSize, 2_000_000_000,
            null, null, 10, false, null, null, false, false
        );

        Assertions.assertEquals(expectedTypeName, column.getTypeName());
        Assertions.assertEquals(expectedLength, column.getMaxLength());
        Assertions.assertEquals(expectedLength, column.getCharLength());
    }

    @Test
    public void onlyInsertEventsMakeViewsWritable() {
        String update = "CREATE TRIGGER [INSERT] /* INSERT */ INSTEAD OF UPDATE ON v BEGIN INSERT INTO t VALUES (1); END";
        String delete = "CREATE TRIGGER d INSTEAD OF DELETE ON v BEGIN SELECT 'INSTEAD OF INSERT'; END";
        String insert = "CREATE TRIGGER i instead /* event */ of\ninsert on v BEGIN SELECT 1; END";
        SQLiteSQLDialect dialect = new SQLiteSQLDialect();
        Assertions.assertFalse(SQLiteView.hasInsertTrigger(dialect, "main", ""));
        Assertions.assertFalse(SQLiteView.hasInsertTrigger(dialect, "main", update + "\0" + delete));
        Assertions.assertTrue(SQLiteView.hasInsertTrigger(dialect, "main", update + "\0" + insert));
        String qualified = insert.replace("on v", "on [main].v");
        Assertions.assertFalse(SQLiteView.hasInsertTrigger(dialect, "temp", qualified));
        Assertions.assertTrue(SQLiteView.hasInsertTrigger(dialect, "main", qualified));
    }

    @Test
    public void tableListQueryUsesMainSchemaPragmaToAvoidTempTableShadowing() throws SQLException {
        SQLiteDataSource dataSource = Mockito.mock(SQLiteDataSource.class);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        GenericStructContainer owner = Mockito.mock(GenericStructContainer.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);

        Mockito.when(session.getDataSource()).thenReturn(dataSource);
        Mockito.when(dataSource.supportsStrictTyping()).thenReturn(true);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);

        new SQLiteMetaModel().prepareTableLoadStatement(session, owner, null, null);

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        Mockito.verify(session).prepareStatement(query.capture());
        Assertions.assertTrue(query.getValue().contains("LEFT OUTER JOIN main.pragma_table_list AS INFOS"));
    }
}
