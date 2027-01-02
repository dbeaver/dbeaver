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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.model.ConstraintKeysCache;
import org.jkiss.dbeaver.ext.generic.model.ForeignKeysCache;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.IndexCache;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.edit.DBEObjectMaker;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.edit.TestCommandContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;

/**
 * Firebird pads object names with trailing spaces. Leading spaces are part of the name:
 * {@code " TEST"} and {@code TEST} are different tables.
 */
public class FireBirdPaddedTableNameTest extends DBeaverUnitTest {

    @Test
    public void listsOpensAndDropsTableWithLeadingSpace() throws Exception {
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdDataSource source = mockDataSource();
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(result.getString("RDB$RELATION_NAME")).thenReturn(" TEST_DGR     ");

        GenericTableBase table = new FireBirdMetaModel()
            .createTableImpl(Mockito.mock(JDBCSession.class), source, null, result);

        Assertions.assertEquals(" TEST_DGR", table.getName());
        Assertions.assertEquals("\" TEST_DGR\"", table.getFullyQualifiedName(DBPEvaluationContext.DML));

        table.setPersisted(true);
        DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(context.getDataSource()).thenReturn(source);
        TestCommandContext commandContext = new TestCommandContext(context, false);
        @SuppressWarnings("unchecked")
        DBEObjectMaker<GenericTableBase, ?> maker = DBWorkbench.getPlatform().getEditorsRegistry()
            .getObjectManager(FireBirdTable.class, DBEObjectMaker.class);
        maker.deleteObject(commandContext, table, Collections.emptyMap());
        List<DBEPersistAction> actions = DBExecUtils.getActionsListFromCommandContext(
            monitor, commandContext, context, Collections.emptyMap(), null);

        Assertions.assertEquals(1, actions.size());
        Assertions.assertEquals("DROP TABLE \" TEST_DGR\"", actions.getFirst().getScript());
    }

    @Test
    public void readsBothTablesOneByOneBeforeBulkLoading() throws Exception {
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdDataSource source = mockDataSource();
        FireBirdTable plain = newTable(source, "TEST_DGR");
        FireBirdTable spaced = newTable(source, " TEST_DGR");
        FireBirdTable other = newTable(source, "OTHER");
        TableCache tables = source.getTableCache();
        Mockito.when(tables.getAllObjects(monitor, source)).thenReturn(List.of(plain, spaced, other));
        ConstraintKeysCache constraints = Mockito.mock(ConstraintKeysCache.class);
        ForeignKeysCache foreignKeys = Mockito.mock(ForeignKeysCache.class);
        FireBirdIndexCache indexes = Mockito.mock(FireBirdIndexCache.class);
        Mockito.when(source.getConstraintKeysCache()).thenReturn(constraints);
        Mockito.when(source.getForeignKeysCache()).thenReturn(foreignKeys);
        Mockito.when(source.getFireBirdIndexCache()).thenReturn(indexes);
        Mockito.when(source.getIndexCache()).thenReturn(Mockito.mock(IndexCache.class));
        int scope = DBSObjectContainer.STRUCT_ATTRIBUTES | DBSObjectContainer.STRUCT_ASSOCIATIONS;
        Mockito.doCallRealMethod().when(source).cacheStructure(monitor, scope);
        Mockito.when(source.getIndexes(monitor)).thenCallRealMethod();

        source.cacheStructure(monitor, scope);

        for (FireBirdTable table : List.of(plain, spaced)) {
            Mockito.verify(tables, Mockito.atLeastOnce()).getChildren(monitor, source, table);
            Mockito.verify(constraints).getObjects(monitor, source, table);
            Mockito.verify(foreignKeys).getObjects(monitor, source, table);
            Mockito.verify(indexes).getObjects(monitor, source, table);
        }
        Mockito.verify(tables, Mockito.never()).getChildren(monitor, source, other);
        Mockito.verify(constraints, Mockito.never()).getObjects(monitor, source, other);
    }

    @Test
    public void bulkIndexLoadDoesNotGiveOneTableTheIndexOfTheOther() throws Exception {
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdDataSource source = mockDataSource();
        FireBirdTable plain = newTable(source, "TEST_DGR");
        FireBirdTable spaced = newTable(source, " TEST_DGR");
        TableCache tables = source.getTableCache();
        Mockito.when(tables.getAllObjects(monitor, source)).thenReturn(List.of(plain, spaced));
        Mockito.when(tables.getTypedObjects(monitor, source, FireBirdTable.class)).thenReturn(List.of(plain, spaced));
        Mockito.when(tables.getObject(monitor, source, "TEST_DGR", FireBirdTable.class)).thenReturn(plain);
        FireBirdIndexCache cache = new FireBirdIndexCache(tables);
        Mockito.when(source.getFireBirdIndexCache()).thenReturn(cache);
        Mockito.when(source.getIndexes(monitor)).thenCallRealMethod();

        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.getDataSource()).thenReturn(source);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);
        Mockito.when(statement.getResultSet()).thenReturn(result);
        // one read for each table, then the bulk query
        Mockito.when(result.next()).thenReturn(true, false, true, false, true, true, false);
        Mockito.when(result.getString("RDB$RELATION_NAME")).thenReturn("TEST_DGR  ", " TEST_DGR ");
        Mockito.when(result.getString("RDB$INDEX_NAME")).thenReturn("IX_PLAIN", "IX_SPACED", "IX_PLAIN", "IX_SPACED");
        Mockito.when(result.getString("RDB$EXPRESSION_SOURCE")).thenReturn("(1)");

        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
             var utils = Mockito.mockStatic(DBUtils.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            utils.when(() -> DBUtils.openMetaSession(Mockito.eq(monitor), Mockito.any(DBSObject.class), Mockito.anyString()))
                .thenReturn(session);

            source.getIndexes(monitor);

            Assertions.assertEquals(List.of("IX_PLAIN"), indexNames(cache.getCachedObjects(plain)));
            Assertions.assertEquals(List.of("IX_SPACED"), indexNames(cache.getCachedObjects(spaced)));
        }
    }

    @NotNull
    private static List<String> indexNames(@NotNull List<GenericTableIndex> indexes) {
        return indexes.stream().map(GenericTableIndex::getName).toList();
    }

    @NotNull
    private static FireBirdTable newTable(@NotNull FireBirdDataSource source, @NotNull String name) {
        FireBirdTable table = new FireBirdTable(source, name, "TABLE", null);
        table.setPersisted(true);
        return table;
    }

    @NotNull
    private static FireBirdDataSource mockDataSource() {
        FireBirdDataSource source = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(source.getDataSource()).thenReturn(source);
        Mockito.when(source.getSQLDialect()).thenReturn(new FireBirdSQLDialect());
        Mockito.when(source.getMetaModel()).thenReturn(new FireBirdMetaModel());
        Mockito.when(source.getTableCache()).thenReturn(Mockito.mock(TableCache.class));
        return source;
    }
}
