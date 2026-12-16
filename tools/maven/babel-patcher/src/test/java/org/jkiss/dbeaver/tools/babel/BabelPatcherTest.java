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

import org.apache.maven.plugin.logging.SystemStreamLog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarFile;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BabelPatcherTest {

    @TempDir
    Path directory;

    private final BabelPatcher patcher = new BabelPatcher(new SystemStreamLog(), 1);

    @Test
    void patchesJarsAcrossProductsUsingConfiguredWorkerCount() throws IOException {
        writeTranslation("org.eclipse.core.runtime", "messages_fr.properties", "label=Exécuter\n");
        List<Path> plugins = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            plugins.add(createBundle(
                "products/product" + index + "/plugins/runtime.jar", "org.eclipse.core.runtime", Map.of()
            ));
        }
        Set<Thread> workers = ConcurrentHashMap.newKeySet();
        CyclicBarrier barrier = new CyclicBarrier(3);
        BabelPatcher parallelPatcher = new BabelPatcher(new SystemStreamLog() {
            @Override
            public void info(@NotNull CharSequence content) {
                workers.add(Thread.currentThread());
                try {
                    barrier.await(1, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError("Expected three concurrent patch workers", e);
                }
            }
        }, 3);

        assertEquals(6, parallelPatcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        assertEquals(3, workers.size());
        for (Path plugin : plugins) {
            assertArrayEquals(bytes("label=Exécuter\n"), readEntry(plugin, "messages_fr.properties"));
        }
    }

    @Test
    void waitsForOtherPatchesBeforeReportingFailure() throws IOException {
        writeTranslation("org.eclipse.core.runtime", "messages_fr.properties", "label=Exécuter\n");
        Path plugins = Files.createDirectories(directory.resolve("products/plugins"));
        Files.writeString(plugins.resolve("a-broken.jar"), "not a ZIP file");
        List<Path> valid = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            valid.add(createBundle(
                "products/plugins/z-runtime-" + index + ".jar", "org.eclipse.core.runtime", Map.of()
            ));
        }
        BabelPatcher parallelPatcher = new BabelPatcher(new SystemStreamLog(), 3);

        assertThrows(IOException.class, () -> parallelPatcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        for (Path plugin : valid) {
            assertArrayEquals(bytes("label=Exécuter\n"), readEntry(plugin, "messages_fr.properties"));
        }
        try (var files = Files.list(plugins)) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void waitsForRunningPatchesAndPreservesInterruptStatus() throws Exception {
        writeTranslation("org.eclipse.core.runtime", "messages_fr.properties", "label=Exécuter\n");
        Path plugin = createBundle("products/plugins/runtime.jar", "org.eclipse.core.runtime", Map.of());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Thread> caller = new AtomicReference<>();
        AtomicBoolean interrupted = new AtomicBoolean();
        BabelPatcher parallelPatcher = new BabelPatcher(new SystemStreamLog() {
            @Override
            public void info(@NotNull CharSequence content) {
                started.countDown();
                try {
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
            }
        }, 2);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final Future<Integer> result = executor.submit(() -> {
                caller.set(Thread.currentThread());
                try {
                    return parallelPatcher.patch(directory.resolve("products"), directory.resolve("l10n"));
                } finally {
                    interrupted.set(Thread.currentThread().isInterrupted());
                }
            });
            assertTrue(started.await(1, TimeUnit.SECONDS));
            Thread patchCaller = caller.get();
            patchCaller.interrupt();
            // Keep the patch pending until Future.get() consumes the interrupt and the caller retries.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (patchCaller.isInterrupted() || patchCaller.getState() != Thread.State.WAITING) {
                assertTrue(System.nanoTime() < deadline, "Caller did not resume waiting after interruption");
                Thread.sleep(1);
            }
            assertFalse(result.isDone());
            release.countDown();

            ExecutionException failure = assertThrows(ExecutionException.class, () -> result.get(1, TimeUnit.SECONDS));
            IOException cause = assertInstanceOf(IOException.class, failure.getCause());
            assertInstanceOf(InterruptedException.class, cause.getCause());
            assertTrue(interrupted.get());
            assertArrayEquals(bytes("label=Exécuter\n"), readEntry(plugin, "messages_fr.properties"));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void logsOneInfoLineForEachPatchedPlugin() throws IOException {
        writeTranslation("org.eclipse.core.runtime", "messages_fr.properties", "label=Exécuter\n");
        writeTranslation("org.eclipse.ui", "messages_fr.properties", "label=Ouvrir\n");
        createBundle("products/plugins/core.jar", "org.eclipse.core.runtime", Map.of());
        createBundle("products/plugins/ui.jar", "org.eclipse.ui", Map.of());
        createBundle("products/plugins/unmatched.jar", "org.example.other", Map.of());
        List<String> messages = new ArrayList<>();
        BabelPatcher loggingPatcher = new BabelPatcher(new SystemStreamLog() {
            @Override
            public void info(@NotNull CharSequence content) {
                messages.add(content.toString());
            }
        }, 1);

        assertEquals(2, loggingPatcher.patch(directory.resolve("products"), directory.resolve("l10n")));
        assertEquals(List.of(
            "Patching Eclipse plugin org.eclipse.core.runtime translations",
            "Patching Eclipse plugin org.eclipse.ui translations"
        ), messages);
    }

    @Test
    void mergesLanguagesAndPreservesPropertiesValues() throws IOException {
        String text = "# Copyright\nlabel=Ouvrir — 中文 😀\nliteral=already \\\\u0041\nescaped=line\\nnext\nspace=value \n";
        writeTranslation("org.eclipse.compare.core", "org/eclipse/compare/messages_fr.properties", text);
        writeTranslation("org.eclipse.compare.core", "org/eclipse/compare/messages_tw.properties", "label=開啟\n");
        writeTranslation("org.eclipse.compare.core", "org/eclipse/compare/messages_hi.properties", "label=खोलें\n");
        Path plugin = createBundle(
            "products/product/win32/win32/x86_64/plugins/renamed_1.0.0.qualifier.jar",
            "org.eclipse.compare.core",
            Map.of(
                "org/eclipse/compare/messages_fr.properties", bytes("label=old\n"),
                "org/eclipse/compare/messages_de.properties", bytes("label=Behalten\n"),
                "content.bin", new byte[]{0, 1, 2, 3}
            )
        );
        final byte[] manifest = readEntry(plugin, JarFile.MANIFEST_NAME);

        assertEquals(1, patcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        byte[] translated = readEntry(plugin, "org/eclipse/compare/messages_fr.properties");
        Properties original = new Properties();
        original.load(new StringReader(text));
        Properties packaged = new Properties();
        packaged.load(new InputStreamReader(new ByteArrayInputStream(translated), StandardCharsets.UTF_8));
        assertEquals(original, packaged);
        assertArrayEquals(bytes(text), translated);
        assertTrue(new String(translated, StandardCharsets.UTF_8).startsWith("# Copyright\n"));
        assertArrayEquals(bytes("label=Behalten\n"), readEntry(plugin, "org/eclipse/compare/messages_de.properties"));
        assertArrayEquals(new byte[]{0, 1, 2, 3}, readEntry(plugin, "content.bin"));
        assertArrayEquals(manifest, readEntry(plugin, JarFile.MANIFEST_NAME));
        assertNotNull(readEntry(plugin, "org/eclipse/compare/messages_tw.properties"));
        assertNotNull(readEntry(plugin, "org/eclipse/compare/messages_hi.properties"));
        try (ZipFile archive = new ZipFile(plugin.toFile())) {
            assertEquals(ZipEntry.STORED, archive.getEntry("content.bin").getMethod());
            assertEquals("original archive comment", archive.getComment());
            assertEquals(1, archive.stream().filter(entry -> entry.getName().endsWith("messages_fr.properties")).count());
        }
    }

    @Test
    void patchesEveryProductLayoutAndIncludesCoreBundlesAndFragments() throws IOException {
        writeTranslation("org.eclipse.core.runtime", "messages_fr.properties", "label=Exécuter\n");
        writeTranslation("org.eclipse.ui.win32", "messages_tw.properties", "label=視窗\n");
        List<Path> plugins = List.of(
            createBundle(
                "products/ce/linux/gtk/x86_64/plugins/org.eclipse.core.runtime_1.0.0.jar",
                "org.eclipse.core.runtime", Map.of()
            ),
            createBundle(
                "products/ee/win32/win32/aarch64/plugins/org.eclipse.ui.win32_1.0.0.jar",
                "org.eclipse.ui.win32", Map.of()
            ),
            createBundle(
                "products/ee/macosx/cocoa/aarch64/Example.app/Contents/Eclipse/plugins/org.eclipse.core.runtime_1.0.0.jar",
                "org.eclipse.core.runtime", Map.of()
            )
        );

        assertEquals(3, patcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        assertNotNull(readEntry(plugins.get(0), "messages_fr.properties"));
        assertNotNull(readEntry(plugins.get(1), "messages_tw.properties"));
        assertNotNull(readEntry(plugins.get(2), "messages_fr.properties"));
    }

    @Test
    void leavesUnmatchedBundlesAndNonPropertiesResourcesUntouched() throws IOException {
        writeTranslation("org.eclipse.compare.core", "messages_fr.properties", "label=Ouvrir\n");
        writeTranslation("org.eclipse.compare.core", "about.html", "not a translation");
        writeTranslation("org.eclipse.compare.core", JarFile.MANIFEST_NAME, "not a manifest");
        Path unmatched = createBundle(
            "products/plugins/org.eclipse.compare.core_1.0.0.jar", "org.example.other",
            Map.of("META-INF/ORIGINAL.SF", bytes("original signature"))
        );
        Path noManifest = createBundle("products/plugins/without-manifest.jar", null, Map.of("file", bytes("original")));
        final Path matched = createBundle("products/plugins/matched.jar", "org.eclipse.compare.core", Map.of());
        byte[] unmatchedBytes = Files.readAllBytes(unmatched);
        byte[] noManifestBytes = Files.readAllBytes(noManifest);

        assertEquals(1, patcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        assertArrayEquals(unmatchedBytes, Files.readAllBytes(unmatched));
        assertArrayEquals(noManifestBytes, Files.readAllBytes(noManifest));
        try (ZipFile archive = new ZipFile(matched.toFile())) {
            assertNull(archive.getEntry("about.html"));
        }
        assertTrue(new String(readEntry(matched, JarFile.MANIFEST_NAME), StandardCharsets.US_ASCII)
            .contains("Bundle-SymbolicName: org.eclipse.compare.core"));
    }

    @Test
    void removesInvalidatedJarSignaturesButPreservesOtherMetadata() throws IOException {
        writeTranslation("org.eclipse.compare.core", "messages_fr.properties", "label=Ouvrir\n");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (String name : List.of("ECLIPSE.SF", "ECLIPSE.RSA", "ECLIPSE.DSA", "ECLIPSE.EC", "SIG-CUSTOM", "lower.sf")) {
            entries.put("META-INF/" + name, bytes("old signature"));
        }
        entries.put("META-INF/nested/keep.SF", bytes("not a JAR signature"));
        entries.put("META-INF/services/example.Service", bytes("example.Implementation"));
        Path plugin = createBundle("products/plugins/example.jar", "org.eclipse.compare.core", entries);
        byte[] manifest = readEntry(plugin, JarFile.MANIFEST_NAME);

        patcher.patch(directory.resolve("products"), directory.resolve("l10n"));

        try (ZipFile archive = new ZipFile(plugin.toFile())) {
            for (String name : entries.keySet()) {
                if (!name.contains("/nested/") && !name.contains("/services/")) {
                    assertNull(archive.getEntry(name));
                } else {
                    assertNotNull(archive.getEntry(name));
                }
            }
        }
        assertArrayEquals(manifest, readEntry(plugin, JarFile.MANIFEST_NAME));
    }

    @Test
    void producesIdenticalJarOnRepeatedPatching() throws IOException {
        writeTranslation("org.eclipse.compare.core", "messages_tw.properties", "label=開啟\n");
        Path plugin = createBundle(
            "products/plugins/example.jar", "org.eclipse.compare.core", Map.of("original.txt", bytes("original"))
        );
        patcher.patch(directory.resolve("products"), directory.resolve("l10n"));
        byte[] first = Files.readAllBytes(plugin);

        patcher.patch(directory.resolve("products"), directory.resolve("l10n"));

        assertArrayEquals(first, Files.readAllBytes(plugin));
        try (var files = Files.list(plugin.getParent())) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void preservesJarPermissionsAndDoesNotModifyHardLinkedCache() throws IOException {
        writeTranslation("org.eclipse.compare.core", "messages_fr.properties", "label=Ouvrir\n");
        Path plugin = createBundle("products/plugins/example.jar", "org.eclipse.compare.core", Map.of());
        Path cached = directory.resolve("cached.jar");
        Files.createLink(cached, plugin);
        byte[] cachedBytes = Files.readAllBytes(cached);
        PosixFileAttributeView permissions = Files.getFileAttributeView(plugin, PosixFileAttributeView.class);
        if (permissions != null) {
            Files.setPosixFilePermissions(plugin, PosixFilePermissions.fromString("rw-r--r--"));
        }

        patcher.patch(directory.resolve("products"), directory.resolve("l10n"));

        assertArrayEquals(cachedBytes, Files.readAllBytes(cached));
        assertFalse(Arrays.equals(cachedBytes, Files.readAllBytes(plugin)));
        if (permissions != null) {
            assertEquals(PosixFilePermissions.fromString("rw-r--r--"), Files.getPosixFilePermissions(plugin));
        }
    }

    @Test
    void rejectsMissingOrEmptyTranslations() throws IOException {
        Path plugin = createBundle("products/plugins/example.jar", "org.eclipse.compare.core", Map.of());
        final byte[] original = Files.readAllBytes(plugin);
        assertThrows(IOException.class, () -> patcher.patch(directory.resolve("products"), directory.resolve("missing")));
        Files.createDirectories(directory.resolve("l10n"));
        assertThrows(IOException.class, () -> patcher.patch(directory.resolve("products"), directory.resolve("l10n")));
        assertArrayEquals(original, Files.readAllBytes(plugin));
    }

    @Test
    void rejectsMissingOrUnmaterializedProducts() throws IOException {
        writeTranslation("org.eclipse.compare.core", "messages_fr.properties", "label=Ouvrir\n");
        assertThrows(IOException.class, () -> patcher.patch(directory.resolve("missing"), directory.resolve("l10n")));
        Files.createDirectories(directory.resolve("products"));
        assertThrows(IOException.class, () -> patcher.patch(directory.resolve("products"), directory.resolve("l10n")));
    }

    @Test
    void rejectsMalformedUtf8WithoutModifyingProducts() throws IOException {
        Path translation = writeTranslation("org.eclipse.compare.core", "messages_fr.properties", "");
        Files.write(translation, new byte[]{(byte) 0xc3, (byte) 0x28});
        Path plugin = createBundle("products/plugins/example.jar", "org.eclipse.compare.core", Map.of());
        byte[] original = Files.readAllBytes(plugin);

        assertThrows(IOException.class, () -> patcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        assertArrayEquals(original, Files.readAllBytes(plugin));
    }

    @Test
    void rejectsCorruptJarWithoutReplacingIt() throws IOException {
        writeTranslation("org.eclipse.compare.core", "messages_fr.properties", "label=Ouvrir\n");
        Path plugins = Files.createDirectories(directory.resolve("products/plugins"));
        Path plugin = plugins.resolve("broken.jar");
        byte[] original = bytes("not a ZIP file");
        Files.write(plugin, original);

        assertThrows(IOException.class, () -> patcher.patch(directory.resolve("products"), directory.resolve("l10n")));

        assertArrayEquals(original, Files.readAllBytes(plugin));
        try (var files = Files.list(plugins)) {
            assertEquals(List.of(plugin), files.toList());
        }
    }

    @NotNull
    private Path writeTranslation(@NotNull String bundle, @NotNull String resource, @NotNull String text) throws IOException {
        Path path = directory.resolve("l10n").resolve(bundle).resolve(resource);
        Files.createDirectories(path.getParent());
        return Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    @NotNull
    private Path createBundle(
        @NotNull String relativePath,
        @Nullable String bundleId,
        @NotNull Map<String, byte[]> resources
    ) throws IOException {
        Path path = directory.resolve(relativePath);
        Files.createDirectories(path.getParent());
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(path))) {
            output.setComment("original archive comment");
            if (bundleId != null) {
                output.putNextEntry(new ZipEntry(JarFile.MANIFEST_NAME));
                output.write(bytes("Manifest-Version: 1.0\r\nBundle-SymbolicName: " + bundleId
                    + ";singleton:=true\r\nBundle-Version: 1.0.0\r\n\r\n"));
                output.closeEntry();
            }
            for (Map.Entry<String, byte[]> resource : resources.entrySet()) {
                ZipEntry entry = new ZipEntry(resource.getKey());
                if (resource.getKey().endsWith(".bin")) {
                    CRC32 checksum = new CRC32();
                    checksum.update(resource.getValue());
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(resource.getValue().length);
                    entry.setCrc(checksum.getValue());
                }
                output.putNextEntry(entry);
                output.write(resource.getValue());
                output.closeEntry();
            }
        }
        return path;
    }

    @NotNull
    private byte[] readEntry(@NotNull Path plugin, @NotNull String name) throws IOException {
        try (ZipFile archive = new ZipFile(plugin.toFile())) {
            ZipEntry entry = archive.getEntry(name);
            assertNotNull(entry, name);
            try (var input = archive.getInputStream(entry)) {
                return input.readAllBytes();
            }
        }
    }

    @NotNull
    private byte[] bytes(@NotNull String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
