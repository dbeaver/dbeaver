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
package org.jkiss.dbeaver.ui.datadam.project.handler;

import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectEditDialog;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventService;

public class DDProjectShareHandler extends DDProjectHandler {
    @Override
    protected void handle(@NotNull ExecutionEvent event, @NotNull DBPProject project) {
        Shell shell = HandlerUtil.getActiveShell(event);
        DDProjectEditDialog<DBPProject> dialog = new DDProjectEditDialog<>(
            shell, DDTrackingUIMessages.projects_connect,
            project, project.getName(), project.getDescription());
        if (dialog.open() != Window.OK) {
            return;
        }
        var details = dialog.getDetails();
        DDProjectEventService.getInstance().submit(
            new DDProjectEvent.Share(details.project(), details.name(), details.description()),
            outcome -> UIUtils.asyncExec(() -> {
                if (!shell.isDisposed()) {
                    showShareResult(project, outcome);
                }
            }));
    }

    private void showShareResult(@NotNull DBPProject project, @NotNull DDProjectEventResult<?> outcome) {
        // A failed upload may still have created the local binding.
        uiManager.refreshProjectVisibility();
        if (outcome.status() == DDProjectEventResult.Status.SUCCESS) {
            showMessage(project, DDTrackingUIMessages.project_sync_share_success);
        } else if (outcome.status() == DDProjectEventResult.Status.FAILED) {
            showError(project, DDTrackingUIMessages.project_sync_share_failed, outcome.error());
        }
    }
}
