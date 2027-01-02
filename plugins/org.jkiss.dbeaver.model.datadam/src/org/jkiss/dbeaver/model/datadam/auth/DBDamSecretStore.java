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
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamRegistrationRequest;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSecret;
import com.dbeaver.datadam.sso.api.DDSsoConstants;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.impl.app.BaseApplicationImpl;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.FileMutex;
import org.jkiss.utils.SecurityUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

public final class DBDamSecretStore {
    private static final String SECRET_ID = "datadam.desktop.dam-secret";
    private static final String REGISTRATION_ID = "datadam.desktop.dam-registration.";
    private static final int SECRET_BYTES = 32;
    private static final Duration LOCK_TIMEOUT = Duration.ofSeconds(2);
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DDSecretStorage sharedStorage;
    private final Path directory;

    DBDamSecretStore(@NotNull DDSecretStorage sharedStorage, @NotNull Path directory) {
        this.sharedStorage = sharedStorage;
        this.directory = directory;
    }

    @NotNull
    public static DBDamSecretStore getInstance() {
        return Holder.INSTANCE;
    }

    @NotNull
    public synchronized DDRemoteDamRegistrationRequest.Hello getRegistration(
        @NotNull DDRemoteDamHandshakeRequest hello, @NotNull String token, boolean registerNew
    ) throws DBException {
        // The original ID still scopes the desktop token and project keys. A new Dam only changes
        // the registration used by this SSO user in this workspace.
        String original = hello.clientDamId();
        String key = registrationKey(token);
        String id = original;
        if (registerNew) {
            if (key == null) {
                throw new DBException("Missing DataDam user identity");
            }
            id = UUID.randomUUID().toString();
        } else if (key != null) {
            String saved = sharedStorage.getEncryptedSecretValue(key, original);
            if (saved != null) {
                try {
                    id = UUID.fromString(saved).toString();
                } catch (IllegalArgumentException e) {
                    throw new DBException("Invalid saved DataDam registration");
                }
                if (!id.equals(saved)) {
                    throw new DBException("Invalid saved DataDam registration");
                }
            }
        }
        var secret = new DDRemoteDamSecret(getOrCreate(id));
        if (registerNew) {
            // Persist before sending Hello: a lost response must not create another Dam on reconnect.
            sharedStorage.setEncryptedSecretValue(key, original, id);
            sharedStorage.flushChanges();
            if (!id.equals(sharedStorage.getEncryptedSecretValue(key, original))) {
                throw new DBException("Could not verify the saved DataDam registration");
            }
        }
        if (!id.equals(original)) {
            hello = new DDRemoteDamHandshakeRequest(
                hello.appDeploymentId(), hello.appInstanceId(), hello.workspaceId(), id,
                hello.product(), hello.version(), hello.suggestedName(), hello.protocolVersion());
        }
        return new DDRemoteDamRegistrationRequest.Hello(hello, secret);
    }

    @Nullable
    private static String registrationKey(@NotNull String token) {
        // Claims only select a local storage key. Authentication remains the server's responsibility.
        var claims = JSONUtils.parseJwtClaims(token);
        if (claims == null) {
            return null;
        }
        var issuer = claims.get(DDSsoConstants.CLAIM_ISSUER);
        var subject = claims.get(DDSsoConstants.CLAIM_SUBJECT);
        if (issuer == null || !issuer.isJsonPrimitive() || issuer.getAsString().isBlank()
            || subject == null || !subject.isJsonPrimitive() || subject.getAsString().isBlank()) {
            return null;
        }
        String identity = issuer.getAsString() + '\0' + claims.get(DDSsoConstants.CLAIM_SOURCE) + '\0' + subject.getAsString();
        return REGISTRATION_ID + UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
    }

    @NotNull
    public synchronized String getOrCreate(@NotNull String clientDamId) throws DBException {
        if (!DDRemoteDamHandshakeRequest.isValidClientDamId(clientDamId)) {
            throw new DBException("Invalid client Dam ID");
        }
        String name = SecurityUtils.sha256Hex(clientDamId);
        try (FileMutex ignored = lock(name)) {
            DDSecretStorage storage = sharedStorage.forFile(directory.resolve(name));
            String secret = readSecret(storage, clientDamId);
            boolean needsWrite = secret == null;
            if (needsWrite) {
                String existing = readSecret(sharedStorage, clientDamId);
                secret = existing == null ? generateSecret() : existing;
                storage.setEncryptedSecretValue(SECRET_ID, clientDamId, secret);
            }
            storage.flushChanges();
            if (needsWrite && !secret.equals(storage.getEncryptedSecretValue(SECRET_ID, clientDamId))) {
                throw new DBException("Could not verify the saved Dam secret");
            }
            return secret;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DBException("Interrupted while locking Dam secret storage", e);
        } catch (IOException e) {
            throw new DBException("Cannot access Dam secret storage", e);
        }
    }

    @NotNull
    private FileMutex lock(@NotNull String name) throws IOException, InterruptedException {
        Files.createDirectories(directory);
        return FileMutex.tryLock(directory.resolve(name + ".lock"), LOCK_TIMEOUT);
    }

    @Nullable
    private static String readSecret(@NotNull DDSecretStorage storage, @NotNull String clientDamId) throws DBException {
        String secret = storage.getEncryptedSecretValue(SECRET_ID, clientDamId);
        try {
            return secret == null ? null : new DDRemoteDamSecret(secret).value();
        } catch (IllegalArgumentException e) {
            throw new DBException("Invalid stored Dam secret", e);
        }
    }

    @NotNull
    private static String generateSecret() {
        byte[] bytes = new byte[SECRET_BYTES];
        RANDOM.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    private static final class Holder {
        private static final DBDamSecretStore INSTANCE = new DBDamSecretStore(
            DDSecretStorage.INSTANCE,
            DBWorkbench.getPlatform().getApplication().getGlobalDataPath()
                .resolve(BaseApplicationImpl.SECURE_DATA_FOLDER)
                .resolve("dam")
        );
    }
}
