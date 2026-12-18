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

import com.dbeaver.datadam.share.api.model.DDSharedProject;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.LocalProjectInfo;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectNameSyncJob.NameStatus;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;

import java.time.LocalDateTime;
import java.util.UUID;

@Timeout(5)
class DDProjectNameSyncJobTest {
    @Test
    void initializesMissingNamesWithoutRenamingTheProject() throws Exception {
        TestContext context = context("local", "server", null);

        Assertions.assertTrue(context.job.runDirectly(context.monitor).isOK());

        Assertions.assertEquals(NameStatus.UNCHANGED, context.job.getNameStatus());
        Mockito.verify(context.manager).updateProjectNames(context.project, new ProjectNames("server", "local"));
        Mockito.verify(context.manager).getRemoteProject(context.remoteId);
        Mockito.verify(context.manager, Mockito.never()).getRemoteProjects();
        Mockito.verify(context.project, Mockito.never()).updateProject(
            Mockito.nullable(String.class), Mockito.nullable(String.class));
    }

    @Test
    void detectsServerChangeWithoutUpdatingStoredNames() throws Exception {
        TestContext context = context("local", "new server", new ProjectNames("old server", "local"));

        Assertions.assertTrue(context.job.runDirectly(context.monitor).isOK());

        Assertions.assertEquals(NameStatus.SERVER_CHANGED, context.job.getNameStatus());
        Mockito.verify(context.manager, Mockito.never()).updateProjectNames(Mockito.any(), Mockito.any());
    }

    @Test
    void detectsManualRenameEvenWhenBothNamesHaveChanged() throws Exception {
        TestContext context = context("local (2)", "new server", new ProjectNames("old server", "local (1)"));

        Assertions.assertTrue(context.job.runDirectly(context.monitor).isOK());

        Assertions.assertEquals(NameStatus.LOCAL_CHANGED, context.job.getNameStatus());
        Mockito.verify(context.manager, Mockito.never()).updateProjectNames(Mockito.any(), Mockito.any());
    }

    @Test
    void detectsLocalChangeWhenServerNameHasNotChanged() throws Exception {
        TestContext context = context("local (2)", "server", new ProjectNames("server", "local (1)"));

        Assertions.assertTrue(context.job.runDirectly(context.monitor).isOK());

        Assertions.assertEquals(NameStatus.LOCAL_CHANGED, context.job.getNameStatus());
    }

    @Test
    void leavesAnUnchangedLocalSuffixAlone() throws Exception {
        TestContext context = context("server (1)", "server", new ProjectNames("server", "server (1)"));

        Assertions.assertTrue(context.job.runDirectly(context.monitor).isOK());

        Assertions.assertEquals(NameStatus.UNCHANGED, context.job.getNameStatus());
        Mockito.verify(context.manager, Mockito.never()).updateProjectNames(Mockito.any(), Mockito.any());
    }

    @Test
    void doesNotInitializeNamesForAnUnknownRemoteProject() throws Exception {
        TestContext context = context("local", "server", null);
        Mockito.when(context.manager.getRemoteProject(context.remoteId)).thenReturn(null);

        Assertions.assertFalse(context.job.runDirectly(context.monitor).isOK());

        Assertions.assertNull(context.job.getNameStatus());
        Mockito.verify(context.manager, Mockito.never()).updateProjectNames(Mockito.any(), Mockito.any());
    }

    private TestContext context(String localName, String serverName, ProjectNames names) throws Exception {
        DBPProject project = Mockito.mock(DBPProject.class);
        Mockito.when(project.getName()).thenReturn(localName);
        DDProjectManager manager = Mockito.mock(DDProjectManager.class);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        UUID remoteId = UUID.randomUUID();
        Mockito.when(manager.getLocalProject(project)).thenReturn(new LocalProjectInfo(project, remoteId, null, null));
        Mockito.when(manager.getProjectNames(project)).thenReturn(names);
        Mockito.when(manager.getRemoteProject(remoteId)).thenReturn(new DDSharedProject(
            remoteId, serverName, null, LocalDateTime.now(), LocalDateTime.now(), UUID.randomUUID()));
        return new TestContext(new DDProjectNameSyncJob(project, manager), manager, project, monitor, remoteId);
    }

    private record TestContext(
        DDProjectNameSyncJob job, DDProjectManager manager, DBPProject project, DBRProgressMonitor monitor, UUID remoteId
    ) {
    }
}
