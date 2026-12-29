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
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPCloseableObject;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLFeatureNotSupportedException;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Limits export rollback to a transaction started by the exporter or a savepoint in the user's transaction.
 */
final class ExportTransaction implements DBPCloseableObject, DBCTransactionListener {
    private static final Log log = Log.getLog(ExportTransaction.class);
    private static final Map<DBCExecutionContext, ReentrantLock> READ_LOCKS = Collections.synchronizedMap(new WeakHashMap<>());

    private final DBCSession session;
    private final DBCTransactionManager manager;
    private final boolean restoreAutoCommit;
    @Nullable
    private final DBCSavepoint savepoint;
    private boolean canRollback;
    private volatile boolean transactionEnded;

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
        // SQL BEGIN can leave JDBC auto-commit on. Only an isolated connection belongs to the exporter.
        boolean autoCommit = manager.isAutoCommit();
        restoreAutoCommit = isolated && autoCommit;
        savepoint = !isolated && !autoCommit && manager.supportsSavepoints()
            ? manager.setSavepoint(session.getProgressMonitor(), null) : null;
        canRollback = isolated || savepoint != null;
        if (restoreAutoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), false);
        } else if (savepoint != null) {
            // A database consumer can end the same transaction before the producer finishes.
            manager.addTransactionListener(this);
        }
    }

    @Override
    public void transactionCommitted() {
        transactionEnded = true;
    }

    @Override
    public void transactionRolledBack(@Nullable DBCSavepoint point) {
        if (point == null) {
            transactionEnded = true;
        }
    }

    @Override
    public void autoCommitChanged(boolean autoCommit) {
        if (autoCommit) {
            transactionEnded = true;
        }
    }

    @Override
    public void transactionContextClosed() {
        transactionEnded = true;
    }

    boolean rollback() throws DBCException {
        if (!canRollback || transactionEnded) {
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
            manager.removeTransactionListener(this);
            if (transactionEnded) {
                return;
            }
            try (DBPCloseableObject release = () -> releaseSavepoint(savepoint)) {
                rollback();
            }
        } else if (rollback() && restoreAutoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), true);
        }
    }

    private void releaseSavepoint(@NotNull DBCSavepoint point) throws DBCException {
        try {
            manager.releaseSavepoint(session.getProgressMonitor(), point);
        } catch (DBCFeatureNotSupportedException e) {
            log.debug("Transaction manager does not support savepoint release", e);
        } catch (DBCException e) {
            // Some drivers support rollback to a savepoint but cannot explicitly release it.
            if (CommonUtils.getCauseOfType(e, SQLFeatureNotSupportedException.class) == null) {
                throw e;
            }
            log.debug("Savepoint release is not supported", e);
        }
    }
}
