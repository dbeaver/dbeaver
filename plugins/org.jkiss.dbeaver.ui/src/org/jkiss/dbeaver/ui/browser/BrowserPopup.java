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
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.AbstractPopupPanel;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.net.URI;
import java.net.URL;

public class BrowserPopup extends AbstractPopupPanel {
    private static final Log log = Log.getLog(BrowserPopup.class);
    private static final String LEGACY_POPUP_ID_PREFIX = BrowserPopup.class.getName() + ".";

    private String url;
    private Browser browser;

    static boolean openAuthBrowser(@NotNull Shell parent, @NotNull URI uri) {
        return new BrowserPopup(parent, uri.toString()).openIfNavigationAccepted();
    }

    /** @deprecated Use {@link BrowserLauncher#open(URI, Composite)} for authorization links. */
    @Deprecated
    @NotNull
    public static BrowserPopup openBrowser(@NotNull String id, @NotNull URL url) {
        Shell parent = UIUtils.getActiveShell();
        String key = LEGACY_POPUP_ID_PREFIX + id;
        for (Shell shell : parent.getDisplay().getShells()) {
            if (shell.getData(key) instanceof BrowserPopup popup) {
                popup.navigate(url.toString());
                return popup;
            }
        }
        BrowserPopup popup = new BrowserPopup(parent, url.toString());
        if (popup.openIfNavigationAccepted()) {
            Shell shell = popup.getShell();
            if (shell != null && !shell.isDisposed()) {
                shell.setData(key, popup);
            }
        }
        return popup;
    }

    private boolean openIfNavigationAccepted() {
        create();
        if (!navigate(url)) {
            close();
            return false;
        }
        open();
        return true;
    }

    private boolean navigate(@NotNull String target) {
        try {
            if (browser != null && !browser.isDisposed() && browser.setUrl(target)) {
                url = target;
                return true;
            }
        } catch (SWTException e) {
            log.error("Could not navigate the embedded browser", e);
        }
        return false;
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
        } catch (SWTError | SWTException e) {
            log.error("Could not open the embedded browser", e);
        }
        return composite;
    }

    private BrowserPopup(@NotNull Shell parentShell, @NotNull String url) {
        super(parentShell, "Browser");
        this.url = url;
        setModeless(false);
        setBlockOnOpen(false);
        setShellStyle(SWT.CLOSE | SWT.MAX | SWT.TITLE | SWT.BORDER | SWT.RESIZE);
    }

    @Override
    protected void createButtonsForLeftButtonBar(@NotNull Composite parent) {
        createButton(parent, IDialogConstants.DETAILS_ID, UIMessages.dialog_auth_code_copy_link_label, false);
    }

    @Override
    protected void buttonPressed(int buttonId) {
        if (buttonId == IDialogConstants.DETAILS_ID) {
            UIUtils.setClipboardContents(getShell().getDisplay(), TextTransfer.getInstance(), url);
            return;
        }
        super.buttonPressed(buttonId);
    }
}
