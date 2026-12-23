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

import org.eclipse.equinox.internal.security.storage.SecurePreferencesWrapper;
import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.provider.IPreferencesContainer;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProviderException;
import java.util.Arrays;
import java.util.function.Supplier;

public final class DBKeychainException extends ProviderException {
    @FunctionalInterface
    public interface Reset {
        void backupAndReset() throws IOException;
    }

    private final transient Reset reset;

    public DBKeychainException(@NotNull String message) {
        this(message, null);
    }

    private DBKeychainException(@NotNull String message, @Nullable Reset reset) {
        super(message);
        this.reset = reset;
    }

    /** Only a missing key permits reset, and only after explicit user confirmation. */
    @Nullable
    public Reset getReset() {
        return reset;
    }

    @NotNull
    public static DBKeychainException missingPassword(
        @NotNull String message,
        @NotNull IPreferencesContainer container,
        @NotNull Supplier<byte[]> lookup,
        @NotNull String... providers
    ) {
        return new DBKeychainException(message, () -> {
            // The user may have restored or unlocked the keyring while the dialog was open.
            byte[] restored = lookup.get();
            if (restored != null) {
                Arrays.fill(restored, (byte) 0);
                return;
            }
            Path storage;
            try {
                storage = Path.of(container.getLocation().toURI());
            } catch (URISyntaxException e) {
                throw new IOException("Invalid secure storage location", e);
            }
            ISecurePreferences root = container.getPreferences();
            root.flush();
            Path backup = Files.createTempFile(storage.getParent(), storage.getFileName() + ".", ".bak");
            try (var output = Files.newOutputStream(backup)) {
                Files.copy(storage, output);
            }
            // Include Equinox's verification entry so the next write requests CREATE_NEW_PASSWORD.
            removeEntries(root, providers);
            root.flush();
        });
    }

    private static void removeEntries(@NotNull ISecurePreferences node, @NotNull String[] providers) {
        SecurePreferencesWrapper wrapper = (SecurePreferencesWrapper) node;
        for (String key : node.keys()) {
            String module = wrapper.getModule(key);
            for (String provider : providers) {
                if (provider.equalsIgnoreCase(module)) {
                    node.remove(key);
                    break;
                }
            }
        }
        for (String child : node.childrenNames()) {
            removeEntries(node.node(child), providers);
        }
    }
}
