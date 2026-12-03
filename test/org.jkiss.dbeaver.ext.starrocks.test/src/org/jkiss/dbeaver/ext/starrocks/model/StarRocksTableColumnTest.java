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
package org.jkiss.dbeaver.ext.starrocks.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.SQLException;

public class StarRocksTableColumnTest extends DBeaverUnitTest {

    @Test
    public void notNullableColumnIsRequired() throws SQLException {
        Assertions.assertTrue(createColumn("NO").isRequired());
    }

    @Test
    public void nullableColumnIsNotRequired() throws SQLException {
        Assertions.assertFalse(createColumn("YES").isRequired());
    }

    @Test
    public void unknownNullabilityIsNotRequired() throws SQLException {
        Assertions.assertFalse(createColumn(null).isRequired());
    }

    @NotNull
    private static StarRocksTableColumn createColumn(@Nullable String isNullable) throws SQLException {
        GenericTableBase table = Mockito.mock(GenericTableBase.class);
        JDBCResultSet dbResult = Mockito.mock(JDBCResultSet.class);
        Mockito.when(dbResult.getString("COLUMN_NAME")).thenReturn("name");
        Mockito.when(dbResult.getString("COLUMN_TYPE")).thenReturn("varchar(65533)");
        Mockito.when(dbResult.getString("IS_NULLABLE")).thenReturn(isNullable);
        return new StarRocksTableColumn(table, dbResult, 1);
    }
}
