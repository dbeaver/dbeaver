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
package org.jkiss.dbeaver.ui.editors.notebook.swt;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.util.List;

record MarkdownPreview(
    @NotNull String text,
    @NotNull List<Span> spans,
    @NotNull List<Table> tables,
    @NotNull List<Quote> quotes,
    @NotNull List<CodeBlock> codeBlocks
) {
    enum Alignment { LEFT, CENTER, RIGHT }

    record Span(
        int start, int length, int heading, boolean bold, boolean italic, boolean code,
        boolean strike, int script, @Nullable String link
    ) {
    }

    record Quote(int start, int end, int depth) {
    }

    record CodeBlock(int start, int end, int quoteDepth) {
    }

    record Table(int start, @NotNull List<List<Cell>> rows) {
    }

    record Cell(int start, int length, @Nullable Alignment alignment) {
    }

    @NotNull
    static MarkdownPreview parse(@NotNull String source) {
        return new MarkdownParser().parse(source);
    }
}
