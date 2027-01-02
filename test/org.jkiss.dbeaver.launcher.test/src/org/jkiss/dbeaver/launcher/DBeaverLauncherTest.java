/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.launcher;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class DBeaverLauncherTest {
    @TempDir
    Path directory;

    @Test
    void keepsUserProfileBesideVersionedConfigurationAcrossWritableUpgrades() throws IOException {
        Path install = directory.resolve("DBeaver CE");
        Files.createDirectories(install.resolve("p2/org.eclipse.equinox.p2.engine/profileRegistry"));
        Path old = configuration(install, "26.3.2-202612180150");
        Assertions.assertEquals(directory.resolve("data/install-data/org.jkiss.dbeaver.product/26.3.2-202612180150"), old);
        Files.createDirectories(old.resolve(".settings"));
        Files.writeString(old.resolve(".settings/network.prefs"), "proxy=custom");
        Files.writeString(old.resolve("config.ini"), "old framework");
        Path profile = Path.of("p2/org.eclipse.equinox.p2.engine/profileRegistry/DefaultProfile.profile");
        Files.createDirectories(old.resolveSibling(profile));

        Path current = configuration(install, "26.3.3-202701180100");
        Assertions.assertEquals(old.resolveSibling("26.3.3-202701180100"), current);
        Assertions.assertTrue(Files.isDirectory(current.resolveSibling(profile)));
        Assertions.assertFalse(Files.exists(current.resolve("config.ini")));
        Assertions.assertFalse(Files.exists(current.resolve(".settings")));
    }

    @Test
    void isolatesParallelCopiesAndPreservesNonP2Layout() throws IOException {
        Path first = directory.resolve("first");
        Path second = directory.resolve("second");
        Files.createDirectories(first.resolve("configuration"));
        String version = "26.3.3-202701180100";
        Assertions.assertEquals(first.resolve("configuration"), configuration(first, version));
        for (Path install : new Path[] {first, second}) {
            Files.createDirectories(install.resolve("p2/org.eclipse.equinox.p2.engine/profileRegistry"));
        }
        Path primary = configuration(first, version);
        Path parallel = configuration(second, version);
        Assertions.assertNotEquals(primary.getParent(), parallel.getParent());
        Files.createDirectories(parallel);
        Files.delete(first.resolve(".eclipseproduct"));
        Assertions.assertEquals(parallel, configuration(second, version));
    }

    @Test
    void keepsProductDirectoryWhenAnArchiveIsReplacedAtAnotherLocation() throws IOException {
        Path install = directory.resolve("archive");
        Files.createDirectories(install.resolve("p2/org.eclipse.equinox.p2.engine/profileRegistry"));
        Path old = configuration(install, "26.3.2-202612180150");
        Path replacement = Files.move(install, directory.resolve("replacement"));
        Path current = configuration(replacement, "26.3.3-202701180100");
        Assertions.assertEquals(old.resolveSibling("26.3.3-202701180100"), current);
        Assertions.assertEquals(current, configuration(replacement, "26.3.3-202701180100"));
    }

    @Test
    void reusesExistingUserProfileWhenBaseConfigurationIsNotWritable() throws IOException {
        Path install = directory.resolve("shared");
        Files.createDirectories(install.resolve("p2/org.eclipse.equinox.p2.engine/profileRegistry"));
        // Make the configuration directory unavailable independently of OS permissions or elevated privileges.
        Files.createFile(install.resolve("configuration"));
        Path product = directory.resolve("data/install-data/org.jkiss.dbeaver.product");
        Files.createDirectories(product.resolve("p2/org.eclipse.equinox.p2.engine/profileRegistry"));
        String version = "26.3.3-202701180100";
        Path current = configuration(install, version);
        Assertions.assertEquals(product.resolve(version), current);
    }

    @Test
    void respectsExplicitBaseConfigurationSettings() throws IOException {
        Path install = directory.resolve("product");
        Files.createDirectories(install.resolve("p2/org.eclipse.equinox.p2.engine/profileRegistry"));
        Path base = Files.createDirectories(install.resolve("configuration"));
        String version = "26.3.3-202701180100";
        Assertions.assertEquals(base, configuration(install, version, Map.of("osgi.configuration.area.readOnly", "true"), null));
        Assertions.assertEquals(base, configuration(install, version, Map.of("osgi.configuration.cascaded", "false"), null));
        Properties baseConfiguration = new Properties();
        baseConfiguration.setProperty("osgi.configuration.cascaded", "false");
        Assertions.assertEquals(base, configuration(install, version, Map.of(), baseConfiguration));
        Assertions.assertFalse(Files.exists(directory.resolve("data")));
    }

    @NotNull
    private Path configuration(@NotNull Path install, @NotNull String version) throws IOException {
        return configuration(install, version, Map.of(), null);
    }

    @NotNull
    private Path configuration(
        @NotNull Path install,
        @NotNull String version,
        @NotNull Map<String, String> overrides,
        @Nullable Properties baseConfiguration
    ) throws IOException {
        Files.writeString(install.resolve(".eclipseproduct"), "id=org.jkiss.dbeaver.product\nsnapshot=" + version);
        String previous = System.setProperty("osgi.install.area", install.toUri().toString());
        // Tycho disables cascading for its own runtime. Only apply overrides from the installation under test.
        String cascaded = System.clearProperty("osgi.configuration.cascaded");
        String readOnly = System.clearProperty("osgi.configuration.area.readOnly");
        try {
            overrides.forEach(System::setProperty);
            return LauncherUtils.toFile(new DBeaverLauncher().buildProductURL(directory.resolve("data"), baseConfiguration)).toPath();
        } finally {
            restoreProperty("osgi.configuration.area.readOnly", readOnly);
            restoreProperty("osgi.configuration.cascaded", cascaded);
            restoreProperty("osgi.install.area", previous);
        }
    }

    @Test
    void configuresInstalledLauncherDuringProvisioning() throws IOException {
        Properties advice = new Properties();
        try (InputStream input = DBeaverLauncher.class.getResourceAsStream("/META-INF/p2.inf")) {
            Assertions.assertNotNull(input, "Launcher provisioning advice must be included in the bundle");
            advice.load(input);
        }

        Assertions.assertEquals(
            "removeProgramArg(programArg:-startup);addProgramArg(programArg:-startup,programArgValue:@artifact);",
            advice.getProperty("instructions.configure")
        );
        Assertions.assertEquals(
            "removeProgramArg(programArg:-startup);",
            advice.getProperty("instructions.unconfigure")
        );
    }

    @Test
    void rejectsDirectoryAsSplash() throws IOException {
        Path archive = directory.resolve("splash.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("splash.png/"));
            zip.closeEntry();
        }

        String previous = System.getProperty("osgi.configuration.area");
        System.setProperty("osgi.configuration.area", directory.toUri().toString());
        try {
            Assertions.assertNull(new DBeaverLauncher().extractFromJAR(archive.toString(), "splash.png"));
        } finally {
            restoreProperty("osgi.configuration.area", previous);
        }
    }

    @Test
    void extractsSplashAndReusesCache() throws IOException {
        Path archive = directory.resolve("splash.jar");
        byte[] content = {1, 2, 3};
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("splash.png"));
            zip.write(content);
            zip.closeEntry();
        }

        String previous = System.getProperty("osgi.configuration.area");
        System.setProperty("osgi.configuration.area", directory.toUri().toString());
        try {
            DBeaverLauncher launcher = new DBeaverLauncher();
            String extracted = launcher.extractFromJAR(archive.toString(), "splash.png");
            Assertions.assertNotNull(extracted);
            Assertions.assertArrayEquals(content, Files.readAllBytes(Path.of(extracted)));
            Files.delete(archive);
            Assertions.assertEquals(extracted, launcher.extractFromJAR(archive.toString(), "splash.png"));
        } finally {
            restoreProperty("osgi.configuration.area", previous);
        }
    }

    @Test
    void rejectsSplashOutsideCacheDirectory() throws IOException {
        Path archive = directory.resolve("splash.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("../../outside.png"));
            zip.write(1);
            zip.closeEntry();
        }

        String previous = System.getProperty("osgi.configuration.area");
        System.setProperty("osgi.configuration.area", directory.toUri().toString());
        try {
            Assertions.assertNull(new DBeaverLauncher().extractFromJAR(archive.toString(), "../../outside.png"));
            Assertions.assertFalse(Files.exists(directory.resolve("outside.png")));
        } finally {
            restoreProperty("osgi.configuration.area", previous);
        }
    }

    private static void restoreProperty(@NotNull String property, @Nullable String previous) {
        if (previous == null) {
            System.clearProperty(property);
        } else {
            System.setProperty(property, previous);
        }
    }
}
