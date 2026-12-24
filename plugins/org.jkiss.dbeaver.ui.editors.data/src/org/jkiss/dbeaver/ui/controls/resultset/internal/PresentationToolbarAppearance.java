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
package org.jkiss.dbeaver.ui.controls.resultset.internal;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Control;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.VerticalButton;
import org.jkiss.dbeaver.ui.controls.VerticalFolder;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetPreferences;
import org.jkiss.dbeaver.ui.editors.data.preferences.PrefPageResultSetPresentation;
import org.jkiss.dbeaver.utils.PrefUtils;
import org.jkiss.utils.CommonUtils;

public record PresentationToolbarAppearance(@NotNull Labels labels, boolean icons) {
    public static final PresentationToolbarAppearance DEFAULT = new PresentationToolbarAppearance(Labels.HORIZONTAL, true);

    public enum Labels {
        NONE, HORIZONTAL, VERTICAL
    }

    @NotNull
    public static PresentationToolbarAppearance read(@NotNull DBPPreferenceStore store) {
        return new PresentationToolbarAppearance(
            CommonUtils.valueOf(Labels.class, store.getString(ResultSetPreferences.RESULT_SET_TOOLBAR_LABELS), DEFAULT.labels),
            store.getBoolean(ResultSetPreferences.RESULT_SET_TOOLBAR_ICONS)
        );
    }

    public void save(@NotNull DBPPreferenceStore store) {
        if (equals(DEFAULT)) {
            store.setToDefault(ResultSetPreferences.RESULT_SET_TOOLBAR_LABELS);
            store.setToDefault(ResultSetPreferences.RESULT_SET_TOOLBAR_ICONS);
        } else {
            store.setValue(ResultSetPreferences.RESULT_SET_TOOLBAR_LABELS, labels.name());
            store.setValue(ResultSetPreferences.RESULT_SET_TOOLBAR_ICONS, icons);
        }
    }

    public boolean showIcons() {
        return labels == Labels.NONE || icons;
    }

    public void apply(@NotNull VerticalFolder folder) {
        for (VerticalButton button : folder.getItems()) {
            ((GridData) button.getLayoutData()).horizontalAlignment = GridData.FILL;
            button.setContentVisible(showIcons(), labels != Labels.NONE, labels == Labels.HORIZONTAL);
        }
    }

    private void save() {
        DBPPreferenceStore store = DBWorkbench.getPlatform().getPreferenceStore();
        save(store);
        PrefUtils.savePreferenceStore(store);
    }

    public void contribute(@NotNull IMenuManager parent, @NotNull Control control) {
        var menu = new MenuManager(ResultSetMessages.presentation_toolbar_appearance);
        parent.add(menu);
        for (Labels option : Labels.values()) {
            String title = switch (option) {
                case NONE -> ResultSetMessages.presentation_toolbar_icons_only;
                case HORIZONTAL -> ResultSetMessages.presentation_toolbar_horizontal_labels;
                case VERTICAL -> ResultSetMessages.presentation_toolbar_vertical_labels;
            };
            var action = new Action(title, Action.AS_RADIO_BUTTON) {
                @Override
                public void run() {
                    if (isChecked()) {
                        new PresentationToolbarAppearance(option, icons).save();
                    }
                }
            };
            action.setChecked(labels == option);
            menu.add(action);
        }
        menu.add(new Separator());
        var toggle = new Action(ResultSetMessages.presentation_toolbar_show_icons, Action.AS_CHECK_BOX) {
            @Override
            public void run() {
                new PresentationToolbarAppearance(labels, isChecked()).save();
            }
        };
        toggle.setChecked(showIcons());
        toggle.setEnabled(labels != Labels.NONE);
        menu.add(toggle);
        menu.add(new Separator());
        menu.add(ActionUtils.makeContribution(ResultSetMessages.presentation_toolbar_defaults, event -> DEFAULT.save()));
        menu.add(ActionUtils.makeContribution(ResultSetMessages.presentation_toolbar_preferences, event ->
            UIUtils.showPreferencesFor(control.getShell(), null, PrefPageResultSetPresentation.PAGE_ID)));
    }
}
