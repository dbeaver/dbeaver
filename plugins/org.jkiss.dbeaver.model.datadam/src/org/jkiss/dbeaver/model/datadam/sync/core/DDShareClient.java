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
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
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
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.SequenceInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;
import javax.crypto.SecretKey;

/** Encrypts and decrypts shared-project files around the remote project service. */
public class DDShareClient {
    private static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(5);
    private static final Gson DOWNLOAD_GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();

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
        try (var input = new DataInputStream(streams().pullProjectConfigurationStream(projectId))) {
            var download = readDownloadHeader(input);
            var revision = download.currentRevision().toRevision();
            Map<String, byte[]> files = new LinkedHashMap<>();
            if (!download.files().isEmpty()) {
                SecretKey key = getDataKey();
                for (var file : download.files()) {
                    if (file == null || file.fileName() == null || file.fileName().isEmpty()
                        || file.ciphertextBytes() <= 0 || files.containsKey(file.fileName())) {
                        throw new IOException("Invalid project download file metadata");
                    }
                    byte[] ciphertext = input.readNBytes(file.ciphertextBytes());
                    if (ciphertext.length != file.ciphertextBytes()) {
                        throw new EOFException("Project file ended before its declared size");
                    }
                    files.put(file.fileName(), DDCrypto.decrypt(key, ciphertext, aad(projectId.toString(), file.fileName())));
                }
            }
            if (input.read() != -1) {
                throw new IOException("Unexpected data after the declared project files");
            }
            return new DDSharedProjectPullResult(files, revision);
        } catch (DBException | MessagingRpcException | IOException | JsonParseException | DateTimeParseException e) {
            throw new DDShareException("Failed to pull project files", e);
        }
    }

    @NotNull
    private static DownloadHeader readDownloadHeader(@NotNull DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 1 || length > DDSharedProjectStreamService.MAX_DOWNLOAD_HEADER_BYTES) {
            throw new IOException("Invalid project download header length");
        }
        byte[] header = new byte[length];
        input.readFully(header);
        var download = DOWNLOAD_GSON.fromJson(
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(header)).toString(), DownloadHeader.class);
        if (download == null || download.currentRevision() == null || download.files() == null) {
            throw new IOException("Missing project download metadata");
        }
        return download;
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
    private DDSharedProjectStreamService streams() throws DBException {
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

    private record DownloadHeader(@NotNull DownloadRevision currentRevision, @NotNull List<DownloadFile> files) {
    }

    private record DownloadRevision(
        @NotNull UUID revisionId,
        @NotNull UUID userId,
        @NotNull String updateTime,
        @NotNull String configurationFingerprint
    ) {
        @NotNull
        private DDSharedProjectRevision toRevision() throws IOException {
            if (revisionId == null || userId == null || updateTime == null || configurationFingerprint == null) {
                throw new IOException("Invalid project download revision");
            }
            return new DDSharedProjectRevision(revisionId, userId,
                OffsetDateTime.parse(updateTime).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime(), configurationFingerprint);
        }
    }

    private record DownloadFile(@NotNull String fileName, int ciphertextBytes) {
    }
}
