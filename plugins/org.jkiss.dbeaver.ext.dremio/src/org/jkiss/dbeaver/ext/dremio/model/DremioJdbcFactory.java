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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCObjectSupplier;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCFactoryDefault;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCStatementImpl;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

final class DremioJdbcFactory extends JDBCFactoryDefault {
    @NotNull
    @Override
    public JDBCStatement createStatement(
        @NotNull JDBCSession session,
        @NotNull JDBCObjectSupplier<Statement> original,
        boolean disableLogging
    ) throws SQLException {
        return new JDBCStatementImpl<>(session, original, null, disableLogging) {
            @NotNull
            @Override
            protected SQLException handleExecuteError(@NotNull Throwable error) {
                return super.handleExecuteError(error instanceof SQLException e ? cleanError(e, getQueryString()) : error);
            }
        };
    }

    @NotNull
    @Override
    public JDBCPreparedStatement createPreparedStatement(
        @NotNull JDBCSession session,
        @NotNull JDBCObjectSupplier<PreparedStatement> original,
        @Nullable String sql,
        boolean disableLogging
    ) throws SQLException {
        try {
            return super.createPreparedStatement(session, original, sql, disableLogging);
        } catch (SQLException e) {
            throw cleanError(e, sql);
        }
    }

    @NotNull
    static SQLException cleanError(@NotNull SQLException error, @Nullable String sql) {
        String message = error.getMessage();
        if (sql == null || sql.isEmpty() || message == null) {
            return error;
        }
        // Avatica prefixes the SQL and Dremio appends it. Match the actual query, including embedded quotes and newlines.
        String prefix = "Error while executing SQL \"" + sql + "\": ";
        if (message.startsWith(prefix)) {
            message = message.substring(prefix.length());
        } else if (message.equals("while preparing SQL: " + sql) && error.getCause() != null) {
            message = error.getCause().getMessage();
        }
        String suffix = "\nSQL Query " + sql;
        if (message != null && message.endsWith(suffix)) {
            message = message.substring(0, message.length() - suffix.length()).stripTrailing();
        }
        if (message == null || message.isBlank() || message.equals(error.getMessage())) {
            return error;
        }
        return new SQLException(message, error.getSQLState(), error.getErrorCode(), error);
    }
}
