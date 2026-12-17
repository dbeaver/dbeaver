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
import org.eclipse.jface.bindings.keys.ParseException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.utils.CommonUtils;

/**
 * Extra settings of an SQL template: what to do on apply and an optional keyboard shortcut.
 * <p>
 * Settings are stored separately from the template pattern because the Eclipse template
 * persistence format does not support custom attributes.
 */
public class SQLTemplateSettings {

    @NotNull
    private final SQLTemplateAction action;

    @Nullable
    private final String shortcut;

    public SQLTemplateSettings(@NotNull SQLTemplateAction action, @Nullable String shortcut) {
        this.action = action;
        this.shortcut = shortcut;
    }

    @NotNull
    public SQLTemplateAction getAction() {
        return action;
    }

    /**
     * Returns the key sequence assigned to the template in the {@link KeySequence#format()} form
     * or null if the template has no shortcut.
     */
    @Nullable
    public String getShortcut() {
        return shortcut;
    }

    public boolean hasShortcut() {
        return CommonUtils.isNotEmpty(shortcut);
    }

    @NotNull
    public String getShortcutLabel() {
        return CommonUtils.isEmpty(shortcut) ? "" : shortcut; //$NON-NLS-1$
    }

    /**
     * Returns the shortcut key sequence or null if it is not set or cannot be parsed.
     */
    @Nullable
    public KeySequence getShortcutKeySequence() {
        if (CommonUtils.isEmpty(shortcut)) {
            return null;
        }
        try {
            return KeySequence.getInstance(shortcut);
        } catch (ParseException e) {
            return null;
        }
    }

    public boolean isDefault() {
        return action == SQLTemplateAction.INSERT && !hasShortcut();
    }
}
