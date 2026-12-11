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
package org.jkiss.dbeaver.ext.dremio;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.dremio.auth.DremioAuthModelToken;
import org.jkiss.dbeaver.ext.dremio.model.DremioDataSource;
import org.jkiss.dbeaver.ext.dremio.model.DremioMetaModel;
import org.jkiss.dbeaver.ext.generic.GenericDataSourceProvider;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.CommonUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Dremio data source provider.
 */
public class DremioDataSourceProvider extends GenericDataSourceProvider<DremioDataSource> {

    public DremioDataSourceProvider() {
        super(DremioDataSource.class);
    }

    @NotNull
    @Override
    public String getConnectionURL(
        @NotNull DBPDriver driver,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) throws DBException {
        if (DremioConstants.DRIVER_ID_CLOUD.equals(driver.getId())) {
            return buildFlightSqlUrl(
                connectionInfo.getHostName(),
                connectionInfo.getHostPort(),
                driver.getDefaultPort(),
                connectionInfo.getDatabaseName()
            );
        }
        return super.getConnectionURL(driver, connectionInfo);
    }

    @NotNull
    public static String buildFlightSqlUrl(
        @Nullable String rawHost,
        @Nullable String rawPort,
        @Nullable String defaultPort,
        @Nullable String rawProjectId
    ) {
        String host = CommonUtils.notEmpty(rawHost).trim();
        for (String prefix : new String[]{"jdbc:arrow-flight-sql://", "https://", "http://", "grpc+tls://", "grpc://"}) {
            if (host.regionMatches(true, 0, prefix, 0, prefix.length())) {
                host = host.substring(prefix.length());
                break;
            }
        }
        int queryOrPathIdx = -1;
        for (char delimiter : new char[]{'/', '?', '#'}) {
            int idx = host.indexOf(delimiter);
            if (idx >= 0 && (queryOrPathIdx < 0 || idx < queryOrPathIdx)) {
                queryOrPathIdx = idx;
            }
        }
        if (queryOrPathIdx >= 0) {
            host = host.substring(0, queryOrPathIdx);
        }

        String port = CommonUtils.notEmpty(rawPort).trim();
        int colonIdx = host.lastIndexOf(':');
        if (colonIdx > 0 && host.indexOf(']') < colonIdx) {
            if (port.isEmpty()) {
                port = host.substring(colonIdx + 1).trim();
            }
            host = host.substring(0, colonIdx).trim();
        }
        if (port.isEmpty()) {
            port = CommonUtils.isEmpty(defaultPort) ? "443" : defaultPort.trim();
        }

        StringBuilder url = new StringBuilder("jdbc:arrow-flight-sql://")
            .append(host)
            .append(':')
            .append(port)
            .append('/');

        String projectId = CommonUtils.notEmpty(rawProjectId).trim();
        if (!projectId.isEmpty()) {
            url.append("?catalog=").append(URLEncoder.encode(projectId, StandardCharsets.UTF_8));
        }
        return url.toString();
    }

    @NotNull
    @Override
    public DBPAuthModelDescriptor detectConnectionAuthModel(
        @NotNull DBPDriver driver,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) {
        if (DremioConstants.DRIVER_ID_CLOUD.equals(driver.getId())
            && CommonUtils.isEmpty(connectionInfo.getAuthModelId())
        ) {
            DBPAuthModelDescriptor tokenAuthModel = DBWorkbench.getPlatform()
                .getDataSourceProviderRegistry()
                .getAuthModel(DremioAuthModelToken.ID);
            if (tokenAuthModel != null) {
                return tokenAuthModel;
            }
        }
        return super.detectConnectionAuthModel(driver, connectionInfo);
    }

    @NotNull
    @Override
    public DremioDataSource openDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSourceContainer container
    ) throws DBException {
        return new DremioDataSource(monitor, container, new DremioMetaModel());
    }
}
