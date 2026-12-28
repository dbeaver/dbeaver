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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.dbeaver.ext.firebird.edit.FireBirdIndexManager;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.IndexCache;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

public class FireBirdIndexCacheTest extends DBeaverUnitTest {

    @Test
    public void bulkLoadPopulatesTableCachesAndKeepsExpressionIndexes() throws Exception {
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdDataSource source = Mockito.mock(FireBirdDataSource.class);
        TableCache tables = Mockito.mock(TableCache.class);
        FireBirdIndexCache cache = new FireBirdIndexCache(tables);
        IndexCache genericCache = Mockito.mock(IndexCache.class);
        Mockito.when(source.getDataSource()).thenReturn(source);
        Mockito.when(source.getSQLDialect()).thenReturn(new FireBirdSQLDialect());
        Mockito.when(source.getMetaModel()).thenReturn(new FireBirdMetaModel());
        Mockito.when(source.getTableCache()).thenReturn(tables);
        Mockito.when(source.getFireBirdIndexCache()).thenReturn(cache);
        Mockito.when(source.getIndexCache()).thenReturn(genericCache);
        Mockito.when(source.getIndexes(monitor)).thenCallRealMethod();
        Mockito.doCallRealMethod().when(source).cacheStructure(monitor, DBSObjectContainer.STRUCT_ASSOCIATIONS);
        Mockito.when(source.isServerVersionAtLeast(5, 0)).thenReturn(true);
        FireBirdTable first = new FireBirdTable(source, "T1", "TABLE", null);
        FireBirdTable second = new FireBirdTable(source, "T2", "TABLE", null);
        FireBirdTable empty = new FireBirdTable(source, "T3", "TABLE", null);
        for (FireBirdTable table : List.of(first, second, empty)) {
            table.setPersisted(true);
        }
        Mockito.when(tables.getTypedObjects(monitor, source, FireBirdTable.class)).thenReturn(List.of(first, second, empty));
        Mockito.when(tables.getObject(monitor, source, "T1", FireBirdTable.class)).thenReturn(first);
        Mockito.when(tables.getObject(monitor, source, "T2", FireBirdTable.class)).thenReturn(second);
        GenericTableColumn column = Mockito.mock(GenericTableColumn.class);
        Mockito.when(tables.getChild(monitor, source, first, "NAME")).thenReturn(column);
        GenericTableColumn quantity = Mockito.mock(GenericTableColumn.class);
        Mockito.when(tables.getChild(monitor, source, first, "QTY")).thenReturn(quantity);

        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.getDataSource()).thenReturn(source);
        Mockito.when(session.getProgressMonitor()).thenReturn(monitor);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);
        Mockito.when(statement.getResultSet()).thenReturn(result);
        Mockito.when(result.next()).thenReturn(true, true, true, false);
        Mockito.when(result.getString("RDB$RELATION_NAME")).thenReturn("T1   ", "T1   ", "T2   ");
        Mockito.when(result.getString("RDB$INDEX_NAME")).thenReturn("IX_PAIR   ", "IX_PAIR   ", "IX_UPPER   ");
        Mockito.when(result.getString("RDB$FIELD_NAME")).thenReturn("NAME   ", "NAME   ", "QTY   ", null);
        Mockito.when(result.getInt("RDB$FIELD_POSITION")).thenReturn(0, 1);
        Mockito.when(result.getInt("RDB$UNIQUE_FLAG")).thenReturn(1, 0);
        Mockito.when(result.getInt("RDB$INDEX_TYPE")).thenReturn(1);
        Mockito.when(result.getInt("RDB$INDEX_INACTIVE")).thenReturn(1);
        Mockito.when(result.getDouble("RDB$STATISTICS")).thenReturn(0.25);
        Mockito.when(result.getString("RDB$EXPRESSION_SOURCE")).thenReturn(null, "(UPPER(NAME))");
        Mockito.when(result.getString("RDB$CONDITION_SOURCE")).thenReturn("WHERE QTY > 0");
        Mockito.when(result.getString("RDB$DESCRIPTION")).thenReturn("Name lookup");

        // JDBCCompositeCache normally skips all metadata reads in unit test mode.
        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
             var utils = Mockito.mockStatic(DBUtils.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            utils.when(() -> DBUtils.openMetaSession(Mockito.eq(monitor), Mockito.any(DBSObject.class), Mockito.anyString()))
                .thenReturn(session);
            source.cacheStructure(monitor, DBSObjectContainer.STRUCT_ASSOCIATIONS);
            List<GenericTableIndex> indexes = source.getIndexes(monitor);
            Assertions.assertEquals(2, indexes.size());
            Mockito.verify(genericCache).setCache(indexes);
            GenericTableIndex regular = first.getIndexes(monitor).getFirst();
            Assertions.assertSame(indexes.getFirst(), regular);
            Assertions.assertTrue(regular.isUnique());
            Assertions.assertEquals(2, regular.getAttributeReferences(monitor).size());
            Assertions.assertSame(column, regular.getAttributeReferences(monitor).getFirst().getTableColumn());
            Assertions.assertSame(quantity, regular.getAttributeReferences(monitor).getLast().getTableColumn());
            Assertions.assertFalse(regular.getAttributeReferences(monitor).getFirst().isAscending());
            Assertions.assertEquals(1, regular.getAttributeReferences(monitor).getFirst().getOrdinalPosition());
            FireBirdTableIndex index = (FireBirdTableIndex) second.getIndexes(monitor).getFirst();
            Assertions.assertSame(indexes.getLast(), index);
            Assertions.assertSame(cache, new FireBirdIndexManager().getObjectsCache(index));
            Assertions.assertEquals("IX_UPPER", index.getName());
            Assertions.assertTrue(index.isDescending());
            Assertions.assertTrue(index.isInactive());
            Assertions.assertEquals(0.25, index.getSelectivity());
            Assertions.assertEquals("UPPER(NAME)", index.getExpression());
            Assertions.assertEquals("QTY > 0", index.getCondition());
            Assertions.assertEquals("Name lookup", index.getDescription());
            Assertions.assertFalse(index.isUnique());
            Assertions.assertTrue(index.getAttributeReferences(monitor).isEmpty());
            Assertions.assertTrue(empty.getIndexes(monitor).isEmpty());
            Mockito.verify(session).prepareStatement(Mockito.argThat(sql -> sql.contains("RDB$CONDITION_SOURCE") && !sql.contains("?")));
            Mockito.verify(statement).executeStatement();
            cache.clearObjectCache(second);
            Assertions.assertFalse(cache.isFullyCached());
            Assertions.assertSame(regular, first.getIndexes(monitor).getFirst());
            Assertions.assertEquals(List.of(regular), source.getIndexes(monitor));
            Assertions.assertTrue(second.getIndexes(monitor).isEmpty());
            Assertions.assertEquals(List.of(regular), source.getIndexes(monitor));
            Mockito.verify(statement, Mockito.times(2)).executeStatement();

            // Read an index per table first. The bulk query only encounters cached indexes.
            cache.clearCache();
            Mockito.clearInvocations(tables);
            Mockito.when(result.next()).thenReturn(true, false, true, false);
            Mockito.when(result.getString("RDB$RELATION_NAME")).thenReturn("T2");
            FireBirdTableIndex existing = (FireBirdTableIndex) second.getIndexes(monitor).getFirst();
            var order = Mockito.inOrder(tables, statement);
            order.verify(tables).loadChildren(monitor, source, second);
            order.verify(statement).executeStatement();
            Assertions.assertEquals(List.of(existing), source.getIndexes(monitor));
            Assertions.assertTrue(cache.isFullyCached());
            Assertions.assertSame(existing, cache.getCachedObject("IX_UPPER"));
            // Editing a new index name rebuilds the cache from the global list.
            FireBirdTableIndex created = new FireBirdTableIndex(second, true, "IX_NEW", false);
            cache.cacheObject(created);
            created.setName("IX_RENAMED");
            cache.setCache(new ArrayList<>(cache.getCachedObjects()));
            Assertions.assertEquals(List.of(existing, created), second.getIndexes(monitor));
            Assertions.assertSame(created, cache.getCachedObject("IX_RENAMED"));
            Assertions.assertTrue(empty.getIndexes(monitor).isEmpty());
            Mockito.verify(statement, Mockito.times(4)).executeStatement();
        }
    }

    @Test
    public void singleTableBeforeFirebirdFiveDoesNotReadCondition() throws Exception {
        FireBirdIndexCache cache = new FireBirdIndexCache(Mockito.mock(TableCache.class));
        FireBirdDataSource source = Mockito.mock(FireBirdDataSource.class);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        FireBirdTable table = Mockito.mock(FireBirdTable.class);
        Mockito.when(table.getName()).thenReturn("T1");
        Mockito.when(session.getDataSource()).thenReturn(source);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);
        cache.prepareObjectsStatement(session, source, table);
        Mockito.verify(session).prepareStatement(Mockito.argThat(sql -> sql.contains("WHERE I.RDB$RELATION_NAME = ?")
            && !sql.contains("RDB$CONDITION_SOURCE")));
        Mockito.verify(statement).setString(1, "T1");
        Assertions.assertNull(cache.fetchObject(session, source, table, "IX_MISSING", result));
        Mockito.when(result.getString("RDB$EXPRESSION_SOURCE")).thenReturn("(UPPER(NAME))");
        FireBirdTableIndex index = cache.fetchObject(session, source, table, "IX_NAME", result);
        Assertions.assertNotNull(index);
        Assertions.assertNull(index.getCondition());
        Mockito.verify(result, Mockito.never()).getString("RDB$CONDITION_SOURCE");
    }
}
