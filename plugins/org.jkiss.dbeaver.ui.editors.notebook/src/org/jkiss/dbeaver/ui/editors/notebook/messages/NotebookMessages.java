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
package org.jkiss.dbeaver.ui.editors.notebook.messages;

import org.eclipse.osgi.util.NLS;

public final class NotebookMessages extends NLS {
    public static String moveCell;
    public static String deleteCell;
    public static String confirmDelete;
    public static String addSql;
    public static String addMarkdown;
    public static String addCode;
    public static String save;
    public static String edit;
    public static String preview;
    public static String saveCopy;
    public static String saveConflict;
    public static String run;
    public static String singleStatement;
    public static String connection;
    public static String error;
    public static String invalid;
    public static String openSource;
    public static String savedOutput;
    public static String unsupportedOutput;
    public static String affectedRows;
    public static String rerun;
    public static String truncated;
    public static String missingParameter;

    static {
        initializeMessages(NotebookMessages.class.getName(), NotebookMessages.class);
    }

    private NotebookMessages() {
    }
}
