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
package org.jkiss.dbeaver.ui.ai;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.ai.AIContextSettings;
import org.jkiss.dbeaver.model.ai.AISettingsPolicy;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.ai.controls.AIPermissionsDialog;
import org.jkiss.dbeaver.ui.ai.internal.AIUIMessages;
import org.jkiss.dbeaver.ui.ai.preferences.AIPreferencePageEngines;
import org.jkiss.dbeaver.ui.ai.preferences.AIPreferencePageMain;
import org.jkiss.dbeaver.ui.dialogs.WizardDialogModeless;


public class AIUIUtils {
    private static final Log log = Log.getLog(AIUIUtils.class);

    private AIUIUtils() {
        // prevents instantiation
    }

    public static boolean confirmMetaTransfer(@NotNull AIContextSettings settings) {
        if (settings.isMetaTransferConfirmed()) {
            return true;
        }

        if (AISettingsPolicy.isLocked()) {
            return false;
        }

        boolean[] confirmed = {false};
        UIUtils.syncExec(() -> {
            AIPermissionsDialog dialog = new AIPermissionsDialog(UIUtils.getActiveWorkbenchShell(), settings);
            if (dialog.open() == IDialogConstants.OK_ID) {
                settings.setDataReadingAllowed(dialog.getDataReadingAllowed());
                confirmed[0] = true;
            }
        });
        if (confirmed[0]) {
            settings.setMetaTransferConfirmed(true);
            try {
                settings.saveSettings();
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(AIUIMessages.confirm_meta_transfer_usage_title, null, e);
            }
            return true;
        }

        return false;
    }

    public static void showPreferences(@NotNull Shell shell) {
        showPreferences(shell, AIPreferencePageEngines.PAGE_ID);
    }

    public static void showPreferences(@NotNull Shell shell, @NotNull String pageId) {
        if (!DBWorkbench.isDistributed()
            && !DBWorkbench.getPlatform().getWorkspace().hasRealmPermission(RMConstants.PERMISSION_CONFIGURATION_MANAGER)) {
            return;
        }
        try {
            WizardDialogModeless.showPage(shell, pageId, AIPreferencePageMain.PAGE_ID);
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(AIUIMessages.ai_engines_page_group_settings, null, e);
        }
    }
}
