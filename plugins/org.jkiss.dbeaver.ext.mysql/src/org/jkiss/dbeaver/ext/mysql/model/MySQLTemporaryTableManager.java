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
import net.sf.jsqlparser.statement.truncate.Truncate;
import org.antlr.v4.runtime.CommonTokenFactory;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.UnbufferedCharStream;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.MySQLMessages;
import org.jkiss.dbeaver.ext.mysql.MySQLUtils;
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCTemporaryTableManager;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.utils.CommonUtils;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class MySQLTemporaryTableManager implements DBCTemporaryTableManager {
    // Keep the prefix tokens' text after the streaming lexer releases their source characters.
    private static final CommonTokenFactory TOKEN_FACTORY = new CommonTokenFactory(true);

    private static final Log log = Log.getLog(MySQLTemporaryTableManager.class);
    private final MySQLExecutionContext context;
    // Opaque SQL can create new tables. Probe each result table on demand until its kind is known.
    private volatile boolean discoverOnLookup;
    private final Set<TemporaryTableName> nonTemporaryTables = ConcurrentHashMap.newKeySet();
    private volatile String scriptDatabaseName;
    private final Map<TemporaryTableName, MySQLTemporaryTable> temporaryTables = new ConcurrentHashMap<>();

    MySQLTemporaryTableManager(@NotNull MySQLExecutionContext context) {
        this.context = context;
    }

    void clear() {
        temporaryTables.clear();
        nonTemporaryTables.clear();
        discoverOnLookup = false;
        scriptDatabaseName = null;
    }

    void setCurrentDatabase(@Nullable String databaseName) {
        scriptDatabaseName = databaseName;
    }

    @Override
    @NotNull
    public Changes handleSessionQuery(
        @NotNull DBCSession session, @NotNull SQLQuery query, boolean successful,
        boolean autoRefresh, @NotNull List<SQLObjectOperation> operations
    ) {
        var invalidated = trackSessionCommand(query, successful, autoRefresh, operations);
        if (!successful || operations.isEmpty()) {
            return new Changes(invalidated, List.of());
        }
        List<TemporaryTable> tables = new ArrayList<>(invalidated);
        List<SQLObjectOperation> remaining = new ArrayList<>();
        for (var operation : operations) {
            try {
                var table = applyOperation(session, operation, !autoRefresh);
                if (table != null) {
                    if (operation.operation() == SQLObjectOperation.Operation.DROP &&
                        operation.objectKind() == SQLObjectOperation.ObjectKind.TABLE) {
                        continue;
                    }
                    if (!autoRefresh) {
                        tables.add(table);
                        if (table.isUnverified() && !operation.temporary()) {
                            remaining.add(operation);
                        }
                        continue;
                    }
                    if (table.refreshTemporaryMetadata(session.getProgressMonitor())) {
                        continue;
                    }
                }
            } catch (DBException e) {
                log.debug("Error updating temporary table metadata", e);
            }
            if (!operation.temporary()) {
                remaining.add(operation);
            }
        }
        return new Changes(tables, remaining);
    }

    @NotNull
    private List<? extends TemporaryTable> trackSessionCommand(
        @NotNull SQLQuery query, boolean successful, boolean refreshOnLookup, @NotNull List<SQLObjectOperation> failedOperations
    ) {
        // Read just the command prefix. The editor's first keyword hint can be TABLE for TRUNCATE TABLE.
        var lexer = new SQLStandardLexer(new UnbufferedCharStream(new StringReader(query.getText())));
        lexer.setTokenFactory(TOKEN_FACTORY);
        var tokens = new CommonTokenStream(lexer);
        if (successful && startsWith(tokens, SQLConstants.KEYWORD_USE) && query.getStatement() instanceof UseStatement use) {
            scriptDatabaseName = context.getDataSource().getSQLDialect().getUnquotedIdentifier(use.getName(), true);
        }
        if (startsWith(tokens, SQLConstants.KEYWORD_CALL) || startsWith(tokens, SQLConstants.KEYWORD_EXECUTE) ||
            startsWith(tokens, SQLConstants.KEYWORD_SET, "STATEMENT") || startsWith(tokens, "BEGIN", "NOT", "ATOMIC")) {
            discoverOnLookup = refreshOnLookup;
            nonTemporaryTables.clear();
            return invalidateAllTemporaryTables(refreshOnLookup);
        }
        if (!refreshOnLookup) {
            discoverOnLookup = false;
        }
        if (temporaryTables.isEmpty()) {
            return List.of();
        }
        boolean truncated = successful && startsWith(tokens, SQLConstants.KEYWORD_TRUNCATE);
        boolean partialDdl = !successful && (startsWith(tokens, "DROP") ||
            startsWith(tokens, "CREATE", "OR", "REPLACE", "TEMPORARY", "TABLE") && isMariaDBServer());
        List<List<String>> affectedNames;
        // Keep block comments as token separators and preserve comment markers in quoted names.
        if (truncated && new SQLQuery(null, SQLUtils.maskDialectLineComments(context.getDataSource().getSQLDialect(), query.getText()))
            .getStatement() instanceof Truncate truncate) {
            affectedNames = List.of(truncate.getTable().getNameParts().reversed());
        } else if (partialDdl && !failedOperations.isEmpty()) {
            // A failed multi-table DROP or CREATE OR REPLACE can already have removed the original table.
            affectedNames = failedOperations.stream()
                .filter(op -> op.objectKind() == SQLObjectOperation.ObjectKind.TABLE)
                .map(SQLObjectOperation::qualifiedNameParts).toList();
        } else if (truncated || partialDdl) {
            return invalidateAllTemporaryTables(refreshOnLookup);
        } else {
            return List.of();
        }
        List<MySQLTemporaryTable> invalidated = new ArrayList<>();
        for (List<String> parts : affectedNames) {
            var name = getCachedQualifiedName(parts.stream()
                .map(part -> SQLUtils.identifierToCanonicalForm(context.getDataSource().getSQLDialect(), part, true, false)).toList());
            if (name.size() == 2) {
                var replacement = temporaryTables.computeIfPresent(temporaryTableName(name.getFirst(), name.getLast()),
                    (key, table) -> table.afterOpaqueStatement(refreshOnLookup));
                if (replacement != null) {
                    invalidated.add(replacement);
                }
            } else {
                // The current catalog is unknown. Preserve diagnostics on the user's connection.
                return invalidateAllTemporaryTables(refreshOnLookup);
            }
        }
        return invalidated;
    }

    private static boolean startsWith(@NotNull CommonTokenStream tokens, @NotNull String... keywords) {
        for (int i = 0; i < keywords.length; i++) {
            if (!keywords[i].equalsIgnoreCase(tokens.LT(i + 1).getText())) {
                return false;
            }
        }
        return true;
    }

    @NotNull
    private List<MySQLTemporaryTable> invalidateAllTemporaryTables(boolean refreshOnLookup) {
        temporaryTables.replaceAll((name, table) -> table.afterOpaqueStatement(refreshOnLookup));
        return List.copyOf(temporaryTables.values());
    }

    @Nullable
    private MySQLTemporaryTable applyOperation(@NotNull DBCSession session, @NotNull SQLObjectOperation operation, boolean cacheOnly)
        throws DBException
    {
        boolean indexOperation = operation.objectKind() == SQLObjectOperation.ObjectKind.INDEX && !operation.tableNameParts().isEmpty();
        if ((!indexOperation && operation.objectKind() != SQLObjectOperation.ObjectKind.TABLE) ||
            (!indexOperation && operation.operation() == SQLObjectOperation.Operation.CREATE && !operation.temporary()) ||
            (operation.operation() == SQLObjectOperation.Operation.RENAME && operation.newName().isEmpty())) {
            return null;
        }
        var name = qualifiedName(indexOperation ? operation.tableNameParts() : operation.qualifiedNameParts(), cacheOnly);
        var newName = qualifiedName(operation.newName(), cacheOnly);
        if (name.isEmpty() || (!operation.newName().isEmpty() && newName.isEmpty())) {
            return null;
        }
        boolean removed = !indexOperation && operation.operation() == SQLObjectOperation.Operation.DROP;
        if (operation.standaloneTableRename() && (temporaryTables.isEmpty() || !isMariaDBServer())) {
            return null;
        }
        return operation.temporary() ? registerTemporaryTable(session, name, operation.ifNotExists()) :
            temporaryTableChanged(session, name, removed, newName);
    }

    @NotNull
    private List<String> qualifiedName(@NotNull List<String> parts, boolean cacheOnly) {
        var name = parts.stream()
            .map(part -> SQLUtils.identifierToCanonicalForm(context.getDataSource().getSQLDialect(), part, true, false)).toList();
        return cacheOnly ? getCachedQualifiedName(name) : name;
    }

    @NotNull
    private List<String> getCachedQualifiedName(@NotNull List<String> name) {
        if (name.size() != 1) {
            return name;
        }
        String catalog = scriptDatabaseName;
        return CommonUtils.isEmpty(catalog) ? List.of() : List.of(catalog, name.getFirst());
    }

    @Nullable
    MySQLTemporaryTable registerTemporaryTable(
        @NotNull DBCSession session, @NotNull List<String> qualifiedName, boolean ifNotExists
    ) throws DBException {
        Connection connection = context.getConnectionOrNull();
        TemporaryTableName name = temporaryTableName(session, qualifiedName);
        if (connection == null || name == null) {
            return null;
        }
        MySQLTemporaryTable existing = temporaryTables.get(name);
        if (ifNotExists && existing != null && existing.getConnection() == connection) {
            return existing;
        }
        var table = new MySQLTemporaryTable(context, connection, catalog(name), qualifiedName.getLast());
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
    MySQLTemporaryTable temporaryTableChanged(
        @NotNull DBCSession session, @NotNull List<String> qualifiedName, boolean dropped, @NotNull List<String> newName
    )
        throws DBException
    {
        if (temporaryTables.isEmpty()) {
            return null;
        }
        TemporaryTableName name = temporaryTableName(session, qualifiedName);
        if (name == null) {
            return null;
        }
        if (!newName.isEmpty()) {
            var original = temporaryTables.remove(name);
            if (original == null) {
                return null;
            }
            var destination = temporaryTableName(session, newName);
            if (destination == null) {
                return null;
            }
            var renamed = original.afterAlter(catalog(destination), newName.getLast());
            temporaryTables.put(destination, renamed);
            return renamed;
        }
        if (dropped) {
            MySQLTemporaryTable removed = temporaryTables.remove(name);
            // After an opaque statement a plain DROP may have removed the underlying permanent table.
            return removed != null && removed.isUnverified() ? null : removed;
        }
        return temporaryTables.computeIfPresent(name, (key, table) ->
            table.afterAlter(table.getContainer(), table.getName()));
    }

    private boolean isMariaDBServer() {
        String version = context.getDataSource().getInfo().getDatabaseProductVersion();
        return CommonUtils.notEmpty(version).toLowerCase(Locale.ROOT).contains("mariadb");
    }

    @Nullable
    MySQLTemporaryTable findTemporaryTable(@NotNull DBCEntityMetaData metadata) {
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

    @Nullable
    @Override
    public TemporaryTable resolveTemporaryTable(@NotNull DBRProgressMonitor monitor, @NotNull DBCEntityMetaData metadata)
        throws DBException
    {
        MySQLTemporaryTable table = findTemporaryTable(metadata);
        if (table == null && discoverOnLookup && !monitor.isForceCacheUsage()) {
            return discoverTemporaryTable(monitor, metadata);
        }
        if (table != null && table.isUnverified() && !monitor.isForceCacheUsage()) {
            table.verifyTemporaryTable(monitor, table.isRefreshPending());
            return findTemporaryTable(metadata);
        }
        return table;
    }

    @Nullable
    private MySQLTemporaryTable discoverTemporaryTable(@NotNull DBRProgressMonitor monitor, @NotNull DBCEntityMetaData metadata)
        throws DBException
    {
        var name = metadataName(metadata);
        synchronized (context) {
            var connection = context.getConnectionOrNull();
            if (!discoverOnLookup || name == null || connection == null || nonTemporaryTables.contains(name)) {
                return null;
            }
            var cached = temporaryTables.get(name);
            if (cached != null) {
                return cached;
            }
            var table = new MySQLTemporaryTable(context, connection, catalog(name), metadata.getEntityName());
            try (var session = context.openSession(monitor, DBCExecutionPurpose.META, MySQLMessages.task_read_temporary_table_metadata)) {
                if (!table.isTemporaryInSession(session)) {
                    nonTemporaryTables.add(name);
                    return null;
                }
                try {
                    table.readMetadata(session);
                } catch (SQLException e) {
                    throw new DBException("Could not read temporary table metadata", e);
                }
                var existing = temporaryTables.putIfAbsent(name, table);
                return existing == null ? table : existing;
            } catch (SQLException e) {
                log.debug("Could not identify temporary table", e);
                return null;
            }
        }
    }

    void forgetTemporaryTable(@NotNull MySQLTemporaryTable table) {
        temporaryTables.remove(temporaryTableName(table.getContainer().getName(), table.getName()), table);
    }

    @Nullable
    private TemporaryTableName temporaryTableName(@NotNull DBCSession session, @NotNull List<String> qualifiedName) throws DBException {
        if (qualifiedName.isEmpty() || qualifiedName.size() > 2) {
            return null;
        }
        String catalog = qualifiedName.size() == 2 ? qualifiedName.getFirst() :
            MySQLUtils.determineCurrentDatabase((JDBCSession) session);
        return CommonUtils.isEmpty(catalog) ? null : temporaryTableName(catalog, qualifiedName.getLast());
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
