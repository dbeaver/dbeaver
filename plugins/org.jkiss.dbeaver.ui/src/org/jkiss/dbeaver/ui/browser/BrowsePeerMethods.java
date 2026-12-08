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

import org.eclipse.swt.SWT;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.preferences.UIPreferences;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.net.MalformedURLException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;

public class BrowsePeerMethods {
    private static final Log log = Log.getLog(BrowsePeerMethods.class);

    /**
     * Checks if request can be opened in SWT browser
     *
     * @return true if request is redirectable
     */
    public static boolean canBrowseInSWTBrowser() {
        if (!PlatformUI.isWorkbenchRunning() || !isEmbeddedAuthEngineAllowed()) {
            return false;
        }
        AtomicBoolean result = new AtomicBoolean(false);
        UIUtils.syncExec(() -> {
            result.set(isInternalBrowserAvailable());
        });
        return result.get();
    }

    public static boolean isEmbeddedAuthEngineAllowed() {
        return !RuntimeUtils.isWindows() || !"IE".equalsIgnoreCase(System.getProperty(UIPreferences.SWT_BROWSER_DEFAULT_TYPE_PROPERTY));
    }

    public static int getEmbeddedAuthBrowserStyle() {
        // SWT caches its default engine; use Edge explicitly for authentication on Windows.
        return RuntimeUtils.isWindows() ? SWT.EDGE : SWT.NONE;
    }

    private static boolean isInternalBrowserAvailable() {
        // On Windows this Eclipse check may be based on the cached default, not the explicit Edge backend.
        return RuntimeUtils.isWindows() || PlatformUI.getWorkbench().getBrowserSupport().isInternalWebBrowserAvailable();
    }

    /**
     * Open URI via SWT browser API
     *
     * @param uri uri to open
     * @return was it opened successfully
     */
    public static boolean browseInSWTBrowser(@NotNull URI uri) {
        if (!PlatformUI.isWorkbenchRunning() || !isEmbeddedAuthEngineAllowed()) {
            return false;
        }
        AtomicBoolean result = new AtomicBoolean();
        UIUtils.syncExec(() -> {
            if (UIUtils.getActiveWorkbenchShell() == null || !isInternalBrowserAvailable()) {
                return;
            }
            try {
                result.set(BrowserPopup.openBrowser("redirect.auth", uri.toURL()).isNavigating());
            } catch (MalformedURLException e) {
                log.warn("Error redirecting request to embedded browser");
            }
        });
        return result.get();
    }
}
