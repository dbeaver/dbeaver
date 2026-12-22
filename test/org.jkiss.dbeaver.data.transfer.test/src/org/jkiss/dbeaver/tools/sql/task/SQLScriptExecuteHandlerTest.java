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

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspaceEclipse;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.app.BaseProjectImpl;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.model.task.DBTTaskManager;
import org.jkiss.dbeaver.registry.task.TaskManagerImpl;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tools.sql.SQLScriptExecuteSettings;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class SQLScriptExecuteHandlerTest extends DBeaverUnitTest {
    private final SQLScriptExecuteHandler handler = new SQLScriptExecuteHandler();

    @Test
    void reusesOneIsolatedContextPerTargetAndClosesAllOnFailure() throws DBException {
        var monitor = new VoidProgressMonitor();
        var firstTarget = Mockito.mock(DBPDataSourceContainer.class);
        var secondTarget = Mockito.mock(DBPDataSourceContainer.class);
        var firstDataSource = Mockito.mock(DBPDataSource.class);
        var secondDataSource = Mockito.mock(DBPDataSource.class);
        var firstInstance = Mockito.mock(DBSInstance.class);
        var secondInstance = Mockito.mock(DBSInstance.class);
        var firstDefault = Mockito.mock(DBCExecutionContext.class);
        var secondDefault = Mockito.mock(DBCExecutionContext.class);
        var firstIsolated = Mockito.mock(DBCExecutionContext.class);
        var secondIsolated = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(firstDataSource.getDefaultInstance()).thenReturn(firstInstance);
        Mockito.when(secondDataSource.getDefaultInstance()).thenReturn(secondInstance);
        Mockito.when(firstInstance.getDefaultContext(monitor, false)).thenReturn(firstDefault);
        Mockito.when(secondInstance.getDefaultContext(monitor, false)).thenReturn(secondDefault);
        Mockito.when(firstInstance.openIsolatedContext(monitor, "SQL Script task", firstDefault)).thenReturn(firstIsolated);
        Mockito.when(secondInstance.openIsolatedContext(monitor, "SQL Script task", secondDefault)).thenReturn(secondIsolated);
        var scriptFailure = new DBException("Second script failed");
        var cleanupFailure = new DBException("First isolated context failed to close");
        Mockito.doThrow(cleanupFailure).when(firstIsolated).close();

        var error = Assertions.assertThrows(DBException.class, () -> {
            try (var contexts = new SQLScriptExecuteHandler.TaskRunContexts()) {
                Assertions.assertSame(firstIsolated, contexts.getOrOpen(monitor, firstTarget, firstDataSource));
                Assertions.assertSame(secondIsolated, contexts.getOrOpen(monitor, secondTarget, secondDataSource));
                Assertions.assertSame(firstIsolated, contexts.getOrOpen(monitor, firstTarget, firstDataSource));
                throw scriptFailure;
            }
        });

        Assertions.assertSame(scriptFailure, error);
        Assertions.assertSame(cleanupFailure, error.getSuppressed()[0].getCause());
        Mockito.verify(firstInstance).openIsolatedContext(monitor, "SQL Script task", firstDefault);
        Mockito.verify(secondInstance).openIsolatedContext(monitor, "SQL Script task", secondDefault);
        Mockito.verify(firstIsolated).close();
        Mockito.verify(secondIsolated).close();
        Mockito.verify(firstDefault, Mockito.never()).close();
        Mockito.verify(secondDefault, Mockito.never()).close();
    }

    @ParameterizedTest
    @CsvSource({
        "Scripts/query.sql, Scripts/renamed.sql",
        "Scripts/query.sql, Scripts/subfolder/query.sql",
        "Scripts/query.sql, query.sql",
        "Scripts/query.sql, Scripts/QUERY.sql",
        "Scripts/query.sql, Scripts/new name.sql"
    })
    void updatesRenamedOrMovedScript(@NotNull String oldPath, @NotNull String newPath) {
        List<String> originalFiles = List.of("Scripts/other.sql", oldPath, oldPath);
        Map<String, Object> state = new LinkedHashMap<>();
        state.put(SQLScriptExecuteSettings.PROP_SCRIPT_FILES, originalFiles);
        state.put("query", oldPath);
        state.put("options", Map.of("file", oldPath));

        Assertions.assertTrue(handler.updateResourceReferences(state, oldPath, newPath));
        Assertions.assertEquals(List.of("Scripts/other.sql", newPath, newPath),
            state.get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));
        Assertions.assertEquals(List.of("Scripts/other.sql", oldPath, oldPath), originalFiles);
        Assertions.assertEquals(oldPath, state.get("query"));
        Assertions.assertEquals(Map.of("file", oldPath), state.get("options"));
        Assertions.assertFalse(handler.updateResourceReferences(state, oldPath, newPath));
    }

    @Test
    void updatesAllScriptsInMovedFolderAndPreservesOtherReferences() throws DBException {
        String json = """
            {
              "scriptFiles": [
                "Scripts/reports/one.sql", "Scripts/reports/nested/two.sql",
                "Scripts/reports-old/three.sql", "Scripts/reports.sql",
                "/external/Scripts/reports/one.sql", "s3://bucket/Scripts/reports/one.sql",
                "resource:/Other/Scripts/reports/one.sql", null, 42
              ],
              "dataSources": [{"project": "Project", "dataSource": "connection"}],
              "autoCommit": true
            }
            """;
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON,
            new StringReader(json.replace("\"Scripts/reports/", "\"Archive/")));

        Assertions.assertTrue(handler.updateResourceReferences(state, "Scripts/reports", "Archive"));
        Assertions.assertEquals(expected, state);
        Map<String, Object> reloaded = JSONUtils.parseMap(JSONUtils.GSON,
            new StringReader(JSONUtils.GSON.toJson(state)));
        Assertions.assertEquals(expected, reloaded);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{\"scriptFiles\": null}", "{\"scriptFiles\": \"Scripts/query.sql\"}",
        "{\"scriptFiles\": [null, 42, false, {}, [], \"Scripts/query.sql.bak\", \"Other/query.sql\"]}"
    })
    void preservesUnrelatedOrUnexpectedResourceState(@NotNull String json) throws DBException {
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));

        Assertions.assertFalse(handler.updateResourceReferences(state, "Scripts/query.sql", "Scripts/renamed.sql"));
        Assertions.assertEquals(expected, state);
    }

    @Test
    void ignoresUnchangedOrEmptyResourcePaths() {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put(SQLScriptExecuteSettings.PROP_SCRIPT_FILES, List.of("Scripts/query.sql"));

        Assertions.assertFalse(handler.updateResourceReferences(state, "Scripts", "Scripts"));
        Assertions.assertFalse(handler.updateResourceReferences(state, "", "Archive"));
        Assertions.assertEquals(List.of("Scripts/query.sql"), state.get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));
    }

    @Test
    void tracksWorkspaceMovesAndPersistsUpdatedTaskReferences() throws Exception {
        DBPWorkspaceEclipse workspace = (DBPWorkspaceEclipse) DBWorkbench.getPlatform().getWorkspace();
        IProject project = workspace.getEclipseWorkspace().getRoot().getProject("task-resource-move-" + UUID.randomUUID());
        project.create(null);
        try {
            project.open(null);
            IFolder scripts = project.getFolder("Scripts");
            scripts.create(true, true, null);
            IFolder archive = project.getFolder("Archive");
            archive.create(true, true, null);
            IFile script = scripts.getFile("query.sql");
            script.create(new ByteArrayInputStream(new byte[0]), true, null);
            DBPProject taskProject = workspace.getProject(project);
            Assertions.assertNotNull(taskProject);
            DBTTaskManager manager = taskProject.getTaskManager();
            DBTTask task = manager.createTask(
                manager.getRegistry().getTaskType("scriptExecute"), "Script task", null, null,
                Map.of(SQLScriptExecuteSettings.PROP_SCRIPT_FILES, List.of("Scripts/query.sql")));
            manager.updateTaskConfiguration(task);

            script.move(scripts.getFullPath().append("renamed.sql"), true, null);
            Assertions.assertEquals(List.of("Scripts/renamed.sql"), task.getProperties().get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));
            scripts.getFile("renamed.sql").move(archive.getFullPath().append("renamed.sql"), true, null);
            Assertions.assertEquals(List.of("Archive/renamed.sql"), task.getProperties().get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));
            archive.move(project.getFullPath().append("RenamedFolder"), true, null);
            List<String> expected = List.of("RenamedFolder/renamed.sql");
            Assertions.assertEquals(expected, task.getProperties().get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));

            DBTTaskManager reloadedManager = new TaskManagerImpl((BaseProjectImpl) taskProject, manager.getStatisticsFolder());
            DBTTask reloadedTask = reloadedManager.getTaskById(task.getId());
            Assertions.assertNotNull(reloadedTask);
            Assertions.assertEquals(expected, reloadedTask.getProperties().get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));
            project.getFile("RenamedFolder/renamed.sql").delete(true, null);
            Assertions.assertEquals(expected, task.getProperties().get(SQLScriptExecuteSettings.PROP_SCRIPT_FILES));
        } finally {
            project.delete(true, true, null);
        }
    }

    @Test
    void remapsLegacyProject() throws DBException {
        String json = """
            {"project": "Source", "dataSourceContainer": "connection",
             "scriptFiles": ["Source/Scripts/query.sql"], "options": {"project": "Source"}}
            """;
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        expected.put("project", "Target");

        Assertions.assertTrue(handler.transformTaskState(state, Map.of("Source", "Target")));
        Assertions.assertEquals(expected, state);
    }

    @Test
    void remapsAllDataSourcesEvenWhenLegacyProjectChanges() throws DBException {
        String json = """
            {
              "project": "Source",
              "dataSources": [
                {"project": "Source", "dataSource": "Source/connection", "options": {"project": "Source"}},
                {"project": "OtherImported", "dataSource": "other"},
                {"project": "External"}, {"project": "Same"}, {"project": "source"},
                null, 42, {"project": 42}, {"project": null}, {"project": {"project": "Source"}}
              ],
              "scriptFiles": ["Source/Scripts/query.sql", "resource:/Source/query.sql"],
              "query": "select 'Source' as project", "options": {"project": "Source"}
            }
            """;
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        expected.put("project", "Target");
        JSONUtils.getObjectList(expected, "dataSources").get(0).put("project", "Target");
        JSONUtils.getObjectList(expected, "dataSources").get(1).put("project", "OtherTarget");
        Map<String, String> projectNames = Map.of(
            "Source", "Target", "OtherImported", "OtherTarget", "Same", "Same", "42", "Target");

        Assertions.assertTrue(handler.transformTaskState(state, projectNames));
        Assertions.assertEquals(expected, state);
        Assertions.assertFalse(handler.transformTaskState(state, projectNames));
        Assertions.assertEquals(expected, state);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{\"project\": null}", "{\"dataSources\": null}",
        "{\"dataSources\": {\"project\": \"Source\"}}",
        "{\"project\": 42, \"dataSources\": [null, false, [], {}, {\"project\": [\"Source\"]}]}",
        "{\"project\": \"Same\", \"dataSources\": [{\"project\": \"External\"}, {\"project\": \"source\"}]}"
    })
    void preservesUnmappedNamesAndUnexpectedShapes(@NotNull String json) throws DBException {
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));

        Assertions.assertFalse(handler.transformTaskState(state, Map.of()));
        Assertions.assertFalse(handler.transformTaskState(state, Map.of("Source", "Target", "Same", "Same", "42", "Target")));
        Assertions.assertEquals(expected, state);
    }
}
