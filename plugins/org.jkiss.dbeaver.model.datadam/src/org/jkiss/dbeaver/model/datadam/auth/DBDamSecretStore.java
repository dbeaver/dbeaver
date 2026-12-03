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
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSecret;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;

import java.security.SecureRandom;
import java.util.Base64;

public final class DBDamSecretStore {
    private static final String SECRET_ID_PREFIX = "datadam.desktop.dam-secret.";
    private static final int SECRET_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DDSecretStorage storage;

    DBDamSecretStore(@NotNull DDSecretStorage storage) {
        this.storage = storage;
    }

    @NotNull
    public static DBDamSecretStore getInstance() {
        return Holder.INSTANCE;
    }

    @NotNull
    public synchronized String getOrCreate(@NotNull String clientDamId) throws DBException {
        if (!DDRemoteDamHandshakeRequest.isValidClientDamId(clientDamId)) {
            throw new DBException("Invalid client Dam ID");
        }
        String secretId = SECRET_ID_PREFIX + clientDamId;
        String secret = storage.getEncryptedSecretValue(secretId);
        if (secret == null) {
            byte[] bytes = new byte[SECRET_BYTES];
            RANDOM.nextBytes(bytes);
            secret = ENCODER.encodeToString(bytes);
            storage.setEncryptedSecretValue(secretId, secret);
        } else {
            try {
                secret = new DDRemoteDamSecret(secret).value();
            } catch (IllegalArgumentException e) {
                throw new DBException("Invalid stored Dam secret", e);
            }
        }
        storage.flushChanges();
        return secret;
    }

    private static final class Holder {
        private static final DBDamSecretStore INSTANCE = new DBDamSecretStore(DDSecretStorage.INSTANCE);
    }
}
