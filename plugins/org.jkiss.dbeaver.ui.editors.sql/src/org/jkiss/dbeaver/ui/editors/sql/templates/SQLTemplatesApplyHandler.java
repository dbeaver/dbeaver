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

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.utils.CommonUtils;

/**
 * Applies an SQL template in the active SQL editor.
 * <p>
 * The template to apply is specified by the {@link SQLTemplatesConstants#TEMPLATE_KEY_PARAMETER}
 * command parameter, so any number of templates can be bound to arbitrary key combinations.
 */
public class SQLTemplatesApplyHandler extends AbstractHandler {

    @Override
    public Object execute(@NotNull ExecutionEvent event) throws ExecutionException {
        String templateKey = event.getParameter(SQLTemplatesConstants.TEMPLATE_KEY_PARAMETER);
        if (CommonUtils.isEmpty(templateKey)) {
            return null;
        }
        IEditorPart activeEditor = HandlerUtil.getActiveEditor(event);
        if (!(activeEditor instanceof SQLEditorBase editor)) {
            return null;
        }
        Template template = SQLTemplatesUtils.findTemplateByKey(templateKey);
        if (template == null) {
            // The template has been removed since the binding was registered
            return null;
        }
        SQLTemplateSettings templateSettings = SQLTemplateSettingsRegistry.getInstance().getSettingsByKey(templateKey);
        SQLTemplatesApplier.applyTemplate(editor, template, templateSettings);
        return null;
    }
}
