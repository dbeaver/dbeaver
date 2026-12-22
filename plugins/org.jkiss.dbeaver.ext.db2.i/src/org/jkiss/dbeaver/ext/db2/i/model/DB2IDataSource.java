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
package org.jkiss.dbeaver.ext.db2.i.model;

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
import org.jkiss.dbeaver.model.impl.net.SocksConstants;
import org.jkiss.dbeaver.model.net.DBWHandlerConfiguration;
import org.jkiss.dbeaver.model.net.DBWHandlerType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.util.HashMap;
import java.util.Map;


public class DB2IDataSource extends GenericDataSource implements TableCache.TableQueryProvider {

    private static final Log log = Log.getLog(DB2IDataSource.class);
    
    private static final String APPLICATION_NAME_PROP = "clientProgramName";
    private static final String SOCKS5_PROP = "use sock5";
    private static final String PROXY_SERVER_PROP = "proxy server";

    public DB2IDataSource(DBRProgressMonitor monitor, DBPDataSourceContainer container, GenericMetaModel metaModel)
        throws DBException
    {
        super(monitor, container, metaModel, new DB2ISQLDialect());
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
        // https://stackoverflow.com/questions/26032662/jt400-jar-disable-login-screen
        String promptKey = "prompt";
        if (connectionInfo.getProperties().get(promptKey) == null && DBWorkbench.getPlatform().getApplication().isHeadlessMode()) {
            props.put(promptKey, "false");
        }
        for (DBWHandlerConfiguration handler : connectionInfo.getHandlers()) {
            if (handler.isEnabled() && handler.getType() == DBWHandlerType.PROXY) {
                String proxyHost = handler.getStringProperty(SocksConstants.PROP_HOST);
                int proxyPort = handler.getIntProperty(SocksConstants.PROP_PORT);
                if (CommonUtils.isNotEmpty(proxyHost) && proxyPort > 0) {
                    props.put(SOCKS5_PROP, "true");
                    props.put(PROXY_SERVER_PROP, proxyHost + ":" + proxyPort);
                }
                break;
            }
        }
        return props;
    }

    @NotNull
    @Override
    public String getTableQuery() {
        return """
            SELECT CAST(NULL AS VARCHAR(128)) AS TABLE_CAT, t.TABLE_SCHEMA AS TABLE_SCHEM, t.TABLE_NAME,
                   CASE t.TABLE_TYPE WHEN 'V' THEN 'VIEW' WHEN 'A' THEN 'ALIAS' WHEN 'L' THEN 'LOGICAL FILE'
                       WHEN 'P' THEN 'PHYSICAL FILE' WHEN 'M' THEN 'MATERIALIZED QUERY TABLE' ELSE 'TABLE' END AS TABLE_TYPE,
                   COALESCE(t.LONG_COMMENT, t.TABLE_TEXT) AS REMARKS,
                   CASE WHEN v.IS_INSERTABLE_INTO = 'NO' AND NOT EXISTS (
                       SELECT 1 FROM QSYS2.SYSTRIGGERS r WHERE r.EVENT_OBJECT_SCHEMA = t.TABLE_SCHEMA
                         AND r.EVENT_OBJECT_TABLE = t.TABLE_NAME AND r.ACTION_TIMING = 'INSTEAD'
                         AND r.EVENTINSERT = 'Y' AND r.ENABLED = 'Y'
                   ) THEN 'NO' ELSE 'YES' END AS IS_INSERTABLE
            FROM QSYS2.SYSTABLES t
            LEFT JOIN QSYS2.SYSVIEWS v ON v.TABLE_SCHEMA = t.TABLE_SCHEMA AND v.TABLE_NAME = t.TABLE_NAME
            """;
    }
}
