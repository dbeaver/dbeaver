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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.auth.DDSecretStorage;
import org.jkiss.dbeaver.model.secret.DBSSecretController;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Remembers the last account confirmed by a desktop session, independently of connection availability. */
public final class DBDamAccountIdHolder implements DBDamAccessListener {
    public record AccountState(@Nullable UUID accountId, boolean online) {
    }

    @FunctionalInterface
    public interface AccountStateListener {
        void accountStateChanged(@NotNull AccountState state);
    }

    private static final Log log = Log.getLog(DBDamAccountIdHolder.class);
    private static final String SECRET_ID = "datadam.desktop.last-account-id";
    private static final DBDamAccountIdHolder INSTANCE = new DBDamAccountIdHolder(DDSecretStorage.getInstance());

    private final DBSSecretController secrets;
    private final CopyOnWriteArrayList<AccountStateListener> listeners = new CopyOnWriteArrayList<>();
    private AccountState state = new AccountState(null, false);
    private boolean persisted;
    private boolean loaded;

    DBDamAccountIdHolder(@NotNull DBSSecretController secrets) {
        this.secrets = secrets;
    }

    @NotNull
    public static DBDamAccountIdHolder getInstance() {
        return INSTANCE;
    }

    @NotNull
    public synchronized AccountState getAccountState() {
        return state;
    }

    public void addListener(@NotNull AccountStateListener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NotNull AccountStateListener listener) {
        listeners.remove(listener);
    }

    public synchronized boolean isLoaded() {
        return loaded;
    }

    public void load() throws DBException {
        boolean changed;
        AccountState loaded;
        synchronized (this) {
            if (this.loaded) {
                return;
            }
            String saved = secrets.getPrivateSecretValue(SECRET_ID);
            try {
                loaded = new AccountState(saved == null ? null : UUID.fromString(saved), false);
                changed = !state.equals(loaded);
                state = loaded;
            } catch (IllegalArgumentException e) {
                throw new DBException("Invalid saved DataDam account ID", e);
            }
            persisted = true;
            this.loaded = true;
        }
        if (changed) {
            notifyListeners(loaded);
        }
    }

    public void accountChanged(@Nullable UUID confirmed) throws DBException {
        if (confirmed != null) {
            updateAccountState(new AccountState(confirmed, true));
            return;
        }
        AccountState updated;
        synchronized (this) {
            if (!state.online()) {
                return;
            }
            updated = new AccountState(state.accountId(), false);
            state = updated;
        }
        notifyListeners(updated);
    }

    @Override
    public void accessChanging() {
    }

    @Override
    public void accessChanged(@NotNull DBDamTokenManager.Status status) {
        if (status == DBDamTokenManager.Status.SIGNED_OUT) {
            try {
                signOut();
            } catch (DBException e) {
                log.warn("Cannot clear the last DataDam account after sign-out", e);
            }
        }
    }

    private void signOut() throws DBException {
        updateAccountState(new AccountState(null, false));
    }

    private void updateAccountState(@NotNull AccountState updated) throws DBException {
        boolean changed = false;
        try {
            synchronized (this) {
                changed = !state.equals(updated);
                boolean accountChanged = !Objects.equals(state.accountId(), updated.accountId());
                state = updated;
                if (!accountChanged && persisted) {
                    return;
                }
                // A session update or sign-out supersedes any pending initial load, even if saving fails.
                loaded = true;
                persisted = false;
                secrets.setPrivateSecretValue(SECRET_ID, updated.accountId() == null ? null : updated.accountId().toString());
                secrets.flushChanges();
                persisted = true;
            }
        } finally {
            // The in-memory account changes even if persistence fails.
            if (changed) {
                notifyListeners(updated);
            }
        }
    }

    private void notifyListeners(@NotNull AccountState state) {
        for (AccountStateListener listener : listeners) {
            try {
                listener.accountStateChanged(state);
            } catch (RuntimeException e) {
                log.warn("DataDam account listener failed", e);
            }
        }
    }
}
