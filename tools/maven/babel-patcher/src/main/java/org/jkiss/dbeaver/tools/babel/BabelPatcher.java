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
package org.jkiss.dbeaver.tools.babel;

import org.apache.maven.plugin.logging.Log;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class BabelPatcher {

    private final Log log;
    private final int parallelism;

    BabelPatcher(@NotNull Log log, int parallelism) {
        this.log = log;
        this.parallelism = Math.max(1, parallelism);
    }

    int patch(@NotNull Path productsDirectory, @NotNull Path translationsDirectory) throws IOException {
        Map<String, Map<String, byte[]>> translations = collectTranslations(translationsDirectory);
        List<Path> pluginDirectories = collectPluginDirectories(productsDirectory);
        List<Path> bundles = new ArrayList<>();
        for (Path plugins : pluginDirectories) {
            try (Stream<Path> files = Files.list(plugins)) {
                bundles.addAll(files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> path.getFileName().toString().endsWith(".jar")).sorted().toList());
            }
        }
        try (PatchingExecutor executor = PatchingExecutor.acquire(parallelism)) {
            List<Future<Integer>> patches = new ArrayList<>();
            for (Path bundle : bundles) {
                patches.add(executor.submit(() -> patchPlugin(bundle, translations)));
            }
            return awaitPatches(patches);
        }
    }

    private int patchPlugin(@NotNull Path plugin, @NotNull Map<String, Map<String, byte[]>> translations) throws IOException {
        try {
            String bundleId = readBundleId(plugin);
            Map<String, byte[]> resources = translations.get(bundleId);
            if (resources == null) {
                return 0;
            }
            log.info("Patching Eclipse plugin " + bundleId + " translations");
            patchBundle(plugin, resources);
            return 1;
        } catch (IOException e) {
            throw new IOException("Cannot patch Eclipse plugin " + plugin, e);
        }
    }

    private int awaitPatches(@NotNull List<Future<Integer>> patches) throws IOException {
        int patched = 0;
        IOException failure = null;
        boolean interrupted = false;
        // Drain every task, including on failure/interruption: packaging must not race outstanding JAR writes.
        for (Future<Integer> patch : patches) {
            boolean complete = false;
            while (!complete) {
                try {
                    patched += patch.get();
                    complete = true;
                } catch (InterruptedException e) {
                    interrupted = true;
                    if (failure == null) {
                        failure = new IOException("Interrupted while patching Eclipse translations", e);
                    }
                } catch (ExecutionException e) {
                    IOException cause = e.getCause() instanceof IOException io
                        ? io : new IOException("Cannot patch Eclipse translations", e.getCause());
                    if (failure == null) {
                        failure = cause;
                    } else {
                        failure.addSuppressed(cause);
                    }
                    complete = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (failure != null) {
            throw failure;
        }
        return patched;
    }

    @NotNull
    private Map<String, Map<String, byte[]>> collectTranslations(@NotNull Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            throw new IOException("Translations directory does not exist: " + directory);
        }
        Map<String, Map<String, byte[]>> translations = new LinkedHashMap<>();
        try (Stream<Path> folders = Files.list(directory)) {
            for (Path bundle : folders.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                .filter(path -> path.getFileName().toString().startsWith("org.eclipse.")).sorted().toList()) {
                Map<String, byte[]> resources = new LinkedHashMap<>();
                try (Stream<Path> files = Files.walk(bundle)) {
                    for (Path file : files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        .filter(path -> path.getFileName().toString().endsWith(".properties")).sorted().toList()) {
                        String entryName = bundle.relativize(file).toString().replace(File.separatorChar, '/');
                        resources.put(entryName, Files.readString(file, StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_8));
                    }
                }
                if (!resources.isEmpty()) {
                    translations.put(bundle.getFileName().toString(), resources);
                }
            }
        }
        if (translations.isEmpty()) {
            throw new IOException("No Eclipse translation properties found in " + directory);
        }
        return translations;
    }

    @NotNull
    private List<Path> collectPluginDirectories(@NotNull Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            throw new IOException("Products directory does not exist: " + directory);
        }
        List<Path> directories = new ArrayList<>();
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            @NotNull
            public FileVisitResult preVisitDirectory(@NotNull Path folder, @NotNull BasicFileAttributes attributes) {
                if (folder.getFileName().toString().equals("plugins")) {
                    directories.add(folder);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }
        });
        if (directories.isEmpty()) {
            throw new IOException("No product plugins directories found in " + directory);
        }
        directories.sort(Path::compareTo);
        return directories;
    }

    @Nullable
    private String readBundleId(@NotNull Path plugin) throws IOException {
        try (ZipFile archive = new ZipFile(plugin.toFile())) {
            ZipEntry entry = archive.getEntry(JarFile.MANIFEST_NAME);
            if (entry == null) {
                return null;
            }
            try (InputStream input = archive.getInputStream(entry)) {
                String bundleId = new Manifest(input).getMainAttributes().getValue("Bundle-SymbolicName");
                return bundleId == null ? null : bundleId.split(";", 2)[0].trim();
            }
        }
    }

    private void patchBundle(@NotNull Path plugin, @NotNull Map<String, byte[]> resources) throws IOException {
        Path temporary = Files.createTempFile(plugin.getParent(), plugin.getFileName().toString(), ".tmp");
        try {
            try (ZipFile archive = new ZipFile(plugin.toFile());
                 ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(temporary))) {
                output.setComment(archive.getComment());
                Enumeration<? extends ZipEntry> entries = archive.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (resources.containsKey(entry.getName()) || isSignature(entry.getName())) {
                        continue;
                    }
                    ZipEntry copy = new ZipEntry(entry);
                    if (copy.getMethod() == ZipEntry.DEFLATED) {
                        copy.setCompressedSize(-1);
                    }
                    output.putNextEntry(copy);
                    if (!entry.isDirectory()) {
                        try (InputStream input = archive.getInputStream(entry)) {
                            input.transferTo(output);
                        }
                    }
                    output.closeEntry();
                }
                for (Map.Entry<String, byte[]> resource : resources.entrySet()) {
                    ZipEntry entry = new ZipEntry(resource.getKey());
                    entry.setTime(0);
                    output.putNextEntry(entry);
                    output.write(resource.getValue());
                    output.closeEntry();
                }
            }
            PosixFileAttributeView permissions = Files.getFileAttributeView(plugin, PosixFileAttributeView.class);
            if (permissions != null) {
                Files.setPosixFilePermissions(temporary, permissions.readAttributes().permissions());
            }
            try {
                Files.move(temporary, plugin, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, plugin, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException e) {
                log.warn("Cannot remove temporary bundle " + temporary, e);
            }
        }
    }

    private boolean isSignature(@NotNull String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (!upper.startsWith("META-INF/") || upper.indexOf('/', "META-INF/".length()) >= 0) {
            return false;
        }
        return upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC")
            || upper.startsWith("META-INF/SIG-");
    }
}
