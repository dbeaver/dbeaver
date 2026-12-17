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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProviderException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Accesses KDE's private Secret Service endpoint, which replaces the old wallet API on newer KDE. */
final class KWalletSecretService implements KWallet.Access {
    private static final Path SECRET_TOOL = Path.of("/usr/bin/secret-tool");
    private static final int TIMEOUT_SECONDS = 5;
    private static final int MAX_PASSWORD_BYTES = 4096;

    private final KWalletBus bus;

    KWalletSecretService(@NotNull KWalletBus bus) {
        this.bus = bus;
    }

    static boolean isAvailable(@NotNull KWalletBus bus, boolean recovery) {
        return Files.isExecutable(SECRET_TOOL) && bus.isCompatibilityServiceAvailable(recovery);
    }

    @Nullable
    @Override
    public byte[] read(@NotNull String folder, @NotNull String entry) {
        if (KWallet.SECRET_SERVICE_FOLDER.equals(folder)) {
            String schema = LinuxKeyring.DBEAVER_LABEL.equals(entry) ? LinuxKeyring.SCHEMA_NAME : LinuxKeyring.LEGACY_SCHEMA_NAME;
            byte[] password = run(List.of("lookup", "xdg:schema", schema), null);
            if (password != null) {
                return password;
            }
        }
        List<String> command = new ArrayList<>();
        command.add("lookup");
        command.addAll(walletAttributes(folder, entry));
        return run(command, null);
    }

    @Override
    public void write(@NotNull String folder, @NotNull String entry, @NotNull byte[] password) {
        if (!bus.isCompatibilityServiceAvailable(false)) {
            throw new ProviderException("KWallet is no longer available for writing");
        }
        List<String> command = new ArrayList<>(List.of("store", "--collection=default", "--label=" + folder + "/" + entry));
        command.addAll(walletAttributes(folder, entry));
        run(command, password);
    }

    @NotNull
    private static List<String> walletAttributes(@NotNull String folder, @NotNull String entry) {
        // The compatibility service exposes native password entries with these attributes.
        return List.of("server", folder, "user", entry, "type", "plaintext");
    }

    @Nullable
    private static byte[] run(@NotNull List<String> arguments, @Nullable byte[] password) {
        List<String> command = new ArrayList<>();
        command.add(SECRET_TOOL.toString());
        command.addAll(arguments);
        ProcessBuilder builder = new ProcessBuilder(command);
        // libsecret selects the backend and endpoint from the environment. Scope both to the helper process.
        builder.environment().put("SECRET_BACKEND", "service");
        builder.environment().put("SECRET_SERVICE_BUS_NAME", KWalletBus.SECRETS_COMPAT);
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new ProviderException("Cannot start the KWallet Secret Service helper", e);
        }
        try (var output = process.getInputStream(); var error = process.getErrorStream()) {
            try (var input = process.getOutputStream()) {
                if (password != null) {
                    input.write(password);
                }
            }
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new ProviderException("KWallet Secret Service helper timed out");
            }
            int exitCode = process.exitValue();
            if (password == null && exitCode == 1 && error.read() == -1) {
                // secret-tool exits with status 1 and no diagnostic when no item matches.
                return null;
            }
            if (exitCode != 0) {
                throw new ProviderException("KWallet Secret Service helper failed to " + arguments.getFirst() + " the password");
            }
            if (password != null) {
                return null;
            }
            byte[] buffer = new byte[MAX_PASSWORD_BYTES + 1];
            try {
                int length = output.readNBytes(buffer, 0, buffer.length);
                if (length == 0 || length > MAX_PASSWORD_BYTES) {
                    throw new ProviderException("Invalid KWallet password length");
                }
                return Arrays.copyOf(buffer, length);
            } finally {
                Arrays.fill(buffer, (byte) 0);
            }
        } catch (IOException e) {
            throw new ProviderException("Cannot communicate with the KWallet Secret Service helper", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("KWallet Secret Service operation interrupted", e);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
