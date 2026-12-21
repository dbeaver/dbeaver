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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.postgresql.PostgreTestUtils;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPReferentialIntegrityController;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSForeignKeyModifyRule;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.ResultSet;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class PostgreTablePartitionTest extends DBeaverUnitTest {

    private PostgreSchema testSchema;
    private PostgreTableRegular parentTable;

    @BeforeEach
    public void setUp() throws Exception {
        DBPDataSourceContainer dataSourceContainer = configureTestContainer("postgresql");
        PostgreDataSource testDataSource = new PostgreDataSource(dataSourceContainer, "PG Test", "postgres") {
            @Override
            public boolean isServerVersionAtLeast(int major, int minor) {
                return true;
            }
        };
        PostgreRole testUser = new PostgreRole(null, "tester", "test", true);
        PostgreDatabase testDatabase = testDataSource.createDatabaseImpl(monitor, "testdb", testUser, null, null, null);
        testSchema = new PostgreSchema(testDatabase, "test_schema", testUser);
        parentTable = new PostgreTableRegular(testSchema);
        parentTable.setName("measurements");
    }

    @Test
    public void structuralParentIsSchemaUntilParentTableIsKnown() {
        PostgreTablePartition partition = createSchemaPartition("measurements_2026");

        Assertions.assertSame(testSchema, partition.getStructuralParent());
        assertPathEndsWith(DBUtils.getObjectPath(partition, true), testSchema, partition);
    }

    @Test
    public void resolvedPartitionIsPlacedUnderParentTable() throws DBException {
        PostgreTablePartition partition = createSchemaPartition("measurements_2026");
        partition.addSuperTableInheritance(parentTable, 1);

        partition.resolveParentTable(monitor);

        Assertions.assertSame(parentTable, partition.getParentTable());
        Assertions.assertFalse(partition.isSubPartition());
        Assertions.assertSame(parentTable, partition.getStructuralParent());
        assertPathEndsWith(DBUtils.getObjectPath(partition, true), testSchema, parentTable, partition);
        assertPathEndsWith(DBUtils.getObjectPath(partition, false), testSchema, parentTable);
    }

    @Test
    public void resolvedSubPartitionIsPlacedUnderWholeParentChain() throws DBException {
        PostgreTablePartition partition = createSchemaPartition("measurements_2026");
        partition.addSuperTableInheritance(parentTable, 1);
        PostgreTablePartition subPartition = createSchemaPartition("measurements_2026_01");
        subPartition.addSuperTableInheritance(partition, 1);

        subPartition.resolveParentTable(monitor);

        Assertions.assertTrue(subPartition.isSubPartition());
        Assertions.assertSame(partition, subPartition.getPartitionParent());
        Assertions.assertSame(parentTable, partition.getParentTable());
        assertPathEndsWith(DBUtils.getObjectPath(subPartition, true), testSchema, parentTable, partition, subPartition);
    }

    @Test
    public void partitionedPartitionRetainsItsBoundAndKey() throws Exception {
        PostgreDatabase database = testSchema.getDatabase();
        ResultSet tablespaceRow = Mockito.mock(ResultSet.class);
        Mockito.when(tablespaceRow.getLong("oid")).thenReturn(12345L);
        Mockito.when(tablespaceRow.getString("spcname")).thenReturn("Measurement Data");
        PostgreTablespace tablespace = new PostgreTablespace(database, tablespaceRow);
        database.getTablespaceCache().setCache(List.of(tablespace));

        JDBCResultSet row = Mockito.mock(JDBCResultSet.class);
        Mockito.when(row.getString("relname")).thenReturn("measurements_1_10");
        Mockito.when(row.getString("relkind")).thenReturn("p");
        Mockito.when(row.getString("relpersistence")).thenReturn("p");
        Mockito.when(row.getLong("reltablespace")).thenReturn(tablespace.getObjectId());
        Mockito.when(row.getBoolean("relispartition")).thenReturn(true);
        Mockito.when(row.getString("partition_expr")).thenReturn("FOR VALUES FROM (1) TO (10)");
        Mockito.when(row.getString("partition_key")).thenReturn("HASH (id)");

        PostgreTableBase table = testSchema.getTableCache().fetchObject(Mockito.mock(JDBCSession.class), testSchema, row);

        PostgreTablePartition partition = Assertions.assertInstanceOf(PostgreTablePartition.class, table);
        Assertions.assertEquals("FOR VALUES FROM (1) TO (10)", partition.getPartitionExpression());
        Assertions.assertEquals("HASH (id)", partition.getPartitionKey());
        Assertions.assertTrue(partition.hasPartitions());
        var controller = Assertions.assertInstanceOf(DBPReferentialIntegrityController.class, partition);
        Assertions.assertEquals("ALTER TABLE ? DISABLE TRIGGER ALL", controller.getChangeReferentialIntegrityStatement(monitor, false));
        Assertions.assertEquals("ALTER TABLE ? ENABLE TRIGGER ALL", controller.getChangeReferentialIntegrityStatement(monitor, true));

        partition.addSuperTableInheritance(parentTable, 1);
        String ddl = partition.getObjectDefinitionText(monitor, Map.of());
        Assertions.assertEquals(
            "CREATE TABLE test_schema.measurements_1_10 PARTITION OF test_schema.measurements " +
            "FOR VALUES FROM (1) TO (10) PARTITION BY HASH (id) TABLESPACE \"Measurement Data\";",
            ddl.replaceAll("\\s+", " ").replace(" ;", ";").trim()
        );
    }

    @Test
    public void partitionedPartitionIncludesOnlyLocalForeignKeys() throws Exception {
        JDBCResultSet row = Mockito.mock(JDBCResultSet.class);
        Mockito.when(row.getString("partition_key")).thenReturn("HASH (id)");
        Mockito.when(row.getString("partition_expr")).thenReturn("DEFAULT");
        Mockito.when(row.getString("relpersistence")).thenReturn("p");
        PostgreTablePartition partition = new PostgreTablePartition(testSchema, row);
        partition.setName("measurements_default");
        partition.addSuperTableInheritance(parentTable, 1);

        PostgreTableRegular lookup = new PostgreTableRegular(testSchema);
        lookup.setName("lookup");
        PostgreTableColumn id = PostgreTestUtils.addColumn(lookup, "id", "int4", 1);
        PostgreTableConstraint pk = new PostgreTableConstraint(lookup, "lookup_pk", DBSEntityConstraintType.PRIMARY_KEY);
        pk.addAttributeReference(id);
        var rule = DBSForeignKeyModifyRule.NO_ACTION;
        PostgreTableForeignKey local = new PostgreTableForeignKey(partition, pk, rule, rule);
        local.setName("local_fk");
        local.addColumn(new PostgreTableForeignKeyColumn(local, PostgreTestUtils.addColumn(partition, "id", "int4", 1), 1, id));
        PostgreTableForeignKey inherited = new PostgreTableForeignKey(partition, pk, rule, rule) {
            @Override
            public boolean isInherited() {
                return true;
            }
        };
        inherited.setName("inherited_fk");
        testSchema.getConstraintCache().setCache(List.of(local, inherited));

        String ddl = partition.getObjectDefinitionText(monitor, Map.of());
        Assertions.assertTrue(ddl.contains("CONSTRAINT local_fk FOREIGN KEY (id) REFERENCES test_schema.lookup(id)"), ddl);
        Assertions.assertFalse(ddl.contains("inherited_fk"));
        Assertions.assertFalse(partition.getObjectDefinitionText(monitor, Map.of(DBPScriptObject.OPTION_DDL_SKIP_FOREIGN_KEYS, true))
            .contains("local_fk"));
    }

    @Test
    public void rootPartitionedTableRemainsRegular() throws Exception {
        JDBCResultSet row = Mockito.mock(JDBCResultSet.class);
        Mockito.when(row.getString("relkind")).thenReturn("p");
        Mockito.when(row.getBoolean("relispartition")).thenReturn(false);

        PostgreTableBase table = testSchema.getTableCache().fetchObject(Mockito.mock(JDBCSession.class), testSchema, row);

        Assertions.assertInstanceOf(PostgreTableRegular.class, table);
    }

    @NotNull
    private PostgreTablePartition createSchemaPartition(@NotNull String name) {
        PostgreTablePartition partition = new PostgreTablePartition(testSchema, Mockito.mock(ResultSet.class));
        partition.setName(name);
        return partition;
    }

    private static void assertPathEndsWith(DBSObject[] path, DBSObject... expectedTail) {
        Assertions.assertTrue(path.length >= expectedTail.length, () -> "Path too short: " + Arrays.toString(path));
        DBSObject[] tail = Arrays.copyOfRange(path, path.length - expectedTail.length, path.length);
        Assertions.assertArrayEquals(expectedTail, tail, () -> "Unexpected path: " + Arrays.toString(path));
    }
}
