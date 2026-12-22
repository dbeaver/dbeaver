/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2026 DBeaver Corp and others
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
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.AbstractJDBCConnectionValidator;

import java.util.List;

public final class DB2JccConnectionValidator extends AbstractJDBCConnectionValidator {
    private static final String JDBC_PREFIX = "jdbc:";
    private static final List<String> RESTRICTED_PROPERTIES = List.of(
        "traceDirectory", "traceFile", "traceFileAppend", "traceLevel"
    );

    @NotNull
    @Override
    protected List<String> getRestrictedProperties() {
        return RESTRICTED_PROPERTIES;
    }

    @Override
    protected void validateUrlParameterNames(@NotNull String url) throws DBCException {
        int subprotocolEnd = url.indexOf(':', JDBC_PREFIX.length());
        if (!url.startsWith(JDBC_PREFIX) || subprotocolEnd < 0) {
            throw invalidConnectionUrl();
        }
        int databaseStart = subprotocolEnd + 1;
        // Type 4 has an authority before the database. Type 2 starts with the database alias.
        if (url.startsWith("//", databaseStart)) {
            int authorityEnd = findAuthorityEnd(url, databaseStart + 2);
            if (authorityEnd == url.length()) {
                return;
            }
            if (url.charAt(authorityEnd) != '/') {
                throw invalidConnectionUrl();
            }
            databaseStart = authorityEnd + 1;
        }
        int optionsStart = url.indexOf(':', databaseStart);
        if (optionsStart >= 0) {
            validateParameterList(url.substring(optionsStart + 1), ";", true);
        }
    }
}
