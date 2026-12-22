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
package org.jkiss.dbeaver.ext.db2.zos.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBDatabaseException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericUtils;
import org.jkiss.dbeaver.ext.generic.model.GenericView;
import org.jkiss.dbeaver.ext.generic.model.GenericViewWithInsertFlag;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import java.sql.Clob;
import java.sql.SQLException;
import java.util.Map;

/**
 * DB2ZOSMetaModel
 */
public class DB2ZOSMetaModel extends GenericMetaModel
{
    private static final Log log = Log.getLog(DB2ZOSMetaModel.class);

    @NotNull
    @Override
    public JDBCStatement prepareTableLoadStatement(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @Nullable GenericTableBase object,
        @Nullable String objectName
    ) throws SQLException {
        if (!GenericUtils.hasPhysicalSchema(owner)) {
            return super.prepareTableLoadStatement(session, owner, object, objectName);
        }
        String tables = """
            SELECT CAST(NULL AS VARCHAR(128)) AS TABLE_CAT, t.CREATOR AS TABLE_SCHEM, t.NAME AS TABLE_NAME,
                   CASE t.TYPE WHEN 'V' THEN 'VIEW' WHEN 'A' THEN 'ALIAS' WHEN 'M' THEN 'MATERIALIZED QUERY TABLE'
                       WHEN 'G' THEN 'GLOBAL TEMPORARY' ELSE 'TABLE' END AS TABLE_TYPE, t.REMARKS,
                   CASE WHEN t.TYPE = 'V' AND NOT EXISTS (
                       SELECT 1 FROM SYSIBM.SYSTRIGGERS r WHERE r.TBOWNER = t.CREATOR AND r.TBNAME = t.NAME
                         AND r.TRIGTIME = 'I' AND r.TRIGEVENT = 'I'%s
                   ) AND NOT EXISTS (
                       SELECT 1 FROM SYSIBM.SYSCOLUMNS c WHERE c.TBCREATOR = t.CREATOR
                         AND c.TBNAME = t.NAME AND c.UPDATES = 'Y'
                   ) THEN 'NO' ELSE 'YES' END AS IS_INSERTABLE
            FROM SYSIBM.SYSTABLES t
            WHERE t.TYPE IN ('T', 'V', 'A', 'M', 'G')
            """.formatted(owner.getDataSource().isServerVersionAtLeast(12, 0) ? " AND r.ACTIVE <> 'N'" : "");
        return GenericUtils.prepareTableQuery(session, owner, object, objectName, tables);
    }

    @NotNull
    @Override
    public GenericTableBase createTableOrViewImpl(
        @NotNull GenericStructContainer container,
        @Nullable String tableName,
        @Nullable String tableType,
        @Nullable JDBCResultSet dbResult
    ) {
        return tableType != null && isView(tableType)
            ? new GenericViewWithInsertFlag(container, tableName, tableType, dbResult)
            : super.createTableOrViewImpl(container, tableName, tableType, dbResult);
    }

    @NotNull
    @Override
    public GenericDataSource createDataSourceImpl(@NotNull DBRProgressMonitor monitor, @NotNull DBPDataSourceContainer container) throws DBException {
        return new DB2ZOSDataSource(monitor, container, this);
    }

    @Override
    public String getTableDDL(@NotNull DBRProgressMonitor monitor, @NotNull GenericTableBase sourceObject, @NotNull Map<String, Object> options) throws DBException {
        if (sourceObject instanceof GenericView view) {
            return getViewDDL(monitor, view, options);
        } else {
            return super.getTableDDL(monitor, sourceObject, options);
        }
    }

    @Override
    public boolean supportsTableDDLSplit(@NotNull GenericTableBase sourceObject) {
        return false;
    }

    @Override
    public boolean isTrimObjectNames() {
        return true;
    }

    @Override
    public String getViewDDL(@NotNull DBRProgressMonitor monitor, @NotNull GenericView sourceObject, @NotNull Map<String, Object> options) throws DBException {
        GenericDataSource dataSource = sourceObject.getDataSource();
        try (JDBCSession session = DBUtils.openMetaSession(monitor, sourceObject, "Read DB2 z/OS view source")) {
            try (JDBCPreparedStatement dbStat = session.prepareStatement(
                "SELECT STATEMENT FROM SYSIBM.SYSVIEWS\n" +
                "WHERE CREATOR = ? AND NAME = ?\n" +
                "WITH UR"))
            {
                dbStat.setString(1, sourceObject.getSchema().getName());
                dbStat.setString(2, sourceObject.getName());
                try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                    if (dbResult.next()) {
                        Clob ddlStmt = dbResult.getClob(1);
                        try {
                            return ddlStmt.getSubString(1, (int) ddlStmt.length());
                        } finally {
                            try {
                                ddlStmt.free();
                            } catch (Throwable e) {
                                log.debug("Error freeing CLOB: " + e.getMessage());
                            }
                        }
                    } else {
                        return "-- View definition not found in system catalog";
                    }
                }
            }
        } catch (SQLException e) {
            throw new DBDatabaseException(e, dataSource);
        }
    }

}
