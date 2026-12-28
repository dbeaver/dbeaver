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
package org.jkiss.dbeaver.ext.h2.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericExecutionContext;
import org.jkiss.dbeaver.ext.h2.util.H2InitScriptValidator;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCConnectionImpl;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.UIServiceConnectionInit;
import org.jkiss.dbeaver.utils.GeneralUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.function.Predicate;

/**
 * H2 datasource
 */
public class H2DataSource extends GenericDataSource {

    public static final String H2_URL_PREFIX_TCP = "jdbc:h2:tcp:";
    public static final String H2_URL_PREFIX_SSL = "jdbc:h2:ssl:";
    public static final String H2_URL_PREFIX = "jdbc:h2:";
    public static final String H2_DB_FILE_EXTENSION = ".mv.db";

    @Nullable
    private H2InitScriptValidator initScriptValidator;

    @Nullable
    private volatile String approvedDatabaseUrl;

    public H2DataSource(@NotNull DBRProgressMonitor monitor, @NotNull DBPDataSourceContainer container) throws DBException {
        super(monitor, container, new H2MetaModel(), new H2SQLDialect());
    }

    @Nullable
    @Override
    protected String getConnectionURL(@NotNull DBPConnectionConfiguration connectionInfo) throws DBException {
        String url = connectionInfo.getUrl();
        if (url == null || url.startsWith(H2_URL_PREFIX_TCP)) {
            return url;
        }
        if (url.startsWith(H2_URL_PREFIX)) {
            String filePath = url.substring(H2_URL_PREFIX.length());
            String params = null;
            int divPos = filePath.indexOf('?');
            if (divPos != -1) {
                params = filePath.substring(divPos);
                filePath = filePath.substring(0, divPos);
            }
            if (filePath.endsWith(H2_DB_FILE_EXTENSION)) {
                // Remove extension from database name
                url = H2_URL_PREFIX + filePath.substring(0, filePath.length() - H2_DB_FILE_EXTENSION.length());
                if (params != null) {
                    url += params;
                }
                return url;
            }
        }
        return super.getConnectionURL(connectionInfo);
    }

    @Override
    protected void validateConnectionParameters(
        @NotNull DBRProgressMonitor monitor,
        @Nullable String url,
        @NotNull Properties connectProps
    ) throws DBCException {
        var application = DBWorkbench.getPlatform().getApplication();
        if (application.isMultiuser()) {
            if (!getContainer().getDriver().isEmbedded() && !isRemoteURL(url)) {
                throw new DBCException("The H2 Server driver only supports TCP and SSL connections in multi-user applications");
            }
        } else if (url != null && isEmbedded(url) && !url.startsWith(H2_URL_PREFIX + "mem:")) {
            validateDatabaseFile(monitor, url);
        }
        Predicate<String> confirmation = script -> {
            if (application.isMultiuser()) {
                return false;
            }
            UIServiceConnectionInit service = DBWorkbench.getService(UIServiceConnectionInit.class);
            return service != null && service.confirmInitScript(getContainer(), url, script);
        };
        H2InitScriptValidator validator = getInitScriptValidator();
        validator.validate(url, connectProps, confirmation);
        validateBootstrapQueries(url, getContainer().getActualConnectionConfiguration().getBootstrap().getInitQueries().stream()
            .map(query -> GeneralUtils.replaceVariables(query, getContainer().getVariablesResolver(true)))
            .toList());
    }

    private static boolean isEmbedded(@NotNull String url) {
        return url.startsWith(H2_URL_PREFIX) && !isRemoteURL(url);
    }

    private void validateDatabaseFile(@NotNull DBRProgressMonitor monitor, @NotNull String url) throws DBCException {
        // A reconnect can reuse the data source after closing all its contexts.
        if (url.equals(approvedDatabaseUrl) && hasDefaultInstance() &&
            Arrays.stream(getDefaultInstance().getAllContexts()).anyMatch(JDBCExecutionContext::isConnected)
        ) {
            return;
        }
        if (getContainer().isTemporary() && isNewTemporaryDatabase(monitor, url)) {
            approvedDatabaseUrl = url;
            return;
        }
        int separator = url.indexOf(';');
        String database = url.substring(H2_URL_PREFIX.length(), separator < 0 ? url.length() : separator);
        UIServiceConnectionInit service = DBWorkbench.getService(UIServiceConnectionInit.class);
        if (service == null || !service.confirmDatabaseFile(getContainer(), database)) {
            throw new DBCException("Opening the H2 database file was not approved. Connection cancelled");
        }
        approvedDatabaseUrl = url;
    }

    private static boolean isNewTemporaryDatabase(@NotNull DBRProgressMonitor monitor, @NotNull String url) {
        // Test connections are temporary too. Only a new database in this session's temp folder can skip the prompt.
        String prefix = H2_URL_PREFIX + "file:";
        if (!url.startsWith(prefix) || url.indexOf(';') >= 0) {
            return false;
        }
        try {
            // H2 treats backslashes as path separators on all platforms.
            Path file = Path.of(url.substring(prefix.length()).replace('\\', '/'));
            Path session = DBWorkbench.getPlatform().getTempFolder(monitor, "");
            Path parent = file.getParent();
            return parent != null && parent.startsWith(session) && file.equals(file.normalize()) &&
                parent.toRealPath().startsWith(session.toRealPath()) &&
                Files.notExists(Path.of(file + H2_DB_FILE_EXTENSION), LinkOption.NOFOLLOW_LINKS) &&
                Files.notExists(Path.of(file + ".h2.db"), LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | InvalidPathException e) {
            return false;
        }
    }

    private void validateBootstrapQueries(@Nullable String url, @NotNull List<String> queries) throws DBCException {
        getInitScriptValidator().validateScripts(url, queries, scripts -> {
            if (DBWorkbench.getPlatform().getApplication().isMultiuser()) {
                return false;
            }
            UIServiceConnectionInit service = DBWorkbench.getService(UIServiceConnectionInit.class);
            return service != null && service.confirmInitScripts(getContainer(), url, scripts);
        });
    }

    @NotNull
    @Override
    protected JDBCExecutionContext createExecutionContext(@NotNull JDBCRemoteInstance instance, @NotNull String type) {
        return new GenericExecutionContext(instance, type) {
            @Override
            protected void validateBootstrapQueries(@NotNull List<String> queries) throws DBException {
                if (!queries.isEmpty()) {
                    String url = getConnectionURL(getContainer().getActualConnectionConfiguration());
                    H2DataSource.this.validateBootstrapQueries(url, queries);
                }
            }
        };
    }

    @NotNull
    private synchronized H2InitScriptValidator getInitScriptValidator() {
        // generic datasource opens its first connection from the superclass constructor
        if (initScriptValidator == null) {
            initScriptValidator = new H2InitScriptValidator();
        }
        return initScriptValidator;
    }

    @NotNull
    @Override
    protected JDBCConnectionImpl createConnection(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCExecutionContext context,
        @NotNull DBCExecutionPurpose purpose,
        @NotNull String taskTitle
    ) {
        String url = getContainer().getActualConnectionConfiguration().getUrl();
        if (url != null && isEmbedded(url)) {
            return new H2ConnectionImpl(context, monitor, purpose, taskTitle);
        }
        return super.createConnection(monitor, context, purpose, taskTitle);
    }

    private static boolean isRemoteURL(@Nullable String url) {
        return url != null && (url.startsWith(H2_URL_PREFIX_TCP) || url.startsWith(H2_URL_PREFIX_SSL));
    }
}
