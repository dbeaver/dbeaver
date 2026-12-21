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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** A Jupyter v4 document. Keep metadata, outputs and unknown fields outside the rendering model. */
final class NotebookDocument {
    private static final Gson GSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private final JsonObject json;
    private final boolean sql;
    private int nextCellId;
    private final List<NotebookCell> cells = new ArrayList<>();

    NotebookDocument(@NotNull String text) {
        json = JsonParser.parseString(text).getAsJsonObject();
        if (!json.has("nbformat") || json.get("nbformat").getAsInt() != 4 || !json.has("cells")) {
            throw new JsonSyntaxException("Expected a Jupyter v4 notebook");
        }
        JsonObject metadata = metadata(json);
        sql = isSql(metadata, "language_info", "name") || isSql(metadata, "kernelspec", "language");
        for (JsonElement entry : json.getAsJsonArray("cells")) {
            JsonObject cell = entry.getAsJsonObject();
            if (!cell.has("cell_type") || !cell.has("source")) {
                throw new JsonSyntaxException("Missing cell type or source");
            }
            String type = cell.get("cell_type").getAsString();
            NotebookCell.Kind kind = switch (type) {
                case "markdown" -> NotebookCell.Kind.MARKDOWN;
                case "code" -> isSqlCell(cell) ? NotebookCell.Kind.SQL : NotebookCell.Kind.CODE;
                default -> NotebookCell.Kind.CODE;
            };
            // Use unique editor input names even when the file contains duplicate cell IDs.
            cells.add(new NotebookCell("cell-" + nextCellId++, kind, source(cell)));
        }
    }

    private boolean isSqlCell(@NotNull JsonObject cell) {
        JsonElement language = metadata(cell).get("language");
        return language != null && language.isJsonPrimitive() && language.getAsJsonPrimitive().isString()
            ? "sql".equalsIgnoreCase(language.getAsString())
            : sql;
    }

    @NotNull
    private static JsonObject metadata(@NotNull JsonObject object) {
        return object.has("metadata") ? object.getAsJsonObject("metadata") : new JsonObject();
    }

    private static boolean isSql(@NotNull JsonObject metadata, @NotNull String key, @NotNull String field) {
        return metadata.has(key) && metadata.getAsJsonObject(key).has(field)
            && "sql".equalsIgnoreCase(metadata.getAsJsonObject(key).get(field).getAsString());
    }

    @NotNull
    private static String source(@NotNull JsonObject object) {
        JsonElement value = object.get("source");
        if (!value.isJsonArray()) {
            return value.getAsString();
        }
        StringBuilder result = new StringBuilder();
        for (JsonElement line : value.getAsJsonArray()) {
            result.append(line.getAsString());
        }
        return result.toString();
    }

    @NotNull
    List<NotebookCell> cells() {
        return Collections.unmodifiableList(cells);
    }

    boolean isSqlNotebook() {
        return sql;
    }

    @NotNull
    NotebookCell insert(@Nullable NotebookCell before, @NotNull NotebookCell.Kind kind) {
        int index = before == null ? cells.size() : cells.indexOf(before);
        if (index < 0 || (kind == NotebookCell.Kind.CODE && sql)) {
            throw new IllegalArgumentException("Invalid notebook insertion");
        }
        var cell = new NotebookCell("cell-" + nextCellId++, kind, "");
        var entry = new JsonObject();
        if (json.has("nbformat_minor") && json.get("nbformat_minor").getAsInt() >= 5) {
            entry.addProperty("id", UUID.randomUUID().toString());
        }
        var metadata = new JsonObject();
        entry.addProperty("cell_type", cell.isMarkdown() ? "markdown" : "code");
        entry.add("metadata", metadata);
        entry.addProperty("source", "");
        if (!cell.isMarkdown()) {
            entry.add("outputs", new JsonArray());
            entry.add("execution_count", JsonNull.INSTANCE);
            if (cell.isSql() && !sql) {
                metadata.addProperty("language", "sql");
            }
        }
        // Keep the original JSON for every existing cell, including outputs and extension fields.
        json.getAsJsonArray("cells").asList().add(index, entry);
        cells.add(index, cell);
        return cell;
    }

    boolean move(@NotNull NotebookCell cell, @Nullable NotebookCell before) {
        int from = cells.indexOf(cell);
        int to = before == null ? cells.size() : cells.indexOf(before);
        if (from < 0 || to < 0 || from == to || from + 1 == to) {
            return false;
        }
        if (from < to) {
            to--;
        }
        var entries = json.getAsJsonArray("cells").asList();
        entries.add(to, entries.remove(from));
        cells.add(to, cells.remove(from));
        return true;
    }

    boolean delete(@NotNull NotebookCell cell) {
        int index = cells.indexOf(cell);
        if (index < 0) {
            return false;
        }
        json.getAsJsonArray("cells").remove(index);
        cells.remove(index);
        return true;
    }

    @NotNull
    String serialize() {
        JsonObject copy = json.deepCopy();
        for (int i = 0; i < cells.size(); i++) {
            JsonObject entry = copy.getAsJsonArray("cells").get(i).getAsJsonObject();
            String text = cells.get(i).source();
            if (!text.equals(source(entry))) {
                entry.addProperty("source", text);
            }
        }
        return GSON.toJson(copy);
    }
}
