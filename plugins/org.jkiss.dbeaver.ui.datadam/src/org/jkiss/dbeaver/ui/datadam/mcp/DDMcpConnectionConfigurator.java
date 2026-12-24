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
package org.jkiss.dbeaver.ui.datadam.mcp;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import org.eclipse.jface.preference.PreferenceDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Link;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.AIContextSettingsDataSource;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.ui.IObjectPropertyConfigurator;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.ai.preferences.PrefPageDataSourceAI;
import org.jkiss.dbeaver.ui.controls.CInfoLabel;
import org.jkiss.dbeaver.ui.datadam.internal.DDMcpMessages;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.management.DDManagementActions;
import org.jkiss.dbeaver.ui.forms.HintLabel;
import org.jkiss.dbeaver.ui.forms.UIPanelBuilder;

public class DDMcpConnectionConfigurator implements IObjectPropertyConfigurator<PrefPageDataSourceAI, PrefPageDataSourceAI> {
    private Button enableCheck;
    private Composite settingsControls;
    private CInfoLabel globalHint;
    private boolean globallyDisabled;
    private boolean resetPending;

    @Override
    public void createControl(
        @NotNull Composite parent,
        @NotNull PrefPageDataSourceAI page,
        @NotNull Runnable propertyChangeListener
    ) {
        DBPDataSourceContainer connection = page.getConnection();
        if (connection == null || !DDProductConfig.isIntegrationEnabled()) {
            return;
        }
        DBDamSettingsStore settingsStore = DBDamSettingsStore.getInstance();
        Composite section = UIUtils.createComposite(page.getMcpSettingsGroup(), 1);
        section.setLayoutData(new GridData(GridData.FILL_HORIZONTAL | GridData.VERTICAL_ALIGN_BEGINNING));
        section.moveAbove(null);
        Control enableControl = UIPanelBuilder.build(section, panel -> panel
            .margins(0, 0)
            .row(row -> row.withHint(DDMcpMessages.mcp_connection_settings_enabled_tip, checkRow -> checkRow
                .control(checkParent -> enableCheck = UIUtils.createCheckbox(
                    checkParent,
                    DDMcpMessages.mcp_connection_settings_group,
                    false
                )))));
        enableControl.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        settingsControls = UIUtils.createComposite(section, 1);
        GridData settingsData = new GridData(GridData.FILL_HORIZONTAL);
        settingsData.horizontalIndent = UIUtils.getFontHeight(enableCheck);
        settingsControls.setLayoutData(settingsData);
        globalHint = new CInfoLabel(
            settingsControls,
            DDMcpMessages.mcp_connection_settings_global_tip,
            DBIcon.SMALL_INFO,
            UIUtils.getFontHeight(enableCheck) * HintLabel.PREFERRED_WIDTH_IN_LINE_HEIGHTS
        );
        Link preferencesLink = UIUtils.createLink(
            settingsControls,
            "<a>" + DDTrackingUIMessages.configuration + "</a>",
            SelectionListener.widgetSelectedAdapter(event -> {
                PreferenceDialog dialog = PreferencesUtil.createPreferenceDialogOn(
                    settingsControls.getShell(),
                    DDManagementActions.PREFERENCE_PAGE,
                    new String[] {DDManagementActions.PREFERENCE_PAGE},
                    null,
                    PreferencesUtil.OPTION_NONE
                );
                if (dialog != null && dialog.open() == Window.OK) {
                    showStatus(section, page, settingsStore.getSettings());
                }
            })
        );
        preferencesLink.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        enableCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> {
            updatePreferencesVisibility();
            UIUtils.resizeShell(settingsControls.getShell());
        }));
        updatePreferencesVisibility();
        showStatus(section, page, settingsStore.getSettings());
        DBDamSettingsStore.Listener listener = settings -> UIUtils.asyncExec(() -> showStatus(section, page, settings));
        settingsStore.addListener(listener);
        section.addDisposeListener(e -> settingsStore.removeListener(listener));
    }

    private void showStatus(
        @NotNull Composite parent,
        @NotNull PrefPageDataSourceAI page,
        @Nullable DDRemoteDamSettings status
    ) {
        if (parent.isDisposed()) {
            return;
        }
        globallyDisabled = status != null && !status.isEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true, false);
        updatePreferencesVisibility();
        UIUtils.setControlVisible(parent, DDProductConfig.isIntegrationEnabled() && AIUtils.isAiEnabled());
        page.updateMcpSettingsLayout();
    }

    private void updatePreferencesVisibility() {
        UIUtils.setControlVisible(globalHint, globallyDisabled);
        UIUtils.setControlVisible(settingsControls, globallyDisabled || enableCheck.getSelection());
        settingsControls.getShell().layout(new Control[] {settingsControls});
    }

    @Override
    public void loadSettings(@NotNull PrefPageDataSourceAI page) {
        resetPending = false;
        AIContextSettingsDataSource settings = page.getAISettings();
        if (settings != null && enableCheck != null) {
            enableCheck.setSelection(settings.isDatadamMcpEnabled());
            updatePreferencesVisibility();
        }
    }

    @Override
    public void saveSettings(@NotNull PrefPageDataSourceAI page) {
        AIContextSettingsDataSource settings = page.getAISettings();
        if (settings != null && (enableCheck != null || resetPending)) {
            settings.setDatadamMcpEnabled(enableCheck != null && enableCheck.getSelection());
            resetPending = false;
        }
    }

    @Override
    public void resetSettings(@NotNull PrefPageDataSourceAI page) {
        resetPending = true;
        if (enableCheck != null) {
            enableCheck.setSelection(false);
            updatePreferencesVisibility();
        }
    }

    @Override
    public boolean isComplete() {
        return true;
    }
}
