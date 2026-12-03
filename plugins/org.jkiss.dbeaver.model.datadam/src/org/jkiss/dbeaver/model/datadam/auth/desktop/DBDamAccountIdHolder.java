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

import java.util.UUID;

/** Remembers the last account confirmed by a desktop session, independently of connection availability. */
public final class DBDamAccountIdHolder implements DBDamAccessListener {
    private static final Log log = Log.getLog(DBDamAccountIdHolder.class);
    private static final String SECRET_ID = "datadam.desktop.last-account-id";
    private static final DBDamAccountIdHolder INSTANCE = new DBDamAccountIdHolder(DDSecretStorage.getInstance());

    private final DBSSecretController secrets;
    @Nullable
    private UUID accountId;
    private boolean persisted;

    DBDamAccountIdHolder(@NotNull DBSSecretController secrets) {
        this.secrets = secrets;
    }

    @NotNull
    public static DBDamAccountIdHolder getInstance() {
        return INSTANCE;
    }

    @Nullable
    public synchronized UUID getLastConfirmedAccountId() {
        return accountId;
    }

    public synchronized void load() throws DBException {
        String saved = secrets.getPrivateSecretValue(SECRET_ID);
        try {
            accountId = saved == null ? null : UUID.fromString(saved);
        } catch (IllegalArgumentException e) {
            throw new DBException("Invalid saved DataDam account ID", e);
        }
        persisted = true;
    }

    public synchronized void accountChanged(@NotNull UUID confirmed) throws DBException {
        if (persisted && confirmed.equals(accountId)) {
            return;
        }
        accountId = confirmed;
        persisted = false;
        secrets.setPrivateSecretValue(SECRET_ID, confirmed.toString());
        secrets.flushChanges();
        persisted = true;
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

    private synchronized void signOut() throws DBException {
        accountId = null;
        persisted = false;
        secrets.setPrivateSecretValue(SECRET_ID, null);
        secrets.flushChanges();
        persisted = true;
    }
}
