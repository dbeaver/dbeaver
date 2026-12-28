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
package org.jkiss.dbeaver.model.impl.jdbc.exec;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCSavepoint;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;

/**
 * Protects a fallible JDBC operation inside an existing transaction.
 */
public class JDBCTransactionSavepoint implements AutoCloseable {
    private static final Log log = Log.getLog(JDBCTransactionSavepoint.class);

    private static final String SQL_SAVEPOINT = "dbeaver_operation";

    private final Connection connection;
    @Nullable
    private final Savepoint savepoint;
    private final boolean sqlSavepoint;

    public JDBCTransactionSavepoint(@NotNull Connection connection) throws SQLException {
        this(connection, false);
    }

    private JDBCTransactionSavepoint(@NotNull Connection connection, boolean active) throws SQLException {
        this.connection = connection;
        if (connection.getAutoCommit()) {
            savepoint = null;
            if (active) {
                JDBCUtils.executeSQL(connection, "SAVEPOINT " + SQL_SAVEPOINT);
            }
        } else {
            savepoint = connection.setSavepoint();
            if (savepoint == null) {
                throw new SQLException("Unable to create JDBC savepoint");
            }
        }
        sqlSavepoint = active && savepoint == null;
    }

    /** The caller must verify that a transaction is open when JDBC auto-commit is enabled. */
    @NotNull
    public static DBCSavepoint forActiveTransaction(@NotNull JDBCExecutionContext context) throws DBCException {
        Connection connection = context.getConnectionOrNull();
        if (connection == null) {
            throw new DBCException("Disconnected");
        }
        try {
            return new InternalSavepoint(context, connection);
        } catch (SQLException e) {
            throw new DBCException("Cannot create savepoint", e);
        }
    }

    public void rollback() throws SQLException {
        if (sqlSavepoint) {
            JDBCUtils.executeSQL(connection, "ROLLBACK TO SAVEPOINT " + SQL_SAVEPOINT);
            return;
        }
        if (savepoint == null) {
            return;
        }
        try {
            connection.rollback(savepoint);
        } catch (SQLException e) {
            if (JDBCUtils.isRollbackWarning(e)) {
                log.debug("Rollback warning: " + e.getMessage());
            } else {
                throw e;
            }
        }
    }

    public void release() throws SQLException {
        if (sqlSavepoint) {
            JDBCUtils.executeSQL(connection, "RELEASE SAVEPOINT " + SQL_SAVEPOINT);
        } else if (savepoint != null) {
            connection.releaseSavepoint(savepoint);
        }
    }

    @Override
    public void close() {
        try {
            release();
        } catch (SQLException e) {
            log.error("Error releasing JDBC savepoint", e);
        }
    }

    private static final class InternalSavepoint extends JDBCTransactionSavepoint implements DBCSavepoint {
        private final JDBCExecutionContext context;

        private InternalSavepoint(@NotNull JDBCExecutionContext context, @NotNull Connection connection) throws SQLException {
            super(connection, true);
            this.context = context;
        }

        @Override
        public int getId() {
            try {
                return super.savepoint == null ? 0 : super.savepoint.getSavepointId();
            } catch (SQLException e) {
                log.debug("Cannot read savepoint ID", e);
                return 0;
            }
        }

        @Nullable
        @Override
        public String getName() {
            return super.sqlSavepoint ? SQL_SAVEPOINT : null;
        }

        @NotNull
        @Override
        public JDBCExecutionContext getContext() {
            return context;
        }
    }
}
