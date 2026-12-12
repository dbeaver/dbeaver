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

import org.jkiss.dbeaver.ui.editors.sql.SQLEditorContributions;

/**
 * SQL templates constants used by the template apply command, shortcut registration and settings storage.
 */
public final class SQLTemplatesConstants {

    /**
     * Workspace configuration file with per-template settings (action and shortcut).
     */
    public static final String SETTINGS_CONFIG_FILE = "sql-template-settings.xml"; //$NON-NLS-1$

    /**
     * Standard template variable which is replaced with the current editor selection.
     * This is the only supported way to reference the selection in a template.
     */
    public static final String SELECTION_VARIABLE = "${selection}"; //$NON-NLS-1$

    /**
     * Id of the apply template command. The template to apply is specified by the
     * {@link #TEMPLATE_KEY_PARAMETER} command parameter, so there is no limit on the number of templates.
     */
    public static final String APPLY_TEMPLATE_COMMAND_ID = "org.jkiss.dbeaver.ui.editors.sql.template.apply"; //$NON-NLS-1$

    /**
     * Name of the command parameter which contains the stable key of the template to apply.
     */
    public static final String TEMPLATE_KEY_PARAMETER = "templateKey"; //$NON-NLS-1$

    /**
     * Scheme used by the user-defined template key bindings.
     */
    public static final String DEFAULT_SCHEME_ID = "org.eclipse.ui.defaultAcceleratorConfiguration"; //$NON-NLS-1$

    /**
     * Key binding context of the focused SQL script editor.
     */
    public static final String SQL_EDITOR_SCRIPT_FOCUSED_CONTEXT_ID = SQLEditorContributions.SQL_EDITOR_CONTROL_CONTEXT;

    private SQLTemplatesConstants() {
    }
}
