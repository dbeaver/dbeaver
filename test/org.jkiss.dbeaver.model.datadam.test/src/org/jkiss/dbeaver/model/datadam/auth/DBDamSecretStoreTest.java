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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

class DBDamSecretStoreTest {
    private static final DDRemoteDamHandshakeRequest HELLO = new DDRemoteDamHandshakeRequest(
        "deployment", "instance", "workspace", "original", "DBeaver", "1.0");

    @NotNull
    private static String token(@NotNull String user) {
        String claims = "{\"iss\":\"https://sso.example.test\",\"source\":\"desktop\",\"sub\":\"" + user + "\"}";
        return "e30." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".AA";
    }

    @Test
    void newDamSurvivesRestartWithoutChangingOtherUsersOrTheOriginalSecret() throws DBException {
        var storage = Mockito.mock(DDSecretStorage.class);
        var entries = new HashMap<String, String>();
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenAnswer(call -> entries.get(call.getArgument(0) + "." + call.getArgument(1)));
        Mockito.doAnswer(call -> {
            entries.put(call.getArgument(0) + "." + call.getArgument(1), call.getArgument(2));
            return null;
        }).when(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
        var store = new DBDamSecretStore(storage);
        var original = store.getRegistration(HELLO, token("one"), false);
        var registered = store.getRegistration(HELLO, token("one"), true);
        Assertions.assertNotEquals(original.request().clientDamId(), registered.request().clientDamId());
        Assertions.assertNotEquals(original.damSecret(), registered.damSecret());
        Assertions.assertEquals(HELLO.workspaceId(), registered.request().workspaceId());
        Assertions.assertEquals(HELLO.appDeploymentId(), registered.request().appDeploymentId());
        var reopened = new DBDamSecretStore(storage);
        Assertions.assertEquals(registered, reopened.getRegistration(HELLO, token("one"), false));
        Assertions.assertEquals(original, reopened.getRegistration(HELLO, token("two"), false));
        Assertions.assertEquals(3, entries.size());
    }

    @Test
    void cannotSwitchRegistrationIfANewSecretCannotBeReadBack() throws DBException {
        var storage = Mockito.mock(DDSecretStorage.class);
        var store = new DBDamSecretStore(storage);
        Assertions.assertThrows(DBException.class, () -> store.getRegistration(HELLO, token("one"), true));
        Mockito.verify(storage, Mockito.never()).setEncryptedSecretValue(
            Mockito.anyString(), Mockito.eq(HELLO.clientDamId()), Mockito.anyString());
    }

    @Test
    void reusesTheStoredSecretOnlyForTheSameClientDamId() throws DBException {
        var storage = Mockito.mock(DDSecretStorage.class);
        var entries = new HashMap<String, String>();
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenAnswer(call -> entries.get(call.getArgument(1)));
        Mockito.doAnswer(call -> {
            entries.put(call.getArgument(1), call.getArgument(2));
            return null;
        }).when(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());

        String first = new DBDamSecretStore(storage).getOrCreate("client-one");
        var reopened = new DBDamSecretStore(storage);
        Assertions.assertEquals(first, reopened.getOrCreate("client-one"));
        Assertions.assertNotEquals(first, reopened.getOrCreate("client-two"));
        Assertions.assertEquals(32, Base64.getUrlDecoder().decode(first).length);
        Mockito.verify(storage, Mockito.times(2)).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void doesNotOverwriteAnUnreadableOrInvalidSecret() throws DBException {
        var storage = Mockito.mock(DDSecretStorage.class);
        var failure = new DBException("Secure storage is locked");
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString()))
            .thenThrow(failure).thenReturn("A".repeat(42) + "B");
        var store = new DBDamSecretStore(storage);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one")));
        Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one"));
        Mockito.verify(storage, Mockito.never()).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }

    @Test
    void rejectsAnOversizedClientDamIdBeforeAccessingStorage() {
        var storage = Mockito.mock(DDSecretStorage.class);
        var store = new DBDamSecretStore(storage);
        String tooLong = "a".repeat(DDRemoteDamHandshakeRequest.MAX_CLIENT_DAM_ID_LENGTH + 1);

        Assertions.assertThrows(DBException.class, () -> store.getOrCreate(tooLong));
        Mockito.verifyNoInteractions(storage);
    }

    @Test
    void returnsTheSecretOnlyAfterSecureStorageFlushes() throws DBException {
        var storage = Mockito.mock(DDSecretStorage.class);
        var entry = new AtomicReference<String>();
        var failure = new DBException("Secure storage could not be saved");
        Mockito.when(storage.getEncryptedSecretValue(Mockito.anyString(), Mockito.anyString())).thenAnswer(call -> entry.get());
        Mockito.doThrow(failure).doNothing().when(storage).flushChanges();
        Mockito.doAnswer(call -> {
            entry.set(call.getArgument(2));
            return null;
        }).when(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
        var store = new DBDamSecretStore(storage);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> store.getOrCreate("client-one")));
        store.getOrCreate("client-one");
        Mockito.verify(storage, Mockito.times(2)).flushChanges();
        Mockito.verify(storage).setEncryptedSecretValue(Mockito.anyString(), Mockito.anyString(), Mockito.anyString());
    }
}
