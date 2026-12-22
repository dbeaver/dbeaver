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
package org.jkiss.dbeaver.ext.hsqldb.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

public class HSQLDataSource extends GenericDataSource implements TableCache.TableQueryProvider {

    public HSQLDataSource(DBRProgressMonitor monitor, DBPDataSourceContainer container, GenericMetaModel metaModel)
        throws DBException
    {
        super(monitor, container, metaModel, new HSQLDialect());
    }

    @Override
    protected boolean isPopulateClientAppName() {
        return false;
    }

    @Override
    public boolean supportsTableQuery() {
        return isServerVersionAtLeast(2, 0);
    }

    @NotNull
    @Override
    public String getTableQuery() {
        // HSQLDB 2.0 exposes the trigger flag but leaves it null.
        return """
            SELECT t.TABLE_CAT, t.TABLE_SCHEM, t.TABLE_NAME, t.TABLE_TYPE, t.REMARKS,
                   CASE WHEN v.INSERTABLE_INTO = 'NO' AND (v.IS_TRIGGER_INSERTABLE_INTO = 'NO'
                       OR (v.IS_TRIGGER_INSERTABLE_INTO IS NULL AND NOT EXISTS (
                           SELECT 1 FROM INFORMATION_SCHEMA.TRIGGERS r WHERE r.EVENT_OBJECT_SCHEMA = t.TABLE_SCHEM
                             AND r.EVENT_OBJECT_TABLE = t.TABLE_NAME AND r.ACTION_TIMING = 'INSTEAD OF' AND r.EVENT_MANIPULATION = 'INSERT'
                       ))) THEN 'NO' ELSE 'YES' END AS IS_INSERTABLE
            FROM INFORMATION_SCHEMA.SYSTEM_TABLES t
            LEFT JOIN INFORMATION_SCHEMA.VIEWS v ON v.TABLE_SCHEMA = t.TABLE_SCHEM AND v.TABLE_NAME = t.TABLE_NAME
            """;
    }
}
