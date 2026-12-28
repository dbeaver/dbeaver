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

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

public final class MarkdownParserTest extends DBeaverUnitTest {
    @Test
    void isolateDocumentsAndProtectParsedRanges() {
        var first = MarkdownParser.parse("[link][id]\n\n[id]: https://example.org\n\na|b\n---|---\n1|2");
        var second = MarkdownParser.parse("[link][id]");
        Assertions.assertEquals("[link][id]", second.text());
        Assertions.assertTrue(second.spans().isEmpty());
        Assertions.assertEquals("https://example.org", first.spans().getFirst().link());
        Assertions.assertThrows(UnsupportedOperationException.class, () -> first.spans().clear());
        Assertions.assertThrows(UnsupportedOperationException.class, () -> first.tables().getFirst().rows().getFirst().clear());
    }

    @Test
    void checkPreview() {
        var preview = MarkdownParser.parse("# 😀 **a *b*** [`c`](https://example.org)\n\n3. one\n4. two\n   - three");
        Assertions.assertEquals("😀 a b c\n\n3. one\n4. two\n    • three", preview.text());
        int end = 0;
        for (var span : preview.spans()) {
            Assertions.assertTrue(span.start() >= end);
            end = span.start() + span.length();
            Assertions.assertTrue(span.length() > 0 && end <= preview.text().length());
        }
        Assertions.assertTrue(preview.spans().stream().anyMatch(s -> s.start() == 5 && s.bold() && s.italic() && s.heading() == 1));
        Assertions.assertTrue(preview.spans().stream().anyMatch(s -> s.code() && "https://example.org".equals(s.link())));
        Assertions.assertTrue(MarkdownParser.parse("").text().isEmpty());
        Assertions.assertEquals("[chart]", MarkdownParser.parse("![chart](file:///chart.png)").text());
        Assertions.assertEquals("a b\n\n────────────", MarkdownParser.parse("a\r\nb\r\n\r\n---").text());
    }

    @Test
    void preserveLiteralText() {
        var preview = MarkdownParser.parse("""
            [Jupyter][doc] and \\*literal\\*<br>**unfinished

            ```sql
            SELECT * FROM t WHERE name = '**bold**';
            ```

            [doc]: https://jupyter.org/
            """);
        Assertions.assertEquals("Jupyter and *literal*\n**unfinished\n\nSELECT * FROM t WHERE name = '**bold**';", preview.text());
        Assertions.assertEquals("https://jupyter.org/", preview.spans().getFirst().link());
        Assertions.assertTrue(preview.spans().getLast().code());
    }

    @Test
    void distinguishCodeBlocksFromInlineCode() {
        var preview = MarkdownParser.parse("""
            Use `x` here.

            ```json
            [
              42

            ]
            ```

            > ~~~sql
            > SELECT 1
            > ~~~
            """);
        Assertions.assertEquals("Use x here.\n\n[\n  42\n\n]\n\nSELECT 1", preview.text());
        Assertions.assertEquals(List.of(
            new MarkdownText.CodeBlock(13, 22, 0),
            new MarkdownText.CodeBlock(24, 32, 1)
        ), preview.codeBlocks());
        Assertions.assertTrue(MarkdownParser.parse("`x` and <kbd>Enter</kbd>").codeBlocks().isEmpty());
    }

    @Test
    void ignoreReferencesInFencedCode() {
        var preview = MarkdownParser.parse("~~~\n[id]: https://example.org\n~~~\n\n[text][id]");
        Assertions.assertTrue(preview.text().endsWith("[text][id]"));
        Assertions.assertTrue(preview.spans().stream().noneMatch(span -> span.link() != null));
    }

    @Test
    void checkQuote() {
        var quote = MarkdownParser.parse("> outer\n>\n> > nested\n\nafter");
        Assertions.assertEquals("outer\n\nnested\n\nafter", quote.text());
        Assertions.assertEquals(List.of(
            new MarkdownText.Quote(7, 13, 2), new MarkdownText.Quote(0, 13, 1)
        ), quote.quotes());
    }

    @Test
    void checkTable() {
        var table = MarkdownParser.parse("""
            | Country | Count | Total |
            | :--- | :---: | ---: |
            | Canada | 56 | **303.96** |
            | UK | 4 |
            """);
        Assertions.assertEquals("\tCountry\tCount\tTotal\n\tCanada\t56\t303.96\n\tUK\t4\t", table.text());
        var rows = table.tables().getFirst().rows();
        Assertions.assertEquals(3, rows.size());
        Assertions.assertEquals(0, rows.getLast().getLast().length());
        Assertions.assertEquals(MarkdownText.Alignment.CENTER, rows.get(1).get(1).alignment());
        var total = rows.get(1).getLast();
        Assertions.assertEquals(MarkdownText.Alignment.RIGHT, total.alignment());
        Assertions.assertTrue(table.spans().stream().anyMatch(s -> s.start() == total.start() && s.bold()));
        Assertions.assertEquals("☑ one\n☐ two", MarkdownParser.parse("- [x] one\n- [ ] two").text());
        var escaped = MarkdownParser.parse("A | B\n---|---\na\\|b | x<br>y\n\nnext");
        Assertions.assertEquals("\tA\tB\n\ta|b\tx y\n\nnext", escaped.text());
    }

    @Test
    void keepTableBoundaries() {
        var preview = MarkdownParser.parse("Report\nA|B\n---|---\n`x|y` | 1\n# Summary | A | B");
        Assertions.assertEquals("Report\n\n\tA\tB\n\tx|y\t1\n\nSummary | A | B", preview.text());
        Assertions.assertEquals(2, preview.tables().getFirst().rows().size());
        Assertions.assertEquals(1, preview.spans().getLast().heading());
    }

    @Test
    void checkInlineFormatting() {
        var formatting = MarkdownParser.parse("~~**old**~~ H<sub>2</sub>O x<sup>2</sup> <kbd>Enter</kbd>");
        Assertions.assertEquals("old H2O x2 Enter", formatting.text());
        Assertions.assertTrue(formatting.spans().getFirst().strike() && formatting.spans().getFirst().bold());
        Assertions.assertTrue(formatting.spans().get(1).script() == -1 && formatting.spans().get(2).script() == 1);
        Assertions.assertTrue(formatting.spans().getLast().code());
        var emphasis = MarkdownParser.parse("*a \\* **bold** `*` b*");
        Assertions.assertEquals("a * bold * b", emphasis.text());
        Assertions.assertTrue(emphasis.spans().stream().anyMatch(span -> span.bold() && span.italic()));
        Assertions.assertEquals("~~text~~", MarkdownParser.parse("`~~text~~`").text());
    }
}
