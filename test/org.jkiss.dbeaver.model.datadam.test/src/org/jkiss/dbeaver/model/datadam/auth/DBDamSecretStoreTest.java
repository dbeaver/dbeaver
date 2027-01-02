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
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.utils.SecurityUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

class DBDamSecretStoreTest {
    private static final DDRemoteDamHandshakeRequest HELLO = new DDRemoteDamHandshakeRequest(
        "deployment", "instance", "workspace", "original", "DBeaver", "1.0");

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

    @NotNull
    private static String token(@NotNull String user) {
        String claims = "{\"iss\":\"https://sso.example.test\",\"source\":\"desktop\",\"sub\":\"" + user + "\"}";
        return "e30." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".AA";
    }

    @NotNull
    private static Map<String, String> mockEntries(@NotNull DDSecretStorage storage) throws DBException {
        var entries = new HashMap<String, String>();
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenAnswer(call -> entries.get(call.getArgument(0) + "." + call.getArgument(1)));
        Mockito.doAnswer(call -> {
            entries.put(call.getArgument(0) + "." + call.getArgument(1), call.getArgument(2));
            return null;
        }).when(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
        return entries;
    }

    @Test
    void newDamSurvivesRestartWithoutChangingOtherUsersOrTheOriginalSecret() throws DBException {
        var registrations = mockEntries(sharedStorage);
        var secrets = mockEntries(storage);
        var original = store.getRegistration(HELLO, token("one"), false);
        var registered = store.getRegistration(HELLO, token("one"), true);
        Assertions.assertNotEquals(original.request().clientDamId(), registered.request().clientDamId());
        Assertions.assertNotEquals(original.damSecret(), registered.damSecret());
        Assertions.assertEquals(HELLO.workspaceId(), registered.request().workspaceId());
        Assertions.assertEquals(HELLO.appDeploymentId(), registered.request().appDeploymentId());
        var reopened = new DBDamSecretStore(sharedStorage, directory);
        Assertions.assertEquals(registered, reopened.getRegistration(HELLO, token("one"), false));
        Assertions.assertEquals(original, reopened.getRegistration(HELLO, token("two"), false));
        Assertions.assertEquals(1, registrations.size());
        Assertions.assertEquals(2, secrets.size());
    }

    @Test
    void cannotSwitchRegistrationIfANewSecretCannotBeReadBack() throws DBException {
        Assertions.assertThrows(DBException.class, () -> store.getRegistration(HELLO, token("one"), true));
        Mockito.verify(sharedStorage, Mockito.never())
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void reusesTheStoredSecretOnlyForTheSameClientDamId() throws DBException {
        mockEntries(storage);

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
        Mockito.when(sharedStorage.getEncryptedSecretValue(key, HELLO.clientDamId())).thenReturn(secret);
        mockEntries(storage);

        var registration = store.getRegistration(HELLO, token("one"), false);
        Assertions.assertEquals(HELLO, registration.request());
        Assertions.assertEquals(secret, registration.damSecret().value());
        Mockito.verify(storage).setEncryptedSecretValue(key, HELLO.clientDamId(), secret);
        Mockito.verify(storage).flushChanges();
        Mockito.verify(sharedStorage, Mockito.never())
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
        Mockito.verify(sharedStorage, Mockito.never()).flushChanges();
    }

    @Test
    void migratesTheSecretForThePreviouslySelectedRegistration() throws DBException {
        String savedId = UUID.randomUUID().toString();
        String secret = "A".repeat(43);
        Mockito.when(sharedStorage.getEncryptedSecretValue(
            Mockito.startsWith("datadam.desktop.dam-registration."), Mockito.eq(HELLO.clientDamId()))).thenReturn(savedId);
        Mockito.when(sharedStorage.getEncryptedSecretValue("datadam.desktop.dam-secret", savedId)).thenReturn(secret);
        mockEntries(storage);

        var registration = store.getRegistration(HELLO, token("one"), false);
        Assertions.assertEquals(savedId, registration.request().clientDamId());
        Assertions.assertEquals(secret, registration.damSecret().value());
        Mockito.verify(sharedStorage).forFile(directory.resolve(SecurityUtils.sha256Hex(savedId)));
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
        Mockito.doThrow(new DBException("Encryption failed")).when(storage)
            .setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());

        Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one"));
        Files.createFile(directory.resolve(SecurityUtils.sha256Hex("client-one")));

        mockEntries(storage);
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
        mockEntries(storage);
        var failure = new DBException("Secure storage could not be saved");
        Mockito.doThrow(failure).doNothing().when(storage).flushChanges();

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one")));
        store.getOrCreate("client-one");
        Mockito.verify(storage, Mockito.times(2)).flushChanges();
        Mockito.verify(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }
}
