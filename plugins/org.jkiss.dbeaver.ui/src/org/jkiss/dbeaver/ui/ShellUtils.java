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
package org.jkiss.dbeaver.ui;

import org.eclipse.jface.util.Util;
import org.eclipse.swt.program.Program;
import org.eclipse.ui.internal.ide.IDEInternalPreferences;
import org.eclipse.ui.internal.ide.IDEWorkbenchPlugin;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.IOUtils;

import java.awt.*;
import java.io.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;

/**
 * Utilities for interacting with the OS shell
 */
public final class ShellUtils {
    private static final Log log = Log.getLog(ShellUtils.class);
    private static final String TEST_BROWSER_EXECUTABLE_PROPERTY = "dbeaver.test.browser.executable";
    private static final String TEST_BROWSER_ARGUMENTS_PROPERTY = "dbeaver.test.browser.arguments";

    private ShellUtils() {
        // prevent constructing utility class
    }

    public static boolean launchProgram(@NotNull String path) {
        String browserExecutable = System.getProperty(TEST_BROWSER_EXECUTABLE_PROPERTY);
        if (isWebUrl(path) && browserExecutable != null && !browserExecutable.isBlank()) {
            return launchTestBrowser(browserExecutable, path);
        }
        return Program.launch(path);
    }

    private static boolean isWebUrl(@NotNull String path) {
        return path.regionMatches(true, 0, "http://", 0, 7)
            || path.regionMatches(true, 0, "https://", 0, 8);
    }

    private static boolean launchTestBrowser(@NotNull String browserExecutable, @NotNull String url) {
        List<String> command = new ArrayList<>();
        command.add(browserExecutable);

        String browserArguments = System.getProperty(TEST_BROWSER_ARGUMENTS_PROPERTY);
        if (browserArguments != null && !browserArguments.isBlank()) {
            Collections.addAll(command, browserArguments.split("\\|"));
        }
        command.add(url);

        try {
            new ProcessBuilder(command).start();
            return true;
        } catch (IOException e) {
            log.error("Error launching test browser", e);
            return false;
        }
    }

    /**
     * Opens a file under the given {@code path} using preferred for the current platform application.
     *
     * @param path path to a file to open
     * @return {@code true} on success, {@code false} on failure if the file can't be opened
     */
    public static boolean openExternalFile(@NotNull Path path) {
        try {
            if (RuntimeUtils.isMacOS()) {
                try {
                    // In recent versions of macOS, open -a Finder.app <path> no longer works for known file associations,
                    // so we have to rely on open <path>, but we can't use it for unknown associations either,
                    // as it doesn't know how to deal with them. So probe the latter first, and fall back to the former. If both fail, show an error.
                    executeWithReturnCodeCheck("open", path.toAbsolutePath().toString());
                } catch (IOException e) {
                    executeWithReturnCodeCheck("open", "-a", "Finder.app", path.toAbsolutePath().toString());
                }
                return true;
            } else if (RuntimeUtils.isLinux()) {
                executeWithReturnCodeCheck("xdg-open", path.toAbsolutePath().toString());
                return true;
            }
        } catch (IOException | InterruptedException e) {
            DBWorkbench.getPlatformUI()
                .showError(UIMessages.external_program_open_error_title, UIMessages.external_program_open_error_message, e);
            log.debug("Unable to open external program in a platform-specific way: " + e.getMessage());
        }

        try {
            Desktop.getDesktop().open(path.toFile());
            return true;
        } catch (IOException e) {
            log.error("Unable to open external file", e);
            return false;
        }
    }

    /**
     * Opens the default file system explorer and highlights the file denoted by the supplied path.
     *
     * @param path of a file to highlight
     */
    public static void showInSystemExplorer(@NotNull String path) {
        showInSystemExplorer(new File(path));
    }

    /**
     * Opens the default file system explorer and highlights the supplied file.
     *
     * @param file to highlight
     */
    public static void showInSystemExplorer(@NotNull File file) {
        try {
            final String command;
            final Process process;
            if (Util.isLinux() || Util.isMac()) {
                List<String> arguments = formShowInSystemExplorerArguments(file);
                if (arguments.isEmpty() || arguments.getFirst().isEmpty()) {
                    throw new IOException("The system explorer command is empty");
                }
                command = arguments.toString();
                process = new ProcessBuilder(arguments).start();
            } else {
                command = formShowInSystemExplorerCommand(file);
                process = Runtime.getRuntime().exec(splitCommand(command));
            }
            int code = process.waitFor();

            if (code != 0 && !Util.isWindows()) {
                log.debug("Execution of '" + command + "' failed with return code: " + code);
            }
        } catch (IOException | InterruptedException e) {
            log.debug("Error opening file in explorer", e);

            if (file.isDirectory()) {
                launchProgram(file.getAbsolutePath());
            } else {
                launchProgram(file.getParent());
            }
        }
    }

    @NotNull
    private static String[] splitCommand(@NotNull String cmd) {
        StringTokenizer st = new StringTokenizer(cmd);
        String[] ca = new String[st.countTokens()];
        for (int i = 0; st.hasMoreTokens(); i++) {
            ca[i] = st.nextToken();
        }
        return ca;
    }

    private static void executeWithReturnCodeCheck(@NotNull String... cmd) throws IOException, InterruptedException {
        final Process process = Runtime.getRuntime().exec(cmd);
        final int code = process.waitFor();

        if (code != 0) {
            final Reader reader = new BufferedReader(new InputStreamReader(process.getErrorStream()));
            final Writer writer = new StringWriter();
            IOUtils.copyText(reader, writer);

            throw new IOException("Process ended with code " + code + ": " + writer);
        }
    }

    /**
     * Adopted from {@link org.eclipse.ui.internal.ide.handlers.ShowInSystemExplorerHandler}
     */
    @NotNull
    private static List<String> formShowInSystemExplorerArguments(@NotNull File path) throws IOException {
        String command = IDEWorkbenchPlugin.getDefault().getPreferenceStore().getString(IDEInternalPreferences.WORKBENCH_SYSTEM_EXPLORER);
        File canonicalFile = path.getCanonicalFile();
        File parent = path.getParentFile();
        String parentPath = parent == null ? "" : parent.getCanonicalPath();
        String uri = canonicalFile.toURI().toString();
        // The Linux default passes the URI in a comma-separated D-Bus array.
        return RuntimeUtils.splitCommandTemplate(command, Map.of(
            "selected_resource_loc", canonicalFile.getPath(),
            "selected_resource_uri", uri.replace(",", "%2C"),
            "selected_resource_parent_loc", parentPath
        ));
    }

    /**
     * Adopted from {@link org.eclipse.ui.internal.ide.handlers.ShowInSystemExplorerHandler}
     */
    @NotNull
    private static String formShowInSystemExplorerCommand(@NotNull File path) throws IOException {
        String command = IDEWorkbenchPlugin.getDefault().getPreferenceStore().getString(IDEInternalPreferences.WORKBENCH_SYSTEM_EXPLORER);
        command = Util.replaceAll(command, "${selected_resource_loc}", path.getCanonicalPath());
        command = Util.replaceAll(command, "${selected_resource_uri}", path.getCanonicalFile().toURI().toString());
        File parent = path.getParentFile();
        if (parent != null) {
            command = Util.replaceAll(command, "${selected_resource_parent_loc}", parent.getCanonicalPath());
        }
        return command;
    }
}
