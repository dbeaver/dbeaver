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
package org.jkiss.dbeaver.model.datadam.sync.core;

import com.dbeaver.datadam.share.api.exception.DDShareException;
import com.dbeaver.datadam.share.api.model.*;
import com.dbeaver.datadam.share.api.service.web.DDSharedProjectService;
import com.dbeaver.datadam.share.api.service.web.DDSharedProjectStreamService;
import com.dbeaver.messaging.rpc.MessagingRpcException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.auth.DDBundleCredentials;
import org.jkiss.dbeaver.model.datadam.auth.DDCrypto;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.utils.Pair;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import javax.crypto.SecretKey;

/** Encrypts and decrypts shared-project files around the remote project service. */
public class DDShareClient {
    private static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(5);

    private final DBDamKeyBundleService keys;

    public DDShareClient() {
        this(DBDamKeyBundleService.getInstance());
    }

    DDShareClient(@NotNull DBDamKeyBundleService keys) {
        this.keys = keys;
    }

    @NotNull
    public List<DDSharedProject> listProjects() throws DDShareException {
        try {
            return remote().listProjects();
        } catch (DBException | MessagingRpcException e) {
            throw new DDShareException("Failed to list projects", e);
        }
    }

    @NotNull
    public DDSharedProject createProject(
        @NotNull UUID projectId, @NotNull String name, @Nullable String description
    ) throws DDShareException {
        try {
            return remote().createProject(Objects.requireNonNull(requireCredentialBundle().apiKeyId()), projectId, name,
                description);
        } catch (DBException | MessagingRpcException e) {
            throw new DDShareException("Failed to create project", e);
        }
    }

    @NotNull
    public DDSharedProject updateProject(
        @NotNull UUID projectId, @NotNull String name, @Nullable String description
    ) throws DDShareException {
        try {
            return remote().updateProject(projectId, name, description);
        } catch (DBException | MessagingRpcException e) {
            throw new DDShareException("Failed to update project", e);
        }
    }

    @NotNull
    public DDSharedProjectRevision getCurrentProjectRevision(@NotNull UUID projectId) throws DDShareException {
        try {
            return remote().getCurrentProjectRevision(projectId);
        } catch (DBException | MessagingRpcException e) {
            throw new DDShareException("Failed to get current project revision", e);
        }
    }

    @NotNull
    public List<DDSharedProjectRevision> getProjectRevisions(
        @NotNull UUID projectId, @Nullable LocalDateTime startTime, @Nullable LocalDateTime endTime
    ) throws DDShareException {
        try {
            return remote().getProjectRevisions(projectId, startTime, endTime);
        } catch (DBException | MessagingRpcException e) {
            throw new DDShareException("Failed to get project revisions", e);
        }
    }

    @NotNull
    public DDSharedProjectPullResult pullFiles(@NotNull UUID projectId) throws DDShareException {
        try {
            var download = streamService().pullProjectConfigurationStream(projectId);
            try (var ciphertext = download.ciphertext()) {
                Map<String, byte[]> files = new LinkedHashMap<>();
                if (!download.files().isEmpty()) {
                    SecretKey key = getDataKey();
                    for (var file : download.files()) {
                        if (file == null || file.fileName() == null || file.fileName().isEmpty()
                            || file.ciphertextBytes() <= 0 || files.containsKey(file.fileName())) {
                            throw new IOException("Invalid project download file metadata");
                        }
                        byte[] encrypted = ciphertext.readNBytes(file.ciphertextBytes());
                        if (encrypted.length != file.ciphertextBytes()) {
                            throw new EOFException("Project file ended before its declared size");
                        }
                        files.put(file.fileName(), DDCrypto.decrypt(key, encrypted, aad(projectId.toString(), file.fileName())));
                    }
                }
                if (ciphertext.read() != -1) {
                    throw new IOException("Unexpected data after the declared project files");
                }
                return new DDSharedProjectPullResult(files, download.currentRevision());
            }
        } catch (DBException | MessagingRpcException | IOException e) {
            throw new DDShareException("Failed to pull project files", e);
        }
    }

    @NotNull
    public DDSharedProjectRevision pushFiles(
        @NotNull UUID projectId,
        @NotNull PreparedFiles preparedFiles,
        @NotNull String lastKnownConfigurationFingerprint
    ) throws DDShareException {
        try {
            DDKeyBundle bundle = requireCredentialBundle();
            var metadata = new ArrayList<DDSharedProjectUpload.FileMetadata>();
            var bodies = new ArrayList<ByteArrayInputStream>();
            if (!preparedFiles.files().isEmpty()) {
                SecretKey key = new DDBundleCredentials(bundle).getDataKey();
                for (Map.Entry<String, Pair<String, byte[]>> file : preparedFiles.files().entrySet()) {
                    Pair<String, byte[]> preparedFile = file.getValue();
                    byte[] ciphertext = DDCrypto.encrypt(key, preparedFile.getSecond(), aad(projectId.toString(), file.getKey()));
                    metadata.add(new DDSharedProjectUpload.FileMetadata(file.getKey(), preparedFile.getFirst(), ciphertext.length));
                    bodies.add(new ByteArrayInputStream(ciphertext));
                }
            }
            var upload = new DDSharedProjectUpload(Objects.requireNonNull(bundle.apiKeyId()),
                preparedFiles.configurationFingerprint(), lastKnownConfigurationFingerprint, metadata);
            var service = DBDamSessionService.getInstance().getRpc()
                .proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectStreamService.class, UPLOAD_TIMEOUT);
            return service.pushProjectConfiguration(projectId, upload, new SequenceInputStream(Collections.enumeration(bodies)));
        } catch (DBException | MessagingRpcException e) {
            throw new DDShareException("Failed to upload project files", e);
        }
    }

    @NotNull
    static byte[] aad(@NotNull String projectId, @NotNull String field) {
        return (projectId + '\u0000' + field).getBytes(StandardCharsets.UTF_8);
    }

    @NotNull
    private DDSharedProjectService remote() throws DBException {
        return DBDamSessionService.getInstance().getRpc()
            .proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectService.class);
    }

    @NotNull
    private DDSharedProjectStreamService streamService() throws DBException {
        return DBDamSessionService.getInstance().getRpc()
            .proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectStreamService.class);
    }

    @NotNull
    private DDKeyBundle requireCredentialBundle() throws DBException {
        DBDamKeyBundleService.BundleState state = keys.getBundle();
        DDKeyBundle bundle = state.status() == DBDamKeyBundleService.Status.MATCHES_SESSION ? state.bundle() : null;
        if (bundle == null || bundle.apiKeyId() == null) {
            throw new DBException("Import the current DataDam encryption key before sharing projects");
        }
        return bundle;
    }

    @NotNull
    private SecretKey getDataKey() throws DBException {
        DBDamKeyBundleService.BundleState state = keys.getBundle();
        DDKeyBundle bundle = state.status() == DBDamKeyBundleService.Status.MATCHES_SESSION ? state.bundle() : null;
        if (bundle == null) {
            throw new DBException("Import the encryption key for the current DataDam account before transferring files");
        }
        return new DDBundleCredentials(bundle).getDataKey();
    }
}
