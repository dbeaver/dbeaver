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
package org.jkiss.dbeaver.model.sql.exec;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBFetchProgress;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDDataReceiver;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.impl.AbstractExecutionSource;
import org.jkiss.dbeaver.model.qm.QMUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.model.sql.data.SQLQueryDataContainer;
import org.jkiss.dbeaver.utils.DurationFormat;
import org.jkiss.dbeaver.utils.DurationFormatter;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;

/**
 * SQLScriptProcessor
 */
public class SQLScriptProcessor {
    private static final String STAT_LOG_PREFIX = "-----------------> ";

    private final DBCExecutionContext executionContext;
    private final Iterable<SQLScriptElement> queries;
    private final int queryCount;
    private final SQLScriptContext scriptContext;
    private final DBDDataReceiver dataReceiver;
    private final Log log;

    private Throwable lastError = null;

    private DBCStatistics statistics;
    private final DBCStatistics totalStatistics = new DBCStatistics();

    private int fetchSize;
    private long offset;
    private long maxRows;
    private long fetchFlags;
    private SQLScriptCommitType commitType = SQLScriptCommitType.AUTOCOMMIT;
    private SQLScriptErrorHandling errorHandling = SQLScriptErrorHandling.STOP_ROLLBACK;

    public SQLScriptProcessor(
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<SQLScriptElement> queries,
        @NotNull SQLScriptContext scriptContext,
        @NotNull DBDDataReceiver dataReceiver,
        @NotNull Log log) {
        this(executionContext, queries, queries.size(), scriptContext, dataReceiver, log);
    }

    /** Creates a single-use processor. The caller owns the iterator and its resources. */
    public SQLScriptProcessor(
        @NotNull DBCExecutionContext executionContext,
        @NotNull Iterator<SQLScriptElement> queries,
        @NotNull SQLScriptContext scriptContext,
        @NotNull DBDDataReceiver dataReceiver,
        @NotNull Log log
    ) {
        this(executionContext, () -> queries, -1, scriptContext, dataReceiver, log);
    }

    private SQLScriptProcessor(
        @NotNull DBCExecutionContext executionContext,
        @NotNull Iterable<SQLScriptElement> queries,
        int queryCount,
        @NotNull SQLScriptContext scriptContext,
        @NotNull DBDDataReceiver dataReceiver,
        @NotNull Log log
    ) {
        this.executionContext = executionContext;
        this.queries = queries;
        this.queryCount = queryCount;
        this.scriptContext = scriptContext;
        this.dataReceiver = dataReceiver;
        this.log = log;
    }

    public void setFetchSize(int fetchSize) {
        this.fetchSize = fetchSize;
    }

    public void setOffset(long offset) {
        this.offset = offset;
    }

    public void setMaxRows(long maxRows) {
        this.maxRows = maxRows;
    }

    public void setFetchFlags(long fetchFlags) {
        this.fetchFlags = fetchFlags;
    }

    public SQLScriptCommitType getCommitType() {
        return commitType;
    }

    public void setCommitType(SQLScriptCommitType commitType) {
        this.commitType = commitType;
    }

    public SQLScriptErrorHandling getErrorHandling() {
        return errorHandling;
    }

    public void setErrorHandling(SQLScriptErrorHandling errorHandling) {
        this.errorHandling = errorHandling;
    }

    public void runScript(@NotNull DBRProgressMonitor monitor) throws DBCException {
        this.runScript(monitor, false, true);
    }

    /**
     * Runs the script, optionally without logging session activity to Query Manager. An isolated context is owned and
     * closed by the caller; this method finishes its transaction without restoring autocommit.
     */
    public void runScript(@NotNull DBRProgressMonitor monitor, boolean isolated, boolean captureQueries) throws DBCException {
        RuntimeUtils.setThreadName("SQL script execution");
        this.statistics = new DBCStatistics();
        try {
            DBCTransactionManager txnManager = DBUtils.getTransactionManager(this.executionContext);
            try (DBCSession session = this.executionContext.openSession(monitor, DBCExecutionPurpose.USER_SCRIPT, "SQL Query")) {
                if (!captureQueries) {
                    session.enableLogging(false);
                }
                // Set transaction settings (only if autocommit is off)
                if (session.isLoggingEnabled()) {
                    QMUtils.getDefaultHandler().handleScriptBegin(session);
                }

                boolean oldAutoCommit = txnManager == null || txnManager.isAutoCommit();
                boolean newAutoCommit = (this.commitType == SQLScriptCommitType.AUTOCOMMIT);
                if (txnManager != null && txnManager.isSupportsTransactions() && oldAutoCommit != newAutoCommit) {
                    txnManager.setAutoCommit(monitor, newAutoCommit);
                }

                boolean restoreAutoCommit = !isolated && oldAutoCommit != newAutoCommit;
                try {
                    monitor.beginTask(
                        this.queryCount >= 0 ? "Execute queries (" + this.queryCount + ")" : "Execute queries", this.queryCount
                    );
                    try {
                        this.executeScript(session, this.queries, true);
                    } catch (RuntimeException e) {
                        // Reading the next statement can fail after earlier statements have executed.
                        // In an isolated context, roll back the task's transaction on any failure.
                        // On a shared connection, roll back on a read failure only if the task
                        // disabled autocommit. Restoring it could otherwise commit the partial
                        // script. Leave any preexisting manual transaction open.
                        boolean canRollBack = txnManager != null && txnManager.isSupportsTransactions() && !newAutoCommit;
                        boolean wouldRestoreAutoCommitAfterReadFailure = restoreAutoCommit && e instanceof UncheckedIOException;
                        if (canRollBack && (isolated || wouldRestoreAutoCommitAfterReadFailure)) {
                            try {
                                txnManager.rollback(session, null);
                            } catch (DBCException rollbackError) {
                                restoreAutoCommit = false;
                                e.addSuppressed(rollbackError);
                            }
                        }
                        throw e;
                    } finally {
                        monitor.done();
                    }

                    // Commit data
                    if (txnManager != null && txnManager.isSupportsTransactions() && !newAutoCommit && (isolated || !oldAutoCommit)) {
                        monitor.beginTask("Finish transaction", 1);
                        if (isolated && (monitor.isCanceled() || this.commitType == SQLScriptCommitType.NO_COMMIT)) {
                            monitor.subTask("Rollback");
                            txnManager.rollback(session, null);
                        } else if (this.lastError == null || this.errorHandling == SQLScriptErrorHandling.STOP_COMMIT
                            || isolated && this.errorHandling == SQLScriptErrorHandling.IGNORE) {
                            if (this.commitType != SQLScriptCommitType.NO_COMMIT) {
                                monitor.subTask("Commit");
                                txnManager.commit(session);
                            }
                        } else if (this.errorHandling == SQLScriptErrorHandling.STOP_ROLLBACK) {
                            monitor.subTask("Rollback");
                            txnManager.rollback(session, null);
                        } else {
                            // Just ignore error
                            monitor.subTask("Script executed with errors. Changes were not committed.");
                        }
                        monitor.done();
                    }
                } finally {
                    try {
                        if (txnManager != null && txnManager.isSupportsTransactions() && restoreAutoCommit) {
                            txnManager.setAutoCommit(monitor, oldAutoCommit);
                        }
                    } finally {
                        if (session.isLoggingEnabled()) {
                            QMUtils.getDefaultHandler().handleScriptEnd(session);
                        }
                    }
                }
            }
        } catch (Throwable ex) {
            throw new DBCException("Error during SQL script execution", ex);
        }

        if (this.lastError != null && this.errorHandling != SQLScriptErrorHandling.IGNORE) {
            throw new DBCException("Script execute failed", this.lastError);
        }
    }

    private void executeScript(
        @NotNull DBCSession session,
        @NotNull Iterable<SQLScriptElement> script,
        boolean trackMonitor
    ) {
        for (SQLScriptElement query : script) {
            if (session.getProgressMonitor().isCanceled()) {
                break;
            }
            // Execute query
            boolean runNext = executeSingleQuery(session, query);
            if (!runNext) {
                if (lastError == null) {
                    // Execution cancel
                    break;
                }
                if (errorHandling != SQLScriptErrorHandling.IGNORE) {
                    log.error(lastError);
                    break;
                } else {
                    log.warn("Query failed: " + lastError.getMessage());
                }
            }
            if (trackMonitor) {
                session.getProgressMonitor().worked(1);
            }
        }
    }

    private boolean executeSingleQuery(@NotNull DBCSession session, @NotNull SQLScriptElement element) {
        if (element instanceof SQLControlCommand controlCommand) {
            if (this.log.isDebugOutputEnabled()) {
                this.log.debug(STAT_LOG_PREFIX + "Execute command\n" + element.getText());
            }
            try {
                SQLControlResult controlResult = scriptContext.executeControlCommand(session.getProgressMonitor(), controlCommand);
                if (controlResult.getTransformed() != null) {
                    element = controlResult.getTransformed();
                } else {
                    return true;
                }
            } catch (Throwable e) {
                if (!(e instanceof DBException)) {
                    log.error("Unexpected error while processing SQL command", e);
                }
                lastError = e;
                return false;
            }
        }
        if (element instanceof SQLScript script) {
            this.executeScript(session, script.getScriptElements(), false);
        } else if (!(element instanceof SQLQuery sqlQuery)) {
            log.error("Unsupported SQL element type: " + element);
            return false;
        } else {
            scriptContext.fillQueryParameters(sqlQuery, () -> dataReceiver, true);
            lastError = null;

            try {
                statistics.reset();
                statistics.setQueryText(sqlQuery.getText());

                DBExecUtils.tryExecuteRecover(session, session.getDataSource(), param -> {
                    long execStartTime = System.currentTimeMillis();
                    executeStatement(session, sqlQuery, execStartTime);
                });
            } catch (Throwable ex) {
                if (!(ex instanceof DBException)) {
                    log.error("Unexpected error while processing SQL", ex);
                }
                lastError = ex;
            } finally {
                scriptContext.clearStatementContext();
            }
        }

        return lastError == null || errorHandling == SQLScriptErrorHandling.IGNORE;
    }

    private void executeStatement(@NotNull DBCSession session, SQLQuery sqlQuery, long startTime) throws DBException {
        SQLQueryDataContainer dataContainer = new SQLQueryDataContainer(() -> executionContext, sqlQuery, scriptContext, log);
        DBCExecutionSource source = new AbstractExecutionSource(dataContainer, session.getExecutionContext(), this, sqlQuery);
        final DBCStatement statement = DBUtils.makeStatement(
            source,
            session,
            DBCStatementType.SCRIPT,
            sqlQuery,
            offset,
            maxRows
        );
        DBExecUtils.setStatementFetchSize(statement, 0, maxRows, fetchSize);

        // Execute statement
        try {
            if (this.log.isDebugOutputEnabled()) {
                this.log.debug(STAT_LOG_PREFIX + "Execute query\n" + sqlQuery.getText());
            }
            boolean hasResultSet = statement.executeStatement();

            statistics.addExecuteTime(System.currentTimeMillis() - startTime);
            statistics.addStatementsCount();

            long updateCount = -1;
            while (true) {
                // Fetch data only if we have to fetch all results or if it is rs requested
                {
                    if (hasResultSet) {
                        DBCResultSet resultSet = statement.openResultSet();
                        if (resultSet == null) {
                            // Kind of bug in the driver. It says it has resultset but returns null
                            break;
                        } else {
                            hasResultSet = fetchQueryData(session, resultSet, dataReceiver);
                        }
                    }
                }
                if (!hasResultSet) {
                    try {
                        updateCount = statement.getUpdateRowCount();
                        if (updateCount >= 0) {
                            statistics.addRowsUpdated(updateCount);
                        }
                    } catch (DBCException e) {
                        // In some cases we can't read update count
                        // This is bad but we can live with it
                        // Just print a warning
                        log.warn("Can't obtain update count", e);
                    }
                }
                if (!hasResultSet && updateCount < 0) {
                    // Nothing else to fetch
                    break;
                }

                if (session.getDataSource().getInfo().supportsMultipleResults()) {
                    try {
                        hasResultSet = statement.nextResults();
                    } catch (DBCException e) {
                        if (session.getDataSource().getInfo().isMultipleResultsFetchBroken()) {
                            log.error(e);
                            // #2792: Check this twice. Some drivers (e.g. Sybase jConnect)
                            // throw error on n'th result fetch - but it still can keep fetching next results
                            hasResultSet = statement.nextResults();
                        } else {
                            throw e;
                        }
                    }
                    updateCount = hasResultSet ? -1 : 0;
                } else {
                    break;
                }
            }
        } finally {
            try {
                Throwable[] warnings = statement.getStatementWarnings();
                if (warnings != null) {
                    for (Throwable warning : warnings) {
                        scriptContext.getOutputWriter().println(null, warning.getMessage());
                    }
                }
            } catch (Throwable e) {
                log.warn("Can't read execution warnings", e);
            }
            try {
                statement.close();
            } catch (Throwable e) {
                log.error("Error closing statement", e);
            }
            if (this.log.isDebugOutputEnabled()) {
                String duration = DurationFormatter.format(Duration.ofMillis(this.statistics.getExecuteTime()), DurationFormat.MEDIUM);
                this.log.debug(STAT_LOG_PREFIX + "Time: " + duration +
                    (this.statistics.getRowsFetched() >= 0 ? ", fetched " + this.statistics.getRowsFetched() + " row(s)" : "") +
                    (this.statistics.getRowsUpdated() >= 0 ? ", updated " + this.statistics.getRowsUpdated() + " row(s)" : ""));
            }

            totalStatistics.accumulate(statistics);
        }
    }

    private boolean fetchQueryData(DBCSession session, DBCResultSet resultSet, DBDDataReceiver dataReceiver) throws DBException {
        if (dataReceiver == null) {
            // No data pump - skip fetching stage
            return false;
        }
        if (resultSet == null) {
            return false;
        }
        DBRProgressMonitor monitor = session.getProgressMonitor();
        monitor.subTask("Fetch result set");
        DBFetchProgress fetchProgress = new DBFetchProgress(session.getProgressMonitor());

        DBDDataReceiver.startFetchWorkflow(dataReceiver, session, resultSet, 0, 0);

        try (resultSet) {
            long fetchStartTime = System.currentTimeMillis();

            // Fetch all rows
            while (!fetchProgress.isCanceled() && resultSet.nextRow()) {
                dataReceiver.fetchRow(session, resultSet);
                fetchProgress.monitorRowFetch();
            }
            statistics.addFetchTime(System.currentTimeMillis() - fetchStartTime);
        }

        statistics.setRowsFetched(fetchProgress.getRowCount());
        monitor.subTask(fetchProgress.getRowCount() + " rows fetched");

        return true;
    }

    public DBCStatistics getTotalStatistics() {
        return totalStatistics;
    }

}
