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

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

record MarkdownPreview(
    @NotNull String text,
    @NotNull List<Span> spans,
    @NotNull List<Table> tables,
    @NotNull List<Quote> quotes
) {
    private static final String KEY = MarkdownPreview.class.getName() + ".lexer";
    private static final Gson GSON = new Gson();

    enum Alignment { LEFT, CENTER, RIGHT }

    record Span(
        int start, int length, int heading, boolean bold, boolean italic, boolean code,
        boolean strike, int script, @Nullable String link
    ) {
    }

    record Quote(int start, int end, int depth) {
    }

    record Table(int start, @NotNull List<List<Cell>> rows) {
    }

    record Cell(int start, int length, @Nullable Alignment alignment) {
    }

    @NotNull
    static MarkdownPreview parse(@NotNull String source) {
        return parseAll(List.of(source)).getFirst();
    }

    @NotNull
    static List<MarkdownPreview> parseAll(@NotNull List<String> sources) {
        if (sources.isEmpty()) {
            return List.of();
        }
        var browser = lexer();
        if (browser == null) {
            return plainText(sources);
        }
        try {
            // Use one bridge call per batch. Notebook HTML never enters the browser DOM.
            var result = browser.evaluate("return JSON.stringify(" + GSON.toJson(sources) + ".map(notebookPreview));");
            if (result instanceof String json) {
                var previews = GSON.fromJson(json, MarkdownPreview[].class);
                if (previews != null && previews.length == sources.size()) {
                    return List.of(previews);
                }
            }
            Log.getLog(MarkdownPreview.class).warn("Incomplete Markdown preview response");
        } catch (SWTException | JsonParseException e) {
            Log.getLog(MarkdownPreview.class).warn("Cannot parse Markdown", e);
        }
        return plainText(sources);
    }

    @NotNull
    private static List<MarkdownPreview> plainText(@NotNull List<String> sources) {
        return sources.stream().map(source -> new MarkdownPreview(source, List.of(), List.of(), List.of())).toList();
    }

    @Nullable
    private static Browser lexer() {
        var display = Display.getCurrent();
        Object cached = display.getData(KEY);
        if (cached instanceof Browser existing && !existing.isDisposed()) {
            return existing;
        }
        if (Boolean.FALSE.equals(cached)) {
            return null;
        }
        var owner = new Shell(display, SWT.NO_TRIM);
        try {
            String scripts = webResource("marked.umd.js") + "\n" + webResource("preview.js");
            var browser = new Browser(owner, SWT.NONE);
            if (!browser.execute(scripts)) {
                SWT.error(SWT.ERROR_FAILED_EXEC);
            }
            display.setData(KEY, browser);
            display.disposeExec(owner::dispose);
            return browser;
        } catch (SWTError | SWTException | UnsatisfiedLinkError | UncheckedIOException e) {
            owner.dispose();
            // Avoid retrying a missing browser backend on every edit.
            display.setData(KEY, Boolean.FALSE);
            Log.getLog(MarkdownPreview.class).warn("Markdown preview unavailable", e);
            return null;
        }
    }

    @NotNull
    private static String webResource(@NotNull String name) {
        try (var input = MarkdownPreview.class.getResourceAsStream("/web/" + name)) {
            if (input == null) {
                throw new IOException("Missing notebook resource: " + name);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
