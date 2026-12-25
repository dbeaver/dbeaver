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
import org.jkiss.dbeaver.model.exec.DBCFileWriteDeniedException;
import org.jkiss.dbeaver.model.messages.ModelMessages;

import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;

/** H2 uses the application loader, without any DBeaver registry classes. */
public final class QueryScopeTest {
    public static void main(@NotNull String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of("target"), "scope-").toRealPath();
        Path file = dir.resolve("backup.sql");
        String sql = "SCRIPT TO '" + file.toString().replace("'", "''") + "'";
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:scope");
             var statement = connection.createStatement();
             var prepared = connection.prepareStatement(sql);
             var callable = connection.prepareCall(sql)) {
            try (var rows = JDBCQueryScope.call(() -> statement.executeQuery("SELECT 42"))) {
                if (!JDBCQueryScope.call(rows::next) || rows.getInt(1) != 42) {
                    throw new AssertionError("SELECT failed");
                }
            }
            if (args.length == 1 && "without-agent".equals(args[0])) {
                JDBCQueryScope.call(() -> statement.execute(sql));
                if (Files.size(file) == 0) {
                    throw new AssertionError("Expected ordinary JDBC export without the agent");
                }
                return;
            }
            denied(() -> statement.execute(sql));
            denied(prepared::execute);
            denied(callable::execute);
            var protocolError = new SQLException("Invalid message type", "IX000");
            try {
                JDBCQueryScope.call(() -> {
                    try {
                        statement.execute(sql);
                    } catch (SQLException ignored) {
                        throw protocolError;
                    }
                    throw new AssertionError("Expected denial");
                });
            } catch (DBCFileWriteDeniedException e) {
                if (e.getCause() != protocolError || !ModelMessages.model_jdbc_filesystem_write_denied.equals(e.getMessage())) {
                    throw e;
                }
            }
            try {
                JDBCQueryScope.call(() -> {
                    throw protocolError;
                });
            } catch (SQLException e) {
                if (!protocolError.equals(e)) {
                    throw new AssertionError("Denial leaked to the next call", e);
                }
            }
            statement.execute("CREATE TABLE fixture(id INT)");
            statement.addBatch("INSERT INTO fixture VALUES (1)");
            if (JDBCQueryScope.call(statement::executeBatch)[0] != 1) {
                throw new AssertionError("Batch failed");
            }
            if (Files.exists(file)) {
                throw new AssertionError("Export created a file");
            }
            statement.execute(sql);
            if (Files.size(file) == 0) {
                throw new AssertionError("Scope leaked after exception");
            }
            // Service pools use plain JDBC outside the query scope, including after a failed query.
            String url = "jdbc:h2:" + dir.resolve("service");
            try (var service = DriverManager.getConnection(url); var create = service.createStatement()) {
                create.execute("CREATE TABLE history AS SELECT 42 AS id");
            }
            try (var service = DriverManager.getConnection(url); var read = service.createStatement();
                 var rows = read.executeQuery("SELECT id FROM history")) {
                if (!rows.next() || rows.getInt(1) != 42) {
                    throw new AssertionError("Service database did not persist");
                }
            }
        } finally {
            Files.deleteIfExists(dir.resolve("service.mv.db"));
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
    }

    private static void denied(@NotNull ScopedValue.CallableOp<?, SQLException> action) throws SQLException {
        try {
            JDBCQueryScope.call(action);
            throw new AssertionError("Expected write denial");
        } catch (DBCFileWriteDeniedException e) {
            if (!ModelMessages.model_jdbc_filesystem_write_denied.equals(e.getMessage())) {
                throw e;
            }
            for (Throwable error : e) {
                if (error instanceof AccessDeniedException) {
                    return;
                }
            }
            throw e;
        }
    }
}
