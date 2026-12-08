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

package org.jkiss.dbeaver.ext.generic.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.GenericConstants;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCSQLDialect;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Generic data source info
 */
public class GenericSQLDialect extends JDBCSQLDialect {

    public static final String GENERIC_DIALECT_ID = "generic";

    private static final String[] EXEC_KEYWORDS =  { "EXEC", "CALL" };

    private List<String> executableCommentPrefixes = List.of();
    private String[] scriptDelimiters;
    private char stringEscapeCharacter = '\0';
    private String scriptDelimiterRedefiner;
    private boolean legacySQLDialect;
    private boolean supportsUpsert;
    private boolean quoteReservedWords;
    private boolean useSearchStringEscape;
    private DBPIdentifierCase unquotedCase;
    private DBPIdentifierCase quotedCase;
    private String dualTable;
    private String testSQL;
    private boolean hasDelimiterAfterQuery;
    private boolean hasDelimiterAfterBlock;
    private boolean callableQueryInBrackets;
    private boolean omitCatalogName;
    private boolean supportsMultiInsert;
    private boolean supportDelimiterInViews;

    public GenericSQLDialect() {
        super("Generic", "generic");
    }

    protected GenericSQLDialect(String name, String id) {
        super(name, id);
    }

    public void initDriverSettings(JDBCSession session, JDBCDataSource dataSource, JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        DBPDriver driver = dataSource.getContainer().getDriver();
        String delimitersString = CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_SCRIPT_DELIMITER));
        if (delimitersString.contains(",")) {
            scriptDelimiters = delimitersString.split(",");
        } else if (!CommonUtils.isEmpty(delimitersString)){
            scriptDelimiters = new String[]{delimitersString};
        }
        String escapeStr = CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_STRING_ESCAPE_CHAR));
        if (!CommonUtils.isEmpty(escapeStr)) {
            this.stringEscapeCharacter = escapeStr.charAt(0);
        }
        this.scriptDelimiterRedefiner =
            CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_SCRIPT_DELIMITER_REDEFINER), null);
        this.hasDelimiterAfterQuery = CommonUtils.toBoolean(driver.getDriverParameter(GenericConstants.PARAM_SQL_DELIMITER_AFTER_QUERY));
        this.hasDelimiterAfterBlock = CommonUtils.toBoolean(driver.getDriverParameter(GenericConstants.PARAM_SQL_DELIMITER_AFTER_BLOCK));
        this.legacySQLDialect = CommonUtils.toBoolean(driver.getDriverParameter(GenericConstants.PARAM_LEGACY_DIALECT));
        this.supportsUpsert = ((GenericDataSource)dataSource).getMetaModel().supportsUpsertStatement();
        if (this.supportsUpsert) {
            addSQLKeyword("UPSERT");
        }

        this.supportDelimiterInViews =
            CommonUtils.toBoolean(driver.getDriverParameter(GenericConstants.PARAM_SUPPORTS_DELIMITER_IN_VIEWS));

        String driverUnquotedCase = CommonUtils.toString(
            driver.getDriverParameter(GenericConstants.PARAM_STORED_UNQUOTED_CASE),
            null);
        if (!CommonUtils.isEmpty(driverUnquotedCase)) {
            unquotedCase = CommonUtils.valueOf(DBPIdentifierCase.class, driverUnquotedCase.toUpperCase());
        }

        String driverQuotedCase = CommonUtils.toString(
            driver.getDriverParameter(GenericConstants.PARAM_STORED_QUOTED_CASE),
            null);
        if (!CommonUtils.isEmpty(driverQuotedCase)) {
            quotedCase = CommonUtils.valueOf(DBPIdentifierCase.class, driverQuotedCase.toUpperCase());
        }

        this.useSearchStringEscape = CommonUtils.getBoolean(driver.getDriverParameter(GenericConstants.PARAM_USE_SEARCH_STRING_ESCAPE), false);

        this.quoteReservedWords = CommonUtils.getBoolean(driver.getDriverParameter(GenericConstants.PARAM_QUOTE_RESERVED_WORDS), true);
        this.testSQL = CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_QUERY_PING));
        if (CommonUtils.isEmpty(this.testSQL)) {
            this.testSQL = CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_QUERY_GET_ACTIVE_DB));
        }
        this.dualTable = CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_DUAL_TABLE));
        if (this.dualTable.isEmpty()) {
            this.dualTable = null;
        }
        this.omitCatalogName = CommonUtils.toBoolean(driver.getDriverParameter(GenericConstants.PARAM_OMIT_CATALOG_NAME));
        this.supportsMultiInsert = CommonUtils.toBoolean(driver.getDriverParameter(GenericConstants.PARAM_SUPPORTS_MULTI_INSERT));

        final String identifierQuotes = CommonUtils.toString(driver.getDriverParameter(GenericConstants.PARAM_IDENTIFIER_QUOTES));
        if (CommonUtils.isNotEmpty(identifierQuotes)) {
            setIdentifierQuoteString(
                Arrays.stream(identifierQuotes.split(","))
                    .map(pair -> pair.split(":"))
                    .toArray(String[][]::new)
            );
        }
    }

    @Override
    public void afterDataSourceInitialization(@NotNull DBPDataSource dataSource) {
        var type = dataSource.getContainer().getDriver().getDataSourceType();
        String typeId = type == null ? null : type.getId();
        var info = dataSource.getInfo();
        String product = info == null ? null : info.getDatabaseProductName();
        executableCommentPrefixes = "mysql".equals(typeId) || "mariadb".equals(typeId)
            || "MySQL".equalsIgnoreCase(product) || "MariaDB".equalsIgnoreCase(product)
            ? MYSQL_EXECUTABLE_COMMENT_PREFIXES : List.of();
    }

    @NotNull
    @Override
    public List<String> getExecutableCommentPrefixes() {
        return executableCommentPrefixes;
    }

    @NotNull
    @Override
    public String[] getScriptDelimiters() {
        return ArrayUtils.isEmpty(scriptDelimiters) ? super.getScriptDelimiters() : scriptDelimiters;
    }

    @Override
    public char getStringEscapeCharacter() {
        return stringEscapeCharacter;
    }

    @Override
    public String getScriptDelimiterRedefiner() {
        return scriptDelimiterRedefiner;
    }

    @Override
    public boolean supportsAliasInSelect() {
        return super.supportsAliasInSelect();
    }

    @Override
    public boolean isDelimiterAfterQuery() {
        return hasDelimiterAfterQuery;
    }

    @Override
    public boolean isDelimiterAfterBlock() {
        return hasDelimiterAfterBlock;
    }

    public boolean supportsDelimiterAfterViews() {
        return supportDelimiterInViews;
    }

    @NotNull
    @Override
    public DBPIdentifierCase storesUnquotedCase() {
        return Objects.requireNonNullElseGet(unquotedCase, super::storesUnquotedCase);
    }

    @NotNull
    @Override
    public DBPIdentifierCase storesQuotedCase() {
        return Objects.requireNonNullElseGet(quotedCase, super::storesQuotedCase);
    }

    @NotNull
    @Override
    public String[] getExecuteKeywords()
    {
        return EXEC_KEYWORDS;
    }

    public boolean isLegacySQLDialect() {
        return legacySQLDialect;
    }

    @Override
    public boolean supportsUpsertStatement() {
        return supportsUpsert;
    }

    @Override
    public boolean isQuoteReservedWords() {
        return quoteReservedWords;
    }

    @Override
    public String formatStoredProcedureCall(DBPDataSource dataSource, String sqlText) {
        if (callableQueryInBrackets) {
            return "{" + sqlText + "}";
        }
        return super.formatStoredProcedureCall(dataSource, sqlText);
    }

    @Override
    public String getTestSQL() {
        return testSQL;
    }

    @Nullable
    @Override
    public String getDualTableName() {
        return dualTable;
    }

    @NotNull
    @Override
    public String getSearchStringEscape() {
        if (useSearchStringEscape) {
            return super.getSearchStringEscape();
        } else {
            return "";
        }
    }

    // Some databases do not need specified catalog name in queries (like Informix), although the driver may not think so
    @Override
    public int getCatalogUsage() {
        if (omitCatalogName) {
            return USAGE_NONE;
        }
        return super.getCatalogUsage();
    }

    @NotNull
    @Override
    public MultiValueInsertMode getDefaultMultiValueInsertMode() {
        if (supportsMultiInsert) {
            return MultiValueInsertMode.GROUP_ROWS;
        }
        return super.getDefaultMultiValueInsertMode();
    }
}
