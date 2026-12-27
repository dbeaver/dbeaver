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

import org.eclipse.core.commands.Command;
import org.eclipse.core.commands.Parameterization;
import org.eclipse.core.commands.ParameterizedCommand;
import org.eclipse.core.commands.common.NotDefinedException;
import org.eclipse.jface.bindings.Binding;
import org.eclipse.jface.bindings.keys.KeyBinding;
import org.eclipse.jface.bindings.keys.KeySequence;
import org.eclipse.jface.text.templates.Template;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.internal.keys.BindingService;
import org.eclipse.ui.keys.IBindingService;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Registers user-defined SQL template shortcuts in the workbench.
 * <p>
 * Every template with a custom shortcut gets its own runtime binding for the parameterized
 * {@link SQLTemplatesConstants#APPLY_TEMPLATE_COMMAND_ID} command. Bindings are not persisted;
 * they are rebuilt on application start and whenever the template settings change.
 */
public final class SQLTemplatesBindingUtils {

    private static final Log log = Log.getLog(SQLTemplatesBindingUtils.class);

    private static final List<KeyBinding> registeredBindings = new ArrayList<>();

    private SQLTemplatesBindingUtils() {
    }

    /**
     * Rebuilds the user-defined template key bindings. The work is performed on the UI thread.
     * Does nothing if the workbench is not running yet.
     */
    public static void refreshTemplateBindings(@NotNull Map<String, SQLTemplateSettings> settings) {
        if (!PlatformUI.isWorkbenchRunning()) {
            return;
        }
        Map<String, SQLTemplateSettings> snapshot = Map.copyOf(settings);
        if (UIUtils.isUIThread()) {
            doRefreshTemplateBindings(snapshot);
        } else {
            UIUtils.asyncExec(() -> doRefreshTemplateBindings(snapshot));
        }
    }

    /**
     * Returns the name of the template or workbench command which already uses the given key sequence,
     * or null if the sequence is free. The template being edited is excluded from the search.
     */
    @Nullable
    public static String findShortcutConflict(@Nullable String editedTemplateKey, @NotNull KeySequence sequence) {
        for (Map.Entry<String, SQLTemplateSettings> entry
                : SQLTemplateSettingsRegistry.getInstance().getAllSettings().entrySet()) {
            if (CommonUtils.equalObjects(entry.getKey(), editedTemplateKey)) {
                continue;
            }
            Template template = SQLTemplatesUtils.findTemplateByKey(entry.getKey());
            if (template == null) {
                continue;
            }
            KeySequence templateSequence = entry.getValue().getShortcutKeySequence();
            if (templateSequence != null && templateSequence.equals(sequence)) {
                return template.getName();
            }
        }
        if (!PlatformUI.isWorkbenchRunning() || !UIUtils.isUIThread()) {
            return null;
        }
        IBindingService bindingService = PlatformUI.getWorkbench().getService(IBindingService.class);
        if (!(bindingService instanceof BindingService bindingSvc)) {
            return null;
        }
        for (Binding binding : bindingSvc.getBindings()) {
            ParameterizedCommand bindingCommand = binding.getParameterizedCommand();
            if (bindingCommand == null) {
                continue;
            }
            if (SQLTemplatesConstants.APPLY_TEMPLATE_COMMAND_ID.equals(bindingCommand.getId())) {
                continue;
            }
            if (binding.getTriggerSequence() instanceof KeySequence boundSequence
                && boundSequence.equals(sequence)) {
                return getCommandName(bindingCommand);
            }
        }
        return null;
    }

    private static synchronized void doRefreshTemplateBindings(@NotNull Map<String, SQLTemplateSettings> settings) {
        try {
            IBindingService bindingService = PlatformUI.getWorkbench().getService(IBindingService.class);
            if (!(bindingService instanceof BindingService bindingSvc)) {
                return;
            }
            for (KeyBinding binding : registeredBindings) {
                bindingSvc.removeBinding(binding);
            }
            registeredBindings.clear();
            ICommandService commandService = PlatformUI.getWorkbench().getService(ICommandService.class);
            Command applyCommand = commandService.getCommand(SQLTemplatesConstants.APPLY_TEMPLATE_COMMAND_ID);
            if (applyCommand == null) {
                return;
            }
            for (Map.Entry<String, SQLTemplateSettings> entry : settings.entrySet()) {
                KeySequence sequence = entry.getValue().getShortcutKeySequence();
                if (sequence == null || SQLTemplatesUtils.findTemplateByKey(entry.getKey()) == null) {
                    continue;
                }
                Parameterization[] parameters = new Parameterization[]{
                        new Parameterization(
                                applyCommand.getParameter(SQLTemplatesConstants.TEMPLATE_KEY_PARAMETER),
                                entry.getKey())
                };
                ParameterizedCommand command = new ParameterizedCommand(applyCommand, parameters);
                KeyBinding binding = new KeyBinding(
                        sequence,
                        command,
                        SQLTemplatesConstants.DEFAULT_SCHEME_ID,
                        SQLTemplatesConstants.SQL_EDITOR_SCRIPT_FOCUSED_CONTEXT_ID,
                        null,
                        null,
                        null,
                        Binding.USER);
                bindingSvc.addBinding(binding);
                registeredBindings.add(binding);
            }
        } catch (Throwable e) {
            log.debug("Error updating SQL template key bindings", e);
        }
    }

    @NotNull
    private static String getCommandName(@NotNull ParameterizedCommand command) {
        try {
            return command.getName();
        } catch (NotDefinedException e) {
            return command.getId();
        }
    }
}
