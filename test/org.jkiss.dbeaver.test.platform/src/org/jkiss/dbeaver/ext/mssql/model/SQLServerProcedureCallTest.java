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
package org.jkiss.dbeaver.ext.mssql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameter;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameterKind;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

public class SQLServerProcedureCallTest extends DBeaverUnitTest {

    private SQLServerProcedure procedure;

    @BeforeEach
    public void setUp() {
        procedure = Mockito.mock(SQLServerProcedure.class);
        SQLServerSchema schema = Mockito.mock(SQLServerSchema.class);
        SQLServerDatabase database = Mockito.mock(SQLServerDatabase.class);
        SQLServerDataSource dataSource = Mockito.mock(SQLServerDataSource.class);
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        DBPPreferenceStore preferenceStore = Mockito.mock(DBPPreferenceStore.class);
        Mockito.when(procedure.getName()).thenReturn("CP_EVENT_VIEW");
        Mockito.when(procedure.getContainer()).thenReturn(schema);
        Mockito.when(procedure.getDataSource()).thenReturn(dataSource);
        Mockito.when(schema.getName()).thenReturn("dbo");
        Mockito.when(schema.getParentObject()).thenReturn(database);
        Mockito.when(database.getName()).thenReturn("mydb");
        Mockito.when(dataSource.getContainer()).thenReturn(container);
        Mockito.when(container.getPreferenceStore()).thenReturn(preferenceStore);
        Mockito.when(preferenceStore.getString(ModelPreferences.SQL_NAMED_PARAMETERS_PREFIX)).thenReturn(":");
    }

    @Test
    public void parameterWithoutOutputIsInput() {
        Assertions.assertEquals(DBSProcedureParameterKind.IN, SQLServerProcedureParameter.detectParameterKind(1, false, false));
    }

    @Test
    public void outputParameterIsOutput() {
        Assertions.assertEquals(DBSProcedureParameterKind.OUT, SQLServerProcedureParameter.detectParameterKind(1, true, false));
    }

    @Test
    public void cursorParameterIsResultSet() {
        Assertions.assertEquals(DBSProcedureParameterKind.RESULTSET, SQLServerProcedureParameter.detectParameterKind(1, true, true));
    }

    @Test
    public void returnValueIsReturn() {
        Assertions.assertEquals(DBSProcedureParameterKind.RETURN, SQLServerProcedureParameter.detectParameterKind(0, false, false));
    }

    @Test
    public void callListsInputParameters() {
        StringBuilder sql = new StringBuilder();
        new SQLServerDialectMssql().generateStoredProcedureCall(sql, procedure, List.of(
            mockParameter("@event_id", DBSProcedureParameterKind.IN, "int"),
            mockParameter("@user_name", DBSProcedureParameterKind.IN, "nvarchar"),
            mockParameter("@total", DBSProcedureParameterKind.OUT, "int")
        ), false);
        String script = sql.toString();

        Assertions.assertTrue(script.startsWith("USE [mydb]\n"));
        Assertions.assertTrue(script.contains("EXEC\t@return_value = [dbo].[CP_EVENT_VIEW]\n"));
        Assertions.assertTrue(script.contains("\t\t@event_id = :event_id, "));
        Assertions.assertTrue(script.contains("-- put the @event_id parameter value instead of ':event_id' (int)"));
        Assertions.assertTrue(script.contains("\t\t@user_name = :user_name "));
        Assertions.assertTrue(script.contains("-- put the @user_name parameter value instead of ':user_name' (nvarchar)"));
        Assertions.assertFalse(script.contains("@total"));
        Assertions.assertTrue(script.contains("SELECT\t'Return Value' = @return_value"));
    }

    @NotNull
    private static DBSProcedureParameter mockParameter(
        @NotNull String name,
        @NotNull DBSProcedureParameterKind kind,
        @NotNull String typeName
    ) {
        DBSProcedureParameter parameter = Mockito.mock(DBSProcedureParameter.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(parameter.getName()).thenReturn(name);
        Mockito.when(parameter.getParameterKind()).thenReturn(kind);
        Mockito.when(parameter.getParameterType().getFullTypeName()).thenReturn(typeName);
        return parameter;
    }
}
