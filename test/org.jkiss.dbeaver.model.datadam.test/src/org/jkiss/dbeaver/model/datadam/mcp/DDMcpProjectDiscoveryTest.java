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
package org.jkiss.dbeaver.model.datadam.mcp;

import com.dbeaver.datadam.mcp.api.model.DDMcpListDatasourcesResult;
import com.dbeaver.datadam.mcp.api.model.DDMcpListProjectsResult;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.AIContextSettingsDataSource;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.datadam.mcp.DDMcpConnectionCatalog.DiscoveryResult;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpListDatasourcesFunction;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpListProjectsFunction;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

public class DDMcpProjectDiscoveryTest extends DBeaverUnitTest {
    @Test
    void discoversAllowedConnectionsAndCountsOnlyOpenLockedProjects() {
        var allowed = connection("unlocked");
        var unlocked = allowed.project();
        Mockito.when(unlocked.isOpen()).thenReturn(true);
        Mockito.when(unlocked.isPasswordProtected()).thenReturn(true);
        Mockito.when(unlocked.isRegistryLoaded()).thenReturn(true);
        var registry = Mockito.mock(DBPDataSourceRegistry.class);
        Mockito.when(unlocked.getDataSourceRegistry()).thenReturn(registry);
        Mockito.when(allowed.connection().getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION))
            .thenReturn("{\"confirmed\":true,\"datadamMcpEnabled\":true}");
        var unconfirmed = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(unconfirmed.getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION))
            .thenReturn("{\"datadamMcpEnabled\":true}");
        Mockito.doReturn(List.of(allowed.connection(), unconfirmed)).when(registry).getDataSources();
        var locked = lockedProject();
        var closed = Mockito.mock(DBPProject.class);
        Mockito.when(closed.isPasswordProtected()).thenReturn(true);

        var result = DDMcpConnectionCatalog.discoverConnections(List.of(locked, unlocked, closed), null);

        Assertions.assertEquals(List.of(allowed), result.connections());
        Assertions.assertEquals(1, result.lockedProjects());
        Mockito.verify(locked, Mockito.never()).getDataSourceRegistry();
        Mockito.verify(closed, Mockito.never()).getDataSourceRegistry();
    }

    @Test
    void readsUnloadedRegistryOfUnprotectedProjectWithoutMcpEnabledConnections() {
        var project = Mockito.mock(DBPProject.class);
        Mockito.when(project.isOpen()).thenReturn(true);
        Mockito.when(project.isPasswordProtected()).thenReturn(false);
        Mockito.when(project.isRegistryLoaded()).thenReturn(false);
        var registry = Mockito.mock(DBPDataSourceRegistry.class);
        Mockito.when(project.getDataSourceRegistry()).thenReturn(registry);
        var disabled = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(disabled.getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION))
            .thenReturn("{\"confirmed\":true,\"datadamMcpEnabled\":false}");
        Mockito.doReturn(List.of(disabled)).when(registry).getDataSources();

        var result = DDMcpConnectionCatalog.discoverConnections(List.of(project), null);

        Mockito.verify(registry).getDataSources();
        Assertions.assertEquals(new DiscoveryResult(List.of(), 0), result);
    }

    @Test
    void doesNotDistinguishLockedAndUnknownProjectIds() {
        var locked = lockedProject();
        var other = Mockito.mock(DBPProject.class);
        Mockito.when(other.isOpen()).thenReturn(true);
        Mockito.when(other.getId()).thenReturn("other");
        var projects = List.of(locked, other);

        var result = DDMcpConnectionCatalog.discoverConnections(projects, "locked");

        Assertions.assertEquals(new DiscoveryResult(List.of(), 0), result);
        Assertions.assertEquals(result, DDMcpConnectionCatalog.discoverConnections(projects, "unknown"));
        Mockito.verify(locked, Mockito.never()).getDataSourceRegistry();
        Mockito.verify(other, Mockito.never()).getDataSourceRegistry();
    }

    @Test
    void listsOnlyProjectsFromAllowedConnectionsWithoutDuplicates() throws Exception {
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        try (var singleton = Mockito.mockStatic(DDMcpConnectionCatalog.class)) {
            singleton.when(DDMcpConnectionCatalog::getInstance).thenReturn(catalog);
            var first = connection("first");
            var second = connection("second");
            Mockito.when(catalog.discoverConnections(null)).thenReturn(new DiscoveryResult(List.of(first, first, second), 1));
            var function = new DDMcpListProjectsFunction();
            var context = Mockito.mock(AIFunctionContext.class);

            var result = Assertions.assertInstanceOf(DDMcpListProjectsResult.class,
                function.callFunction(context, Map.of()).getValue());

            Assertions.assertEquals(1, result.lockedProjects());
            var projects = result.projects();
            Assertions.assertEquals(2, projects.size());
            Assertions.assertEquals("first", projects.get(0).id());
            Assertions.assertEquals("Project first", projects.get(0).name());
            Assertions.assertNull(projects.get(0).description());
            Assertions.assertEquals("second", projects.get(1).id());

            Mockito.when(catalog.discoverConnections(null)).thenReturn(new DiscoveryResult(List.of(), 2));
            Assertions.assertEquals(new DDMcpListProjectsResult(List.of(), 2), function.callFunction(context, Map.of()).getValue());
        }
    }

    @Test
    void filtersDatasourcesByProjectAndPreservesUnfilteredCalls() throws Exception {
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        try (var singleton = Mockito.mockStatic(DDMcpConnectionCatalog.class)) {
            singleton.when(DDMcpConnectionCatalog::getInstance).thenReturn(catalog);
            var first = connection("first");
            var second = connection("second");
            Mockito.when(catalog.discoverConnections(null)).thenReturn(new DiscoveryResult(List.of(first, second), 1));
            Mockito.when(catalog.discoverConnections("second")).thenReturn(new DiscoveryResult(List.of(second), 0));
            Mockito.when(catalog.discoverConnections("unknown")).thenReturn(new DiscoveryResult(List.of(), 0));
            var function = new DDMcpListDatasourcesFunction();
            var context = Mockito.mock(AIFunctionContext.class);

            var result = Assertions.assertInstanceOf(DDMcpListDatasourcesResult.class,
                function.callFunction(context, Map.of()).getValue());
            Assertions.assertEquals(2, result.datasources().size());
            Assertions.assertEquals(1, result.lockedProjects());

            var filtered = Assertions.assertInstanceOf(DDMcpListDatasourcesResult.class,
                function.callFunction(context, Map.of("projectId", "second")).getValue());
            Assertions.assertEquals(1, filtered.datasources().size());
            Assertions.assertEquals("second", filtered.datasources().get(0).projectId());
            Assertions.assertEquals("connection-second", filtered.datasources().get(0).datasourceId());
            Assertions.assertEquals(0, filtered.lockedProjects());
            Assertions.assertEquals(new DDMcpListDatasourcesResult(List.of(), 0),
                function.callFunction(context, Map.of("projectId", "unknown")).getValue());
            Mockito.verify(catalog).discoverConnections("second");
            Mockito.verify(catalog).discoverConnections("unknown");
        }
    }

    @NotNull
    private DBPProject lockedProject() {
        var project = Mockito.mock(DBPProject.class);
        Mockito.when(project.getId()).thenReturn("locked");
        Mockito.when(project.isOpen()).thenReturn(true);
        Mockito.when(project.isPasswordProtected()).thenReturn(true);
        return project;
    }

    @NotNull
    private DDMcpConnectionCatalog.AvailableConnection connection(@NotNull String projectId) {
        var project = Mockito.mock(DBPProject.class);
        Mockito.when(project.getId()).thenReturn(projectId);
        Mockito.when(project.getName()).thenReturn("Project " + projectId);
        var connection = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(connection.getId()).thenReturn("connection-" + projectId);
        Mockito.when(connection.getName()).thenReturn("Connection " + projectId);
        Mockito.when(connection.getDriver()).thenReturn(Mockito.mock(DBPDriver.class));
        return new DDMcpConnectionCatalog.AvailableConnection(project, connection, true);
    }
}
