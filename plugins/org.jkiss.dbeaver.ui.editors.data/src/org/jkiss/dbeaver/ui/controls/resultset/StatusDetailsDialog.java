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
package org.jkiss.dbeaver.ui.controls.resultset;

import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseAdapter;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.dialogs.AbstractPopupPanel;
import org.jkiss.dbeaver.ui.dialogs.ViewExceptionDialog;
import org.jkiss.utils.CommonUtils;

import java.util.List;

class StatusDetailsDialog extends AbstractPopupPanel {

    private static final String DIALOG_ID = "DBeaver.StatusDetailsDialog";//$NON-NLS-1$

    private final List<Throwable> warnings;
    private final String message;
    private Table warnTable;

    static void show(@NotNull Shell parent, @NotNull String message, @NotNull List<Throwable> warnings) {
        for (Shell shell : parent.getDisplay().getShells()) {
            if (shell.getData() instanceof StatusDetailsDialog dialog) {
                if (shell.getParent() == parent && dialog.message.equals(message) && dialog.warnings.equals(warnings)) {
                    shell.setMinimized(false);
                    shell.forceActive();
                    return;
                }
                if (!dialog.close()) {
                    return;
                }
                break;
            }
        }
        new StatusDetailsDialog(parent, message, warnings).open();
    }

    private StatusDetailsDialog(@NotNull Shell shell, @NotNull String message, @NotNull List<Throwable> warnings) {
        super(shell, ResultSetMessages.dialog_title_status_details);
        this.warnings = List.copyOf(warnings);
        this.message = message;
        setModeless(true);
    }

    @NotNull
    @Override
    protected IDialogSettings getDialogBoundsSettings()
    {
        return UIUtils.getDialogSettings(DIALOG_ID);
    }

    @NotNull
    @Override
    protected Composite createDialogArea(@NotNull Composite parent) {
        Composite composite = super.createDialogArea(parent);
        UIUtils.createControlLabel(composite, ResultSetMessages.dialog_control_label_massage);
        Text messageText = new Text(composite, SWT.BORDER | SWT.WRAP | SWT.V_SCROLL | SWT.READ_ONLY);
        messageText.setText(message);
        GridData messageData = new GridData(GridData.FILL_BOTH);
        messageData.widthHint = 300;
        messageData.heightHint = 100;
        messageData.minimumWidth = 100;
        messageData.minimumHeight = 100;
        messageText.setLayoutData(messageData);
        if (!CommonUtils.isEmpty(warnings)) {
            // Create warnings table
            UIUtils.createControlLabel(composite, "Warnings");
            warnTable = new Table(composite, SWT.BORDER | SWT.FULL_SELECTION);
            TableColumn exColumn = UIUtils.createTableColumn(warnTable, SWT.NONE, "Exception");
            TableColumn msgColumn = UIUtils.createTableColumn(warnTable, SWT.NONE, "Message");
            warnTable.setLinesVisible(true);
            GridData gd = new GridData(GridData.FILL_BOTH);
            gd.minimumHeight = 100;
            warnTable.setLayoutData(gd);
            for (Throwable ex : warnings) {
                TableItem warnItem = new TableItem(warnTable, SWT.NONE);
                warnItem.setText(0, ex.getClass().getName());
                if (ex.getMessage() != null) {
                    warnItem.setText(1, ex.getMessage());
                }
                warnItem.setData(ex);
            }
            exColumn.pack();
            msgColumn.pack();
            warnTable.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseDoubleClick(MouseEvent e) {
                    openWarning();
                }
            });
            warnTable.addTraverseListener(e -> {
                if (e.detail == SWT.TRAVERSE_RETURN) {
                    openWarning();
                    e.doit = false;
                }
            });
        }
        closeOnFocusLost();
        return composite;
    }

    private void openWarning() {
        TableItem[] selection = warnTable.getSelection();
        if (selection.length == 0) {
            return;
        }
        Throwable error = (Throwable) selection[0].getData();
        ViewExceptionDialog veDialog = new ViewExceptionDialog(getShell(), error);
        veDialog.open();
    }

}
