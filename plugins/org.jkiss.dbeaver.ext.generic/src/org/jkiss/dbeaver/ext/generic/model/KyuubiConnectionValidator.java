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

public final class KyuubiConnectionValidator extends AbstractJDBCConnectionValidator {
    private static final String HIVE_JDBC_PREFIX = "jdbc:hive2://";
    private static final String KYUUBI_JDBC_PREFIX = "jdbc:kyuubi://";
    private static final List<String> RESTRICTED_PROPERTIES = List.of("initFile");

    @NotNull
    @Override
    protected List<String> getRestrictedProperties() {
        return RESTRICTED_PROPERTIES;
    }

    @Override
    protected void validateUrlParameterNames(@NotNull String url) throws DBCException {
        int authorityStart;
        if (url.startsWith(HIVE_JDBC_PREFIX)) {
            authorityStart = HIVE_JDBC_PREFIX.length();
        } else if (url.startsWith(KYUUBI_JDBC_PREFIX)) {
            authorityStart = KYUUBI_JDBC_PREFIX.length();
        } else {
            throw invalidConnectionUrl();
        }
        // Kyuubi uses a placeholder authority when parsing multi-host URLs as a URI.
        var uri = parseUri("hive2://localhost" + url.substring(findAuthorityEnd(url, authorityStart)));
        // Kyuubi splits these lists after URI decoding, including escaped semicolons and equals signs.
        String path = uri.getPath();
        int optionsStart = path.indexOf(';');
        if (optionsStart >= 0) {
            validateParameterList(path.substring(optionsStart + 1), ";", false);
        }
        String query = uri.getQuery();
        if (query != null) {
            validateParameterList(query, ";", false);
        }
        String fragment = uri.getFragment();
        if (fragment != null) {
            validateParameterList(fragment, ";", false);
        }
    }
}
