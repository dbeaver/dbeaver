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

import net.sf.jsqlparser.parser.CCJSqlParser;
import net.sf.jsqlparser.parser.CCJSqlParserConstants;
import net.sf.jsqlparser.parser.ParseException;
import net.sf.jsqlparser.parser.Token;
import net.sf.jsqlparser.parser.TokenMgrException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.GenericConstants;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericView;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPNamedObject2;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialect;

public class SQLiteView extends GenericView implements DBPNamedObject2 {

    private final boolean insertable;
    // Name used in the CREATE VIEW template generated for a new view
    @Nullable
    private String definitionViewName;

    public SQLiteView(GenericStructContainer container, @Nullable String tableName, @Nullable String tableType, @Nullable JDBCResultSet dbResult) {
        super(container, tableName, tableType, dbResult);
        if (dbResult != null && container.getDataSource() instanceof SQLiteDataSource source && source.supportsStrictTyping()) {
            String triggers = JDBCUtils.safeGetString(dbResult, "VIEW_TRIGGERS");
            String database = JDBCUtils.safeGetString(dbResult, "DB_NAME");
            insertable = triggers == null || database == null || hasInsertTrigger(source.getSQLDialect(), database, triggers);
        } else {
            insertable = true;
        }
    }

    @Override
    protected boolean isInsertSupported() {
        return insertable;
    }

    static boolean hasInsertTrigger(@NotNull SQLDialect dialect, @NotNull String database, @NotNull String triggers) {
        if (triggers.isEmpty()) {
            return false;
        }
        // Only inspect the header. An UPDATE trigger may contain INSERT statements in its body.
        for (String ddl : triggers.split("\0")) {
            if (ddl.isEmpty()) {
                continue;
            }
            try {
                CCJSqlParser lexer = new CCJSqlParser(ddl).withSquareBracketQuotation(true);
                for (Token token = lexer.getNextToken(); token.kind != CCJSqlParserConstants.EOF; token = lexer.getNextToken()) {
                    if ("INSTEAD".equalsIgnoreCase(token.image) && "OF".equalsIgnoreCase(lexer.getToken(1).image)) {
                        // A TEMP trigger can explicitly target another database via INSTEAD OF INSERT ON main.v.
                        if ("INSERT".equalsIgnoreCase(lexer.getToken(2).image)
                            && (!".".equals(lexer.getToken(5).image)
                                || database.equalsIgnoreCase(dialect.getUnquotedIdentifier(lexer.getToken(4).image)))) {
                            return true;
                        }
                        break;
                    }
                    if ("ON".equalsIgnoreCase(token.image)) {
                        break;
                    }
                }
            } catch (ParseException | TokenMgrException e) {
                // Preserve the existing capability if the driver cannot interpret the header.
                return true;
            }
        }
        return false;
    }

    @Override
    public void setObjectDefinitionText(@Nullable String source) {
        if (!isPersisted() && definitionViewName == null) {
            definitionViewName = getFullyQualifiedName(DBPEvaluationContext.DDL);
        }
        super.setObjectDefinitionText(source);
    }

    @Nullable
    @Override
    public String getDDL() {
        String ddl = super.getDDL();
        if (ddl == null || definitionViewName == null) {
            return ddl;
        }
        String viewName = getFullyQualifiedName(DBPEvaluationContext.DDL);
        String initialPrefix = GenericConstants.CREATE_VIEW_PREFIX + definitionViewName;
        int nameEnd = initialPrefix.length();
        if (viewName.equals(definitionViewName) || !ddl.startsWith(initialPrefix) || !isViewNameBoundary(ddl, nameEnd)) {
            return ddl;
        }
        return GenericConstants.CREATE_VIEW_PREFIX + viewName + ddl.substring(nameEnd);
    }

    private static boolean isViewNameBoundary(@NotNull String ddl, int offset) {
        return offset == ddl.length()
            || " \t\r\n\f(".indexOf(ddl.charAt(offset)) >= 0
            || ddl.startsWith(SQLConstants.SL_COMMENT, offset)
            || ddl.startsWith(SQLConstants.ML_COMMENT_START, offset);
    }

    @Override
    protected boolean isTruncateSupported() {
        return false;
    }
}
