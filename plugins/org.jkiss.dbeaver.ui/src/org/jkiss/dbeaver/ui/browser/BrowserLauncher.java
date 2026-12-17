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

import org.eclipse.swt.SWTException;
import org.eclipse.swt.widgets.Composite;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.ShellUtils;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

public final class BrowserLauncher {
    private BrowserLauncher() {
    }

    /** Whether a provider with its own opener needs to delegate to DBeaver. */
    public static boolean hasOverride() {
        return !BrowserProfiles.SYSTEM_ID.equals(BrowserProfiles.getSettings().defaultId());
    }

    /** Opens an authorization link using the selected profile. The optional parent hosts an embedded browser. */
    public static void open(@NotNull URI uri, @Nullable Composite embeddedParent) throws IOException {
        if (!isWebUri(uri)) {
            throw new IOException("Expected an HTTP or HTTPS browser URL");
        }
        BrowserProfiles.Settings settings = BrowserProfiles.getSettings();
        BrowserProfile profile = settings.customDefault();
        if (profile != null) {
            launchCustom(uri, profile);
        } else if (!BrowserProfiles.EMBEDDED_ID.equals(settings.defaultId()) || !BrowsePeerMethods.openEmbedded(uri, embeddedParent)) {
            launchSystem(uri);
        }
    }

    private static void launchCustom(@NotNull URI uri, @NotNull BrowserProfile profile) throws IOException {
        try {
            if (!Path.of(profile.executable()).isAbsolute()) {
                throw new IOException("The browser executable path must be absolute");
            }
            new ProcessBuilder(profile.command(uri.toString()))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        } catch (IOException | IllegalArgumentException | SecurityException e) {
            throw new IOException("Could not start browser profile " + profile.name(), e);
        }
    }

    private static void launchSystem(@NotNull URI uri) throws IOException {
        try {
            if (!ShellUtils.launchProgram(uri.toString())) {
                throw new IOException("Could not open the system browser");
            }
        } catch (SWTException e) {
            throw new IOException("Could not open the system browser", e);
        }
    }

    public static boolean isWebUri(@NotNull URI uri) {
        return uri.getHost() != null
            && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
    }
}
