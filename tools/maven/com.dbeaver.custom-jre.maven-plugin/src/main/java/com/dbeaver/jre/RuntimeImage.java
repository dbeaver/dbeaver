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

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.UnixStat;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.jkiss.code.NotNull;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class RuntimeImage {
    private static final String DISABLED_ALGS_PROP = "jdk.tls.disabledAlgorithms";
    private static final String MAC_HOME = "Contents/Home";
    private static final List<String> DESKTOP_MODULES = List.of(
        "java.compiler", "java.desktop", "java.logging", "java.management", "java.management.rmi",
        "java.naming", "java.net.http", "java.prefs", "java.rmi", "java.scripting", "java.security.jgss",
        "java.security.sasl", "java.sql", "java.sql.rowset", "java.xml", "jdk.accessibility", "jdk.charsets",
        "jdk.crypto.cryptoki", "jdk.crypto.ec", "jdk.dynalink", "jdk.httpserver", "jdk.jcmd", "jdk.jfr",
        "jdk.localedata", "jdk.management", "jdk.naming.dns", "jdk.naming.rmi", "jdk.net",
        "jdk.security.auth", "jdk.security.jgss", "jdk.unsupported", "jdk.xml.dom"
    );

    private RuntimeImage() {
    }

    static void link(@NotNull Path jlink, @NotNull Catalog.Jdk jdk, @NotNull Path home, @NotNull Path image)
        throws IOException, InterruptedException {
        var modules = new ArrayList<>(DESKTOP_MODULES);
        if ("openj9".equals(jdk.distribution().vm())) {
            modules.add("openj9.sharedclasses");
            modules.add("openjceplus");
        }
        if (jdk.windows()) {
            modules.add("jdk.crypto.mscapi");
        }
        var process = new ProcessBuilder(
            jlink.toString(), "--no-header-files", "--no-man-pages", "--strip-debug",
            // Leave compression to the product installer. Keep formatting data for all locales.
            "--compress=zip-0",
            "--exclude-resources=glob:/jdk.localedata/**/TimeZoneNames_*.class,glob:/jdk.localedata/**/CurrencyNames_*.class",
            "--module-path", home.resolve("jmods").toString(),
            "--add-modules", String.join(",", modules), "--output", image.toString()
        ).inheritIO().start();
        try {
            int code = process.waitFor();
            if (code != 0) {
                throw new IOException("jlink failed for " + jdk.target() + " (exit " + code + ")");
            }
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly().waitFor();
            }
        }
    }

    static void clearDirectory(@NotNull Path path) throws IOException {
        if (Files.exists(path)) {
            try (var paths = Files.walk(path)) {
                for (Path file : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
        Files.createDirectories(path);
    }

    static void extract(@NotNull Path archive, @NotNull Path root) throws IOException {
        try (var input = new BufferedInputStream(Files.newInputStream(archive))) {
            if (archive.toString().endsWith(".zip")) {
                try (var zip = new ZipInputStream(input)) {
                    for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                        if (!entry.isDirectory()) {
                            unpack(zip, destination(root, entry.getName()));
                        }
                    }
                }
            } else {
                try (var tar = new TarArchiveInputStream(new GZIPInputStream(input))) {
                    readTar(tar, root);
                }
            }
        }
    }

    @NotNull
    private static Path destination(@NotNull Path root, @NotNull String name) throws IOException {
        int slash = name.indexOf('/');
        Path result = root.resolve(name.substring(slash + 1)).normalize();
        if (slash < 0 || !result.startsWith(root) || result.equals(root)) {
            throw new IOException("Invalid JDK entry: " + name);
        }
        return result;
    }

    private static void unpack(@NotNull InputStream input, @NotNull Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Files.copy(input, file);
    }

    private static void readTar(@NotNull TarArchiveInputStream tar, @NotNull Path root) throws IOException {
        var links = new LinkedHashMap<Path, Path>();
        for (TarArchiveEntry entry; (entry = tar.getNextEntry()) != null;) {
            if (entry.isDirectory()) {
                continue;
            }
            Path file = destination(root, entry.getName());
            if (entry.isSymbolicLink()) {
                Path source = file.resolveSibling(entry.getLinkName()).normalize();
                if (!source.startsWith(root)) {
                    throw new IOException("Invalid JDK link: " + file);
                }
                links.put(file, source);
            } else if (entry.isLink()) {
                links.put(file, destination(root, entry.getLinkName()));
            } else if (entry.isFile()) {
                unpack(tar, file);
                if ((entry.getMode() & 0111) != 0 && !file.toFile().setExecutable(true, false) && !Files.isExecutable(file)) {
                    throw new IOException("Cannot set executable permission on " + file);
                }
            }
        }
        // Materialize links last so extraction never writes through an archive link.
        for (var link : links.entrySet()) {
            Files.createDirectories(link.getKey().getParent());
            Files.copy(link.getValue(), link.getKey());
        }
    }

    static void stage(@NotNull Catalog.Jdk jdk, @NotNull Path unpacked, @NotNull Path image, @NotNull Path stage)
        throws IOException {
        clearDirectory(stage);
        Path home = jdk.mac() ? stage.resolve(MAC_HOME) : stage;
        if (jdk.mac()) {
            try (var paths = Files.walk(unpacked)) {
                for (Path file : paths.filter(Files::isRegularFile).filter(p -> !p.startsWith(unpacked.resolve(MAC_HOME))).toList()) {
                    copy(file, stage.resolve(unpacked.relativize(file)));
                }
            }
        }
        try (var paths = Files.walk(image)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                Path relative = image.relativize(file);
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                Path target = home.resolve(relative);
                if (name.equals("java.security")) {
                    copyJavaSecurityFile(file, target);
                } else {
                    // Restore Authenticode signatures only for binaries selected by jlink.
                    boolean restore = jdk.windows() && (name.endsWith(".exe") || name.endsWith(".dll"));
                    copy(restore ? unpacked.resolve(relative) : file, target);
                }
            }
        }
    }

    // https://github.com/dbeaver/dbeaver/issues/12668 is the first known issue that mentions enabling TLS 1 and 1.1.
    // We also at some point seemed to started removing `ChaCha20-Poly1305 KeyUpdate 2^37` from `jdk.tls.keyLimits`,
    // a ticket for which I cannot find and what generally makes 0 sense to me. Let's avoid doing it here and see who comes out screaming.
    private static void copyJavaSecurityFile(Path source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (
            var reader = Files.newBufferedReader(source);
            var writer = Files.newBufferedWriter(target)
        ) {
            String line;
            // Copy everything preceding the desired range.
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(DISABLED_ALGS_PROP)) {
                    break;
                }
                writer.write(line);
                writer.newLine();
            }
            if (line == null) {
                return;
            }
            // Catch the range and process it
            var range = new StringBuilder();
            range.append(line).append('\n');
            while ((line = reader.readLine()) != null) {
                range.append(line).append('\n');
                if (line.isBlank()) {
                    break;
                }
            }
            var props = new Properties();
            props.load(new StringReader(range.toString()));
            var propValue = Arrays.stream(props.getProperty(DISABLED_ALGS_PROP)
                .split(","))
                .map(String::strip)
                .filter(it -> !it.equals("TLSv1") && !it.equals("TLSv1.1"))
                .collect(Collectors.joining(", "));
            writer.write(DISABLED_ALGS_PROP + "=" + propValue);
            writer.newLine();
            writer.newLine();
            // Write the rest of the file
            reader.transferTo(writer);
        }
    }

    private static void copy(@NotNull Path source, @NotNull Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Files.copy(source, target);
    }

    static void zip(@NotNull Path stage, @NotNull Path archive) throws IOException {
        Path partial = Files.createTempFile(archive.getParent(), "runtime-", ".part");
        try {
            try (var zip = new ZipArchiveOutputStream(partial); var paths = Files.walk(stage)) {
                for (Path file : paths.filter(Files::isRegularFile).sorted().toList()) {
                    String path = stage.relativize(file).toString().replace(File.separatorChar, '/');
                    var entry = new ZipArchiveEntry("jre/" + path);
                    boolean executable = path.matches("(Contents/Home/)?(bin/[^/]+|lib/jspawnhelper)");
                    entry.setUnixMode(UnixStat.FILE_FLAG | (executable ? 0755 : 0644));
                    zip.putArchiveEntry(entry);
                    Files.copy(file, zip);
                    zip.closeArchiveEntry();
                }
            }
            Files.move(partial, archive, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(partial);
        }
    }
}
