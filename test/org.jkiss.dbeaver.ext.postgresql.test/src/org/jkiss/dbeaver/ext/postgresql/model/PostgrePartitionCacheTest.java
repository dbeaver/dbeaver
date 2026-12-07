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
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSForeignKeyModifyRule;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class PostgrePartitionCacheTest extends DBeaverUnitTest {

    private static final String CHILD_NAME = "child";
    private PostgreSchema schema;
    private PostgreSchema.TableCache cache;
    private PostgreTableBase loaded;

    @BeforeEach
    public void setUp() throws Exception {
        PostgreDataSource dataSource = new PostgreDataSource(configureTestContainer("postgresql"), "PG Test", "postgres");
        PostgreRole user = new PostgreRole(null, "tester", "test", true);
        PostgreDatabase database = dataSource.createDatabaseImpl(monitor, "testdb", user, null, null, null);
        schema = new PostgreSchema(database, "test_schema", user);
        cache = schema.new TableCache() {
            @Nullable
            @Override
            protected PostgreTableBase reloadObject(
                @NotNull DBRProgressMonitor monitor,
                @NotNull PostgreTableContainer owner,
                @Nullable PostgreTableBase object,
                @Nullable String name
            ) {
                assertEquals(CHILD_NAME, name);
                return loaded;
            }
        };
    }

    @Test
    public void reloadsRecreatedPartitionWithTheSameName() throws Exception {
        PostgreTableBase stale = new PostgreTablePartition(schema, tableRow(100));
        loaded = new PostgreTablePartition(schema, tableRow(101));
        cache.setCache(new ArrayList<>(List.of(stale)));

        assertSame(loaded, cache.getInheritanceTable(monitor, CHILD_NAME, 101, true));
        assertSame(loaded, cache.getCachedObject(CHILD_NAME));
        assertEquals(List.of(loaded), cache.getCachedObjects());
        assertTrue(cache.isFullyCached());
    }

    @Test
    public void reloadsAttachedPartitionWithTheSameOid() throws Exception {
        cache.cacheObject(new PostgreTableRegular(schema, tableRow(100)));
        loaded = new PostgreTablePartition(schema, tableRow(100));

        assertSame(loaded, cache.getInheritanceTable(monitor, CHILD_NAME, 100, true));
        assertSame(loaded, cache.getCachedObject(CHILD_NAME));
        assertFalse(cache.isFullyCached());
    }

    @Test
    public void reusesPartitionWhenTheInheritanceQueryHasNoPartitionFlag() throws Exception {
        PostgreTableBase partition = new PostgreTablePartition(schema, tableRow(100));
        cache.setCache(new ArrayList<>(List.of(partition)));

        assertSame(partition, cache.getInheritanceTable(monitor, CHILD_NAME, 100, null));
        assertSame(partition, cache.getCachedObject(CHILD_NAME));
    }

    @Test
    public void replacesTheOldNameOfARenamedPartition() throws Exception {
        PostgreTableBase oldName = new PostgreTablePartition(schema, tableRow(100));
        oldName.setName("old_child");
        loaded = new PostgreTablePartition(schema, tableRow(100));
        cache.setCache(new ArrayList<>(List.of(oldName)));

        assertSame(loaded, cache.getInheritanceTable(monitor, CHILD_NAME, 100, true));
        assertEquals(List.of(loaded), cache.getCachedObjects());
        assertNull(cache.getCachedObject("old_child"));
    }

    @Test
    public void invalidatesCachedForeignKeysInAnotherSchema() throws Exception {
        PostgreTableBase stale = new PostgreTableRegular(schema, tableRow(100));
        loaded = new PostgreTablePartition(schema, tableRow(100));
        cache.setCache(new ArrayList<>(List.of(stale)));
        PostgreTableConstraint primaryKey = new PostgreTableConstraint(stale, "child_pk", DBSEntityConstraintType.PRIMARY_KEY);
        schema.getConstraintCache().setCache(new ArrayList<>(List.of(primaryKey)));

        PostgreDatabase database = schema.getDatabase();
        PostgreSchema referencingSchema = new PostgreSchema(database, "referencing_schema");
        database.schemaCache.cacheObject(referencingSchema);
        PostgreTableRegular referencingTable = new PostgreTableRegular(referencingSchema);
        PostgreTableForeignKey foreignKey = new PostgreTableForeignKey(
            referencingTable, primaryKey, DBSForeignKeyModifyRule.NO_ACTION, DBSForeignKeyModifyRule.NO_ACTION);
        PostgreSchema.ConstraintCache referencingCache = referencingSchema.getConstraintCache();
        referencingCache.setCache(new ArrayList<>(List.of(foreignKey)));

        assertSame(loaded, cache.getInheritanceTable(monitor, CHILD_NAME, 100, true));
        assertFalse(referencingCache.isFullyCached());
        assertTrue(referencingCache.getCachedObjects(null).isEmpty());
        assertFalse(schema.getConstraintCache().isFullyCached());
    }

    @Test
    public void keepsCachedLeafPartitionsLinkedToTheCurrentParent() throws Exception {
        PostgreTableRegular originalParent = new PostgreTableRegular(schema, tableRow(100));
        PostgreTableRegular attachedParent = new PostgreTableRegular(schema, tableRow(100));
        attachedParent.setPartition(true);
        loaded = attachedParent;
        cache.setCache(new ArrayList<>(List.of(originalParent)));

        PostgreDatabase database = schema.getDatabase();
        PostgreSchema leafSchema = new PostgreSchema(database, "leaf_schema");
        database.schemaCache.cacheObject(leafSchema);
        PostgreTablePartition leaf = new PostgreTablePartition(leafSchema, tableRow(101));
        leaf.setName("leaf_partition");
        leafSchema.getTableCache().cacheObject(leaf);
        leaf.addSuperTableInheritance(originalParent, 1);
        leaf.resolveParentTable(monitor);
        assertSame(originalParent, leaf.getStructuralParent());

        assertSame(attachedParent, cache.getInheritanceTable(monitor, CHILD_NAME, 100, true));
        assertSame(attachedParent, leaf.getSuperInheritance(monitor).getFirst().getAssociatedEntity());
        assertSame(attachedParent, leaf.getStructuralParent());

        loaded = new PostgreTablePartition(schema, tableRow(102));
        assertSame(loaded, cache.getInheritanceTable(monitor, CHILD_NAME, 102, true));
        assertNull(leaf.getSuperInheritance(null));
        assertSame(leafSchema, leaf.getStructuralParent());
    }

    @Test
    public void preservesCacheWhenTheReloadedOidDoesNotMatch() throws Exception {
        PostgreTableBase stale = new PostgreTablePartition(schema, tableRow(100));
        loaded = new PostgreTablePartition(schema, tableRow(102));
        cache.setCache(new ArrayList<>(List.of(stale)));

        assertNull(cache.getInheritanceTable(monitor, CHILD_NAME, 101, true));
        assertSame(stale, cache.getCachedObject(CHILD_NAME));
        assertTrue(cache.isFullyCached());
    }

    @NotNull
    private ResultSet tableRow(long oid) throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getString("relname")).thenReturn(CHILD_NAME);
        when(resultSet.getLong("oid")).thenReturn(oid);
        return resultSet;
    }
}
