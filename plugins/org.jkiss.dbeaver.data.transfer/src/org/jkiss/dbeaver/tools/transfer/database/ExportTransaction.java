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

package org.jkiss.dbeaver.tools.transfer.database;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPCloseableObject;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBInterruptedException;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Limits export rollback to a transaction started by the exporter or a savepoint in the user's transaction.
 */
record ExportTransaction(
    @NotNull DBCSession session,
    @Nullable DBCTransactionManager manager,
    boolean restoreAutoCommit,
    @Nullable DBCSavepoint savepoint
) implements AutoCloseable {
    private static final Map<DBCExecutionContext, ReentrantLock> READ_LOCKS = Collections.synchronizedMap(new WeakHashMap<>());

    // Even rollback to a savepoint can close another producer's cursor on the same connection.
    @Nullable
    static DBPCloseableObject lockSharedRead(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext context,
        boolean countRows
    ) throws DBInterruptedException, DBCException {
        if (!requiresReadTransaction(context)) {
            // A failed row count may need to roll back to the export's savepoint.
            if (!countRows) {
                return null;
            }
            var manager = DBUtils.getTransactionManager(context);
            if (manager != null && (!manager.isSupportsTransactions() || manager.isAutoCommit())) {
                return null;
            }
        }
        var lock = READ_LOCKS.computeIfAbsent(context, key -> new ReentrantLock(true));
        try {
            while (!lock.tryLock(100, TimeUnit.MILLISECONDS)) {
                if (monitor.isCanceled()) {
                    throw new DBInterruptedException("Data transfer was canceled");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DBInterruptedException("Data transfer was canceled", e);
        }
        return lock::unlock;
    }

    private static boolean requiresReadTransaction(@NotNull DBCExecutionContext context) {
        return Boolean.TRUE.equals(context.getDataSource().getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS));
    }

    @Nullable
    static ExportTransaction open(@NotNull DBCSession session, boolean isolated) throws DBCException {
        DBCExecutionContext context = session.getExecutionContext();
        DBCTransactionManager manager = DBUtils.getTransactionManager(context);
        if (manager == null || !manager.isSupportsTransactions()) {
            return null;
        }
        boolean autoCommit = manager.isAutoCommit();
        if (!isolated && autoCommit && !requiresReadTransaction(context)) {
            return null;
        }
        if (!isolated) {
            // An explicit BEGIN can leave the JDBC auto-commit flag set.
            var state = manager.getServerTransactionState();
            if (state == DBCTransactionManager.TransactionState.FAILED) {
                throw new DBCException("Cannot export from an aborted transaction");
            }
            if (state == DBCTransactionManager.TransactionState.UNKNOWN) {
                return new ExportTransaction(session, null, false, null);
            }
            if (state == DBCTransactionManager.TransactionState.OPEN || !autoCommit) {
                DBCSavepoint savepoint = manager.createOperationSavepoint();
                // Passing null to rollback would discard the entire user transaction.
                return new ExportTransaction(session, savepoint == null ? null : manager, false, savepoint);
            }
        }
        if (autoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), false);
        }
        return new ExportTransaction(session, manager, autoCommit, null);
    }

    boolean rollback() throws DBCException {
        if (manager == null) {
            return false;
        }
        manager.rollback(session, savepoint);
        return true;
    }

    @Override
    public void close() throws DBException {
        if (manager == null) {
            return;
        }
        try (
            DBPCloseableObject release = savepoint == null ? null : () -> manager.releaseSavepoint(session.getProgressMonitor(), savepoint)
        ) {
            rollback();
        }
        // Switching back to auto-commit after a failed rollback could commit pending changes.
        if (restoreAutoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), true);
        }
    }
}
