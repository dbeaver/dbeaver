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
package org.jkiss.dbeaver.model.security.macos;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.platform.mac.CoreFoundation;
import com.sun.jna.platform.mac.CoreFoundation.CFDataRef;
import com.sun.jna.platform.mac.CoreFoundation.CFIndex;
import com.sun.jna.platform.mac.CoreFoundation.CFMutableDictionaryRef;
import com.sun.jna.platform.mac.CoreFoundation.CFStringRef;
import com.sun.jna.platform.mac.CoreFoundation.CFTypeRef;
import com.sun.jna.ptr.PointerByReference;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.security.DBKeychainException;

import java.util.Arrays;

/** JNA bridge to the macOS Keychain. */
final class MacOSKeychain {
    private static final Log log = Log.getLog(MacOSKeychain.class);
    private static final String SERVICE = "com.dbeaver.SecureStorage";
    private static final String ACCOUNT = "master-password";
    static final int ERR_SEC_SUCCESS = 0;
    static final int ERR_SEC_USER_CANCELED = -128;
    static final int ERR_SEC_AUTH_FAILED = -25293;
    static final int ERR_SEC_INTERACTION_NOT_ALLOWED = -25308;
    static final int ERR_SEC_INTERACTION_REQUIRED = -25315;
    static final int ERR_SEC_ITEM_NOT_FOUND = -25300;
    static final int ERR_SEC_DUPLICATE_ITEM = -25299;
    static final int ERR_SEC_MISSING_ENTITLEMENT = -34018;

    private static final KeychainAccess NATIVE_KEYCHAIN = new KeychainAccess() {
        @Override
        @Nullable
        public byte[] read(boolean dataProtection) {
            return getPassword(dataProtection);
        }

        @Override
        public int add(@NotNull byte[] password, boolean dataProtection) {
            return addPassword(password, dataProtection);
        }
    };

    private MacOSKeychain() {
    }

    @Nullable
    static byte[] getPassword() {
        return getPassword(NATIVE_KEYCHAIN);
    }

    @Nullable
    static byte[] getExistingPassword() {
        byte[] password = getPassword();
        if (password == null) {
            // An unsigned launcher can use the login keychain but cannot establish that the
            // data protection key is gone. Never offer a reset on an inconclusive lookup.
            CFMutableDictionaryRef query = createQuery(true);
            try {
                set(query, "kSecReturnAttributes", booleanValue("kCFBooleanTrue"));
                PointerByReference result = new PointerByReference();
                int status = copyMatching(query, result, "data protection attributes");
                if (status == ERR_SEC_SUCCESS) {
                    new CFTypeRef(result.getValue()).release();
                }
                requireMissing(status);
            } finally {
                query.release();
            }
        }
        return password;
    }

    static void requireMissing(int status) {
        if (status != ERR_SEC_ITEM_NOT_FOUND) {
            throw new DBKeychainException("Cannot confirm missing macOS Keychain password (OSStatus " + status + ")");
        }
    }

    @Nullable
    static byte[] getPassword(@NotNull KeychainAccess keychain) {
        byte[] password = keychain.read(true);
        if (password != null) {
            return password;
        }
        password = keychain.read(false);
        if (password == null) {
            return null;
        }
        try {
            // Preserve the encryption key and the legacy item so existing preferences and
            // unsigned launchers remain readable. Only future reads use the provisioned keychain.
            migratePassword(password, keychain);
            return password;
        } catch (RuntimeException | Error e) {
            Arrays.fill(password, (byte) 0);
            throw e;
        }
    }

    @Nullable
    private static byte[] getPassword(boolean dataProtection) {
        CFMutableDictionaryRef query = createQuery(dataProtection);
        try {
            if (!dataProtection) {
                // Locate the item without requesting its secret. Each retry reads a fresh
                // reference so macOS can prompt again and a failed read cannot trigger reset.
                set(query, "kSecReturnRef", booleanValue("kCFBooleanTrue"));
                PointerByReference item = new PointerByReference();
                int status = copyMatching(query, item, "login item");
                if (status == ERR_SEC_ITEM_NOT_FOUND) {
                    return null;
                }
                checkStatus("find", status);
                CFTypeRef reference = new CFTypeRef(item.getValue());
                try {
                    set(query, "kSecReturnRef", booleanValue("kCFBooleanFalse"));
                    set(query, "kSecValueRef", reference.getPointer());
                } finally {
                    reference.release();
                }
            }
            set(query, "kSecReturnData", booleanValue("kCFBooleanTrue"));
            PointerByReference result = new PointerByReference();
            int status = copyMatching(query, result, dataProtection ? "data protection password" : "login password");
            if (dataProtection && (status == ERR_SEC_ITEM_NOT_FOUND || status == ERR_SEC_MISSING_ENTITLEMENT)) {
                return null;
            }
            checkReadStatus(status);
            CFDataRef data = new CFDataRef(result.getValue());
            try {
                return data.getBytePtr().getByteArray(0, data.getLength());
            } finally {
                data.release();
            }
        } finally {
            query.release();
        }
    }

    private static int copyMatching(
        @NotNull CFMutableDictionaryRef query, @NotNull PointerByReference result, @NotNull String operation
    ) {
        int status = NativeFunctions.SEC_ITEM_COPY_MATCHING.invokeInt(new Object[] {query, result});
        if (status != ERR_SEC_SUCCESS) {
            log.debug("macOS Keychain " + operation + " lookup returned OSStatus " + status);
        }
        return status;
    }

    static void checkReadStatus(int status) {
        if (status == ERR_SEC_ITEM_NOT_FOUND) {
            throw new DBKeychainException("Cannot read existing macOS Keychain item (OSStatus " + status + ")");
        }
        checkStatus("read", status);
    }

    @NotNull
    static byte[] addPassword(@NotNull byte[] password) {
        return addPassword(password, NATIVE_KEYCHAIN);
    }

    @NotNull
    static byte[] addPassword(@NotNull byte[] password, @NotNull KeychainAccess keychain) {
        try {
            // Older versions cannot access the provisioned keychain. Persist the password
            // in the login keychain first so even a fresh installation can be downgraded.
            int status = keychain.add(password, false);
            if (status == ERR_SEC_DUPLICATE_ITEM) {
                byte[] existing = keychain.read(false);
                if (existing == null) {
                    checkStatus("create", status);
                } else {
                    // A concurrent creator owns the shared encryption key. Reuse it instead
                    // of encrypting new preferences with a different generated password.
                    Arrays.fill(password, (byte) 0);
                    password = existing;
                }
            } else {
                checkStatus("create", status);
            }
            migratePassword(password, keychain);
            return password;
        } catch (RuntimeException | Error e) {
            Arrays.fill(password, (byte) 0);
            throw e;
        }
    }

    private static int addPassword(@NotNull byte[] password, boolean dataProtection) {
        CFMutableDictionaryRef attributes = createQuery(dataProtection);
        try {
            CFDataRef value = createData(password);
            try {
                set(attributes, "kSecValueData", value.getPointer());
                if (dataProtection) {
                    set(attributes, "kSecAttrAccessible", securityValue("kSecAttrAccessibleWhenUnlocked"));
                }
                return NativeFunctions.SEC_ITEM_ADD.invokeInt(new Object[] { attributes, null });
            } finally {
                value.release();
            }
        } finally {
            attributes.release();
        }
    }

    private static void migratePassword(@NotNull byte[] password, @NotNull KeychainAccess keychain) {
        int status = keychain.add(password, true);
        if (status == ERR_SEC_MISSING_ENTITLEMENT) {
            // Unsigned launchers continue to use the encrypted login keychain.
            return;
        }
        if (status == ERR_SEC_DUPLICATE_ITEM) {
            byte[] existing = keychain.read(true);
            try {
                // A concurrent migration may have added the same key. A different key must
                // not silently replace the password for already encrypted preferences.
                if (!Arrays.equals(password, existing)) {
                    throw new IllegalStateException("Conflicting macOS Keychain encryption passwords");
                }
            } finally {
                if (existing != null) {
                    Arrays.fill(existing, (byte) 0);
                }
            }
        } else {
            checkStatus("migrate", status);
        }
    }

    @NotNull
    private static CFMutableDictionaryRef createQuery(boolean dataProtection) {
        CFMutableDictionaryRef query = NativeFunctions.CF.CFDictionaryCreateMutable(
            null,
            new CFIndex(0),
            callbacks("kCFTypeDictionaryKeyCallBacks"),
            callbacks("kCFTypeDictionaryValueCallBacks")
        );
        set(query, "kSecClass", securityValue("kSecClassGenericPassword"));
        // Omitting this attribute lets macOS search both stores and merge their results.
        set(query, "kSecUseDataProtectionKeychain", booleanValue(dataProtection ? "kCFBooleanTrue" : "kCFBooleanFalse"));
        putString(query, "kSecAttrService", SERVICE);
        putString(query, "kSecAttrAccount", ACCOUNT);
        return query;
    }

    private static void putString(@NotNull CFMutableDictionaryRef dictionary, @NotNull String key, @NotNull String value) {
        CFStringRef string = CFStringRef.createCFString(value);
        try {
            set(dictionary, key, string.getPointer());
        } finally {
            string.release();
        }
    }

    private static void set(@NotNull CFMutableDictionaryRef dictionary, @NotNull String key, @NotNull Pointer value) {
        NativeFunctions.CF_DICTIONARY_SET_VALUE.invokeVoid(new Object[] { dictionary, securityValue(key), value });
    }

    @NotNull
    private static CFDataRef createData(@NotNull byte[] password) {
        Memory bytes = new Memory(password.length);
        try {
            bytes.write(0, password, 0, password.length);
            return NativeFunctions.CF.CFDataCreate(null, bytes, new CFIndex(password.length));
        } finally {
            bytes.clear();
        }
    }

    @NotNull
    private static Pointer securityValue(@NotNull String symbol) {
        // Keychain constants are exported as addresses of CFStringRef variables.
        return NativeFunctions.SECURITY_LIBRARY.getGlobalVariableAddress(symbol).getPointer(0);
    }

    @NotNull
    private static Pointer booleanValue(@NotNull String symbol) {
        return NativeFunctions.CORE_FOUNDATION_LIBRARY.getGlobalVariableAddress(symbol).getPointer(0);
    }

    @NotNull
    private static Pointer callbacks(@NotNull String symbol) {
        // The callback globals are structures, not pointers to structures.
        return NativeFunctions.CORE_FOUNDATION_LIBRARY.getGlobalVariableAddress(symbol);
    }

    private static void checkStatus(@NotNull String operation, int status) {
        if (status == ERR_SEC_USER_CANCELED || status == ERR_SEC_AUTH_FAILED ||
            status == ERR_SEC_INTERACTION_NOT_ALLOWED || status == ERR_SEC_INTERACTION_REQUIRED) {
            throw new DBKeychainException("macOS Keychain access denied or canceled (OSStatus " + status + ")");
        }
        if (status != ERR_SEC_SUCCESS) {
            throw new IllegalStateException("Cannot " + operation + " macOS Keychain password (OSStatus " + status + ")");
        }
    }

    interface KeychainAccess {
        @Nullable
        byte[] read(boolean dataProtection);

        int add(@NotNull byte[] password, boolean dataProtection);
    }

    private static class NativeFunctions {
        private static final CoreFoundation CF = CoreFoundation.INSTANCE;
        private static final NativeLibrary SECURITY_LIBRARY = NativeLibrary.getInstance("Security");
        private static final NativeLibrary CORE_FOUNDATION_LIBRARY = NativeLibrary.getInstance("CoreFoundation");
        private static final Function SEC_ITEM_ADD = SECURITY_LIBRARY.getFunction("SecItemAdd");
        private static final Function SEC_ITEM_COPY_MATCHING = SECURITY_LIBRARY.getFunction("SecItemCopyMatching");
        private static final Function CF_DICTIONARY_SET_VALUE = CORE_FOUNDATION_LIBRARY.getFunction("CFDictionarySetValue");
    }
}
