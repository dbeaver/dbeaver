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

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IContributionItem;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.jface.text.templates.persistence.TemplatePersistenceData;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.actions.CompoundContributionItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.ui.editors.sql.preferences.PrefPageSQLTemplates;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Dynamic content of the SQL editor "Templates" menu.
 * <p>
 * The menu does not duplicate template insertion: insertion is available through content assist and the
 * Templates panel, which always insert the template text with linked-mode editing. The menu only lists
 * templates configured to execute, so their action can be triggered without a shortcut. It also allows
 * saving the current selection as a template and opens the SQL Templates preference page.
 */
public class SQLTemplatesMenuContributor extends CompoundContributionItem {

    private static final String EXECUTE_MENU_ID = "org.jkiss.dbeaver.ui.editors.sql.SQLEditor.templates.execute"; //$NON-NLS-1$

    @Override
    protected IContributionItem[] getContributionItems() {
        List<IContributionItem> items = new ArrayList<>();
        List<Template> executableTemplates = getExecutableTemplates();
        if (!executableTemplates.isEmpty()) {
            MenuManager executeMenu = new MenuManager(
                    SQLEditorMessages.menu_templates_execute, EXECUTE_MENU_ID);
            for (Template template : executableTemplates) {
                executeMenu.add(new ApplyTemplateAction(template));
            }
            items.add(executeMenu);
            items.add(new Separator());
        }
        items.add(new ActionContributionItem(new SaveSelectionAction()));
        items.add(new ActionContributionItem(new ManageTemplatesAction()));
        return items.toArray(new IContributionItem[0]);
    }

    /**
     * Returns templates which perform an action other than plain insertion and fit the active editor.
     */
    @NotNull
    private List<Template> getExecutableTemplates() {
        SQLEditorBase editor = getActiveSQLEditor();
        List<Template> templates = new ArrayList<>();
        for (Template template : SQLTemplatesRegistry.getInstance().getTemplateStore().getTemplates()) {
            if (!SQLTemplateSettingsRegistry.getInstance().getSettings(template).getAction().isExecutable()) {
                continue;
            }
            if (editor == null
                || SQLEditorUtils.isTemplateContextFitsEditorContext(template.getContextTypeId(), editor)) {
                templates.add(template);
            }
        }
        templates.sort(Comparator.comparing(Template::getName, String.CASE_INSENSITIVE_ORDER));
        return templates;
    }

    private class ApplyTemplateAction extends Action {

        private final Template template;

        ApplyTemplateAction(@NotNull Template template) {
            super(getActionLabel(template));
            this.template = template;
            setImageDescriptor(DBeaverIcons.getImageDescriptor(DBIcon.SQL_TEXT));
        }

        @Override
        public void run() {
            SQLEditorBase editor = getActiveSQLEditor();
            if (editor != null) {
                SQLTemplateSettings settings = SQLTemplateSettingsRegistry.getInstance().getSettings(template);
                SQLTemplatesApplier.applyTemplate(editor, template, settings);
            }
        }
    }

    @NotNull
    private static String getActionLabel(@NotNull Template template) {
        SQLTemplateSettings settings = SQLTemplateSettingsRegistry.getInstance().getSettings(template);
        return settings.hasShortcut()
                ? template.getName() + " (" + settings.getShortcutLabel() + ")" //$NON-NLS-1$ //$NON-NLS-2$
                : template.getName();
    }

    private class SaveSelectionAction extends Action {

        SaveSelectionAction() {
            super(SQLEditorMessages.menu_templates_save_selection);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(DBIcon.SQL_TEXT));
        }

        @Override
        public void run() {
            SQLEditorBase editor = getActiveSQLEditor();
            if (editor == null) {
                return;
            }
            ISelection selection = editor.getSelectionProvider().getSelection();
            String selectionText = selection instanceof ITextSelection textSelection ? textSelection.getText() : ""; //$NON-NLS-1$
            if (selectionText.isBlank()) {
                return;
            }
            if (!DBWorkbench.getPlatform().getWorkspace().hasRealmPermission(RMConstants.PERMISSION_CONFIGURATION_MANAGER)) {
                return;
            }
            SQLTemplatesEditDialog dialog = new SQLTemplatesEditDialog(
                    UIUtils.getActiveWorkbenchShell(), null, null, selectionText, null);
            if (dialog.open() == IDialogConstants.OK_ID) {
                Template template = dialog.getResultTemplate();
                SQLTemplateSettings settings = dialog.getResultSettings();
                if (template != null && settings != null) {
                    TemplatePersistenceData data = SQLTemplatesUtils.addTemplate(template);
                    SQLTemplatesUtils.save();
                    SQLTemplateSettingsRegistry.getInstance().updateSettings(
                            SQLTemplatesUtils.getTemplateKey(data), settings);
                }
            }
        }

        @Override
        public boolean isEnabled() {
            SQLEditorBase editor = getActiveSQLEditor();
            if (editor == null
                || !DBWorkbench.getPlatform().getWorkspace().hasRealmPermission(RMConstants.PERMISSION_CONFIGURATION_MANAGER)) {
                return false;
            }
            ISelection selection = editor.getSelectionProvider().getSelection();
            return selection instanceof ITextSelection textSelection && textSelection.getLength() > 0;
        }
    }

    private class ManageTemplatesAction extends Action {

        ManageTemplatesAction() {
            super(SQLEditorMessages.menu_templates_manage);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(DBIcon.TREE_INFO));
        }

        @Override
        public void run() {
            // Reuse the standard SQL Templates preference page instead of duplicating template CRUD UI
            UIUtils.showPreferencesFor(UIUtils.getActiveWorkbenchShell(), null, PrefPageSQLTemplates.PAGE_ID);
        }
    }

    @Nullable
    private SQLEditorBase getActiveSQLEditor() {
        IEditorPart activeEditor = UIUtils.getActiveWorkbenchWindow().getActivePage().getActiveEditor();
        return activeEditor instanceof SQLEditorBase editor ? editor : null;
    }
}
