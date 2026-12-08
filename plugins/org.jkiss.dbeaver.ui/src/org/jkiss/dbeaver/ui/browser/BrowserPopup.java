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

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.AbstractPopupPanel;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.net.URL;
import java.util.HashMap;
import java.util.Map;

public class BrowserPopup extends AbstractPopupPanel {
    private static final Log log = Log.getLog(BrowserPopup.class);
    private static final Map<String, BrowserPopup> browserRegistry = new HashMap<>();

    private final String id;
    private URL url;
    private Browser browser;
    private boolean navigating;

    @NotNull
    public static BrowserPopup openBrowser(@NotNull String id, @NotNull URL url) {
        BrowserPopup browser = browserRegistry.get(id);
        if (browser != null && !browser.getContents().isDisposed()) {
            browser.navigating = browser.browser.setUrl(url.toString());
            if (browser.navigating) {
                browser.url = url;
            }
            return browser;
        } else {
            BrowserPopup browserPopup = new BrowserPopup(UIUtils.getActiveShell(), id, url);
            browserPopup.create();
            if (browserPopup.navigating) {
                browserRegistry.put(id, browserPopup);
                browserPopup.open();
            } else {
                browserPopup.close();
            }
            return browserPopup;
        }
    }

    boolean isNavigating() {
        return navigating;
    }

    @Override
    @NotNull
    protected Composite createDialogArea(@NotNull Composite parent) {
        Composite composite = UIUtils.createComposite(parent, 1);
        GridData gd = new GridData(GridData.FILL_BOTH);
        gd.heightHint = 500;
        gd.widthHint = 800;
        composite.setLayoutData(gd);
        try {
            browser = new Browser(composite, BrowsePeerMethods.getEmbeddedAuthBrowserStyle());
            gd = new GridData(GridData.FILL_BOTH);
            gd.widthHint = 600;
            gd.heightHint = 500;
            browser.setLayoutData(gd);
            navigating = browser.setUrl(url.toString());
        } catch (SWTError | SWTException e) {
            log.error("Could not open the embedded browser", e);
        }
        return composite;
    }

    private BrowserPopup(@NotNull Shell parentShell, @NotNull String id, @NotNull URL url) {
        super(parentShell, "Browser");
        this.id = id;
        this.url = url;
        setModeless(false);
        setBlockOnOpen(false);
        setShellStyle(SWT.CLOSE | SWT.MAX | SWT.TITLE | SWT.BORDER | SWT.RESIZE);
    }

    @Override
    protected void createButtonsForLeftButtonBar(@NotNull Composite parent) {
        createButton(parent, IDialogConstants.DETAILS_ID, UIMessages.popup_open_browser_open_external_browser, false);
    }

    @Override
    protected void buttonPressed(int buttonId) {
        if (buttonId == IDialogConstants.DETAILS_ID) {
            if (BrowserLauncher.openExternal(url.toString())) {
                close();
            }
        }
        super.buttonPressed(buttonId);
    }

    @Override
    public boolean close() {
        browserRegistry.remove(id);
        return super.close();
    }
}
