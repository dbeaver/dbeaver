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

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.jface.text.templates.GlobalTemplateVariables;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.jface.text.templates.TemplateBuffer;
import org.eclipse.jface.text.templates.TemplateContextType;
import org.eclipse.jface.text.templates.TemplateException;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.swt.SWT;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.utils.CommonUtils;

import java.util.List;

/**
 * Applies an SQL template according to its {@link SQLTemplateAction}.
 * <p>
 * This is the single entry point for actions which need the template text (execute, insert and execute).
 * Plain insertion always goes through the standard templates page, so content assist, the templates
 * panel and the "insert only" action share the same insertion code with linked-mode editing.
 * <p>
 * All template text is evaluated by the standard SQL template engine, so variables such as
 * {@code ${selection}} or driver-specific resolvers behave exactly as they do on insertion.
 */
public final class SQLTemplatesApplier {

    private static final Log log = Log.getLog(SQLTemplatesApplier.class);

    private SQLTemplatesApplier() {
    }

    public static void applyTemplate(
            @NotNull SQLEditorBase editor,
            @NotNull Template template,
            @NotNull SQLTemplateSettings templateSettings
    ) {
        SQLTemplateAction action = templateSettings.getAction();
        ITextSelection selection = getTextSelection(editor);
        int offset = selection == null ? 0 : selection.getOffset();
        int length = selection == null ? 0 : selection.getLength();
        String selectionText = selection == null ? "" : selection.getText(); //$NON-NLS-1$
        boolean hasSelection = !CommonUtils.isEmpty(selectionText);

        boolean execute = action != SQLTemplateAction.INSERT;
        if (execute && !hasSelection && template.getPattern().contains(SQLTemplatesConstants.SELECTION_VARIABLE)) {
            UIUtils.showMessageBox(
                    editor.getSite().getShell(),
                    SQLEditorMessages.dialog_templates_no_selection_title,
                    SQLEditorMessages.dialog_templates_no_selection_message,
                    SWT.ICON_WARNING);
            return;
        }

        if (action == SQLTemplateAction.INSERT) {
            // Insert through the templates page to keep linked-mode editing of template variables
            IDocument document = editor.getDocument();
            if (document != null) {
                editor.getTemplatesPage().insertTemplate(template, document);
            }
            return;
        }

        String text = evaluateTemplate(editor, template, offset, length, selectionText);
        if (text == null) {
            return;
        }
        if (action == SQLTemplateAction.INSERT_AND_EXECUTE) {
            IDocument document = editor.getDocument();
            if (document == null) {
                return;
            }
            try {
                document.replace(offset, length, text);
            } catch (BadLocationException e) {
                log.error("Can't insert template '" + template.getName() + "' into SQL editor", e);
                return;
            }
            editor.getSelectionProvider().setSelection(new TextSelection(offset + text.length(), 0));
        }
        executeTemplateQuery(editor, template, text);
    }

    /**
     * Evaluates the template to plain text using the SQL template engine.
     */
    @Nullable
    private static String evaluateTemplate(
            @NotNull SQLEditorBase editor,
            @NotNull Template template,
            int offset,
            int length,
            @NotNull String selectionText
    ) {
        IDocument document = editor.getDocument();
        if (document == null) {
            return null;
        }
        TemplateContextType contextType = SQLTemplatesRegistry.getInstance().getTemplateContextRegistry()
                .getContextType(template.getContextTypeId());
        if (contextType == null) {
            return template.getPattern();
        }
        try {
            SQLContext context = new SQLContext(contextType, document, new Position(offset, length), editor);
            context.setVariable(GlobalTemplateVariables.SELECTION, selectionText);
            TemplateBuffer buffer = context.evaluate(template);
            return buffer == null ? template.getPattern() : buffer.getString();
        } catch (BadLocationException | TemplateException e) {
            log.error("Can't evaluate SQL template '" + template.getName() + "'", e);
            UIUtils.showMessageBox(
                    editor.getSite().getShell(),
                    SQLEditorMessages.dialog_templates_evaluate_error_title,
                    e.getMessage(),
                    SWT.ICON_ERROR);
            return null;
        }
    }

    private static void executeTemplateQuery(
            @NotNull SQLEditorBase editor,
            @NotNull Template template,
            @NotNull String text
    ) {
        if (editor instanceof SQLEditor sqlEditor && sqlEditor.getDataSource() != null) {
            SQLQuery query = new SQLQuery(sqlEditor.getDataSource(), text, 0, text.length());
            sqlEditor.processQueries(List.of(query), false, false, false, true, null, null);
            sqlEditor.refreshActions();
        } else {
            log.debug("Can't execute SQL template '" + template.getName() + "': no SQL editor datasource");
        }
    }

    @Nullable
    private static ITextSelection getTextSelection(@NotNull SQLEditorBase editor) {
        ISelectionProvider selectionProvider = editor.getSelectionProvider();
        if (selectionProvider != null && selectionProvider.getSelection() instanceof ITextSelection textSelection) {
            return textSelection;
        }
        return null;
    }
}
