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
package org.jkiss.dbeaver.ui.ai.chat;

import org.eclipse.jface.text.*;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.window.Window;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IEditorReference;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.ai.AIChatAnnotation;
import org.jkiss.dbeaver.model.ai.AIChatConversation;
import org.jkiss.dbeaver.model.ai.AIConstants;
import org.jkiss.dbeaver.model.ai.AIContextSettings;
import org.jkiss.dbeaver.model.ai.functions.ListConnectionsFunction;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQueryListener;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.SqlJobResult;
import org.jkiss.dbeaver.model.sql.parser.SQLParserContext;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.actions.AbstractDataSourceHandler;
import org.jkiss.dbeaver.ui.ai.chat.internal.AIChatMessagesUI;
import org.jkiss.dbeaver.ui.controls.DatabaseLabelProviders;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.registry.SQLPresentationDescriptor;
import org.jkiss.utils.CommonUtils;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public abstract class AIChatControllerBase implements AIChatController {
    private static final Log log = Log.getLog(AIChatControllerBase.class);

    private static final String CHAT_CONSOLE_PART_PROPERTY = "org.jkiss.dbeaver.ui.ai.chatConsole";

    @Override
    public void executeInEditor(@NotNull String text, @Nullable AIChatConversation conversation) {
        DBPDataSourceContainer container = selectSqlConnection(conversation);
        if (container == null) {
            return;
        }
        boolean inNewConsole = DBWorkbench.getPlatform().getPreferenceStore()
            .getBoolean(AIConstants.AI_CHAT_EXECUTE_IN_NEW_CONSOLE);
        Consumer<SQLEditor> executor = editor -> UIUtils.asyncExec(() -> {
            try {
                UIUtils.runWithMonitor(monitor -> {
                    if (!checkEditorConnection(editor, container)) {
                        return false;
                    }

                    boolean dsConnected = DBUtils.initDataSource(
                        monitor, container, e ->
                            executeInEditor(monitor, editor, container, text, inNewConsole)
                    );
                    if (!dsConnected && !CommonUtils.isEmpty(container.getConnectionError())) {
                        throw new DBException("Error connecting to '" + container.getName() + "':\n" + container.getConnectionError());
                    }
                    return dsConnected;
                });
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(AIChatMessagesUI.ai_chat_query_execution_error, null, e);
            }
        });
        if (inNewConsole) {
            this.openChatConsole(container, executor);
        } else {
            this.findOrOpenEditor(container, executor);
        }
    }

    private void executeInEditor(
        @NotNull DBRProgressMonitor monitor,
        @NotNull SQLEditor editor,
        @NotNull DBPDataSourceContainer container,
        @NotNull String text,
        boolean insertQueryText
    ) {
        Document document = new Document(text);
        SQLRuleManager ruleManager = editor.getRuleManager();
        SQLSyntaxManager syntaxManager = editor.getSyntaxManager();
        SQLParserContext parserContext = new SQLParserContext(container, syntaxManager, ruleManager, document);
        List<SQLScriptElement> scriptElements = SQLScriptParser.extractScriptQueries(
            parserContext, 0, text.length(), true, false, true
        );

        DBPDataSource dataSource = container.getDataSource();
        if (dataSource == null) {
            return;
        }
        if (!AIUtils.confirmExecutionIfNeeded(dataSource, scriptElements, false)) {
            return;
        }
        try {
            DBCExecutionContext executionContext = AbstractDataSourceHandler.getExecutionContextFromPart(editor);
            if (executionContext != null && executionContext.getDataSource() != dataSource) {
                throw new DBException("The SQL editor connection has changed");
            }
            AIUtils.disableAutoCommitIfNeeded(monitor, scriptElements, executionContext);
        } catch (DBException e) {
            log.error("Error when trying to disable auto-commit:", e);
            return;
        }


        boolean oldShowScriptRulerOnExecution = editor.getShowScriptRulerOnExecution();
        SQLQueryListener queryListener = new SQLQueryListener() {
            @Override
            public void onEndSqlJob(@NotNull DBCSession session, @NotNull SqlJobResult result) {
                UIUtils.asyncExec(() ->
                    editor.setShowScriptRulerOnExecution(oldShowScriptRulerOnExecution));
            }
        };
        UIUtils.syncExec(() -> {
            if (!checkEditorConnection(editor, container)) {
                return;
            }
            List<SQLScriptElement> queriesToExecute = scriptElements;
            if (insertQueryText) {
                IRegion queryRegion = setConsoleText(editor, text);
                if (queryRegion == null) {
                    return;
                }
                List<SQLScriptElement> reExtracted = editor.extractScriptQueries(
                    queryRegion.getOffset(), queryRegion.getLength(), true, false, true
                );
                if (reExtracted != null) {
                    queriesToExecute = reExtracted;
                }
            }
            DBPDataSourceContainer executionContainer = editor.getDataSourceContainer();
            if (executionContainer == null) {
                editor.setShowScriptRulerOnExecution(oldShowScriptRulerOnExecution);
                return;
            }
            try {
                AIUtils.checkQueryPermissions(executionContainer, queriesToExecute);
            } catch (DBException e) {
                editor.setShowScriptRulerOnExecution(oldShowScriptRulerOnExecution);
                DBWorkbench.getPlatformUI().showError(AIChatMessagesUI.ai_chat_query_execution_error, null, e);
                return;
            }
            editor.setShowScriptRulerOnExecution(false);
            editor.processQueries(
                queriesToExecute,
                queriesToExecute.size() > 1,
                false,
                false,
                true,
                queryListener,
                null
            );
        });
    }

    @Override
    public void openInEditor(@NotNull String text, @Nullable AIChatConversation conversation) {
        DBPDataSourceContainer container = selectSqlConnection(conversation);
        if (container == null) {
            return;
        }
        this.findOrOpenEditor(container, editor -> {
            if (!checkEditorConnection(editor, container)) {
                return;
            }
            IRegion insertedRegion = insertText(editor, text);
            if (insertedRegion == null) {
                return;
            }
            editor.showExtraPresentation((SQLPresentationDescriptor) null);

            if (conversation != null) {
                IAnnotationModel annotationModel = Objects.requireNonNull(editor.getAnnotationModel());
                annotationModel.addAnnotation(
                    new AIChatAnnotation(conversation.getId()),
                    new Position(insertedRegion.getOffset(), insertedRegion.getLength())
                );
            }
        });
    }

    @Nullable
    private static IRegion insertText(@NotNull SQLEditor editor, @NotNull String text) {
        ISelection selection = editor.getSelectionProvider().getSelection();
        IDocument document = editor.getDocument();
        if (document == null || !(selection instanceof TextSelection textSelection)) {
            return null;
        }
        try {
            int offset = textSelection.getOffset();
            int length = textSelection.getLength();
            SQLScriptElement query = editor.extractQueryAtPos(offset);
            if (query != null) {
                offset = query.getOffset();
                length = query.getLength();
            }
            document.replace(offset, length, text);
            editor.getSelectionProvider().setSelection(new TextSelection(offset + text.length(), 0));
            return new Region(offset, text.length());
        } catch (BadLocationException ex) {
            DBWorkbench.getPlatformUI().showError(
                AIChatMessagesUI.ai_chat_insert_sql_title,
                AIChatMessagesUI.ai_chat_insert_sql_error,
                ex
            );
            return null;
        }
    }

    @Nullable
    private static IRegion setConsoleText(@NotNull SQLEditor editor, @NotNull String text) {
        IDocument document = editor.getDocument();
        if (document == null) {
            return null;
        }
        document.set(text);
        editor.getSelectionProvider().setSelection(new TextSelection(text.length(), 0));
        return new Region(0, text.length());
    }

    private void openNewEditor(@NotNull DBPDataSourceContainer container, @NotNull Consumer<SQLEditor> consumer) {
        SQLEditorUtils.openNewSqlConsoleAndTryConnect(container, editorOrNull -> {
            if (editorOrNull != null) {
                consumer.accept(editorOrNull);
            }
        });
    }

    private void openChatConsole(@NotNull DBPDataSourceContainer container, @NotNull Consumer<SQLEditor> consumer) {
        SQLEditor chatConsole = findChatConsole(container);
        if (chatConsole != null) {
            IWorkbenchPage page = UIUtils.getActiveWorkbenchWindow().getActivePage();
            if (page != null) {
                page.activate(chatConsole);
            }
            consumer.accept(chatConsole);
            return;
        }
        SQLEditorUtils.openNewSqlConsoleAndTryConnect(container, editorOrNull -> {
            if (editorOrNull != null) {
                editorOrNull.setPartProperty(CHAT_CONSOLE_PART_PROPERTY, Boolean.TRUE.toString());
                consumer.accept(editorOrNull);
            }
        });
    }

    @Nullable
    private SQLEditor findChatConsole(@NotNull DBPDataSourceContainer container) {
        IWorkbenchPage page = UIUtils.getActiveWorkbenchWindow().getActivePage();
        if (page == null) {
            return null;
        }
        for (IEditorReference reference : page.getEditorReferences()) {
            IEditorPart editor = reference.getEditor(false);
            if (editor instanceof SQLEditor sqlEditor && sqlEditor.getDataSourceContainer() == container
                && Boolean.parseBoolean(sqlEditor.getPartProperty(CHAT_CONSOLE_PART_PROPERTY))) {
                return sqlEditor;
            }
        }
        return null;
    }

    private void findOrOpenEditor(@NotNull DBPDataSourceContainer container, @NotNull Consumer<SQLEditor> consumer) {
        IWorkbenchWindow window = UIUtils.getActiveWorkbenchWindow();
        IWorkbenchPage page = window.getActivePage();
        if (page == null) {
            return;
        }
        IEditorPart activeEditor = page.getActiveEditor();
        if (activateEditor(consumer, activeEditor, container, page)) {
            return;
        }
        for (IEditorReference reference : page.getEditorReferences()) {
            IEditorPart editor = reference.getEditor(false);
            if (activateEditor(consumer, editor, container, page)) {
                return;
            }
        }

        openNewEditor(container, consumer);
    }

    private static boolean activateEditor(
        @NotNull Consumer<SQLEditor> consumer,
        @Nullable IEditorPart editor,
        @Nullable DBPDataSourceContainer container,
        @NotNull IWorkbenchPage page
    ) {
        if (editor instanceof SQLEditor sqlEditor && sqlEditor.getDataSourceContainer() == container) {
            page.activate(editor);
            consumer.accept(sqlEditor);
            return true;
        }
        return false;
    }

    @Nullable
    private DBPDataSourceContainer selectSqlConnection(@Nullable AIChatConversation conversation) {
        List<DBPDataSourceContainer> containers;
        if (conversation != null) {
            containers = getSqlConnections(conversation);
        } else {
            AIContextSettings settings = getContextSettings();
            DBPDataSourceContainer container = settings == null ? null : settings.getDataSourceContainer();
            containers = container == null ? List.of() : List.of(container);
        }
        if (containers.isEmpty()) {
            DBWorkbench.getPlatformUI().showError(
                AIChatMessagesUI.ai_chat_open_editor_error, AIChatMessagesUI.ai_chat_active_connection_required);
            return null;
        }
        if (containers.size() == 1 && conversation == null) {
            return containers.getFirst();
        }
        ElementListSelectionDialog dialog = new ElementListSelectionDialog(
            UIUtils.getActiveWorkbenchShell(), new DatabaseLabelProviders.ConnectionLabelProvider());
        dialog.setTitle(AIChatMessagesUI.ai_chat_sql_connection_title);
        dialog.setMessage(AIChatMessagesUI.ai_chat_sql_connection_message);
        dialog.setMultipleSelection(false);
        dialog.setElements(containers.toArray());
        if (dialog.open() == Window.OK && dialog.getFirstResult() instanceof DBPDataSourceContainer selected
            && conversation != null && getSqlConnections(conversation).contains(selected)) {
            return selected;
        }
        return null;
    }

    @NotNull
    private static List<DBPDataSourceContainer> getSqlConnections(@NotNull AIChatConversation conversation) {
        String projectId = conversation.getAllConnectionsProjectId();
        return projectId == null ? conversation.getDataSources()
            : ListConnectionsFunction.getProjectConnections(DBWorkbench.getPlatform().getWorkspace(), projectId);
    }

    private static boolean checkEditorConnection(@NotNull SQLEditor editor, @NotNull DBPDataSourceContainer container) {
        if (editor.getDataSourceContainer() == container) {
            return true;
        }
        DBWorkbench.getPlatformUI().showError(
            AIChatMessagesUI.ai_chat_sql_connection_title, AIChatMessagesUI.ai_chat_sql_connection_changed);
        return false;
    }

}
