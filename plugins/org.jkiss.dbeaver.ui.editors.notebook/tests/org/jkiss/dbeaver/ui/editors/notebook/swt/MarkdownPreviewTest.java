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

import org.eclipse.swt.widgets.Display;
import org.jkiss.code.NotNull;

import java.util.List;

public final class MarkdownPreviewTest {
    public static void main(@NotNull String[] args) {
        var display = new Display();
        try {
            checkPreview();
        } finally {
            display.dispose();
        }
    }

    private static void checkPreview() {
        var preview = MarkdownPreview.parse("# 😀 **a *b*** [`c`](https://example.org)\n\n3. one\n4. two\n   - three");
        assert preview.text().equals("😀 a b c\n\n3. one\n4. two\n    • three");
        int end = 0;
        for (var span : preview.spans()) {
            assert span.start() >= end;
            end = span.start() + span.length();
            assert span.length() > 0 && end <= preview.text().length();
        }
        assert preview.spans().stream().anyMatch(s -> s.start() == 5 && s.bold() && s.italic() && s.heading() == 1);
        assert preview.spans().stream().anyMatch(s -> s.code() && "https://example.org".equals(s.link()));
        assert MarkdownPreview.parse("").text().isEmpty();
        assert MarkdownPreview.parse("![chart](file:///chart.png)").text().equals("[chart]");
        assert MarkdownPreview.parse("a\r\nb\r\n\r\n---").text().equals("a b\n\n────────────");

        var quote = MarkdownPreview.parse("> outer\n>\n> > nested\n\nafter");
        assert quote.text().equals("outer\n\nnested\n\nafter") : quote.text();
        assert quote.quotes().equals(List.of(
            new MarkdownPreview.Quote(7, 13, 2), new MarkdownPreview.Quote(0, 13, 1)
        ));

        var table = MarkdownPreview.parse("""
            | Country | Count | Total |
            | :--- | :---: | ---: |
            | Canada | 56 | **303.96** |
            | UK | 4 |
            """);
        assert table.text().equals("\tCountry\tCount\tTotal\n\tCanada\t56\t303.96\n\tUK\t4\t") : table.text();
        var rows = table.tables().getFirst().rows();
        assert rows.size() == 3 && rows.getLast().getLast().length() == 0;
        assert rows.get(1).get(1).alignment() == MarkdownPreview.Alignment.CENTER;
        var total = rows.get(1).getLast();
        assert total.alignment() == MarkdownPreview.Alignment.RIGHT;
        assert table.spans().stream().anyMatch(s -> s.start() == total.start() && s.bold());
        assert MarkdownPreview.parse("- [x] one\n- [ ] two").text().equals("☑ one\n☐ two");
        var escaped = MarkdownPreview.parse("A | B\n---|---\na\\|b | x<br>y\n\nnext");
        assert escaped.text().equals("\tA\tB\n\ta|b\tx y\n\nnext") : escaped.text();
        var formatting = MarkdownPreview.parse("~~**old**~~ H<sub>2</sub>O x<sup>2</sup> <kbd>Enter</kbd>");
        assert formatting.text().equals("old H2O x2 Enter") : formatting.text();
        assert formatting.spans().getFirst().strike() && formatting.spans().getFirst().bold();
        assert formatting.spans().get(1).script() == -1 && formatting.spans().get(2).script() == 1;
        assert formatting.spans().getLast().code();
        assert MarkdownPreview.parse("`~~text~~`").text().equals("~~text~~");
    }
}
