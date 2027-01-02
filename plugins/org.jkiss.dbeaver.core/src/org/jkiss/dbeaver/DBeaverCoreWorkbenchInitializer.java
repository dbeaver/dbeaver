/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver;

import org.eclipse.ui.application.IWorkbenchWindowConfigurer;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.access.DBAPermissionRealm;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.IWorkbenchWindowInitializer;
import org.jkiss.dbeaver.ui.preferences.PrefPageConnectionTypes;
import org.jkiss.dbeaver.ui.preferences.PrefPageConnectionsGeneral;
import org.jkiss.dbeaver.ui.preferences.PrefPageGlobalProjectNetworkProfiles;
import org.jkiss.dbeaver.ui.preferences.PrefPageTransactions;
import org.jkiss.dbeaver.ui.workbench.WorkbenchUtils;

public class DBeaverCoreWorkbenchInitializer implements IWorkbenchWindowInitializer {
    @Override
    public void initializeWorkbenchWindow(@NotNull IWorkbenchWindowConfigurer configurer) {
        var workspace = DBWorkbench.getPlatform().getWorkspace();
        if (!workspace.hasRealmPermission(RMConstants.PERMISSION_CONFIGURATION_MANAGER)) {
            WorkbenchUtils.removePreferencePages(PrefPageConnectionsGeneral.PAGE_ID + "/" + PrefPageConnectionTypes.PAGE_ID);
            WorkbenchUtils.removePreferencePages(PrefPageConnectionsGeneral.PAGE_ID + "/" + PrefPageTransactions.PAGE_ID);
        }
        if (!workspace.hasRealmPermission(DBAPermissionRealm.PERMISSION_ADMIN)) {
            WorkbenchUtils.removePreferencePages(PrefPageConnectionsGeneral.PAGE_ID + "/" + PrefPageGlobalProjectNetworkProfiles.PAGE_ID);
        }
    }
}
