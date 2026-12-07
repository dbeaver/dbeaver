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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tasks.nativetool.AbstractNativeToolHandler;
import org.jkiss.dbeaver.tasks.nativetool.AbstractNativeToolSettings;
import org.jkiss.dbeaver.tasks.nativetool.NativeToolUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.CommonUtils;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public abstract class MySQLNativeToolHandler<
    SETTINGS extends AbstractNativeToolSettings<BASE_OBJECT>,
    BASE_OBJECT extends DBSObject,
    PROCESS_ARG>
    extends AbstractNativeToolHandler<SETTINGS, BASE_OBJECT, PROCESS_ARG> {

    private static final String DEFAULTS_FILE_OPTION = "--defaults-file=";
    private static final String DEFAULTS_EXTRA_FILE_OPTION = "--defaults-extra-file=";
    private static final String NO_DEFAULTS_OPTION = "--no-defaults";
    private static final String WINDOWS_APP_DATA_ENV = "APPDATA";
    private static final String LOGIN_FILE_DIRECTORY = "MySQL";
    private static final String LOGIN_FILE_NAME = ".mylogin.cnf";

    private final List<Path> configFiles = new ArrayList<>();

    @Override
    protected boolean doExecute(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBTTask task,
        @NotNull SETTINGS settings,
        @NotNull Log log
    ) throws DBException, InterruptedException {
        try {
            return super.doExecute(monitor, task, settings, log);
        } finally {
            deleteConfigurationFiles(configFiles, log);
        }
    }

    // A task can execute multiple native clients, each with its own option file.
    // Always attempt to delete every file, even if one deletion fails.
    static void deleteConfigurationFiles(@NotNull List<Path> configFiles, @NotNull Log log) {
        try {
            for (Path configFile : configFiles) {
                try {
                    Files.deleteIfExists(configFile);
                } catch (IOException e) {
                    log.debug("Failed to delete configuration file", e);
                }
            }
        } finally {
            configFiles.clear();
        }
    }

    @Override
    protected void setupProcessParameters(
        @NotNull DBRProgressMonitor monitor,
        @NotNull SETTINGS settings,
        @NotNull PROCESS_ARG arg,
        @NotNull ProcessBuilder process
    ) {
        if (!isOverrideCredentials(settings)) {
            String toolUserPassword = settings.getToolUserPassword();
            if (CommonUtils.isEmpty(toolUserPassword)) {
                toolUserPassword = getDataSourcePassword(monitor, settings);
            }

            if (CommonUtils.isNotEmpty(toolUserPassword)) {
                process.environment().put(MySQLConstants.ENV_VAR_MYSQL_PWD, toolUserPassword);
            }
        }
    }

    @Override
    @NotNull
    protected List<String> getCommandLine(@NotNull SETTINGS settings, @NotNull PROCESS_ARG arg) throws IOException {
        List<String> cmd = new ArrayList<>();
        fillProcessParameters(settings, arg, cmd);

        String toolUserName = settings.getToolUserName();
        String toolUserPassword = settings.getToolUserPassword();

        /*
         * Use credentials derived from connection configuration
         * if no username was specified by export configuration itself.
         * This is needed to avoid overriding empty password.
         */
        if (CommonUtils.isEmpty(toolUserName)) {
            toolUserName = settings.getDataSourceContainer().getActualConnectionConfiguration().getUserName();
            toolUserPassword = settings.getDataSourceContainer().getActualConnectionConfiguration().getUserPassword();
        }

        if (isOverrideCredentials(settings)) {
            Path config = createCredentialsFile(toolUserName, toolUserPassword);
            configFiles.add(config);
            cmd.add(1, DEFAULTS_FILE_OPTION + config.toAbsolutePath());
        } else if (RuntimeUtils.isWindows()
            && requiresUnicodeUsernameOptionFile(toolUserName)
            && canAddUsernameOptionFile(
                cmd, System.getenv(MySQLConstants.ENV_VAR_MYSQL_TEST_LOGIN_FILE), System.getenv(WINDOWS_APP_DATA_ENV)
            )
        ) {
            Path config = createUsernameOptionFile(toolUserName);
            configFiles.add(config);
            cmd.add(1, DEFAULTS_EXTRA_FILE_OPTION + config.toAbsolutePath());
        } else {
            cmd.add("-u");
            cmd.add(toolUserName);
        }

        NativeToolUtils.addHostAndPortParamsToCmd(settings.getDataSourceContainer(), cmd);
        cmd.removeIf(CommonUtils::isEmpty);
        return cmd;
    }

    static boolean requiresUnicodeUsernameOptionFile(@Nullable String username) {
        return username != null && !StandardCharsets.US_ASCII.newEncoder().canEncode(username);
    }

    static boolean canAddUsernameOptionFile(
        @NotNull List<String> command,
        @Nullable String loginFileOverride,
        @Nullable String appData
    ) {
        // Keep explicit defaults-file options in their original position.
        if (command.stream().skip(1).anyMatch(argument -> argument.equals(NO_DEFAULTS_OPTION)
            || argument.startsWith(DEFAULTS_FILE_OPTION)
            || argument.startsWith(DEFAULTS_EXTRA_FILE_OPTION))) {
            return false;
        }

        // Login paths take precedence over the extra option file. Keep -u in this case
        // so the selected username wins and the client still reads the login path's other options.
        try {
            if (CommonUtils.isNotEmpty(loginFileOverride)) {
                Path executableDirectory = Path.of(command.getFirst()).toAbsolutePath().getParent();
                return Files.notExists(executableDirectory.resolve(loginFileOverride));
            }
            return CommonUtils.isEmpty(appData) || Files.notExists(Path.of(appData, LOGIN_FILE_DIRECTORY, LOGIN_FILE_NAME));
        } catch (InvalidPathException e) {
            return false;
        }
    }

    @NotNull
    static Path createUsernameOptionFile(@NotNull String username) throws IOException {
        return createCredentialsFile(username, null, false);
    }

    @NotNull
    static Path createCredentialsFile(@Nullable String username, @Nullable String password) throws IOException {
        return createCredentialsFile(username, password, true);
    }

    @NotNull
    private static Path createCredentialsFile(@Nullable String username, @Nullable String password,
            boolean includePassword) throws IOException {
        Path dir = DBWorkbench.getPlatform().getTempFolder(new VoidProgressMonitor(), "mysql-native-handler"); //$NON-NLS-1$
        // Separate files avoid clobbering the credentials of another running export.
        Path cnf = Files.createTempFile(dir, "mysql-native-", ".cnf"); //$NON-NLS-1$
        // doExecute() removes each option file in its finally block; registering every
        // temporary path with deleteOnExit() would retain it for the JVM lifetime.

        try (Writer writer = Files.newBufferedWriter(cnf, StandardCharsets.UTF_8)) {
            writer.write("[client]"); //$NON-NLS-1$
            writer.write("\nuser=\"" + escapeOptionFileValue(CommonUtils.notEmpty(username)) + "\""); //$NON-NLS-1$
            if (includePassword) {
                writer.write("\npassword=\"" + escapeOptionFileValue(CommonUtils.notEmpty(password)) + "\""); //$NON-NLS-1$
            }
        } catch (IOException e) {
            Files.deleteIfExists(cnf);
            throw e;
        }

        return cnf;
    }

    @NotNull
    private static String escapeOptionFileValue(@NotNull String value) {
        return value.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t");
    }

    private boolean isOverrideCredentials(@NotNull SETTINGS settings) {
        if (settings instanceof MySQLNativeCredentialsSettings) {
            return ((MySQLNativeCredentialsSettings) settings).isOverrideCredentials();
        }
        return false;
    }
}
