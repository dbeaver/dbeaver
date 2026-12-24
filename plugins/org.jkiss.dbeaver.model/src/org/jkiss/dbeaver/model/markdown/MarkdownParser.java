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
import org.jkiss.dbeaver.model.markdown.MarkdownText.Alignment;
import org.jkiss.dbeaver.model.markdown.MarkdownText.Cell;
import org.jkiss.dbeaver.model.markdown.MarkdownText.CodeBlock;
import org.jkiss.dbeaver.model.markdown.MarkdownText.Quote;
import org.jkiss.dbeaver.model.markdown.MarkdownText.Span;
import org.jkiss.dbeaver.model.markdown.MarkdownText.Table;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Converts a Markdown subset to plain text with formatting ranges.
 * Supports headings, lists, quotes, fenced code, tables and inline formatting.
 * Links are returned as metadata. No external content is loaded.
 */
public final class MarkdownParser {
    private static final int MAX_QUOTE_DEPTH = 16;
    private static final int MAX_TABLE_PADDING = 10_000;
    private static final Pattern HEADING = Pattern.compile("(#{1,6})\\s+(.+)");
    private static final Pattern ITEM = Pattern.compile("(\\s*)([-+*]|\\d+[.)])\\s+(?:\\[([ xX])]\\s+)?(.*)");
    private static final Pattern RULE = Pattern.compile("-{3,}|\\*{3,}|_{3,}");
    private static final Pattern FENCE = Pattern.compile("(```+|~{3,}).*");
    private static final Pattern REFERENCE = Pattern.compile("\\[([^]]+)]\\s*:\\s*(\\S+).*");
    private static final Pattern DELIMITERS = Pattern.compile("\\\\.|`[^`]*`|\\||\\*+|_+|~~");
    private static final Pattern ALIGN = Pattern.compile(":?-+:?");
    private static final Pattern INLINE = Pattern.compile(
        "\\\\(?<escape>\\p{Punct})|(?<image>!?)\\[(?<label>[^\\[\\]]*)](?:\\((?<url>[^)]*)\\)|\\[(?<ref>[^\\[\\]]*)])"
            + "|`+|\\*+|(?<![\\p{L}\\d])_+|~~|(?<br><br\\s*/?>)|<(?<auto>https?://[^<>\\s]+)>|</?[a-z][^<>]*>",
        Pattern.CASE_INSENSITIVE
    );
    private static final int BOLD = 1;
    private static final int ITALIC = 2;
    private static final int STRIKE = 4;
    private static final int CODE = 8;
    private static final int SUB = 16;
    private static final int SUP = 32;

    private boolean inTable;
    private final StringBuilder text = new StringBuilder();
    private final List<Span> spans = new ArrayList<>();
    private final List<Quote> quotes = new ArrayList<>();
    private final List<CodeBlock> codeBlocks = new ArrayList<>();
    private final List<Table> tables = new ArrayList<>();
    private final Map<String, String> references = new HashMap<>();

    private MarkdownParser() {
    }

    @NotNull
    public static MarkdownText parse(@NotNull String source) {
        return new MarkdownParser().parseLines(source.lines().toList());
    }

    @NotNull
    private MarkdownText parseLines(@NotNull List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            var fence = FENCE.matcher(line.strip());
            if (fence.matches()) {
                i = fenceEnd(lines, i + 1, fence.group(1));
                continue;
            }
            var ref = REFERENCE.matcher(line);
            if (ref.matches()) {
                references.put(ref.group(1), ref.group(2));
            }
        }
        blocks(lines, 0);
        return new MarkdownText(text.toString(), spans, tables, quotes, codeBlocks);
    }

    private int fenceEnd(@NotNull List<String> lines, int start, @NotNull String marker) {
        for (int i = start; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.startsWith(marker) && line.chars().allMatch(c -> c == marker.charAt(0))) {
                return i;
            }
        }
        return lines.size();
    }

    private void blocks(@NotNull List<String> lines, int depth) {
        int flags = depth == 0 ? 0 : ITALIC;
        boolean first = true;
        boolean list = false;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String line = raw.strip();
            if (line.isEmpty() || REFERENCE.matcher(raw).matches()) {
                list = false;
                continue;
            }
            var item = ITEM.matcher(raw);
            boolean wasList = list;
            list = item.matches();
            if (!first) {
                text.append(list && wasList ? "\n" : "\n\n");
            }
            first = false;
            var heading = HEADING.matcher(line);
            var fence = FENCE.matcher(line);
            Alignment[] align = tableAlignments(lines, i);
            if (fence.matches()) {
                int start = i + 1;
                i = fenceEnd(lines, start, fence.group(1));
                int offset = text.length();
                append(String.join("\n", lines.subList(start, i)), CODE, 0, null);
                if (text.length() > offset) {
                    codeBlocks.add(new CodeBlock(offset, text.length(), depth));
                }
            } else if (line.startsWith(">") && depth < MAX_QUOTE_DEPTH) {
                final int start = text.length();
                var nested = new ArrayList<String>();
                do {
                    String quote = lines.get(i).stripLeading();
                    nested.add(quote.substring(quote.startsWith("> ") ? 2 : 1));
                    i++;
                } while (i < lines.size() && lines.get(i).stripLeading().startsWith(">"));
                i--;
                blocks(nested, depth + 1);
                quotes.add(new Quote(start, text.length(), depth + 1));
            } else if (heading.matches()) {
                inline(heading.group(2), flags | BOLD, heading.group(1).length(), null);
            } else if (RULE.matcher(line).matches()) {
                text.append("────────────");
            } else if (list) {
                text.append("    ".repeat(item.group(1).length() / 2));
                String task = item.group(3);
                String marker = item.group(2);
                if (task == null) {
                    text.append(marker.length() == 1 ? "• " : marker + " ");
                } else {
                    text.append(" ".equals(task) ? "☐ " : "☑ ");
                }
                inline(item.group(4), flags, 0, null);
            } else if (align != null) {
                i = table(lines, i, flags, align);
            } else {
                var paragraph = new StringBuilder(line);
                while (i + 1 < lines.size() && continuesParagraph(lines.get(i + 1)) && tableAlignments(lines, i + 1) == null) {
                    boolean hardBreak = lines.get(i).endsWith("  ") || lines.get(i).endsWith("\\");
                    if (lines.get(i).endsWith("\\")) {
                        paragraph.setLength(paragraph.length() - 1);
                    }
                    paragraph.append(hardBreak ? '\n' : ' ').append(lines.get(++i).strip());
                }
                inline(paragraph.toString(), flags, 0, null);
            }
        }
    }

    private boolean continuesParagraph(@NotNull String raw) {
        String line = raw.strip();
        return !line.isEmpty() && !line.startsWith(">") && !HEADING.matcher(line).matches()
            && !ITEM.matcher(raw).matches() && !FENCE.matcher(line).matches() && !RULE.matcher(line).matches()
            && !REFERENCE.matcher(raw).matches();
    }

    @NotNull
    private List<String> columns(@NotNull String line) {
        String row = line.strip();
        if (row.startsWith("|")) {
            row = row.substring(1);
        }
        if (row.endsWith("|") && !row.endsWith("\\|")) {
            row = row.substring(0, row.length() - 1);
        }
        var cells = new ArrayList<String>();
        var tokens = DELIMITERS.matcher(row);
        int start = 0;
        while (tokens.find()) {
            if ("|".equals(tokens.group())) {
                cells.add(row.substring(start, tokens.start()));
                start = tokens.end();
            }
        }
        cells.add(row.substring(start));
        return cells;
    }

    @Nullable
    private Alignment[] tableAlignments(@NotNull List<String> lines, int index) {
        if (index + 1 >= lines.size() || !lines.get(index).contains("|")) {
            return null;
        }
        var markers = columns(lines.get(index + 1));
        if (markers.size() != columns(lines.get(index)).size()) {
            return null;
        }
        var alignments = new Alignment[markers.size()];
        for (int j = 0; j < alignments.length; j++) {
            String marker = markers.get(j).strip();
            if (!ALIGN.matcher(marker).matches()) {
                return null;
            }
            if (marker.startsWith(":")) {
                alignments[j] = marker.endsWith(":") ? Alignment.CENTER : Alignment.LEFT;
            } else if (marker.endsWith(":")) {
                alignments[j] = Alignment.RIGHT;
            }
        }
        return alignments;
    }

    private int table(@NotNull List<String> lines, int first, int flags, @NotNull Alignment[] alignments) {
        final int start = text.length();
        var rows = new ArrayList<List<Cell>>();
        inTable = true;
        int i = first;
        int padding = 0;
        do {
            var values = columns(lines.get(i));
            // A wide header followed by many short rows must not allocate a quadratic number of empty cells.
            padding += Math.max(0, alignments.length - values.size());
            if (padding > MAX_TABLE_PADDING) {
                break;
            }
            var row = new ArrayList<Cell>();
            if (i != first) {
                text.append('\n');
            }
            for (int j = 0; j < alignments.length; j++) {
                text.append('\t');
                int offset = text.length();
                if (j < values.size()) {
                    inline(values.get(j).strip().replace('\t', ' '), i == first ? flags | BOLD : flags, 0, null);
                }
                row.add(new Cell(offset, text.length() - offset, alignments[j]));
            }
            rows.add(row);
            i += i == first ? 2 : 1;
        } while (i < lines.size() && lines.get(i).contains("|") && continuesParagraph(lines.get(i)));
        inTable = false;
        tables.add(new Table(start, rows));
        return i - 1;
    }

    private void inline(@NotNull String value, int flags, int heading, @Nullable String link) {
        var tokens = INLINE.matcher(value);
        int from = 0;
        while (tokens.find(from)) {
            append(value.substring(from, tokens.start()), flags, heading, link);
            String token = tokens.group();
            from = tokens.end();
            if (tokens.group("escape") != null) {
                append(tokens.group("escape"), flags, heading, link);
            } else if (tokens.group("label") != null) {
                String label = tokens.group("label");
                String href = tokens.group("ref") == null ? tokens.group("url") : references.get(tokens.group("ref"));
                if (href == null) {
                    append(token, flags, heading, link);
                } else if ("!".equals(tokens.group("image"))) {
                    append("[" + label + "]", flags, heading, link);
                } else {
                    inline(label, flags, heading, href);
                }
            } else if (tokens.group("br") != null) {
                text.append(inTable ? ' ' : '\n');
            } else if (tokens.group("auto") != null) {
                String href = tokens.group("auto");
                append(href, flags, heading, href);
            } else {
                int style = inlineStyle(token);
                if (style == 0) {
                    append(token, token.startsWith("<") ? flags | CODE : flags, heading, link);
                    continue;
                }
                String close = token.startsWith("<") ? "</" + token.substring(1) : token;
                int end = style == CODE || token.startsWith("<") ? value.indexOf(close, from) : emphasisEnd(value, from, token);
                if (end <= from || style != CODE && Character.isWhitespace(value.charAt(from))) {
                    append(token, flags, heading, link);
                    continue;
                }
                String content = value.substring(from, end);
                if (style == CODE) {
                    append(content, flags | CODE, heading, link);
                } else {
                    inline(content, flags | style, heading, link);
                }
                from = end + close.length();
            }
        }
        append(value.substring(from), flags, heading, link);
    }

    private int emphasisEnd(@NotNull String value, int from, @NotNull String marker) {
        var delimiters = DELIMITERS.matcher(value).region(from, value.length());
        while (delimiters.find()) {
            String run = delimiters.group();
            if (run.equals(marker) || run.length() == 3 && run.endsWith(marker)) {
                return delimiters.end() - marker.length();
            }
        }
        return -1;
    }

    private int inlineStyle(@NotNull String token) {
        return token.startsWith("`") ? CODE : switch (token.toLowerCase(Locale.ROOT)) {
            case "**", "__" -> BOLD;
            case "*", "_" -> ITALIC;
            case "***", "___" -> BOLD | ITALIC;
            case "~~" -> STRIKE;
            case "<sub>" -> SUB;
            case "<sup>" -> SUP;
            case "<kbd>" -> CODE;
            default -> 0;
        };
    }

    private void append(@NotNull String value, int flags, int heading, @Nullable String link) {
        if (!value.isEmpty() && (flags != 0 || link != null)) {
            int script = (flags & SUB) != 0 ? -1 : (flags & SUP) != 0 ? 1 : 0;
            spans.add(new Span(
                text.length(), value.length(), heading, (flags & BOLD) != 0, (flags & ITALIC) != 0,
                (flags & CODE) != 0, (flags & STRIKE) != 0, script, link
            ));
        }
        text.append(value);
    }
}
