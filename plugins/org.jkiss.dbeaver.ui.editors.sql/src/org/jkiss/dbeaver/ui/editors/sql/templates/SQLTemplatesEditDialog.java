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
package org.jkiss.dbeaver.ui.editors.sql.templates;

import org.eclipse.jface.bindings.keys.KeySequence;
import org.eclipse.jface.bindings.keys.KeySequenceText;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.jface.text.templates.TemplateContextType;
import org.eclipse.jface.text.templates.persistence.TemplatePersistenceData;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.ModifyListener;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchPartSite;
import org.eclipse.ui.PartInitException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.BaseDialog;
import org.jkiss.dbeaver.ui.editors.StringEditorInput;
import org.jkiss.dbeaver.ui.editors.SubEditorSite;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.utils.GeneralUtils;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Create/edit single SQL template dialog.
 * <p>
 * The dialog edits the full template - name, description, context, auto-insert flag and pattern - and
 * adds the template-specific action and optional shortcut on top of the standard template fields.
 * The shortcut field captures an optional key combination. If the chosen combination is already
 * assigned to another template or workbench command, the user is warned and the previous value is restored.
 */
public class SQLTemplatesEditDialog extends BaseDialog {

    private static final Log log = Log.getLog(SQLTemplatesEditDialog.class);

    @Nullable
    private final Template baseTemplate;
    @Nullable
    private final String originalKey;
    @NotNull
    private final String initialPattern;
    @Nullable
    private final SQLTemplateSettings initialSettings;

    private final List<TemplateContextType> contextTypes = new ArrayList<>();

    private Text nameText;
    private Text descriptionText;
    private Combo contextCombo;
    private Button autoInsertCheck;
    private SQLEditorBase sqlEditor;
    @Nullable
    private Text queryText;
    private Combo actionCombo;

    @Nullable
    private Template resultTemplate;
    @Nullable
    private SQLTemplateSettings resultSettings;

    private KeySequenceText shortcutSequenceText;
    @Nullable
    private KeySequence lastShortcutSequence;

    public SQLTemplatesEditDialog(
            @NotNull Shell parentShell,
            @Nullable Template baseTemplate,
            @Nullable String originalName,
            @Nullable String initialPattern,
            @Nullable SQLTemplateSettings templateSettings
    ) {
        super(parentShell, originalName == null
                ? SQLEditorMessages.dialog_templates_edit_new_title
                : SQLEditorMessages.dialog_templates_edit_edit_title, null);
        this.baseTemplate = baseTemplate;
        this.originalKey = originalName == null ? null : resolveOriginalKey(originalName);
        this.initialPattern = initialPattern == null
                ? (baseTemplate == null ? "" : baseTemplate.getPattern()) //$NON-NLS-1$
                : initialPattern;
        this.initialSettings = templateSettings;
    }

    @NotNull
    private static String resolveOriginalKey(@NotNull String originalName) {
        TemplatePersistenceData data = SQLTemplatesUtils.findTemplateData(originalName);
        return data == null
                ? SQLTemplatesUtils.getNewTemplateKey(originalName)
                : SQLTemplatesUtils.getTemplateKey(data);
    }

    @Nullable
    public Template getResultTemplate() {
        return resultTemplate;
    }

    @Nullable
    public SQLTemplateSettings getResultSettings() {
        return resultSettings;
    }

    @Override
    protected Composite createDialogArea(@NotNull Composite parent) {
        Composite composite = super.createDialogArea(parent);

        nameText = UIUtils.createLabelText(composite, SQLEditorMessages.dialog_templates_edit_label_name,
                baseTemplate == null ? "" : baseTemplate.getName()); //$NON-NLS-1$
        nameText.addModifyListener(textModifyListener());

        descriptionText = UIUtils.createLabelText(composite, SQLEditorMessages.dialog_templates_edit_label_description,
                baseTemplate == null || baseTemplate.getDescription() == null ? "" : baseTemplate.getDescription()); //$NON-NLS-1$

        contextCombo = UIUtils.createLabelCombo(composite, SQLEditorMessages.dialog_templates_edit_label_context, SWT.READ_ONLY);
        fillContextTypes();

        autoInsertCheck = UIUtils.createCheckbox(composite, SQLEditorMessages.dialog_templates_edit_check_autoinsert,
                null, baseTemplate == null || baseTemplate.isAutoInsertable(), 2);

        createShortcutCapture(composite, getInitialSettings());

        createQueryEditor(composite);

        actionCombo = UIUtils.createLabelCombo(composite, SQLEditorMessages.dialog_templates_edit_label_action, SWT.READ_ONLY);
        for (SQLTemplateAction action : SQLTemplateAction.values()) {
            actionCombo.add(action.getLabel());
        }
        SQLTemplateAction initialAction = getInitialSettings().getAction();
        actionCombo.select(initialAction.ordinal());
        actionCombo.addModifyListener(textModifyListener());

        createHintLabel(composite, SQLEditorMessages.dialog_templates_selection_variable_hint);

        UIUtils.asyncExec(() -> {
            nameText.setFocus();
            nameText.selectAll();
        });

        return composite;
    }

    /**
     * Fills the context combo with all registered template contexts, keeping the base SQL context first.
     */
    private void fillContextTypes() {
        contextTypes.clear();
        SQLTemplatesRegistry.getInstance().getTemplateContextRegistry().contextTypes()
                .forEachRemaining(contextTypes::add);
        contextTypes.removeIf(java.util.Objects::isNull);
        contextTypes.sort(Comparator.comparing(
                type -> type.getName() == null ? "" : type.getName(), //$NON-NLS-1$
                String.CASE_INSENSITIVE_ORDER));

        TemplateContextType baseContext = SQLTemplatesRegistry.getInstance().getTemplateContextRegistry()
                .getContextType(SQLContextTypeBase.ID_SQL);
        if (baseContext != null) {
            contextTypes.removeIf(type -> SQLContextTypeBase.ID_SQL.equals(type.getId()));
            contextTypes.addFirst(baseContext);
        }

        String baseContextId = baseTemplate == null ? SQLContextTypeBase.ID_SQL : baseTemplate.getContextTypeId();
        for (int i = 0; i < contextTypes.size(); i++) {
            TemplateContextType contextType = contextTypes.get(i);
            contextCombo.add(contextType.getName());
            if (contextType.getId().equals(baseContextId)) {
                contextCombo.select(i);
            }
        }
        if (contextCombo.getSelectionIndex() < 0 && !contextTypes.isEmpty()) {
            contextCombo.select(0);
        }
    }

    /**
     * Creates the shortcut capture field. Clearing the field removes the shortcut; the template
     * remains available through content assist and the Templates view.
     */
    private void createShortcutCapture(@NotNull Composite composite, @Nullable SQLTemplateSettings templateSettings) {
        UIUtils.createControlLabel(composite, SQLEditorMessages.dialog_templates_edit_label_shortcut);
        Text shortcutText = new Text(composite, SWT.BORDER);
        shortcutText.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        shortcutText.setToolTipText(SQLEditorMessages.dialog_templates_edit_shortcut_hint);

        shortcutSequenceText = new KeySequenceText(shortcutText);
        shortcutSequenceText.setKeyStrokeLimit(1);

        KeySequence initialSequence = templateSettings == null ? null : templateSettings.getShortcutKeySequence();
        this.lastShortcutSequence = initialSequence == null ? KeySequence.getInstance() : initialSequence;
        shortcutSequenceText.setKeySequence(lastShortcutSequence);
        shortcutSequenceText.addPropertyChangeListener(event -> {
            if (KeySequenceText.P_KEY_SEQUENCE.equals(event.getProperty())) {
                handleShortcutCaptured();
            }
        });

        createHintLabel(composite, SQLEditorMessages.dialog_templates_edit_shortcut_hint);
    }

    private static void createHintLabel(@NotNull Composite composite, @NotNull String text) {
        Label hintLabel = new Label(composite, SWT.WRAP);
        hintLabel.setText(text);
        GridData gridData = new GridData(GridData.FILL_HORIZONTAL);
        gridData.horizontalSpan = 2;
        hintLabel.setLayoutData(gridData);
    }

    private void handleShortcutCaptured() {
        KeySequence newSequence = shortcutSequenceText.getKeySequence();
        if (newSequence == null || newSequence.equals(lastShortcutSequence)) {
            return;
        }
        if (newSequence.getTriggers().length > 0) {
            String conflict = SQLTemplatesBindingUtils.findShortcutConflict(originalKey, newSequence);
            if (conflict != null) {
                UIUtils.showMessageBox(
                        getShell(),
                        SQLEditorMessages.dialog_templates_shortcut_conflict_title,
                        MessageFormat.format(SQLEditorMessages.dialog_templates_shortcut_conflict_message,
                                newSequence.format(), conflict),
                        SWT.ICON_WARNING);
                shortcutSequenceText.setKeySequence(lastShortcutSequence);
                return;
            }
        }
        this.lastShortcutSequence = newSequence;
    }

    @NotNull
    private GridData queryLayout() {
        GridData gd = new GridData(GridData.FILL_BOTH);
        gd.minimumHeight = 100;
        gd.widthHint = 400;
        gd.heightHint = 120;
        return gd;
    }

    @NotNull
    private ModifyListener textModifyListener() {
        return e -> updateButtonsState();
    }

    @NotNull
    private SQLTemplateSettings getInitialSettings() {
        if (initialSettings != null) {
            return initialSettings;
        }
        if (baseTemplate != null) {
            return SQLTemplateSettingsRegistry.getInstance().getSettings(baseTemplate);
        }
        return new SQLTemplateSettings(SQLTemplateAction.INSERT, null);
    }

    /**
     * Creates an embedded SQL editor with syntax highlighting for the template query.
     * A plain text widget is used when the SQL editor can't be created.
     */
    private void createQueryEditor(@NotNull Composite parent) {
        IWorkbenchPartSite partSite = findActivePartSite();
        if (partSite == null) {
            queryText = UIUtils.createLabelText(parent, SQLEditorMessages.dialog_templates_edit_label_query,
                    initialPattern, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL, queryLayout());
            queryText.addModifyListener(textModifyListener());
            return;
        }
        SQLEditorBase queryViewer = new SQLEditorBase() {
            @Nullable
            @Override
            public DBCExecutionContext getExecutionContext() {
                return null;
            }

            @Override
            protected boolean isAnnotationRulerVisible() {
                return false;
            }
        };
        try {
            queryViewer.init(new SubEditorSite(partSite),
                    new StringEditorInput(
                            SQLEditorMessages.dialog_templates_edit_label_query,
                            initialPattern,
                            false,
                            GeneralUtils.getDefaultFileEncoding()));
        } catch (PartInitException e) {
            log.error("Error initializing template SQL editor", e);
            return;
        }

        UIUtils.createControlLabel(parent, SQLEditorMessages.dialog_templates_edit_label_query);

        Composite editorPH = new Composite(parent, SWT.NONE);
        editorPH.setLayoutData(queryLayout());
        editorPH.setLayout(new FillLayout());
        queryViewer.createPartControl(editorPH);
        queryViewer.reloadSyntaxRules();
        queryViewer.getEditorControl().addModifyListener(textModifyListener());
        editorPH.addDisposeListener(e -> queryViewer.dispose());

        this.sqlEditor = queryViewer;
    }

    @Nullable
    private static IWorkbenchPartSite findActivePartSite() {
        IWorkbenchPage page = UIUtils.getActiveWorkbenchWindow().getActivePage();
        IWorkbenchPart part = page == null ? null : page.getActivePart();
        return part == null ? null : part.getSite();
    }

    @NotNull
    private String getPatternText() {
        if (sqlEditor != null && sqlEditor.getTextViewer() != null) {
            return sqlEditor.getTextViewer().getDocument().get();
        }
        return queryText == null ? "" : queryText.getText(); //$NON-NLS-1$
    }

    private void updateButtonsState() {
        if (getButton(IDialogConstants.OK_ID) != null) {
            getButton(IDialogConstants.OK_ID).setEnabled(isInputValid());
        }
    }

    private boolean isInputValid() {
        return !nameText.getText().trim().isEmpty() && !getPatternText().trim().isEmpty();
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        super.createButtonsForButtonBar(parent);
        updateButtonsState();
    }

    @Override
    protected void okPressed() {
        KeySequence sequence = lastShortcutSequence;
        String shortcut = sequence != null && sequence.getTriggers().length > 0 ? sequence.format() : null;

        int contextIndex = contextCombo.getSelectionIndex();
        TemplateContextType contextType = contextIndex < 0 ? null : contextTypes.get(contextIndex);
        String contextTypeId = contextType == null ? SQLContextTypeBase.ID_SQL : contextType.getId();

        resultTemplate = new Template(
                nameText.getText().trim(),
                descriptionText.getText().trim(),
                contextTypeId,
                getPatternText(),
                autoInsertCheck.getSelection());
        resultSettings = new SQLTemplateSettings(
                SQLTemplateAction.values()[actionCombo.getSelectionIndex()],
                shortcut);
        super.okPressed();
    }
}
