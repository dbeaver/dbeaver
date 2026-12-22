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
package org.jkiss.dbeaver.ext.generic.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.GenericConstants;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.impl.jdbc.cache.JDBCStructLookupCache;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;

/**
 * Generic tables cache implementation
 */
public class TableCache extends JDBCStructLookupCache<GenericStructContainer, GenericTableBase, GenericTableColumn> {

    /** Data sources that return JDBC table columns and IS_INSERTABLE in one catalog query. */
    public interface TableQueryProvider {
        @NotNull
        String getTableQuery();

        default boolean supportsTableQuery() {
            return true;
        }
    }

    @Nullable
    static TableQueryProvider getQueryProvider(@NotNull GenericStructContainer owner) {
        return owner.getDataSource() instanceof TableQueryProvider provider && provider.supportsTableQuery()
            && owner.getSchema() != null && !DBUtils.isVirtualObject(owner.getSchema()) ? provider : null;
    }

    private final GenericDataSource dataSource;
    private final GenericMetaObject tableObject;
    private final GenericMetaObject columnObject;

    protected TableCache(@NotNull GenericDataSource dataSource) {
        super(GenericUtils.getColumn(dataSource, GenericConstants.OBJECT_TABLE, JDBCConstants.TABLE_NAME));
        this.dataSource = dataSource;
        this.tableObject = dataSource.getMetaObject(GenericConstants.OBJECT_TABLE);
        this.columnObject = dataSource.getMetaObject(GenericConstants.OBJECT_TABLE_COLUMN);
        setListOrderComparator(DBUtils.nameComparatorIgnoreCase());
    }

    @NotNull
    public GenericDataSource getDataSource() {
        return dataSource;
    }

    public GenericMetaObject getTableObject() {
        return tableObject;
    }

    @NotNull
    @Override
    public JDBCStatement prepareLookupStatement(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @Nullable GenericTableBase object,
        @Nullable String objectName
    ) throws SQLException {
        TableQueryProvider provider = getQueryProvider(owner);
        if (provider == null) {
            return dataSource.getMetaModel().prepareTableLoadStatement(session, owner, object, objectName);
        }
        String name = object == null ? objectName : object.getName();
        String condition = " AND TABLE_NAME = ?";
        if (name == null) {
            DBSObjectFilter filter = dataSource.getContainer().getObjectFilter(GenericTable.class, owner, false);
            if (filter != null && filter.hasSingleMask()) {
                name = filter.getSingleMask();
                if (!CommonUtils.isEmpty(name)) {
                    name = SQLUtils.makeSQLLike(name);
                }
            } else {
                name = dataSource.getAllObjectsPattern();
            }
            condition = CommonUtils.isEmpty(name) || "%".equals(name) ? "" : " AND TABLE_NAME LIKE ?";
        }
        JDBCPreparedStatement statement = session.prepareStatement(
            "SELECT * FROM (\n" + provider.getTableQuery() + ") objects WHERE TABLE_SCHEM = ?" + condition + " ORDER BY TABLE_NAME");
        statement.setString(1, owner.getName());
        if (!condition.isEmpty()) {
            statement.setString(2, name);
        }
        return statement;
    }

    @Nullable
    @Override
    protected GenericTableBase fetchObject(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @NotNull JDBCResultSet dbResult
    ) throws SQLException, DBException {
        return getDataSource().getMetaModel().createTableImpl(session, owner, tableObject, dbResult);
    }

    @Override
    protected JDBCStatement prepareChildrenStatement(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @Nullable GenericTableBase forTable
    ) throws SQLException {
        return dataSource.getMetaModel().prepareTableColumnLoadStatement(session, owner, forTable);
    }

    @Override
    protected GenericTableColumn fetchChild(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @NotNull GenericTableBase table,
        @NotNull JDBCResultSet dbResult
    ) throws SQLException, DBException {
        return dataSource.getMetaModel().fetchTableColumn(session, owner, table, dbResult);
    }

}
