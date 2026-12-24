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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndexColumn;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.cache.JDBCCompositeCache;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class FireBirdIndexCache
    extends JDBCCompositeCache<GenericStructContainer, FireBirdTable, GenericTableIndex, GenericTableIndexColumn> {

    FireBirdIndexCache(@NotNull TableCache tableCache) {
        super(tableCache, FireBirdTable.class, "RDB$RELATION_NAME", "RDB$INDEX_NAME");
    }

    @NotNull
    @Override
    protected JDBCPreparedStatement prepareObjectsStatement(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @Nullable FireBirdTable forParent
    ) throws SQLException {
        // The driver's getIndexInfo() omits inactive flags, expressions and partial index conditions.
        boolean partialIndexes = session.getDataSource().isServerVersionAtLeast(5, 0);
        String sql = "SELECT I.RDB$RELATION_NAME, I.RDB$INDEX_NAME, I.RDB$UNIQUE_FLAG, I.RDB$INDEX_TYPE,\n" +
            "I.RDB$INDEX_INACTIVE, I.RDB$STATISTICS, I.RDB$EXPRESSION_SOURCE, I.RDB$DESCRIPTION,\n" +
            (partialIndexes ? "I.RDB$CONDITION_SOURCE, " : "") + "S.RDB$FIELD_POSITION, S.RDB$FIELD_NAME\n" +
            "FROM RDB$INDICES I\n" +
            "LEFT JOIN RDB$INDEX_SEGMENTS S ON S.RDB$INDEX_NAME = I.RDB$INDEX_NAME\n" +
            (forParent == null ? "" : "WHERE I.RDB$RELATION_NAME = ?\n") +
            "ORDER BY I.RDB$RELATION_NAME, I.RDB$INDEX_NAME, S.RDB$FIELD_POSITION";
        JDBCPreparedStatement statement = session.prepareStatement(sql);
        if (forParent != null) {
            statement.setString(1, forParent.getName());
        }
        return statement;
    }

    @Nullable
    @Override
    protected FireBirdTableIndex fetchObject(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @NotNull FireBirdTable parent,
        @NotNull String indexName,
        @NotNull JDBCResultSet result
    ) {
        String expression = FireBirdTableIndex.extractExpression(JDBCUtils.safeGetString(result, "RDB$EXPRESSION_SOURCE"));
        if (CommonUtils.isEmpty(expression) && CommonUtils.isEmpty(JDBCUtils.safeGetStringTrimmed(result, "RDB$FIELD_NAME"))) {
            return null;
        }
        boolean nonUnique = JDBCUtils.safeGetInt(result, "RDB$UNIQUE_FLAG") != 1;
        FireBirdTableIndex index = new FireBirdTableIndex(parent, nonUnique, indexName, true);
        index.setDescending(JDBCUtils.safeGetInt(result, "RDB$INDEX_TYPE") == 1);
        index.setInactive(JDBCUtils.safeGetInt(result, "RDB$INDEX_INACTIVE") != 0);
        index.setSelectivity(JDBCUtils.safeGetDouble(result, "RDB$STATISTICS"));
        index.setExpression(expression);
        if (session.getDataSource().isServerVersionAtLeast(5, 0)) {
            index.setCondition(FireBirdTableIndex.extractCondition(JDBCUtils.safeGetString(result, "RDB$CONDITION_SOURCE")));
        }
        index.setDescription(JDBCUtils.safeGetString(result, "RDB$DESCRIPTION"));
        return index;
    }

    @Override
    protected boolean isEmptyObjectRowsAllowed() {
        // COMPUTED BY indexes have an expression instead of rows in RDB$INDEX_SEGMENTS.
        return true;
    }

    @Nullable
    @Override
    protected GenericTableIndexColumn[] fetchObjectRow(
        @NotNull JDBCSession session,
        @NotNull FireBirdTable parent,
        @NotNull GenericTableIndex index,
        @NotNull JDBCResultSet result
    ) throws DBException {
        String name = JDBCUtils.safeGetStringTrimmed(result, "RDB$FIELD_NAME");
        if (CommonUtils.isEmpty(name)) {
            return null;
        }
        GenericTableColumn column = parent.getAttribute(session.getProgressMonitor(), name);
        if (column == null) {
            return null;
        }
        int position = JDBCUtils.safeGetInt(result, "RDB$FIELD_POSITION") + 1;
        return new GenericTableIndexColumn[] {
            new GenericTableIndexColumn(index, column, position, !((FireBirdTableIndex) index).isDescending())
        };
    }

    @Override
    protected void cacheChildren(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericTableIndex index,
        @NotNull List<GenericTableIndexColumn> rows
    ) {
        index.setColumns(rows);
    }

    @Override
    protected void loadObjects(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericStructContainer owner,
        @Nullable FireBirdTable forParent
    ) throws DBException {
        if (forParent != null) {
            // Loading columns inside fetchObjectRow can close the active Jaybird index result set.
            owner.getTableCache().loadChildren(monitor, owner, forParent);
        }
        super.loadObjects(monitor, owner, forParent);
        // A bulk query that finds no new rows leaves the global list incomplete.
        // Rebuild it from the per-table entries, including indexes loaded individually.
        if (forParent == null && !isFullyCached() && !monitor.isCanceled() && !monitor.isForceCacheUsage()) {
            setCache(new ArrayList<>(getCachedObjects(null)));
        }
    }

    @Override
    public void clearObjectCache(@NotNull FireBirdTable table) {
        super.clearObjectCache(table);
        setFullCache(false);
    }
}
