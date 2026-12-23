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
package org.jkiss.dbeaver.ui.datadam.management;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.datadam.transport.DDConnectionMonitor;
import org.jkiss.dbeaver.model.impl.GlobalPropertyTester;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.ai.preferences.McpConnectionsPreferencePage;
import org.jkiss.dbeaver.ui.datadam.DBDamTokenUIManager;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;
import org.jkiss.dbeaver.ui.datadam.project.navigator.DDProjectSyncPropertyTester;
import org.jkiss.dbeaver.utils.PrefUtils;
import org.jkiss.utils.ArrayUtils;

import java.lang.reflect.InvocationTargetException;

public final class DDManagementActions {
    public static final String PREFERENCE_PAGE = "org.jkiss.dbeaver.preferences.synchronization";

    private DDManagementActions() {
    }

    public static void configure() {
        String[] pages = {PREFERENCE_PAGE, PREFERENCE_PAGE + ".projects"};
        DDRemoteDamSettings settings = DBDamSettingsStore.getInstance().getSettings();
        if (DDProductConfig.isIntegrationEnabled() && settings != null
            && settings.isEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true, false)) {
            pages = ArrayUtils.add(String.class, pages, McpConnectionsPreferencePage.PAGE_ID);
        }
        UIUtils.showPreferencesFor(UIUtils.getActiveWorkbenchShell(), null, pages);
    }

    public static void setIntegrationEnabled(boolean enabled) {
        DDProductConfig.setIntegrationEnabled(enabled);
        PrefUtils.savePreferenceStore(DBWorkbench.getPlatform().getPreferenceStore());
        ActionUtils.evaluatePropertyState(GlobalPropertyTester.NAMESPACE + "." + GlobalPropertyTester.PROP_HAS_PREFERENCE);
        DDProjectSyncPropertyTester.firePropertyChange();
        AbstractJob job = new AbstractJob(DDTrackingUIMessages.integration_enabled) {
            @Override
            @NotNull
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                try {
                    DBDamSessionService.getInstance();
                    boolean active = DDProductConfig.isIntegrationEnabled();
                    if (active) {
                        DBDamTokenManager.getInstance().load();
                    }
                    return Status.OK_STATUS;
                } catch (DBException e) {
                    showError(e);
                    return Status.CANCEL_STATUS;
                }
            }
        };
        job.setSystem(true);
        job.schedule();
    }

    public static void toggleLogin() {
        boolean signedIn = DBDamTokenManager.getInstance().getStatus() == DBDamTokenManager.Status.SIGNED_IN;
        if (signedIn && !confirmSignOut(UIUtils.getActiveWorkbenchShell())) {
            return;
        }
        if (signedIn) {
            if (DDProductConfig.isIntegrationEnabled()) {
                try {
                    DDUIUtils.runWithProgressBlocking(DDTrackingUIMessages.sync_preference_page_desktop_sign_out, monitor -> {
                        try {
                            DDProjectKeyUIManager.getInstance().signOut();
                        } catch (DBException e) {
                            throw new InvocationTargetException(e);
                        }
                    });
                } catch (InvocationTargetException e) {
                    DDUIUtils.showError(DDTrackingUIMessages.sync_preference_page_title,
                        DDTrackingUIMessages.sync_preference_page_logout_failed, e.getTargetException());
                }
            }
            return;
        }
        try {
            UIUtils.runInProgressDialog(monitor -> {
                if (!DDProductConfig.isIntegrationEnabled()) {
                    return;
                }
                try {
                    DBDamTokenUIManager.getInstance().signIn(monitor);
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            DBWorkbench.getPlatformUI().showError(DDTrackingUIMessages.sync_preference_page_title,
                DDTrackingUIMessages.sync_preference_page_login_failed, e.getTargetException());
        }
    }

    public static boolean confirmSignOut(@NotNull Shell shell) {
        return UIUtils.confirmAction(shell,
            DDTrackingUIMessages.sync_preference_page_logout_confirm_title,
            DBDamKeyBundleService.getInstance().getBundle().bundle() == null
                ? DDTrackingUIMessages.sync_preference_page_logout_confirm_message
                : DDTrackingUIMessages.sync_preference_page_project_deletion_confirm_message);
    }

    @Nullable
    public static DDConnectionMonitor getMonitor() {
        try {
            return DBDamSessionService.getInstance().getMonitor();
        } catch (DBException e) {
            return null;
        }
    }

    public static void showError(@NotNull Throwable error) {
        UIUtils.asyncExec(() -> DBWorkbench.getPlatformUI().showError(
            DDTrackingUIMessages.sync_preference_page_title, error.getMessage(), error));
    }
}
