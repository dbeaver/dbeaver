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
package org.jkiss.dbeaver.ext.doris.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndexColumn;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.cache.JDBCCompositeCache;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Doris Database - represents a database/schema within a Doris catalog.
 */
public class DorisDatabase extends GenericSchema {

    private static final String COL_INDEX_NAME = "Key_name"; //$NON-NLS-1$
    private static final String COL_INDEX_COLUMN_NAME = "Column_name"; //$NON-NLS-1$
    private static final String COL_INDEX_TYPE = "Index_type"; //$NON-NLS-1$
    private static final String COL_INDEX_COMMENT = "Comment"; //$NON-NLS-1$

    // Shared by the table and database Indexes views and by the index editor
    private final DorisIndexCache dorisIndexCache;

    public DorisDatabase(
        @NotNull DorisDataSource dataSource,
        @Nullable DorisCatalog catalog,
        @NotNull String schemaName
    ) {
        super(dataSource, catalog, schemaName);
        this.dorisIndexCache = new DorisIndexCache(getTableCache());
    }

    @NotNull
    public JDBCCompositeCache<GenericStructContainer, DorisTable, GenericTableIndex, GenericTableIndexColumn> getDorisIndexCache() {
        return dorisIndexCache;
    }

    @NotNull
    @Override
    public Collection<GenericTableIndex> getIndexes(@NotNull DBRProgressMonitor monitor) throws DBException {
        // SHOW INDEX works for a single table only, so the list is collected table by table
        List<GenericTableIndex> indexes = new ArrayList<>();
        for (DorisTable table : getTables(monitor)) {
            if (monitor.isCanceled()) {
                break;
            }
            indexes.addAll(CommonUtils.safeCollection(table.getIndexes(monitor)));
        }
        return indexes;
    }

    @Override
    public synchronized DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        dorisIndexCache.clearCache();
        return super.refreshObject(monitor);
    }

    @NotNull
    @Override
    public DorisDataSource getDataSource() {
        return (DorisDataSource) super.getDataSource();
    }

    @Nullable
    @Override
    public DorisCatalog getCatalog() {
        return (DorisCatalog) super.getCatalog();
    }

    @NotNull
    @Override
    public Class<? extends DBSEntity> getPrimaryChildType(@Nullable DBRProgressMonitor monitor) throws DBException {
        return DorisTable.class;
    }

    @NotNull
    public List<DorisTable> getTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        return getTableCache().getTypedObjects(monitor, this, DorisTable.class);
    }

    @NotNull
    public List<DorisView> getViews(@NotNull DBRProgressMonitor monitor) throws DBException {
        return getTableCache().getTypedObjects(monitor, this, DorisView.class);
    }

    private static class DorisIndexCache
        extends JDBCCompositeCache<GenericStructContainer, DorisTable, GenericTableIndex, GenericTableIndexColumn> {

        DorisIndexCache(@NotNull TableCache tableCache) {
            super(tableCache, DorisTable.class, "Table", COL_INDEX_NAME);
        }

        @NotNull
        @Override
        protected JDBCStatement prepareObjectsStatement(
            @NotNull JDBCSession session,
            @NotNull GenericStructContainer owner,
            @Nullable DorisTable forParent
        ) throws SQLException {
            if (forParent == null) {
                throw new SQLException("Doris indexes can be read for a single table only");
            }
            return session.prepareStatement(
                "SHOW INDEX FROM " + forParent.getFullyQualifiedName(DBPEvaluationContext.DDL)); //$NON-NLS-1$
        }

        @NotNull
        @Override
        protected GenericTableIndex fetchObject(
            @NotNull JDBCSession session,
            @NotNull GenericStructContainer owner,
            @NotNull DorisTable parent,
            @NotNull String indexName,
            @NotNull JDBCResultSet dbResult
        ) {
            String type = CommonUtils.notEmpty(JDBCUtils.safeGetString(dbResult, COL_INDEX_TYPE));
            // SHOW INDEX leaves Non_unique empty, so it must not be read:
            // a unique index could be used to identify rows in the data editor
            return new DorisIndex(
                parent,
                indexName,
                new DBSIndexType(type, type),
                JDBCUtils.safeGetString(dbResult, COL_INDEX_COMMENT),
                true);
        }

        @Nullable
        @Override
        protected GenericTableIndexColumn[] fetchObjectRow(
            @NotNull JDBCSession session,
            @NotNull DorisTable parent,
            @NotNull GenericTableIndex index,
            @NotNull JDBCResultSet dbResult
        ) throws DBException {
            String columnName = JDBCUtils.safeGetString(dbResult, COL_INDEX_COLUMN_NAME);
            if (columnName == null) {
                return null;
            }
            GenericTableColumn column = parent.getAttribute(session.getProgressMonitor(), columnName);
            if (column == null) {
                return null;
            }
            return new GenericTableIndexColumn[] { new GenericTableIndexColumn(index, column, 1, true) };
        }

        @Override
        protected void cacheChildren(
            @NotNull DBRProgressMonitor monitor,
            @NotNull GenericTableIndex index,
            @NotNull List<GenericTableIndexColumn> columns
        ) {
            index.setColumns(columns);
        }
    }
}
