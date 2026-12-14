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
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.AIContextSettingsDataSource;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.util.ArrayList;
import java.util.List;

public class DDMcpConnectionCatalog {
    @Nullable
    private static DDMcpConnectionCatalog instance;

    private final DBDamTokenManager tokens = DBDamTokenManager.getInstance();
    private final DBPWorkspace workspace = DBWorkbench.getPlatform().getWorkspace();

    private DDMcpConnectionCatalog() {
    }

    @NotNull
    public static synchronized DDMcpConnectionCatalog getInstance() {
        if (instance == null) {
            instance = new DDMcpConnectionCatalog();
        }
        return instance;
    }

    @NotNull
    public List<AvailableConnection> getAllowedConnections() throws DDMcpFunctionException {
        return getAllowedConnections(null);
    }

    @NotNull
    public List<AvailableConnection> getAllowedConnections(@Nullable String projectId) throws DDMcpFunctionException {
        return discoverConnections(projectId).connections();
    }

    @NotNull
    public DiscoveryResult discoverConnections(@Nullable String projectId) {
        if (tokens.getStatus() != DBDamTokenManager.Status.SIGNED_IN) {
            return new DiscoveryResult(List.of(), 0);
        }
        return discoverConnections(workspace.getVisibleProjects(), projectId);
    }

    @NotNull
    static DiscoveryResult discoverConnections(@NotNull List<? extends DBPProject> projects, @Nullable String projectId) {
        List<AvailableConnection> connections = new ArrayList<>();
        int lockedProjects = 0;
        for (DBPProject project : projects) {
            if (!project.isOpen() || (projectId != null && !projectId.equals(project.getId()))) {
                continue;
            }
            if (!project.isRegistryLoaded() && project.isPasswordProtected()) {
                if (projectId == null) {
                    lockedProjects++;
                }
                continue;
            }
            for (DBPDataSourceContainer connection : project.getDataSourceRegistry().getDataSources()) {
                if (isAllowedConnection(connection)) {
                    connections.add(new AvailableConnection(project, connection, !connection.isConnected()));
                }
            }
        }
        return new DiscoveryResult(List.copyOf(connections), lockedProjects);
    }

    private static boolean isAllowedConnection(@NotNull DBPDataSourceContainer connection) {
        AIContextSettingsDataSource settings = new AIContextSettingsDataSource(connection);
        return settings.isMetaTransferConfirmed() && settings.isDatadamMcpEnabled();
    }

    @NotNull
    public AvailableConnection getAllowedConnection(@NotNull String projectId, @NotNull String datasourceId)
        throws DDMcpFunctionException {
        for (AvailableConnection available : getAllowedConnections(projectId)) {
            if (available.project().getId().equals(projectId) && available.connection().getId().equals(datasourceId)) {
                return available;
            }
        }
        throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED, "Datasource is unavailable");
    }

    public record DiscoveryResult(@NotNull List<AvailableConnection> connections, int lockedProjects) {
    }

    public record AvailableConnection(
        @NotNull DBPProject project,
        @NotNull DBPDataSourceContainer connection,
        boolean requiresManualConnection
    ) {
    }
}
