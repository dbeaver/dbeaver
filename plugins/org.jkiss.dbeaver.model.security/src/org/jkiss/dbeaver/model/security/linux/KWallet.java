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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.security.MessageDigest;
import java.security.ProviderException;
import java.util.Arrays;

/** Direct access to an already running, unlocked KDE wallet when Secret Service is unavailable. */
final class KWallet {
    private static final String FOLDER = "DBeaver";
    private static final String ENTRY = "secure-storage";
    static final String SECRET_SERVICE_FOLDER = "Secret Service";
    private static final String ECLIPSE_LABEL = "Equinox master password";

    private KWallet() {
    }

    static boolean isKdeSession() {
        String desktop = System.getenv("XDG_CURRENT_DESKTOP");
        return "true".equalsIgnoreCase(System.getenv("KDE_FULL_SESSION")) ||
            (desktop != null && Arrays.stream(desktop.split(":")).anyMatch("KDE"::equalsIgnoreCase));
    }

    static boolean isAvailable() {
        if (!isKdeSession()) {
            return false;
        }
        try (KWalletBus bus = new KWalletBus()) {
            return findAccess(bus) != null;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    @Nullable
    static byte[] recoverPassword() {
        // A Secret Service lookup returned no item. Look for the existing KWallet key without writing.
        try (KWalletBus bus = new KWalletBus()) {
            if (KWalletSecretService.isAvailable(bus, true)) {
                byte[] password = read(new KWalletSecretService(bus));
                if (password != null) {
                    return password;
                }
            }
            return bus.isAvailable(true) ? read(bus) : null;
        } catch (LinkageError e) {
            return null;
        }
    }

    @Nullable
    static byte[] getPassword() {
        try (KWalletBus bus = new KWalletBus()) {
            return read(requireAccess(bus));
        }
    }

    @Nullable
    static byte[] read(@NotNull Access wallet) {
        byte[] value = wallet.read(FOLDER, ENTRY);
        if (value == null) {
            value = wallet.read(SECRET_SERVICE_FOLDER, LinuxKeyring.DBEAVER_LABEL);
        }
        if (value == null) {
            value = wallet.read(SECRET_SERVICE_FOLDER, ECLIPSE_LABEL);
        }
        return value;
    }

    @NotNull
    static synchronized byte[] addPassword(@NotNull byte[] password) {
        try (KWalletBus bus = new KWalletBus()) {
            return addPassword(requireAccess(bus), password);
        }
    }

    @NotNull
    static byte[] addPassword(@NotNull Access wallet, @NotNull byte[] password) {
        byte[] existing = read(wallet);
        if (existing != null) {
            Arrays.fill(password, (byte) 0);
            return existing;
        }
        wallet.write(FOLDER, ENTRY, password);
        byte[] stored = wallet.read(FOLDER, ENTRY);
        if (stored == null) {
            throw new ProviderException("KWallet password is missing after storing it");
        }
        try {
            if (!MessageDigest.isEqual(password, stored)) {
                throw new ProviderException("KWallet returned a different password after storing it");
            }
            return password;
        } finally {
            Arrays.fill(stored, (byte) 0);
        }
    }

    @Nullable
    private static Access findAccess(@NotNull KWalletBus bus) {
        if (KWalletSecretService.isAvailable(bus, false)) {
            return new KWalletSecretService(bus);
        }
        return bus.isAvailable(false) ? bus : null;
    }

    @NotNull
    private static Access requireAccess(@NotNull KWalletBus bus) {
        Access wallet = findAccess(bus);
        if (wallet == null) {
            throw new ProviderException("KWallet is unavailable or locked");
        }
        return wallet;
    }

    interface Access {
        @Nullable
        byte[] read(@NotNull String folder, @NotNull String entry);

        void write(@NotNull String folder, @NotNull String entry, @NotNull byte[] password);
    }
}
