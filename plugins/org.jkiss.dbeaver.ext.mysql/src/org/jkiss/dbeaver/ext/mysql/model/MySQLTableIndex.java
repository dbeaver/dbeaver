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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPNamedObject2;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.struct.JDBCTableIndex;
import org.jkiss.dbeaver.model.meta.IPropertyValueListProvider;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndex;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndexColumn;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MySQLTableIndex
 */
public class MySQLTableIndex extends JDBCTableIndex<MySQLCatalog, MySQLTable> implements DBPNamedObject2, DBPScriptObject//, DBPOverloadedObject
{
    private static final Pattern PRIMARY_KEY_LINE = Pattern.compile("PRIMARY\\s+KEY\\s*\\(", Pattern.CASE_INSENSITIVE);
    // Group 1 is the index name: `quoted` (`` escapes a back-tick), "quoted" ("" escapes a quote) or bare
    private static final Pattern KEY_LINE = Pattern.compile(
        "(?:(?:UNIQUE|FULLTEXT|SPATIAL)\\s+)?(?:KEY|INDEX)\\s+(`(?:[^`]|``)*`|\"(?:[^\"]|\"\")*\"|[^\\s(]+)\\s*\\(",
        Pattern.CASE_INSENSITIVE);

    private boolean nonUnique;
    private String additionalInfo;
    private String indexComment;
    private long cardinality;
    private List<MySQLTableIndexColumn> columns;

    public MySQLTableIndex(
        MySQLTable table,
        boolean nonUnique,
        String indexName,
        DBSIndexType indexType,
        String comment,
        boolean persisted)
    {
        super(table.getContainer(), table, indexName, indexType, persisted);
        this.nonUnique = nonUnique;
        this.indexComment = comment;
    }

    // Copy constructor
    MySQLTableIndex(DBRProgressMonitor monitor, MySQLTable table, DBSTableIndex source) throws DBException {
        super(table.getContainer(), table, source, false);
        this.nonUnique = !source.isUnique();
        this.indexComment = source.getDescription();
        if (source instanceof MySQLTableIndex) {
            this.cardinality = ((MySQLTableIndex)source).cardinality;
            this.additionalInfo = ((MySQLTableIndex)source).additionalInfo;
        }
        List<? extends DBSTableIndexColumn> columns = source.getAttributeReferences(monitor);
        if (columns != null) {
            this.columns = new ArrayList<>(columns.size());
            for (DBSTableIndexColumn sourceColumn : columns) {
                this.columns.add(new MySQLTableIndexColumn(monitor, this, sourceColumn));
            }
        }
    }

    public MySQLTableIndex(MySQLTable parent, String indexName, DBSIndexType indexType, ResultSet dbResult) {
        super(
            parent.getContainer(),
            parent,
            indexName,
            indexType,
            true);
        this.nonUnique = JDBCUtils.safeGetInt(dbResult, MySQLConstants.COL_NON_UNIQUE) != 0;
        this.cardinality = JDBCUtils.safeGetLong(dbResult, "cardinality");
        this.indexComment = JDBCUtils.safeGetString(dbResult, "INDEX_COMMENT");
        this.additionalInfo = JDBCUtils.safeGetString(dbResult, MySQLConstants.COL_COMMENT);
    }

    @NotNull
    @Override
    public MySQLDataSource getDataSource()
    {
        return getTable().getDataSource();
    }

    @Override
    @Property(viewable = true, editable = true, updatable = true, order = 5)
    public boolean isUnique()
    {
        return !nonUnique;
    }

    public void setUnique(boolean unique) {
        this.nonUnique = !unique;
    }

    @Nullable
    @Override
    @Property(viewable = true, length = PropertyLength.MULTILINE, order = 100)
    public String getDescription()
    {
        return indexComment;
    }

    @Property(viewable = true, order = 20)
    public long getCardinality() {
        return cardinality;
    }

    @Property(viewable = false, order = 30)
    public String getAdditionalInfo() {
        return additionalInfo;
    }

    @Nullable
    @Override
    public List<MySQLTableIndexColumn> getAttributeReferences(@Nullable DBRProgressMonitor monitor)
    {
        return columns;
    }

    public MySQLTableIndexColumn getColumn(String columnName)
    {
        return DBUtils.findObject(columns, columnName);
    }

    void setColumns(List<MySQLTableIndexColumn> columns)
    {
        this.columns = columns;
    }

    public void addColumn(MySQLTableIndexColumn column)
    {
        if (columns == null) {
            columns = new ArrayList<>();
        }
        columns.add(column);
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context)
    {
        return DBUtils.getFullQualifiedName(getDataSource(),
            getTable().getContainer(),
            this);
    }

    @Override
    public boolean isPrimary() {
        return MySQLConstants.INDEX_PRIMARY.equals(getName());
    }

    @NotNull
    @Override
    @Property(viewable = true, editable = true, updatable = true, order = 3, listProvider = IndexTypeModifyListProvider.class)
    public DBSIndexType getIndexType() {
        return super.getIndexType();
    }

    /*
    @NotNull
    @Override
    public String getOverloadedName() {
        return DBUtils.getFullQualifiedName(getDataSource(),
            getTable(),
            this);
    }
*/

    @Override
    public String toString() {
        return DBUtils.getQuotedIdentifier(getTable()) + "." + DBUtils.getQuotedIdentifier(this);
    }

    public boolean isUniqueKeyIndex(DBRProgressMonitor monitor) throws DBException {
        MySQLTableConstraint uniqueKey = getTable().getUniqueKey(monitor, getName());
        return uniqueKey != null;
    }

    /**
     * ALTER TABLE ... ADD statement that recreates this index. The index clause is taken verbatim from
     * SHOW CREATE TABLE, so prefix lengths, functional key parts, comments, visibility and other
     * server-specific options are kept exactly as the server reports them.
     */
    @NotNull
    @Override
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        MySQLTable table = getTable();
        String definition = findIndexDefinition(CommonUtils.notEmpty(table.getDDL(monitor, options)), getName());
        if (definition == null) {
            throw new DBException("Definition of index '" + getName() + "' not found in DDL of table '" + table.getName() + "'");
        }
        return "ALTER TABLE " + table.getFullyQualifiedName(DBPEvaluationContext.DDL) + " ADD " + definition;
    }

    /**
     * Finds the index clause in SHOW CREATE TABLE output, e.g. {@code KEY `idx` (`a`,`b`) USING BTREE}.
     * The server prints one key per line: {@code PRIMARY KEY (...)} or
     * {@code [UNIQUE|FULLTEXT|SPATIAL] KEY <name> (...)}, followed by a comma unless it is the last line.
     * The name may be quoted with back-ticks, with double quotes (ANSI_QUOTES) or not at all
     * (sql_quote_show_create=0).
     */
    @Nullable
    static String findIndexDefinition(@NotNull String tableDDL, @NotNull String indexName) {
        boolean primary = MySQLConstants.INDEX_PRIMARY.equals(indexName);
        for (String rawLine : tableDDL.split("\\R")) {
            String line = rawLine.trim();
            if (line.endsWith(",")) {
                line = line.substring(0, line.length() - 1).trim();
            }
            if (primary) {
                if (PRIMARY_KEY_LINE.matcher(line).lookingAt()) {
                    return line;
                }
                continue;
            }
            Matcher matcher = KEY_LINE.matcher(line);
            if (matcher.lookingAt() && indexName.equals(unquoteIdentifier(matcher.group(1)))) {
                return line;
            }
        }
        return null;
    }

    @NotNull
    private static String unquoteIdentifier(@NotNull String identifier) {
        if (identifier.length() >= 2) {
            char quote = identifier.charAt(0);
            if ((quote == '`' || quote == '"') && identifier.charAt(identifier.length() - 1) == quote) {
                String doubledQuote = String.valueOf(quote) + quote;
                return identifier.substring(1, identifier.length() - 1).replace(doubledQuote, String.valueOf(quote));
            }
        }
        return identifier;
    }

    public static class IndexTypeModifyListProvider implements IPropertyValueListProvider<MySQLTableIndex> {

        @Override
        public boolean allowCustomValue() {
            return false;
        }

        @Nullable
        @Override
        public Object[] getPossibleValues(MySQLTableIndex object) {
            return object.getDataSource().supportedIndexTypes().toArray();
        }
    }
}
