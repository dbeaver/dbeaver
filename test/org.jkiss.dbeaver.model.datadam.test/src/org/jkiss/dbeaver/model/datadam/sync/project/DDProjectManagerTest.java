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
package org.jkiss.dbeaver.model.datadam.sync.project;

import com.dbeaver.datadam.share.api.model.DDSharedProjectRevision;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.datadam.sync.DDSyncChange;
import org.jkiss.dbeaver.model.datadam.sync.core.DDShareClient;
import org.jkiss.dbeaver.model.datadam.sync.core.PreparedFiles;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProject;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncBindingStore;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncSnapshot;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Timeout(5)
class DDProjectManagerTest {
    @TempDir
    Path directory;

    @Test
    void keyRecoveryDeletesOnlySharedProjectsForTheOldAccount() throws Exception {
        UUID accountId = UUID.randomUUID();
        DBPProject shared = project("shared", accountId);
        DBPProject otherAccount = project("other-account", UUID.randomUUID());
        DBPProject local = project("local", null);
        DBPWorkspace workspace = Mockito.mock(DBPWorkspace.class);
        Mockito.when(workspace.getProjects()).thenAnswer(invocation -> List.of(shared, otherAccount, local));
        var client = new DDShareClient();
        var manager = new DDProjectManager(workspace, client, new DDProjectSyncService(client), DDProjectSyncBindingStore.getInstance());

        manager.deleteAccountProjects(accountId);

        Mockito.verify(workspace).deleteProject(shared);
        Mockito.verify(workspace, Mockito.never()).deleteProject(otherAccount);
        Mockito.verify(workspace, Mockito.never()).deleteProject(local);
    }

    @Test
    void preflightsTheActiveProjectBeforeDeletingAnySharedProjects() throws Exception {
        UUID accountId = UUID.randomUUID();
        DBPProject first = project("first", accountId);
        DBPProject active = project("active", accountId);
        DBPWorkspace workspace = Mockito.mock(DBPWorkspace.class);
        Mockito.when(workspace.getProjects()).thenAnswer(invocation -> List.of(first, active));
        Mockito.when(workspace.getActiveProject()).thenReturn(active);
        var client = new DDShareClient();
        var manager = new DDProjectManager(workspace, client, new DDProjectSyncService(client), DDProjectSyncBindingStore.getInstance());

        Assertions.assertThrows(DBException.class, () -> manager.deleteAccountProjects(accountId));

        Mockito.verify(workspace, Mockito.never()).deleteProject(Mockito.any());
    }

    @Test
    void readsAllBindingsBeforeDeletingAnySharedProjects() throws Exception {
        UUID accountId = UUID.randomUUID();
        DBPProject first = project("first", accountId);
        DBPProject corrupt = project("corrupt", accountId);
        Files.writeString(DDProjectSyncBindingStore.getInstance().getBindingFile(corrupt), "{}");
        DBPWorkspace workspace = Mockito.mock(DBPWorkspace.class);
        Mockito.when(workspace.getProjects()).thenAnswer(invocation -> List.of(first, corrupt));
        var client = new DDShareClient();
        var manager = new DDProjectManager(workspace, client, new DDProjectSyncService(client), DDProjectSyncBindingStore.getInstance());

        Assertions.assertThrows(DBException.class, () -> manager.deleteAccountProjects(accountId));

        Mockito.verify(workspace, Mockito.never()).deleteProject(Mockito.any());
    }

    @Test
    void storesNamesInAnExistingBindingWithoutChangingItsRevision() throws Exception {
        DBPProject project = project("local", UUID.randomUUID());
        DDProjectSyncLocalBinding original = DDProjectSyncBindingStore.getInstance().load(project);
        Assertions.assertNotNull(original);
        var syncProject = new DDProject(
            original.remoteProjectId(), Mockito.mock(DDProjectSyncService.class), DDProjectSyncBindingStore.getInstance());
        Assertions.assertNull(original.projectNames());

        var names = new DDProjectSyncLocalBinding.ProjectNames("server", "server (2)");
        syncProject.updateProjectNames(project, names);

        DDProjectSyncLocalBinding updated = DDProjectSyncBindingStore.getInstance().load(project);
        Assertions.assertNotNull(updated);
        Assertions.assertEquals(names, updated.projectNames());
        Assertions.assertEquals(original.lastSyncedRevision(), updated.lastSyncedRevision());
        Assertions.assertEquals(original.lastSyncTime(), updated.lastSyncTime());
        Assertions.assertEquals(original.remoteProjectId(), updated.remoteProjectId());
        Assertions.assertEquals(original.accountId(), updated.accountId());
        Assertions.assertEquals(original.unitIds(), updated.unitIds());
    }

    @Test
    void preservesNamesWhenFilesAreSynchronized() throws Exception {
        DBPProject project = project("local", UUID.randomUUID());
        var service = Mockito.mock(DDProjectSyncService.class);
        DDProjectSyncLocalBinding original = DDProjectSyncBindingStore.getInstance().load(project);
        Assertions.assertNotNull(original);
        var syncProject = new DDProject(original.remoteProjectId(), service, DDProjectSyncBindingStore.getInstance());
        var names = new DDProjectSyncLocalBinding.ProjectNames("server", "server (2)");
        syncProject.updateProjectNames(project, names);
        DDProjectSyncLocalBinding binding = DDProjectSyncBindingStore.getInstance().load(project);
        Assertions.assertNotNull(binding);
        DDSharedProjectRevision nextRevision = new DDSharedProjectRevision(
            UUID.randomUUID(), UUID.randomUUID(), LocalDateTime.now(), "new-fingerprint");
        Mockito.when(service.getProjectSyncSnapshot(Mockito.eq(project), Mockito.any())).thenAnswer(invocation ->
            new DDProjectSyncSnapshot(invocation.getArgument(1), nextRevision,
                new PreparedFiles(Map.of(), "new-fingerprint"), DDSyncChange.SERVER));
        Mockito.when(service.pullFiles(Mockito.eq(project), Mockito.any(), Mockito.eq(nextRevision)))
            .thenReturn(nextRevision);

        Assertions.assertEquals(ProjectStatus.UP_TO_DATE, syncProject.synchronize(project));

        DDProjectSyncLocalBinding updated = DDProjectSyncBindingStore.getInstance().load(project);
        Assertions.assertNotNull(updated);
        Assertions.assertEquals(names, updated.projectNames());
        Assertions.assertEquals(nextRevision, updated.lastSyncedRevision());
    }

    @NotNull
    private DBPProject project(@NotNull String name, @Nullable UUID accountId) throws Exception {
        DBPProject project = Mockito.mock(DBPProject.class);
        DBPWorkspace workspace = Mockito.mock(DBPWorkspace.class);
        Mockito.when(project.getName()).thenReturn(name);
        Mockito.when(project.getWorkspace()).thenReturn(workspace);
        Mockito.when(workspace.getProject(name)).thenReturn(project);
        Path metadata = Files.createDirectory(directory.resolve(name));
        Mockito.when(project.getMetadataFolder(false)).thenReturn(metadata);
        if (accountId != null) {
            var revision = new DDSharedProjectRevision(UUID.randomUUID(), UUID.randomUUID(), LocalDateTime.now(), "fingerprint");
            var binding = new DDProjectSyncLocalBinding(UUID.randomUUID(), accountId, revision, Set.of("connections"), null, null);
            DDProjectSyncBindingStore.getInstance().save(project, binding);
        }
        return project;
    }
}
