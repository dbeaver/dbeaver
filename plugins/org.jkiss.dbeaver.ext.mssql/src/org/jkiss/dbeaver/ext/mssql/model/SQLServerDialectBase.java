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
package org.jkiss.dbeaver.ext.mssql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.mssql.SQLServerConstants;
import org.jkiss.dbeaver.ext.mssql.SQLServerUtils;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCSQLDialect;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialectDDLExtension;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectSchemaController;
import org.jkiss.dbeaver.model.sql.SQLScriptVariableScope;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLMultiWordRule;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLVariableRule;
import org.jkiss.dbeaver.model.sql.parser.tokens.SQLTokenType;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedure;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameter;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameterKind;
import org.jkiss.dbeaver.model.text.parser.TPRule;
import org.jkiss.dbeaver.model.text.parser.TPRuleProvider;
import org.jkiss.dbeaver.model.text.parser.TPTokenDefault;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;

public abstract class SQLServerDialectBase extends JDBCSQLDialect implements TPRuleProvider, SQLDialectDDLExtension, SQLDialectSchemaController {

    private static final String[][] TSQL_BEGIN_END_BLOCK = new String[][]{
        {SQLConstants.BLOCK_BEGIN, SQLConstants.BLOCK_END}
    };
    public static final String AUTO_INCREMENT_KEYWORD = "IDENTITY";
    // Variable that receives the return code in the generated procedure call script
    private static final String RETURN_VALUE_VARIABLE = "@return_value";

    private static final String[] SQLSERVER_EXTRA_KEYWORDS = new String[]{
        "LOGIN",
        "TOP",
        "SYNONYM",
        "PERSISTED",
        "NOLOCK"
    };

    private static final String[][] SQLSERVER_QUOTE_STRINGS = {
        {"[", "]"},
        {"\"", "\""},
    };
    private static final String[][] SYBASE_LEGACY_QUOTE_STRINGS = {
        {"\"", "\""},
    };

    private static final String[] EXEC_KEYWORDS = {"CALL", "EXEC", "EXECUTE"};

    private static final String[] PLAIN_TYPE_NAMES = {
        SQLServerConstants.TYPE_GEOGRAPHY,
        SQLServerConstants.TYPE_GEOMETRY,
        SQLServerConstants.TYPE_TIMESTAMP,
        SQLServerConstants.TYPE_IMAGE,
    };

    private static final String[] SQLSERVER_FUNCTIONS_DATETIME = new String[] {
        "CURRENT_TIMEZONE",
        "DATEPART",
        "DATEADD",
        "DATEDIFF",
        "DATEDIFF_BIG",
        "DATEFROMPARTS",
        "DATENAME",
        "DATETIMEFROMPARTS",
        "EOMONTH",
        "GETDATE",
        "GETUTCDATE",
        "ISDATE",
        "SYSDATETIMEOFFSET",
        "SYSUTCDATETIME",
        "SMALLDATETIMEFROMPARTS",
        "SWITCHOFFSET",
        "TIMEFROMPARTS",
        "TODATETIMEOFFSET"
    };

    private JDBCDataSource dataSource;
    private boolean isSqlServer;

    protected SQLServerDialectBase(String name, String id) {
        super(name, id);
    }

    public void initDriverSettings(JDBCSession session, JDBCDataSource dataSource, JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        super.addSQLKeywords(Arrays.asList(SQLSERVER_EXTRA_KEYWORDS));
        this.dataSource = dataSource;
        this.isSqlServer = SQLServerUtils.isDriverSqlServer(dataSource.getContainer().getDriver());

        addFunctions(Arrays.asList(SQLSERVER_FUNCTIONS_DATETIME));
        addFunctions(Collections.singleton("SQL_VARIANT"));
    }

    boolean isSapIQ() {
        return dataSource != null && SQLServerUtils.isSapIQ(dataSource);
    }

    @NotNull
    @Override
    public String[] getScriptDelimiters() {
        return new String[]{";", "GO"};
    }

    @NotNull
    @Override
    public String[] getBatchDelimiters() {
        return new String[] {"GO"};
    }

    @NotNull
    @Override
    public SQLScriptVariableScope getScriptVariableScope() {
        return SQLScriptVariableScope.BATCH;
    }

    @Override
    public boolean validIdentifierPart(char c, boolean quoted) {
        // SQL Server: All extra characters can be used in unquoted form
        return Character.isLetter(c) || Character.isDigit(c) || c == '_' || validCharacters.indexOf(c) != -1;

    }

    @NotNull
    @Override
    public String[] getExecuteKeywords() {
        return EXEC_KEYWORDS;
    }

    @NotNull
    @Override
    public String[] getParametersPrefixes() {
        return super.getParametersPrefixes();
        // Do not use @ as prefix - it can be used as a regular SQL construct (#5674)
        //return new String[] { "@" };
    }

    @Override
    public boolean isDelimiterAfterQuery() {
        return isSqlServer;
    }

    @Override
    public boolean needsDelimiterFor(String firstKeyword, String lastKeyword) {
        return SQLConstants.KEYWORD_MERGE.equalsIgnoreCase(firstKeyword) && lastKeyword != null;
    }

    @Override
    public boolean supportsSubqueries() {
        return true;
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }

    @Override
    public boolean supportsNestedComments() {
        return true;
    }

    public String[][] getIdentifierQuoteStrings() {
        if (dataSource != null && !isSqlServer && !dataSource.isServerVersionAtLeast(12, 6)) {
            // Old Sybase doesn't support square brackets - #7755
            return SYBASE_LEGACY_QUOTE_STRINGS;
        }
        // allow wider syntax by default
        return SQLSERVER_QUOTE_STRINGS;
    }

    @Override
    public String[][] getBlockBoundStrings() {
        return TSQL_BEGIN_END_BLOCK;
    }

    @NotNull
    @Override
    public MultiValueInsertMode getDefaultMultiValueInsertMode() {
        if (isSqlServer) {
            if (dataSource.isServerVersionAtLeast(SQLServerConstants.SQL_SERVER_2008_VERSION_MAJOR, 0)) {
                return MultiValueInsertMode.GROUP_ROWS;
            }
            return super.getDefaultMultiValueInsertMode();
        } else {
            return super.getDefaultMultiValueInsertMode();
        }
    }

    @Override
    public String getColumnTypeModifiers(
        @NotNull DBPDataSource dataSource,
        @NotNull DBSTypedObject column,
        @NotNull String typeName,
        @NotNull DBPDataKind dataKind
    ) {
        String lowerTypeName = typeName.toLowerCase(Locale.ENGLISH); // Workaround for generic data types
        if (dataKind == DBPDataKind.DATETIME || lowerTypeName.equals(SQLServerConstants.TYPE_DATETIMEOFFSET)) {
            // The datetimeoffset is the DATE type with the String data kind. Uses scale for the length property as other DATE types.
            switch (lowerTypeName) {
                case SQLServerConstants.TYPE_DATETIME2:
                case SQLServerConstants.TYPE_TIME:
                case SQLServerConstants.TYPE_DATETIMEOFFSET: {
                    Integer scale = column.getScale();
                    if (scale != null && scale >= 0 && scale < 7) {
                        return "(" + scale + ')';
                    }
                }
            }
        } else if (dataKind == DBPDataKind.STRING || dataKind == DBPDataKind.BINARY) {
            switch (lowerTypeName) {
                case SQLServerConstants.TYPE_BINARY:
                case SQLServerConstants.TYPE_CHAR:
                case SQLServerConstants.TYPE_NCHAR:
                case SQLServerConstants.TYPE_VARCHAR:
                case SQLServerConstants.TYPE_NVARCHAR:
                case SQLServerConstants.TYPE_SQL_VARIANT:
                case SQLServerConstants.TYPE_VARBINARY: {
                    long maxLength = column.getMaxLength();
                    int maxStringLength = CommonUtils.toInt(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_MAX_STRING_LENGTH));
                    if (maxLength == 0) {
                        return null;
                    } else if (maxLength == -1 || maxLength > maxStringLength) {
                        // -1 is (MAX) in SQL Server metadata; the maximum itself (e.g. varchar(8000)) is an explicit length
                        if (dataSource instanceof SQLServerDataSource) {
                            return "(MAX)";
                        } else {
                            return "(" + maxStringLength + ")";
                        }
                    } else {
                        return "(" + maxLength + ")";
                    }
                }
                case SQLServerConstants.TYPE_TEXT:
                case SQLServerConstants.TYPE_NTEXT:
                    // text and ntext don't have max length
                default:
                    return null;
            }
        } else if (ArrayUtils.contains(PLAIN_TYPE_NAMES, typeName)) {
            return null;
        } else if (dataKind == DBPDataKind.NUMERIC &&
            (SQLServerConstants.TYPE_NUMERIC.equals(lowerTypeName) || SQLServerConstants.TYPE_DECIMAL.equals(lowerTypeName))) {
            // numeric and decimal - are synonyms in sql server
            // The numeric precision has a range from 1 to 38. The default precision is 38.
            // The scale has a range from 0 to p (precision). The scale can be specified only if the precision is specified. By default, the scale is zero
            Integer precision = column.getPrecision();
            if (precision == null) {
                precision = 18; // Standard precision value for numeric/decimal types
            }
            if (precision < 1 || precision > SQLServerConstants.MAX_NUMERIC_PRECISION) {
                precision = SQLServerConstants.MAX_NUMERIC_PRECISION;
            }
            Integer scale = column.getScale();
            if (scale == null) {
                scale = 0; // Standard scale value for numeric/decimal types
            }
            if (scale > precision) {
                scale = precision;
            }
            return "(" + precision + "," + scale + ")";
        }

        return super.getColumnTypeModifiers(dataSource, column, typeName, dataKind);
    }

    @Override
    public void generateStoredProcedureCall(
        StringBuilder sql,
        DBSProcedure proc,
        Collection<? extends DBSProcedureParameter> parameters,
        boolean castParams
    ) {
        // Input parameters get a named placeholder; OUTPUT parameters are passed in variables
        // that are selected after the call, so their values show up in the results
        List<DBSProcedureParameter> callParameters = new ArrayList<>();
        List<DBSProcedureParameter> outParameters = new ArrayList<>();
        int maxParamLength = 0;
        for (DBSProcedureParameter param : parameters) {
            DBSProcedureParameterKind kind = param.getParameterKind();
            if (kind == DBSProcedureParameterKind.IN || kind == DBSProcedureParameterKind.OUT || kind == DBSProcedureParameterKind.INOUT) {
                callParameters.add(param);
                if (kind.isOutput()) {
                    outParameters.add(param);
                }
                maxParamLength = Math.max(maxParamLength, param.getName().length());
            }
        }
        String namedParameterPrefix = getNamedParameterPrefix(proc);
        String schemaName = proc.getContainer().getParentObject().getName();
        sql.append("USE [").append(schemaName).append("]\n");
        //sql.append("GO\n\n");
        sql.append("DECLARE ").append(RETURN_VALUE_VARIABLE).append(" int\n");
        for (DBSProcedureParameter param : outParameters) {
            sql.append("DECLARE ").append(param.getName()).append(" ").append(getParameterTypeName(param)).append("\n");
        }
        sql.append("\nEXEC\t").append(RETURN_VALUE_VARIABLE).append(" = [")
            .append(proc.getContainer().getName()).append("].[").append(proc.getName()).append("]\n");
        for (int i = 0; i < callParameters.size(); i++) {
            DBSProcedureParameter param = callParameters.get(i);
            String name = param.getName();
            String typeName = getParameterTypeName(param);
            String value;
            String comment;
            if (param.getParameterKind().isOutput()) {
                value = name + " " + SQLServerConstants.KEYWORD_OUTPUT;
                comment = "-- the " + name + " output value is selected after the call (" + typeName + ")\n";
            } else {
                // T-SQL parameter names start with '@': drop it so the placeholder reads :name rather than :_name
                value = namedParameterPrefix + CommonUtils.escapeIdentifier(
                    name.startsWith(SQLServerConstants.VARIABLE_PREFIX) ? name.substring(1) : name);
                comment = "-- put the " + name + " parameter value instead of '" + value + "' (" + typeName + ")\n";
            }
            sql.append("\t\t").append(name).append(" = ").append(value);
            if (i < (callParameters.size() - 1)) {
                sql.append(", ");
            } else {
                sql.append(" ");
            }
            int width = maxParamLength + 70 - name.length() / 2;
            sql.append(CommonUtils.fixedLengthString(comment, width));
        }
        sql.append("\nSELECT\t'Return Value' = ").append(RETURN_VALUE_VARIABLE);
        for (DBSProcedureParameter param : outParameters) {
            sql.append(",\n\t\t'").append(param.getName()).append("' = ").append(param.getName());
        }
        sql.append("\n\n");
        //sql.append("GO\n\n");
    }

    /**
     * Returns the parameter type with its own length, precision and scale (e.g. nvarchar(50)).
     * The parameter's data type only knows the defaults of the type (e.g. nvarchar(4000)).
     */
    @NotNull
    private static String getParameterTypeName(@NotNull DBSProcedureParameter param) {
        if (param instanceof DBSTypedObject typedParameter) {
            return typedParameter.getFullTypeName();
        }
        return param.getParameterType().getFullTypeName();
    }

    @Override
    public boolean isQuotedString(@NotNull String string) {
        if (string.length() >= 3 && string.charAt(0) == 'N') {
            // https://docs.microsoft.com/en-us/sql/t-sql/data-types/nchar-and-nvarchar-transact-sql
            return super.isQuotedString(string.substring(1));
        }
        return super.isQuotedString(string);
    }

    @NotNull
    @Override
    public String getQuotedString(@NotNull String string) {
        return 'N' + super.getQuotedString(string);
    }

    @NotNull
    @Override
    public String getUnquotedString(@NotNull String string) {
        if (string.length() >= 3 && string.charAt(0) == 'N') {
            // https://docs.microsoft.com/en-us/sql/t-sql/data-types/nchar-and-nvarchar-transact-sql
            return super.getUnquotedString(string.substring(1));
        }
        return super.getUnquotedString(string);
    }

    @NotNull
    @Override
    protected String quoteIdentifier(@NotNull String str, @NotNull String[][] quoteStrings) {
        return '[' + str.replace("]", "]]") + ']';
    }

    @Override
    public String getUnquotedIdentifier(String identifier) {
        return super.getUnquotedIdentifier(identifier).replace("]]", "]");
    }

    @Override
    public boolean isWordStart(int ch) {
        return super.isWordStart(ch) || ch == '#';
    }

    @Override
    public boolean isWordPart(int ch) {
        return super.isWordPart(ch) || ch == '#';
    }

    @Override
    public String[] getSingleLineComments() {
        if (!isSqlServer) {
            // Sybase supports double dash and double slash as single line comment indicators (and "%" - but not recommend to use it in documentation)
            return new String[] {SQLConstants.SL_COMMENT, "//"};
        } else {
            return super.getSingleLineComments();
        }
    }

    @NotNull
    @Override
    public TPRule[] extendRules(@Nullable DBPDataSourceContainer dataSource, @NotNull RulePosition position) {
        if (position == RulePosition.INITIAL) {
            return new TPRule[] {new TransactSQLBatchDelimiterRule()};
        }
        if (position == RulePosition.FINAL) {
            return new TPRule[] { new SQLVariableRule(this) };
        }
        if (position == RulePosition.KEYWORDS) {
            final TPTokenDefault keywordToken = new TPTokenDefault(SQLTokenType.T_KEYWORD);
            // https://docs.microsoft.com/en-us/sql/t-sql/language-elements/transactions-transact-sql
            return new TPRule[]{
                new SQLMultiWordRule(new String[]{"BEGIN", "DISTRIBUTED", "TRANSACTION"}, keywordToken),
                new SQLMultiWordRule(new String[]{"BEGIN", "DISTRIBUTED", "TRAN"}, keywordToken),
                new SQLMultiWordRule(new String[]{"BEGIN", "TRANSACTION"}, keywordToken),
                new SQLMultiWordRule(new String[]{"BEGIN", "TRAN"}, keywordToken)
            };
        }
        return new TPRule[0];
    }

    @Override
    public boolean supportsInsertAllDefaultValuesStatement() {
        return isSqlServer; // Sybase throws a syntax error on "DEFAULT" keyword
    }

    @Override
    public boolean supportsAliasInConditions() {
        return false;
    }

    @Override
    public String getOffsetLimitQueryPart(int offset, int limit) {
        return String.format("OFFSET %d ROWS FETCH NEXT %d ROWS ONLY", offset, limit);
    }

    @Nullable
    @Override
    public String getAutoIncrementKeyword() {
        return AUTO_INCREMENT_KEYWORD;
    }

    @Override
    public boolean supportsCreateIfExists() {
        return false;
    }

    @NotNull
    @Override
    public String getTimestampDataType() {
        return SQLServerConstants.TYPE_DATETIME;
    }

    @NotNull
    @Override
    public String getBigIntegerType() {
        return SQLServerConstants.TYPE_BIGINT;
    }

    @NotNull
    @Override
    public String getClobDataType() {
        return SQLServerConstants.TYPE_VARCHAR + "(max)";
    }

    @Override
    public String getNClobDataType() {
        return SQLServerConstants.TYPE_NVARCHAR + "(max)";
    }

    @NotNull
    @Override
    public String getBlobDataType() {
        return SQLServerConstants.TYPE_IMAGE;
    }

    @NotNull
    @Override
    public String getUuidDataType() {
        return SQLServerConstants.TYPE_UNIQUEIDENTIFIER;
    }

    @NotNull
    @Override
    public String getBooleanDataType() {
        return SQLServerConstants.TYPE_BIT;
    }

    @NotNull
    @Override
    public String getAlterColumnOperation() {
        return SQLServerConstants.OPERATION_ALTER;
    }

    @Override
    public boolean supportsAlterColumnSet() {
        return false;
    }

    @Override
    public boolean supportsAlterHasColumn() {
        return true;
    }

    @Override
    public String getNVarCharDataType() {
        return SQLServerConstants.TYPE_NVARCHAR;
    }

    @Override
    public String getTextDataType() {
        return getClobDataType();
    }

    @Override
    public boolean supportsNoActionIndex() {
        return true;
    }

    @Override
    public boolean needsDefaultDataTypes() {
        return false;
    }

    @NotNull
    @Override
    public String getSchemaExistQuery(@NotNull String schemaName) {
        // version is at least 2005
        return "SELECT 1 FROM sys.schemas WHERE name = " + getQuotedString(schemaName);
    }

    @NotNull
    @Override
    public String getCreateSchemaQuery(@NotNull String schemaName) {
        return "CREATE SCHEMA " + schemaName;
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DialectFeatures.INSTANCE;
    }

    protected static class DialectFeatures extends AbstractSQLDialectFeatures {
        private static final DialectFeatures INSTANCE = new DialectFeatures();

        @NotNull
        @Override
        public EnumSet<ProjectionAliasVisibilityScope> getProjectionAliasVisibilityScope() {
            return EnumSet.of(
                ProjectionAliasVisibilityScope.ORDER_BY
            );
        }
    }
}
