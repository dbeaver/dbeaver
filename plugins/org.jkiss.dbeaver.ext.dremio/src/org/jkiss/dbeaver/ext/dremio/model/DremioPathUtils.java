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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Utilities for parsing and formatting Dremio hierarchical catalog paths.
 */
public final class DremioPathUtils {

    private DremioPathUtils() {
    }

    /**
     * Splits a Dremio JDBC schema path into individual unquoted path segments.
     * Supports double-quoted identifiers containing dots or escaped double quotes ({@code ""}),
     * as well as unquoted home space names containing an email address ({@code @user@domain.tld}).
     */
    @NotNull
    public static List<String> splitSchemaPath(@Nullable String rawSchemaName) {
        if (CommonUtils.isEmpty(rawSchemaName)) {
            return Collections.emptyList();
        }

        List<String> segments = new ArrayList<>();
        int startIndex = 0;

        // Handle unquoted email-based home spaces such as "@alice@example.com" or "@alice@example.com.folder"
        if (rawSchemaName.startsWith("@")) {
            int secondAt = rawSchemaName.indexOf('@', 1);
            int firstDot = rawSchemaName.indexOf('.');
            if (secondAt > 1 && (firstDot == -1 || firstDot > secondAt)) {
                int endOfEmail = firstDot == -1 ? -1 : rawSchemaName.indexOf('.', firstDot + 1);
                if (endOfEmail == -1) {
                    segments.add(rawSchemaName);
                    return segments;
                }
                segments.add(rawSchemaName.substring(0, endOfEmail));
                startIndex = endOfEmail + 1;
            }
        }

        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean hadQuotedSegment = false;
        int len = rawSchemaName.length();

        for (int i = startIndex; i < len; i++) {
            char c = rawSchemaName.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && rawSchemaName.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"' && current.isEmpty()) {
                inQuotes = true;
                hadQuotedSegment = true;
            } else if (c == '.') {
                if (!current.isEmpty() || hadQuotedSegment) {
                    segments.add(current.toString());
                    current.setLength(0);
                    hadQuotedSegment = false;
                }
            } else {
                current.append(c);
            }
        }

        if (!current.isEmpty() || hadQuotedSegment) {
            segments.add(current.toString());
        }

        return segments;
    }

    /**
     * Formats path segments as a Dremio SQL qualified identifier (for example {@code "my-source".team.folder}).
     */
    @NotNull
    public static String formatQualifiedPath(@Nullable DBPDataSource dataSource, @NotNull List<String> segments) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segments.size(); i++) {
            if (i > 0) {
                sb.append('.');
            }
            String segment = segments.get(i);
            if (dataSource != null) {
                sb.append(DBUtils.getQuotedIdentifier(dataSource, segment));
            } else {
                sb.append(quoteIdentifierFallback(segment));
            }
        }
        return sb.toString();
    }

    @NotNull
    private static String quoteIdentifierFallback(@NotNull String identifier) {
        if (identifier.isEmpty()) {
            return "\"\"";
        }
        boolean simple = Character.isLetter(identifier.charAt(0)) || identifier.charAt(0) == '_';
        for (int i = 1; simple && i < identifier.length(); i++) {
            char c = identifier.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_') {
                simple = false;
            }
        }
        if (simple) {
            return identifier;
        }
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }
}
