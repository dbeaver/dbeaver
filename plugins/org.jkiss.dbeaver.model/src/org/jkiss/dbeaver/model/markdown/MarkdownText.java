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
package org.jkiss.dbeaver.model.markdown;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.util.List;

/**
 * Text and formatting produced by {@link MarkdownParser}. Offsets are UTF-16 indices
 * in {@link #text()}, with exclusive end positions. Table cells start after a tab.
 */
public record MarkdownText(
    @NotNull String text,
    @NotNull List<Span> spans,
    @NotNull List<Table> tables,
    @NotNull List<Quote> quotes,
    @NotNull List<CodeBlock> codeBlocks
) {
    public MarkdownText {
        spans = List.copyOf(spans);
        tables = List.copyOf(tables);
        quotes = List.copyOf(quotes);
        codeBlocks = List.copyOf(codeBlocks);
    }

    public enum Alignment { LEFT, CENTER, RIGHT }

    public record Span(
        int start, int length, int heading, boolean bold, boolean italic, boolean code,
        boolean strike, int script, @Nullable String link
    ) {
    }

    public record Quote(int start, int end, int depth) {
    }

    public record CodeBlock(int start, int end, int quoteDepth) {
    }

    public record Table(int start, @NotNull List<List<Cell>> rows) {
        public Table {
            rows = rows.stream().map(List::copyOf).toList();
        }
    }

    public record Cell(int start, int length, @Nullable Alignment alignment) {
    }
}
