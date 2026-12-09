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

import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBeaverPreferences;
import org.jkiss.dbeaver.core.CoreMessages;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.IObjectPropertyConfigurator;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.internal.UIConnectionMessages;
import org.jkiss.dbeaver.ui.preferences.PrefPageGeneral;
import org.jkiss.dbeaver.ui.services.ApplicationPolicyService;
import org.jkiss.dbeaver.utils.PrefUtils;

public class UpdatePreferencesConfigurator implements IObjectPropertyConfigurator<PrefPageGeneral, PrefPageGeneral> {
    @Nullable
    private Button automaticUpdateCheck;

    @Override
    public void createControl(@NotNull Composite parent, @NotNull PrefPageGeneral page, @NotNull Runnable propertyChangeListener) {
        if (ApplicationPolicyService.getInstance().isInstallUpdateDisabled()) {
            return;
        }
        Composite group = UIUtils.createTitledComposite(
            parent,
            UIConnectionMessages.pref_page_ui_general_group_general,
            2,
            GridData.VERTICAL_ALIGN_BEGINNING
        );
        automaticUpdateCheck = UIUtils.createCheckbox(
            group, CoreMessages.pref_page_ui_general_checkbox_automatic_updates, null, false, 2
        );
    }

    @Override
    public void loadSettings(@NotNull PrefPageGeneral page) {
        if (automaticUpdateCheck != null) {
            automaticUpdateCheck.setSelection(getStore().getBoolean(DBeaverPreferences.UI_AUTO_UPDATE_CHECK));
        }
    }

    @Override
    public void saveSettings(@NotNull PrefPageGeneral page) {
        if (automaticUpdateCheck != null) {
            DBPPreferenceStore store = getStore();
            store.setValue(DBeaverPreferences.UI_AUTO_UPDATE_CHECK, automaticUpdateCheck.getSelection());
            PrefUtils.savePreferenceStore(store);
        }
    }

    @Override
    public void resetSettings(@NotNull PrefPageGeneral page) {
        if (automaticUpdateCheck != null) {
            automaticUpdateCheck.setSelection(getStore().getDefaultBoolean(DBeaverPreferences.UI_AUTO_UPDATE_CHECK));
        }
    }

    @Override
    public boolean isComplete() {
        return true;
    }

    @NotNull
    private DBPPreferenceStore getStore() {
        return DBWorkbench.getPlatform().getPreferenceStore();
    }
}
