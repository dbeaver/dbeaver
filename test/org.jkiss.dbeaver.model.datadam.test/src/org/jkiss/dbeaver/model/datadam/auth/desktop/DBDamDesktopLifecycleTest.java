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
package org.jkiss.dbeaver.model.datadam.auth.desktop;

import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannel;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyStore;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.secret.DBSSecretController;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DBDamDesktopLifecycleTest {
    @Test
    void accountChangesNotifyKeyBundleListeners() throws Exception {
        UUID accountId = UUID.randomUUID();
        DBSSecretController secrets = Mockito.mock(DBSSecretController.class);
        Mockito.when(secrets.getPrivateSecretValue(Mockito.anyString())).thenReturn(accountId.toString());
        DDKeyStore store = Mockito.mock(DDKeyStore.class);
        Mockito.when(store.loadBundle()).thenReturn(new DDKeyBundle(accountId, "signing", "data", 1, UUID.randomUUID()));
        DBDamKeyBundleService keys = new DBDamKeyBundleService(store, new DBDamAccountIdHolder(secrets));
        List<DBDamKeyBundleService.Status> changes = new ArrayList<>();
        keys.addListener(changes::add);

        keys.load();
        keys.loadAccount();
        keys.accountChanged(UUID.randomUUID());
        keys.accessChanged(DBDamTokenManager.Status.SIGNED_OUT);

        assertEquals(List.of(DBDamKeyBundleService.Status.ACCOUNT_UNKNOWN,
            DBDamKeyBundleService.Status.MATCHES_SESSION, DBDamKeyBundleService.Status.OTHER_ACCOUNT,
            DBDamKeyBundleService.Status.ACCOUNT_UNKNOWN), changes);
    }

    @Test
    void retriesLoadingLocalKeysAfterStartupFailure() throws Exception {
        DDKeyStore store = Mockito.mock(DDKeyStore.class);
        DDKeyBundle bundle = new DDKeyBundle(UUID.randomUUID(), "signing", "data", 1, UUID.randomUUID());
        Mockito.when(store.loadBundle()).thenThrow(new DBException("Temporary storage failure"))
            .thenThrow(new DBException("Temporary storage failure")).thenReturn(bundle);
        DBDamAccountIdHolder accountHolder = Mockito.mock(DBDamAccountIdHolder.class);
        DBDamKeyBundleService keys = new DBDamKeyBundleService(store, accountHolder);
        CountDownLatch loaded = new CountDownLatch(1);
        keys.addListener(status -> {
            if (status == DBDamKeyBundleService.Status.ACCOUNT_UNKNOWN) {
                loaded.countDown();
            }
        });
        DBDamSessionService session = Mockito.mock(DBDamSessionService.class);
        DDRemoteDamChannel channel = Mockito.mock(DDRemoteDamChannel.class);
        Mockito.when(session.getChannel()).thenReturn(channel);
        Mockito.when(channel.observeState(Mockito.any())).thenReturn(() -> {});

        try (var lifecycle = new DBDamDesktopLifecycle(Mockito.mock(DBDamTokenManager.class), keys,
            () -> session, URI.create("https://storage.example.invalid"), 10)) {
            lifecycle.start();
            assertTrue(loaded.await(3, TimeUnit.SECONDS));
            assertEquals(bundle, keys.getBundle().bundle());
            Mockito.verify(store, Mockito.times(3)).loadBundle();
        }
    }
}
