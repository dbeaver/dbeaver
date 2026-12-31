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
package org.jkiss.dbeaver.ext.sqlite.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.DBPKeywordType;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.parser.SQLParserActionKind;
import org.jkiss.dbeaver.model.sql.parser.tokens.predicates.SQLTokenEntry;
import org.jkiss.dbeaver.model.sql.parser.tokens.predicates.TokenPredicateFactory;
import org.jkiss.dbeaver.model.sql.parser.tokens.predicates.TokenPredicateNode;
import org.jkiss.dbeaver.model.sql.parser.tokens.predicates.TokenPredicateSet;
import org.jkiss.dbeaver.model.sql.parser.tokens.predicates.TokenPredicatesCondition;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SQLiteSQLDialect extends GenericSQLDialect {

    private static final String[][] SQLITE_QUOTE_STRINGS = {
        {"\"", "\""},
        {"[", "]"},
        {"'", "'"},
        {"`", "`"}
    };

    private static final Set<String> PRECEDING_GLOB_KEYWORDS = Set.of(
        "SELECT", "WHERE", "AND", "OR", "NOT", "HAVING", "ON", "WHEN", "THEN", "ELSE", "CASE", "SET",
        "VALUES", "BY", "FROM", "JOIN", "INTO", "UPDATE", "INSERT", "DELETE", "LIMIT", "OFFSET", "IN", "IS",
        "EXISTS", "LIKE", "GLOB", "BETWEEN", "CHECK", "DEFAULT", "RETURNING", "AS", "DISTINCT", "ORDER",
        "GROUP", "UNION", "EXCEPT", "INTERSECT", "USING"
    );
    private static final Set<String> FOLLOWING_GLOB_KEYWORDS = Set.of(
        "FROM", "WHERE", "GROUP", "ORDER", "HAVING", "LIMIT", "OFFSET", "UNION", "EXCEPT", "INTERSECT",
        "ON", "USING", "AND", "OR", "IS", "IN", "BETWEEN", "LIKE", "GLOB", "AS", "THEN", "ELSE", "END",
        "WHEN", "RETURNING", "INTO"
    );

    public SQLiteSQLDialect() {
        super("SQLite", "sqlite");
        systemCatalog = (schema, table) -> table.toLowerCase(Locale.ROOT).startsWith("sqlite_");
        addKeywords(Set.of("STRICT"), DBPKeywordType.OTHER);
    }

    @NotNull
    @Override
    public String escapeScriptValue(DBSTypedObject attribute, @NotNull Object value, @NotNull String strValue) {
        if (CommonUtils.isNaN(value) || CommonUtils.isInfinite(value)) {
            // SQLite doesn't have special literals for IEEE special values
            return "'" + value + "'";
        }
        return super.escapeScriptValue(attribute, value, strValue);
    }

    @Override
    public void initDriverSettings(
        @NotNull JDBCSession session,
        @NotNull JDBCDataSource dataSource,
        @NotNull JDBCDatabaseMetaData metaData
    ) {
        super.initDriverSettings(session, dataSource, metaData);
        cachedDialectSkipTokenPredicates = makeDialectSkipTokenPredicates(dataSource);
    }

    @NotNull
    @Override
    protected TokenPredicateSet makeDialectSkipTokenPredicatesImpl(
        @NotNull JDBCDataSource dataSource,
        @NotNull TokenPredicateFactory tt
    ) {
        // A trigger body is the only BEGIN ... END block in SQLite, elsewhere BEGIN starts a transaction.
        // So the block opens at BEGIN only in CREATE TRIGGER. Each statement of the body ends with a semicolon,
        // so the END after a semicolon closes the body, while the END of a CASE expression never follows one.
        // The semicolon is matched by its text alone, because the editor may stop treating it as a delimiter
        // after these predicates are built.
        TokenPredicateNode createTrigger = tt.sequence(
            "CREATE",
            tt.optional(tt.alternative("TEMP", "TEMPORARY")),
            "TRIGGER"
        );
        TokenPredicateNode semicolon = new SQLTokenEntry(SQLConstants.DEFAULT_STATEMENT_DELIMITER, null, false);
        return TokenPredicateSet.of(
            new TokenPredicatesCondition(SQLParserActionKind.BEGIN_BLOCK, createTrigger, tt.sequence(SQLConstants.BLOCK_BEGIN)),
            new TokenPredicatesCondition(SQLParserActionKind.END_BLOCK, createTrigger, tt.sequence(semicolon, SQLConstants.BLOCK_END))
        );
    }

    @Override
    protected void loadFunctions(JDBCSession session, JDBCDatabaseMetaData metaData, Set<String> allFunctions) throws DBException, SQLException {
        allFunctions.addAll(List.of(
            "AVG",
            "COUNT",
            "MAX",
            "MIN",
            "SUM",
            "GROUP",
            "SUBSTR",
            "TRIM",
            "LTRIM",
            "RTRIM",
            "LENGTH",
            "REPLACE",
            "UPPER",
            "LOWER",
            "INSTR",
            "COALESCE",
            "IFNULL",
            "IIF",
            "NULLIF",
            "SQlite",
            "DATE",
            "TIME",
            "DATETIME",
            "JULIANDAY",
            "STRFTIME",
            "ABS",
            "RANDOM",
            "ROUND"
        ));
        super.loadFunctions(session, metaData, allFunctions);
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }

    public String[][] getIdentifierQuoteStrings() {
        return SQLITE_QUOTE_STRINGS;
    }

    @Override
    public boolean supportsAlterTableStatement() {
        return false;
    }

    @NotNull
    @Override
    public MultiValueInsertMode getDefaultMultiValueInsertMode()
    {
        return MultiValueInsertMode.GROUP_ROWS;
    }

    @Override
    public boolean supportsInsertAllDefaultValuesStatement() {
        return true;
    }

    @Override
    public boolean supportsIndexCreateAndDrop() {
        return true;
    }

    @Override
    public String[][] getBlockBoundStrings() {
        return null;
    }

    @NotNull
    @Override
    public String normalizeQueryForParser(@NotNull String queryText) {
        // JSQLParser does not recognize SQLite's GLOB operator, so replace it outside literals and comments
        StringBuilder result = null;
        int length = queryText.length();
        int index = 0;
        while (index < length) {
            char ch = queryText.charAt(index);
            if (ch == '\'' || ch == '"' || ch == '`') {
                index = skipQuoted(queryText, index, ch);
            } else if (ch == '[') {
                int end = queryText.indexOf(']', index + 1);
                index = end < 0 ? length : end + 1;
            } else if (ch == '-' && index + 1 < length && queryText.charAt(index + 1) == '-') {
                int end = queryText.indexOf('\n', index + 2);
                index = end < 0 ? length : end + 1;
            } else if (ch == '/' && index + 1 < length && queryText.charAt(index + 1) == '*') {
                int end = queryText.indexOf("*/", index + 2);
                index = end < 0 ? length : end + 2;
            } else if ((ch == 'G' || ch == 'g')
                && index + 4 <= length
                && queryText.regionMatches(true, index, "GLOB", 0, 4)
                && isWordBoundary(queryText, index - 1)
                && isWordBoundary(queryText, index + 4)
                && isGlobOperator(queryText, index)) {
                if (result == null) {
                    result = new StringBuilder(queryText);
                }
                // JSQLParser does not support GLOB, LIKE has the same structure and length
                result.replace(index, index + 4, "LIKE");
                index += 4;
            } else {
                index++;
            }
        }
        return result == null ? queryText : result.toString();
    }

    private static int skipQuoted(@NotNull String text, int start, char quote) {
        int index = start + 1;
        while (index < text.length()) {
            if (text.charAt(index) == quote) {
                if (index + 1 < text.length() && text.charAt(index + 1) == quote) {
                    index += 2;
                    continue;
                }
                return index + 1;
            }
            index++;
        }
        return text.length();
    }

    private static boolean isWordBoundary(@NotNull String text, int index) {
        if (index < 0 || index >= text.length()) {
            return true;
        }
        char ch = text.charAt(index);
        return !Character.isLetterOrDigit(ch) && ch != '_';
    }

    private static boolean isGlobOperator(@NotNull String text, int index) {
        int prev = index - 1;
        while (prev >= 0 && Character.isWhitespace(text.charAt(prev))) {
            prev--;
        }
        if (prev < 0) {
            return false;
        }
        char prevChar = text.charAt(prev);
        if (prevChar == '.') {
            return false;
        }
        if (!(Character.isLetterOrDigit(prevChar) || prevChar == '_' || prevChar == ')' || prevChar == '\'' || prevChar == '"' || prevChar == '`' || prevChar == ']')) {
            return false;
        }
        if (Character.isLetter(prevChar) || prevChar == '_') {
            int wordStart = prev;
            while (wordStart > 0 && (Character.isLetterOrDigit(text.charAt(wordStart - 1)) || text.charAt(wordStart - 1) == '_')) {
                wordStart--;
            }
            String prevWord = text.substring(wordStart, prev + 1).toUpperCase(Locale.ROOT);
            if (PRECEDING_GLOB_KEYWORDS.contains(prevWord)) {
                if (!"NOT".equals(prevWord)) {
                    return false;
                }
                int beforeNot = wordStart - 1;
                while (beforeNot >= 0 && Character.isWhitespace(text.charAt(beforeNot))) {
                    beforeNot--;
                }
                if (beforeNot < 0) {
                    return false;
                }
                char beforeNotChar = text.charAt(beforeNot);
                if (!(Character.isLetterOrDigit(beforeNotChar) || beforeNotChar == '_' || beforeNotChar == ')' || beforeNotChar == '\'' || beforeNotChar == '"' || beforeNotChar == '`' || beforeNotChar == ']')) {
                    return false;
                }
                if (Character.isLetter(beforeNotChar) || beforeNotChar == '_') {
                    int w2Start = beforeNot;
                    while (w2Start > 0 && (Character.isLetterOrDigit(text.charAt(w2Start - 1)) || text.charAt(w2Start - 1) == '_')) {
                        w2Start--;
                    }
                    String beforeNotWord = text.substring(w2Start, beforeNot + 1).toUpperCase(Locale.ROOT);
                    if (PRECEDING_GLOB_KEYWORDS.contains(beforeNotWord)) {
                        return false;
                    }
                }
            }
        }
        int next = index + 4;
        while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
            next++;
        }
        if (next >= text.length()) {
            return false;
        }
        char nextChar = text.charAt(next);
        if (nextChar == '\'' || nextChar == '"' || nextChar == '`' || nextChar == '[' || nextChar == '(' || nextChar == '?' || nextChar == ':' || nextChar == '@' || nextChar == '-' || nextChar == '+' || nextChar == '.' || Character.isDigit(nextChar)) {
            return true;
        }
        if (Character.isLetter(nextChar) || nextChar == '_') {
            int nextEnd = next;
            while (nextEnd < text.length() && (Character.isLetterOrDigit(text.charAt(nextEnd)) || text.charAt(nextEnd) == '_')) {
                nextEnd++;
            }
            String nextWord = text.substring(next, nextEnd).toUpperCase(Locale.ROOT);
            return !FOLLOWING_GLOB_KEYWORDS.contains(nextWord);
        }
        return false;
    }
}
