/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2013-2015 Denis Forveille (titou10.titou10@gmail.com)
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
package org.jkiss.dbeaver.ext.db2.manager;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.db2.model.DB2Variable;
import org.jkiss.dbeaver.ext.db2.model.module.DB2Module;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.cache.DBSObjectCache;

/**
 * DB2 Variable Manager
 * 
 * @author Denis Forveille
 */
public class DB2VariableManager extends DB2AbstractDropOnlyManager<DB2Variable, DBSObject> {

    private static final String SQL_DROP_SCHEMA_VARIABLE = "DROP VARIABLE %s RESTRICT";
    private static final String SQL_DROP_MODULE_VARIABLE = "ALTER MODULE %s DROP VARIABLE %s";

    @NotNull
    @Override
    public String buildDropStatement(@NotNull DB2Variable db2Variable)
    {
        String schemaName = DBUtils.getQuotedIdentifier(db2Variable.getSchema());
        String variableName = DBUtils.getQuotedIdentifier(db2Variable);
        DB2Module module = db2Variable.getModule();
        if (module == null) {
            return String.format(SQL_DROP_SCHEMA_VARIABLE, schemaName + "." + variableName);
        } else {
            String moduleName = schemaName + "." + DBUtils.getQuotedIdentifier(module);
            return String.format(SQL_DROP_MODULE_VARIABLE, moduleName, variableName);
        }
    }

    @Nullable
    @Override
    public DBSObjectCache<? extends DBSObject, DB2Variable> getObjectsCache(@NotNull DB2Variable db2Variable)
    {
        DB2Module module = db2Variable.getModule();
        return module == null ? db2Variable.getSchema().getVariableCache() : module.getVariableCache();
    }
}
