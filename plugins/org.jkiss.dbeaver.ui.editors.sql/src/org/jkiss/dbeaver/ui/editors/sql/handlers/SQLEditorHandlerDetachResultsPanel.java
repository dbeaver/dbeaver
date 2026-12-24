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
package org.jkiss.dbeaver.ui.editors.sql.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.commands.IElementUpdater;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.menus.UIElement;
import org.eclipse.ui.services.IServiceLocator;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorCommands;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.util.Map;

/**
 * Moves the SQL editor results panel into a separate window or back into the editor.
 */
public class SQLEditorHandlerDetachResultsPanel extends AbstractHandler implements IElementUpdater {

    @Nullable
    @Override
    public Object execute(@NotNull ExecutionEvent event) {
        SQLEditor editor = RuntimeUtils.getObjectAdapter(HandlerUtil.getActiveEditor(event), SQLEditor.class);
        if (editor != null) {
            editor.toggleResultsPanelDetached();
        }
        return null;
    }

    @Override
    public void updateElement(@NotNull UIElement element, @Nullable Map parameters) {
        IWorkbenchWindow workbenchWindow = element.getServiceLocator().getService(IWorkbenchWindow.class);
        if (workbenchWindow == null || workbenchWindow.getActivePage() == null) {
            return;
        }
        IEditorPart activeEditor = workbenchWindow.getActivePage().getActiveEditor();
        SQLEditor editor = activeEditor == null ? null : RuntimeUtils.getObjectAdapter(activeEditor, SQLEditor.class);
        if (editor != null) {
            element.setText(editor.isResultsPanelDetached()
                ? SQLEditorMessages.action_result_tabs_attach_panel
                : SQLEditorMessages.action_result_tabs_detach_panel);
        }
    }

    /**
     * Updates the command label in menus after the results panel was detached or attached.
     */
    public static void refreshCommandState(@NotNull IServiceLocator serviceLocator) {
        ICommandService commandService = serviceLocator.getService(ICommandService.class);
        if (commandService != null) {
            commandService.refreshElements(SQLEditorCommands.CMD_SQL_EDITOR_DETACH_PANEL, null);
        }
    }
}
