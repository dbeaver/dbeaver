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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.utils.GeneralUtils;

import java.util.HashMap;
import java.util.Map;


public class DB2ZOSDataSource extends GenericDataSource implements TableCache.TableQueryProvider {

    private static final Log log = Log.getLog(DB2ZOSDataSource.class);

    private static final String APPLICATION_NAME_PROP = "clientProgramName";
    
    public DB2ZOSDataSource(DBRProgressMonitor monitor, DBPDataSourceContainer container, GenericMetaModel metaModel)
        throws DBException
    {
        super(monitor, container, metaModel, new DB2ZOSSQLDialect());
    }
    
    @NotNull
    @Override
    protected Map<String, String> getInternalConnectionProperties(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDriver driver,
        @Nullable JDBCExecutionContext context,
        @NotNull String purpose,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) {
        Map<String, String> props = new HashMap<>();
        if (!getContainer().getPreferenceStore().getBoolean(ModelPreferences.META_CLIENT_NAME_DISABLE)) {
            props.put(APPLICATION_NAME_PROP, GeneralUtils.getProductName());
        }
        return props;
    }

    @NotNull
    @Override
    public String getTableQuery() {
        return """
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
            """.formatted(isServerVersionAtLeast(12, 0) ? " AND r.ACTIVE <> 'N'" : "");
    }
}
