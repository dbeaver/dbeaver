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

/** A Jupyter v4 document. Keep the original JSON for lossless round trips of output and metadata fields. */
final class JupyterNotebookDocument {
    private static final Gson GSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private final JsonObject json;
    private final String defaultLanguage;
    private final int minorVersion;
    private List<NotebookCell> savedCells;
    private int nextCellId;
    private final List<NotebookCell> cells = new ArrayList<>();

    JupyterNotebookDocument(@NotNull String text) {
        json = JsonParser.parseString(text).getAsJsonObject();
        if (version("nbformat") != 4 || !json.has("cells") || !json.get("cells").isJsonArray()) {
            throw new JsonSyntaxException("Expected a Jupyter v4 notebook");
        }
        minorVersion = json.has("nbformat_minor") ? version("nbformat_minor") : 0;
        String language = metadataString(json, "language_info", "name");
        defaultLanguage = language != null ? language : metadataString(json, "kernelspec", "language");
        for (JsonElement entry : json.getAsJsonArray("cells")) {
            cells.add(readCell(entry.getAsJsonObject()));
        }
        markSaved();
    }

    private int version(@NotNull String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            throw new JsonSyntaxException("Invalid " + key);
        }
        try {
            int version = Integer.parseInt(value.getAsString());
            if (version < 0) {
                throw new JsonSyntaxException("Invalid " + key);
            }
            return version;
        } catch (NumberFormatException e) {
            throw new JsonSyntaxException("Invalid " + key, e);
        }
    }

    void markSaved() {
        savedCells = List.copyOf(cells);
        cells.forEach(NotebookCell::markSaved);
    }

    boolean isModified() {
        return !cells.equals(savedCells) || cells.stream().anyMatch(NotebookCell::isModified);
    }

    @NotNull
    private NotebookCell readCell(@NotNull JsonObject cell) {
        if (!cell.has("cell_type") || !cell.has("source")) {
            throw new JsonSyntaxException("Missing cell type or source");
        }
        // Use unique editor input names even when the file contains duplicate cell IDs.
        return new NotebookCell(
            "cell-" + nextCellId++, cell.get("cell_type").getAsString(), metadataString(cell, "language"), defaultLanguage,
            source(cell), NotebookOutput.read(cell)
        );
    }

    @Nullable
    private static String metadataString(@NotNull JsonObject object, @NotNull String... path) {
        JsonElement value = object.get("metadata");
        for (String key : path) {
            if (value == null || !value.isJsonObject()) {
                return null;
            }
            value = value.getAsJsonObject().get(key);
        }
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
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
        return NotebookCell.Kind.SQL.language.equalsIgnoreCase(defaultLanguage);
    }

    @NotNull
    NotebookCell insert(@Nullable NotebookCell before, @NotNull NotebookCell.Kind kind) {
        int index = before == null ? cells.size() : cells.indexOf(before);
        if (index < 0 || (kind == NotebookCell.Kind.CODE && isSqlNotebook())) {
            throw new IllegalArgumentException("Invalid notebook insertion");
        }
        var entry = new JsonObject();
        if (minorVersion >= 5) {
            entry.addProperty("id", UUID.randomUUID().toString());
        }
        var metadata = new JsonObject();
        entry.addProperty("cell_type", kind.type);
        entry.add("metadata", metadata);
        entry.addProperty("source", "");
        if (kind != NotebookCell.Kind.MARKDOWN) {
            entry.add("outputs", new JsonArray());
            entry.add("execution_count", JsonNull.INSTANCE);
            if (kind.language != null && !kind.language.equalsIgnoreCase(defaultLanguage)) {
                metadata.addProperty("language", kind.language);
            }
        }
        var cell = readCell(entry);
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
