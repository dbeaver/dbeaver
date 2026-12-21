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
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectWithScript;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.Map;

/**
 * Generic view
 */
public class GenericView extends GenericTableBase implements DBSObjectWithScript, DBSView {

    private static final Log log = Log.getLog(GenericView.class);

    private String ddl;

    public GenericView(
        @NotNull GenericStructContainer container,
        @Nullable String tableName,
        @Nullable String tableType,
        @Nullable JDBCResultSet dbResult)
    {
        super(container, tableName, tableType, dbResult);
        if (dbResult != null) {
            readInsertSupport(dbResult.getOriginal());
        }
    }

    private void readInsertSupport(@Nullable ResultSet row) {
        if (row == null) {
            return;
        }
        // Inspect only the returned labels. JDBC getTables may provide neither of these optional columns.
        try {
            ResultSetMetaData columns = row.getMetaData();
            if (columns == null) {
                return;
            }
            for (int i = columns.getColumnCount(); i > 0; i--) {
                String label = columns.getColumnLabel(i);
                if ("IS_INSERTABLE".equalsIgnoreCase(label)) {
                    String flag = JDBCUtils.safeGetStringTrimmed(row, i);
                    setInsertSupported(!"NO".equalsIgnoreCase(flag) && !"0".equals(flag));
                    return;
                }
                if ("VIEW_DEFINITION".equalsIgnoreCase(label)) {
                    String definition = JDBCUtils.safeGetString(row, i);
                    setInsertSupported(SQLSemanticProcessor.isViewInsertable(getDataSource().getSQLDialect(), definition, false));
                    return;
                }
            }
        } catch (SQLException e) {
            log.debug("Could not read view metadata", e);
        }
    }

    @Override
    public boolean isView()
    {
        return true;
    }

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
        if (ddl == null) {
            ddl = isPersisted() ? getDataSource().getMetaModel().getViewDDL(monitor, this, options) : "";
        }
        return ddl;
    }

    @Override
    public void setObjectDefinitionText(String source) {
        this.ddl = source;
    }

    @Override
    public synchronized DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        ddl = null;
        return super.refreshObject(monitor);
    }

    public static class ReadOnly extends GenericView {
        public ReadOnly(
            @NotNull GenericStructContainer container,
            @Nullable String tableName,
            @Nullable String tableType,
            @Nullable JDBCResultSet dbResult
        ) {
            super(container, tableName, tableType, dbResult);
            setInsertSupported(false);
        }
    }
}
