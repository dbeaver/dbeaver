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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.runtime.ui.UIServiceProjectRename;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEvent;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventResult;
import org.jkiss.dbeaver.ui.datadam.project.event.DDProjectEventService;

public class DDProjectRenameService implements UIServiceProjectRename {
    @Override
    public void afterRename(@NotNull DBPProject project) throws DBException {
        synchronizeNames(project);
    }

    public void synchronizeNames(@NotNull DBPProject project) {
        DDProjectEventService.getInstance().submit(new DDProjectEvent.SynchronizeNames(project), outcome -> UIUtils.asyncExec(() -> {
            if (outcome.status() == DDProjectEventResult.Status.SUCCESS) {
                DDProjectUIManager.getInstance().refreshProjectVisibility();
            } else if (outcome.status() == DDProjectEventResult.Status.FAILED) {
                DDUIUtils.showNotification(DDTrackingUIMessages.project_sync_title,
                    DDTrackingUIMessages.project_sync_update_failed, DBPMessageType.ERROR,
                    () -> DDUIUtils.showError(DDTrackingUIMessages.project_sync_title,
                        DDTrackingUIMessages.project_sync_update_failed, outcome.error()));
            }
        }));
    }
}
