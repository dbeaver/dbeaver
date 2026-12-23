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
import org.jkiss.code.Nullable;

import java.util.List;

public final class NotebookCell {
    /** Presets offered by the insertion toolbar. */
    public enum Kind {
        MARKDOWN("markdown", null),
        SQL("code", "sql"),
        CODE("code", null);

        final String type;
        final String language;

        Kind(@NotNull String type, @Nullable String language) {
            this.type = type;
            this.language = language;
        }
    }

    private final String id;
    private final String type;
    private final String language;
    private final List<NotebookOutput> outputs;
    private String source;
    private String savedSource;

    public NotebookCell(@NotNull String id, @NotNull Kind kind, @NotNull String source) {
        this(id, kind.type, kind.language, null, source, List.of());
    }

    NotebookCell(
        @NotNull String id,
        @NotNull String type,
        @Nullable String language,
        @Nullable String defaultLanguage,
        @NotNull String source,
        @NotNull List<NotebookOutput> outputs
    ) {
        this.id = id;
        this.type = type;
        this.language = Kind.CODE.type.equals(type) ? (language != null ? language : defaultLanguage) : null;
        this.source = source;
        this.savedSource = source;
        this.outputs = outputs;
    }

    @NotNull
    public List<NotebookOutput> outputs() {
        return outputs;
    }

    void markSaved() {
        savedSource = source;
    }

    boolean isModified() {
        return !savedSource.equals(source);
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

    @NotNull
    public String type() {
        return type;
    }

    @Nullable
    public String language() {
        return language;
    }

    public boolean isSql() {
        return Kind.SQL.language.equalsIgnoreCase(language);
    }

    public boolean isMarkdown() {
        return Kind.MARKDOWN.type.equals(type);
    }
}
