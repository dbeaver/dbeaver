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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.AbstractJDBCConnectionValidator;

import java.util.List;

public final class ClickhouseConnectionValidator extends AbstractJDBCConnectionValidator {
    private static final String JDBC_PREFIX = "jdbc:clickhouse:";
    private static final String SHORT_JDBC_PREFIX = "jdbc:ch:";
    private static final List<String> RESTRICTED_PROPERTIES = List.of("localFile");

    @NotNull
    @Override
    protected List<String> getRestrictedProperties() {
        return RESTRICTED_PROPERTIES;
    }

    @Override
    protected void validateUrlParameterNames(@NotNull String url) throws DBCException {
        String endpoint;
        if (url.startsWith(JDBC_PREFIX)) {
            endpoint = url.substring(JDBC_PREFIX.length());
        } else if (url.startsWith(SHORT_JDBC_PREFIX)) {
            endpoint = url.substring(SHORT_JDBC_PREFIX.length());
        } else {
            throw invalidConnectionUrl();
        }
        var uri = parseUri(endpoint.startsWith("//") ? "http:" + endpoint : endpoint);
        if (uri.getRawAuthority() == null) {
            throw invalidConnectionUrl();
        }
        String query = uri.getRawQuery();
        if (query != null) {
            validateParameterList(query, "&", true);
        }
    }
}
