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
import org.jkiss.dbeaver.ext.mysql.MySQLUtils;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.connection.DBPConnectionBootstrap;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.utils.CommonUtils;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MySQLExecutionContext
 */
public class MySQLExecutionContext extends JDBCExecutionContext
    implements DBCExecutionContextDefaults<MySQLCatalog, DBSSchema>, DBCTemporaryTableManager {
    private static final Log log = Log.getLog(MySQLExecutionContext.class);

    // Keep the prefix tokens' text after the streaming lexer releases their source characters.
    private static final CommonTokenFactory TOKEN_FACTORY = new CommonTokenFactory(true);

    private String activeDatabaseName;
    private volatile String scriptDatabaseName;
    private final Map<TemporaryTableName, MySQLTemporaryTable> temporaryTables = new ConcurrentHashMap<>();

    MySQLExecutionContext(@NotNull JDBCRemoteInstance instance, String purpose) {
        super(instance, purpose);
    }

    @Override
    @NotNull
    public List<? extends TemporaryTable> handleSessionQuery(
        @NotNull SQLQuery query, boolean successful, boolean refreshOnLookup, @NotNull List<SQLObjectOperation> failedOperations
    ) {
        // Read just the command prefix. The editor's first keyword hint can be TABLE for TRUNCATE TABLE.
        var lexer = new SQLStandardLexer(new UnbufferedCharStream(new StringReader(query.getText())));
        lexer.setTokenFactory(TOKEN_FACTORY);
        var tokens = new CommonTokenStream(lexer);
        if (successful && startsWith(tokens, SQLConstants.KEYWORD_USE) && query.getStatement() instanceof UseStatement use) {
            scriptDatabaseName = getDataSource().getSQLDialect().getUnquotedIdentifier(use.getName(), true);
        }
        if (temporaryTables.isEmpty()) {
            return List.of();
        }
        boolean truncated = successful && startsWith(tokens, SQLConstants.KEYWORD_TRUNCATE);
        boolean partialDdl = !successful && (startsWith(tokens, "DROP") ||
            startsWith(tokens, "CREATE", "OR", "REPLACE", "TEMPORARY", "TABLE") && isMariaDBServer());
        List<List<String>> affectedNames;
        // Keep block comments as token separators and preserve comment markers in quoted names.
        if (truncated && new SQLQuery(null, SQLUtils.maskDialectLineComments(getDataSource().getSQLDialect(), query.getText()))
            .getStatement() instanceof Truncate truncate) {
            affectedNames = List.of(truncate.getTable().getNameParts().reversed());
        } else if (partialDdl && !failedOperations.isEmpty()) {
            // A failed multi-table DROP or CREATE OR REPLACE can already have removed the original table.
            affectedNames = failedOperations.stream()
                .filter(op -> op.objectKind() == SQLObjectOperation.ObjectKind.TABLE)
                .map(SQLObjectOperation::qualifiedNameParts).toList();
        } else if (truncated || partialDdl || startsWith(tokens, SQLConstants.KEYWORD_CALL) ||
            startsWith(tokens, SQLConstants.KEYWORD_EXECUTE) || startsWith(tokens, SQLConstants.KEYWORD_SET, "STATEMENT")) {
            return invalidateAllTemporaryTables(refreshOnLookup);
        } else {
            return List.of();
        }
        List<MySQLTemporaryTable> invalidated = new ArrayList<>();
        for (List<String> parts : affectedNames) {
            var name = getCachedQualifiedName(parts.stream()
                .map(part -> SQLUtils.identifierToCanonicalForm(getDataSource().getSQLDialect(), part, true, false)).toList());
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

    @NotNull
    @Override
    public List<String> getCachedQualifiedName(@NotNull List<String> name) {
        if (name.size() != 1) {
            return name;
        }
        String catalog = scriptDatabaseName;
        return CommonUtils.isEmpty(catalog) ? List.of() : List.of(catalog, name.getFirst());
    }

    @Nullable
    @Override
    public TemporaryTable registerTemporaryTable(
        @NotNull DBCSession session, @NotNull List<String> qualifiedName, boolean ifNotExists
    ) throws DBException {
        Connection connection = getConnectionOrNull();
        TemporaryTableName name = temporaryTableName(session, qualifiedName);
        if (connection == null || name == null) {
            return null;
        }
        MySQLTemporaryTable existing = temporaryTables.get(name);
        if (ifNotExists && existing != null && existing.getConnection() == connection) {
            return existing;
        }
        MySQLCatalog catalog = getDataSource().getCatalog(name.catalog());
        if (catalog == null) {
            catalog = new MySQLCatalog(getDataSource(), null);
            catalog.setName(name.catalog());
            catalog.setPersisted(true);
        }
        MySQLTemporaryTable table = new MySQLTemporaryTable(this, connection, catalog, qualifiedName.getLast());
        temporaryTables.put(name, table);
        return table;
    }

    @Nullable
    @Override
    public TemporaryTable temporaryTableChanged(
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
        if (!newName.isEmpty() && temporaryTables.remove(name) != null) {
            return registerTemporaryTable(session, newName, false);
        }
        if (dropped) {
            MySQLTemporaryTable removed = temporaryTables.remove(name);
            // After an opaque statement a plain DROP may have removed the underlying permanent table.
            return removed != null && removed.isUnverified() ? null : removed;
        }
        return temporaryTables.computeIfPresent(name, (key, table) ->
            new MySQLTemporaryTable(this, table.getConnection(), table.getContainer(), table.getName()));
    }

    @Nullable
    @Override
    public TemporaryTable renameTemporaryTable(
        @NotNull DBCSession session, @NotNull List<String> source, @NotNull List<String> destination
    ) throws DBException {
        // Connector/J can connect to either server, independently of the configured driver.
        if (temporaryTables.isEmpty() || !isMariaDBServer()) {
            return null;
        }
        return temporaryTableChanged(session, source, false, destination);
    }

    private boolean isMariaDBServer() {
        return CommonUtils.notEmpty(getDataSource().getInfo().getDatabaseProductVersion()).toLowerCase(Locale.ROOT).contains("mariadb");
    }

    @Nullable
    @Override
    public MySQLTemporaryTable findTemporaryTable(@NotNull DBCEntityMetaData metadata) {
        if (temporaryTables.isEmpty()) {
            return null;
        }
        String catalogName = CommonUtils.isEmpty(metadata.getCatalogName()) ? metadata.getSchemaName() : metadata.getCatalogName();
        if (CommonUtils.isEmpty(catalogName)) {
            catalogName = scriptDatabaseName;
        }
        String tableName = metadata.getEntityName();
        if (CommonUtils.isEmpty(catalogName) || CommonUtils.isEmpty(tableName)) {
            return null;
        }
        MySQLTemporaryTable table = temporaryTables.get(temporaryTableName(catalogName, tableName));
        return table != null && table.getConnection() == getConnectionOrNull() ? table : null;
    }

    boolean isCurrentTemporaryTable(@NotNull MySQLTemporaryTable table) {
        return table.getConnection() == getConnectionOrNull() &&
            temporaryTables.get(temporaryTableName(table.getContainer().getName(), table.getName())) == table;
    }

    @Nullable
    @Override
    public TemporaryTable resolveTemporaryTable(@NotNull DBRProgressMonitor monitor, @NotNull DBCEntityMetaData metadata)
        throws DBException
    {
        MySQLTemporaryTable table = findTemporaryTable(metadata);
        if (table != null && table.isUnverified() && !monitor.isForceCacheUsage()) {
            table.verifyTemporaryTable(monitor, table.isRefreshPending());
            return findTemporaryTable(metadata);
        }
        return table;
    }

    void forgetTemporaryTable(@NotNull MySQLTemporaryTable table) {
        temporaryTables.remove(temporaryTableName(table.getContainer().getName(), table.getName()), table);
    }

    @Override
    protected void disconnect(boolean removeContext) {
        try {
            super.disconnect(removeContext);
        } finally {
            temporaryTables.clear();
            scriptDatabaseName = null;
        }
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
        if (getDataSource().getLowerCaseTableNames() != 0) {
            return new TemporaryTableName(catalog.toLowerCase(Locale.ROOT), table.toLowerCase(Locale.ROOT));
        }
        return new TemporaryTableName(catalog, table);
    }

    private record TemporaryTableName(@NotNull String catalog, @NotNull String table) {
    }

    @NotNull
    @Override
    public MySQLDataSource getDataSource() {
        return (MySQLDataSource) super.getDataSource();
    }

    @NotNull
    @Override
    public MySQLExecutionContext getContextDefaults() {
        return this;
    }

    public String getActiveDatabaseName() {
        return activeDatabaseName;
    }

    @Override
    public MySQLCatalog getDefaultCatalog() {
        return CommonUtils.isEmpty(activeDatabaseName) ? null : getDataSource().getCatalog(activeDatabaseName);
    }

    @Override
    public DBSSchema getDefaultSchema() {
        return null;
    }

    @Override
    public boolean supportsCatalogChange() {
        return true;
    }

    @Override
    public boolean supportsSchemaChange() {
        return false;
    }

    @Override
    public void setDefaultCatalog(DBRProgressMonitor monitor, MySQLCatalog catalog, DBSSchema schema) throws DBCException {
        if (activeDatabaseName != null && activeDatabaseName.equals(catalog.getName())) {
            return;
        }
        final MySQLCatalog oldActiveDatabase = getDefaultCatalog();

        // MySQL driver bug - it doesn't ley to change active schema in read-only mode (#9167)
        boolean connectionReadOnly = isConnectionReadOnly(monitor);
        if (connectionReadOnly) {
            setConnectionReadOnly(monitor, false);
        }
        try {
            if (!setCurrentDatabase(monitor, catalog)) {
                return;
            }
        } finally {
            if (connectionReadOnly) {
                setConnectionReadOnly(monitor, true);
            }
        }
        activeDatabaseName = catalog.getName();

        // Send notifications
        DBUtils.fireObjectSelectionChange(oldActiveDatabase, catalog, this);
    }

    private void setConnectionReadOnly(DBRProgressMonitor monitor, boolean readOnly) {
        try {
            getConnection(monitor).setReadOnly(readOnly);
        } catch (Exception e) {
            log.debug(e);
        }
    }

    private boolean isConnectionReadOnly(DBRProgressMonitor monitor) {
        try {
            return getConnection(monitor).isReadOnly();
        } catch (Exception e) {
            log.debug(e);
            return false;
        }
    }

    @Override
    public void setDefaultSchema(DBRProgressMonitor monitor, DBSSchema schema) throws DBCException {
        throw new DBCFeatureNotSupportedException();
    }

    @Override
    public boolean refreshDefaults(DBRProgressMonitor monitor, boolean useBootstrapSettings) throws DBException {
        // Check default active schema
        try (JDBCSession session = openSession(monitor, DBCExecutionPurpose.META, "Query active database")) {
            if (useBootstrapSettings) {
                DBPConnectionBootstrap bootstrap = getBootstrapSettings();
                if (!CommonUtils.isEmpty(bootstrap.getDefaultCatalogName())) {
                    setCurrentDatabaseName(monitor, bootstrap.getDefaultCatalogName());
                }
            }

            activeDatabaseName = MySQLUtils.determineCurrentDatabase(session);
            scriptDatabaseName = activeDatabaseName;
        } catch (DBException e) {
            throw new DBCException(e, this);
        }

        return true;
    }

    boolean setCurrentDatabase(DBRProgressMonitor monitor, MySQLCatalog object) throws DBCException {
        if (object == null) {
            log.debug("Null current database");
            return false;
        }
        String databaseName = object.getName();
        return setCurrentDatabaseName(monitor, databaseName);
    }

    private boolean setCurrentDatabaseName(DBRProgressMonitor monitor, String databaseName) throws DBCException {
        try (JDBCSession session = openSession(monitor, DBCExecutionPurpose.UTIL, "Set active catalog")) {
            try (JDBCPreparedStatement dbStat = session.prepareStatement("use " + DBUtils.getQuotedIdentifier(getDataSource(), databaseName))) {
                dbStat.execute();
            } catch (SQLException e) {
                throw new DBCException(e, session.getExecutionContext());
            }
            this.activeDatabaseName = databaseName;
            scriptDatabaseName = databaseName;
            return true;
        }
    }

    @NotNull
    @Override
    public DBCCachedContextDefaults getCachedDefault() {
        return new DBCCachedContextDefaults(activeDatabaseName, null);
    }
}
