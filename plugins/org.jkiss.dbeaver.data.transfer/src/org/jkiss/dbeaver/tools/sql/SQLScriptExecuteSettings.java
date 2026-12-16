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
package org.jkiss.dbeaver.tools.sql;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences.SeparateConnectionBehavior;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPTransactionIsolation;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.model.task.DBTTaskSettings;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQLScriptExecuteSettings
 */
public class SQLScriptExecuteSettings implements DBTTaskSettings {

    public static final String PROP_SCRIPT_FILES = "scriptFiles";

    private static final Log log = Log.getLog(SQLScriptExecuteSettings.class);

    private List<DBPDataSourceContainer> dataSources = new ArrayList<>();
    private List<String> scriptFiles = new ArrayList<>();

    private boolean autoCommit;
    private DBPTransactionIsolation transactionIsolation;

    private boolean ignoreErrors;
    private boolean dumpQueryResultsToLog;
    private boolean captureQueries = true;
    private SeparateConnectionBehavior separateConnection = SeparateConnectionBehavior.DEFAULT;

    @NotNull
    public List<String> getScriptFiles() {
        return scriptFiles;
    }

    public void setScriptFiles(@NotNull List<String> scriptFiles) {
        this.scriptFiles = scriptFiles;
    }

    @NotNull
    public List<DBPDataSourceContainer> getDataSources() {
        return dataSources;
    }

    public void setDataSources(@NotNull List<DBPDataSourceContainer> dataSources) {
        this.dataSources = dataSources;
    }

    public boolean isIgnoreErrors() {
        return ignoreErrors;
    }

    public void setIgnoreErrors(boolean ignoreErrors) {
        this.ignoreErrors = ignoreErrors;
    }

    public boolean isDumpQueryResultsToLog() {
        return dumpQueryResultsToLog;
    }

    public void setDumpQueryResultsToLog(boolean dumpQueryResultsToLog) {
        this.dumpQueryResultsToLog = dumpQueryResultsToLog;
    }

    public boolean isCaptureQueries() {
        return this.captureQueries;
    }

    public void setCaptureQueries(boolean captureQueries) {
        this.captureQueries = captureQueries;
    }

    @NotNull
    public SeparateConnectionBehavior getSeparateConnection() {
        return this.separateConnection;
    }

    public void setSeparateConnection(@NotNull SeparateConnectionBehavior separateConnection) {
        this.separateConnection = separateConnection;
    }

    public boolean usesSeparateConnection(@NotNull DBPDataSourceContainer container) {
        return switch (this.separateConnection) {
            case DEFAULT -> DBUtils.isOpenSeparateEditorConnection(container);
            case ALWAYS -> true;
            case NEVER -> false;
        };
    }

    public boolean isAutoCommit() {
        return autoCommit;
    }

    public void setAutoCommit(boolean autoCommit) {
        this.autoCommit = autoCommit;
    }

    @Nullable
    public DBPTransactionIsolation getTransactionIsolation() {
        return transactionIsolation;
    }

    public void setTransactionIsolation(@Nullable DBPTransactionIsolation transactionIsolation) {
        this.transactionIsolation = transactionIsolation;
    }

    public void loadConfiguration(@NotNull DBTTask task) throws DBException {
        Map<String, Object> config = task.getProperties();
        // Legacy config support (single datasource
        String projectName = JSONUtils.getString(config, "project");
        DBPProject project = CommonUtils.isEmpty(projectName) ? null : DBWorkbench.getPlatform().getWorkspace().getProject(projectName);
        if (project != null) {
            String dataSourceContainerId = JSONUtils.getString(config, "dataSourceContainer");
            if (!CommonUtils.isEmpty(dataSourceContainerId)) {
                DBPDataSourceContainer dataSource = loadDataSourceOrThrow(project, dataSourceContainerId);
                if (dataSource != null) {
                    dataSources.add(dataSource);
                }
            }
        } else {
            // Modern config (datasource list)
            List<Map<String, Object>> dsConfig = JSONUtils.getObjectList(config, "dataSources");
            for (Map<String, Object> dsInfo : dsConfig) {
                projectName = JSONUtils.getString(dsInfo, "project");
                project = CommonUtils.isEmpty(projectName) ? null : DBWorkbench.getPlatform().getWorkspace().getProject(projectName);
                if (project == null) {
                    project = task.getProject();
                }
                if (project != null) {
                    String dataSourceContainerId = JSONUtils.getString(dsInfo, "dataSource");
                    if (!CommonUtils.isEmpty(dataSourceContainerId)) {
                        DBPDataSourceContainer dataSource = loadDataSourceOrThrow(project, dataSourceContainerId);
                        if (dataSource != null) {
                            dataSources.add(dataSource);
                        }
                    }
                }
            }
        }
        scriptFiles = JSONUtils.deserializeStringList(config, PROP_SCRIPT_FILES);

        ignoreErrors = JSONUtils.getBoolean(config, "ignoreErrors");
        dumpQueryResultsToLog = JSONUtils.getBoolean(config, "dumpQueryResultsToLog");
        this.captureQueries = JSONUtils.getBoolean(config, "captureQueries", true);
        String connectionMode = JSONUtils.getString(config, "separateConnection");
        // Existing saved tasks without this setting keep using the shared connection.
        this.separateConnection = connectionMode == null && !task.isTemporary()
            ? SeparateConnectionBehavior.NEVER
            : SeparateConnectionBehavior.parse(connectionMode);

        autoCommit = JSONUtils.getBoolean(config, "autoCommit");
    }

    @Nullable
    private DBPDataSourceContainer loadDataSourceOrThrow(@NotNull DBPProject project, @NotNull String id) throws DBException {
        DBPDataSourceRegistry dataSourceRegistry = project.getDataSourceRegistry();
        DBPDataSourceContainer dataSource = dataSourceRegistry.getDataSource(id);
        if (dataSource != null) {
            return dataSource;
        }
        Throwable lastError = dataSourceRegistry.getLastError();
        if (lastError != null) {
            throw new DBException("Unable to load data source '" + id + "' from project '" + project.getId() + "'", lastError);
        }
        return null;
    }

    public void saveConfiguration(@NotNull Map<String, Object> config) {
        config.put(PROP_SCRIPT_FILES, scriptFiles);
        List<Map<String, Object>> dsConfig = new ArrayList<>();
        config.put("dataSources", dsConfig);
        for (DBPDataSourceContainer ds : dataSources) {
            Map<String, Object> dsInfo = new LinkedHashMap<>();
            dsInfo.put("project", ds.getProject().getName());
            dsInfo.put("dataSource", ds.getId());
            dsConfig.add(dsInfo);
        }

        config.put("ignoreErrors", ignoreErrors);
        config.put("dumpQueryResultsToLog", dumpQueryResultsToLog);
        config.put("captureQueries", this.captureQueries);
        config.put("separateConnection", this.separateConnection.name());

        config.put("autoCommit", autoCommit);
    }
}
