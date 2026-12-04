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
package org.jkiss.dbeaver.ui.app.standalone.update;

import org.eclipse.e4.ui.model.application.ui.basic.MTrimBar;
import org.eclipse.e4.ui.model.application.ui.basic.MTrimElement;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.application.IWorkbenchWindowConfigurer;
import org.eclipse.ui.internal.WorkbenchWindow;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.app.DBPApplication;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.IWorkbenchWindowInitializer;
import org.jkiss.dbeaver.ui.services.ApplicationPolicyService;
import org.jkiss.dbeaver.ui.services.UIServiceApplicationVersionUpdater;

public class WorkbenchInitializerUpdateCheck implements IWorkbenchWindowInitializer {
    private static final String UPDATE_TOOLBAR_ID = "dbeaver-version-update";
    private static final String DATADAM_TOOLBAR_ID = "dbeaver-datadam-monitor";
    private static final String PERSPECTIVE_SPACER_ID = "PerspectiveSpacer";

    @Override
    public void initializeWorkbenchWindow(@NotNull IWorkbenchWindowConfigurer configurer) {
        positionNotificationToolbars(configurer);

        DBPApplication application = DBWorkbench.getPlatform().getApplication();
        if (isAutoupdateDisabled(application)) {
            return;
        }
        new DBeaverVersionChecker(false).schedule();
    }

    private static void positionNotificationToolbars(@NotNull IWorkbenchWindowConfigurer configurer) {
        if (!(configurer.getWindow() instanceof WorkbenchWindow window)) {
            return;
        }
        MTrimBar topTrim = window.getTopTrim();
        if (topTrim.getChildren().stream().noneMatch(element -> PERSPECTIVE_SPACER_ID.equals(element.getElementId()))) {
            return;
        }
        // TrimBarLayout uses SWT child order; moving only the model leaves the toolbars before the spacer on first launch.
        for (MTrimElement element : topTrim.getChildren()) {
            if ((UPDATE_TOOLBAR_ID.equals(element.getElementId()) || DATADAM_TOOLBAR_ID.equals(element.getElementId()))
                && element.getWidget() instanceof Control control) {
                control.moveBelow(null);
                control.getParent().layout(true, true);
            }
        }
    }

    private boolean isAutoupdateDisabled(@NotNull DBPApplication application) {
        return application.isDistributed()
            || ApplicationPolicyService.getInstance().isInstallUpdateDisabled()
            || isUpdateJobDisabledByService();
    }

    private boolean isUpdateJobDisabledByService() {
        UIServiceApplicationVersionUpdater service = DBWorkbench.findService(UIServiceApplicationVersionUpdater.class);
        return service != null && !service.isAutoUpdateEnabled();
    }
}
