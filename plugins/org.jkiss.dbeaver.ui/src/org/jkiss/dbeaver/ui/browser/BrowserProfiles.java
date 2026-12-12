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
package org.jkiss.dbeaver.ui.browser;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.preferences.UIPreferences;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class BrowserProfiles {
    public static final String SYSTEM_ID = "system";
    public static final String EMBEDDED_ID = "embedded";

    private static final Log log = Log.getLog(BrowserProfiles.class);
    private static final String CONFIG_FILE = "browser-profiles.json";
    private static final Settings SYSTEM_SETTINGS = new Settings(List.of(), SYSTEM_ID);

    @Nullable
    private static Settings settings;

    private BrowserProfiles() {
    }

    public record Settings(@NotNull List<BrowserProfile> profiles, @NotNull String defaultId) {
        public Settings {
            profiles = List.copyOf(profiles);
            Set<String> ids = new HashSet<>(Set.of(SYSTEM_ID, EMBEDDED_ID));
            for (BrowserProfile profile : profiles) {
                if (!ids.add(profile.id())) {
                    throw new IllegalArgumentException("Duplicate browser profile ID");
                }
            }
            if (!ids.contains(defaultId)) {
                defaultId = SYSTEM_ID;
            }
        }

        @Nullable
        public BrowserProfile customDefault() {
            for (BrowserProfile profile : profiles) {
                if (profile.id().equals(defaultId)) {
                    return profile;
                }
            }
            return null;
        }
    }

    @NotNull
    public static synchronized Settings getSettings() {
        // The AWT adapter can be called before the desktop platform is initialized.
        if (!DBWorkbench.isPlatformStarted() || !DBWorkbench.getPlatform().getApplication().isStandalone()) {
            return SYSTEM_SETTINGS;
        }
        if (settings == null) {
            var legacyStore = ModelPreferences.getPreferences();
            settings = loadSettings(getConfigFile(), legacyStore != null && legacyStore.getBoolean(UIPreferences.UI_USE_EMBEDDED_AUTH));
        }
        return settings;
    }

    public static synchronized void saveSettings(@NotNull Settings newSettings) throws IOException {
        writeSettings(getConfigFile(), newSettings);
        settings = newSettings;
    }

    @NotNull
    static Settings loadSettings(@NotNull Path file, boolean legacyEmbedded) {
        try (var reader = Files.newBufferedReader(file)) {
            Settings saved = JSONUtils.GSON.fromJson(reader, Settings.class);
            return saved == null ? SYSTEM_SETTINGS : saved;
        } catch (NoSuchFileException e) {
            // Write the migrated default once, so changing workspaces does not reapply the legacy preference.
            Settings migrated = legacyEmbedded ? new Settings(List.of(), EMBEDDED_ID) : SYSTEM_SETTINGS;
            try {
                writeSettings(file, migrated);
            } catch (IOException migrationError) {
                log.warn("Could not save migrated browser profiles", migrationError);
            }
            return migrated;
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read browser profiles", e);
            return SYSTEM_SETTINGS;
        }
    }

    static void writeSettings(@NotNull Path file, @NotNull Settings newSettings) throws IOException {
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path tempFile = Files.createTempFile(directory, CONFIG_FILE, ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(tempFile)) {
                JSONUtils.PRETTY_GSON.toJson(newSettings, writer);
            }
            try {
                Files.move(tempFile, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    @NotNull
    private static Path getConfigFile() {
        return DBWorkbench.getPlatform().getGlobalConfigurationFile(CONFIG_FILE);
    }
}
