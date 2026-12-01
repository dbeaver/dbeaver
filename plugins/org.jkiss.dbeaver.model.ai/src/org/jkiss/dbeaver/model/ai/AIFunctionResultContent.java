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
package org.jkiss.dbeaver.model.ai;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import com.google.gson.Strictness;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.data.json.JSONUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Structured tool output with a text representation for chat and completion engines.
 */
public record AIFunctionResultContent(
    @NotNull List<JsonObject> content,
    @Nullable JsonElement structuredContent,
    boolean isError
) {
    private static final Gson STRICT_GSON = JSONUtils.GSON.newBuilder().setStrictness(Strictness.STRICT).create();

    public AIFunctionResultContent {
        content = List.copyOf(content);
    }

    @NotNull
    @Override
    public String toString() {
        List<String> parts = new ArrayList<>();
        boolean structuredContentIncluded = false;
        for (JsonObject block : content) {
            if (block.has("text") && "text".equals(block.get("type").getAsString())) {
                String text = block.get("text").getAsString();
                JsonElement json = parseJson(text);
                structuredContentIncluded |= structuredContent != null && structuredContent.equals(json);
                parts.add(json != null && (json.isJsonObject() || json.isJsonArray())
                    ? JSONUtils.PRETTY_GSON.toJson(json) : text);
            } else if ("resource_link".equals(block.get("type").getAsString())) {
                parts.add(block.get("name").getAsString() + " (" + block.get("uri").getAsString() + ")");
            } else if ("resource".equals(block.get("type").getAsString())) {
                JsonObject resource = block.getAsJsonObject("resource");
                parts.add(resource.has("text") ? resource.get("text").getAsString() : resource.get("uri").getAsString());
            } else {
                // Keep non-text blocks in the result without sending binary data to text-only consumers.
                parts.add("[" + block.get("type").getAsString() + "]");
            }
        }
        if (structuredContent != null && !structuredContentIncluded) {
            parts.add(JSONUtils.PRETTY_GSON.toJson(structuredContent));
        }
        return String.join("\n", parts);
    }

    @Nullable
    private static JsonElement parseJson(@NotNull String text) {
        try {
            return STRICT_GSON.fromJson(text, JsonElement.class);
        } catch (JsonSyntaxException e) {
            return null;
        }
    }
}
