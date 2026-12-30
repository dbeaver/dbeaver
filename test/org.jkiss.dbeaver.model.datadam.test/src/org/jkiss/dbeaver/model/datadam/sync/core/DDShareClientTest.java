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
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.auth.DDCrypto;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.utils.Pair;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

class DDShareClientTest {

    private static final String PROJECT_A = UUID.randomUUID().toString();
    private static final String PROJECT_B = UUID.randomUUID().toString();

    @Test
    void createProjectForwardsTheLocalKeyIdWithoutChangingItsPublicSignature() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID keyId = UUID.randomUUID();
        var bundle = new DDKeyBundle(UUID.randomUUID(), "unused", "unused", 1, keyId);
        var keys = Mockito.mock(DBDamKeyBundleService.class);
        Mockito.when(keys.getBundle()).thenReturn(matching(bundle));
        var session = Mockito.mock(DBDamSessionService.class);
        var rpc = Mockito.mock(MessagingRpcEndpoint.class);
        var remote = Mockito.mock(DDSharedProjectService.class);
        var project = Mockito.mock(DDSharedProject.class);
        Mockito.when(session.getRpc()).thenReturn(rpc);
        Mockito.when(rpc.proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectService.class)).thenReturn(remote);
        Mockito.when(remote.createProject(keyId, projectId, "Project", null)).thenReturn(project);

        try (var sessions = Mockito.mockStatic(DBDamSessionService.class)) {
            sessions.when(DBDamSessionService::getInstance).thenReturn(session);
            Assertions.assertSame(project, new DDShareClient(keys).createProject(projectId, "Project", null));
            Mockito.verify(remote).createProject(keyId, projectId, "Project", null);
        }
    }

    @Test
    void uploadUsesTheSameBundleForEncryptionAndCredentialParameter() throws Exception {
        SecretKey key = generateKey();
        UUID keyId = UUID.randomUUID();
        var bundle = new DDKeyBundle(UUID.randomUUID(), "unused", Base64.getEncoder().encodeToString(key.getEncoded()), 1, keyId);
        var keys = Mockito.mock(DBDamKeyBundleService.class);
        Mockito.when(keys.getBundle()).thenReturn(matching(bundle),
            matching(new DDKeyBundle(bundle.accountId(), "other", "other", 1, UUID.randomUUID())));
        var session = Mockito.mock(DBDamSessionService.class);
        var rpc = Mockito.mock(MessagingRpcEndpoint.class);
        var remote = Mockito.mock(DDSharedProjectStreamService.class);
        Mockito.when(session.supportsStreaming()).thenReturn(true);
        Mockito.when(session.getRpc()).thenReturn(rpc);
        Mockito.when(rpc.proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectStreamService.class, Duration.ofMinutes(5)))
            .thenReturn(remote);
        final var revision = Mockito.mock(DDSharedProjectRevision.class);
        var header = ArgumentCaptor.forClass(DDSharedProjectUpload.class);
        var ciphertext = new AtomicReference<byte[]>();
        UUID projectId = UUID.fromString(PROJECT_A);
        byte[] contents = "project configuration".getBytes(StandardCharsets.UTF_8);

        try (var sessions = Mockito.mockStatic(DBDamSessionService.class)) {
            sessions.when(DBDamSessionService::getInstance).thenReturn(session);
            Mockito.when(remote.pushProjectConfiguration(Mockito.eq(projectId),
                Mockito.any(DDSharedProjectUpload.class), Mockito.any(InputStream.class))).thenAnswer(call -> {
                    InputStream source = call.getArgument(2);
                    ciphertext.set(source.readAllBytes());
                    return revision;
                });

            var client = new DDShareClient(keys);
            Assertions.assertSame(revision, client.pushFiles(projectId,
                new PreparedFiles(Map.of("data-sources.json", new Pair<>("file", contents)), "next"), "old"));

            Mockito.verify(remote).pushProjectConfiguration(Mockito.eq(projectId), header.capture(), Mockito.any(InputStream.class));
            var upload = header.getValue();
            Assertions.assertEquals(keyId, upload.apiKeyId());
            Assertions.assertEquals("old", upload.lastKnownConfigurationFingerprint());
            Assertions.assertEquals("next", upload.configurationFingerprint());
            Assertions.assertEquals(1, upload.files().size());
            var file = upload.files().getFirst();
            Assertions.assertEquals("data-sources.json", file.fileName());
            Assertions.assertEquals("file", file.fingerprint());
            Assertions.assertEquals(ciphertext.get().length, file.ciphertextBytes());
            Assertions.assertArrayEquals(contents, DDCrypto.decrypt(key, ciphertext.get(),
                DDShareClient.aad(PROJECT_A, "data-sources.json")));
            Mockito.verify(keys).getBundle();

            Mockito.when(keys.getBundle()).thenReturn(matching(new DDKeyBundle(bundle.accountId(), "old", "old", 1)));
            Assertions.assertThrows(DDShareException.class, () -> client.pushFiles(projectId,
                new PreparedFiles(Map.of("data-sources.json", new Pair<>("file", contents)), "next"), "old"));
            Mockito.verifyNoMoreInteractions(remote);
        }
    }

    @Test
    void legacyTransferUsesEncryptedBase64AndPreservesRevisionAndFingerprints() throws Exception {
        SecretKey key = generateKey();
        UUID keyId = UUID.randomUUID();
        var bundle = new DDKeyBundle(UUID.randomUUID(), "unused", Base64.getEncoder().encodeToString(key.getEncoded()), 1, keyId);
        var keys = Mockito.mock(DBDamKeyBundleService.class);
        Mockito.when(keys.getBundle()).thenReturn(matching(bundle));
        var session = Mockito.mock(DBDamSessionService.class);
        var rpc = Mockito.mock(MessagingRpcEndpoint.class);
        var remote = Mockito.mock(DDSharedProjectService.class);
        Mockito.when(session.supportsStreaming()).thenReturn(false);
        Mockito.when(session.getRpc()).thenReturn(rpc);
        Mockito.when(rpc.proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectService.class)).thenReturn(remote);
        var revision = new DDSharedProjectRevision(UUID.randomUUID(), UUID.randomUUID(), LocalDateTime.now(), "next");
        UUID projectId = UUID.fromString(PROJECT_A);
        var content = ArgumentCaptor.forClass(DDSharedProjectConfiguration.class);
        Mockito.when(remote.pushProjectConfiguration(Mockito.eq(keyId), Mockito.eq(projectId),
            Mockito.any(DDSharedProjectConfiguration.class), Mockito.eq("old"))).thenReturn(revision);

        try (var sessions = Mockito.mockStatic(DBDamSessionService.class)) {
            sessions.when(DBDamSessionService::getInstance).thenReturn(session);
            var client = new DDShareClient(keys);
            final byte[] bytes = "configuration".getBytes(StandardCharsets.UTF_8);
            var prepared = new PreparedFiles(Map.of("project.json", new Pair<>("file", bytes)), "next");
            Assertions.assertSame(revision, client.pushFiles(projectId, prepared, "old"));
            Mockito.verify(remote).pushProjectConfiguration(Mockito.eq(keyId), Mockito.eq(projectId), content.capture(), Mockito.eq("old"));
            Assertions.assertEquals("next", content.getValue().configurationFingerprint());
            var file = content.getValue().files().getFirst();
            Assertions.assertEquals("project.json", file.fileName());
            Assertions.assertEquals("file", file.fingerprint());
            Assertions.assertArrayEquals(bytes, DDCrypto.decrypt(key, Base64.getDecoder().decode(file.encryptedContents()),
                DDShareClient.aad(PROJECT_A, "project.json")));

            Mockito.when(remote.pullProjectConfiguration(projectId)).thenReturn(
                new DDSharedProjectPullResponse(List.of(file), revision),
                new DDSharedProjectPullResponse(List.of(new DDSharedProjectFile("project.json", "!", "file")), revision));
            var result = client.pullFiles(projectId);
            Assertions.assertSame(revision, result.currentRevision());
            Assertions.assertArrayEquals(bytes, result.files().get("project.json"));
            Assertions.assertThrows(DDShareException.class, () -> client.pullFiles(projectId));
        }
    }

    @Test
    void pullFilesDecryptsTheStreamAndRejectsAnIncompleteFile() throws Exception {
        SecretKey key = generateKey();
        UUID projectId = UUID.fromString(PROJECT_A);
        var bundle = new DDKeyBundle(UUID.randomUUID(), "unused", Base64.getEncoder().encodeToString(key.getEncoded()), 1);
        var keys = Mockito.mock(DBDamKeyBundleService.class);
        Mockito.when(keys.getBundle()).thenReturn(matching(bundle));
        var session = Mockito.mock(DBDamSessionService.class);
        var rpc = Mockito.mock(MessagingRpcEndpoint.class);
        var remote = Mockito.mock(DDSharedProjectStreamService.class);
        Mockito.when(session.supportsStreaming()).thenReturn(true);
        Mockito.when(session.getRpc()).thenReturn(rpc);
        Mockito.when(rpc.proxy(DDSharedProjectService.SERVICE_ID, DDSharedProjectStreamService.class)).thenReturn(remote);
        byte[] plaintext = "content".getBytes(StandardCharsets.UTF_8);
        byte[] encrypted = DDCrypto.encrypt(key, plaintext, DDShareClient.aad(PROJECT_A, "data-sources.json"));
        var revision = new DDSharedProjectRevision(UUID.randomUUID(), UUID.randomUUID(),
            LocalDateTime.parse("2026-01-01T02:00:00"), "fingerprint");
        var files = List.of(new DDSharedProjectUpload.FileMetadata("data-sources.json", "file", encrypted.length));
        Mockito.when(remote.pullProjectConfigurationStream(projectId)).thenReturn(
            new DDSharedProjectPullStream(revision, files, new ByteArrayInputStream(encrypted)),
            new DDSharedProjectPullStream(revision, files, new ByteArrayInputStream(encrypted, 0, encrypted.length - 1)));

        try (var sessions = Mockito.mockStatic(DBDamSessionService.class)) {
            sessions.when(DBDamSessionService::getInstance).thenReturn(session);
            var client = new DDShareClient(keys);
            DDSharedProjectPullResult result = client.pullFiles(projectId);
            Assertions.assertArrayEquals(plaintext, result.files().get("data-sources.json"));
            Assertions.assertEquals(revision, result.currentRevision());
            Mockito.verify(keys).getBundle();
            Assertions.assertThrows(DDShareException.class, () -> client.pullFiles(projectId));
        }
    }

    @Test
    void decryptRejectsCiphertextRelabeledToAnotherProject() throws Exception {
        SecretKey key = generateKey();
        byte[] encrypted = DDCrypto.encrypt(
            key, "content".getBytes(StandardCharsets.UTF_8), DDShareClient.aad(PROJECT_A, "data-sources.json"));

        Assertions.assertThrows(
            DBException.class, () -> DDCrypto.decrypt(key, encrypted, DDShareClient.aad(PROJECT_B, "data-sources.json")));
    }

    @Test
    void decryptRejectsCiphertextRelabeledToAnotherField() throws Exception {
        SecretKey key = generateKey();
        byte[] encrypted = DDCrypto.encrypt(
            key, "content".getBytes(StandardCharsets.UTF_8), DDShareClient.aad(PROJECT_A, "data-sources.json"));

        Assertions.assertThrows(
            DBException.class,
            () -> DDCrypto.decrypt(key, encrypted, DDShareClient.aad(PROJECT_A, "credentials-config.json")));
    }

    @NotNull
    private static SecretKey generateKey() throws Exception {
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES");
        keyGenerator.init(256);
        return keyGenerator.generateKey();
    }

    @NotNull
    private static DBDamKeyBundleService.BundleState matching(@NotNull DDKeyBundle bundle) {
        return new DBDamKeyBundleService.BundleState(DBDamKeyBundleService.Status.MATCHES_SESSION, bundle);
    }
}
