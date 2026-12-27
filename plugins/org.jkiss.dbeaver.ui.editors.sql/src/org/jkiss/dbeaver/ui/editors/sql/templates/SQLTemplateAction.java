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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;

/**
 * What should happen when an SQL template is applied from the Templates menu or by its shortcut.
 */
public enum SQLTemplateAction {

    /**
     * Insert the template text into the editor only.
     */
    INSERT("insert"),

    /**
     * Insert the template text into the editor and execute it right away.
     */
    INSERT_AND_EXECUTE("insert-execute"),

    /**
     * Execute the template query without inserting it into the editor.
     */
    EXECUTE_ONLY("execute");

    @NotNull
    private final String id;

    SQLTemplateAction(@NotNull String id) {
        this.id = id;
    }

    @NotNull
    public String getId() {
        return id;
    }

    /**
     * Returns true if applying the template does more than inserting its text.
     */
    public boolean isExecutable() {
        return this != INSERT;
    }

    /**
     * Returns the localized user-facing label of the action.
     */
    @NotNull
    public String getLabel() {
        return switch (this) {
            case INSERT -> SQLEditorMessages.dialog_templates_action_insert;
            case INSERT_AND_EXECUTE -> SQLEditorMessages.dialog_templates_action_insert_execute;
            case EXECUTE_ONLY -> SQLEditorMessages.dialog_templates_action_execute;
        };
    }

    /**
     * Resolves the action by its persistence id.
     */
    @NotNull
    public static SQLTemplateAction byId(@Nullable String id) {
        if (id != null) {
            for (SQLTemplateAction action : values()) {
                if (action.id.equals(id)) {
                    return action;
                }
            }
        }
        return INSERT;
    }
}
