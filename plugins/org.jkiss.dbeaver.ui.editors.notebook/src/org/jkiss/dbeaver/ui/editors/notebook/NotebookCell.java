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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.jkiss.code.NotNull;

public final class NotebookCell {
    public enum Kind { MARKDOWN, SQL, CODE }

    private final String id;
    private final Kind kind;
    private String source;

    public NotebookCell(@NotNull String id, @NotNull Kind kind, @NotNull String source) {
        this.id = id;
        this.kind = kind;
        this.source = source;
    }

    @NotNull
    public String id() {
        return id;
    }

    @NotNull
    public String source() {
        return source;
    }

    void setSource(@NotNull String source) {
        this.source = source;
    }

    public boolean isSql() {
        return kind == Kind.SQL;
    }

    public boolean isMarkdown() {
        return kind == Kind.MARKDOWN;
    }
}
