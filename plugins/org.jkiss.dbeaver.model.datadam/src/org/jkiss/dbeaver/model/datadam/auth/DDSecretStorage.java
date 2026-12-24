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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.impl.app.SecurePreferencesSecretController;
import org.jkiss.dbeaver.model.secret.DBSSecretController;
import org.jkiss.dbeaver.model.secret.DBSSecretObject;
import org.jkiss.dbeaver.model.secret.DBSSecretValue;
import org.jkiss.dbeaver.model.security.DBSecurityUtils;

import java.nio.file.Path;
import java.util.List;

/** Selects an OS-backed provider for DataDam without changing the application's default controller. */
public final class DDSecretStorage implements DBSSecretController {
    private static final Log log = Log.getLog(DDSecretStorage.class);
    private static final String NODE = "datadam";
    static final DDSecretStorage INSTANCE = new DDSecretStorage();

    private final SecurePreferencesSecretController defaultController;

    @Nullable
    private final SecurePreferencesSecretController nativeController;

    private DDSecretStorage() {
        defaultController = SecurePreferencesSecretController.create(NODE, null);
        String nativeProviderId = DBSecurityUtils.findNativeOSProvider();
        nativeController = nativeProviderId == null ? null
            : SecurePreferencesSecretController.createWithoutEquinoxPrompts(NODE, nativeProviderId);
        if (nativeController == null) {
            log.debug("DataDam native secure storage provider not found; using the configured default provider");
        }
    }

    private DDSecretStorage(
        @NotNull SecurePreferencesSecretController defaultController,
        @Nullable SecurePreferencesSecretController nativeController
    ) {
        this.defaultController = defaultController;
        this.nativeController = nativeController;
    }

    @NotNull
    DDSecretStorage forFile(@NotNull Path file) {
        return new DDSecretStorage(
            defaultController.forFile(file),
            nativeController == null ? null : nativeController.forFile(file)
        );
    }

    @NotNull
    public static DBSSecretController getInstance() {
        return INSTANCE;
    }

    @NotNull
    private String scopedSecretId(@NotNull String secretId, @NotNull String damId) {
        return secretId + "." + damId;
    }

    @NotNull
    private String currentDamSecretId(@NotNull String secretId) {
        return scopedSecretId(secretId, DBDamSessionService.getCurrentClientDamId());
    }

    /** Checks the secure-storage index without decrypting a value. */
    public static boolean hasStoredSecret(@NotNull String secretId) throws DBException {
        return INSTANCE.hasEntry(INSTANCE.currentDamSecretId(secretId));
    }

    private boolean hasEntry(@NotNull String scopedId) throws DBException {
        return defaultController.listSecrets(null).stream().anyMatch(secret -> scopedId.equals(secret.getName()));
    }

    @Nullable
    @Override
    public String getPrivateSecretValue(@NotNull String secretId) throws DBException {
        return defaultController.getPrivateSecretValue(currentDamSecretId(secretId));
    }

    @Nullable
    String getEncryptedSecretValue(@NotNull String secretId, @NotNull String damId) throws DBException {
        String scopedId = scopedSecretId(secretId, damId);
        String value = defaultController.getPrivateSecretValue(scopedId);
        if (value == null && hasEntry(scopedId)) {
            throw new DBException("Cannot read the stored Dam secret");
        }
        if (value != null && !defaultController.isPrivateSecretEncrypted(scopedId)) {
            throw new DBException("Stored Dam secret is not encrypted");
        }
        return value;
    }

    void setEncryptedSecretValue(@NotNull String secretId, @NotNull String damId, @NotNull String value) throws DBException {
        String scopedId = scopedSecretId(secretId, damId);
        writePrivateSecretValue(scopedId, value);
        if (nativeController == null) {
            boolean encrypted = false;
            try {
                encrypted = defaultController.isPrivateSecretEncrypted(scopedId);
            } finally {
                if (!encrypted) {
                    defaultController.setPrivateSecretValue(scopedId, null);
                }
            }
            if (!encrypted) {
                throw new DBException("Secure storage did not encrypt the Dam secret");
            }
        }
    }

    @Override
    public void setPrivateSecretValue(@NotNull String secretId, @Nullable String secretValue) throws DBException {
        writePrivateSecretValue(currentDamSecretId(secretId), secretValue);
    }

    private void writePrivateSecretValue(@NotNull String secretId, @Nullable String secretValue) throws DBException {
        if (nativeController != null && secretValue != null) {
            log.debug("Writing DataDam secret with native secure storage provider");
            nativeController.setPrivateSecretValue(secretId, secretValue);
            if (nativeController.isPrivateSecretEncrypted(secretId)) {
                log.debug("DataDam secret encrypted with native secure storage provider");
                return;
            }
            // Equinox can silently store plaintext when the OS provider cannot supply a password.
            nativeController.setPrivateSecretValue(secretId, null);
            log.debug("DataDam native secure storage did not encrypt the secret; unencrypted value removed");
            throw new DBException("Native secure storage did not encrypt DataDam secret");
        }
        if (secretValue != null) {
            log.debug("Writing DataDam secret with configured default provider");
        }
        defaultController.setPrivateSecretValue(secretId, secretValue);
    }

    @Override
    public void flushChanges() throws DBException {
        defaultController.flushChanges();
    }

    @NotNull
    @Override
    public List<DBSSecretValue> discoverCurrentUserSecrets(@NotNull DBSSecretObject secretObject) throws DBException {
        return defaultController.discoverCurrentUserSecrets(secretObject);
    }
}
