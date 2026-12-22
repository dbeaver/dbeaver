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

import net.sf.jsqlparser.parser.CCJSqlParser;
import net.sf.jsqlparser.parser.CCJSqlParserConstants;
import net.sf.jsqlparser.parser.ParseException;
import net.sf.jsqlparser.parser.Token;
import net.sf.jsqlparser.parser.TokenMgrException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdUtils;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericView;
import org.jkiss.dbeaver.ext.generic.model.TableCache;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObjectWithScript;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;

import java.util.*;

public class FireBirdView extends GenericView implements FireBirdTableBase, DBSObjectWithScript, DBSView {

    // Null for read-only views, empty for an INSERT trigger, otherwise the single source relation.
    @Nullable
    private final String insertSource;
    private String ownerName;
    private Map<String, FireBirdColumnDomain> columnDomains;

    public FireBirdView(GenericStructContainer container, @Nullable String tableName, @Nullable String tableType, @Nullable JDBCResultSet dbResult) {
        super(container, tableName, tableType, dbResult);

        String source = dbResult == null ? "" : JDBCUtils.safeGetStringTrimmed(dbResult, "INSERT_SOURCE");
        insertSource = source != null && !source.isEmpty() && isDistinct(JDBCUtils.safeGetString(dbResult, "VIEW_HEADER"))
            ? null : source;
        if (dbResult != null) {
            ownerName = JDBCUtils.safeGetStringTrimmed(dbResult, "RDB$OWNER_NAME");
        }
    }

    @Override
    protected boolean isInsertSupported() {
        TableCache cache = getContainer().getTableCache();
        String source = insertSource;
        int remaining = cache.getCacheSize();
        while (source != null && !source.isEmpty() && cache.getCachedObject(source) instanceof FireBirdView parent) {
            if (--remaining < 0) {
                return false; // Cyclic view reference
            }
            source = parent.insertSource;
        }
        return source != null;
    }

    private static boolean isDistinct(@Nullable String header) {
        if (header == null) {
            return false;
        }
        try {
            CCJSqlParser lexer = new CCJSqlParser(header);
            // Firebird allows FIRST and SKIP between SELECT and DISTINCT.
            if (lexer.getNextToken().kind != CCJSqlParserConstants.K_SELECT) {
                return false;
            }
            Token token = lexer.getNextToken();
            while (token.kind == CCJSqlParserConstants.K_FIRST || token.kind == CCJSqlParserConstants.K_SKIP) {
                lexer.PrimaryExpression();
                token = lexer.getNextToken();
            }
            return token.kind == CCJSqlParserConstants.K_DISTINCT;
        } catch (ParseException | TokenMgrException e) {
            return false;
        }
    }

    @Override
    public boolean isView() {
        return true;
    }

    @Property(viewable = true, order = 20)
    public String getOwnerName() {
        return ownerName;
    }

    @Override
    public synchronized List<FireBirdTableColumn> getAttributes(@NotNull DBRProgressMonitor monitor) throws DBException {
        Collection<? extends GenericTableColumn> childColumns = super.getAttributes(monitor);
        if (childColumns == null) {
            return Collections.emptyList();
        }
        List<FireBirdTableColumn> columns = new ArrayList<>();
        for (GenericTableColumn gtc : childColumns) {
            columns.add((FireBirdTableColumn) gtc);
        }
        columns.sort(DBUtils.orderComparator());
        return columns;
    }

    @Nullable
    @Override
    public FireBirdColumnDomain getColumnDomain(@NotNull DBRProgressMonitor monitor, @NotNull FireBirdTableColumn column) throws DBException {
        if (columnDomains == null) {
            columnDomains = FireBirdUtils.readColumnDomains(monitor, this);
        }
        return columnDomains.get(column.getName());
    }

    @Override
    public void setColumnDomains(@NotNull Map<String, FireBirdColumnDomain> columnDomains) {
        this.columnDomains = columnDomains;
    }

    /**
     * Objects this view depends on, from RDB$DEPENDENCIES
     */
    @NotNull
    public List<FireBirdDependency> getDependencies(@NotNull DBRProgressMonitor monitor) throws DBException {
        return FireBirdDependency.readDependencies(monitor, this, FireBirdDependency.RELATION_TYPES, false);
    }

    /**
     * Objects that use this view, from RDB$DEPENDENCIES
     */
    @NotNull
    public List<FireBirdDependency> getDependents(@NotNull DBRProgressMonitor monitor) throws DBException {
        return FireBirdDependency.readDependencies(monitor, this, FireBirdDependency.RELATION_TYPES, true);
    }
}
