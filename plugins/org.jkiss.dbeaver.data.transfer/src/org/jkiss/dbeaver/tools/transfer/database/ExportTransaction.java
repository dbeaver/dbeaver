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
record ExportTransaction(
    @NotNull DBCSession session,
    @Nullable DBCTransactionManager owner,
    boolean restoreAutoCommit,
    @Nullable DBCTransactionStateProvider.Savepoint savepoint
) implements AutoCloseable {
    private static final Log log = Log.getLog(ExportTransaction.class);
    private static final Map<DBCExecutionContext, ReentrantLock> READ_LOCKS = Collections.synchronizedMap(new WeakHashMap<>());

    // Even rollback to a savepoint can close another producer's cursor on the same connection.
    @Nullable
    static DBPCloseableObject lockSharedRead(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext context,
        boolean countRows
    ) throws DBInterruptedException, DBCException {
        if (!requiresReadTransaction(context)) {
            // A row count in manual mode can create a named savepoint shared by competing producers.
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
        if (!isolated && manager instanceof DBCTransactionStateProvider provider) {
            // An explicit BEGIN can leave the JDBC auto-commit flag set.
            var state = provider.getTransactionState();
            if (state == DBCTransactionStateProvider.State.FAILED) {
                throw new DBCException("Cannot export from an aborted transaction");
            }
            if (state == DBCTransactionStateProvider.State.UNKNOWN) {
                return new ExportTransaction(session, null, false, null);
            }
            if (state == DBCTransactionStateProvider.State.OPEN || !autoCommit) {
                return new ExportTransaction(session, null, false, provider.createSavepoint());
            }
        } else if (!isolated && !autoCommit) {
            DBCSavepoint point = manager.supportsSavepoints()
                ? manager.setSavepoint(session.getProgressMonitor(), "Data transfer start") : null;
            return new ExportTransaction(session, null, false, point == null ? null : new ManagerSavepoint(session, manager, point));
        }
        if (autoCommit) {
            manager.setAutoCommit(session.getProgressMonitor(), false);
        }
        return new ExportTransaction(session, manager, autoCommit, null);
    }

    boolean rollback() throws DBCException {
        if (savepoint != null) {
            savepoint.rollback();
        } else if (owner != null) {
            owner.rollback(session, null);
        } else {
            return false;
        }
        return true;
    }

    @Override
    public void close() throws DBCException {
        try (savepoint) {
            rollback();
        }
        // Switching back to auto-commit after a failed rollback could commit pending changes.
        if (restoreAutoCommit && owner != null) {
            owner.setAutoCommit(session.getProgressMonitor(), true);
        }
    }

    private record ManagerSavepoint(
        @NotNull DBCSession session,
        @NotNull DBCTransactionManager manager,
        @NotNull DBCSavepoint point
    ) implements DBCTransactionStateProvider.Savepoint {
        @Override
        public void rollback() throws DBCException {
            manager.rollback(session, point);
        }

        @Override
        public void close() throws DBCException {
            try {
                manager.releaseSavepoint(session.getProgressMonitor(), point);
            } catch (DBCFeatureNotSupportedException e) {
                log.debug("Transaction manager does not support savepoint release", e);
            } catch (DBCException e) {
                // Some drivers support rollback to a savepoint but cannot explicitly release it.
                if (CommonUtils.getCauseOfType(e, SQLFeatureNotSupportedException.class) == null) {
                    throw e;
                }
                log.debug("Driver does not support savepoint release", e);
            }
        }
    }
}
