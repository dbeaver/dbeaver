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

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyStore;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DBDamKeyBundleServiceTest {
    @Test
    void keyStateCanBeReadWhileProjectCleanupWaitsForUi() throws Exception {
        UUID accountId = UUID.randomUUID();
        DDKeyBundle expected = new DDKeyBundle(accountId, "signing", "data", 1, UUID.randomUUID());
        DDKeyStore store = Mockito.mock(DDKeyStore.class);
        Mockito.when(store.loadBundle()).thenReturn(expected);
        DBDamAccountIdHolder accountHolder = Mockito.mock(DBDamAccountIdHolder.class);
        Mockito.when(accountHolder.getAccountId()).thenReturn(accountId);
        DBDamKeyBundleService keys = new DBDamKeyBundleService(store, accountHolder);
        keys.load();

        CountDownLatch cleanupStarted = new CountDownLatch(1);
        CountDownLatch continueCleanup = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var recovery = executor.submit(() -> {
                keys.recoverProjectKeys(expected, null, () -> {
                    cleanupStarted.countDown();
                    try {
                        if (!continueCleanup.await(3, TimeUnit.SECONDS)) {
                            throw new DBException("Timed out waiting to finish project cleanup");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new DBException("Project cleanup was interrupted", e);
                    }
                });
                return null;
            });
            assertTrue(cleanupStarted.await(2, TimeUnit.SECONDS));
            try {
                var read = executor.submit(keys::getBundle);
                assertEquals(expected, read.get(1, TimeUnit.SECONDS).bundle());
                var mutation = executor.submit(() -> assertThrows(DBException.class, keys::forget));
                mutation.get(1, TimeUnit.SECONDS);
                Mockito.verify(store, Mockito.never()).clearBundle();
            } finally {
                continueCleanup.countDown();
            }
            recovery.get(2, TimeUnit.SECONDS);
        }
        assertEquals(DBDamKeyBundleService.Status.NO_BUNDLE, keys.getStatus());
        Mockito.verify(store).clearBundle();
    }
}
