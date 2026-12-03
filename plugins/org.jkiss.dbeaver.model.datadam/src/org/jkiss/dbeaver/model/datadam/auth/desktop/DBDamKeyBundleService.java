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

import com.dbeaver.datadam.dam.remote.api.model.DDGatewayCryptoState;
import com.dbeaver.datadam.dam.remote.api.service.web.DDGatewayKeyService;
import com.dbeaver.messaging.rpc.MessagingRpcException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.auth.DDCryptoState;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyStore;
import org.jkiss.dbeaver.model.datadam.auth.DDSecretStorage;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamAccountIdHolder.AccountState;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamAccountIdHolder.AccountStateListener;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class DBDamKeyBundleService implements AccountStateListener {
    public enum Status {
        UNLOADED, NO_BUNDLE, ACCOUNT_UNKNOWN, MATCHES_ACCOUNT_ONLINE, MATCHES_ACCOUNT_OFFLINE, OTHER_ACCOUNT;

        public boolean matchesAccount() {
            return this == MATCHES_ACCOUNT_ONLINE || this == MATCHES_ACCOUNT_OFFLINE;
        }
    }

    public record BundleState(@NotNull Status status, @Nullable DDKeyBundle bundle) {
    }

    private static final Log log = Log.getLog(DBDamKeyBundleService.class);
    private static final DBDamKeyBundleService INSTANCE = new DBDamKeyBundleService(new DDKeyStore(DDSecretStorage.getInstance()));

    private final DDKeyStore store;
    private AccountState accountState = new AccountState(null, false);
    private final Object storeLock = new Object();
    private final CopyOnWriteArrayList<Consumer<Status>> listeners = new CopyOnWriteArrayList<>();
    @Nullable
    private DDKeyBundle bundle;
    private boolean loaded;

    public DBDamKeyBundleService(@NotNull DDKeyStore store) {
        this.store = store;
    }

    @Override
    public void accountStateChanged(@NotNull AccountState state) {
        boolean changed;
        synchronized (storeLock) {
            changed = !accountState.equals(state);
            accountState = state;
        }
        if (changed) {
            notifyListeners();
        }
    }

    @NotNull
    public static DBDamKeyBundleService getInstance() {
        return INSTANCE;
    }

    public void addListener(@NotNull Consumer<Status> listener) {
        listeners.add(listener);
    }

    public void removeListener(@NotNull Consumer<Status> listener) {
        listeners.remove(listener);
    }

    public void load() throws DBException {
        boolean changed;
        synchronized (storeLock) {
            DDKeyBundle saved = store.loadBundle();
            changed = !loaded || !Objects.equals(bundle, saved);
            bundle = saved;
            loaded = true;
        }
        if (changed) {
            notifyListeners();
        }
    }

    @NotNull
    public Status getStatus() {
        return getBundle().status();
    }

    @NotNull
    public BundleState getBundle() {
        synchronized (storeLock) {
            return new BundleState(status(), bundle);
        }
    }

    public void save(@NotNull DDKeyBundle replacement) throws DBException {
        boolean changed;
        synchronized (storeLock) {
            store.saveBundle(replacement);
            changed = !loaded || !Objects.equals(bundle, replacement);
            bundle = replacement;
            loaded = true;
        }
        if (changed) {
            notifyListeners();
        }
    }

    public void forget() throws DBException {
        boolean changed;
        synchronized (storeLock) {
            store.clearBundle();
            changed = !loaded || bundle != null;
            bundle = null;
            loaded = true;
        }
        if (changed) {
            notifyListeners();
        }
    }

    @NotNull
    public DDKeyBundle prepareKeyImport(@NotNull String recoveryPhrase) throws DBException {
        UUID accountId;
        synchronized (storeLock) {
            if (!loaded) {
                throw new DBException("DataDam local keys have not been loaded");
            }
            accountId = accountState.online() ? accountState.accountId() : null;
        }
        if (accountId == null) {
            throw new DBException("Connect to DataDam before importing keys");
        }
        DDGatewayCryptoState remote = getCryptoState();
        if (!accountId.equals(remote.accountId())) {
            throw new DBException("DataDam account changed during key import");
        }
        DDKeyBundle prepared = DDKeyStore.unpack(new DDCryptoState(
            remote.accountId(), remote.cryptoConfigured(), remote.encryptedBundle(), remote.generation(),
            remote.salt(), remote.iterations(), remote.apiKeyId()), recoveryPhrase);
        synchronized (storeLock) {
            if (!accountState.online() || !accountId.equals(accountState.accountId())) {
                throw new DBException("DataDam account changed during key import");
            }
        }
        return prepared;
    }

    public boolean validateProjectKeysMatchesServer() throws DBException {
        BundleState original = getBundle();
        if (original.status() != Status.MATCHES_ACCOUNT_ONLINE) {
            return false;
        }
        DDGatewayCryptoState remote = getCryptoState();
        return original.equals(getBundle()) && remote.cryptoConfigured()
            && original.bundle().accountId().equals(remote.accountId())
            && Objects.equals(original.bundle().apiKeyId(), remote.apiKeyId());
    }

    public void importKeys(@NotNull String recoveryPhrase) throws DBException {
        DDKeyBundle prepared = prepareKeyImport(recoveryPhrase);
        boolean changed;
        synchronized (storeLock) {
            if (!accountState.online() || !prepared.accountId().equals(accountState.accountId())
                || bundle != null && !sameKeys(bundle, prepared)) {
                throw new DBException("DataDam account or encryption key changed during import");
            }
            store.saveBundle(prepared);
            changed = !loaded || !Objects.equals(bundle, prepared);
            bundle = prepared;
            loaded = true;
        }
        if (changed) {
            notifyListeners();
        }
    }

    @FunctionalInterface
    public interface ProjectCleanup {
        void run() throws DBException;
    }

    public void recoverProjectKeys(
        @NotNull DDKeyBundle expected, @Nullable DDKeyBundle replacement, @NotNull ProjectCleanup cleanup
    ) throws DBException {
        boolean changed;
        synchronized (storeLock) {
            requireRecoveryKeys(expected, replacement);
            cleanup.run();
            requireRecoveryKeys(expected, replacement);
            if (replacement == null) {
                store.clearBundle();
            } else {
                store.saveBundle(replacement);
            }
            changed = !loaded || !Objects.equals(bundle, replacement);
            bundle = replacement;
            loaded = true;
        }
        if (changed) {
            notifyListeners();
        }
    }

    private void requireRecoveryKeys(@NotNull DDKeyBundle expected, @Nullable DDKeyBundle replacement) throws DBException {
        if (!status().matchesAccount() || !expected.equals(bundle)
            || replacement != null && !accountState.online()
            || replacement != null && !expected.accountId().equals(replacement.accountId())) {
            throw new DBException("DataDam account or encryption key changed during import");
        }
    }

    private boolean sameKeys(@NotNull DDKeyBundle left, @NotNull DDKeyBundle right) {
        return left.accountId().equals(right.accountId())
            && Objects.equals(left.apiKeyId(), right.apiKeyId())
            && left.signingKey().equals(right.signingKey()) && left.dataKey().equals(right.dataKey());
    }

    @NotNull
    private DDGatewayCryptoState getCryptoState() throws DBException {
        try {
            DDGatewayCryptoState remote = DBDamSessionService.getInstance().getRpc()
                .proxy(DDGatewayKeyService.SERVICE_ID, DDGatewayKeyService.class).getCryptoState();
            if (remote == null) {
                throw new DBException("Invalid DataDam encryption key status");
            }
            return remote;
        } catch (MessagingRpcException e) {
            throw new DBException("Could not read DataDam encryption key status", e);
        }
    }

    @NotNull
    private Status status() {
        return !loaded ? Status.UNLOADED : bundle == null ? Status.NO_BUNDLE
            : accountState.accountId() == null ? Status.ACCOUNT_UNKNOWN
                : !accountState.accountId().equals(bundle.accountId()) ? Status.OTHER_ACCOUNT
                    : accountState.online() ? Status.MATCHES_ACCOUNT_ONLINE : Status.MATCHES_ACCOUNT_OFFLINE;
    }

    private void notifyListeners() {
        Status status = getStatus();
        for (Consumer<Status> listener : listeners) {
            try {
                listener.accept(status);
            } catch (RuntimeException e) {
                log.warn("DataDam key bundle listener failed", e);
            }
        }
    }
}
