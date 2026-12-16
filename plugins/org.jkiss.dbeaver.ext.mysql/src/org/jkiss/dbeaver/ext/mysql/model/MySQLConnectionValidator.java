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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.AbstractJDBCConnectionValidator;

import java.util.List;

/** Enforces restricted parameters for MySQL data sources, allowing explicitly disabled boolean options. */
public final class MySQLConnectionValidator extends AbstractJDBCConnectionValidator {
    private static final String ADDRESS_PREFIX = "address=";
    private static final String MARIADB_URL_PREFIX = "jdbc:mariadb:";
    private static final List<String> BOOLEAN_PROPERTIES = List.of(
        "autoDeserialize", "allowLocalInfile", "allowLoadLocalInfile", "allowUrlInLocalInfile"
    );
    private static final List<String> PROHIBITED_PROPERTIES = List.of(
        "autoDeserialize", "allowLocalInfile", "allowLoadLocalInfileInPath", "allowLoadLocalInfile",
        "allowUrlInLocalInfile", "propertiesTransform", "useConfigs", "credentialType"
    );

    @NotNull
    @Override
    protected List<String> getRestrictedProperties() {
        return PROHIBITED_PROPERTIES;
    }

    @Override
    protected void validateUrlParameterNames(@NotNull String url) throws DBCException {
        super.validateUrlParameterNames(url);
        int authorityMarker = findAuthorityEnd(url, 0);
        if (url.startsWith("//", authorityMarker)) {
            validateHostList(url, authorityMarker + 2, true);
        }
    }

    private void validateHostList(@NotNull String url, int start, boolean allowGroup) throws DBCException {
        // Commas separate hosts only outside IPv6 literals, host groups and option tuples.
        int bracketDepth = 0;
        boolean allowUserInfo = allowGroup && !url.regionMatches(true, 0, MARIADB_URL_PREFIX, 0, MARIADB_URL_PREFIX.length());
        int hostStart = start;
        int authorityEnd = url.length();
        for (int i = allowUserInfo ? skipUserInfo(url, hostStart) : hostStart; i < authorityEnd; i++) {
            char current = url.charAt(i);
            if (current == '?' || current == '#' || (current == '/' && bracketDepth == 0)) {
                authorityEnd = i;
                break;
            }
            switch (current) {
                case '[' -> bracketDepth++;
                case '(' -> i = findOptionEnd(url, i, bracketDepth > 0);
                case ')' -> throw invalidConnectionUrl();
                case ']' -> {
                    if (--bracketDepth < 0) {
                        throw invalidConnectionUrl();
                    }
                }
                case ',' -> {
                    if (bracketDepth == 0) {
                        validateHost(url.substring(hostStart, i), allowGroup, allowUserInfo);
                        hostStart = i + 1;
                        if (allowUserInfo) {
                            i = skipUserInfo(url, hostStart) - 1;
                        }
                    }
                }
                default -> {
                }
            }
        }
        if (bracketDepth != 0) {
            throw invalidConnectionUrl();
        }
        validateHost(url.substring(hostStart, authorityEnd), allowGroup, allowUserInfo);
    }

    private int findOptionEnd(@NotNull String url, int opening, boolean inGroup) throws DBCException {
        // ADDRESS=(...)(...) ends each option at the first ')'. In (key=value,...) a
        // ')' can be part of a value, so only close the list at a host boundary.
        int previous = opening - 1;
        while (previous >= 0 && Character.isWhitespace(url.charAt(previous))) {
            previous--;
        }
        boolean addressOption = previous >= 0 && (url.charAt(previous) == '=' || url.charAt(previous) == ')');
        for (int i = opening + 1; i < url.length(); i++) {
            char current = url.charAt(i);
            if (current == '?' || current == '#') {
                break;
            }
            if (current == ')') {
                int next = i + 1;
                while (next < url.length() && Character.isWhitespace(url.charAt(next))) {
                    next++;
                }
                if (addressOption || next == url.length() || ",/?#@".indexOf(url.charAt(next)) >= 0
                    || (inGroup && url.charAt(next) == ']')) {
                    return i;
                }
            }
        }
        throw invalidConnectionUrl();
    }

    private int skipUserInfo(@NotNull String url, int start) {
        for (int i = start; i < url.length(); i++) {
            char current = url.charAt(i);
            if (current == '@') {
                return i + 1;
            }
            if (",/?#".indexOf(current) >= 0) {
                break;
            }
        }
        return start;
    }

    private void validateHost(@NotNull String host, boolean allowGroup, boolean allowUserInfo) throws DBCException {
        // Connector/J separates user info before interpreting the address syntax.
        int addressStart = allowUserInfo ? host.indexOf('@') + 1 : 0;
        String address = host.substring(addressStart).strip();
        if (address.regionMatches(true, 0, ADDRESS_PREFIX, 0, ADDRESS_PREFIX.length())) {
            validateAddressOptions(address.substring(ADDRESS_PREFIX.length()).strip());
        } else if (address.startsWith("(") && address.endsWith(")")) {
            validateParameterList(address.substring(1, address.length() - 1), ",", true);
        } else if (address.startsWith("[") && address.endsWith("]")) {
            String group = address.substring(1, address.length() - 1);
            if (group.indexOf(',') >= 0 || group.indexOf('(') >= 0) {
                if (!allowGroup) {
                    throw invalidConnectionUrl();
                }
                validateHostList(group, 0, false);
            }
        }
    }

    private void validateAddressOptions(@NotNull String address) throws DBCException {
        int position = 0;
        while (position < address.length()) {
            if (Character.isWhitespace(address.charAt(position))) {
                position++;
                continue;
            }
            if (address.charAt(position) != '(') {
                throw invalidConnectionUrl();
            }
            int end = address.indexOf(')', position + 1);
            if (end < 0) {
                throw invalidConnectionUrl();
            }
            validateParameter(address.substring(position + 1, end), true);
            position = end + 1;
        }
    }

    @Override
    protected boolean isRestrictedPropertyAllowed(@NotNull Object name, @NotNull Object value) {
        return name instanceof String propertyName
            && value instanceof String propertyValue
            && ("false".equalsIgnoreCase(propertyValue) || "no".equalsIgnoreCase(propertyValue))
            && BOOLEAN_PROPERTIES.stream().anyMatch(propertyName::equalsIgnoreCase);
    }
}
