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

/**
 * Optional support for transactions started directly by SQL, independently of JDBC auto-commit.
 */
public interface DBCTransactionStateProvider {
    enum State {
        IDLE, OPEN, FAILED, UNKNOWN
    }

    @NotNull
    State getTransactionState();

    /**
     * Protect an operation inside the current transaction without changing the connection's commit mode.
     * Returns null if the server does not support this operation.
     */
    @Nullable
    Savepoint createSavepoint() throws DBCException;

    /**
     * Protects the surrounding transaction until the caller releases the savepoint with {@link #close()}.
     */
    interface Savepoint extends AutoCloseable {
        void rollback() throws DBCException;

        @Override
        void close() throws DBCException;
    }
}
