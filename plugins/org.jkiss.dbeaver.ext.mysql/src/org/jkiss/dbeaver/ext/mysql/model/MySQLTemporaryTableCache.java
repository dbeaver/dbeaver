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
import net.sf.jsqlparser.statement.alter.RenameTableStatement;
import net.sf.jsqlparser.statement.truncate.Truncate;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.exec.DBCTemporaryTableCache;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.utils.CommonUtils;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class MySQLTemporaryTableCache implements DBCTemporaryTableCache {
    private static final Set<String> SESSION_COMMANDS = Set.of(
        SQLConstants.KEYWORD_CALL, SQLConstants.KEYWORD_EXEC, SQLConstants.KEYWORD_EXECUTE, SQLConstants.KEYWORD_SET
    );

    private volatile String scriptDatabaseName;
    private final MySQLExecutionContext context;
    private final Map<TemporaryTableName, MySQLTemporaryTable> temporaryTables = new ConcurrentHashMap<>();

    MySQLTemporaryTableCache(@NotNull MySQLExecutionContext context) {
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
        var connection = context.getConnectionOrNull();
        if (connection == null) {
            return List.of();
        }
        if (!query.representsOneStatement() && query.getText().indexOf(';') >= 0) {
            var targets = new ArrayList<MySQLTemporaryTable>();
            for (var element : SQLScriptParser.parseScript(context.getDataSource(), query.getText())) {
                if (element instanceof SQLQuery part) {
                    var operation = part.getObjectOperation();
                    targets.addAll(handleStatement(connection, part, successful, operation == null ? List.of() : List.of(operation)));
                }
            }
            return targets;
        }
        return handleStatement(connection, query, successful, operations);
    }

    @NotNull
    private List<MySQLTemporaryTable> handleStatement(
        @NotNull Connection connection, @NotNull SQLQuery query, boolean successful, @NotNull List<SQLObjectOperation> operations
    ) {
        String keyword = query.getFirstKeyword();
        if (successful && (keyword == null || SQLConstants.KEYWORD_USE.equals(keyword)) && query.getStatement() instanceof UseStatement use) {
            setCurrentDatabase(unquote(use.getName()));
        }
        if (keyword != null && (temporaryTables.isEmpty() ? !"CREATE".equals(keyword) :
            !query.mayBeDDLStatement() && !SESSION_COMMANDS.contains(keyword))) {
            return List.of();
        }
        var tokens = new CommonTokenStream(new SQLStandardLexer(CharStreams.fromString(query.getText())));
        while (tokens.LA(1) == SQLStandardLexer.Hashtag) {
            tokens.consume(); // An empty MySQL # line comment.
        }
        var parser = new SQLStandardParser(tokens);
        parser.removeErrorListeners();
        int first = tokens.LA(1);
        if (first == SQLStandardLexer.CREATE && (tokens.LA(2) == SQLStandardLexer.TEMPORARY ||
            tokens.LA(2) == SQLStandardLexer.OR && tokens.LA(4) == SQLStandardLexer.TEMPORARY)) {
            var head = parser.createTableHead();
            var name = nameOf(parser.tableName());
            if (head.TEMPORARY() != null && parser.getNumberOfSyntaxErrors() == 0 && name != null) {
                var previous = temporaryTables.get(name);
                if (successful && head.IF() != null && previous != null) {
                    return List.of(previous);
                }
                // A failed CREATE OR REPLACE may already have removed the original MariaDB table.
                if (successful || head.REPLACE() != null && previous != null) {
                    return List.of(cacheTable(connection, name));
                }
            }
            return List.of();
        }
        if (temporaryTables.isEmpty()) {
            return List.of();
        }
        if (successful && (first == SQLStandardLexer.CREATE || first == SQLStandardLexer.DROP) &&
            operations.stream().anyMatch(op -> op.objectKind() == SQLObjectOperation.ObjectKind.INDEX)) {
            // The standard operation carries the index name. The existing grammar also identifies its owner.
            var table = first == SQLStandardLexer.CREATE
                ? parser.createIndexStatement().tableName() : parser.dropIndexStatement().tableName();
            return invalidate(nameOf(table));
        }
        if (successful && first == SQLStandardLexer.RENAME && isMariaDBServer() &&
            query.getStatement() instanceof RenameTableStatement rename) {
            var targets = new ArrayList<MySQLTemporaryTable>();
            for (var pair : rename.getTableNames()) {
                targets.addAll(renameTable(connection, qualifiedName(pair.getKey().getNameParts().reversed()),
                    qualifiedName(pair.getValue().getNameParts().reversed())));
            }
            return targets;
        }
        if (successful && first == SQLStandardLexer.ALTER && tokens.LA(2) == SQLStandardLexer.TABLE) {
            // ALTER TABLE accepts a qualified rename destination that JSqlParser cannot represent.
            tokens.consume();
            tokens.consume();
            if (tokens.LA(1) == SQLStandardLexer.IF) {
                parser.ifExistsSpec();
            }
            var source = nameOf(parser.tableName());
            if (source != null && parser.getNumberOfSyntaxErrors() == 0) {
                var dest = renamedTable(parser);
                return dest == null ? invalidate(source) : renameTable(connection, source, dest);
            }
        }
        if (successful && SQLConstants.KEYWORD_TRUNCATE.equalsIgnoreCase(tokens.LT(1).getText()) &&
            query.getStatement() instanceof Truncate truncate) {
            return invalidate(qualifiedName(truncate.getTable().getNameParts().reversed()));
        }
        if (operations.isEmpty() && mayChangeTables(first, tokens)) {
            // Includes partial multi-table DROP. The normal refresh checks which tables still exist.
            temporaryTables.replaceAll((name, table) -> table.copyForRefresh());
            return List.copyOf(temporaryTables.values());
        }
        var targets = new ArrayList<MySQLTemporaryTable>();
        for (var op : operations) {
            if (op.objectKind() != SQLObjectOperation.ObjectKind.TABLE) {
                continue;
            }
            var name = qualifiedName(op.qualifiedNameParts());
            if (name != null && successful && op.operation() == SQLObjectOperation.Operation.DROP) {
                temporaryTables.remove(name);
            } else if (op.operation() == SQLObjectOperation.Operation.DROP || successful && op.operation() == SQLObjectOperation.Operation.ALTER) {
                targets.addAll(invalidate(name));
            }
        }
        return targets;
    }

    @Nullable
    private TemporaryTableName renamedTable(@NotNull SQLStandardParser parser) {
        var tokens = parser.getInputStream();
        int depth = 0;
        boolean actionStart = true;
        for (int token = tokens.LA(1); token != SQLStandardLexer.EOF; token = tokens.LA(1)) {
            tokens.consume();
            if (actionStart && token == SQLStandardLexer.RENAME &&
                tokens.LA(1) != SQLStandardLexer.COLUMN && tokens.LA(1) != SQLStandardLexer.INDEX && tokens.LA(1) != SQLStandardLexer.KEY) {
                if (tokens.LA(1) == SQLStandardLexer.TO || tokens.LA(1) == SQLStandardLexer.AS) {
                    tokens.consume();
                }
                var dest = nameOf(parser.tableName());
                if (parser.getNumberOfSyntaxErrors() == 0 && tokens.LA(1) != SQLStandardLexer.TO) {
                    return dest;
                }
            }
            if (token == SQLStandardLexer.LeftParen) {
                depth++;
            } else if (token == SQLStandardLexer.RightParen) {
                depth--;
            }
            actionStart = depth == 0 && token == SQLStandardLexer.Comma;
        }
        return null;
    }

    private static boolean mayChangeTables(int first, @NotNull CommonTokenStream tokens) {
        return switch (first) {
            case SQLStandardLexer.CALL, SQLStandardLexer.EXECUTE, SQLStandardLexer.DROP -> true;
            case SQLStandardLexer.SET -> "STATEMENT".equalsIgnoreCase(tokens.LT(2).getText());
            case SQLStandardLexer.BEGIN -> tokens.LA(2) == SQLStandardLexer.NOT && tokens.LA(3) == SQLStandardLexer.ATOMIC;
            default -> SQLConstants.KEYWORD_EXEC.equalsIgnoreCase(tokens.LT(1).getText());
        };
    }

    @Nullable
    private TemporaryTableName nameOf(@Nullable SQLStandardParser.TableNameContext table) {
        return table == null || table.qualifiedName() == null ? null :
            qualifiedName(table.qualifiedName().identifier().stream().map(id -> id.getText()).toList());
    }

    @NotNull
    private List<MySQLTemporaryTable> invalidate(@Nullable TemporaryTableName name) {
        var table = name == null ? null : temporaryTables.computeIfPresent(name, (key, current) -> current.copyForRefresh());
        return table == null ? List.of() : List.of(table);
    }

    @NotNull
    private List<MySQLTemporaryTable> renameTable(
        @NotNull Connection connection, @Nullable TemporaryTableName from, @Nullable TemporaryTableName to
    ) {
        if (from == null || to == null || temporaryTables.remove(from) == null) {
            return List.of();
        }
        return List.of(cacheTable(connection, to));
    }

    @NotNull
    private MySQLTemporaryTable cacheTable(@NotNull Connection connection, @NotNull TemporaryTableName name) {
        var table = new MySQLTemporaryTable(context, connection, catalog(name), name.table());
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
