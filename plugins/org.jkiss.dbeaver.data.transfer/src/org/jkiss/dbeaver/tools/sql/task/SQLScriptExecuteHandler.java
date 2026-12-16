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
package org.jkiss.dbeaver.tools.sql.task;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCStatistics;
import org.jkiss.dbeaver.model.fs.DBFUtils;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNProject;
import org.jkiss.dbeaver.model.navigator.DBNStreamData;
import org.jkiss.dbeaver.model.rm.RMControllerProvider;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.runtime.PrintStreamProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLScriptCommitType;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.SQLScriptErrorHandling;
import org.jkiss.dbeaver.model.sql.exec.SQLScriptProcessor;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.model.task.*;
import org.jkiss.dbeaver.registry.ApplicationPolicyProvider;
import org.jkiss.dbeaver.tools.sql.SQLScriptExecuteSettings;
import org.jkiss.dbeaver.tools.transfer.DTUtils;
import org.jkiss.utils.IOUtils;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SQLScriptExecuteHandler
 */
public class SQLScriptExecuteHandler implements DBTTaskHandler, DBTTaskImportTransformer, DBTTaskResourceUpdater {

    private final DBCStatistics totalStatistics = new DBCStatistics();

    @Override
    public boolean updateResourceReferences(
        @NotNull Map<String, Object> state,
        @NotNull String oldPath,
        @NotNull String newPath
    ) {
        if (oldPath.isEmpty() || oldPath.equals(newPath)
            || !(state.get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES) instanceof List<?> scriptFiles)
        ) {
            return false;
        }
        List<Object> updatedFiles = new ArrayList<>(scriptFiles);
        boolean changed = false;
        for (int i = 0; i < scriptFiles.size(); i++) {
            if (scriptFiles.get(i) instanceof String path
                && (path.equals(oldPath) || path.startsWith(oldPath + "/"))
            ) {
                updatedFiles.set(i, newPath + path.substring(oldPath.length()));
                changed = true;
            }
        }
        if (changed) {
            state.put(SQLScriptExecuteSettings.PROP_SCRIPT_FILES, updatedFiles);
        }
        return changed;
    }

    @Override
    public boolean transformTaskState(@NotNull Map<String, Object> state, @NotNull Map<String, String> projectNames) {
        boolean changed = DBTTaskImportTransformer.remapProjectReference(state, projectNames);
        for (Object dataSource : JSONUtils.getObjectList(state, "dataSources")) {
            changed |= DBTTaskImportTransformer.remapProjectReference(dataSource, projectNames);
        }
        return changed;
    }

    @Override
    @NotNull
    public DBTTaskRunStatus executeTask(
        @NotNull DBRRunnableContext runnableContext,
        @NotNull DBTTask task,
        @NotNull Locale locale,
        @NotNull Log log,
        @NotNull PrintStream logStream,
        @NotNull DBTTaskExecutionListener listener) throws DBException
    {
        if (ApplicationPolicyProvider.getInstance().isPolicyEnabled(ApplicationPolicyProvider.POLICY_SQL_EXECUTION)) {
            throw new DBException("Error: SQL script execution is restricted by policy"); //$NON-NLS-1$
        }
        SQLScriptExecuteSettings settings = new SQLScriptExecuteSettings();
        settings.loadConfiguration(task);
        executeWithSettings(runnableContext, task, locale, log, logStream, listener, settings);
        return DBTTaskRunStatus.makeStatisticsStatus(totalStatistics);
    }

    private void executeWithSettings(
        @NotNull DBRRunnableContext runnableContext,
        @NotNull DBTTask task,
        @NotNull Locale locale,
        @NotNull Log log,
        @NotNull PrintStream logStream,
        @NotNull DBTTaskExecutionListener listener,
        @NotNull SQLScriptExecuteSettings settings
    ) throws DBException {
        log.debug("SQL Scripts Execute");

        // Start consumers
        listener.taskStarted(task);
        Throwable error = null;
        try {
            runnableContext.run(true, true, monitor -> {
                try {
                    runScripts(new PrintStreamProgressMonitor(monitor, logStream), task, settings, log, logStream);
                } catch (Exception e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            error = e.getTargetException();
        } catch (InterruptedException e) {
            log.debug("Task canceled");
        }
        if (error != null) {
            log.error(error);
        }
        listener.taskFinished(task, null, error, settings);

        log.debug("SQL script execute completed");
    }

    private void runScripts(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBTTask task,
        @NotNull SQLScriptExecuteSettings settings,
        @NotNull Log log,
        @NotNull PrintStream logStream
    ) throws DBException {
        List<DBPDataSourceContainer> dataSources = settings.getDataSources();

        try (var isolatedContexts = new TaskRunContexts()) {
            for (String filePath : settings.getScriptFiles()) {
                try {
                    for (DBPDataSourceContainer dataSourceContainer : dataSources) {
                        if (monitor.isCanceled()) {
                            return;
                        }
                        if (!dataSourceContainer.isConnected()) {
                            var attempt = DBUtils.connectDataSourceIfNeeded(monitor, dataSourceContainer);
                            if (attempt.canceled() || monitor.isCanceled()) {
                                return;
                            }
                            if (attempt.error() != null) {
                                throw attempt.error();
                            }
                            if (!attempt.connected()) {
                                throw new DBException("Can't obtain data source connection");
                            }
                        }
                        DBPDataSource dataSource = dataSourceContainer.getDataSource();
                        if (dataSource == null) {
                            throw new DBException("Can't obtain data source connection");
                        }
                        boolean isolated = settings.usesSeparateConnection(dataSourceContainer);
                        log.debug("> Execute script [" + filePath + "] in [" + dataSourceContainer.getName() + "]");
                        try (Reader reader = openScriptReader(monitor, task.getProject(), filePath)) {
                            DBCExecutionContext context = isolated
                                ? isolatedContexts.getOrOpen(monitor, dataSourceContainer, dataSource)
                                : dataSource.getDefaultInstance().getDefaultContext(monitor, false);
                            this.processScript(monitor, task, settings, context, reader, isolated, log, logStream);
                        }
                    }
                } catch (Throwable e) {
                    Throwable error = e instanceof InvocationTargetException ? ((InvocationTargetException) e).getTargetException() : e;
                    throw new DBException("Error executing script '" + filePath + "'", error);
                }
            }
        }
    }

    /** Owns the isolated connections shared by all files in one task run. */
    static final class TaskRunContexts implements AutoCloseable {
        private final Map<DBPDataSourceContainer, DBCExecutionContext> contexts = new LinkedHashMap<>();

        @NotNull
        DBCExecutionContext getOrOpen(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBPDataSourceContainer container,
            @NotNull DBPDataSource dataSource
        ) throws DBException {
            DBCExecutionContext existing = this.contexts.get(container);
            if (existing != null) {
                return existing;
            }
            if (container.isForceUseSingleConnection()) {
                throw new DBException("The selected connection is configured to use a single connection");
            }
            DBSInstance instance = dataSource.getDefaultInstance();
            DBCExecutionContext defaultContext = instance.getDefaultContext(monitor, false);
            DBCExecutionContext isolated = instance.openIsolatedContext(monitor, "SQL Script task", defaultContext);
            if (isolated == defaultContext) {
                throw new DBException("The selected data source does not support a separate connection");
            }
            this.contexts.put(container, isolated);
            return isolated;
        }

        @Override
        public void close() throws DBException {
            DBException failure = null;
            for (DBCExecutionContext context : this.contexts.values()) {
                try {
                    context.close();
                } catch (DBException | RuntimeException e) {
                    if (failure == null) {
                        failure = new DBException("Error closing isolated SQL Script task connections", e);
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            this.contexts.clear();
            if (failure != null) {
                throw failure;
            }
        }
    }

    private void processScript(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBTTask task,
        @NotNull SQLScriptExecuteSettings settings,
        @NotNull DBCExecutionContext executionContext,
        @NotNull Reader reader,
        boolean isolated,
        @NotNull Log log,
        @NotNull PrintStream logStream
    ) throws DBException {
        DBCExecutionContextDefaults contextDefaults = executionContext.getContextDefaults();
        if (contextDefaults != null) {
            DBSCatalog defaultCatalog = contextDefaults.getDefaultCatalog();
            if (defaultCatalog != null) {
                log.debug("> Default catalog: " + defaultCatalog.getName());
            }
            DBSSchema defaultSchema = contextDefaults.getDefaultSchema();
            if (defaultSchema != null) {
                log.debug("> Default schema: " + defaultSchema.getName());
            }
        }
        try (var scriptElements = SQLScriptParser.parseScriptLazily(executionContext.getDataSource(), reader)) {
            PrintWriter logWriter = new PrintWriter(logStream, true);
            SQLScriptContext scriptContext = new SQLScriptContext(null, () -> executionContext, null, logWriter, null);
            scriptContext.setVariables(DBTaskUtils.getVariables(task));
            SQLScriptDataReceiver dataReceiver = new SQLScriptDataReceiver();
            SQLScriptProcessor scriptProcessor = new SQLScriptProcessor(executionContext, scriptElements, scriptContext, dataReceiver, log);
            scriptProcessor.setCommitType(settings.isAutoCommit() ? SQLScriptCommitType.AUTOCOMMIT : SQLScriptCommitType.AT_END);
            scriptProcessor.setErrorHandling(settings.isIgnoreErrors() ? SQLScriptErrorHandling.IGNORE : SQLScriptErrorHandling.STOP_ROLLBACK);
            if (settings.isDumpQueryResultsToLog()) {
                dataReceiver.setDumpWriter(logWriter);
            }
            scriptProcessor.runScript(monitor, isolated, settings.isCaptureQueries());
            this.totalStatistics.accumulate(scriptProcessor.getTotalStatistics());
        }
    }

    @NotNull
    public static String readScriptContents(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPProject project,
        @NotNull String filePath
    ) throws DBException, IOException {
        try (Reader reader = openScriptReader(monitor, project, filePath)) {
            return IOUtils.readToString(reader);
        }
    }

    @NotNull
    private static Reader openScriptReader(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPProject project,
        @NotNull String filePath
    ) throws DBException, IOException {
        DBNModel navigatorModel = project.getNavigatorModel();
        if (navigatorModel != null) {
            DBNProject projectNode = navigatorModel.getRoot().getProjectNode(project);
            if (projectNode != null) {
                DBNNode fileNode = projectNode.findNodeByRelativePath(monitor, filePath);
                if (fileNode instanceof DBNStreamData sd) {
                    return new InputStreamReader(sd.openInputStream());
                }
            }
        }

        Path nioPath = DBFUtils.resolvePathFromString(monitor, project, filePath);
        if (!IOUtils.isLocalPath(nioPath)) {
            // Remote file
            return Files.newBufferedReader(nioPath);
        }

        RMControllerProvider rmControllerProvider = DBUtils.getAdapter(RMControllerProvider.class, project);
        if (rmControllerProvider != null) {
            var rmController = rmControllerProvider.getResourceController();
            // This resource API only exposes complete byte arrays.
            return new InputStreamReader(
                new ByteArrayInputStream(rmController.getResourceContents(project.getId(), filePath)), StandardCharsets.UTF_8
            );
        }
        var sqlFile = DTUtils.findProjectFile(project, filePath);
        if (sqlFile == null) {
            throw new DBException("File " + filePath + " is not found in project " + project.getId());
        }
        return Files.newBufferedReader(sqlFile);
    }

}
