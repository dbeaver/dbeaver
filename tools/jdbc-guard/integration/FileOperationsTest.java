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

import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class FileOperationsTest {
    public static void main(@NotNull String[] args) throws Exception {
        Path sentinel = Files.createTempFile("sentinel-", ".txt").toRealPath();
        try {
            Files.writeString(sentinel, "original");
            Path scratch = JDBCQueryScope.call(() -> {
                try {
                    return Files.createTempDirectory("fixture-");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            Files.createSymbolicLink(scratch.resolve(sentinel.getFileName()), sentinel);
            try {
                JDBCQueryScope.bind(() -> checkOperations(scratch, sentinel));
                throw new AssertionError("Expected policy error");
            } catch (DBCFileWriteDeniedException expected) {
                if (expected.getCause() != null) {
                    throw expected;
                }
            }
        } finally {
            Files.deleteIfExists(sentinel);
        }
    }

    private static void checkOperations(@NotNull Path scratch, @NotNull Path sentinel) {
        try {
            Path allowed = Files.createTempFile(scratch, "driver", ".txt");
            try {
                Files.writeString(allowed, "original");
                Path outside = sentinel.resolveSibling(allowed.getFileName());
                expectOpenDenied(() -> new FileOutputStream(outside.toFile()).close());
                expectDenied(() -> Files.writeString(outside, "changed"));
                expectOpenDenied(() -> new RandomAccessFile(outside.toFile(), "rw").close());
                expectDenied(() -> FileChannel.open(outside, StandardOpenOption.CREATE, StandardOpenOption.WRITE).close());
                expectDenied(() -> AsynchronousFileChannel.open(outside, StandardOpenOption.CREATE, StandardOpenOption.WRITE).close());
                if (Files.exists(outside)) {
                    throw new AssertionError("Denied open created a file");
                }
                expectDenied(() -> Files.move(allowed, outside));
                expectDenied(() -> Files.copy(allowed, outside));
                expectDenied(() -> allowed.toFile().renameTo(outside.toFile()));
                expectDenied(() -> Files.delete(sentinel));
                expectDenied(() -> Files.createLink(scratch.resolve("hardlink"), sentinel));
                expectDenied(() -> Files.createSymbolicLink(scratch.resolve("symlink"), sentinel));
                expectOpenDenied(() -> new FileOutputStream(sentinel.toFile()).close());
                expectDenied(() -> Files.writeString(sentinel, "changed", StandardOpenOption.APPEND));
                expectDenied(() -> Files.writeString(scratch.resolve("../" + sentinel.getFileName()), "changed"));
                expectDenied(() -> Files.writeString(scratch.resolve(sentinel.getFileName()), "changed"));
                if (!Files.readString(sentinel).equals("original")) {
                    throw new AssertionError("Sentinel changed");
                }
            } finally {
                Files.deleteIfExists(allowed);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void expectOpenDenied(@NotNull Operation operation) throws IOException {
        try {
            operation.run();
        } catch (FileNotFoundException expected) {
            if (expected.getCause() instanceof AccessDeniedException) {
                return;
            }
            throw expected;
        }
        throw new AssertionError("Expected java.io open denial");
    }

    private static void expectDenied(@NotNull Operation operation) throws IOException {
        try {
            operation.run();
        } catch (AccessDeniedException | SecurityException expected) {
            return;
        }
        throw new AssertionError("Expected access denied");
    }

    private interface Operation {
        void run() throws IOException;
    }
}
