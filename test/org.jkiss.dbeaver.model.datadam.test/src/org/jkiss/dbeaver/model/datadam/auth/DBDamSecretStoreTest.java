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
package org.jkiss.dbeaver.model.datadam.auth;

import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeRequest;
import org.jkiss.dbeaver.DBException;
import org.jkiss.utils.SecurityUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

class DBDamSecretStoreTest {
    @TempDir
    Path directory;

    private final DDSecretStorage sharedStorage = Mockito.mock(DDSecretStorage.class);
    private final DDSecretStorage storage = Mockito.mock(DDSecretStorage.class);
    private DBDamSecretStore store;

    @BeforeEach
    void setUp() {
        Mockito.when(sharedStorage.forFile(Mockito.any(Path.class))).thenReturn(storage);
        store = new DBDamSecretStore(sharedStorage, directory);
    }

    @Test
    void reusesTheStoredSecretOnlyForTheSameClientDamId() throws DBException {
        var entries = new HashMap<String, String>();
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenAnswer(call -> entries.get(call.getArgument(1)));
        Mockito.doAnswer(call -> {
            entries.put(call.getArgument(1), call.getArgument(2));
            return null;
        }).when(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());

        String first = store.getOrCreate("client-one");
        var reopened = new DBDamSecretStore(sharedStorage, directory);
        Assertions.assertEquals(first, reopened.getOrCreate("client-one"));
        Assertions.assertNotEquals(first, reopened.getOrCreate("client-two"));
        Assertions.assertEquals(32, Base64.getUrlDecoder().decode(first).length);
        Mockito.verify(sharedStorage, Mockito.times(2))
            .forFile(directory.resolve(SecurityUtils.sha256Hex("client-one")));
        Mockito.verify(sharedStorage).forFile(directory.resolve(SecurityUtils.sha256Hex("client-two")));
        Mockito.verify(sharedStorage, Mockito.times(2))
            .getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString());
        Mockito.verify(storage, Mockito.times(2)).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void copiesTheExistingSecretWithoutWritingToSharedStorage() throws DBException {
        String secret = "A".repeat(43);
        String key = "datadam.desktop.dam-secret";
        Mockito.when(sharedStorage.getEncryptedSecretValue(key, "client-one")).thenReturn(secret);

        Assertions.assertEquals(secret, store.getOrCreate("client-one"));
        Mockito.verify(storage).setEncryptedSecretValue(key, "client-one", secret);
        Mockito.verify(storage).flushChanges();
        Mockito.verify(sharedStorage, Mockito.never())
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
        Mockito.verify(sharedStorage, Mockito.never()).flushChanges();
    }

    @Test
    void doesNotOverwriteAnUnreadableOrInvalidSecret() throws DBException {
        var failure = new DBException("Secure storage is locked");
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenThrow(failure).thenReturn("A".repeat(42) + "B");

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one")));
        Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one"));
        Mockito.verify(sharedStorage, Mockito.never())
            .getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString());
        Mockito.verify(storage, Mockito.never())
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void doesNotGenerateASecretWhenMigrationFails() throws DBException {
        Mockito.when(sharedStorage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenThrow(new DBException("Secure storage is locked")).thenReturn("invalid");

        Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one"));
        Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one"));
        Mockito.verify(storage, Mockito.never())
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void retriesAfterFailedEncryptionLeavesTheStoreEmpty() throws DBException, IOException {
        Mockito.doThrow(new DBException("Encryption failed")).doNothing().when(storage)
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());

        Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one"));
        Files.createFile(directory.resolve(SecurityUtils.sha256Hex("client-one")));

        var restarted = new DBDamSecretStore(sharedStorage, directory);
        String secret = restarted.getOrCreate("client-one");
        Mockito.verify(storage)
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.eq("client-one"), Mockito.eq(secret));
        Mockito.verify(storage).flushChanges();
    }

    @Test
    void rejectsAnOversizedClientDamIdBeforeAccessingStorage() {
        String tooLong = "a".repeat(DDRemoteDamHandshakeRequest.MAX_CLIENT_DAM_ID_LENGTH + 1);

        Assertions.assertThrows(DBException.class, () -> store.getOrCreate(tooLong));
        Mockito.verifyNoInteractions(sharedStorage, storage);
    }

    @Test
    void returnsTheSecretOnlyAfterSecureStorageFlushes() throws DBException {
        var entry = new AtomicReference<String>();
        var failure = new DBException("Secure storage could not be saved");
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString())).thenAnswer(call -> entry.get());
        Mockito.doThrow(failure).doNothing().when(storage).flushChanges();
        Mockito.doAnswer(call -> {
            entry.set(call.getArgument(2));
            return null;
        }).when(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one")));
        store.getOrCreate("client-one");
        Mockito.verify(storage, Mockito.times(2)).flushChanges();
        Mockito.verify(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }
}
