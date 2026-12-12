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
package org.jkiss.dbeaver.ui.datadam;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IWorkbenchWindow;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.BaseDialog;
import org.jkiss.dbeaver.utils.GeneralUtils;

final class DDProtocolVersionDialog extends BaseDialog {
    // The local application binds this Help menu command to its version checker.
    private static final String CHECK_FOR_UPDATES_COMMAND = "org.eclipse.equinox.p2.ui.sdk.update";

    @Nullable
    private final IWorkbenchWindow window;
    @NotNull
    private final String message;

    DDProtocolVersionDialog(@Nullable IWorkbenchWindow window, @NotNull String message) {
        super(window == null ? null : window.getShell(), GeneralUtils.getProductName(), null);
        this.window = window;
        this.message = message;
    }

    @NotNull
    @Override
    protected Composite createDialogArea(@NotNull Composite parent) {
        Composite area = super.createDialogArea(parent);
        ((GridLayout) area.getLayout()).numColumns = 2;
        Label icon = new Label(area, SWT.NONE);
        icon.setImage(area.getDisplay().getSystemImage(SWT.ICON_ERROR));
        icon.setLayoutData(new GridData(SWT.BEGINNING, SWT.TOP, false, false));

        Composite content = UIUtils.createPlaceholder(area, 1, 0);
        content.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
        Label label = new Label(content, SWT.WRAP);
        label.setText(message);
        GridData layout = new GridData(SWT.FILL, SWT.CENTER, true, false);
        layout.widthHint = convertWidthInCharsToPixels(55);
        label.setLayoutData(layout);

        String commandName = ActionUtils.findCommandName(CHECK_FOR_UPDATES_COMMAND);
        if (window != null && commandName != null && ActionUtils.isCommandEnabled(CHECK_FOR_UPDATES_COMMAND, window)) {
            var link = UIUtils.createLink(content, "<a>" + commandName + "</a>", SelectionListener.widgetSelectedAdapter(event -> {
                if (close()) {
                    UIUtils.asyncExec(() -> ActionUtils.runCommand(CHECK_FOR_UPDATES_COMMAND, window));
                }
            }));
            GridData linkLayout = new GridData();
            linkLayout.verticalIndent = UIUtils.getFontHeight(label);
            link.setLayoutData(linkLayout);
        }
        return area;
    }

    @Override
    protected void createButtonsForButtonBar(@NotNull Composite parent) {
        createButton(parent, IDialogConstants.OK_ID, IDialogConstants.CLOSE_LABEL, true);
    }
}
