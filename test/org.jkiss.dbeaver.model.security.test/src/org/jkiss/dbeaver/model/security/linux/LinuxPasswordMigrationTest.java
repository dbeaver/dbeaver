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
package org.jkiss.dbeaver.model.security.linux;

import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.Platform;
import org.eclipse.equinox.internal.security.storage.PasswordExt;
import org.eclipse.equinox.internal.security.storage.PasswordProviderModuleExt;
import org.eclipse.equinox.internal.security.storage.PasswordProviderSelector;
import org.eclipse.equinox.internal.security.storage.PersistedPath;
import org.eclipse.equinox.internal.security.storage.SecurePreferencesContainer;
import org.eclipse.equinox.internal.security.storage.SecurePreferencesRoot;
import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.provider.IProviderHints;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.security.DBKeychainException;
import org.jkiss.dbeaver.model.security.DBSecurityProviders;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import javax.crypto.spec.PBEKeySpec;

class LinuxPasswordMigrationTest extends DBeaverUnitTest {
    private static final String VERIFICATION_NODE = "/org.eclipse.equinox.secure.storage/verification";
    private static final String TEST_PASSWORD = "keyring-test-key";

    @Test
    void missingKeyCanBeResetBeforeRetryingEncryptedWrite(@NotNull @TempDir Path directory) throws Exception {
        String id = DBSecurityProviders.LINUX_KEYRING;
        var module = new PasswordProviderModuleExt(new LinuxPasswordProvider(), id.toLowerCase(Locale.ROOT), null);
        var selector = Mockito.mock(PasswordProviderSelector.class);
        Mockito.when(selector.findStorageModule(id)).thenReturn(module);
        Mockito.when(selector.findStorageModule(id.toLowerCase(Locale.ROOT))).thenReturn(module);
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var wallet = Mockito.mockStatic(KWallet.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var providers = Mockito.mockStatic(PasswordProviderSelector.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            providers.when(PasswordProviderSelector::getInstance).thenReturn(selector);
            keyring.when(LinuxKeyring::getPassword).thenReturn(TEST_PASSWORD.getBytes(StandardCharsets.US_ASCII));
            var location = directory.resolve("secure_storage").toUri().toURL();
            var original = preferences(new SecurePreferencesRoot(location)).node("datadam");
            original.put("token", "old", true);
            original.flush();

            keyring.when(LinuxKeyring::getPassword).thenReturn(null);
            var node = preferences(new SecurePreferencesRoot(location)).node("datadam");
            var failure = Assertions.assertThrows(DBKeychainException.class, () -> node.put("token", "new", true));
            Assertions.assertTrue(node.isEncrypted("token"));
            Assertions.assertNotNull(failure.getReset());
            failure.getReset().backupAndReset();
            keyring.when(() -> LinuxKeyring.addPassword(Mockito.any())).thenAnswer(invocation -> invocation.getArgument(0));
            node.put("token", "new", true);
            node.flush();
            Assertions.assertTrue(node.isEncrypted("token"));
            Assertions.assertEquals("new", node.get("token", null));
        }
    }

    @Test
    void compatibilityRegistrationReusesExistingProviderWithoutAffectingNewWrites() {
        IConfigurationElement current = provider(DBSecurityProviders.LINUX_KEYRING);
        IConfigurationElement legacy = provider(DBSecurityProviders.LEGACY_LINUX_KEYRING);
        Assertions.assertNull(current.getAttribute("obsoletes"));
        Assertions.assertEquals(DBSecurityProviders.LEGACY_LINUX_INTEGRATION.toLowerCase(Locale.ROOT),
            legacy.getAttribute("obsoletes"));
        Assertions.assertEquals(LinuxPasswordProvider.class.getName(), current.getAttribute("class"));
        Assertions.assertEquals(current.getAttribute("class"), legacy.getAttribute("class"));
        Assertions.assertTrue(Integer.parseInt(current.getAttribute("priority")) >
            Integer.parseInt(legacy.getAttribute("priority")));
    }

    @Test
    void readsOldEntriesButSavesWithNewProviderAndReopensBoth(@NotNull @TempDir Path directory) throws Exception {
        String oldId = DBSecurityProviders.LEGACY_LINUX_INTEGRATION.toLowerCase(Locale.ROOT);
        String newId = DBSecurityProviders.LINUX_KEYRING.toLowerCase(Locale.ROOT);
        PasswordProviderModuleExt current = module(DBSecurityProviders.LINUX_KEYRING);
        PasswordProviderModuleExt legacy = module(DBSecurityProviders.LEGACY_LINUX_KEYRING);
        PasswordProviderSelector selector = Mockito.mock(PasswordProviderSelector.class);
        Mockito.when(selector.findStorageModule(DBSecurityProviders.LINUX_KEYRING)).thenReturn(current);
        Mockito.when(selector.findStorageModule(newId)).thenReturn(current);
        Mockito.when(selector.findStorageModule(oldId)).thenReturn(legacy);

        // Only keyring access and provider discovery are mocked; encryption and persistence are real Equinox code.
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var providers = Mockito.mockStatic(PasswordProviderSelector.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            keyring.when(LinuxKeyring::getPassword).thenAnswer(invocation -> TEST_PASSWORD.getBytes(StandardCharsets.US_ASCII));
            providers.when(PasswordProviderSelector::getInstance).thenReturn(selector);
            Path file = directory.resolve("secure_storage");
            SecurePreferencesRoot initial = new SecurePreferencesRoot(file.toUri().toURL());
            preferences(initial).node("test").put("new", "new secret", true);
            initial.flush();

            Properties fixture = new Properties();
            try (var input = Files.newInputStream(file)) {
                fixture.load(input);
            }
            PBEKeySpec key = new PBEKeySpec(TEST_PASSWORD.toCharArray());
            try {
                PasswordExt password = new PasswordExt(key, oldId);
                fixture.setProperty(new PersistedPath(VERIFICATION_NODE, oldId).toString(),
                    initial.getCipher().encrypt(password, "1\t2\t2\t1".getBytes(StandardCharsets.UTF_8)).toString());
                fixture.setProperty(new PersistedPath("/test", "old").toString(),
                    initial.getCipher().encrypt(password, "old secret".getBytes(StandardCharsets.UTF_8)).toString());
                fixture.setProperty(new PersistedPath("/test", "unchanged").toString(),
                    initial.getCipher().encrypt(password, "unchanged secret".getBytes(StandardCharsets.UTF_8)).toString());
            } finally {
                key.clearPassword();
            }
            try (var output = Files.newOutputStream(file)) {
                fixture.store(output, "Legacy Eclipse credential fixture");
            }

            SecurePreferencesRoot reopened = new SecurePreferencesRoot(file.toUri().toURL());
            ISecurePreferences preferences = preferences(reopened).node("test");
            Assertions.assertEquals("old secret", preferences.get("old", null));
            preferences.put("old", "updated secret", true);
            Assertions.assertEquals(newId, reopened.node("test").getModule("old"));
            reopened.flush();

            SecurePreferencesRoot restarted = new SecurePreferencesRoot(file.toUri().toURL());
            preferences = preferences(restarted).node("test");
            Assertions.assertEquals("updated secret", preferences.get("old", null));
            Assertions.assertEquals("new secret", preferences.get("new", null));
            Assertions.assertEquals("unchanged secret", preferences.get("unchanged", null));
            Assertions.assertEquals(oldId, restarted.node("test").getModule("unchanged"));
        }
    }

    @NotNull
    private static ISecurePreferences preferences(@NotNull SecurePreferencesRoot root) {
        return new SecurePreferencesContainer(root, Map.of(
            IProviderHints.REQUIRED_MODULE_ID, DBSecurityProviders.LINUX_KEYRING,
            IProviderHints.PROMPT_USER, Boolean.FALSE
        )).getPreferences();
    }

    @NotNull
    private static PasswordProviderModuleExt module(@NotNull String id) {
        return new PasswordProviderModuleExt(new LinuxPasswordProvider(), id.toLowerCase(Locale.ROOT),
            provider(id).getAttribute("obsoletes"));
    }

    @NotNull
    private static IConfigurationElement provider(@NotNull String id) {
        return Platform.getExtensionRegistry().getExtension(id).getConfigurationElements()[0];
    }
}
