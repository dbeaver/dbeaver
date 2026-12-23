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

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.security.DBKeychainException;

import java.nio.charset.StandardCharsets;
import java.security.ProviderException;

/** One private session-bus connection per operation. */
final class KWalletBus implements KWallet.Access, AutoCloseable {
    private static final Log log = Log.getLog(KWalletBus.class);
    private static final String APP = "DBeaver";
    private static final String INTERFACE = "org.kde.KWallet";
    private static final String DBUS = "org.freedesktop.DBus";
    private static final String SECRETS = "org.freedesktop.secrets";
    static final String SECRETS_COMPAT = "org.kde.secretservicecompat";
    private static final Bus API = Native.load("libsystemd.so.0", Bus.class);

    private final Pointer bus;
    private String service;
    private String path;
    private String wallet;
    private int handle = -1;

    KWalletBus() {
        PointerByReference connection = new PointerByReference();
        if (API.sd_bus_open_user(connection) < 0 || connection.getValue() == null) {
            throw new ProviderException("Cannot connect to the KDE session bus");
        }
        bus = connection.getValue();
    }

    boolean isAvailable(boolean recovery) {
        if (!recovery && hasOwner(SECRETS)) {
            return false;
        }
        // Do not start a wallet daemon, create a wallet or prompt during provider discovery.
        for (String daemon : new String[] {"kwalletd6", "kwalletd5", "ksecretd"}) {
            service = "org.kde." + daemon;
            if (hasOwner(service)) {
                path = daemon.equals("ksecretd") ? "/ksecretd" : "/modules/" + daemon;
                try {
                    wallet = call("networkWallet", "", reply -> string(reply).getString(0, StandardCharsets.UTF_8.name()));
                    return !wallet.isEmpty() && call("isOpen", "s", KWalletBus::bool, wallet);
                } catch (ProviderException e) {
                    log.debug("Cannot check wallet availability through " + service, e);
                    return false;
                }
            }
        }
        return false;
    }

    boolean isCompatibilityServiceAvailable(boolean recovery) {
        if ((!recovery && hasOwner(SECRETS)) || !hasOwner(SECRETS_COMPAT)) {
            return false;
        }
        String collection = invoke(SECRETS_COMPAT, "/org/freedesktop/secrets", "org.freedesktop.Secret.Service",
            "ReadAlias", "s", reply -> {
                PointerByReference value = new PointerByReference();
                readBasic(reply, 'o', value.getPointer());
                return value.getValue().getString(0, StandardCharsets.UTF_8.name());
            }, "default");
        if ("/".equals(collection)) {
            return false;
        }
        return !invoke(SECRETS_COMPAT, collection, DBUS + ".Properties", "Get", "ss", reply -> {
            if (API.sd_bus_message_enter_container(reply, 'v', "b") <= 0) {
                throw new ProviderException("Invalid KWallet collection state");
            }
            return bool(reply);
        }, "org.freedesktop.Secret.Collection", "Locked");
    }

    @Nullable
    @Override
    public byte[] read(@NotNull String folder, @NotNull String entry) {
        if (handle < 0) {
            handle = call("open", "sxs", KWalletBus::integer, wallet, 0L, APP);
            if (handle < 0) {
                throw new DBKeychainException("KWallet access denied");
            }
        }
        if (!call("hasEntry", "isss", KWalletBus::bool, handle, folder, entry, APP)) {
            return null;
        }
        return call("readPassword", "isss", reply -> {
            Pointer password = string(reply);
            long length = password.indexOf(0, (byte) 0);
            if (length <= 0 || length > 4096) {
                throw new ProviderException("Invalid KWallet password length");
            }
            return password.getByteArray(0, (int) length);
        }, handle, folder, entry, APP);
    }

    @Override
    public void write(@NotNull String folder, @NotNull String entry, @NotNull byte[] password) {
        if (handle < 0 || hasOwner(SECRETS) || !call("isOpen", "i", KWalletBus::bool, handle)) {
            throw new ProviderException("KWallet is no longer available for writing");
        }
        if (!call("hasFolder", "iss", KWalletBus::bool, handle, folder, APP) &&
            !call("createFolder", "iss", KWalletBus::bool, handle, folder, APP)) {
            throw new ProviderException("Cannot create KWallet folder");
        }
        if (call("hasEntry", "isss", KWalletBus::bool, handle, folder, entry, APP)) {
            throw new ProviderException("KWallet password already exists");
        }
        try (Memory value = new Memory(password.length + 1L)) {
            try {
                value.write(0, password, 0, password.length);
                value.setByte(password.length, (byte) 0);
                if (call("writePassword", "issss", KWalletBus::integer, handle, folder, entry, value, APP) != 0) {
                    throw new ProviderException("Cannot store KWallet password");
                }
            } finally {
                value.clear();
            }
        }
    }

    private boolean hasOwner(@NotNull String name) {
        return invoke(DBUS, "/org/freedesktop/DBus", DBUS, "NameHasOwner", "s", KWalletBus::bool, name);
    }

    @NotNull
    private <T> T call(@NotNull String method, @NotNull String signature, @NotNull Decoder<T> decoder, @NotNull Object... args) {
        return invoke(service, path, INTERFACE, method, signature, decoder, args);
    }

    @NotNull
    private <T> T invoke(
        @NotNull String destination,
        @NotNull String objectPath,
        @NotNull String iface,
        @NotNull String method,
        @NotNull String signature,
        @NotNull Decoder<T> decoder,
        @NotNull Object... args
    ) {
        PointerByReference reply = new PointerByReference();
        if (API.sd_bus_call_method(bus, destination, objectPath, iface, method, null, reply, signature, args) < 0) {
            throw new ProviderException("KWallet D-Bus call failed: " + method);
        }
        try {
            return decoder.decode(reply.getValue());
        } finally {
            API.sd_bus_message_unref(reply.getValue());
        }
    }

    @NotNull
    private static Pointer string(@NotNull Pointer reply) {
        PointerByReference value = new PointerByReference();
        readBasic(reply, 's', value.getPointer());
        return value.getValue();
    }

    private static int integer(@NotNull Pointer reply) {
        IntByReference value = new IntByReference();
        readBasic(reply, 'i', value.getPointer());
        return value.getValue();
    }

    private static boolean bool(@NotNull Pointer reply) {
        IntByReference value = new IntByReference();
        readBasic(reply, 'b', value.getPointer());
        return value.getValue() != 0;
    }

    private static void readBasic(@NotNull Pointer reply, int type, @NotNull Pointer output) {
        if (API.sd_bus_message_read_basic(reply, type, output) <= 0) {
            throw new ProviderException("Invalid KWallet response");
        }
    }

    @Override
    public void close() {
        try {
            if (handle >= 0) {
                call("close", "ibs", KWalletBus::integer, handle, 0, APP);
            }
        } finally {
            API.sd_bus_flush_close_unref(bus);
        }
    }

    private interface Decoder<T> {
        @NotNull
        T decode(@NotNull Pointer reply);
    }

    // JNA resolves each method by its exact exported libsystemd symbol.
    @SuppressWarnings("PMD.MethodNamingConventions")
    private interface Bus extends Library {
        int sd_bus_open_user(@NotNull PointerByReference bus);

        int sd_bus_call_method(
            @NotNull Pointer bus, @NotNull String service, @NotNull String path, @NotNull String iface,
            @NotNull String method, @Nullable Pointer error, @NotNull PointerByReference reply,
            @NotNull String signature, @NotNull Object... args
        );

        int sd_bus_message_read_basic(@NotNull Pointer message, int type, @NotNull Pointer output);

        int sd_bus_message_enter_container(@NotNull Pointer message, int type, @NotNull String contents);

        @Nullable
        Pointer sd_bus_message_unref(@NotNull Pointer message);

        @Nullable
        Pointer sd_bus_flush_close_unref(@NotNull Pointer bus);
    }
}
