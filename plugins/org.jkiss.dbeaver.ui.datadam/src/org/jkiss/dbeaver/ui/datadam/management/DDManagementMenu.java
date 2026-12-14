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
import com.dbeaver.datadam.dam.remote.api.service.web.DDAccountService;
import com.dbeaver.datadam.dam.remote.api.service.web.DDDamService;
import com.dbeaver.datadam.sso.api.DDPermissionIds;
import org.eclipse.jface.action.*;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.actions.CompoundContributionItem;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.ai.preferences.McpConnectionsPreferencePage;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.dialogs.WizardDialogModeless;

import java.util.ArrayList;
import java.util.List;

public class DDManagementMenu extends CompoundContributionItem {
    private static final String SYNC_ALL_COMMAND_ID = "org.jkiss.dbeaver.datadam.commands.project.syncAll";

    @Override
    @NotNull
    protected IContributionItem[] getContributionItems() {
        boolean enabled = DDProductConfig.isIntegrationEnabled();
        boolean signedIn = DBDamTokenManager.getInstance().getStatus() == DBDamTokenManager.Status.SIGNED_IN;
        Action login = action(signedIn ? DDTrackingUIMessages.sync_preference_page_desktop_sign_out
            : DDTrackingUIMessages.sync_preference_page_desktop_sign_in, IAction.AS_PUSH_BUTTON, DDManagementActions::toggleLogin);
        login.setEnabled(enabled);
        if (!signedIn) {
            return new IContributionItem[] {new ActionContributionItem(login)};
        }
        var window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        var page = window.getActivePage();
        Action configure = action(DDTrackingUIMessages.configuration, IAction.AS_PUSH_BUTTON, DDManagementActions::configure);
        Action tracking = action(DDTrackingUIMessages.tracking_title, IAction.AS_CHECK_BOX, () -> {
            var view = page.findView(DDTrackingView.ID);
            if (view != null && page.isPartVisible(view)) {
                page.hideView(view);
            } else {
                DDTrackingView.show();
            }
        });
        var view = page.findView(DDTrackingView.ID);
        tracking.setChecked(view != null && page.isPartVisible(view));
        Action manageConnections = action(DDTrackingUIMessages.manage_database_connections, IAction.AS_PUSH_BUTTON,
            () -> {
                try {
                    WizardDialogModeless.showPage(UIUtils.getActiveWorkbenchShell(), McpConnectionsPreferencePage.PAGE_ID);
                } catch (DBException e) {
                    DDManagementActions.showError(e);
                }
            });
        manageConnections.setEnabled(false);
        Action mcp = new Action(DDTrackingUIMessages.sync_preference_page_mcp_enabled, IAction.AS_CHECK_BOX) {
            @Override
            public void run() {
                if (!DDProductConfig.isIntegrationEnabled()
                    || DBDamTokenManager.getInstance().getStatus() != DBDamTokenManager.Status.SIGNED_IN) {
                    return;
                }
                setEnabled(false);
                manageConnections.setEnabled(false);
                var job = DDUIUtils.createRpcJob("Update DataDam MCP status",
                    DDDamService.SERVICE_ID, DDDamService.class,
                    dam -> dam.setDamSetting(DBDamSessionService.getInstance().getClientDamId(),
                        DDRemoteDamSettingKeys.MCP_ENABLED, Boolean.toString(isChecked())),
                    ignored -> {
                        var current = DBDamSettingsStore.getInstance().getSettings();
                        manageConnections.setEnabled(current != null && DDProductConfig.isIntegrationEnabled()
                            && current.isAccountEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true)
                            && current.isDamEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, false));
                    }, DDManagementActions::showError);
                job.setSystem(true);
                job.schedule();
            }
        };
        mcp.setEnabled(false);
        if (enabled && DBDamSettingsStore.getInstance().getSettings() != null) {
            var job = DDUIUtils.createRpcJob("Read DataDam MCP permission",
                DDAccountService.SERVICE_ID, DDAccountService.class,
                DDAccountService::getPermissions,
                permissions -> {
                    var current = DBDamSettingsStore.getInstance().getSettings();
                    if (current != null) {
                        boolean accountEnabled = current.isAccountEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true);
                        mcp.setChecked(accountEnabled && current.isDamEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, false));
                        mcp.setEnabled(accountEnabled && permissions.contains(DDPermissionIds.SETTINGS_MANAGE)
                            && DDProductConfig.isIntegrationEnabled());
                        manageConnections.setEnabled(mcp.isChecked() && DDProductConfig.isIntegrationEnabled());
                    }
                }, error -> mcp.setEnabled(false));
            job.setSystem(true);
            job.schedule();
        }
        List<IContributionItem> items = new ArrayList<>();
        items.add(new ActionContributionItem(configure));
        if (enabled && DDProjectUIManager.getInstance().isProjectSyncReady()) {
            items.add(new ActionContributionItem(action(DDTrackingUIMessages.projects_sync_all, IAction.AS_PUSH_BUTTON,
                () -> ActionUtils.runCommand(SYNC_ALL_COMMAND_ID, window))));
        }
        items.add(new ActionContributionItem(tracking));
        items.add(new ActionContributionItem(mcp));
        items.add(new ActionContributionItem(manageConnections));
        items.add(new Separator());
        items.add(new ActionContributionItem(login));
        return items.toArray(IContributionItem[]::new);
    }

    @NotNull
    private static Action action(@NotNull String label, int style, @NotNull Runnable runnable) {
        return new Action(label, style) {
            @Override
            public void run() {
                runnable.run();
            }
        };
    }
}
