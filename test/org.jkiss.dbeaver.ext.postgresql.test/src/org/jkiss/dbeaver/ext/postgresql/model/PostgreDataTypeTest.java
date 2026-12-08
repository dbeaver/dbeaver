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
import org.jkiss.dbeaver.ext.postgresql.PostgreConstants;
import org.jkiss.dbeaver.ext.postgresql.PostgreTestUtils;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Types;

public class PostgreDataTypeTest extends DBeaverUnitTest {

    private PostgreDataSource testDataSource;
    private PostgreSchema testSchema;

    @BeforeEach
    public void setUp() throws Exception {
        DBPDataSourceContainer dataSourceContainer = configureTestContainer("postgresql");

        testDataSource = new PostgreDataSource(dataSourceContainer, "PG Test", "postgres");

        PostgreRole testUser = new PostgreRole(null, "tester", "test", true);
        PostgreDatabase testDatabase = testDataSource.createDatabaseImpl(monitor, "testdb", testUser, null, null, null);
        testSchema = new PostgreSchema(testDatabase, "test_schema", testUser);
    }

    @Test
    public void getFullyQualifiedNameOfCatalogTypeReturnsSqlName() {
        assertCatalogTypeSqlName("int4", "integer");
        assertCatalogTypeSqlName("int8", "bigint");
        assertCatalogTypeSqlName("int2", "smallint");
        assertCatalogTypeSqlName("float4", "real");
        assertCatalogTypeSqlName("float8", "double precision");
        assertCatalogTypeSqlName("bool", "boolean");
    }

    @Test
    public void getFullyQualifiedNameOfCatalogTypeWithoutSqlNameReturnsTypeName() {
        assertCatalogTypeSqlName("varchar", "varchar");
        assertCatalogTypeSqlName("text", "text");
        assertCatalogTypeSqlName("bpchar", "bpchar");
    }

    @Test
    public void getFullyQualifiedNameOfTypeOutsideCatalogSchemaReturnsQualifiedName() {
        PostgreDataType dataType = new PostgreDataType(testSchema, Types.OTHER, "int4");
        Assertions.assertEquals("test_schema.int4", dataType.getFullyQualifiedName(DBPEvaluationContext.DDL));
    }

    @Test
    public void getFullTypeNameOfColumnWithCatalogTypeReturnsSqlName() throws Exception {
        PostgreTableRegular table = new PostgreTableRegular(testSchema);
        table.setName("test_table");
        PostgreTestUtils.addColumn(table, "column1", "int4", 1);

        Assertions.assertEquals("integer", table.getCachedAttributes().get(0).getFullTypeName());
    }

    @Test
    public void getFullTypeNameOfCockroachInt4ColumnPreservesTypeWidth() {
        DBPDataSourceContainer container = configureTestContainer("postgres-cockroach-jdbc");
        PostgreDataSource dataSource = new PostgreDataSource(container, "CockroachDB Test", "defaultdb");
        PostgreDataType dataType = dataSource.getLocalDataType(PostgreConstants.TYPE_INT4);
        Assertions.assertNotNull(dataType);

        PostgreTableRegular table = new PostgreTableRegular(dataType.getParentObject());
        PostgreTableColumn column = new PostgreTableColumn(table);
        column.setDataType(dataType);

        Assertions.assertEquals("int4", column.getFullTypeName());
    }

    @Test
    public void getFullTypeNameOfColumnWithBareBpcharKeepsTypeName() throws Exception {
        PostgreTableRegular table = new PostgreTableRegular(testSchema);
        table.setName("test_table");
        PostgreTableColumn column = PostgreTestUtils.addColumn(table, "column1", "bpchar", 1);
        setBpcharDataType(column);
        column.setTypeMod(-1);

        Assertions.assertEquals("bpchar", column.getFullTypeName());
    }

    @Test
    public void getFullTypeNameOfColumnWithModifiedBpcharReturnsCharacterWithLength() throws Exception {
        PostgreTableRegular table = new PostgreTableRegular(testSchema);
        table.setName("test_table");
        PostgreTableColumn column = PostgreTestUtils.addColumn(table, "column1", "bpchar", 1);
        setBpcharDataType(column);
        column.setTypeMod(14);

        Assertions.assertEquals("character(10)", column.getFullTypeName());
    }

    @Test
    public void getFullTypeNameAfterChangingVarcharToCustomBpcharKeepsQualifiedName() throws Exception {
        PostgreDataType customType = new PostgreDataType(testSchema, Types.OTHER, PostgreConstants.TYPE_BPCHAR);
        testSchema.getDataTypeCache().cacheObject(customType);
        PostgreTableRegular table = new PostgreTableRegular(testSchema);
        table.setName("test_table");
        PostgreTableColumn column = PostgreTestUtils.addColumn(table, "column1", "varchar", 1);
        column.setTypeMod(14);

        column.setFullTypeName(PostgreConstants.TYPE_BPCHAR);

        Assertions.assertSame(customType, column.getDataType());
        Assertions.assertEquals(customType.getFullyQualifiedName(DBPEvaluationContext.DDL), column.getFullTypeName());
    }

    @Test
    public void changingCharacterLengthKeepsTheCatalogTypeWithASameNamedCustomType() throws Exception {
        PostgreSchema schema = new PostgreSchema(testDataSource.getDefaultInstance(), testSchema.getName());
        PostgreDataType customType = new PostgreDataType(schema, Types.OTHER, PostgreConstants.TYPE_CHARACTER);
        schema.getDataTypeCache().cacheObject(customType);
        PostgreDataType catalogAlias = testDataSource.getLocalDataType(PostgreConstants.TYPE_CHARACTER);
        Assertions.assertNotNull(catalogAlias);
        catalogAlias.setTypeId(PostgreOid.BPCHAR);
        PostgreTableRegular table = new PostgreTableRegular(schema);
        table.setName("test_table");
        PostgreTableColumn column = PostgreTestUtils.addColumn(table, "column1", "bpchar", 1);
        setBpcharDataType(column);
        column.setTypeMod(14);
        Assertions.assertEquals("character(10)", column.getFullTypeName());

        column.setFullTypeName("character(20)");

        Assertions.assertSame(catalogAlias, column.getDataType());
        Assertions.assertEquals("character(20)", column.getFullTypeName());
    }

    private void setBpcharDataType(@NotNull PostgreTableColumn column) {
        PostgreDataType dataType = testDataSource.getLocalDataType(PostgreConstants.TYPE_BPCHAR);
        Assertions.assertNotNull(dataType);
        dataType.setTypeId(PostgreOid.BPCHAR);
        column.setDataType(dataType);
    }

    private void assertCatalogTypeSqlName(@NotNull String typeName, @NotNull String expectedSqlName) {
        PostgreDataType dataType = testDataSource.getLocalDataType(typeName);
        Assertions.assertNotNull(dataType, "Type '" + typeName + "' not found");
        Assertions.assertEquals(expectedSqlName, dataType.getFullyQualifiedName(DBPEvaluationContext.DDL));
    }
}
