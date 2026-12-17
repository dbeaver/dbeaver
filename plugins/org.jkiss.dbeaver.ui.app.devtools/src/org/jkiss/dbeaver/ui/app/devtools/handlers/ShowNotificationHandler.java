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
package org.jkiss.dbeaver.ui.app.devtools.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchWindow;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.EnterNameDialog;
import org.jkiss.dbeaver.ui.internal.UIMessages;

public class ShowNotificationHandler extends AbstractHandler {
    private static final int MINIMIZE_DELAY_MILLIS = 500;
    private static String lastMessage = UIMessages.devtools_notification_message;

    @Override
    @Nullable
    public Object execute(@NotNull ExecutionEvent event) {
        IWorkbenchWindow workbenchWindow = UIUtils.findActiveWorkbenchWindow();
        Shell workbenchShell = workbenchWindow == null ? null : workbenchWindow.getShell();
        if (workbenchShell == null || workbenchShell.isDisposed()) {
            return null;
        }

        TestNotificationDialog dialog = new TestNotificationDialog(workbenchShell);
        String message = dialog.chooseName();
        if (message == null) {
            return null;
        }
        lastMessage = message;
        Runnable showNotification = () -> DBWorkbench.getPlatformUI().showNotification(
            UIMessages.devtools_notification_title, message, false, null
        );
        if (dialog.minimizeOnConfirm && !workbenchShell.isDisposed()) {
            workbenchShell.setMinimized(true);
            UIUtils.timerExec(MINIMIZE_DELAY_MILLIS, showNotification);
        } else {
            showNotification.run();
        }
        return null;
    }

    private static final class TestNotificationDialog extends EnterNameDialog {
        private Button minimizeWorkbench;
        private boolean minimizeOnConfirm;

        private TestNotificationDialog(@NotNull Shell parentShell) {
            super(parentShell, UIMessages.devtools_notification_prompt, lastMessage);
        }

        @NotNull
        @Override
        protected String createTitle() {
            return UIMessages.devtools_notification_title;
        }

        @Override
        protected void createControlsAfterName(@NotNull Composite composite) {
            minimizeWorkbench = UIUtils.createCheckbox(composite, UIMessages.devtools_notification_minimize_workbench, false);
        }

        @Override
        protected void okPressed() {
            minimizeOnConfirm = minimizeWorkbench.getSelection();
            super.okPressed();
        }
    }
}
