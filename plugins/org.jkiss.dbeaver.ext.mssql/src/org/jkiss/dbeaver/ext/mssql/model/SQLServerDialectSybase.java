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
package org.jkiss.dbeaver.ext.mssql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.mssql.SQLServerConstants;

import java.util.Locale;
import java.util.Set;

public class SQLServerDialectSybase extends SQLServerDialectMssql {

    private static final Set<String> SYSTEM_RELATIONS = Set.of(
        "systab", "sysremark", "syssequence", "sysprocedure", "syssource"
    );

    public SQLServerDialectSybase() {
        systemCatalog = this::isSybaseSystemRelation;
    }

    private boolean isSybaseSystemRelation(@NotNull String namespace, @NotNull String name) {
        // Only SAP IQ reserves the whole SYS schema. ASE's dbo also owns ordinary user tables.
        if (SQLServerConstants.SQL_SERVER_SYSTEM_SCHEMA.equalsIgnoreCase(namespace)) {
            return isSapIQ() || SYSTEM_RELATIONS.contains(name.toLowerCase(Locale.ROOT));
        }
        return SQLServerConstants.SYBASE_SYSTEM_SCHEMA.equals(namespace) && "sysobjects".equals(name);
    }

    // It is not supported in older version of Sybase
    public boolean supportsAsKeywordBeforeAliasInFromClause() {
        return false;
    }
}
