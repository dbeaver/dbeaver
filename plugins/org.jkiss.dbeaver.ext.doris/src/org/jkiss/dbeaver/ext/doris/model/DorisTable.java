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
import org.jkiss.dbeaver.ext.doris.DorisUtils;
import org.jkiss.dbeaver.ext.generic.model.GenericCatalog;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndexColumn;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.cache.JDBCCompositeCache;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Doris Table - represents a table within a Doris database.
 */
public class DorisTable extends GenericTable {

    private static final String COL_CREATE_TABLE = "Create Table"; //$NON-NLS-1$
    private static final String COL_INDEX_NAME = "Key_name"; //$NON-NLS-1$
    private static final String COL_INDEX_COLUMN_NAME = "Column_name"; //$NON-NLS-1$
    private static final String COL_INDEX_TYPE = "Index_type"; //$NON-NLS-1$
    private static final String COL_INDEX_COMMENT = "Comment"; //$NON-NLS-1$

    private String ddl;
    private final DorisIndexCache indexCache;

    public DorisTable(
        @NotNull GenericStructContainer container,
        @Nullable String tableName,
        @Nullable String tableType,
        @Nullable JDBCResultSet dbResult
    ) {
        super(container, tableName, tableType, dbResult);
        this.indexCache = new DorisIndexCache(getCache());
    }

    @NotNull
    @Override
    public DorisDataSource getDataSource() {
        return (DorisDataSource) super.getDataSource();
    }

    @Nullable
    @Override
    public GenericCatalog getCatalog() {
        return DorisObjectNameUtils.getCatalog(getContainer());
    }

    @Nullable
    @Override
    public GenericSchema getSchema() {
        return DorisObjectNameUtils.getSchema(getContainer());
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
        return DorisObjectNameUtils.getFullyQualifiedName(getDataSource(), getCatalog(), getSchema(), this);
    }

    @NotNull
    @Override
    public Collection<? extends GenericTableIndex> getIndexes(@NotNull DBRProgressMonitor monitor) throws DBException {
        // The cache returns null if it could not load, e.g. for a table which is not saved yet
        return CommonUtils.safeList(indexCache.getObjects(monitor, getContainer(), this));
    }

    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        indexCache.clearCache();
        return super.refreshObject(monitor);
    }

    @Override
    public boolean isView() {
        return false;
    }

    @Nullable
    @Override
    @Property(viewable = true, editableExpr = "object.catalog != null && object.catalog.internal",
        updatableExpr = "object.catalog != null && object.catalog.internal", length = PropertyLength.MULTILINE, order = 100)
    public String getDescription() {
        return super.getDescription();
    }

    @Nullable
    @Override
    public String getDDL() {
        return ddl;
    }

    @NotNull
    @Override
    @Property(hidden = true, editable = true, updatable = true, order = -1)
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        if (CommonUtils.getOption(options, DBPScriptObject.OPTION_REFRESH)) {
            ddl = null;
        }
        if (ddl == null && isPersisted()) {
            loadDDL(monitor);
        }
        return ddl != null ? ddl : "";
    }

    private void loadDDL(@NotNull DBRProgressMonitor monitor) throws DBCException {
        ddl = DorisUtils.loadShowCreateDDL(
            monitor, this, "Load table DDL", "SHOW CREATE TABLE", COL_CREATE_TABLE); //$NON-NLS-1$ //$NON-NLS-2$
    }

    public static class DorisIndex extends GenericTableIndex {

        @Nullable
        private final String comment;

        DorisIndex(
            @NotNull DorisTable table,
            @NotNull String indexName,
            @NotNull DBSIndexType indexType,
            @Nullable String comment
        ) {
            super(table, true, null, 0, indexName, indexType, true);
            this.comment = comment;
        }

        @Nullable
        @Override
        @Property(viewable = true, length = PropertyLength.MULTILINE, order = 100)
        public String getDescription() {
            return comment;
        }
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
                JDBCUtils.safeGetString(dbResult, COL_INDEX_COMMENT));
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
