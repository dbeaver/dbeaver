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
package org.jkiss.dbeaver.ui.browser;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.ShellUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

public final class BrowserLauncher {
    private BrowserLauncher() {
    }

    public static boolean openExternal(@NotNull String url) {
        try {
            if (!isWebUrl(url)) {
                return ShellUtils.launchProgram(url);
            }
            openWebUrl(url, false);
            return true;
        } catch (IOException e) {
            UIUtils.runInUIThread(() -> DBWorkbench.getPlatformUI().showError(
                UIMessages.external_program_open_error_title, UIMessages.external_program_open_error_message, e));
            return false;
        }
    }

    public static void openExternal(@NotNull URI uri) throws IOException {
        open(uri, false);
    }

    /** Opens an authorization link using the selected profile, including Embedded. */
    public static void open(@NotNull URI uri) throws IOException {
        open(uri, true);
    }

    private static void open(@NotNull URI uri, boolean allowEmbedded) throws IOException {
        String url = uri.toString();
        if (!isWebUrl(url)) {
            throw new IOException("Expected an HTTP or HTTPS browser URL");
        }
        openWebUrl(url, allowEmbedded);
    }

    /** Returns false to let the original AWT peer handle the request. */
    public static boolean browseFromAwt(@NotNull URI uri, boolean nativeBrowseSupported) throws IOException {
        String url = uri.toString();
        if (!isWebUrl(url)) {
            return false;
        }
        BrowserProfiles.Settings settings = BrowserProfiles.getSettings();
        if (nativeBrowseSupported && BrowserProfiles.SYSTEM_ID.equals(settings.defaultId())) {
            return false;
        }
        openWebUrl(url, true, settings);
        return true;
    }

    private static void openWebUrl(@NotNull String url, boolean allowEmbedded) throws IOException {
        openWebUrl(url, allowEmbedded, BrowserProfiles.getSettings());
    }

    private static void openWebUrl(
        @NotNull String url,
        boolean allowEmbedded,
        @NotNull BrowserProfiles.Settings settings
    ) throws IOException {
        BrowserProfile profile = settings.customDefault();
        if (profile != null) {
            try {
                if (!Path.of(profile.executable()).isAbsolute()) {
                    throw new IOException("The browser executable path must be absolute");
                }
                new ProcessBuilder(profile.command(url))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            } catch (IOException | IllegalArgumentException | SecurityException e) {
                throw new IOException("Could not start browser profile " + profile.name(), e);
            }
            return;
        }
        if (allowEmbedded && BrowserProfiles.EMBEDDED_ID.equals(settings.defaultId())
            && BrowsePeerMethods.browseInSWTBrowser(URI.create(url))) {
            return;
        }
        if (!ShellUtils.launchProgram(url)) {
            throw new IOException("Could not open the system browser");
        }
    }

    private static boolean isWebUrl(@NotNull String url) {
        return url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8);
    }
}
