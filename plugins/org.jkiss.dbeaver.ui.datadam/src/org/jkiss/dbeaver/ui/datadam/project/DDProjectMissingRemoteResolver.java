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
package org.jkiss.dbeaver.ui.datadam.project;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventService;

/** Resolves a missing server project by asking what to do with its local copy. */
public final class DDProjectMissingRemoteResolver {
    private final DDProjectEventService eventService = DDProjectEventService.getInstance();

    public DDProjectMissingRemoteResolver() {
    }

    public void resolve(@NotNull DBPProject project, @NotNull Shell shell, @NotNull Runnable onComplete) {
        if (shell.isDisposed()) {
            return;
        }
        DDProjectEvent<?> event;
        if (project.getWorkspace().getActiveProject() == project) {
            MessageDialog.openInformation(shell, DDTrackingUIMessages.project_sync_deleted_title,
                NLS.bind(DDTrackingUIMessages.project_sync_deleted_active_message, project.getName()));
            event = new DDProjectEvent.Unbind(project);
        } else {
            int choice = new MessageDialog(shell, DDTrackingUIMessages.project_sync_deleted_title, null,
                NLS.bind(DDTrackingUIMessages.project_sync_deleted_message, project.getName()),
                MessageDialog.WARNING, 2,
                new String[] {
                    DDTrackingUIMessages.project_sync_deleted_delete_local,
                    DDTrackingUIMessages.project_sync_deleted_keep_local,
                    IDialogConstants.CANCEL_LABEL
                }).open();
            if (choice != 0 && choice != 1) {
                return;
            }
            event = choice == 0 ? new DDProjectEvent.DeleteLocal(project) : new DDProjectEvent.Unbind(project);
        }
        submit(event, shell, onComplete);
    }

    private <R> void submit(@NotNull DDProjectEvent<R> event, @NotNull Shell shell, @NotNull Runnable onComplete) {
        eventService.submit(event, result -> UIUtils.asyncExec(() -> {
            if (shell.isDisposed()) {
                return;
            }
            if (result.status() == DDProjectEventResult.Status.FAILED) {
                MessageDialog.openError(shell, DDTrackingUIMessages.project_sync_deleted_title,
                    DDTrackingUIMessages.project_sync_deleted_failed + "\n" + result.error().getMessage());
            }
            onComplete.run();
        }));
    }
}
