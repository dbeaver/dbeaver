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
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPKeywordType;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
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

    private static final SQLDialectFeatures DIALECT_FEATURES = new AbstractSQLDialectFeatures() {
        @NotNull
        @Override
        public DBPDataKind getHexadecimalLiteralDataKind() {
            return DBPDataKind.NUMERIC;
        }
    };

    private static final String[][] SQLITE_QUOTE_STRINGS = {
        {"\"", "\""},
        {"[", "]"},
        {"'", "'"},
        {"`", "`"}
    };

    public SQLiteSQLDialect() {
        super("SQLite", "sqlite");
        systemCatalog = (schema, table) -> table.toLowerCase(Locale.ROOT).startsWith("sqlite_");
        addKeywords(Set.of("STRICT"), DBPKeywordType.OTHER);
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DIALECT_FEATURES;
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
}
