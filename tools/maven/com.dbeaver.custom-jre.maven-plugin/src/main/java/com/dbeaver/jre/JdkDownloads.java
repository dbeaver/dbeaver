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
package com.dbeaver.jre;

import org.apache.maven.plugin.logging.Log;
import org.jkiss.code.NotNull;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;

final class JdkDownloads implements AutoCloseable {
    private static final int ATTEMPTS = 5;
    private final Path cache;
    private final Semaphore network;
    private final Log log;
    private final HttpClient client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    JdkDownloads(@NotNull Path cache, @NotNull Semaphore network, @NotNull Log log) {
        this.cache = cache;
        this.network = network;
        this.log = log;
    }

    @Override
    public void close() {
        client.close();
    }

    @NotNull
    Path path(@NotNull Catalog.Artifact artifact) {
        return cache.resolve(Path.of(artifact.url().getPath()).getFileName());
    }

    void fetch(@NotNull Catalog.Artifact artifact) throws IOException, InterruptedException {
        Path destination = path(artifact);
        if (Files.isRegularFile(destination)) {
            return;
        }
        var request = HttpRequest.newBuilder(artifact.url()).timeout(Duration.ofMinutes(15)).build();
        Path partial = Files.createTempFile(cache, "jdk-", ".part");
        try {
            download(request, partial);
            retryLockedFile(() -> Files.move(partial, destination));
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    private void download(@NotNull HttpRequest request, @NotNull Path partial) throws IOException, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            HttpResponse<Path> response;
            try {
                response = transfer(request, partial);
            } catch (FileSystemException | SSLHandshakeException e) {
                throw e;
            } catch (IOException e) {
                if (attempt == ATTEMPTS - 1) {
                    throw e;
                }
                log.warn("Retrying " + request.uri() + ": " + e.getMessage());
                backoff(attempt, 0);
                continue;
            }
            int code = response.statusCode();
            if (code == 200) {
                return;
            }
            if (attempt == ATTEMPTS - 1 || (code != 408 && code != 429 && code / 100 != 5)) {
                throw new IOException("HTTP " + code + " for " + request.uri());
            }
            long wait = response.headers().firstValue("Retry-After").map(JdkDownloads::retryDelay).orElse(0L);
            log.warn("Retrying " + request.uri() + ": HTTP " + code);
            backoff(attempt, wait);
        }
    }

    @NotNull
    private HttpResponse<Path> transfer(@NotNull HttpRequest request, @NotNull Path partial) throws IOException, InterruptedException {
        try (var _ = RuntimeBuilder.Permit.acquire(network)) {
            return client.send(request, info -> info.statusCode() == 200
                ? HttpResponse.BodySubscribers.ofFile(partial)
                : HttpResponse.BodySubscribers.replacing(partial));
        }
    }

    private static long retryDelay(@NotNull String value) {
        try {
            return Duration.ofSeconds(Long.parseLong(value)).toMillis();
        } catch (NumberFormatException _) {
            try {
                var date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
                return Duration.between(ZonedDateTime.now(), date).toMillis();
            } catch (DateTimeParseException _) {
                return 0;
            }
        }
    }

    private static void backoff(int attempt, long minimum) throws InterruptedException {
        long windowMillis = Duration.ofSeconds(Math.powExact(2L, attempt)).toMillis();
        Thread.sleep(Math.max(minimum, ThreadLocalRandom.current().nextLong(windowMillis)));
    }

    static void retryLockedFile(@NotNull RuntimeBuilder.Operation operation) throws IOException, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            try {
                operation.run();
                return;
            } catch (FileSystemException e) {
                String reason = e.getReason();
                if (attempt == ATTEMPTS - 1 || reason == null || !reason.contains("used by another process")) {
                    throw e;
                }
                backoff(attempt, 0);
            }
        }
    }

    void verify(@NotNull Catalog.Artifact artifact, @NotNull Semaphore cpu, @NotNull Semaphore disk)
        throws IOException, InterruptedException {
        Path file = path(artifact);
        for (int attempt = 0; ; attempt++) {
            MessageDigest digest = sha256();
            retryLockedFile(() -> {
                try (var _ = RuntimeBuilder.Permit.acquire(cpu);
                     var _ = RuntimeBuilder.Permit.acquire(disk);
                     var input = Files.newInputStream(file)) {
                    digest.reset();
                    byte[] buffer = new byte[128 * 1024];
                    for (int count; (count = input.read(buffer)) != -1;) {
                        digest.update(buffer, 0, count);
                    }
                }
            });
            String actual = HexFormat.of().formatHex(digest.digest());
            if (artifact.sha256().equals(actual)) {
                return;
            }
            retryLockedFile(() -> Files.delete(file));
            if (attempt > 0) {
                throw new IOException("SHA-256 mismatch for " + file + ": expected " + artifact.sha256() + ", got " + actual);
            }
            log.warn("SHA-256 mismatch for " + file + "; downloading again");
            fetch(artifact);
        }
    }

    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Missing SHA-256 provider", e);
        }
    }
}
