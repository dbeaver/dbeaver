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
package org.jkiss.dbeaver.ext.duckdb.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConnectionValidator;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

public final class MotherDuckConnectionValidator implements JDBCConnectionValidator {
    private static final String SAAS_QUERY = "?saas_mode=true";
    private static final Pattern DATABASE_URL = Pattern.compile(
        Pattern.quote(DuckDBConstants.IN_MEMORY_URL + "md:") + "[a-zA-Z0-9_-]*"
    );
    private static final Pattern SAAS_URL = Pattern.compile(DATABASE_URL.pattern() + Pattern.quote(SAAS_QUERY));
    private static final Set<String> ALLOWED_PROPERTIES = Set.of(DuckDBConstants.PROP_MOTHERDUCK_TOKEN);

    @NotNull
    static String getSaasUrl(@Nullable String url) throws DBCException {
        if (url != null && SAAS_URL.matcher(url).matches()) {
            return url;
        }
        if (url == null || !DATABASE_URL.matcher(url).matches()) {
            throw new DBCException("Expected a MotherDuck URL with no options or only saas_mode=true");
        }
        return url + SAAS_QUERY;
    }

    @Override
    public void validateConnectionProperties(@Nullable String url, @NotNull Properties properties) throws DBCException {
        if (!DBWorkbench.getPlatform().getApplication().isMultiuser()) {
            return;
        }
        // Authentication and driver substitution may have changed the URL after it was built.
        if (url == null || !SAAS_URL.matcher(url).matches()) {
            throw new DBCException("MotherDuck requires SaaS mode on the server");
        }
        if (!ALLOWED_PROPERTIES.containsAll(properties.keySet()) || !ALLOWED_PROPERTIES.containsAll(properties.stringPropertyNames())) {
            throw new DBCException("Unsupported MotherDuck connection properties on the server");
        }
    }
}
