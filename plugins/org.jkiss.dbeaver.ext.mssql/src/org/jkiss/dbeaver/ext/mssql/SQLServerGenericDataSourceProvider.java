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
package org.jkiss.dbeaver.ext.mssql;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.GenericDataSourceProvider;
import org.jkiss.dbeaver.ext.mssql.model.generic.SQLServerGenericDataSource;
import org.jkiss.dbeaver.ext.mssql.model.generic.SQLServerMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

public class SQLServerGenericDataSourceProvider extends GenericDataSourceProvider<SQLServerGenericDataSource> {

    public SQLServerGenericDataSourceProvider() {
        super(SQLServerGenericDataSource.class);
    }

    protected SQLServerGenericDataSourceProvider(@NotNull Class<? extends SQLServerGenericDataSource> dsClass) {
        super(dsClass);
    }

    @NotNull
    @Override
    public Class<?> getQueryTransformerMetaModelClass(@NotNull DBPDriver driver) {
        return SQLServerMetaModel.class;
    }

    @NotNull
    @Override
    public SQLServerGenericDataSource openDataSource(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBPDataSourceContainer container)
            throws DBException
    {
        return new SQLServerGenericDataSource(monitor, container);
    }

}
