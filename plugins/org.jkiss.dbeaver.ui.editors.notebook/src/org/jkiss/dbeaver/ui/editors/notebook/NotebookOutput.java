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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/** Passive representations only. A rich display can have both an image and a plain text fallback. */
public record NotebookOutput(@NotNull String text, @Nullable String image, boolean error) {
    private static final Pattern ANSI_STYLE = Pattern.compile("\u001b\\[[0-9;]*m");

    @NotNull
    static List<NotebookOutput> read(@NotNull JsonObject cell) {
        var outputs = cell.get("outputs");
        if (outputs == null || !outputs.isJsonArray()) {
            return List.of();
        }
        var result = new ArrayList<NotebookOutput>();
        for (var element : outputs.getAsJsonArray()) {
            if (element.isJsonObject()) {
                var output = parse(element.getAsJsonObject());
                if (output != null) {
                    result.add(output);
                }
            }
        }
        return List.copyOf(result);
    }

    @Nullable
    private static NotebookOutput parse(@NotNull JsonObject output) {
        return switch (text(output.get("output_type"))) {
            case "stream" -> {
                String value = text(output.get("text"));
                yield value.isEmpty() ? null : new NotebookOutput(value, null, "stderr".equals(text(output.get("name"))));
            }
            case "error" -> {
                var lines = new StringJoiner("\n");
                var trace = output.get("traceback");
                if (trace != null && trace.isJsonArray()) {
                    trace.getAsJsonArray().forEach(line -> lines.add(text(line)));
                }
                if (lines.length() == 0) {
                    lines.add(text(output.get("ename")) + ": " + text(output.get("evalue")));
                }
                yield new NotebookOutput(ANSI_STYLE.matcher(lines.toString()).replaceAll(""), null, true);
            }
            case "display_data", "execute_result" -> {
                if (!output.has("data") || !output.get("data").isJsonObject()) {
                    yield null;
                }
                var data = output.getAsJsonObject("data");
                String image = text(data.get("image/png"));
                if (image.isEmpty()) {
                    image = text(data.get("image/jpeg"));
                }
                yield new NotebookOutput(text(data.get("text/plain")), image.isEmpty() ? null : image, false);
            }
            default -> null;
        };
    }

    @NotNull
    private static String text(@Nullable JsonElement value) {
        if (value != null && value.isJsonArray()) {
            var result = new StringBuilder();
            for (var line : value.getAsJsonArray()) {
                result.append(string(line));
            }
            return result.toString();
        }
        return string(value);
    }

    @NotNull
    private static String string(@Nullable JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }
}
