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
import org.jkiss.dbeaver.ext.generic.model.GenericTableConstraintColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericUniqueKey;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaObject;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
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
    public void resolvesTableLevelAutoincrementPrimaryKeyColumn() throws Exception {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        Mockito.when(session.getProgressMonitor()).thenReturn(Mockito.mock(DBRProgressMonitor.class));
        GenericTableBase table = Mockito.mock(GenericTableBase.class);
        GenericUniqueKey key = Mockito.mock(GenericUniqueKey.class);
        GenericTableColumn column = Mockito.mock(GenericTableColumn.class);
        GenericMetaObject pkObject = Mockito.mock(GenericMetaObject.class);
        JDBCResultSet dbResult = Mockito.mock(JDBCResultSet.class);
        Mockito.when(dbResult.getString(JDBCConstants.COLUMN_NAME)).thenReturn("testnummer AUTOINCREMENT");
        Mockito.when(dbResult.getInt(JDBCConstants.KEY_SEQ)).thenReturn(1);
        Mockito.when(table.getAttribute(Mockito.any(), Mockito.anyString())).thenAnswer(invocation ->
            "testnummer".equals(invocation.getArgument(1)) ? column : null);

        GenericTableConstraintColumn[] columns =
            new SQLiteMetaModel().createConstraintColumnsImpl(session, table, key, pkObject, dbResult);

        Assertions.assertNotNull(columns);
        Assertions.assertEquals(1, columns.length);
        Assertions.assertSame(column, columns[0].getAttribute());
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
