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
package org.jkiss.dbeaver.model.impl.jdbc;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Rejects restricted parameters without invoking the JDBC driver.
 */
public abstract class AbstractJDBCConnectionValidator implements JDBCConnectionValidator {
    /**
     * Returns names to reject, ignoring case.
     */
    @NotNull
    protected abstract List<String> getRestrictedProperties();

    /**
     * Allows a restricted property name only when its supplied value is safe for the driver.
     */
    protected boolean isRestrictedPropertyAllowed(@NotNull Object name, @NotNull Object value) {
        return false;
    }

    @Override
    public void validateConnectionProperties(@Nullable String url, @NotNull Properties properties) throws DBCException {
        if (url == null) {
            throw invalidConnectionUrl();
        }
        checkRestrictedNames(url);
        validateUrlParameterNames(url);
        for (String name : properties.stringPropertyNames()) {
            validateProperty(name, properties.getProperty(name));
        }
        for (var entry : properties.entrySet()) {
            validateProperty(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Validates URL option names. By default, options are in an ampersand-delimited query.
     */
    protected void validateUrlParameterNames(@NotNull String url) throws DBCException {
        int queryStart = url.indexOf('?');
        int fragmentStart = url.indexOf('#');
        if (queryStart >= 0 && (fragmentStart < 0 || queryStart < fragmentStart)) {
            int queryEnd = fragmentStart < 0 ? url.length() : fragmentStart;
            validateParameterList(url.substring(queryStart + 1, queryEnd), "&", true);
        }
    }

    protected final void validateParameterList(
        @NotNull String parameters,
        @NotNull String separator,
        boolean encodedNames
    ) throws DBCException {
        for (String parameter : parameters.split(separator)) {
            validateParameter(parameter, encodedNames);
        }
    }

    protected final void validateParameter(@NotNull String parameter, boolean encoded) throws DBCException {
        int assignment = parameter.indexOf('=');
        String name = assignment < 0 ? parameter : parameter.substring(0, assignment);
        if (encoded) {
            try {
                name = URLDecoder.decode(name.trim(), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                throw invalidConnectionUrl();
            }
        }
        checkRestrictedNames(name);
    }

    protected final int findAuthorityEnd(@NotNull String url, int authorityStart) {
        int end = authorityStart;
        while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        return end;
    }

    @NotNull
    protected final URI parseUri(@NotNull String url) throws DBCException {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw invalidConnectionUrl();
        }
    }

    @NotNull
    protected final DBCException invalidConnectionUrl() {
        return new DBCException("Unable to validate JDBC connection URL");
    }

    private void validateProperty(@NotNull Object name, @NotNull Object value) throws DBCException {
        if (!isRestrictedPropertyAllowed(name, value)) {
            String propertyName = String.valueOf(name);
            checkRestrictedNames(propertyName);
            checkEncodedPropertyName(propertyName);
        }
        checkRestrictedNames(String.valueOf(value));
    }

    private void checkEncodedPropertyName(@NotNull String name) throws DBCException {
        if (name.indexOf('%') < 0) {
            return;
        }
        String decodedName;
        try {
            decodedName = URLDecoder.decode(name, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // Properties keys are literal and have already been checked as supplied.
            return;
        }
        for (String restrictedName : getRestrictedProperties()) {
            if (restrictedName.equalsIgnoreCase(decodedName)) {
                throw blockedProperty(restrictedName);
            }
        }
    }

    private void checkRestrictedNames(@NotNull String text) throws DBCException {
        for (String name : getRestrictedProperties()) {
            var pattern = Pattern.compile("\\b" + Pattern.quote(name) + "\\b", Pattern.CASE_INSENSITIVE);
            if (pattern.matcher(text).find()) {
                throw blockedProperty(name);
            }
        }
    }

    @NotNull
    private DBCException blockedProperty(@NotNull String name) {
        boolean configurablePolicy = DBWorkbench.isPlatformStarted()
            && !DBWorkbench.getPlatform().getApplication().isMultiuser();
        String reason = configurablePolicy
            ? "is not allowed while driver parameter sanitization is enabled"
            : "is blocked by the connection security policy";
        return new DBCException("JDBC driver parameter '" + name + "' " + reason);
    }
}
