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

package org.jkiss.dbeaver.ext.postgresql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.postgresql.PostgreConstants;
import org.jkiss.dbeaver.ext.postgresql.PostgreTestUtils;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.impl.edit.TestCommandContext;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSDataManipulator;
import org.jkiss.dbeaver.runtime.properties.PropertySourceEditable;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

public class PostgreTableBaseTest extends DBeaverUnitTest {

    private PostgreDataSource testDataSource;
    private PostgreDatabase testDatabase;
    private PostgreSchema testSchema;
    private PostgreView testView;
    private PostgreTableRegular testTableRegular;

    private PostgreExecutionContext postgreExecutionContext;

    @BeforeEach
    public void setUp() throws Exception {
        DBPDataSourceContainer dataSourceContainer = configureTestContainer("postgresql");

        testDataSource = new PostgreDataSource(dataSourceContainer, "PG Test", "postgres") {
            @Override
            public boolean isServerVersionAtLeast(int major, int minor) {
                return major <= 10;
            }

            @Nullable
            @Override
            public PostgreDataType getLocalDataType(String typeName) {
                return super.getLocalDataType(typeName);
            }
        };

        PostgreRole testUser = new PostgreRole(null, "tester", "test", true);
        testDatabase = testDataSource.createDatabaseImpl(monitor, "testdb", testUser, null, null, null);
        testSchema = new PostgreSchema(testDatabase, "test_schema", testUser);

//        Mockito.when(mockResults.getString("relname")).thenReturn("sampleTable");
//        long sampleId = 111111;
//        Mockito.when(mockResults.getLong("oid")).thenReturn(sampleId);
//        Mockito.when(mockResults.getLong("relowner")).thenReturn(sampleId);

        postgreExecutionContext = new PostgreExecutionContext(testDatabase, "Test");

        // Test Regular table
        testTableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        testTableRegular.setName("test_table_regular");
        testTableRegular.setPartition(false);
        testTableRegular.setPersisted(true);
        PostgreTestUtils.addColumn(testTableRegular, "column1", "int4", 1);

        // Test View
        testView = new PostgreView(testSchema);
        testView.setName("testView");
        testView.setPersisted(true);
    }

    @Test
    public void viewInsertSupportComesFromRelationMetadata() throws SQLException {
        ResultSet row = Mockito.mock(ResultSet.class);
        Mockito.when(row.getObject("is_insertable")).thenReturn(false);
        PostgreView updateOnly = new PostgreView(testSchema, row);
        Assertions.assertFalse(updateOnly.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        Assertions.assertTrue(updateOnly.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_UPDATE));
        Assertions.assertFalse(new PostgreMaterializedView(testSchema, row).isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));

        Mockito.when(row.getObject("is_insertable")).thenReturn(true);
        PostgreView writable = new PostgreView(testSchema, row);
        Assertions.assertTrue(writable.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        Mockito.when(row.getObject("is_insertable")).thenReturn(null);
        PostgreView unknown = new PostgreView(testSchema, row);
        Assertions.assertTrue(unknown.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
    }

    // Tables DDL tests

    @Test
    public void generateTableDDL_whenTableHasOneColumn_returnDDLForASingleColumn() throws Exception {
        PostgreTableRegular tableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        tableRegular.setName("test_table");
        tableRegular.setPartition(false);
        PostgreTestUtils.addColumn(tableRegular, "column1", "int4", 1);

        String expectedDDL =
                "CREATE TABLE test_schema.test_table (" + lineBreak +
                "\tcolumn1 integer NULL" + lineBreak +
                ");" + lineBreak;

        String tableDDL = tableRegular.getObjectDefinitionText(monitor, Collections.emptyMap());
        Assertions.assertEquals(expectedDDL, tableDDL);
    }

    @Test
    public void generateTableDDL_whenTableHasTwoColumns_returnDDLForTableWithTwoColumns() throws Exception {
        PostgreTableRegular tableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        tableRegular.setName("test_table");
        tableRegular.setPartition(false);
        PostgreTestUtils.addColumn(tableRegular, "column1", "int4", 1);
        PostgreTestUtils.addColumn(tableRegular, "column2", "varchar", 2);

        String expectedDDL =
                "CREATE TABLE test_schema.test_table (" + lineBreak +
                "\tcolumn1 integer NULL," + lineBreak +
                "\tcolumn2 varchar NULL" + lineBreak +
                ");" + lineBreak;

        String tableDDL = tableRegular.getObjectDefinitionText(monitor, Collections.emptyMap());
        Assertions.assertEquals(expectedDDL, tableDDL);
    }

    @Test
    public void generateTableDDLWhenColumnHasBareBpcharKeepsTypeName() throws Exception {
        PostgreTableRegular tableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        tableRegular.setName("test_table");
        tableRegular.setPartition(false);
        PostgreTableColumn column = PostgreTestUtils.addColumn(tableRegular, "column1", "bpchar", 1);
        setBpcharDataType(column);
        column.setTypeMod(-1);

        String expectedDDL =
                "CREATE TABLE test_schema.test_table (" + lineBreak +
                "\tcolumn1 bpchar NULL" + lineBreak +
                ");" + lineBreak;

        String tableDDL = tableRegular.getObjectDefinitionText(monitor, Collections.emptyMap());
        Assertions.assertEquals(expectedDDL, tableDDL);
    }

    @Test
    public void generateTableDDLWhenColumnHasModifiedBpcharUsesCharacterWithLength() throws Exception {
        PostgreTableRegular tableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        tableRegular.setName("test_table");
        tableRegular.setPartition(false);
        PostgreTableColumn column = PostgreTestUtils.addColumn(tableRegular, "column1", "bpchar", 1);
        setBpcharDataType(column);
        column.setTypeMod(14);

        String expectedDDL =
                "CREATE TABLE test_schema.test_table (" + lineBreak +
                "\tcolumn1 character(10) NULL" + lineBreak +
                ");" + lineBreak;

        String tableDDL = tableRegular.getObjectDefinitionText(monitor, Collections.emptyMap());
        Assertions.assertEquals(expectedDDL, tableDDL);
    }

    @Test
    public void generateTableDDLWhenColumnCommentHasApostropheReturnCommaBeforeEveryComment() throws Exception {
        PostgreTableRegular tableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        tableRegular.setName("test_table");
        tableRegular.setPartition(false);
        PostgreTestUtils.addColumn(tableRegular, "column1", "int4", 1).setDescription("PM's approver of record");
        PostgreTestUtils.addColumn(tableRegular, "column2", "varchar", 2).setDescription("second comment");
        PostgreTestUtils.addColumn(tableRegular, "column3", "int4", 3).setDescription("third comment");

        String expectedDDL =
                "CREATE TABLE test_schema.test_table (" + lineBreak +
                "\tcolumn1 integer NULL, -- PM's approver of record" + lineBreak +
                "\tcolumn2 varchar NULL, -- second comment" + lineBreak +
                "\tcolumn3 integer NULL -- third comment" + lineBreak +
                ");" + lineBreak +
                lineBreak +
                "-- Column comments" + lineBreak +
                lineBreak +
                "COMMENT ON COLUMN test_schema.test_table.column1 IS 'PM''s approver of record';" + lineBreak +
                "COMMENT ON COLUMN test_schema.test_table.column2 IS 'second comment';" + lineBreak +
                "COMMENT ON COLUMN test_schema.test_table.column3 IS 'third comment';" + lineBreak;

        String tableDDL = tableRegular.getObjectDefinitionText(
            monitor, Collections.singletonMap(DBPScriptObject.OPTION_INCLUDE_COMMENTS, true));
        Assertions.assertEquals(expectedDDL, tableDDL);
    }

    @Test
    public void generateTableDDLWhenColumnCommentContainsDashesReturnCommaBeforeFirstComment() throws Exception {
        PostgreTableRegular tableRegular = new PostgreTableRegular(testSchema) {
            @Override
            public boolean isTablespaceSpecified() {
                return false;
            }
        };
        tableRegular.setName("test_table");
        tableRegular.setPartition(false);
        PostgreTestUtils.addColumn(tableRegular, "first_col", "text", 1)
            .setDescription("Text with apostrophe: owner's value");
        PostgreTestUtils.addColumn(tableRegular, "second_col", "text", 2)
            .setDescription("Text containing -- inside the comment and \"double quotes\"");
        PostgreTestUtils.addColumn(tableRegular, "third_col", "text", 3).setDescription("Final column comment");

        String expectedDDL =
                "CREATE TABLE test_schema.test_table (" + lineBreak +
                "\tfirst_col text NULL, -- Text with apostrophe: owner's value" + lineBreak +
                "\tsecond_col text NULL, -- Text containing -- inside the comment and \"double quotes\"" + lineBreak +
                "\tthird_col text NULL -- Final column comment" + lineBreak +
                ");" + lineBreak +
                lineBreak +
                "-- Column comments" + lineBreak +
                lineBreak +
                "COMMENT ON COLUMN test_schema.test_table.first_col IS 'Text with apostrophe: owner''s value';"
                    + lineBreak +
                "COMMENT ON COLUMN test_schema.test_table.second_col IS "
                    + "'Text containing -- inside the comment and \"double quotes\"';" + lineBreak +
                "COMMENT ON COLUMN test_schema.test_table.third_col IS 'Final column comment';" + lineBreak;

        String tableDDL = tableRegular.getObjectDefinitionText(
            monitor, Collections.singletonMap(DBPScriptObject.OPTION_INCLUDE_COMMENTS, true));
        Assertions.assertEquals(expectedDDL, tableDDL);
    }

    // Generation table/view comment statement tests

    @Test
    public void generateBaseTableCommentStatement() throws Exception {
        TestCommandContext commandContext = new TestCommandContext(postgreExecutionContext, false);

        PropertySourceEditable pse = new PropertySourceEditable(commandContext, testTableRegular, testTableRegular);
        pse.collectProperties();
        pse.setPropertyValue(monitor, DBConstants.PROP_ID_DESCRIPTION, "Test comment");

        List<DBEPersistAction> actions = DBExecUtils.getActionsListFromCommandContext(monitor, commandContext, postgreExecutionContext, Collections.emptyMap(), null);

        String script = SQLUtils.generateScript(testDataSource, actions.toArray(new DBEPersistAction[0]), false);

        String expectedDDL = "COMMENT ON TABLE test_schema.test_table_regular IS 'Test comment';" + lineBreak;
        Assertions.assertEquals(expectedDDL, script);
    }

    @Test
    public void generateForeignTableCommentStatement() throws Exception {
        TestCommandContext commandContext = new TestCommandContext(postgreExecutionContext, false);

        PostgreTableForeign tableForeign = new PostgreTableForeign(testSchema);
        tableForeign.setName("testForeignTable");
        tableForeign.setPersisted(true);

        PropertySourceEditable pse = new PropertySourceEditable(commandContext, tableForeign, tableForeign);
        pse.collectProperties();
        pse.setPropertyValue(monitor, DBConstants.PROP_ID_DESCRIPTION, "Test comment");

        List<DBEPersistAction> actions = DBExecUtils.getActionsListFromCommandContext(monitor, commandContext, postgreExecutionContext, Collections.emptyMap(), null);

        String script = SQLUtils.generateScript(testDataSource, actions.toArray(new DBEPersistAction[0]), false);

        String expectedDDL = "COMMENT ON FOREIGN TABLE test_schema.\"testForeignTable\" IS 'Test comment';" + lineBreak;
        Assertions.assertEquals(expectedDDL, script);
    }

    @Test
    public void generateViewCommentStatement() throws Exception {
        TestCommandContext commandContext = new TestCommandContext(postgreExecutionContext, false);

        PropertySourceEditable pse = new PropertySourceEditable(commandContext, testView, testView);
        pse.collectProperties();
        pse.setPropertyValue(monitor, DBConstants.PROP_ID_DESCRIPTION, "Test comment");

        List<DBEPersistAction> actions = DBExecUtils.getActionsListFromCommandContext(monitor, commandContext, postgreExecutionContext, Collections.emptyMap(), null);

        String script = SQLUtils.generateScript(testDataSource, actions.toArray(new DBEPersistAction[0]), false);

        String expectedDDL = "COMMENT ON VIEW test_schema.\"testView\" IS 'Test comment';" + lineBreak;
        Assertions.assertEquals(expectedDDL, script);
    }

    @Test
    public void generateMaterializedViewCommentStatement() throws Exception {
        TestCommandContext commandContext = new TestCommandContext(postgreExecutionContext, false);

        PostgreMaterializedView testMView = new PostgreMaterializedView(testSchema);
        testMView.setName("testMView");
        testMView.setPersisted(true);

        PropertySourceEditable pse = new PropertySourceEditable(commandContext, testMView, testMView);
        pse.collectProperties();
        pse.setPropertyValue(monitor, DBConstants.PROP_ID_DESCRIPTION, "Test comment");

        List<DBEPersistAction> actions = DBExecUtils.getActionsListFromCommandContext(monitor, commandContext, postgreExecutionContext, Collections.emptyMap(), null);

        String script = SQLUtils.generateScript(testDataSource, actions.toArray(new DBEPersistAction[0]), false);

        String expectedDDL = "COMMENT ON MATERIALIZED VIEW test_schema.\"testMView\" IS 'Test comment';" + lineBreak;
        Assertions.assertEquals(expectedDDL, script);
    }

    // Other tests

    @Test
    public void generateChangeOwnerQuery_whenProvidedView_thenShouldGenerateQuerySuccessfully() {
        Assertions.assertEquals("ALTER TABLE " + testSchema.getName() + ".\"" + testView.getName() + "\" OWNER TO someOwner",
            testView.generateChangeOwnerQuery("someOwner", new HashMap<>()));
    }

    @Test
    public void generateExtensionDDL_whenExtensionHasPublicSchemaAndNoVersion_returnDDLForExtensionWithPublicSchemaAndWithoutVersion() throws Exception {
        PostgreExtension postgreExtension = new PostgreExtension(testDatabase);
        postgreExtension.setName("extName");
        String expectedDDL = "-- Extension: extName" + lineBreak + lineBreak +
                                "-- DROP EXTENSION extName;" + lineBreak + lineBreak +
                                "CREATE EXTENSION extName" + lineBreak + "\t" +
                                "SCHEMA \"public\"" + lineBreak + "\t" +
                                "VERSION null";
        String actualDDL = postgreExtension.getObjectDefinitionText(monitor, Collections.emptyMap());
        Assertions.assertEquals(expectedDDL, actualDDL);
    }

    private void setBpcharDataType(@NotNull PostgreTableColumn column) {
        PostgreDataType dataType = testDataSource.getLocalDataType(PostgreConstants.TYPE_BPCHAR);
        Assertions.assertNotNull(dataType);
        dataType.setTypeId(PostgreOid.BPCHAR);
        column.setDataType(dataType);
    }

}
