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

import com.google.gson.Gson;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

record Catalog(int current, @NotNull Map<Integer, Release> releases) {
    private static final String WINDOWS = "windows";
    private static final String MAC = "macosx";
    private static final String X64 = "x86_64";
    private static final String ARM64 = "aarch64";

    enum JreFlavor { DESKTOP, CLI, SERVER }

    record Release(@NotNull List<Distribution> distributions) {}

    record Distribution(
        @NotNull String vendor,
        @NotNull String vm,
        @NotNull String javaVersion,
        @NotNull String distributionVersion,
        @NotNull List<Artifact> artifacts
    ) {}

    record Artifact(@NotNull String os, @NotNull String arch, @NotNull URI url, @NotNull String sha256) {
        Artifact {
            if (!Set.of(WINDOWS, MAC, "linux").contains(os) || !Set.of(X64, ARM64).contains(arch)) {
                throw new IllegalArgumentException("Invalid target: " + os + "-" + arch);
            }
            if (!"https".equals(url.getScheme()) || !url.getPath().matches(".+\\.(zip|tar\\.gz)")
                || !sha256.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Invalid JDK URL or SHA-256: " + url);
            }
        }
    }

    record Jdk(int major, @NotNull Distribution distribution, @NotNull Artifact artifact) {
        @NotNull
        String target() {
            return artifact.os() + "-" + artifact.arch();
        }

        @NotNull
        String archiveName() {
            return "jre-" + major + "-" + target() + "-" + JreFlavor.DESKTOP.name().toLowerCase(Locale.ROOT) + ".zip";
        }

        boolean windows() {
            return WINDOWS.equals(artifact.os());
        }

        boolean mac() {
            return MAC.equals(artifact.os());
        }
    }

    record Plan(@NotNull Jdk host, @NotNull List<Jdk> targets) {}

    @NotNull
    static Catalog load() throws IOException {
        var stream = Catalog.class.getResourceAsStream("/jdk-releases.json");
        if (stream == null) {
            throw new IOException("Missing jdk-releases.json");
        }
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, Catalog.class);
        }
    }

    @NotNull
    Plan plan(@Nullable Integer version, @Nullable String os, @Nullable String arch) {
        int major = version == null ? current : version;
        var available = index(major);
        var host = available.get(hostTarget());
        if (host == null) {
            throw new IllegalArgumentException("No Java " + major + " jlink for host " + hostTarget());
        }
        var targets = new LinkedHashSet<Jdk>();
        for (String system : filter(os, available.values().stream().map(j -> j.artifact().os()).distinct().toList())) {
            var architectures = available.values().stream().map(Jdk::artifact)
                .filter(a -> a.os().equals(system)).map(Artifact::arch).toList();
            if (architectures.isEmpty()) {
                throw new IllegalArgumentException("Unsupported Java " + major + " target OS: " + system);
            }
            for (String cpu : filter(arch, architectures)) {
                var target = available.get(system + "-" + cpu);
                if (target == null) {
                    throw new IllegalArgumentException("Unsupported Java " + major + " target: " + system + "-" + cpu);
                }
                targets.add(target);
            }
        }
        return new Plan(host, List.copyOf(targets));
    }

    @NotNull
    private Map<String, Jdk> index(int major) {
        var release = releases.get(major);
        if (release == null) {
            throw new IllegalArgumentException("No Java " + major + " release in the catalog");
        }
        var result = new LinkedHashMap<String, Jdk>();
        for (var distribution : release.distributions()) {
            if (!distribution.javaVersion().split("\\.")[0].equals(Integer.toString(major))
                || !Set.of("hotspot", "openj9").contains(distribution.vm())) {
                throw new IllegalArgumentException("Invalid Java " + major + " distribution: " + distribution.vendor());
            }
            for (var artifact : distribution.artifacts()) {
                var jdk = new Jdk(major, distribution, artifact);
                if (result.put(jdk.target(), jdk) != null) {
                    throw new IllegalArgumentException("Duplicate Java " + major + " target: " + jdk.target());
                }
            }
        }
        return result;
    }

    @NotNull
    private static List<String> filter(@Nullable String value, @NotNull List<String> defaults) {
        return value == null ? defaults : Arrays.stream(value.split(",", -1)).map(String::strip).toList();
    }

    @NotNull
    private static String hostTarget() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.startsWith(WINDOWS)) {
            os = WINDOWS;
        } else if (os.startsWith("mac")) {
            os = MAC;
        }
        String cpu = switch (System.getProperty("os.arch").toLowerCase(Locale.ROOT)) {
            case "amd64", X64 -> X64;
            case "arm64", ARM64 -> ARM64;
            default -> System.getProperty("os.arch");
        };
        return os + "-" + cpu;
    }
}
