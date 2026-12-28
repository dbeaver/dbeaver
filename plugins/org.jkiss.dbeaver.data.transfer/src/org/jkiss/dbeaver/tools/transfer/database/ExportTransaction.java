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
import org.jkiss.dbeaver.model.exec.DBCTransactionManager.TransactionState;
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
final class ExportTransaction implements DBPCloseableObject {
    private static final Map<DBCExecutionContext, ReentrantLock> READ_LOCKS = Collections.synchronizedMap(new WeakHashMap<>());

    private final DBCSession session;
    private final DBCTransactionManager manager;
    private final boolean restoreAutoCommit;
    @Nullable
    private final DBCSavepoint savepoint;
    private boolean canRollback;

    // Even rollback to a savepoint can close another producer's cursor on the same connection.
    @Nullable
    static DBPCloseableObject lockSharedRead(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext context,
        boolean countRows
    ) throws DBInterruptedException, DBCException {
        if (!requiresReadTransaction(context)) {
            // A failed row count may need to roll back to the export's savepoint.
            var manager = countRows ? DBUtils.getTransactionManager(context) : null;
            if (manager == null || !manager.isSupportsTransactions() || manager.isAutoCommit()) {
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
        var manager = DBUtils.getTransactionManager(session.getExecutionContext());
        return manager != null && manager.isSupportsTransactions() ? new ExportTransaction(session, manager, isolated) : null;
    }

    private ExportTransaction(@NotNull DBCSession session, @NotNull DBCTransactionManager manager, boolean isolated) throws DBCException {
        this.session = session;
        this.manager = manager;
        // An explicit BEGIN can leave JDBC auto-commit on.
        boolean autoCommit = manager.isAutoCommit();
        var state = isolated || !autoCommit ? null : manager.getServerTransactionState();
        if (state == TransactionState.FAILED) {
            throw new DBCException("Cannot export from an aborted transaction");
        }
        restoreAutoCommit = autoCommit && (state == null || state == TransactionState.IDLE);
        boolean owned = isolated || restoreAutoCommit;
        savepoint = owned || state == TransactionState.UNKNOWN ? null : manager.createOperationSavepoint();
        // A null savepoint means a full rollback, which is safe only for our own transaction.
        canRollback = owned || savepoint != null;
        if (restoreAutoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), false);
        }
    }

    boolean rollback() throws DBCException {
        if (!canRollback) {
            return false;
        }
        // Do not retry a failed count rollback or re-enable auto-commit after it fails.
        canRollback = false;
        manager.rollback(session, savepoint);
        canRollback = true;
        return true;
    }

    @Override
    public void close() throws DBException {
        if (savepoint != null) {
            try (DBPCloseableObject release = () -> manager.releaseSavepoint(session.getProgressMonitor(), savepoint)) {
                rollback();
            }
        } else if (rollback() && restoreAutoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), true);
        }
    }
}
