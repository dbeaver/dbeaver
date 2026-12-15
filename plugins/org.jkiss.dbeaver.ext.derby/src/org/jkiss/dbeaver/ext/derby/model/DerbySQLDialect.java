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
package org.jkiss.dbeaver.ext.derby.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.derby.internal.DerbyMessages;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;

public class DerbySQLDialect extends GenericSQLDialect {

    @Override
    public boolean isSystemCatalogRelation(@NotNull String namespace, @NotNull String name) {
        return "SYS".equals(namespace);
    }

    private static final SQLDialectFeatures DIALECT_FEATURES = new AbstractSQLDialectFeatures() {
        // https://db.apache.org/derby/docs/10.17/ref/rrefsqlj29026.html
        private static final GlobalVariableInfo[] GLOBAL_VARIABLES = {
            new GlobalVariableInfo("CURRENT DATE", DerbyMessages.global_current_date, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_DATE", DerbyMessages.global_current_date, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT ISOLATION", DerbyMessages.global_current_isolation, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT_ROLE", DerbyMessages.global_current_role, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SCHEMA", DerbyMessages.global_current_schema, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT SQLID", DerbyMessages.global_current_schema, DBPDataKind.STRING),
            new GlobalVariableInfo("CURRENT TIME", DerbyMessages.global_current_time, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_TIME", DerbyMessages.global_current_time, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT TIMESTAMP", DerbyMessages.global_current_timestamp, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_TIMESTAMP", DerbyMessages.global_current_timestamp, DBPDataKind.DATETIME),
            new GlobalVariableInfo("CURRENT_USER", DerbyMessages.global_current_user, DBPDataKind.STRING),
            new GlobalVariableInfo("SESSION_USER", DerbyMessages.global_session_user, DBPDataKind.STRING),
            new GlobalVariableInfo("USER", DerbyMessages.global_current_user, DBPDataKind.STRING)
        };

        @NotNull
        @Override
        public GlobalVariableInfo[] getGlobalVariables() {
            return GLOBAL_VARIABLES;
        }
    };

    public DerbySQLDialect() {
        super("Derby", "derby");
        setUnquotedIdentCase(DBPIdentifierCase.UPPER);
    }

    @Override
    public boolean supportsAliasInConditions() {
        return false;
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DIALECT_FEATURES;
    }
}
