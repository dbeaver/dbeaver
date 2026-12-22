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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericView;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;

/**
 * ClickhouseView
 */
public class ClickhouseView extends GenericView
{
    private static final Log log = Log.getLog(ClickhouseView.class);

    public ClickhouseView(GenericStructContainer container, @Nullable String tableName, @Nullable String tableType, @Nullable JDBCResultSet dbResult) {
        super(container, tableName, tableType, dbResult);
    }

    @Override
    protected boolean isInsertSupported() {
        // MaterializedView can forward inserts to its target table.
        return !"View".equalsIgnoreCase(getTableType());
    }

    @NotNull
    @Override
    public String generateTableUpdateBegin(@NotNull String tableName) {
        return "ALTER TABLE " + tableName + " UPDATE ";
    }
    
    @NotNull
    @Override
    public String generateTableUpdateSet() {
        return "";
    }

}
