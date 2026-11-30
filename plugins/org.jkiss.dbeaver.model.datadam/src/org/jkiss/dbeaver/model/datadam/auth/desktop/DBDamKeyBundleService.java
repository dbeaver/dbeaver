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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class DBDamKeyBundleService {
    public enum Status { UNLOADED, NO_BUNDLE, SESSION_UNAVAILABLE, MATCHES_SESSION, OTHER_ACCOUNT }

    public record BundleState(@NotNull Status status, @Nullable DDKeyBundle bundle, @Nullable UUID sessionAccountId) {
    }

    private static final Log log = Log.getLog(DBDamKeyBundleService.class);
    private static final DBDamKeyBundleService INSTANCE = new DBDamKeyBundleService(new DDKeyStore(DDSecretStorage.getInstance()));

    private final DDKeyStore store;
    private final Object storeLock = new Object();
    private final CopyOnWriteArrayList<Consumer<Status>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicReference<BundleState> state = new AtomicReference<>(new BundleState(Status.UNLOADED, null, null));

    public DBDamKeyBundleService(@NotNull DDKeyStore store) {
        this.store = store;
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
            BundleState previous = state.getAndUpdate(current -> snapshot(true, saved, current.sessionAccountId()));
            changed = previous.status() == Status.UNLOADED || !Objects.equals(previous.bundle(), saved);
        }
        if (changed) {
            notifyListeners();
        }
    }

    @NotNull
    public Status getStatus() {
        return state.get().status();
    }

    @NotNull
    public BundleState getBundle() {
        return state.get();
    }

    public void save(@NotNull DDKeyBundle replacement) throws DBException {
        synchronized (storeLock) {
            store.saveBundle(replacement);
            state.updateAndGet(current -> snapshot(true, replacement, current.sessionAccountId()));
        }
        notifyListeners();
    }

    public void forget() throws DBException {
        synchronized (storeLock) {
            store.clearBundle();
            state.updateAndGet(current -> snapshot(true, null, current.sessionAccountId()));
        }
        notifyListeners();
    }

    public void setSessionAccountId(@Nullable UUID accountId) {
        BundleState previous;
        synchronized (storeLock) {
            previous = state.getAndUpdate(current -> Objects.equals(current.sessionAccountId(), accountId)
                ? current : snapshot(current.status() != Status.UNLOADED, current.bundle(), accountId));
        }
        if (!Objects.equals(previous.sessionAccountId(), accountId)) {
            notifyListeners();
        }
    }

    @NotNull
    public DDKeyBundle prepareKeyImport(@NotNull String recoveryPhrase) throws DBException {
        BundleState current = state.get();
        if (current.status() == Status.UNLOADED) {
            throw new DBException("DataDam local keys have not been loaded");
        }
        UUID accountId = current.sessionAccountId();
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
        if (!accountId.equals(state.get().sessionAccountId())) {
            throw new DBException("DataDam account changed during key import");
        }
        return prepared;
    }

    public boolean validateProjectKeysMatchesServer() throws DBException {
        BundleState original = state.get();
        if (original.status() != Status.MATCHES_SESSION) {
            return false;
        }
        DDGatewayCryptoState remote = getCryptoState();
        return original.equals(state.get()) && remote.cryptoConfigured()
            && original.bundle().accountId().equals(remote.accountId())
            && Objects.equals(original.bundle().apiKeyId(), remote.apiKeyId());
    }

    public void importKeys(@NotNull String recoveryPhrase) throws DBException {
        DDKeyBundle prepared = prepareKeyImport(recoveryPhrase);
        synchronized (storeLock) {
            BundleState current = state.get();
            if (!prepared.accountId().equals(current.sessionAccountId())
                || current.bundle() != null && !sameKeys(current.bundle(), prepared)) {
                throw new DBException("DataDam account or encryption key changed during import");
            }
            store.saveBundle(prepared);
            state.set(snapshot(true, prepared, current.sessionAccountId()));
        }
        notifyListeners();
    }

    @FunctionalInterface
    public interface ProjectCleanup {
        void run() throws DBException;
    }

    public void recoverProjectKeys(
        @NotNull DDKeyBundle expected, @Nullable DDKeyBundle replacement, @NotNull ProjectCleanup cleanup
    ) throws DBException {
        synchronized (storeLock) {
            requireRecoveryKeys(expected, replacement);
            cleanup.run();
            requireRecoveryKeys(expected, replacement);
            if (replacement == null) {
                store.clearBundle();
            } else {
                store.saveBundle(replacement);
            }
            state.set(snapshot(true, replacement, state.get().sessionAccountId()));
        }
        notifyListeners();
    }

    private void requireRecoveryKeys(@NotNull DDKeyBundle expected, @Nullable DDKeyBundle replacement) throws DBException {
        BundleState current = state.get();
        if (current.status() != Status.MATCHES_SESSION || !expected.equals(current.bundle())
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
    private BundleState snapshot(boolean loaded, @Nullable DDKeyBundle bundle, @Nullable UUID accountId) {
        Status status = !loaded ? Status.UNLOADED : bundle == null ? Status.NO_BUNDLE
            : accountId == null ? Status.SESSION_UNAVAILABLE
                : accountId.equals(bundle.accountId()) ? Status.MATCHES_SESSION : Status.OTHER_ACCOUNT;
        return new BundleState(status, bundle, accountId);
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
