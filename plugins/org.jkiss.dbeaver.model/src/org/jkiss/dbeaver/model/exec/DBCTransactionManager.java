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

package org.jkiss.dbeaver.model.exec;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPTransactionIsolation;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

/**
* Transaction manager.
 * It can be implemented by execution context.
 */
public interface DBCTransactionManager {
    DBPTransactionIsolation getTransactionIsolation() throws DBCException;

    void setTransactionIsolation(@NotNull DBRProgressMonitor monitor, @NotNull DBPTransactionIsolation transactionIsolation) throws DBCException;

    boolean isAutoCommit() throws DBCException;

    void setAutoCommit(@NotNull DBRProgressMonitor monitor, boolean autoCommit) throws DBCException;

    /** Server state, including transactions started by SQL with auto-commit enabled. */
    enum TransactionState {
        IDLE, OPEN, FAILED, UNKNOWN
    }

    /**
     * Returns null if only the commit mode is available. UNKNOWN means the server state
     * could not be determined and the caller must preserve the current transaction.
     */
    @Nullable
    default TransactionState getServerTransactionState() {
        return null;
    }

    /** Creates a savepoint without changing the commit mode, or returns null if unsupported. */
    @Nullable
    default OperationSavepoint createOperationSavepoint() throws DBCException {
        return null;
    }

    /** A savepoint scoped to one operation. Closing it releases the savepoint without rolling back. */
    interface OperationSavepoint extends AutoCloseable {
        void rollback() throws DBCException;

        @Override
        void close() throws DBCException;
    }

    boolean supportsSavepoints();

    @NotNull
    DBCSavepoint setSavepoint(@NotNull DBRProgressMonitor monitor, @Nullable String name) throws DBCException;

    void releaseSavepoint(@NotNull DBRProgressMonitor monitor, @NotNull DBCSavepoint savepoint) throws DBCException;

    void commit(@NotNull DBCSession session) throws DBCException;

    void rollback(@NotNull DBCSession session, @Nullable DBCSavepoint savepoint) throws DBCException;

    boolean isSupportsTransactions();

    /**
     * Returns when successful DDL becomes visible outside this transaction context.
     */
    @NotNull
    default DBCDDLTransactionBehavior getDDLTransactionBehavior() {
        return DBCDDLTransactionBehavior.AUTO;
    }

    /**
     * Returns whether this manager emits successful transaction state changes to registered listeners.
     */
    default boolean supportsTransactionListeners() {
        return false;
    }

    /**
     * Registers a listener for successful transaction state changes when supported by this manager.
     */
    default void addTransactionListener(@NotNull DBCTransactionListener listener) {
    }

    /**
     * Removes a previously registered transaction listener.
     */
    default void removeTransactionListener(@NotNull DBCTransactionListener listener) {
    }
}
