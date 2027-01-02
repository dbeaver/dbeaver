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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;

final class RuntimeBuilder {
    record Limits(int downloads, int cpu, int io, int links) {
        Limits {
            if (downloads < 1 || cpu < 1 || io < 1 || links < 1) {
                throw new IllegalArgumentException("All customJre concurrency limits must be positive");
            }
        }
    }

    @FunctionalInterface
    interface Operation {
        void run() throws IOException, InterruptedException;
    }

    private final Path directory;
    private final Path output;
    private final Log log;
    private final Semaphore network;
    private final Semaphore cpu;
    private final Semaphore disk;
    private final Semaphore links;

    RuntimeBuilder(@NotNull Path directory, @NotNull Path output, @NotNull Limits limits, @NotNull Log log) {
        this.directory = directory;
        this.output = output;
        this.log = log;
        network = new Semaphore(limits.downloads());
        cpu = new Semaphore(limits.cpu());
        disk = new Semaphore(limits.io());
        links = new Semaphore(limits.links());
    }

    @FunctionalInterface
    interface Permit extends AutoCloseable {
        @NotNull
        static Permit acquire(@NotNull Semaphore resource) throws InterruptedException {
            resource.acquire();
            return resource::release;
        }

        @Override
        void close();
    }

    void build(@NotNull Catalog.Plan plan) throws IOException, InterruptedException, ExecutionException {
        var jobs = new LinkedHashMap<Catalog.Jdk, Job>();
        Job host = jobs.computeIfAbsent(plan.host(), Job::new);
        plan.targets().forEach(target -> jobs.computeIfAbsent(target, Job::new));
        Files.createDirectories(output);
        Path cache = Files.createDirectories(directory.resolve("downloads"));
        try (var source = new JdkDownloads(cache, network, log)) {
            // Until the host archive is available, even retries have exclusive network access.
            host.download(source);
            runJobs(plan, jobs, host, source);
            for (var target : plan.targets()) {
                Path archive = jobs.get(target).archive;
                JdkDownloads.retryLockedFile(() ->
                    Files.move(archive, output.resolve(target.archiveName()), StandardCopyOption.REPLACE_EXISTING));
            }
        } finally {
            log.info("Runtime build summary (milliseconds):");
            jobs.values().forEach(job -> log.info(job.summary()));
        }
    }

    private void runJobs(
        @NotNull Catalog.Plan plan,
        @NotNull Map<Catalog.Jdk, Job> jobs,
        @NotNull Job host,
        @NotNull JdkDownloads source
    ) throws InterruptedException, ExecutionException {
        var ready = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var completed = new ExecutorCompletionService<Void>(executor);
            try {
                for (Job job : jobs.values()) {
                    completed.submit(() -> {
                        if (job != host) {
                            job.download(source);
                        }
                        job.prepare(source);
                        if (job == host) {
                            ready.countDown();
                        } else {
                            ready.await();
                        }
                        if (plan.targets().contains(job.jdk)) {
                            job.assemble(host.home.resolve(host.jdk.windows() ? "bin/jlink.exe" : "bin/jlink"));
                        }
                        return null;
                    });
                }
                for (var _ : jobs.values()) {
                    completed.take().get();
                }
            } finally {
                // Interrupt transfers, waiters and linkers on the first failure, including a failed host.
                executor.shutdownNow();
            }
        }
    }

    private final class Job {
        private final Catalog.Jdk jdk;
        private final Path root;
        private final Path unpacked;
        private final Path home;
        private final Path archive;
        private final Map<String, Long> timings = new LinkedHashMap<>();
        private long start;
        private long elapsed;
        private String status = "pending";

        Job(@NotNull Catalog.Jdk jdk) {
            this.jdk = jdk;
            root = directory.resolve("runtime-work").resolve(jdk.major() + "-" + jdk.target());
            unpacked = root.resolve("jdk");
            home = jdk.mac() ? unpacked.resolve("Contents/Home") : unpacked;
            archive = root.resolve(jdk.archiveName());
        }

        @NotNull
        String summary() {
            return jdk.target() + ": " + timings + " total=" + elapsed + " " + status;
        }

        void step(@NotNull String name, @NotNull Operation operation) throws IOException, InterruptedException {
            status = "interrupted at " + name;
            long before = System.nanoTime();
            try {
                operation.run();
            } finally {
                long now = System.nanoTime();
                timings.put(name, TimeUnit.NANOSECONDS.toMillis(now - before));
                elapsed = TimeUnit.NANOSECONDS.toMillis(now - start);
            }
        }

        void download(@NotNull JdkDownloads source) throws IOException, InterruptedException {
            start = System.nanoTime();
            log.info(jdk.target() + ": " + jdk.distribution().vendor() + " " + jdk.distribution().distributionVersion());
            step("download", () -> source.fetch(jdk.artifact()));
        }

        void prepare(@NotNull JdkDownloads source) throws IOException, InterruptedException {
            step("verify", () -> source.verify(jdk.artifact(), cpu, disk));
            step("extract", () -> JdkDownloads.retryLockedFile(() -> {
                try (var _ = Permit.acquire(disk)) {
                    RuntimeImage.clearDirectory(root);
                    RuntimeImage.extract(source.path(jdk.artifact()), unpacked);
                    if (!Files.isDirectory(home.resolve("jmods"))) {
                        throw new IOException("Missing JMODs in " + home);
                    }
                }
            }));
            status = "toolchain ready";
        }

        void assemble(@NotNull Path jlink) throws IOException, InterruptedException {
            Path image = root.resolve("image");
            Path stage = root.resolve("stage");
            step("link", () -> {
                try (var _ = Permit.acquire(links); var _ = Permit.acquire(cpu)) {
                    RuntimeImage.link(jlink, jdk, home, image);
                }
            });
            step("stage", () -> JdkDownloads.retryLockedFile(() -> {
                try (var _ = Permit.acquire(disk)) {
                    RuntimeImage.stage(jdk, unpacked, image, stage);
                }
            }));
            step("zip", () -> JdkDownloads.retryLockedFile(() -> {
                try (var _ = Permit.acquire(cpu); var _ = Permit.acquire(disk)) {
                    RuntimeImage.zip(stage, archive);
                }
            }));
            status = "OK";
        }
    }
}
