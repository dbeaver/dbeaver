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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private static final Pattern PARSER_TOKEN_PATTERN = Pattern.compile(
        "'(?:''|[^'])*'|\"(?:\"\"|[^\"])*\"|`(?:``|[^`])*`|\\[[^\\]]*\\]|--[^\\n]*|/\\*.*?\\*/"
            + "|[\\p{L}_$][\\p{L}\\p{N}_$]*|[0-9]+|\\S",
        Pattern.DOTALL
    );
    private static final String OPERAND_END_SYMBOLS = "'\"`" + "[)";
    private static final String OPERAND_START_SYMBOLS = "'\"`" + "[(?:@-+.";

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
        List<SqlToken> tokens = tokenizeForParser(queryText);
        StringBuilder result = null;
        for (int i = 0; i < tokens.size(); i++) {
            SqlToken token = tokens.get(i);
            if ("GLOB".equalsIgnoreCase(token.text()) && isGlobOperator(tokens, i)) {
                if (result == null) {
                    result = new StringBuilder(queryText);
                }
                result.replace(token.start(), token.end(), "LIKE");
            }
        }
        return result == null ? queryText : result.toString();
    }

    @NotNull
    private static List<SqlToken> tokenizeForParser(@NotNull String text) {
        Matcher matcher = PARSER_TOKEN_PATTERN.matcher(text);
        List<SqlToken> tokens = new ArrayList<>();
        while (matcher.find()) {
            String token = matcher.group();
            if (!token.startsWith("--") && !token.startsWith("/*")) {
                tokens.add(new SqlToken(token, matcher.start(), matcher.end()));
            }
        }
        return tokens;
    }

    private static boolean isGlobOperator(@NotNull List<SqlToken> tokens, int index) {
        return index > 0
            && index + 1 < tokens.size()
            && isOperandEnd(tokens, index - 1)
            && isOperandStart(tokens, index + 1);
    }

    private static boolean isOperandEnd(@NotNull List<SqlToken> tokens, int index) {
        if (index < 0) {
            return false;
        }
        String token = tokens.get(index).text();
        if (isWord(token)) {
            String upperToken = token.toUpperCase(Locale.ROOT);
            return !PRECEDING_GLOB_KEYWORDS.contains(upperToken)
                || "NOT".equals(upperToken) && isOperandEnd(tokens, index - 1);
        }
        char first = token.charAt(0);
        return OPERAND_END_SYMBOLS.indexOf(first) >= 0 || Character.isDigit(first);
    }

    private static boolean isOperandStart(@NotNull List<SqlToken> tokens, int index) {
        String token = tokens.get(index).text();
        if (isWord(token)) {
            return !FOLLOWING_GLOB_KEYWORDS.contains(token.toUpperCase(Locale.ROOT));
        }
        char first = token.charAt(0);
        return OPERAND_START_SYMBOLS.indexOf(first) >= 0 || Character.isDigit(first);
    }

    private static boolean isWord(@NotNull String token) {
        char first = token.charAt(0);
        return Character.isLetter(first) || first == '_' || first == '$';
    }

    private record SqlToken(@NotNull String text, int start, int end) {
    }
}
