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
package org.jkiss.dbeaver.ui.editors.sql.preferences;

import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.preferences.IWorkbenchPreferenceContainer;
import org.eclipse.ui.services.IEvaluationService;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences.SeparateConnectionBehavior;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.registry.driver.DriverUtils;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.editors.EditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.SQLPreferenceConstants;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.ui.editors.sql.registry.SQLPresentationDescriptor;
import org.jkiss.dbeaver.ui.editors.sql.registry.SQLPresentationRegistry;
import org.jkiss.dbeaver.ui.preferences.TargetPrefPage;
import org.jkiss.dbeaver.utils.PrefUtils;

import java.util.List;
import java.util.function.Supplier;

/**
 * PrefPageSQLEditor
 */
public class PrefPageSQLEditor extends TargetPrefPage {
    private static final Log log = Log.getLog(PrefPageSQLEditor.class);

    public static final String PAGE_ID = "org.jkiss.dbeaver.preferences.main.sqleditor"; //$NON-NLS-1$

    private static final String TEXT_EDITOR_PAGE_ID = "org.eclipse.ui.preferencePages.GeneralTextEditor"; //$NON-NLS-1$

    private Combo editorSeparateConnectionCombo;
    private Button connectOnActivationCheck;
    private Button connectOnExecuteCheck;

    private Button autoSaveOnChange;
    private Button saveOnQueryExecution;
    private Button autoSaveOnClose;
    private Button autoSaveActiveSchema;
    private Button formatOnSave;

    private Button closeTabOnErrorCheck;
    private Combo resultsOrientationCombo;
    private Button autoOpenOutputView;
    private Button replaceCurrentTab;
    private Spinner sizeWarningThresholdSpinner;
    // Initialized to empty immutable list to avoid null checks
    private List<SQLPresentationToggle> presentationToggles = List.of();

    public PrefPageSQLEditor() {
        super();
    }

    @Override
    protected boolean hasDataSourceSpecificOptions(DBPDataSourceContainer dataSourceDescriptor) {
        DBPPreferenceStore store = dataSourceDescriptor.getPreferenceStore();
        return
            store.contains(SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION) ||
            store.contains(SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE) ||
            store.contains(SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE) ||
    
            store.contains(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE) ||
            store.contains(SQLPreferenceConstants.AUTO_SAVE_ON_EXECUTE) ||
            store.contains(SQLPreferenceConstants.AUTO_SAVE_ACTIVE_SCHEMA) ||
            store.contains(SQLPreferenceConstants.FORMAT_ON_SAVE) ||

            store.contains(SQLPreferenceConstants.RESULT_SET_CLOSE_ON_ERROR);
    }

    @Override
    protected boolean supportsDataSourceSpecificOptions() {
        return true;
    }

    private static final List<SeparateConnectionBehavior> editorUseSeparateConnectionValues = List.of(
        SeparateConnectionBehavior.ALWAYS,
        SeparateConnectionBehavior.DEFAULT,
        SeparateConnectionBehavior.NEVER
    );

    @NotNull
    @Override
    protected Control createPreferenceContent(@NotNull Composite parent) {
        Composite composite = UIUtils.createPlaceholder(parent, 2, 10);

        {
            Composite connectionsGroup = UIUtils.createTitledComposite(
                composite,
                SQLEditorMessages.pref_page_sql_editor_group_connections,
                1,
                GridData.VERTICAL_ALIGN_BEGINNING,
                0,
                2
            );
            Composite editorConnectionGroup = UIUtils.createComposite(connectionsGroup, 3);
            Label editorConnectionLabel = UIUtils.createControlLabel(
                editorConnectionGroup, SQLEditorMessages.pref_page_sql_editor_label_separate_connection_each_editor
            );
            editorSeparateConnectionCombo = new Combo(editorConnectionGroup, SWT.READ_ONLY | SWT.DROP_DOWN);
            editorSeparateConnectionCombo.setItems(editorUseSeparateConnectionValues.stream()
                .map(SeparateConnectionBehavior::getTitle).toArray(String[]::new));
            if (this.getDataSourceContainer() != null && this.getDataSourceContainer().getDriver().isEmbedded()) {
                editorSeparateConnectionCombo.setEnabled(false);
            }

            Supplier<String> editorConnectionHover = () -> NLS.bind(
                SQLEditorMessages.pref_page_sql_editor_label_separate_connection_each_editor_tip,
                DriverUtils.collectSingleConnectionDrivers()
            );
            UIUtils.installScrollableHover(editorConnectionLabel, editorConnectionHover);
            UIUtils.installScrollableHover(editorSeparateConnectionCombo, editorConnectionHover);
            editorSeparateConnectionCombo.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_FILL));
            connectOnActivationCheck = UIUtils.createCheckbox(connectionsGroup, SQLEditorMessages.pref_page_sql_editor_label_connect_on_editor_activation, false);
            connectOnExecuteCheck = UIUtils.createCheckbox(connectionsGroup, SQLEditorMessages.pref_page_sql_editor_label_connect_on_query_execute, false);
        }

        {
            Composite autoSaveGroup = UIUtils.createTitledComposite(composite, SQLEditorMessages.pref_page_sql_editor_group_auto_save, 1, GridData.VERTICAL_ALIGN_BEGINNING, 0);
            autoSaveOnChange = UIUtils.createCheckbox(autoSaveGroup, SQLEditorMessages.pref_page_sql_editor_label_auto_save_on_change, SQLEditorMessages.pref_page_sql_editor_label_auto_save_on_change_tip, false, 1);
            autoSaveOnClose = UIUtils.createCheckbox(autoSaveGroup, SQLEditorMessages.pref_page_sql_editor_label_auto_save_on_close, false);
            saveOnQueryExecution = UIUtils.createCheckbox(autoSaveGroup, SQLEditorMessages.pref_page_sql_editor_label_save_on_query_execute, SQLEditorMessages.pref_page_sql_editor_label_save_on_query_execute, false, 1);
            autoSaveActiveSchema = UIUtils.createCheckbox(autoSaveGroup, SQLEditorMessages.pref_page_sql_editor_label_save_active_schema, false);
            formatOnSave = UIUtils.createCheckbox(
                autoSaveGroup,
                SQLEditorMessages.pref_page_sql_editor_label_format_on_save,
                SQLEditorMessages.pref_page_sql_editor_label_format_on_save_tip,
                false,
                1
            );
        }

        {
            Composite layoutGroup = UIUtils.createTitledComposite(
                composite,
                SQLEditorMessages.pref_page_sql_editor_group_result_view,
                1,
                GridData.HORIZONTAL_ALIGN_BEGINNING,
                0,
                2
            );

            closeTabOnErrorCheck = UIUtils.createCheckbox(
                layoutGroup,
                SQLEditorMessages.pref_page_sql_editor_label_close_results_tab_on_error,
                SQLEditorMessages.pref_page_sql_editor_label_close_results_tab_on_error_tip,
                false,
                1);
            replaceCurrentTab = UIUtils.createCheckbox(layoutGroup, SQLEditorMessages.pref_page_sql_editor_label_replace_on_single_query_exec_view, SQLEditorMessages.pref_page_sql_editor_label_replace_on_single_query_exec_view_tip, true, 2);

            Composite orientationComposite = UIUtils.createComposite(layoutGroup, 2);
            resultsOrientationCombo = UIUtils.createLabelCombo(orientationComposite, SQLEditorMessages.pref_page_sql_editor_label_results_orientation, SQLEditorMessages.pref_page_sql_editor_label_results_orientation_tip, SWT.READ_ONLY | SWT.DROP_DOWN);
            resultsOrientationCombo.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));
            for (SQLEditor.ResultSetOrientation orientation : SQLEditor.ResultSetOrientation.values()) {
                if (orientation.isSupported()) {
                    resultsOrientationCombo.add(orientation.getLabel());
                }
            }

            autoOpenOutputView = UIUtils.createCheckbox(layoutGroup, SQLEditorMessages.pref_page_sql_editor_label_auto_open_output_view, SQLEditorMessages.pref_page_sql_editor_label_auto_open_output_view_tip, false, 2);

            Composite rsSizeComposite = UIUtils.createComposite(layoutGroup, 2);
            sizeWarningThresholdSpinner = UIUtils.createLabelSpinner(rsSizeComposite,
                SQLEditorMessages.pref_page_sql_editor_label_size_warning_threshold,
                SQLEditorMessages.pref_page_sql_editor_label_size_warning_threshold_tip, 20, 2, 200);
            sizeWarningThresholdSpinner.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));
        }

        {
            presentationToggles = SQLPresentationRegistry.getInstance().getPresentations().stream()
                .filter(p -> p.getSettingKey() != null)
                .map(SQLPresentationToggle::new)
                .toList();

            if (!presentationToggles.isEmpty()) {
                Composite group = UIUtils.createTitledComposite(
                    composite,
                    SQLEditorMessages.pref_page_sql_editor_group_presentations,
                    1,
                    GridData.VERTICAL_ALIGN_BEGINNING,
                    0,
                    2
                );
                presentationToggles.forEach(toggle ->
                    toggle.button = UIUtils.createCheckbox(group, toggle.descriptor.getPrefLabel(), toggle.descriptor.getPrefTip(), true, 1)
                );
            }
        }

        if (getContainer() instanceof IWorkbenchPreferenceContainer wpc) {
            Composite linksGroup = UIUtils.createComposite(composite, 1);

            UIUtils.createPreferenceLink(
                linksGroup,
                "<a>''{0}''</a> " + SQLEditorMessages.pref_page_sql_editor_link_text_editor,
                PrefPageSQLEditor.TEXT_EDITOR_PAGE_ID,
                wpc, null
            );
            UIUtils.createPreferenceLink(
                linksGroup,
                SQLEditorMessages.pref_page_sql_editor_link_colors_and_fonts,
                EditorUtils.COLORS_AND_FONTS_PAGE_ID,
                wpc, null
            );
        }
        return composite;
    }

    @Override
    protected void loadPreferences(@NotNull DBPPreferenceStore store) {
        loadPreferences(getTargetPreferenceStore(), false);
    }

    @Override
    protected void savePreferences(@NotNull DBPPreferenceStore store) {
        try {
            // Persist editor separate-connection preference only when appropriate:
            // - global preferences (no data-source), or
            // - data-source-specific preferences when the driver is not embedded.
            DBPDataSourceContainer dsContainer = this.getDataSourceContainer();
            if (dsContainer == null || !dsContainer.getDriver().isEmbedded()) {
                store.setValue(
                    SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION,
                    editorUseSeparateConnectionValues.get(editorSeparateConnectionCombo.getSelectionIndex()).name()
                );
            }
            store.setValue(SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE, connectOnActivationCheck.getSelection());
            store.setValue(SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE, connectOnExecuteCheck.getSelection());

            store.setValue(SQLPreferenceConstants.AUTO_SAVE_ON_CHANGE, autoSaveOnChange.getSelection());
            store.setValue(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE, autoSaveOnClose.getSelection());
            store.setValue(SQLPreferenceConstants.AUTO_SAVE_ON_EXECUTE, saveOnQueryExecution.getSelection());
            store.setValue(SQLPreferenceConstants.AUTO_SAVE_ACTIVE_SCHEMA, autoSaveActiveSchema.getSelection());
            store.setValue(SQLPreferenceConstants.FORMAT_ON_SAVE, formatOnSave.getSelection());

            store.setValue(SQLPreferenceConstants.RESULT_SET_CLOSE_ON_ERROR, closeTabOnErrorCheck.getSelection());
            store.setValue(SQLPreferenceConstants.RESULT_SET_REPLACE_CURRENT_TAB, replaceCurrentTab.getSelection());
            String orientationLabel = resultsOrientationCombo.getText();
            for (SQLEditor.ResultSetOrientation orientation : SQLEditor.ResultSetOrientation.values()) {
                if (orientationLabel.equals(orientation.getLabel())) {
                    DBWorkbench.getPlatform().getPreferenceStore().setValue(SQLPreferenceConstants.RESULT_SET_ORIENTATION, orientation.name());
                    break;
                }
            }
            store.setValue(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW, autoOpenOutputView.getSelection());
            store.setValue(SQLPreferenceConstants.RESULT_SET_MAX_TABS_PER_QUERY, sizeWarningThresholdSpinner.getSelection());

            presentationToggles.forEach(toggle -> {
                    store.setValue(toggle.descriptor.getSettingKey(), toggle.button.getSelection());
                    updateUI(toggle.descriptor.getSettingKey());
                }
            );
        } catch (Exception e) {
            log.warn(e);
        }
        PrefUtils.savePreferenceStore(store);
    }

    @Override
    protected void clearPreferences(DBPPreferenceStore store) {
        store.setToDefault(SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION);
        store.setToDefault(SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE);
        store.setToDefault(SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE);
        store.setToDefault(SQLPreferenceConstants.RESULT_SET_MAX_TABS_PER_QUERY);
        store.setToDefault(SQLPreferenceConstants.AUTO_SAVE_ON_CHANGE);
        store.setToDefault(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE);
        store.setToDefault(SQLPreferenceConstants.AUTO_SAVE_ON_EXECUTE);
        store.setToDefault(SQLPreferenceConstants.AUTO_SAVE_ACTIVE_SCHEMA);
        store.setToDefault(SQLPreferenceConstants.FORMAT_ON_SAVE);

        store.setToDefault(SQLPreferenceConstants.RESULT_SET_CLOSE_ON_ERROR);
        store.setToDefault(SQLPreferenceConstants.RESULT_SET_REPLACE_CURRENT_TAB);
        store.setToDefault(SQLPreferenceConstants.RESULT_SET_ORIENTATION);
        store.setToDefault(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW);

        presentationToggles.forEach(toggle ->
            store.setToDefault(toggle.descriptor.getSettingKey())
        );
    }

    @Override
    protected void performDefaults() {
        loadPreferences(getTargetPreferenceStore(), true);
        super.performDefaults();
    }

    @NotNull
    @Override
    protected String getPropertyPageID() {
        return PAGE_ID;
    }

    private void loadPreferences(DBPPreferenceStore store, boolean useDefaults) {
        try {
            UIUtils.setComboSelection(
                editorSeparateConnectionCombo,
                SeparateConnectionBehavior.parse(
                    useDefaults
                        ? store.getDefaultString(SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION)
                        : store.getString(SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION)
                ).getTitle()
            );
            connectOnActivationCheck.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE)
                    : store.getBoolean(SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE)
            );
            connectOnExecuteCheck.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE)
                    : store.getBoolean(SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE)
            );

            autoSaveOnChange.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CHANGE)
                    : store.getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CHANGE)
            );
            autoSaveOnClose.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE)
                    : store.getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE)
            );
            saveOnQueryExecution.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_EXECUTE)
                    : store.getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_EXECUTE)
            );
            autoSaveActiveSchema.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.AUTO_SAVE_ACTIVE_SCHEMA)
                    : store.getBoolean(SQLPreferenceConstants.AUTO_SAVE_ACTIVE_SCHEMA)
            );
            formatOnSave.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.FORMAT_ON_SAVE)
                    : store.getBoolean(SQLPreferenceConstants.FORMAT_ON_SAVE)
            );

            closeTabOnErrorCheck.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.RESULT_SET_CLOSE_ON_ERROR)
                    : store.getBoolean(SQLPreferenceConstants.RESULT_SET_CLOSE_ON_ERROR)
            );
            replaceCurrentTab.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.RESULT_SET_REPLACE_CURRENT_TAB)
                    : store.getBoolean(SQLPreferenceConstants.RESULT_SET_REPLACE_CURRENT_TAB)
            );
            UIUtils.setComboSelection(
                resultsOrientationCombo,
                SQLEditor.ResultSetOrientation.valueOf(
                    useDefaults
                        ? store.getDefaultString(SQLPreferenceConstants.RESULT_SET_ORIENTATION)
                        : store.getString(SQLPreferenceConstants.RESULT_SET_ORIENTATION)
                ).getLabel()
            );
            autoOpenOutputView.setSelection(
                useDefaults
                    ? store.getDefaultBoolean(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW)
                    : store.getBoolean(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW)
            );
            sizeWarningThresholdSpinner.setSelection(
                useDefaults
                    ? store.getDefaultInt(SQLPreferenceConstants.RESULT_SET_MAX_TABS_PER_QUERY)
                    : store.getInt(SQLPreferenceConstants.RESULT_SET_MAX_TABS_PER_QUERY)
            );

            presentationToggles.forEach(ref ->
                ref.button.setSelection(
                    useDefaults
                        ? store.getDefaultBoolean(ref.descriptor.getSettingKey())
                        : store.getBoolean(ref.descriptor.getSettingKey())
                )
            );

        } catch (Exception e) {
            log.warn(e);
        }
    }

    private void updateUI(String settingKey) {
        PlatformUI.getWorkbench()
            .getService(IEvaluationService.class)
            .requestEvaluation(settingKey);

    }

    private static final class SQLPresentationToggle {
        final SQLPresentationDescriptor descriptor;

        private Button button;

        public SQLPresentationToggle(@NotNull SQLPresentationDescriptor descriptor) {
            this.descriptor = descriptor;
        }
    }

}
