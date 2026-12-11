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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Utilities for parsing and formatting Dremio hierarchical catalog paths.
 */
public final class DremioPathUtils {

    private DremioPathUtils() {
    }

    /**
     * Splits a Dremio JDBC schema path into individual unquoted path segments.
     * Supports double-quoted identifiers containing dots or escaped double quotes ({@code ""}),
     * as well as unquoted home space names containing email addresses with dotted local parts
     * or multi-label domains (for example {@code @first.last@example.co.uk}).
     */
    @NotNull
    public static List<String> splitSchemaPath(@Nullable String rawSchemaName) {
        return splitSchemaPath(rawSchemaName, Collections.emptyList());
    }

    /**
     * Splits a Dremio JDBC schema path into individual unquoted path segments using known
     * email-based home space roots to disambiguate unquoted subfolders beneath multi-label domains.
     */
    @NotNull
    public static List<String> splitSchemaPath(
        @Nullable String rawSchemaName,
        @NotNull Collection<String> knownHomeSpaces
    ) {
        if (CommonUtils.isEmpty(rawSchemaName)) {
            return Collections.emptyList();
        }

        List<String> segments = new ArrayList<>();
        int startIndex = 0;

        if (rawSchemaName.startsWith("@")) {
            String matchedHome = findMatchingHomeSpace(rawSchemaName, knownHomeSpaces);
            if (matchedHome != null) {
                segments.add(matchedHome);
                if (matchedHome.length() == rawSchemaName.length()) {
                    return segments;
                }
                startIndex = matchedHome.length() + 1;
            } else {
                int emailEnd = findUnquotedEmailHomeEnd(rawSchemaName);
                if (emailEnd > 0) {
                    segments.add(rawSchemaName.substring(0, emailEnd));
                    if (emailEnd == rawSchemaName.length()) {
                        return segments;
                    }
                    startIndex = emailEnd + 1;
                }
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
     * Extracts root email-based home spaces (such as {@code @first.last@example.co.uk}) from a
     * full list of raw JDBC schema names, ordered longest-first for prefix matching.
     */
    @NotNull
    public static List<String> extractKnownHomeSpaces(@NotNull Collection<String> rawSchemaNames) {
        Set<String> candidateSet = new LinkedHashSet<>();
        for (String rawName : rawSchemaNames) {
            if (CommonUtils.isEmpty(rawName)) {
                continue;
            }
            if (rawName.startsWith("@")) {
                if (isEmailHomeSpaceCandidate(rawName)) {
                    candidateSet.add(rawName);
                }
            } else if (rawName.startsWith("\"@")) {
                List<String> parsed = splitSchemaPath(rawName, Collections.emptyList());
                if (!parsed.isEmpty() && isEmailHomeSpaceCandidate(parsed.get(0))) {
                    candidateSet.add(parsed.get(0));
                }
            }
        }
        if (candidateSet.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> sortedByLengthAsc = new ArrayList<>(candidateSet);
        sortedByLengthAsc.sort(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()));

        List<String> roots = new ArrayList<>();
        for (String candidate : sortedByLengthAsc) {
            boolean isChildOfKnownRoot = false;
            for (String root : roots) {
                if (candidate.length() > root.length()
                    && candidate.startsWith(root)
                    && candidate.charAt(root.length()) == '.'
                ) {
                    isChildOfKnownRoot = true;
                    break;
                }
            }
            if (!isChildOfKnownRoot) {
                roots.add(candidate);
            }
        }

        roots.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        return roots;
    }

    @Nullable
    private static String findMatchingHomeSpace(
        @NotNull String rawSchemaName,
        @NotNull Collection<String> knownHomeSpaces
    ) {
        String bestMatch = null;
        for (String home : knownHomeSpaces) {
            if (CommonUtils.isEmpty(home) || home.length() > rawSchemaName.length()) {
                continue;
            }
            boolean exactOrPrefix = rawSchemaName.equals(home)
                || (rawSchemaName.startsWith(home) && rawSchemaName.charAt(home.length()) == '.');
            if (exactOrPrefix && (bestMatch == null || home.length() > bestMatch.length())) {
                bestMatch = home;
            }
        }
        return bestMatch;
    }

    /**
     * Finds the end index of an unquoted email-based home space prefix such as
     * {@code @first.last@example.co.uk}, stopping only before a non-DNS-label segment
     * (for example a quoted folder or an identifier containing underscores).
     */
    private static int findUnquotedEmailHomeEnd(@NotNull String rawSchemaName) {
        int secondAt = rawSchemaName.indexOf('@', 1);
        if (secondAt <= 1 || !isValidEmailLocalPart(rawSchemaName, 1, secondAt)) {
            return -1;
        }
        int len = rawSchemaName.length();
        int domainStart = secondAt + 1;
        if (domainStart >= len) {
            return -1;
        }

        int pos = domainStart;
        int lastValidEnd = -1;
        while (pos < len) {
            int nextDot = rawSchemaName.indexOf('.', pos);
            int labelEnd = nextDot == -1 ? len : nextDot;
            if (!isValidDnsLabel(rawSchemaName, pos, labelEnd)) {
                break;
            }
            lastValidEnd = labelEnd;
            if (nextDot == -1) {
                break;
            }
            pos = nextDot + 1;
        }

        return lastValidEnd;
    }

    private static boolean isEmailHomeSpaceCandidate(@NotNull String value) {
        return value.startsWith("@") && findUnquotedEmailHomeEnd(value) == value.length();
    }

    private static boolean isValidEmailLocalPart(@NotNull String value, int start, int end) {
        if (end <= start) {
            return false;
        }
        for (int i = start; i < end; i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '@' || Character.isWhitespace(c)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidDnsLabel(@NotNull String value, int start, int end) {
        if (end <= start) {
            return false;
        }
        if (value.charAt(start) == '-' || value.charAt(end - 1) == '-') {
            return false;
        }
        for (int i = start; i < end; i++) {
            char c = value.charAt(i);
            boolean isAsciiAlnum = (c >= 'a' && c <= 'z')
                || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9');
            if (!isAsciiAlnum && c != '-') {
                return false;
            }
        }
        return true;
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
