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
package org.jkiss.dbeaver.ext.mysql.tasks;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.task.DBTTaskImportTransformer;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MySQLNativeToolHandlerTest extends DBeaverUnitTest {

    @Test
    void remapsOnlyRootProjectThroughInheritedHandler() throws DBException {
        DBTTaskImportTransformer handler = new MySQLScriptExecuteHandler();
        String json = """
            {
              "project": "Source", "dataSource": "connection",
              "databaseObjects": ["Source/connection/database"],
              "inputFile": "Source/backup.sql", "outputFolder": "Source/backups",
              "scriptFiles": ["Source/Scripts/query.sql"], "query": "select 'Source' as project",
              "options": {"project": "Source"}, "dataSources": [{"project": "Source"}]
            }
            """;
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        expected.put("project", "Target");

        Assertions.assertTrue(handler.transformTaskState(state, Map.of("Source", "Target")));
        Assertions.assertEquals(expected, state);
        Assertions.assertFalse(handler.transformTaskState(state, Map.of("Source", "Target")));
        Assertions.assertEquals(expected, state);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{\"project\": null}", "{\"project\": 42}", "{\"project\": false}",
        "{\"project\": [\"Source\"]}", "{\"project\": {\"project\": \"Source\"}}",
        "{\"project\": \"Same\"}", "{\"project\": \"External\"}", "{\"project\": \"source\"}"
    })
    void preservesSameExternalAndNonStringProjects(@NotNull String json) throws DBException {
        DBTTaskImportTransformer handler = new MySQLScriptExecuteHandler();
        Map<String, Object> state = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));
        Map<String, Object> expected = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(json));

        Assertions.assertFalse(handler.transformTaskState(state, Map.of()));
        Assertions.assertFalse(handler.transformTaskState(state, Map.of(
            "Source", "Target", "Same", "Same", "42", "Target", "false", "Target")));
        Assertions.assertEquals(expected, state);
    }

    @Test
    void detectsNonAsciiUsernamesForWindowsNativeClients() {
        Assertions.assertFalse(MySQLNativeToolHandler.requiresUnicodeUsernameOptionFile("admin"));
        Assertions.assertTrue(MySQLNativeToolHandler.requiresUnicodeUsernameOptionFile("admin_björn"));
        Assertions.assertTrue(MySQLNativeToolHandler.requiresUnicodeUsernameOptionFile("数据管理员"));
        Assertions.assertFalse(MySQLNativeToolHandler.requiresUnicodeUsernameOptionFile(null));
    }

    @Test
    void unicodeUsernameOptionFilePreservesUtf8WithoutOverridingPassword() throws IOException {
        Path credentialsFile = MySQLNativeToolHandler.createUsernameOptionFile("admin_björn");
        try {
            Assertions.assertEquals("[client]\nuser=\"admin_björn\"", Files.readString(credentialsFile));
            Assertions.assertFalse(Files.readString(credentialsFile).contains("password="));
        } finally {
            Files.deleteIfExists(credentialsFile);
        }
    }

    @Test
    void unicodeUsernameOptionFileEscapesSpecialCharacters() throws IOException {
        String username = "用户\\path\"#\npassword=unexpected";
        Path credentialsFile = MySQLNativeToolHandler.createUsernameOptionFile(username);
        try {
            String fileContents = Files.readString(credentialsFile);
            Assertions.assertEquals(
                "[client]\nuser=\"用户\\\\path\\\"#\\npassword=unexpected\"",
                fileContents
            );
            // A newline in the username must not add a new MySQL option.
            Assertions.assertFalse(fileContents.contains("\npassword="));
        } finally {
            Files.deleteIfExists(credentialsFile);
        }
    }

    @Test
    void passwordAndUsernameNewlinesCannotInjectAdditionalOptions() throws IOException {
        Path credentialsFile = MySQLNativeToolHandler.createCredentialsFile(
            "admin\nhost=unexpected",
            "secret\nport=3307"
        );
        try {
            String content = Files.readString(credentialsFile);
            Assertions.assertEquals(
                "[client]\nuser=\"admin\\nhost=unexpected\"\npassword=\"secret\\nport=3307\"",
                content
            );
            Assertions.assertFalse(content.contains("\nhost="));
            Assertions.assertFalse(content.contains("\nport="));
        } finally {
            Files.deleteIfExists(credentialsFile);
        }
    }

    @Test
    void differentExportsGetSeparateOptionFiles() throws IOException {
        Path first = MySQLNativeToolHandler.createUsernameOptionFile("first_用户");
        Path second = null;
        try {
            second = MySQLNativeToolHandler.createUsernameOptionFile("second_用户");
            Assertions.assertNotEquals(first, second);
            Assertions.assertEquals("[client]\nuser=\"first_用户\"", Files.readString(first));
            Assertions.assertEquals("[client]\nuser=\"second_用户\"", Files.readString(second));
        } finally {
            Files.deleteIfExists(first);
            if (second != null) {
                Files.deleteIfExists(second);
            }
        }
    }

    @Test
    void cleanupDeletesAllOptionFilesFromMultipleInvocations() throws IOException {
        Path credentialsFile = MySQLNativeToolHandler.createCredentialsFile("root", "sensitive-password");
        Path usernameFile = MySQLNativeToolHandler.createUsernameOptionFile("用户");
        List<Path> configFiles = new ArrayList<>(List.of(credentialsFile, usernameFile));

        try {
            MySQLNativeToolHandler.deleteConfigurationFiles(configFiles, Log.getLog(getClass()));

            Assertions.assertFalse(Files.exists(credentialsFile));
            Assertions.assertFalse(Files.exists(usernameFile));
            Assertions.assertTrue(configFiles.isEmpty());
        } finally {
            Files.deleteIfExists(credentialsFile);
            Files.deleteIfExists(usernameFile);
        }
    }

    @Test
    void existingLoginFileKeepsCommandLineUsername(@TempDir @NotNull Path appData) throws IOException {
        List<String> command = List.of("mysqldump", "--login-path=backup");
        Assertions.assertTrue(MySQLNativeToolHandler.canAddUsernameOptionFile(command, null, appData.toString()));

        Path loginFile = Files.createDirectories(appData.resolve("MySQL")).resolve(".mylogin.cnf");
        Files.createFile(loginFile);
        Assertions.assertFalse(MySQLNativeToolHandler.canAddUsernameOptionFile(command, null, appData.toString()));

        Path override = appData.resolve("custom-login.cnf");
        Assertions.assertTrue(MySQLNativeToolHandler.canAddUsernameOptionFile(command, override.toString(), appData.toString()));
        Files.createFile(override);
        Assertions.assertFalse(MySQLNativeToolHandler.canAddUsernameOptionFile(command, override.toString(), appData.toString()));

        List<String> absoluteCommand = List.of(appData.resolve("mysqldump").toString(), "--login-path=backup");
        Assertions.assertFalse(MySQLNativeToolHandler.canAddUsernameOptionFile(absoluteCommand, "custom-login.cnf", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"--defaults-extra-file=custom.cnf", "--defaults-file=custom.cnf", "--no-defaults"})
    void explicitDefaultsOptionKeepsCommandLineUsername(@NotNull String option) {
        Assertions.assertFalse(MySQLNativeToolHandler.canAddUsernameOptionFile(List.of("mysql", option), null, null));
    }

    @Test
    void createCredentialsFileEscapesPasswordForMySQLOptionFile() throws IOException {
        Path credentialsFile = MySQLNativeToolHandler.createCredentialsFile(
            "root",
            "Süper#Secret;\"quote'\\path"
        );

        try {
            Assertions.assertEquals(
                "[client]\nuser=\"root\"\npassword=\"Süper#Secret;\\\"quote'\\\\path\"",
                Files.readString(credentialsFile)
            );
        } finally {
            Files.deleteIfExists(credentialsFile);
        }
    }
}
