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
package org.jkiss.dbeaver.ui.preferences;

import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.window.Window;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.core.CoreMessages;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.registry.SWTBrowserRegistry;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.browser.BrowserProfile;
import org.jkiss.dbeaver.ui.browser.BrowserProfiles;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class BrowserPreferences {
    @Nullable
    private final Combo engineCombo;
    private final boolean embeddedBrowserAvailable;
    private final Table profileTable;
    private final Font defaultProfileFont;
    private final ToolItem editButton;
    private final ToolItem removeButton;
    private final ToolItem setDefaultButton;
    private final Map<String, BrowserProfile> profiles = new LinkedHashMap<>();
    private BrowserProfiles.Settings appliedSettings;
    private String defaultId;

    BrowserPreferences(@NotNull Composite parent) {
        Composite group = UIUtils.createTitledComposite(
            parent,
            CoreMessages.pref_page_ui_general_group_browser,
            1,
            GridData.FILL_HORIZONTAL | GridData.VERTICAL_ALIGN_BEGINNING
        );
        engineCombo = RuntimeUtils.isWindows() ? createEngineCombo(group) : null;
        embeddedBrowserAvailable = engineCombo == null
            && PlatformUI.getWorkbench().getBrowserSupport().isInternalWebBrowserAvailable();

        Composite panel = UIUtils.createComposite(group, 2);
        GridDataFactory.fillDefaults().grab(true, false).applyTo(panel);
        UIUtils.createControlLabel(panel, CoreMessages.pref_page_ui_browser_profiles, 2);

        profileTable = new Table(panel, SWT.BORDER | SWT.SINGLE | SWT.H_SCROLL | SWT.V_SCROLL | SWT.FULL_SELECTION);
        GridDataFactory.fillDefaults().grab(true, false).hint(240, profileTable.getItemHeight() * 5).applyTo(profileTable);
        defaultProfileFont = UIUtils.makeBoldFont(profileTable.getFont());
        profileTable.addDisposeListener(e -> defaultProfileFont.dispose());
        profileTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> updateButtons()));
        profileTable.addSelectionListener(SelectionListener.widgetDefaultSelectedAdapter(e -> {
            if (e.item instanceof TableItem item) {
                setDefaultProfile((String) item.getData());
            }
        }));

        ToolBar toolbar = new ToolBar(panel, SWT.FLAT | SWT.VERTICAL);
        toolbar.setLayoutData(new GridData(SWT.BEGINNING, SWT.BEGINNING, false, false));
        setDefaultButton = createToolItem(
            toolbar, CoreMessages.pref_page_ui_browser_profile_set_default, UIIcon.CHECK_OFF, () -> setDefaultProfile(getSelectedId())
        );
        new ToolItem(toolbar, SWT.SEPARATOR);
        createToolItem(toolbar, UIMessages.button_add, UIIcon.ADD, () -> openProfileDialog(null));
        editButton = createToolItem(toolbar, CoreMessages.pref_page_ui_browser_profile_edit, UIIcon.EDIT, () -> {
            BrowserProfile profile = profiles.get(getSelectedId());
            if (profile != null) {
                openProfileDialog(profile);
            }
        });
        removeButton = createToolItem(toolbar, UIMessages.button_remove, UIIcon.DELETE, () -> {
            String id = getSelectedId();
            if (profiles.remove(id) != null) {
                if (defaultId.equals(id)) {
                    defaultId = BrowserProfiles.SYSTEM_ID;
                }
                refreshProfiles(defaultId);
            }
        });
        UIUtils.createInfoLabel(panel, CoreMessages.pref_page_ui_browser_profiles_tip, GridData.FILL_HORIZONTAL, 2);

        appliedSettings = BrowserProfiles.getSettings();
        for (BrowserProfile profile : appliedSettings.profiles()) {
            profiles.put(profile.id(), profile);
        }
        defaultId = appliedSettings.defaultId();
        refreshProfiles(defaultId);

        if (engineCombo != null) {
            engineCombo.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                if (!isEmbeddedBrowserAvailable() && BrowserProfiles.EMBEDDED_ID.equals(defaultId)) {
                    defaultId = BrowserProfiles.SYSTEM_ID;
                }
                refreshProfiles(getSelectedId());
            }));
        }
    }

    @NotNull
    private static Combo createEngineCombo(@NotNull Composite parent) {
        Composite engineRow = UIUtils.createComposite(parent, 2);
        Combo combo = UIUtils.createLabelCombo(engineRow, CoreMessages.pref_page_ui_general_combo_browser, SWT.READ_ONLY);
        combo.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));
        for (SWTBrowserRegistry.BrowserSelection engine : SWTBrowserRegistry.BrowserSelection.values()) {
            combo.add(engine.getFullName());
        }
        combo.select(SWTBrowserRegistry.getActiveBrowser().ordinal());
        UIUtils.createInfoLabel(parent, CoreMessages.pref_page_ui_general_combo_browser_tip);
        return combo;
    }

    @NotNull
    private static ToolItem createToolItem(
        @NotNull ToolBar parent,
        @NotNull String tooltip,
        @NotNull DBIcon icon,
        @NotNull Runnable action
    ) {
        return UIUtils.createToolItem(parent, tooltip, icon, SelectionListener.widgetSelectedAdapter(e -> action.run()));
    }

    private boolean isEmbeddedBrowserAvailable() {
        // The Windows control stages the engine change, so the active SWT browser does not reflect this selection yet.
        return engineCombo == null ? embeddedBrowserAvailable
            : engineCombo.getSelectionIndex() == SWTBrowserRegistry.BrowserSelection.EDGE.ordinal();
    }

    @Nullable
    private String getSelectedId() {
        int index = profileTable.getSelectionIndex();
        return index < 0 ? null : (String) profileTable.getItem(index).getData();
    }

    private void refreshProfiles(@Nullable String selectedId) {
        profileTable.removeAll();
        addProfileRow(BrowserProfiles.SYSTEM_ID, CoreMessages.pref_page_ui_browser_profile_system, selectedId);
        addProfileRow(BrowserProfiles.EMBEDDED_ID, CoreMessages.pref_page_ui_browser_profile_embedded, selectedId);
        for (BrowserProfile profile : profiles.values()) {
            addProfileRow(profile.id(), profile.name(), selectedId);
        }
        profileTable.showSelection();
        updateButtons();
    }

    private void addProfileRow(@NotNull String id, @NotNull String name, @Nullable String selectedId) {
        boolean isDefault = id.equals(defaultId);
        String label = isDefault ? NLS.bind(CoreMessages.pref_page_ui_browser_profile_default_label, name) : name;
        if (BrowserProfiles.EMBEDDED_ID.equals(id) && !isEmbeddedBrowserAvailable()) {
            label = NLS.bind(CoreMessages.pref_page_ui_browser_profile_unavailable_label, label);
        }
        TableItem item = new TableItem(profileTable, SWT.NONE);
        item.setText(label);
        item.setData(id);
        if (isDefault) {
            item.setFont(defaultProfileFont);
        }
        if (id.equals(selectedId)) {
            profileTable.setSelection(item);
        }
    }

    private void updateButtons() {
        String id = getSelectedId();
        boolean customProfile = profiles.containsKey(id);
        editButton.setEnabled(customProfile);
        removeButton.setEnabled(customProfile);
        setDefaultButton.setImage(DBeaverIcons.getImage(defaultId.equals(id) ? UIIcon.CHECK_ON : UIIcon.CHECK_OFF));
        setDefaultButton.setEnabled(id != null && canSetDefaultProfile(id));
    }

    private boolean canSetDefaultProfile(@NotNull String id) {
        return !id.equals(defaultId) && (!BrowserProfiles.EMBEDDED_ID.equals(id) || isEmbeddedBrowserAvailable());
    }

    private void setDefaultProfile(@Nullable String id) {
        if (id != null && canSetDefaultProfile(id)) {
            defaultId = id;
            refreshProfiles(id);
        }
    }

    private void openProfileDialog(@Nullable BrowserProfile profile) {
        List<String> existingNames = new ArrayList<>(List.of(
            CoreMessages.pref_page_ui_browser_profile_system,
            CoreMessages.pref_page_ui_browser_profile_embedded
        ));
        for (BrowserProfile other : profiles.values()) {
            if (profile == null || !profile.id().equals(other.id())) {
                existingNames.add(other.name());
            }
        }
        BrowserProfileDialog dialog = new BrowserProfileDialog(profileTable.getShell(), profile, existingNames);
        if (dialog.open() == Window.OK) {
            BrowserProfile result = dialog.getProfile();
            if (result != null) {
                profiles.put(result.id(), result);
                refreshProfiles(result.id());
            }
        }
    }

    void restoreDefaults() {
        if (engineCombo != null) {
            engineCombo.select(SWTBrowserRegistry.getDefaultBrowser().ordinal());
        }
        defaultId = BrowserProfiles.SYSTEM_ID;
        refreshProfiles(defaultId);
    }

    boolean saveProfiles() {
        BrowserProfiles.Settings settings = new BrowserProfiles.Settings(List.copyOf(profiles.values()), defaultId);
        if (settings.equals(appliedSettings)) {
            return true;
        }
        try {
            BrowserProfiles.saveSettings(settings);
            appliedSettings = settings;
            return true;
        } catch (IOException e) {
            DBWorkbench.getPlatformUI().showError(CoreMessages.pref_page_ui_browser_profile_save_error, null, e);
            return false;
        }
    }

    void applyEngine() {
        if (engineCombo != null) {
            SWTBrowserRegistry.setActiveBrowser(
                SWTBrowserRegistry.BrowserSelection.values()[engineCombo.getSelectionIndex()]);
        }
    }
}
