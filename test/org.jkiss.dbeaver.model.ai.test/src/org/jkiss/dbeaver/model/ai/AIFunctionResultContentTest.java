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

import com.google.gson.JsonParser;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class AIFunctionResultContentTest {
    @Test
    public void formatsTextBlocksInOrder() {
        Assertions.assertEquals("First\nline\nSecond", read("""
            {"content":[{"type":"text","text":"First\\nline"},{"type":"text","text":"Second"}]}
            """).toString());
    }

    @Test
    public void formatsJsonTextWithoutChangingPlainText() {
        Assertions.assertEquals("{\n  \"count\": 2\n}", read("""
            {"content":[{"type":"text","text":"{\\\"count\\\":2}"}]}
            """).toString());
        Assertions.assertEquals("001", read("{\"content\":[{\"type\":\"text\",\"text\":\"001\"}]}").toString());
        Assertions.assertEquals("{count:2}", read("{\"content\":[{\"type\":\"text\",\"text\":\"{count:2}\"}]}").toString());
    }

    @Test
    public void includesTextAndStructuredContent() {
        AIFunctionResultContent content = read("""
            {"content":[{"type":"text","text":"Found rows"}],"structuredContent":{"rows":[1,2]}}
            """);
        Assertions.assertEquals("Found rows\n{\n  \"rows\": [\n    1,\n    2\n  ]\n}", content.toString());
    }

    @Test
    public void doesNotDuplicateStructuredJsonInTextBlock() {
        AIFunctionResultContent content = new AIFunctionResultContent(
            List.of(JsonParser.parseString("{\"type\":\"text\",\"text\":\"{\\\"count\\\":2}\"}").getAsJsonObject()),
            JsonParser.parseString("{\"count\":2}"), false);
        Assertions.assertEquals("{\n  \"count\": 2\n}", content.toString());
    }

    @Test
    public void formatsStructuredOnlyAndEmptyResults() {
        Assertions.assertEquals("[\n  true,\n  null\n]", read("{\"content\":[],\"structuredContent\":[true,null]}").toString());
        Assertions.assertEquals("", read("{\"content\":[]}").toString());
    }

    @Test
    public void retainsResourceTextAndLinksWithoutPrintingBinaryData() {
        AIFunctionResultContent content = read("""
            {"content":[
              {"type":"resource_link","name":"Report","uri":"file:///report.json"},
              {"type":"resource","resource":{"uri":"file:///report.txt","text":"Report text"}},
              {"type":"image","data":"secret-base64","mimeType":"image/png"}
            ]}
            """);
        Assertions.assertEquals("Report (file:///report.json)\nReport text\n[image]", content.toString());
        Assertions.assertFalse(content.toString().contains("secret-base64"));
    }

    @Test
    public void showsExceptionWhenErrorResultHasNoContent() {
        AIMessage message = new AIMessage(
            new AIFunctionCall("tool", Map.of()),
            new AIFunctionResult(AIFunctionType.INFORMATION, read("{\"content\":[],\"isError\":true}"),
                null, new DBException("Tool failed")),
            LocalDateTime.now(), null);
        Assertions.assertEquals("Tool failed", message.getContent());
        Assertions.assertEquals("Tool failed", message.getDisplayMessage());
    }

    @NotNull
    private static AIFunctionResultContent read(@NotNull String json) {
        return JSONUtils.GSON.fromJson(json, AIFunctionResultContent.class);
    }
}
