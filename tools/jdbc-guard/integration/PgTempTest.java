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
import org.postgresql.util.StreamWrapper;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;

public final class PgTempTest {
    public static void main(@NotNull String[] args) throws Exception {
        Path systemTemp = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
        Path host = Files.createTempFile("host-", ".tmp").toRealPath();
        try {
            if (!host.getParent().equals(systemTemp)) {
                throw new AssertionError("Application temp directory changed");
            }
            var parameter = new StreamWrapper[1];
            JDBCQueryScope.bind(() -> parameter[0] = new StreamWrapper(new ByteArrayInputStream(new byte[51200])));
            Path folder = JDBCQueryScope.call(() -> {
                try {
                    Path nio = Files.createTempFile("nio-", ".tmp").toRealPath();
                    Path io = File.createTempFile("legacy-", ".tmp").toPath().toRealPath();
                    Path root = nio.getParent();
                    if (!root.equals(io.getParent()) || !systemTemp.equals(root.getParent())
                        || !root.getFileName().toString().startsWith("jdbc-guard-")) {
                        throw new AssertionError("Wrong JDBC temporary directory");
                    }
                    File bufferDir = new File(System.getProperty("java.io.tmpdir"));
                    Path buffer = File.createTempFile("jtds", ".tmp", bufferDir).toPath();
                    Path explicit = Files.createTempFile(systemTemp, "explicit-", ".tmp");
                    Path parquet = Files.createTempDirectory("dbeaver-parquet-");
                    Path nested = Files.createTempDirectory(parquet, "nested-");
                    Path copy = Files.createTempFile(nested, "part-", ".tmp");
                    Files.writeString(copy, "fixture");
                    if (!root.equals(buffer.getParent()) || !root.equals(explicit.getParent())
                        || !root.equals(parquet.getParent()) || !nested.equals(copy.getParent())) {
                        throw new AssertionError("Temporary files escaped JDBC directory");
                    }
                    try (var files = Files.newDirectoryStream(root, "postgres-pgjdbc-stream*.tmp")) {
                        Path pg = files.iterator().next();
                        try (var stream = parameter[0]) {
                            if (stream.getStream().readAllBytes().length != 51200) {
                                throw new AssertionError("Truncated parameter");
                            }
                        }
                        if (Files.exists(pg)) {
                            throw new AssertionError("pgJDBC did not remove the file");
                        }
                    }
                    return parquet;
                } catch (IOException e) {
                    throw new SQLException(e);
                }
            });
            checkSwallowedDenial(folder.resolve("../outside"));
            checkSwallowedDenial(host);
        } finally {
            Files.deleteIfExists(host);
        }
    }

    private static void checkSwallowedDenial(@NotNull Path file) throws SQLException {
        try {
            JDBCQueryScope.bind(() -> {
                try {
                    Files.writeString(file, "unexpected");
                    throw new AssertionError("Unexpected write");
                } catch (AccessDeniedException expected) {
                    // Simulate a driver consuming the exception.
                } catch (IOException e) {
                    throw new SQLException(e);
                }
            });
            throw new AssertionError("Missing policy error");
        } catch (DBCFileWriteDeniedException e) {
            if (e.getCause() != null || !ModelMessages.model_jdbc_filesystem_write_denied.equals(e.getMessage())) {
                throw e;
            }
        }
    }
}
