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
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser;
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser.CreateTemporaryTable;
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser.DropTable;
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser.RefreshAllTables;
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser.RefreshTable;
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser.RenameTable;
import org.jkiss.dbeaver.ext.mysql.sql.MySQLSessionStatementParser.UseDatabase;
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.exec.DBCTemporaryTableCache;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.utils.CommonUtils;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class MySQLTemporaryTableCache implements DBCTemporaryTableCache {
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
        var commands = MySQLSessionStatementParser.parse(context.getDataSource(), query, operations, !temporaryTables.isEmpty());
        if (commands.isEmpty()) {
            return List.of();
        }
        var targets = new ArrayList<MySQLTemporaryTable>();
        for (var command : commands) {
            switch (command) {
                case UseDatabase use -> {
                    if (successful) {
                        setCurrentDatabase(unquote(use.name()));
                    }
                }
                case CreateTemporaryTable create -> targets.addAll(registerTable(connection, create, successful));
                case RefreshTable refresh -> {
                    if (successful) {
                        targets.addAll(invalidate(qualifiedName(refresh.name())));
                    }
                }
                case RenameTable rename -> {
                    if (successful) {
                        targets.addAll(renameTable(connection, qualifiedName(rename.source()), qualifiedName(rename.destination())));
                    }
                }
                case DropTable drop -> {
                    var name = qualifiedName(drop.name());
                    if (successful) {
                        if (name != null) {
                            temporaryTables.remove(name);
                        }
                    } else {
                        targets.addAll(invalidate(name));
                    }
                }
                case RefreshAllTables ignored -> {
                    // Includes partial multi-table DROP. The normal refresh checks which tables still exist.
                    temporaryTables.replaceAll((name, table) -> table.copyForRefresh());
                    targets.addAll(temporaryTables.values());
                }
            }
        }
        return targets;
    }

    @NotNull
    private List<MySQLTemporaryTable> registerTable(
        @NotNull Connection connection, @NotNull CreateTemporaryTable create, boolean successful
    ) {
        var name = qualifiedName(create.name());
        if (name == null) {
            return List.of();
        }
        var previous = temporaryTables.get(name);
        if (successful && create.ifNotExists() && previous != null) {
            return List.of(previous);
        }
        // A failed CREATE OR REPLACE may already have removed the original MariaDB table.
        return successful || create.replace() && previous != null ? List.of(cacheTable(connection, name)) : List.of();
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
