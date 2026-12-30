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
package org.jkiss.dbeaver.ext.doris.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDialect;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataTypeProvider;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBStructUtils;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.SQLException;

/**
 * Mapping of Doris column types to the types of a new table in another database
 */
public class DorisImportTypeMappingTest extends DBeaverUnitTest {

    private GenericTableBase sourceTable;
    private DBPDataSource targetDataSource;
    private DBSObject targetSchema;

    @BeforeEach
    public void setUp() throws DBException {
        DorisDataSource sourceDataSource = Mockito.mock(DorisDataSource.class);
        Mockito.when(sourceDataSource.resolveDataKind(Mockito.anyString(), Mockito.anyInt())).thenCallRealMethod();
        sourceTable = Mockito.mock(GenericTableBase.class);
        Mockito.when(sourceTable.getDataSource()).thenReturn(sourceDataSource);

        targetDataSource = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBPDataTypeProvider.class));
        Mockito.when(targetDataSource.getDataSource()).thenReturn(targetDataSource);
        Mockito.when(targetDataSource.getSQLDialect()).thenReturn(new PostgreDialect());
        // The target is a schema, its data types are looked up in the parent data source
        targetSchema = Mockito.mock(DBSObject.class);
        Mockito.when(targetSchema.getDataSource()).thenReturn(targetDataSource);
        Mockito.when(targetSchema.getParentObject()).thenReturn(targetDataSource);
        addTargetType("int", DBPDataKind.NUMERIC);
        addTargetType("bigint", DBPDataKind.NUMERIC);
        addTargetType("decimal", DBPDataKind.NUMERIC);
        addTargetType("varchar", DBPDataKind.STRING);
    }

    @Test
    public void integerDisplayWidthIsNotCopied() throws SQLException {
        Assertions.assertEquals("int", mapType("int(11)"));
        Assertions.assertEquals("bigint", mapType("bigint(20)"));
    }

    @Test
    public void lengthAndPrecisionAreKept() throws SQLException {
        Assertions.assertEquals("varchar(100)", mapType("varchar(100)"));
        Assertions.assertEquals("decimal(10,2)", mapType("decimal(10,2)"));
    }

    @Test
    public void internalDecimalNameIsMappedToDecimal() throws SQLException {
        Assertions.assertEquals("decimal(10,2)", mapType("decimalv3(10, 2)"));
        Assertions.assertEquals("decimal(38,6)", mapType("DECIMALV2(38, 6)"));
    }

    @Test
    public void sourceColumnKeepsDeclaredType() throws SQLException {
        DorisTableColumn column = readColumn("int(11)");
        Assertions.assertEquals("int", column.getTypeName());
        Assertions.assertEquals("int(11)", column.getFullTypeName());

        Assertions.assertEquals("datetime(6)", readColumn("datetime(6)").getTypeName());
        Assertions.assertEquals("array<varchar(10)>", readColumn("array<varchar(10)>").getTypeName());
    }

    private void addTargetType(@NotNull String name, @NotNull DBPDataKind dataKind) {
        DBSDataType dataType = Mockito.mock(DBSDataType.class);
        Mockito.when(dataType.getTypeName()).thenReturn(name);
        Mockito.when(dataType.getDataKind()).thenReturn(dataKind);
        Mockito.when(((DBPDataTypeProvider) targetDataSource).getLocalDataType(name)).thenReturn(dataType);
    }

    @NotNull
    private String mapType(@NotNull String columnType) throws SQLException {
        return DBStructUtils.mapTargetDataType(targetSchema, readColumn(columnType), true);
    }

    @NotNull
    private DorisTableColumn readColumn(@NotNull String columnType) throws SQLException {
        JDBCResultSet dbResult = Mockito.mock(JDBCResultSet.class);
        Mockito.when(dbResult.getString("COLUMN_NAME")).thenReturn("column1");
        Mockito.when(dbResult.getString("COLUMN_TYPE")).thenReturn(columnType);
        return new DorisTableColumn(sourceTable, dbResult, 1);
    }
}
