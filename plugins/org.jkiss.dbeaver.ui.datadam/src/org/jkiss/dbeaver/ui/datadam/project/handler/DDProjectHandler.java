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

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.navigator.NavigatorUtils;

/** Navigator selection and notifications shared by DataDam project commands. */
abstract class DDProjectHandler extends AbstractHandler {
    @NotNull
    protected final DDProjectUIManager uiManager;

    protected DDProjectHandler() {
        this(DDProjectUIManager.getInstance());
    }

    protected DDProjectHandler(@NotNull DDProjectUIManager uiManager) {
        this.uiManager = uiManager;
    }

    @Nullable
    @Override
    public final Object execute(@NotNull ExecutionEvent event) {
        DBPProject project = NavigatorUtils.getSelectedProject(
            HandlerUtil.getCurrentSelection(event), HandlerUtil.getActivePart(event));
        if (project != null) {
            handleProject(project, HandlerUtil.getActiveShell(event));
        }
        return null;
    }

    /** Invoked on the UI thread, either by a navigator command or after a server notification. */
    public final void handleProject(@NotNull DBPProject project, @NotNull Shell shell) {
        if (!uiManager.isProjectSyncReady()) {
            return;
        }
        doHandleProject(project, shell);
    }

    protected abstract void doHandleProject(@NotNull DBPProject project, @NotNull Shell shell);

    protected void showMessage(@NotNull DBPProject project, @NotNull String message) {
        DDUIUtils.showNotification(projectTitle(project), message, DBPMessageType.INFORMATION, null);
    }

    protected void showError(@NotNull DBPProject project, @NotNull String message, @NotNull Throwable error) {
        String title = projectTitle(project);
        DDUIUtils.showNotification(title, message, DBPMessageType.ERROR,
            () -> DDUIUtils.showError(title, message, error));
    }

    @NotNull
    protected String projectTitle(@NotNull DBPProject project) {
        return NLS.bind(DDTrackingUIMessages.project_sync_conflict_project, project.getName());
    }
}
