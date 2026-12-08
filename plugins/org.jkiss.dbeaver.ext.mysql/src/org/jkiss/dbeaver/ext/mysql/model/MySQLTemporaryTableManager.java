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

import net.sf.jsqlparser.statement.UseStatement;
import net.sf.jsqlparser.statement.create.table.CreateTable;
import net.sf.jsqlparser.statement.execute.Execute;
import net.sf.jsqlparser.statement.truncate.Truncate;
import org.antlr.v4.runtime.CommonTokenFactory;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.UnbufferedCharStream;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.exec.DBCTemporaryTableManager;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryType;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.utils.CommonUtils;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class MySQLTemporaryTableManager implements DBCTemporaryTableManager {
    private volatile String scriptDatabaseName;
    private final MySQLExecutionContext context;
    private final Map<TemporaryTableName, MySQLTemporaryTable> temporaryTables = new ConcurrentHashMap<>();

    MySQLTemporaryTableManager(@NotNull MySQLExecutionContext context) {
        this.context = context;
    }

    void clear() {
        temporaryTables.clear();
        scriptDatabaseName = null;
    }

    void setCurrentDatabase(@Nullable String name) {
        scriptDatabaseName = name;
    }

    @Override
    @NotNull
    public List<MySQLTemporaryTable> handleSessionQuery(
        @NotNull SQLQuery query, boolean successful, @NotNull List<SQLObjectOperation> operations
    ) {
        if (successful && (query.getFirstKeyword() == null || SQLConstants.KEYWORD_USE.equals(query.getFirstKeyword())) &&
            query.getStatement() instanceof UseStatement use) {
            setCurrentDatabase(context.getDataSource().getSQLDialect().getUnquotedIdentifier(use.getName(), true));
        }
        if (temporaryTables.isEmpty() && operations.stream().noneMatch(SQLObjectOperation::temporary)) {
            return List.of();
        }
        var targets = new ArrayList<MySQLTemporaryTable>();
        for (var operation : operations) {
            var target = applyOperation(query, successful, operation);
            if (target != null) {
                targets.add(target);
            }
        }
        if (operations.isEmpty() && !temporaryTables.isEmpty() && query.getType() == SQLQueryType.UNKNOWN) {
            var statement = query.getStatement();
            if (statement instanceof Truncate truncate && successful) {
                var name = qualifiedName(truncate.getTable().getNameParts().reversed());
                var table = name == null ? null : temporaryTables.computeIfPresent(name, (key, current) -> current.copyForRefresh());
                if (table != null) {
                    targets.add(table);
                }
            } else if (statement instanceof Execute || statement == null && mayChangeTables(query)) {
                // Opaque SQL may replace an existing table without exposing a table name.
                temporaryTables.replaceAll((name, table) -> table.copyForRefresh());
                targets.addAll(temporaryTables.values());
            }
        }
        return targets;
    }

    private static boolean mayChangeTables(@NotNull SQLQuery query) {
        // Only needed when the statement parser cannot represent a dialect-specific command.
        var lexer = new SQLStandardLexer(new UnbufferedCharStream(new StringReader(query.getText())));
        lexer.setTokenFactory(new CommonTokenFactory(true));
        var tokens = new CommonTokenStream(lexer);
        var first = tokens.LT(1);
        return switch (first.getType()) {
            case SQLStandardLexer.CALL, SQLStandardLexer.EXECUTE, SQLStandardLexer.DROP -> true;
            case SQLStandardLexer.SET -> "STATEMENT".equalsIgnoreCase(tokens.LT(2).getText());
            case SQLStandardLexer.BEGIN -> tokens.LT(2).getType() == SQLStandardLexer.NOT &&
                tokens.LT(3).getType() == SQLStandardLexer.ATOMIC;
            default -> SQLConstants.KEYWORD_TRUNCATE.equalsIgnoreCase(first.getText());
        };
    }

    @Nullable
    private MySQLTemporaryTable applyOperation(@NotNull SQLQuery query, boolean successful, @NotNull SQLObjectOperation operation) {
        boolean index = !operation.tableNameParts().isEmpty();
        if (operation.objectKind() != SQLObjectOperation.ObjectKind.TABLE && !index) {
            return null;
        }
        var parts = index ? operation.tableNameParts() : operation.qualifiedNameParts();
        var name = qualifiedName(parts);
        if (name == null) {
            return null;
        }
        var previous = temporaryTables.get(name);
        if (previous == null && !(successful && operation.temporary())) {
            return null;
        }
        // A multi-table DROP or MariaDB CREATE OR REPLACE can remove a table even if the statement fails.
        if (!successful && operation.operation() != SQLObjectOperation.Operation.DROP &&
            !(operation.temporary() && (!(query.getStatement() instanceof CreateTable create) || create.isOrReplace()))) {
            return null;
        }
        if (successful && !index && operation.operation() == SQLObjectOperation.Operation.DROP) {
            temporaryTables.remove(name);
            return null;
        }
        if (successful && operation.ifNotExists() && previous != null) {
            return previous;
        }
        if ((!index && operation.operation() == SQLObjectOperation.Operation.CREATE && !operation.temporary()) ||
            (operation.standaloneTableRename() && !isMariaDBServer())) {
            return null;
        }
        if (!operation.newName().isEmpty()) {
            temporaryTables.remove(name);
            parts = operation.newName();
            name = qualifiedName(parts);
        }
        var connection = context.getConnectionOrNull();
        if (name == null || connection == null) {
            return null;
        }
        var table = new MySQLTemporaryTable(context, connection, catalog(name), unquote(parts.getLast()));
        temporaryTables.put(name, table);
        return table;
    }

    @NotNull
    private MySQLCatalog catalog(@NotNull TemporaryTableName name) {
        MySQLCatalog catalog = context.getDataSource().getCatalog(name.catalog());
        if (catalog == null) {
            catalog = new MySQLCatalog(context.getDataSource(), null);
            catalog.setName(name.catalog());
            catalog.setPersisted(true);
        }
        return catalog;
    }

    private boolean isMariaDBServer() {
        String version = context.getDataSource().getInfo().getDatabaseProductVersion();
        return CommonUtils.notEmpty(version).toLowerCase(Locale.ROOT).contains("mariadb");
    }

    @Nullable
    @Override
    public MySQLTemporaryTable resolveTemporaryTable(@NotNull DBCEntityMetaData metadata) {
        if (temporaryTables.isEmpty()) {
            return null;
        }
        var name = metadataName(metadata);
        var table = name == null ? null : temporaryTables.get(name);
        return table != null && table.getConnection() == context.getConnectionOrNull() ? table : null;
    }

    @Nullable
    private TemporaryTableName metadataName(@NotNull DBCEntityMetaData metadata) {
        String catalogName = CommonUtils.isEmpty(metadata.getCatalogName()) ? metadata.getSchemaName() : metadata.getCatalogName();
        if (CommonUtils.isEmpty(catalogName)) {
            catalogName = scriptDatabaseName;
        }
        String tableName = metadata.getEntityName();
        if (CommonUtils.isEmpty(catalogName) || CommonUtils.isEmpty(tableName)) {
            return null;
        }
        return temporaryTableName(catalogName, tableName);
    }

    boolean isCurrentTemporaryTable(@NotNull MySQLTemporaryTable table) {
        return table.getConnection() == context.getConnectionOrNull() &&
            temporaryTables.get(temporaryTableName(table.getContainer().getName(), table.getName())) == table;
    }

    void forgetTemporaryTable(@NotNull MySQLTemporaryTable table) {
        temporaryTables.remove(temporaryTableName(table.getContainer().getName(), table.getName()), table);
    }

    @Nullable
    private TemporaryTableName qualifiedName(@NotNull List<String> parts) {
        if (parts.isEmpty() || parts.size() > 2) {
            return null;
        }
        String catalog = parts.size() == 2 ? unquote(parts.getFirst()) : scriptDatabaseName;
        return CommonUtils.isEmpty(catalog) ? null : temporaryTableName(catalog, unquote(parts.getLast()));
    }

    @NotNull
    private String unquote(@NotNull String name) {
        return SQLUtils.identifierToCanonicalForm(context.getDataSource().getSQLDialect(), name, true, false);
    }

    @NotNull
    private TemporaryTableName temporaryTableName(@NotNull String catalog, @NotNull String table) {
        if (context.getDataSource().getLowerCaseTableNames() != 0) {
            return new TemporaryTableName(catalog.toLowerCase(Locale.ROOT), table.toLowerCase(Locale.ROOT));
        }
        return new TemporaryTableName(catalog, table);
    }

    private record TemporaryTableName(@NotNull String catalog, @NotNull String table) {
    }
}
