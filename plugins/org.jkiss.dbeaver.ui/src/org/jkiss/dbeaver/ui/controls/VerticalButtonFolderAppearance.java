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
package org.jkiss.dbeaver.ui.controls;

import com.google.gson.JsonParseException;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.swt.widgets.Control;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.PrefUtils;
import org.jkiss.utils.CommonUtils;

/** Shared by all buttons of a vertical folder. Each toolbar has its own preference key. */
public record VerticalButtonFolderAppearance(@NotNull Labels labels, boolean icons) {
    private static final Log log = Log.getLog(VerticalButtonFolderAppearance.class);

    public static final VerticalButtonFolderAppearance HORIZONTAL = new VerticalButtonFolderAppearance(Labels.HORIZONTAL, true);
    public static final VerticalButtonFolderAppearance VERTICAL = new VerticalButtonFolderAppearance(Labels.VERTICAL, true);
    public static final VerticalButtonFolderAppearance ICONS_ONLY = new VerticalButtonFolderAppearance(Labels.NONE, true);

    public enum Labels {
        NONE, HORIZONTAL, VERTICAL
    }

    public boolean showLabels() {
        return labels != Labels.NONE;
    }

    public boolean showIcons() {
        return !showLabels() || icons;
    }

    public void setDefault(@NotNull DBPPreferenceStore store, @NotNull String key) {
        PrefUtils.setDefaultPreferenceValue(store, key, JSONUtils.GSON.toJson(this));
    }

    @NotNull
    public static VerticalButtonFolderAppearance read(@NotNull DBPPreferenceStore store, @NotNull String key) {
        if (store.isDefault(key)) {
            return readDefault(store, key);
        }
        return parse(store.getString(key), readDefault(store, key));
    }

    @NotNull
    public static VerticalButtonFolderAppearance readDefault(@NotNull DBPPreferenceStore store, @NotNull String key) {
        return parse(store.getDefaultString(key), VERTICAL);
    }

    @NotNull
    private static VerticalButtonFolderAppearance parse(
        @Nullable String value,
        @NotNull VerticalButtonFolderAppearance fallback
    ) {
        if (!CommonUtils.isEmpty(value)) {
            try {
                var appearance = JSONUtils.GSON.fromJson(value, VerticalButtonFolderAppearance.class);
                if (appearance != null && appearance.labels != null) {
                    return appearance;
                }
            } catch (JsonParseException e) {
                log.debug("Invalid vertical folder appearance", e);
            }
        }
        return fallback;
    }

    public void save(@NotNull DBPPreferenceStore store, @NotNull String key) {
        if (equals(readDefault(store, key))) {
            store.setToDefault(key);
        } else {
            store.setValue(key, JSONUtils.GSON.toJson(this));
        }
    }

    private void save(@NotNull String key) {
        DBPPreferenceStore store = DBWorkbench.getPlatform().getPreferenceStore();
        save(store, key);
        PrefUtils.savePreferenceStore(store);
    }

    void contribute(
        @NotNull IMenuManager parent,
        @NotNull Control control,
        @NotNull String key,
        @Nullable String preferencePage
    ) {
        var menu = new MenuManager(UIMessages.vertical_folder_appearance);
        parent.add(menu);
        for (Labels option : Labels.values()) {
            String title = switch (option) {
                case NONE -> UIMessages.vertical_folder_icons_only;
                case HORIZONTAL -> UIMessages.vertical_folder_horizontal_labels;
                case VERTICAL -> UIMessages.vertical_folder_vertical_labels;
            };
            var action = new Action(title, Action.AS_RADIO_BUTTON) {
                @Override
                public void run() {
                    if (isChecked()) {
                        new VerticalButtonFolderAppearance(option, icons).save(key);
                    }
                }
            };
            action.setChecked(labels == option);
            menu.add(action);
        }
        menu.add(new Separator());
        var toggle = new Action(UIMessages.vertical_folder_show_icons, Action.AS_CHECK_BOX) {
            @Override
            public void run() {
                new VerticalButtonFolderAppearance(labels, isChecked()).save(key);
            }
        };
        toggle.setChecked(showIcons());
        toggle.setEnabled(showLabels());
        menu.add(toggle);
        menu.add(new Separator());
        menu.add(ActionUtils.makeContribution(UIMessages.vertical_folder_defaults, event -> {
            DBPPreferenceStore store = DBWorkbench.getPlatform().getPreferenceStore();
            store.setToDefault(key);
            PrefUtils.savePreferenceStore(store);
        }));
        if (preferencePage != null) {
            menu.add(ActionUtils.makeContribution(UIMessages.vertical_folder_preferences, event ->
                UIUtils.showPreferencesFor(control.getShell(), null, preferencePage)));
        }
    }
}
