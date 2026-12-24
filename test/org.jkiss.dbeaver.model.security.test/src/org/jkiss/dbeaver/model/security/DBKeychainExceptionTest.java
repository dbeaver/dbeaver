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
package org.jkiss.dbeaver.model.security;

import org.eclipse.equinox.internal.security.storage.CryptoData;
import org.eclipse.equinox.internal.security.storage.SecurePreferencesContainer;
import org.eclipse.equinox.internal.security.storage.SecurePreferencesRoot;
import org.jkiss.code.NotNull;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

class DBKeychainExceptionTest extends DBeaverUnitTest {
    private static final String VERIFICATION = "/org.eclipse.equinox.secure.storage/verification";

    @Test
    void resetBacksUpAndRemovesOnlyAffectedEntries(@NotNull @TempDir Path directory) throws Exception {
        Path file = directory.resolve("secure_storage");
        var container = createStorage(file);
        byte[] original = Files.readAllBytes(file);
        var failure = DBKeychainException.missingPassword("missing", container, () -> null, DBSecurityProviders.MACOS_KEYCHAIN);
        Assertions.assertArrayEquals(original, Files.readAllBytes(file));
        Assertions.assertNotNull(failure.getReset());
        failure.getReset().backupAndReset();
        try (var backups = Files.newDirectoryStream(directory, "*.bak")) {
            Assertions.assertArrayEquals(original, Files.readAllBytes(backups.iterator().next()));
        }
        var root = new SecurePreferencesRoot(file.toUri().toURL());
        Assertions.assertArrayEquals(new String[] {"other"}, root.node("datadam").keys());
        Assertions.assertEquals(0, root.node(VERIFICATION).keys().length);
    }

    @Test
    void restoredKeyPreventsReset(@NotNull @TempDir Path directory) throws Exception {
        Path file = directory.resolve("secure_storage");
        var container = createStorage(file);
        byte[] original = Files.readAllBytes(file);
        byte[] restored = {1, 2};
        var failure = DBKeychainException.missingPassword("missing", container, () -> restored, DBSecurityProviders.MACOS_KEYCHAIN);
        Assertions.assertNotNull(failure.getReset());
        failure.getReset().backupAndReset();
        Assertions.assertArrayEquals(new byte[2], restored);
        Assertions.assertArrayEquals(original, Files.readAllBytes(file));
    }

    @NotNull
    private static SecurePreferencesContainer createStorage(@NotNull Path file) throws IOException {
        String provider = DBSecurityProviders.MACOS_KEYCHAIN.toLowerCase(Locale.ROOT);
        Properties entries = new Properties();
        String value = new CryptoData(provider, new byte[] {1}, new byte[] {2}, new byte[] {3}).toString();
        entries.setProperty(VERIFICATION + "/" + provider, value);
        entries.setProperty("/datadam/token", value);
        entries.setProperty("/datadam/other", new CryptoData("other", new byte[] {1}, new byte[] {2}, new byte[] {3}).toString());
        try (var output = Files.newOutputStream(file)) {
            entries.store(output, null);
        }
        return new SecurePreferencesContainer(new SecurePreferencesRoot(file.toUri().toURL()), null);
    }
}
