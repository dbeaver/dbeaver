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

import com.dbeaver.datadam.mcp.api.exception.DDMcpFunctionException;
import com.dbeaver.datadam.mcp.api.model.*;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionPurpose;
import org.jkiss.dbeaver.model.ai.functions.ListConnectionsFunction;
import org.jkiss.dbeaver.model.ai.registry.AIToolboxInternalDescriptor;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPDataSourceType;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpListProjectsFunction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

class DDMcpProjectDiscoveryTest {
    @Test
    void listsOnlyProjectsFromAllowedConnectionsWithoutDuplicates() throws Exception {
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        try (var singleton = Mockito.mockStatic(DDMcpConnectionCatalog.class)) {
            singleton.when(DDMcpConnectionCatalog::getInstance).thenReturn(catalog);
            var first = connection("first");
            var second = connection("second");
            Mockito.when(catalog.getAllowedConnections()).thenReturn(List.of(first, first, second));
            var context = Mockito.mock(AIFunctionContext.class);

            var projects = Assertions.assertInstanceOf(DDMcpListProjectsResult.class,
                new DDMcpListProjectsFunction().callFunction(context, Map.of()).getValue()).projects();

            Assertions.assertEquals(2, projects.size());
            Assertions.assertEquals("first", projects.get(0).id());
            Assertions.assertEquals("Project first", projects.get(0).name());
            Assertions.assertNull(projects.get(0).description());
            Assertions.assertEquals("second", projects.get(1).id());

            Mockito.when(catalog.getAllowedConnections()).thenReturn(List.of());
            Assertions.assertTrue(Assertions.assertInstanceOf(DDMcpListProjectsResult.class,
                new DDMcpListProjectsFunction().callFunction(context, Map.of()).getValue()).projects().isEmpty());
        }
    }

    @Test
    void chatAndDataDamRegisterTheSameImplementationForTheirOwnPurposes() {
        var toolbox = new AIToolboxInternalDescriptor();
        var chat = toolbox.getFunctionById(ListConnectionsFunction.ID);
        var dataDam = toolbox.getFunctionById(DDMcpFunctionIds.LIST_DATASOURCES);
        Assertions.assertNotNull(chat);
        Assertions.assertNotNull(dataDam);
        Assertions.assertEquals(AIFunctionPurpose.TOOL, chat.getPurpose());
        Assertions.assertEquals(AIFunctionPurpose.DAM, dataDam.getPurpose());
        Assertions.assertInstanceOf(ListConnectionsFunction.class, chat.getInstance());
        Assertions.assertInstanceOf(ListConnectionsFunction.class, dataDam.getInstance());
    }

    @Test
    void advertisesOnlyTheExistingDataDamDiscoveryContract() throws Exception {
        var functions = new DDMcpDesktopFunctionService().getFunctions();
        var descriptors = functions.stream().filter(function -> function.id().equals("listDatasources")).toList();
        Assertions.assertEquals(1, descriptors.size());
        var descriptor = descriptors.getFirst();
        Assertions.assertEquals(List.of(new DDMcpFunctionParameter("projectId", DDMcpFunctionParameter.Type.STRING,
            "ID from listProjects. Omit for all projects.", false, null, null)), descriptor.parameters());
        Assertions.assertTrue(descriptor.readOnlyHint());
        Assertions.assertFalse(descriptor.destructiveHint());
        Assertions.assertTrue(descriptor.idempotentHint());
        Assertions.assertFalse(functions.stream().anyMatch(f -> f.id().equals(ListConnectionsFunction.ID)));
        Assertions.assertTrue(functions.stream().anyMatch(f -> f.id().equals("listProjects")));
    }

    @Test
    void filtersDatasourcesByProjectAndPreservesUnfilteredCalls() throws Exception {
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        try (var singleton = Mockito.mockStatic(DDMcpConnectionCatalog.class)) {
            singleton.when(DDMcpConnectionCatalog::getInstance).thenReturn(catalog);
            var first = connection("first");
            var second = connection("second");
            var type = Mockito.mock(DBPDataSourceType.class);
            Mockito.when(type.getName()).thenReturn("PostgreSQL");
            Mockito.when(first.connection().getDriver().getDataSourceType()).thenReturn(type);
            Mockito.when(first.connection().isConnected()).thenReturn(true);
            Mockito.when(catalog.getAllowedConnections(null)).thenReturn(List.of(first, second)).thenReturn(List.of());
            Mockito.when(catalog.getAllowedConnections("second")).thenReturn(List.of(second));
            Mockito.when(catalog.getAllowedConnections("unknown")).thenReturn(List.of());
            var service = new DDMcpDesktopFunctionService();
            var all = listDatasources(service, Map.of());
            Assertions.assertEquals(2, all.size());
            Assertions.assertEquals(new DDMcpDatasource("connection-first", "Connection first", "first",
                "Project first", "PostgreSQL", false), all.getFirst());
            Assertions.assertTrue(listDatasources(service, Map.of()).isEmpty());
            var filtered = listDatasources(service, Map.of("projectId", "second"));
            Assertions.assertEquals("connection-second", filtered.getFirst().datasourceId());
            Assertions.assertEquals(List.of(new DDMcpDatasource("connection-second", "Connection second", "second",
                "Project second", "Driver second", true)), filtered);
            Assertions.assertTrue(listDatasources(service, Map.of("projectId", "unknown")).isEmpty());
            Mockito.verify(catalog).getAllowedConnections("second");
            Mockito.verify(catalog).getAllowedConnections("unknown");
            Mockito.verify(second.connection(), Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        }
    }

    @Test
    void rejectsInvalidProjectIdsBeforeLookingUpConnections() {
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        try (var singleton = Mockito.mockStatic(DDMcpConnectionCatalog.class)) {
            singleton.when(DDMcpConnectionCatalog::getInstance).thenReturn(catalog);
            var service = new DDMcpDesktopFunctionService();
            for (Object invalid : List.of(" ", 42)) {
                var error = Assertions.assertThrows(DDMcpFunctionException.class,
                    () -> listDatasources(service, Map.of("projectId", invalid)));
                Assertions.assertEquals(DDMcpFunctionErrorCode.INVALID_ARGUMENTS, error.getCode());
            }
            Mockito.verifyNoInteractions(catalog);
        }
    }

    @NotNull
    private List<DDMcpDatasource> listDatasources(
        @NotNull DDMcpDesktopFunctionService service,
        @NotNull Map<String, Object> arguments
    ) throws DDMcpFunctionException {
        var result = service.callFunction(new DDMcpFunctionCall("listDatasources", arguments));
        return Assertions.assertInstanceOf(DDMcpListDatasourcesResult.class, result.value()).datasources();
    }

    @NotNull
    private DDMcpConnectionCatalog.AvailableConnection connection(@NotNull String projectId) {
        var project = Mockito.mock(DBPProject.class);
        Mockito.when(project.getId()).thenReturn(projectId);
        Mockito.when(project.getName()).thenReturn("Project " + projectId);
        var connection = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(connection.getId()).thenReturn("connection-" + projectId);
        Mockito.when(connection.getName()).thenReturn("Connection " + projectId);
        Mockito.when(connection.getProject()).thenReturn(project);
        var driver = Mockito.mock(DBPDriver.class);
        Mockito.when(driver.getName()).thenReturn("Driver " + projectId);
        Mockito.when(connection.getDriver()).thenReturn(driver);
        return new DDMcpConnectionCatalog.AvailableConnection(project, connection, true);
    }
}
