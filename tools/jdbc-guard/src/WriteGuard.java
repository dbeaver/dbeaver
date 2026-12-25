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
package org.jkiss.dbeaver.jdbc.guard;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

public final class WriteGuard {
    private static final int RAF_READ_WRITE = 2; // java.io.RandomAccessFile.O_RDWR on JDK 25
    private static final Path SYSTEM_TEMP = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
    private static Path scratch;
    private static final ThreadLocal<Boolean> LOGGING = new ThreadLocal<>();
    // The bootstrap agent must not keep an unloaded JDBC bundle alive.
    private static volatile WeakReference<Consumer<String>> diagnostics = new WeakReference<>(null);
    private static final ScopedValue<AtomicBoolean> QUERY = ScopedValue.newInstance();

    @NotNull
    public static Function<AtomicBoolean, ScopedValue.Carrier> queryScopeFactory(@NotNull Consumer<String> logger) {
        diagnostics = new WeakReference<>(logger);
        return denied -> ScopedValue.where(QUERY, QUERY.isBound() ? QUERY.get() : denied);
    }

    static void initialize() throws IOException {
        scratch = Files.createTempDirectory("jdbc-guard-").toRealPath();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> cleanScratch(scratch), "JDBC temp cleanup"));
        System.setProperty("dbeaver.jdbcGuard.scopeProvider", WriteGuard.class.getName());
    }

    @Nullable
    public static Path tempDirectory(@Nullable Path requested) throws IOException {
        if (!QUERY.isBound()) {
            return requested;
        }
        Path root = scratch;
        Path target = requested == null || SYSTEM_TEMP.equals(requested.toAbsolutePath()) || root.getParent().equals(requested)
            ? root : requested;
        // File.createTempFile can create a file without going through the NIO provider.
        if (!insideScratch(root, target.toAbsolutePath())) {
            logDenial("temp");
            throw new AccessDeniedException(target.toString(), null, "JDBC temporary directory denied");
        }
        return target;
    }

    @Nullable
    public static File tempDirectory(@Nullable File requested) throws IOException {
        if (!QUERY.isBound()) {
            return requested;
        }
        Path directory = tempDirectory(requested == null ? null : requested.toPath());
        return directory == null ? null : directory.toFile();
    }

    private static void cleanScratch(@NotNull Path root) {
        try {
            if (Files.isSymbolicLink(root) || !root.equals(root.toRealPath())) {
                return;
            }
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                @NotNull
                public FileVisitResult visitFile(@NotNull Path file, @NotNull BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                @NotNull
                public FileVisitResult postVisitDirectory(@NotNull Path dir, @Nullable IOException error) throws IOException {
                    if (error != null) {
                        throw error;
                    }
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            logWarning("Could not remove JDBC temporary files");
        }
    }

    public static void check(@NotNull String file, int mode) throws FileNotFoundException {
        if ((mode & RAF_READ_WRITE) != 0) {
            check(file);
        }
    }

    public static void check() {
        if (QUERY.isBound()) {
            logDenial("link");
            throw new SecurityException("JDBC link creation denied");
        }
    }

    public static void check(@NotNull File file) {
        if (QUERY.isBound()) {
            try {
                checkPath(file.toPath());
            } catch (IOException e) {
                throw new SecurityException("JDBC file operation denied", e);
            }
        }
    }

    public static void check(@NotNull Path path) throws IOException {
        if (QUERY.isBound()) {
            checkPath(path);
        }
    }

    public static void check(@NotNull String file) throws FileNotFoundException {
        if (QUERY.isBound()) {
            try {
                checkPath(Path.of(file));
            } catch (IOException e) {
                // RandomAccessFile and FileOutputStream report denied opens as FileNotFoundException.
                var failure = new FileNotFoundException("Permission denied");
                failure.initCause(e);
                throw failure;
            }
        }
    }

    public static void check(@NotNull Path path, @NotNull Set<?> options) throws IOException {
        if (options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND)
            || options.contains(StandardOpenOption.DELETE_ON_CLOSE)) {
            check(path);
        }
    }

    private static void logDenial(@NotNull String operation) {
        QUERY.get().set(true);
        logWarning("[jdbc-guard] DENY JDBC " + operation + " thread=" + Thread.currentThread().threadId());
    }

    private static void logWarning(@NotNull String message) {
        Consumer<String> logger = diagnostics.get();
        if (logger == null || Boolean.TRUE.equals(LOGGING.get())) {
            return;
        }
        LOGGING.set(true);
        try {
            logger.accept(message);
        } catch (RuntimeException | LinkageError ignored) {
            // A logging failure must never replace the original denial.
        } finally {
            LOGGING.remove();
        }
    }

    private static void checkPath(@NotNull Path path) throws IOException {
        Path absolute = path.toAbsolutePath();
        if (absolute.equals(scratch) || !insideScratch(scratch, absolute)) {
            logDenial("write");
            throw new AccessDeniedException(path.toString(), null, "JDBC filesystem write denied");
        }
    }

    private static boolean insideScratch(@NotNull Path root, @NotNull Path path) {
        if (!path.startsWith(root) || !path.equals(path.normalize())) {
            return false;
        }
        for (Path part = path; !part.equals(root); part = part.getParent()) {
            if (Files.isSymbolicLink(part)) {
                return false;
            }
        }
        return !Files.isSymbolicLink(root);
    }
}
