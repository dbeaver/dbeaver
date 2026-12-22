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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPKeywordType;
import org.jkiss.dbeaver.model.data.DBDBinaryFormatter;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.data.formatters.BinaryFormatterHexString;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedure;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameter;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameterKind;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.utils.CommonUtils;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

public class FireBirdSQLDialect extends GenericSQLDialect {

    private static final char ALTERNATIVE_QUOTE_PREFIX = 'q';
    private static final String ALTERNATIVE_QUOTE_OPEN = "([{<";
    private static final String ALTERNATIVE_QUOTE_CLOSE = ")]}>";

    private boolean supportsAsBeforeTableAlias = true;

    private static final String[] FB_BLOCK_HEADERS = new String[]{
        "EXECUTE BLOCK",
    };

    private static final String[][] FB_BEGIN_END_BLOCK = new String[][]{
        {"BEGIN", "END"},
    };

    private static final String[] DDL_KEYWORDS = new String[]{
        "CREATE", "ALTER", "DROP", "RECREATE", "COMMENT"
    };

    // Firebird-specific keywords not covered by JDBC metadata or the generic dialect.
    // Covers Firebird 3.0 baseline plus 4.0/5.0 additions (LATERAL, SKIP LOCKED, etc.).
    private static final String[] FIREBIRD_KEYWORDS = new String[]{
        "ACCENT",
        "AUTONOMOUS",
        "BINARY",
        "BLOCK",
        "BODY",
        "BOOLEAN",
        "BREAK",
        "COMMENT",
        "COMPUTED",
        "CONNECTIONS",
        "CONTAINING",
        "CORR",
        "COVAR_POP",
        "COVAR_SAMP",
        "CURRENT_ROLE",
        "CURRENT_USER",
        "DECFLOAT",
        "DEFINER",
        "DELETING",
        "DETERMINISTIC",
        "DOMAIN",
        "EXCEPTION",
        "FETCH",
        "FOLLOWING",
        "GDSCODE",
        "GENERATED",
        "GENERATOR",
        "IDENTITY",
        "INSERTING",
        "INT128",
        "INVOKER",
        "LATERAL",
        "LOCALTIME",
        "LOCALTIMESTAMP",
        "LOCKED",
        "MATCHED",
        "MERGE",
        "NCHAR",
        "OFFSET",
        "OPTIMIZE",
        "OVER",
        "OVERRIDING",
        "PACKAGE",
        "PARTITION",
        "PERCENT",
        "PRECEDING",
        "RANGE",
        "RECREATE",
        "REGR_AVGX",
        "REGR_AVGY",
        "REGR_COUNT",
        "REGR_INTERCEPT",
        "REGR_R2",
        "REGR_SLOPE",
        "REGR_SXX",
        "REGR_SXY",
        "REGR_SYY",
        "RETURNING",
        "ROWS",
        "SCROLL",
        "SECURITY",
        "SIMILAR",
        "SKIP",
        "SQLCODE",
        "SQLSTATE",
        "STARTING",
        "STDDEV_POP",
        "STDDEV_SAMP",
        "TIES",
        "TRANSACTION",
        "UNBOUNDED",
        "UPDATING",
        "USING",
        "VALUE",
        "VARBINARY",
        "VAR_POP",
        "VAR_SAMP",
        "WEEKDAY",
        "WINDOW",
        "YEARDAY",
    };

    // Firebird built-in scalar, aggregate, and window functions.
    // Includes functions available since Firebird 2.x through 5.0.
    private static final String[] FIREBIRD_FUNCTIONS = {
        // Math functions
        "ABS",
        "ACOS",
        "ACOSH",
        "ASIN",
        "ASINH",
        "ATAN",
        "ATAN2",
        "ATANH",
        "CEIL",
        "CEILING",
        "COS",
        "COSH",
        "EXP",
        "FLOOR",
        "LN",
        "LOG",
        "LOG10",
        "MOD",
        "PI",
        "POWER",
        "SIGN",
        "SIN",
        "SINH",
        "SQRT",
        "TAN",
        "TANH",
        "TRUNC",
        // String functions
        "ASCII_CHAR",
        "ASCII_VAL",
        "BIT_LENGTH",
        "CHAR_LENGTH",
        "CHARACTER_LENGTH",
        "HASH",
        "LEFT",
        "LOWER",
        "LPAD",
        "OCTET_LENGTH",
        "OVERLAY",
        "POSITION",
        "REPLACE",
        "REVERSE",
        "RIGHT",
        "RPAD",
        "SUBSTRING",
        "TRIM",
        "UPPER",
        // Date/time functions
        "DATEADD",
        "DATEDIFF",
        "EXTRACT",
        "FIRST_DAY",
        "LAST_DAY",
        // Conditional / type functions
        "CAST",
        "COALESCE",
        "DECODE",
        "IIF",
        "MAXVALUE",
        "MINVALUE",
        "NULLIF",
        // UUID functions
        "CHAR_TO_UUID",
        "GEN_UUID",
        "UUID_TO_CHAR",
        // Context functions
        "RDB$GET_CONTEXT",
        "RDB$SET_CONTEXT",
        // Binary / bitwise functions
        "BIN_AND",
        "BIN_NOT",
        "BIN_OR",
        "BIN_SHL",
        "BIN_SHR",
        "BIN_XOR",
        // Aggregate functions
        "LIST",
        // BLOB functions
        "BLOB_APPEND",
        // Miscellaneous
        "GEN_ID",
        "RAND",
        // Window functions (FB 3.0+)
        "ROW_NUMBER",
        "RANK",
        "DENSE_RANK",
        "LAG",
        "LEAD",
        "FIRST_VALUE",
        "LAST_VALUE",
        // Window functions (FB 4.0+)
        "CUME_DIST",
        "NTH_VALUE",
        "NTILE",
        "PERCENT_RANK",
        // Cryptographic functions (FB 4.0+)
        "BASE64_DECODE",
        "BASE64_ENCODE",
        "CRYPT_HASH",
        "DECRYPT",
        "ENCRYPT",
        "HEX_DECODE",
        "HEX_ENCODE",
        "MAKE_DBKEY",
        "RSA_DECRYPT",
        "RSA_ENCRYPT",
        "RSA_SIGN_HASH",
        "RSA_VERIFY_HASH",
        // FB 5.0 functions
        "UNICODE_CHAR",
        "UNICODE_VAL",
    };

    public FireBirdSQLDialect() {
        super("Firebird", "firebird");
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DialectFeatures.INSTANCE;
    }

    private static class DialectFeatures extends AbstractSQLDialectFeatures {
        static final DialectFeatures INSTANCE = new DialectFeatures();

        @NotNull
        @Override
        public Set<String> getSignatureModifierKeywords() {
            return Set.of();
        }

        @NotNull
        @Override
        public ProceduralSyntaxFamily getProceduralSyntaxFamily() {
            return ProceduralSyntaxFamily.FIREBIRD_PSQL;
        }

        @NotNull
        @Override
        public TrailingSelectIntoSupport getTrailingSelectIntoSupport() {
            return TrailingSelectIntoSupport.PROCEDURAL;
        }

        /** PSQL declarations precede the BEGIN block and belong to the surrounding module.
         *
         * @see <a href="https://firebirdsql.org/file/documentation/chunk/en/refdocs/fblangref40/fblangref40-psql.html">PSQL module body</a>
         */
        @NotNull
        @Override
        public LocalVariableVisibility getLocalVariableVisibility(@NotNull SQLDialectFeatures.LocalVariableKind kind) {
            return LocalVariableVisibility.PROGRAM;
        }
    }

    @NotNull
    @Override
    public String[] getDDLKeywords() {
        return DDL_KEYWORDS;
    }

    @Override
    public String[] getBlockHeaderStrings() {
        return FB_BLOCK_HEADERS;
    }

    @Override
    public String[][] getBlockBoundStrings() {
        return FB_BEGIN_END_BLOCK;
    }

    public void initDriverSettings(JDBCSession session, JDBCDataSource dataSource, JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        if (!dataSource.isServerVersionAtLeast(2, 0)) {
            supportsAsBeforeTableAlias = false;
        }
        turnFunctionIntoKeyword("TRUNCATE");
        addKeywords(Arrays.asList(FIREBIRD_KEYWORDS), DBPKeywordType.KEYWORD);
        addFunctions(Arrays.asList(FIREBIRD_FUNCTIONS));
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }

    @Override
    public boolean supportsAliasInHaving() {
        return false;
    }

    @Override
    public boolean supportsAsKeywordBeforeAliasInFromClause() {
        return supportsAsBeforeTableAlias;
    }

    /**
     * Removes line comments from compact DDL without losing the rest of a multiline declaration.
     */
    @NotNull
    public static String removeLineComments(@NotNull String declaration) {
        int comment = findLineComment(declaration, 0);
        if (comment == -1) {
            return declaration;
        }
        StringBuilder result = new StringBuilder();
        int start = 0;
        while (comment != -1) {
            result.append(declaration, start, comment);
            int end = getLineEnd(declaration, comment);
            if (end == declaration.length()) {
                return result.toString().stripTrailing();
            }
            // Keep tokens on either side of the comment separate.
            if (!result.isEmpty() && !Character.isWhitespace(result.charAt(result.length() - 1))) {
                result.append(' ');
            }
            start = end + (declaration.startsWith("\r\n", end) ? 2 : 1);
            comment = findLineComment(declaration, start);
        }
        return result.append(declaration, start, declaration.length()).toString();
    }

    public static int findTrailingComment(@NotNull String declaration) {
        int commentPos = findLineComment(declaration, 0);
        // Keep the first comment of a trailing group. SQL after a comment (e.g. a CHECK closing
        // parenthesis) makes that comment part of the declaration instead.
        int trailingComment = commentPos;
        while (commentPos != -1) {
            int next = getLineEnd(declaration, commentPos);
            while (next < declaration.length() && Character.isWhitespace(declaration.charAt(next))) {
                next++;
            }
            if (next == declaration.length()) {
                break;
            }
            commentPos = findLineComment(declaration, next);
            if (commentPos != next) {
                trailingComment = commentPos;
            }
        }
        return trailingComment;
    }

    private static int getLineEnd(@NotNull String text, int pos) {
        while (pos < text.length() && text.charAt(pos) != '\n' && text.charAt(pos) != '\r') {
            pos++;
        }
        return pos;
    }

    static boolean endsInLineComment(@NotNull String text) {
        int start = 0;
        int comment;
        while ((comment = findLineComment(text, start)) != -1) {
            int end = getLineEnd(text, comment);
            if (end == text.length()) {
                return true;
            }
            start = end + 1;
        }
        return false;
    }

    private static int findLineComment(@NotNull String text, int start) {
        for (int i = start; i < text.length(); ) {
            if (text.startsWith(SQLConstants.SL_COMMENT, i)) {
                return i;
            }
            int next = skipLiteralOrComment(text, i);
            i = next == i ? i + 1 : next;
        }
        return -1;
    }

    /**
     * If a string literal, quoted name or comment starts at the given position, returns the position after its end
     * (the text length if it is not terminated). Otherwise returns the position itself.
     * A doubled quote inside a literal (escaped quote) is handled as the end of one literal and the start of the next.
     * Firebird 3+ alternative string literals ({@code q'{Bob's}'}) end only at their closing delimiter and a quote.
     */
    static int skipLiteralOrComment(@NotNull String text, int pos) {
        if (text.startsWith(SQLConstants.SL_COMMENT, pos)) {
            return getLineEnd(text, pos);
        }
        if (text.startsWith(SQLConstants.ML_COMMENT_START, pos)) {
            int depth = 1;
            int i = pos + SQLConstants.ML_COMMENT_START.length();
            while (i < text.length() && depth > 0) {
                if (text.startsWith(SQLConstants.ML_COMMENT_START, i)) {
                    depth++;
                    i += SQLConstants.ML_COMMENT_START.length();
                } else if (text.startsWith(SQLConstants.ML_COMMENT_END, i)) {
                    depth--;
                    i += SQLConstants.ML_COMMENT_END.length();
                } else {
                    i++;
                }
            }
            return i;
        }
        int alternativeEnd = skipAlternativeQuotedLiteral(text, pos);
        if (alternativeEnd != pos) {
            return alternativeEnd;
        }
        char c = text.charAt(pos);
        if (c == '\'' || c == '"') {
            int end = text.indexOf(c, pos + 1);
            return end < 0 ? text.length() : end + 1;
        }
        return pos;
    }

    /**
     * If an alternative string literal {@code q'<delimiter>...<delimiter>'} starts at the given position, returns the
     * position after its end (the text length if it is not terminated). Otherwise returns the position itself.
     * The delimiters (), [], {} and <> are paired, any other character closes the literal itself.
     */
    private static int skipAlternativeQuotedLiteral(@NotNull String text, int pos) {
        if (Character.toLowerCase(text.charAt(pos)) != ALTERNATIVE_QUOTE_PREFIX
            || pos + 2 >= text.length()
            || text.charAt(pos + 1) != '\''
            || (pos > 0 && isIdentifierPart(text.charAt(pos - 1)))) {
            return pos;
        }
        char openDelimiter = text.charAt(pos + 2);
        int pairIndex = ALTERNATIVE_QUOTE_OPEN.indexOf(openDelimiter);
        char closeDelimiter = pairIndex < 0 ? openDelimiter : ALTERNATIVE_QUOTE_CLOSE.charAt(pairIndex);
        int end = text.indexOf(closeDelimiter + "'", pos + 3);
        return end < 0 ? text.length() : end + 2;
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    @Override
    public boolean validIdentifierPart(char c, boolean quoted) {
        return super.validIdentifierPart(c, quoted) || c == '$';
    }

    @NotNull
    @Override
    protected String getStoredProcedureCallInitialClause(@NotNull DBSProcedure proc) {
        return "select * from " + proc.getFullyQualifiedName(DBPEvaluationContext.DML);
    }

    @Override
    public void generateStoredProcedureCall(
        @NotNull StringBuilder sql,
        @NotNull DBSProcedure proc,
        @Nullable Collection<? extends DBSProcedureParameter> parameters,
        boolean castParams
    ) {
        if (proc.getProcedureType() != DBSProcedureType.PROCEDURE) {
            super.generateStoredProcedureCall(sql, proc, parameters, castParams);
            return;
        }
        List<? extends DBSProcedureParameter> inputParameters = CommonUtils.safeCollection(parameters).stream()
            .filter(parameter -> parameter.getParameterKind() == DBSProcedureParameterKind.IN)
            .toList();
        String initialClause = parameters instanceof FireBirdProcedure.ProcedureParameters snapshot && snapshot.isExecutable()
            ? "execute procedure " + proc.getFullyQualifiedName(DBPEvaluationContext.DML)
            : getStoredProcedureCallInitialClause(proc);
        if (inputParameters.isEmpty()) {
            sql.append(initialClause).append(";\n\n");
        } else {
            super.generateStoredProcedureCall(sql, proc, inputParameters, castParams, initialClause);
        }
    }

    @Override
    public boolean supportsInsertAllDefaultValuesStatement() {
        return true;
    }

    @NotNull
    @Override
    public DBDBinaryFormatter getNativeBinaryFormatter() {
        return BinaryFormatterHexString.INSTANCE;
    }
}
