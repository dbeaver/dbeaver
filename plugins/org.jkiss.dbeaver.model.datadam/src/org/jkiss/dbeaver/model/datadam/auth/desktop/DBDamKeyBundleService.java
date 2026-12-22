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
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class DBDamKeyBundleService implements DBDamAccessListener {
    public enum Status { UNLOADED, NO_BUNDLE, ACCOUNT_UNKNOWN, MATCHES_SESSION, OTHER_ACCOUNT }

    public record BundleState(@NotNull Status status, @Nullable DDKeyBundle bundle) {
    }

    private static final Log log = Log.getLog(DBDamKeyBundleService.class);
    private static final DBDamKeyBundleService INSTANCE = new DBDamKeyBundleService(new DDKeyStore(DDSecretStorage.getInstance()));

    private final DDKeyStore store;
    private final DBDamAccountIdHolder accountHolder;
    private final Object storeLock = new Object();
    private final CopyOnWriteArrayList<Consumer<Status>> listeners = new CopyOnWriteArrayList<>();
    @Nullable
    private DDKeyBundle bundle;
    private boolean loaded;
    private boolean recoveryInProgress;

    public DBDamKeyBundleService(@NotNull DDKeyStore store) {
        this(store, new DBDamAccountIdHolder(DDSecretStorage.getInstance()));
    }

    public DBDamKeyBundleService(@NotNull DDKeyStore store, @NotNull DBDamAccountIdHolder accountHolder) {
        this.store = store;
        this.accountHolder = accountHolder;
    }

    public boolean isAccountLoaded() {
        return accountHolder.isLoaded();
    }

    @Nullable
    public UUID getAccountId() {
        return accountHolder.getAccountId();
    }

    public void loadAccount() throws DBException {
        UUID previous = accountHolder.getAccountId();
        try {
            accountHolder.load();
        } finally {
            notifyIfAccountChanged(previous);
        }
    }

    public void accountChanged(@NotNull UUID accountId) throws DBException {
        updateAccountId(accountId);
    }

    @Override
    public void accessChanging() {
    }

    @Override
    public void accessChanged(@NotNull DBDamTokenManager.Status status) {
        if (status == DBDamTokenManager.Status.SIGNED_OUT) {
            try {
                updateAccountId(null);
            } catch (DBException e) {
                log.warn("Cannot clear the last DataDam account after sign-out", e);
            }
        }
    }

    private void updateAccountId(@Nullable UUID updated) throws DBException {
        UUID previous = accountHolder.getAccountId();
        try {
            accountHolder.setAccountId(updated);
        } finally {
            notifyIfAccountChanged(previous);
        }
    }

    private void notifyIfAccountChanged(@Nullable UUID previous) {
        if (!Objects.equals(previous, accountHolder.getAccountId())) {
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
            requireNoRecovery();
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
            requireNoRecovery();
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
            requireNoRecovery();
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
            accountId = accountHolder.getAccountId();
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
            if (!accountId.equals(accountHolder.getAccountId())) {
                throw new DBException("DataDam account changed during key import");
            }
        }
        return prepared;
    }

    public boolean validateProjectKeysMatchesServer() throws DBException {
        BundleState original = getBundle();
        if (original.status() != Status.MATCHES_SESSION) {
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
            requireNoRecovery();
            if (!prepared.accountId().equals(accountHolder.getAccountId())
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
            requireNoRecovery();
            requireRecoveryKeys(expected, replacement);
            recoveryInProgress = true;
        }
        try {
            cleanup.run();
            synchronized (storeLock) {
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
        } finally {
            synchronized (storeLock) {
                recoveryInProgress = false;
            }
        }
        if (changed) {
            notifyListeners();
        }
    }

    private void requireNoRecovery() throws DBException {
        if (recoveryInProgress) {
            throw new DBException("DataDam project key recovery is in progress");
        }
    }

    private void requireRecoveryKeys(@NotNull DDKeyBundle expected, @Nullable DDKeyBundle replacement) throws DBException {
        if (status() != Status.MATCHES_SESSION || !expected.equals(bundle)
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
        UUID accountId = accountHolder.getAccountId();
        return !loaded ? Status.UNLOADED : bundle == null ? Status.NO_BUNDLE
            : accountId == null ? Status.ACCOUNT_UNKNOWN
                : accountId.equals(bundle.accountId()) ? Status.MATCHES_SESSION : Status.OTHER_ACCOUNT;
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
