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

import org.eclipse.equinox.security.storage.provider.IPreferencesContainer;
import org.eclipse.equinox.security.storage.provider.PasswordProvider;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.mockito.Mockito;

import java.security.MessageDigest;
import java.security.ProviderException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

class KWalletTest extends DBeaverUnitTest {
    private final LinuxPasswordProvider provider = new LinuxPasswordProvider();
    private final IPreferencesContainer container = Mockito.mock(IPreferencesContainer.class);

    // Run in a disposable KDE session with an unlocked wallet and no Secret Service.
    @Test
    @EnabledOnOs(OS.LINUX)
    @EnabledIfEnvironmentVariable(named = "DBEAVER_TEST_KWALLET", matches = "true")
    void nativeWalletRoundTripAcrossConnections() {
        Assertions.assertTrue(KWallet.isAvailable());
        byte[] random = new byte[64];
        new SecureRandom().nextBytes(random);
        byte[] generated = Base64.getEncoder().encode(random);
        Arrays.fill(random, (byte) 0);
        try {
            byte[] saved = KWallet.addPassword(generated);
            try {
                byte[] reopened = KWallet.getPassword();
                Assertions.assertNotNull(reopened);
                try {
                    Assertions.assertTrue(MessageDigest.isEqual(saved, reopened));
                } finally {
                    Arrays.fill(reopened, (byte) 0);
                }
            } finally {
                Arrays.fill(saved, (byte) 0);
            }
        } finally {
            Arrays.fill(generated, (byte) 0);
        }
    }

    @Test
    void secretServiceWinsOnKdeAndRemainsTheOnlyWriter() {
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var wallet = Mockito.mockStatic(KWallet.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            wallet.when(KWallet::isKdeSession).thenReturn(true);
            keyring.when(LinuxKeyring::isAvailable).thenReturn(true);
            keyring.when(LinuxKeyring::getPassword).thenReturn(new byte[] {65}, null);
            keyring.when(() -> LinuxKeyring.addPassword(Mockito.any())).thenAnswer(call -> call.getArgument(0));
            Assertions.assertArrayEquals(new char[] {'A'}, provider.getPassword(container, 0).getPassword());
            Assertions.assertTrue(provider.getPassword(container, PasswordProvider.CREATE_NEW_PASSWORD).getPassword().length > 0);
            keyring.verify(() -> LinuxKeyring.addPassword(Mockito.any()));
            wallet.verify(KWallet::isKdeSession, Mockito.times(2));
            wallet.verify(KWallet::recoverPassword);
            wallet.verifyNoMoreInteractions();
        }
    }

    @Test
    void newStorageReusesNativeKeyWhenSecretServiceReturns() {
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var wallet = Mockito.mockStatic(KWallet.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            wallet.when(KWallet::isKdeSession).thenReturn(true);
            byte[] recovered = {65};
            wallet.when(KWallet::recoverPassword).thenReturn(recovered);
            keyring.when(LinuxKeyring::isAvailable).thenReturn(true);
            keyring.when(() -> LinuxKeyring.addPassword(Mockito.any())).thenAnswer(call -> {
                byte[] key = call.getArgument(0);
                keyring.when(LinuxKeyring::getPassword).thenReturn(key.clone());
                return key;
            });
            var created = provider.getPassword(container, PasswordProvider.CREATE_NEW_PASSWORD);
            Assertions.assertArrayEquals(new char[] {'A'}, created.getPassword());
            Assertions.assertArrayEquals(new byte[1], recovered);
            Assertions.assertArrayEquals(new char[] {'A'}, new LinuxPasswordProvider().getPassword(container, 0).getPassword());
            wallet.verify(KWallet::recoverPassword);
            wallet.verify(() -> KWallet.addPassword(Mockito.any()), Mockito.never());
        }
    }

    @Test
    void keyringFailuresDoNotSwitchBackends() {
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var wallet = Mockito.mockStatic(KWallet.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            wallet.when(KWallet::isKdeSession).thenReturn(true);
            keyring.when(LinuxKeyring::isAvailable).thenReturn(true);
            ProviderException failure = new ProviderException("Access denied");
            keyring.when(LinuxKeyring::getPassword).thenThrow(failure).thenReturn(null);
            keyring.when(() -> LinuxKeyring.addPassword(Mockito.any())).thenThrow(failure);
            Assertions.assertSame(failure, Assertions.assertThrows(ProviderException.class, () -> provider.getPassword(container, 0)));
            Assertions.assertSame(failure, Assertions.assertThrows(ProviderException.class,
                () -> provider.getPassword(container, PasswordProvider.CREATE_NEW_PASSWORD)));
            wallet.verify(KWallet::isKdeSession, Mockito.times(2));
            wallet.verify(KWallet::recoverPassword);
            wallet.verifyNoMoreInteractions();
        }
    }

    @Test
    void missingKeyCanBeRecoveredOnKdeButNeverCreatedOnRead() {
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var wallet = Mockito.mockStatic(KWallet.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            keyring.when(LinuxKeyring::isAvailable).thenReturn(true);
            wallet.when(KWallet::isKdeSession).thenReturn(false);
            Assertions.assertThrows(ProviderException.class, () -> provider.getPassword(container, 0));
            wallet.verify(KWallet::recoverPassword, Mockito.never());
            wallet.when(KWallet::isKdeSession).thenReturn(true);
            wallet.when(KWallet::recoverPassword).thenReturn(new byte[] {66});
            Assertions.assertArrayEquals(new char[] {'B'}, provider.getPassword(container, 0).getPassword());
            keyring.verify(() -> LinuxKeyring.addPassword(Mockito.any()), Mockito.never());
            wallet.verify(() -> KWallet.addPassword(Mockito.any()), Mockito.never());
        }
    }

    @Test
    void nativeWalletSupportsCreationAndRestartWithoutSecretService() {
        try (
            var keyring = Mockito.mockStatic(LinuxKeyring.class, Mockito.withSettings().mockMaker("mock-maker-inline"));
            var wallet = Mockito.mockStatic(KWallet.class, Mockito.withSettings().mockMaker("mock-maker-inline"))
        ) {
            wallet.when(KWallet::isKdeSession).thenReturn(true);
            wallet.when(KWallet::isAvailable).thenReturn(true);
            wallet.when(() -> KWallet.addPassword(Mockito.any())).thenAnswer(call -> call.getArgument(0));
            char[] generated = provider.getPassword(container, PasswordProvider.CREATE_NEW_PASSWORD).getPassword();
            byte[] stored = new byte[generated.length];
            for (int i = 0; i < generated.length; i++) {
                stored[i] = (byte) generated[i];
            }
            wallet.when(KWallet::getPassword).thenReturn(stored);
            Assertions.assertArrayEquals(generated, new LinuxPasswordProvider().getPassword(container, 0).getPassword());
            Assertions.assertArrayEquals(new byte[stored.length], stored);
            keyring.verify(LinuxKeyring::getPassword, Mockito.never());
            keyring.verify(() -> LinuxKeyring.addPassword(Mockito.any()), Mockito.never());
        }
    }

    @Test
    void existingEclipseItemIsNeverOverwritten() {
        TestWallet wallet = new TestWallet();
        wallet.legacy = new byte[] {1, 2};
        byte[] generated = {3, 4};
        Assertions.assertArrayEquals(new byte[] {1, 2}, KWallet.addPassword(wallet, generated));
        Assertions.assertArrayEquals(new byte[2], generated);
        Assertions.assertFalse(wallet.written);
    }

    @Test
    void nativeWritesMustRoundTripBeforeUse() {
        TestWallet wallet = new TestWallet();
        byte[] password = {1, 2};
        Assertions.assertThrows(ProviderException.class, () -> KWallet.addPassword(wallet, password));
        wallet.written = false;
        wallet.readBack = new byte[] {3, 4};
        Assertions.assertThrows(ProviderException.class, () -> KWallet.addPassword(wallet, password));
        Assertions.assertArrayEquals(new byte[2], wallet.readBack);
        wallet.written = false;
        wallet.readBack = password.clone();
        Assertions.assertArrayEquals(new byte[] {1, 2}, KWallet.addPassword(wallet, password));
    }

    private static class TestWallet implements KWallet.Access {
        private byte[] legacy;
        private byte[] readBack;
        private boolean written;

        @Nullable
        @Override
        public byte[] read(@NotNull String folder, @NotNull String entry) {
            if ("Secret Service".equals(folder) && "Equinox master password".equals(entry)) {
                return legacy;
            }
            return written && "DBeaver".equals(folder) && "secure-storage".equals(entry) ? readBack : null;
        }

        @Override
        public void write(@NotNull String folder, @NotNull String entry, @NotNull byte[] password) {
            Assertions.assertEquals("DBeaver", folder);
            Assertions.assertEquals("secure-storage", entry);
            written = true;
        }
    }
}
