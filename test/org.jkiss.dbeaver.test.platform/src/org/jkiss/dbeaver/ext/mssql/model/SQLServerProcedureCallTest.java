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
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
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
        Assertions.assertTrue(script.contains("\t\t@user_name = :user_name, "));
        Assertions.assertTrue(script.contains("-- put the @user_name parameter value instead of ':user_name' (nvarchar)"));
        Assertions.assertTrue(script.contains("SELECT\t'Return Value' = @return_value"));
    }

    @Test
    public void callPassesOutputParametersInVariablesAndSelectsThem() {
        StringBuilder sql = new StringBuilder();
        new SQLServerDialectMssql().generateStoredProcedureCall(sql, procedure, List.of(
            mockParameter("@event_id", DBSProcedureParameterKind.IN, "int"),
            mockParameter("@total", DBSProcedureParameterKind.OUT, "money"),
            mockParameter("@status", DBSProcedureParameterKind.OUT, "varchar")
        ), false);
        String script = sql.toString();

        Assertions.assertTrue(script.contains("DECLARE @return_value int\nDECLARE @total money\nDECLARE @status varchar\n"));
        Assertions.assertTrue(script.contains("\t\t@event_id = :event_id, "));
        Assertions.assertTrue(script.contains("\t\t@total = @total OUTPUT, "));
        Assertions.assertTrue(script.contains("-- the @total output value is selected after the call (money)"));
        Assertions.assertTrue(script.contains("\t\t@status = @status OUTPUT "));
        Assertions.assertTrue(script.contains("SELECT\t'Return Value' = @return_value,\n\t\t'@total' = @total,\n\t\t'@status' = @status\n"));
    }

    @Test
    public void callUsesParameterOwnLengthAndPrecision() {
        // The parameter's data type has only the type defaults (nvarchar(4000)), the parameter has the declared length
        SQLServerProcedureParameter name = Mockito.mock(SQLServerProcedureParameter.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(name.getName()).thenReturn("@name");
        Mockito.when(name.getParameterKind()).thenReturn(DBSProcedureParameterKind.IN);
        Mockito.when(name.getFullTypeName()).thenReturn("nvarchar(50)");
        Mockito.when(name.getParameterType().getFullTypeName()).thenReturn("nvarchar(4000)");
        SQLServerProcedureParameter amount = Mockito.mock(SQLServerProcedureParameter.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(amount.getName()).thenReturn("@amount");
        Mockito.when(amount.getParameterKind()).thenReturn(DBSProcedureParameterKind.OUT);
        Mockito.when(amount.getFullTypeName()).thenReturn("decimal(10,2)");

        StringBuilder sql = new StringBuilder();
        new SQLServerDialectMssql().generateStoredProcedureCall(sql, procedure, List.of(name, amount), false);
        String script = sql.toString();

        Assertions.assertTrue(script.contains("instead of ':name' (nvarchar(50))"));
        Assertions.assertFalse(script.contains("nvarchar(4000)"));
        Assertions.assertTrue(script.contains("DECLARE @amount decimal(10,2)\n"));
    }

    @Test
    public void maximumStringLengthIsExplicitAndMinusOneIsMax() {
        SQLServerDataSource dataSource = Mockito.mock(SQLServerDataSource.class);
        Mockito.when(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_MAX_STRING_LENGTH)).thenReturn(8000);
        SQLServerDialectMssql dialect = new SQLServerDialectMssql();

        Assertions.assertEquals("(8000)", dialect.getColumnTypeModifiers(dataSource, mockTyped(8000), "varchar", DBPDataKind.STRING));
        Assertions.assertEquals("(50)", dialect.getColumnTypeModifiers(dataSource, mockTyped(50), "nvarchar", DBPDataKind.STRING));
        Assertions.assertEquals("(MAX)", dialect.getColumnTypeModifiers(dataSource, mockTyped(-1), "varbinary", DBPDataKind.BINARY));
        Assertions.assertEquals("(MAX)", dialect.getColumnTypeModifiers(dataSource, mockTyped(Integer.MAX_VALUE), "nvarchar", DBPDataKind.STRING));
    }

    @NotNull
    private static DBSTypedObject mockTyped(long maxLength) {
        DBSTypedObject typed = Mockito.mock(DBSTypedObject.class);
        Mockito.when(typed.getMaxLength()).thenReturn(maxLength);
        return typed;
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
