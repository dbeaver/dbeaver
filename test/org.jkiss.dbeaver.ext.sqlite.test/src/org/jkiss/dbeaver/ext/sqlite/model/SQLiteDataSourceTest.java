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

import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBValueFormatting;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.sql.Types;

public class SQLiteDataSourceTest extends DBeaverUnitTest {

    @ParameterizedTest
    @ValueSource(strings = {"DATE", "DATETIME", "TIME", "TIMESTAMP", "datetime(6)", "timestamp with time zone"})
    public void resolvesDateTimeTypeNamesAsDateTime(String typeName) {
        SQLiteDataSource dataSource = Mockito.mock(SQLiteDataSource.class, Mockito.CALLS_REAL_METHODS);
        Assertions.assertEquals(DBPDataKind.DATETIME, dataSource.resolveDataKind(typeName, Types.VARCHAR));
    }

    @Test
    public void resolvesOtherTypeNamesByAffinity() {
        SQLiteDataSource dataSource = Mockito.mock(SQLiteDataSource.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doAnswer(invocation -> new SQLiteDataType(dataSource, SQLiteAffinity.TEXT))
            .when(dataSource).getLocalDataType("TEXT");
        Mockito.doAnswer(invocation -> new SQLiteDataType(dataSource, SQLiteAffinity.INTEGER))
            .when(dataSource).getLocalDataType("INTEGER");
        Assertions.assertEquals(DBPDataKind.STRING, dataSource.resolveDataKind("TEXT", Types.VARCHAR));
        Assertions.assertEquals(DBPDataKind.NUMERIC, dataSource.resolveDataKind("INTEGER", Types.VARCHAR));
    }

    @Test
    public void datetimeColumnGetsDatetimeIcon() {
        SQLiteDataSource dataSource = Mockito.mock(SQLiteDataSource.class, Mockito.CALLS_REAL_METHODS);
        SQLiteTable table = Mockito.mock(SQLiteTable.class);
        Mockito.when(table.getDataSource()).thenReturn(dataSource);
        SQLiteTableColumn column = new SQLiteTableColumn(
            table, "created_at", "DATETIME", Types.VARCHAR, 0, 1, -1, -1, null, null, 10, false, null, null, false, false);
        Assertions.assertEquals(DBIcon.TYPE_DATETIME, DBValueFormatting.getTypeImage(column));
    }
}