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

import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.preferences.UIPreferences;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;

public class BrowsePeerMethods {
    private static final Log log = Log.getLog(BrowsePeerMethods.class);

    /**
     * @deprecated Use {@link BrowserLauncher#open(URI, Composite)} to honor browser preferences.
     */
    @Deprecated
    public static boolean canBrowseInSWTBrowser() {
        if (!BrowserProfiles.EMBEDDED_ID.equals(BrowserProfiles.getSettings().defaultId())
            || !PlatformUI.isWorkbenchRunning() || !isEmbeddedAuthEngineAllowed()) {
            return false;
        }
        AtomicBoolean result = new AtomicBoolean(false);
        UIUtils.syncExec(() -> result.set(isInternalBrowserAvailable()));
        return result.get();
    }

    private static boolean isEmbeddedAuthEngineAllowed() {
        return !RuntimeUtils.isWindows() || !"IE".equalsIgnoreCase(System.getProperty(UIPreferences.SWT_BROWSER_DEFAULT_TYPE_PROPERTY));
    }

    static int getEmbeddedAuthBrowserStyle() {
        // SWT caches its default engine; use Edge explicitly for authentication on Windows.
        return RuntimeUtils.isWindows() ? SWT.EDGE : SWT.NONE;
    }

    private static boolean isInternalBrowserAvailable() {
        // On Windows this Eclipse check may be based on the cached default, not the explicit Edge backend.
        return RuntimeUtils.isWindows() || PlatformUI.getWorkbench().getBrowserSupport().isInternalWebBrowserAvailable();
    }

    /**
     * @deprecated Use {@link BrowserLauncher#open(URI, Composite)} to honor browser preferences and fallback.
     */
    @Deprecated
    public static boolean browseInSWTBrowser(@NotNull URI uri) {
        if (!BrowserProfiles.EMBEDDED_ID.equals(BrowserProfiles.getSettings().defaultId())) {
            return false;
        }
        try {
            BrowserLauncher.open(uri, null);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static boolean openEmbedded(@NotNull URI uri, @Nullable Composite parent) {
        if (!isEmbeddedAuthEngineAllowed()) {
            return false;
        }
        AtomicBoolean result = new AtomicBoolean();
        UIUtils.syncExec(() -> {
            if (parent != null) {
                result.set(!parent.isDisposed() && openInline(uri, parent));
            } else if (PlatformUI.isWorkbenchRunning() && isInternalBrowserAvailable()) {
                Shell shell = UIUtils.getActiveShell();
                result.set(shell != null && BrowserPopup.openAuthBrowser(shell, uri));
            }
        });
        return result.get();
    }

    private static boolean openInline(@NotNull URI uri, @NotNull Composite parent) {
        Browser browser = null;
        try {
            browser = new Browser(parent, getEmbeddedAuthBrowserStyle());
            GridDataFactory.fillDefaults().grab(true, true).hint(700, 500).applyTo(browser);
            if (browser.setUrl(uri.toString())) {
                return true;
            }
        } catch (SWTError | SWTException e) {
            log.debug("Embedded sign-in browser is unavailable", e);
        }
        if (browser != null && !browser.isDisposed()) {
            browser.dispose();
        }
        return false;
    }
}
