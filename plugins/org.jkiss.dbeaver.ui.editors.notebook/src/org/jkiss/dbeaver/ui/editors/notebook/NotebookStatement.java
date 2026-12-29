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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBFetchProgress;
import org.jkiss.dbeaver.model.DBPContextProvider;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.data.DBDDataReceiver;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionSource;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.DBCStatementType;
import org.jkiss.dbeaver.model.exec.DBCStatistics;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.data.SQLQueryDataContainer;
import org.jkiss.dbeaver.ui.editors.notebook.messages.NotebookMessages;

import java.util.concurrent.atomic.AtomicBoolean;

/** One explicit execution. A grid refresh, export or segment request must never replay a write. */
final class NotebookStatement extends SQLQueryDataContainer {
    private final AtomicBoolean started = new AtomicBoolean();
    private volatile boolean truncated;

    NotebookStatement(@NotNull DBPContextProvider context, @NotNull SQLQuery query, @NotNull SQLScriptContext script) {
        super(context, query, script, Log.getLog(NotebookStatement.class));
    }

    boolean isTruncated() {
        return truncated;
    }

    @NotNull
    @Override
    public String[] getSupportedFeatures() {
        return new String[] {FEATURE_DATA_SELECT, FEATURE_DATA_MODIFIED_ON_REFRESH};
    }

    @NotNull
    @Override
    public DBCStatistics readData(
        @Nullable DBCExecutionSource source,
        @NotNull DBCSession session,
        @NotNull DBDDataReceiver receiver,
        @Nullable DBDDataFilter filter,
        long firstRow,
        long maxRows,
        long flags,
        int fetchSize
    ) throws DBException {
        if (firstRow != 0 || !started.compareAndSet(false, true)) {
            throw new DBCException(NotebookMessages.rerun);
        }
        var query = (SQLQuery) getQuery();
        var statistics = new DBCStatistics();
        statistics.setQueryText(query.getText());
        // A driver-side row limit can change the number of rows affected by DML.
        try (var statement = DBUtils.makeStatement(source, session, DBCStatementType.SCRIPT, query, 0, 0)) {
            boolean hasRows = execute(statement, query);
            statistics.addExecuteTime();
            if (hasRows) {
                try (var rows = statement.openResultSet()) {
                    if (rows != null) {
                        var progress = new DBFetchProgress(session.getProgressMonitor());
                        DBDDataReceiver.startFetchWorkflow(receiver, session, rows, 0, 0);
                        // Limit the client buffer only. Never request another segment for a write.
                        long limit = maxRows > 0 ? maxRows : Math.max(1, session.getDataSource().getContainer()
                            .getPreferenceStore().getDefaultInt(ModelPreferences.RESULT_SET_MAX_ROWS));
                        while (!progress.isCanceled() && rows.nextRow()) {
                            if (progress.isMaxRowsFetched(limit)) {
                                truncated = true;
                                break;
                            }
                            receiver.fetchRow(session, rows);
                            progress.monitorRowFetch();
                        }
                        progress.dumpStatistics(statistics);
                        return statistics;
                    }
                }
            }
            // Some drivers (including SQLite) return the preceding DML count for DDL and transaction commands.
            long count = query.getType().getCategory() == SQLQueryCategory.DML ? statement.getUpdateRowCount() : -1;
            statistics.setRowsUpdated(count);
            statistics.addStatementsCount();
        }
        return statistics;
    }

    static boolean isSmartAutoCommit(@NotNull DBPDataSourceContainer container) {
        var preferences = container.getPreferenceStore();
        return preferences.contains(ModelPreferences.TRANSACTIONS_SMART_COMMIT)
            ? preferences.getBoolean(ModelPreferences.TRANSACTIONS_SMART_COMMIT)
            : container.getConnectionConfiguration().getConnectionType().isSmartCommit();
    }

    private static boolean execute(@NotNull DBCStatement statement, @NotNull SQLQuery query) throws DBCException {
        var session = statement.getSession();
        boolean smartCommit = isSmartAutoCommit(session.getDataSource().getContainer());
        boolean switched = smartCommit && DBExecUtils.checkSmartAutoCommit(session, query.getText());
        try {
            return statement.executeStatement();
        } catch (DBCException | RuntimeException e) {
            // Restore only the mode this statement changed. Never commit a pre-existing transaction.
            if (switched) {
                var manager = DBUtils.getTransactionManager(session.getExecutionContext());
                if (manager != null) {
                    try {
                        manager.setAutoCommit(session.getProgressMonitor(), true);
                    } catch (DBCException recoveryError) {
                        e.addSuppressed(recoveryError);
                    }
                }
            }
            throw e;
        }
    }
}
