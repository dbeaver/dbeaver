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
package org.jkiss.dbeaver.ui.workmode;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IPerspectiveRegistry;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.ui.IObjectPropertyConfigurator;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.workmode.internal.WorkModeMessages;

public final class WorkModePreferences implements IObjectPropertyConfigurator<IPerspectiveRegistry, DBPPreferenceStore> {
    static final String AI_FIRST = "ui.workMode.aiFirst";
    static final String SHOW_SWITCHER = "ui.workMode.showSwitcher";

    private Button sqlFirst;
    private Button aiFirst;
    private Button showSwitcher;

    @Override
    public void createControl(@NotNull Composite parent, @NotNull IPerspectiveRegistry registry, @NotNull Runnable onChange) {
        var availability = AISettingsManager.getInstance().getAvailability();
        var aiPerspective = registry.findPerspectiveWithId(AIFirstPerspective.ID);
        if (availability == null || !availability.aiEnabled() || aiPerspective == null) {
            return;
        }
        var group = UIUtils.createTitledComposite(
            parent,
            WorkModeMessages.work_mode_title,
            1,
            GridData.FILL_HORIZONTAL | GridData.VERTICAL_ALIGN_BEGINNING
        );
        var listener = SelectionListener.widgetSelectedAdapter(event -> onChange.run());
        sqlFirst = createMode(group, WorkModeMessages.work_mode_sql, WorkModeMessages.work_mode_sql_description, listener);
        aiFirst = createMode(group, aiPerspective.getLabel(), WorkModeMessages.work_mode_ai_description, listener);
        showSwitcher = UIUtils.createCheckbox(group, WorkModeMessages.work_mode_show_switcher, true);
        showSwitcher.addSelectionListener(listener);
    }

    @NotNull
    private Button createMode(
        @NotNull Composite parent,
        @NotNull String label,
        @NotNull String descriptionText,
        @NotNull SelectionListener listener
    ) {
        var button = UIUtils.createRadioButton(parent, label, null, listener);
        var description = new Label(parent, SWT.WRAP);
        description.setText(descriptionText);
        var data = new GridData(GridData.FILL_HORIZONTAL);
        data.widthHint = 400;
        data.horizontalIndent = 15;
        description.setLayoutData(data);
        return button;
    }

    @Override
    public void loadSettings(@NotNull DBPPreferenceStore store) {
        setSelection(store.getBoolean(AI_FIRST), store.getBoolean(SHOW_SWITCHER));
    }

    @Override
    public void saveSettings(@NotNull DBPPreferenceStore store) {
        if (aiFirst != null) {
            store.setValue(AI_FIRST, aiFirst.getSelection());
            store.setValue(SHOW_SWITCHER, showSwitcher.getSelection());
        }
    }

    @Override
    public void resetSettings(@NotNull DBPPreferenceStore store) {
        setSelection(store.getDefaultBoolean(AI_FIRST), store.getDefaultBoolean(SHOW_SWITCHER));
    }

    private void setSelection(boolean ai, boolean visible) {
        if (aiFirst != null) {
            sqlFirst.setSelection(!ai);
            aiFirst.setSelection(ai);
            showSwitcher.setSelection(visible);
        }
    }

    @Override
    public boolean isComplete() {
        return true;
    }
}
