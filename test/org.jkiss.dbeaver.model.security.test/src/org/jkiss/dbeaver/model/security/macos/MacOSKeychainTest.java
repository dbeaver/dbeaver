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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

class MacOSKeychainTest extends DBeaverUnitTest {

    @Test
    void readsProvisionedPasswordWithoutAccessingLoginKeychain() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.provisionedPassword = new byte[] {1, 2, 3};
        keychain.legacyPassword = new byte[] {4, 5, 6};

        Assertions.assertArrayEquals(keychain.provisionedPassword, MacOSKeychain.getPassword(keychain));
        Assertions.assertEquals(0, keychain.legacyReads);
        Assertions.assertEquals(0, keychain.migrationAttempts);
    }

    @Test
    void migratesExistingPasswordAndAvoidsSubsequentLoginKeychainReads() {
        FakeKeychain keychain = new FakeKeychain();
        byte[] password = new byte[] {1, 2, 3};
        keychain.legacyPassword = password.clone();

        byte[] migrated = MacOSKeychain.getPassword(keychain);
        Assertions.assertArrayEquals(password, migrated);
        Assertions.assertArrayEquals(password, keychain.provisionedPassword);
        Assertions.assertArrayEquals(password, keychain.legacyPassword);
        Arrays.fill(migrated, (byte) 0);

        Assertions.assertArrayEquals(password, MacOSKeychain.getPassword(keychain));
        Assertions.assertEquals(1, keychain.legacyReads);
        Assertions.assertEquals(1, keychain.migrationAttempts);
    }

    @Test
    void doesNotCreatePasswordWhenBothKeychainsAreEmpty() {
        FakeKeychain keychain = new FakeKeychain();

        Assertions.assertNull(MacOSKeychain.getPassword(keychain));
        Assertions.assertEquals(0, keychain.migrationAttempts);
    }

    @Test
    void preservesLegacyFallbackWhenEntitlementsAreUnavailable() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        keychain.migrationStatus = MacOSKeychain.ERR_SEC_MISSING_ENTITLEMENT;

        Assertions.assertArrayEquals(keychain.legacyPassword, MacOSKeychain.getPassword(keychain));
        Assertions.assertNull(keychain.provisionedPassword);
        Assertions.assertEquals(1, keychain.migrationAttempts);
    }

    @Test
    void acceptsConcurrentMigrationOfSamePassword() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        keychain.concurrentPassword = keychain.legacyPassword.clone();

        Assertions.assertArrayEquals(keychain.legacyPassword, MacOSKeychain.getPassword(keychain));
        Assertions.assertArrayEquals(keychain.legacyPassword, keychain.provisionedPassword);
        Assertions.assertArrayEquals(new byte[3], keychain.lastRead);
    }

    @Test
    void rejectsConflictingConcurrentPasswordWithoutOverwritingEitherKeychain() {
        FakeKeychain keychain = new FakeKeychain();
        byte[] legacy = new byte[] {1, 2, 3};
        byte[] conflicting = new byte[] {4, 5, 6};
        keychain.legacyPassword = legacy.clone();
        keychain.concurrentPassword = conflicting.clone();

        Assertions.assertThrows(IllegalStateException.class, () -> MacOSKeychain.getPassword(keychain));
        Assertions.assertArrayEquals(legacy, keychain.legacyPassword);
        Assertions.assertArrayEquals(conflicting, keychain.provisionedPassword);
        Assertions.assertArrayEquals(new byte[3], keychain.migrationPassword);
        Assertions.assertArrayEquals(new byte[3], keychain.lastRead);
    }

    @Test
    void rejectsDuplicateItemThatCannotBeRead() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        keychain.migrationStatus = MacOSKeychain.ERR_SEC_DUPLICATE_ITEM;

        Assertions.assertThrows(IllegalStateException.class, () -> MacOSKeychain.getPassword(keychain));
        Assertions.assertArrayEquals(new byte[3], keychain.migrationPassword);
        Assertions.assertArrayEquals(new byte[] {1, 2, 3}, keychain.legacyPassword);
    }

    @Test
    void failsAndClearsPasswordOnUnexpectedMigrationStatus() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        keychain.migrationStatus = MacOSKeychain.ERR_SEC_ITEM_NOT_FOUND;

        IllegalStateException error = Assertions.assertThrows(
            IllegalStateException.class, () -> MacOSKeychain.getPassword(keychain)
        );
        Assertions.assertTrue(error.getMessage().contains("migrate"));
        Assertions.assertArrayEquals(new byte[3], keychain.migrationPassword);
        Assertions.assertArrayEquals(new byte[] {1, 2, 3}, keychain.legacyPassword);
        Assertions.assertNull(keychain.provisionedPassword);
    }

    @Test
    void createsSamePasswordInBothKeychainsForOlderVersions() {
        FakeKeychain keychain = new FakeKeychain();
        byte[] password = new byte[] {1, 2, 3};

        Assertions.assertArrayEquals(password, MacOSKeychain.addPassword(password, keychain));
        Assertions.assertArrayEquals(password, keychain.provisionedPassword);
        Assertions.assertArrayEquals(password, keychain.read(false));
        Assertions.assertEquals(1, keychain.legacyWrites);
        Assertions.assertEquals(1, keychain.migrationAttempts);

        Arrays.fill(password, (byte) 0);
        byte[] expected = new byte[] {1, 2, 3};
        Assertions.assertArrayEquals(expected, MacOSKeychain.getPassword(keychain));
        keychain.dataProtectionAvailable = false;
        Assertions.assertArrayEquals(expected, MacOSKeychain.getPassword(keychain));
    }

    @Test
    void createsLegacyPasswordWithoutEntitlementsAndMigratesAfterUpgrade() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.dataProtectionAvailable = false;
        byte[] password = new byte[] {1, 2, 3};

        Assertions.assertArrayEquals(password, MacOSKeychain.addPassword(password, keychain));
        Assertions.assertArrayEquals(password, keychain.legacyPassword);
        Assertions.assertNull(keychain.provisionedPassword);

        keychain.dataProtectionAvailable = true;
        Assertions.assertArrayEquals(password, MacOSKeychain.getPassword(keychain));
        Assertions.assertArrayEquals(password, keychain.provisionedPassword);
        Assertions.assertArrayEquals(password, keychain.legacyPassword);
    }

    @Test
    void reusesConcurrentlyCreatedLegacyPasswordInsteadOfGeneratedPassword() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        byte[] generated = new byte[] {4, 5, 6};

        Assertions.assertArrayEquals(keychain.legacyPassword, MacOSKeychain.addPassword(generated, keychain));
        Assertions.assertArrayEquals(new byte[3], generated);
        Assertions.assertArrayEquals(keychain.legacyPassword, keychain.provisionedPassword);
    }

    @Test
    void acceptsConcurrentCreationOfSamePasswordInBothKeychains() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        keychain.provisionedPassword = keychain.legacyPassword.clone();
        byte[] generated = new byte[] {4, 5, 6};

        Assertions.assertArrayEquals(keychain.legacyPassword, MacOSKeychain.addPassword(generated, keychain));
        Assertions.assertArrayEquals(new byte[3], generated);
        Assertions.assertArrayEquals(new byte[] {1, 2, 3}, keychain.provisionedPassword);
    }

    @Test
    void failsCreationWhenLegacyPasswordCannotBePersisted() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyCreationStatus = MacOSKeychain.ERR_SEC_ITEM_NOT_FOUND;
        byte[] generated = new byte[] {1, 2, 3};

        Assertions.assertThrows(IllegalStateException.class, () -> MacOSKeychain.addPassword(generated, keychain));
        Assertions.assertArrayEquals(new byte[3], generated);
        Assertions.assertNull(keychain.legacyPassword);
        Assertions.assertNull(keychain.provisionedPassword);
        Assertions.assertEquals(0, keychain.migrationAttempts);
    }

    @Test
    void failsCreationWhenConcurrentLegacyPasswordCannotBeRead() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyCreationStatus = MacOSKeychain.ERR_SEC_DUPLICATE_ITEM;
        byte[] generated = new byte[] {1, 2, 3};

        Assertions.assertThrows(IllegalStateException.class, () -> MacOSKeychain.addPassword(generated, keychain));
        Assertions.assertArrayEquals(new byte[3], generated);
        Assertions.assertNull(keychain.provisionedPassword);
        Assertions.assertEquals(0, keychain.migrationAttempts);
    }

    @Test
    void preservesLegacyPasswordWhenProvisionedCreationFails() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.migrationStatus = MacOSKeychain.ERR_SEC_ITEM_NOT_FOUND;
        byte[] generated = new byte[] {1, 2, 3};

        Assertions.assertThrows(IllegalStateException.class, () -> MacOSKeychain.addPassword(generated, keychain));
        Assertions.assertArrayEquals(new byte[3], generated);
        Assertions.assertArrayEquals(new byte[] {1, 2, 3}, keychain.legacyPassword);
        Assertions.assertNull(keychain.provisionedPassword);
    }

    @Test
    void rejectsConflictingProvisionedPasswordDuringCreation() {
        FakeKeychain keychain = new FakeKeychain();
        keychain.legacyPassword = new byte[] {1, 2, 3};
        keychain.provisionedPassword = new byte[] {4, 5, 6};
        byte[] generated = new byte[] {7, 8, 9};

        Assertions.assertThrows(IllegalStateException.class, () -> MacOSKeychain.addPassword(generated, keychain));
        Assertions.assertArrayEquals(new byte[3], generated);
        Assertions.assertArrayEquals(new byte[3], keychain.migrationPassword);
        Assertions.assertArrayEquals(new byte[] {1, 2, 3}, keychain.legacyPassword);
        Assertions.assertArrayEquals(new byte[] {4, 5, 6}, keychain.provisionedPassword);
    }

    private static class FakeKeychain implements MacOSKeychain.KeychainAccess {
        @Nullable
        private byte[] provisionedPassword;
        @Nullable
        private byte[] legacyPassword;
        @Nullable
        private byte[] concurrentPassword;
        @Nullable
        private byte[] migrationPassword;
        @Nullable
        private byte[] lastRead;
        private int legacyReads;
        private int legacyWrites;
        private int migrationAttempts;
        private boolean dataProtectionAvailable = true;
        private int legacyCreationStatus = MacOSKeychain.ERR_SEC_SUCCESS;
        private int migrationStatus = MacOSKeychain.ERR_SEC_SUCCESS;

        @Override
        @Nullable
        public byte[] read(boolean dataProtection) {
            if (dataProtection && !dataProtectionAvailable) {
                return null;
            }
            if (!dataProtection) {
                legacyReads++;
            }
            byte[] password = dataProtection ? provisionedPassword : legacyPassword;
            lastRead = password == null ? null : password.clone();
            return lastRead;
        }

        @Override
        public int add(@NotNull byte[] password, boolean dataProtection) {
            if (!dataProtection) {
                legacyWrites++;
                if (legacyCreationStatus != MacOSKeychain.ERR_SEC_SUCCESS) {
                    return legacyCreationStatus;
                }
                if (legacyPassword != null) {
                    return MacOSKeychain.ERR_SEC_DUPLICATE_ITEM;
                }
                legacyPassword = password.clone();
                return MacOSKeychain.ERR_SEC_SUCCESS;
            }
            migrationAttempts++;
            migrationPassword = password;
            if (!dataProtectionAvailable) {
                return MacOSKeychain.ERR_SEC_MISSING_ENTITLEMENT;
            }
            if (concurrentPassword != null) {
                provisionedPassword = concurrentPassword.clone();
                return MacOSKeychain.ERR_SEC_DUPLICATE_ITEM;
            }
            if (migrationStatus == MacOSKeychain.ERR_SEC_SUCCESS) {
                if (provisionedPassword != null) {
                    return MacOSKeychain.ERR_SEC_DUPLICATE_ITEM;
                }
                provisionedPassword = password.clone();
            }
            return migrationStatus;
        }
    }
}
