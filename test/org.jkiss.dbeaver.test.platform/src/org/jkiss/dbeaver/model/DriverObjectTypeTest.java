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
package org.jkiss.dbeaver.model;

import org.jkiss.dbeaver.ext.db2.editors.DB2ObjectType;
import org.jkiss.dbeaver.ext.hana.model.HANAObjectType;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerObjectType;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerProcedure;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerSchema;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerTable;
import org.jkiss.dbeaver.ext.oracle.model.OracleObjectType;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class DriverObjectTypeTest extends DBeaverUnitTest {
    @Test
    void distinguishesDriverIdentifiersFromDatabaseNames() {
        Assertions.assertSame(OracleObjectType.PACKAGE_BODY, OracleObjectType.valueOf("PACKAGE_BODY"));
        Assertions.assertSame(OracleObjectType.PACKAGE_BODY, OracleObjectType.getByType("PACKAGE BODY"));
        Assertions.assertSame(OracleObjectType.LOB, OracleObjectType.getByType("CONTENT"));
        Assertions.assertEquals("CONTENT", OracleObjectType.LOB.toString());
        Assertions.assertNull(OracleObjectType.getByType("LOB"));
        Assertions.assertSame(SQLServerObjectType.U, SQLServerObjectType.valueOf("U"));
        Assertions.assertEquals("Table", SQLServerObjectType.U.getTypeName());
        Assertions.assertTrue(RelationalObjectType.TYPE_TABLE.isCompatibleWith(SQLServerObjectType.U));
        Assertions.assertFalse(RelationalObjectType.TYPE_TABLE.isCompatibleWith(SQLServerObjectType.PG));
        Assertions.assertEquals(List.of(SQLServerObjectType.IT, SQLServerObjectType.S, SQLServerObjectType.U),
            SQLServerObjectType.getTypesForClass(SQLServerTable.class));
    }

    @Test
    void keepsDriverLookupsIndependentAndReturnsDefensiveArrays() {
        var types = DB2ObjectType.values();
        Assertions.assertSame(DB2ObjectType.ALIAS, types[0]);
        types[0] = DB2ObjectType.TABLE;
        Assertions.assertSame(DB2ObjectType.ALIAS, DB2ObjectType.values()[0]);
        Assertions.assertSame(DB2ObjectType.TABLE, DB2ObjectType.getByType("TABLE"));
        Assertions.assertSame(HANAObjectType.TABLE, HANAObjectType.valueOf("TABLE"));
        Assertions.assertNull(DB2ObjectType.getByType("INVALID"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> HANAObjectType.valueOf("INVALID"));
    }

    @Test
    void classifiesSqlServerRoutinesByCatalogCode() throws SQLException {
        var schema = Mockito.mock(SQLServerSchema.class);
        var row = Mockito.mock(ResultSet.class);
        Mockito.when(row.getString("type")).thenReturn("PC", "X ", "FN", "TF");
        Assertions.assertEquals(DBSProcedureType.PROCEDURE, new SQLServerProcedure(schema, row).getProcedureType());
        Assertions.assertEquals(DBSProcedureType.PROCEDURE, new SQLServerProcedure(schema, row).getProcedureType());
        Assertions.assertEquals(DBSProcedureType.FUNCTION, new SQLServerProcedure(schema, row).getProcedureType());
        Assertions.assertEquals(DBSProcedureType.FUNCTION, new SQLServerProcedure(schema, row).getProcedureType());
    }
}
