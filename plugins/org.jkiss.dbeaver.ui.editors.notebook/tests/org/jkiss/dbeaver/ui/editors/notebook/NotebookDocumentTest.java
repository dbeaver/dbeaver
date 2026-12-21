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

import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.jkiss.code.NotNull;

/** Standalone document checks. Run with assertions enabled. */
public final class NotebookDocumentTest {
    static final String SQL_NOTEBOOK = """
        {"nbformat":4,"metadata":{"language_info":{"name":"sql"}},"cells":[
          {"cell_type":"markdown","source":"# Tracks"},
          {"cell_type":"code","source":"SELECT TrackId, Name FROM Track ORDER BY TrackId"},
          {"cell_type":"markdown","source":"## Sales"},
          {"cell_type":"code","source":"SELECT BillingCountry, COUNT(*) AS Invoices FROM Invoice GROUP BY BillingCountry"},
          {"cell_type":"markdown","source":"### Notes"}
        ]}
        """;

    public static void main(@NotNull String[] args) {
        var sql = new NotebookDocument(SQL_NOTEBOOK);
        assert sql.cells().getFirst().isMarkdown();
        assert sql.cells().stream().filter(NotebookCell::isSql).count() == 2;
        assert JsonParser.parseString(sql.serialize()).equals(JsonParser.parseString(SQL_NOTEBOOK));

        String extensions = """
            {"nbformat":4,"metadata":{"language_info":{"name":"sql"}},"cells":[
              {"cell_type":"markdown","source":"# Intro","metadata":{"language":null}},
              {"cell_type":"markdown","source":"Notes","metadata":{"language":{"name":"python"}}},
              {"cell_type":"code","source":"SELECT 1","metadata":{"language":null}},
              {"cell_type":"code","source":"SELECT 2","metadata":{"language":{"name":"custom"}}},
              {"cell_type":"code","source":"print(1)","metadata":{"language":"python"}}
            ]}
            """;
        var extended = new NotebookDocument(extensions);
        assert extended.cells().get(0).isMarkdown() && extended.cells().get(1).isMarkdown();
        assert extended.cells().get(2).isSql() && extended.cells().get(3).isSql();
        assert !extended.cells().get(4).isSql();
        assert JsonParser.parseString(extended.serialize()).equals(JsonParser.parseString(extensions));

        String python = """
            {"nbformat":4,"metadata":{"kernelspec":{"language":"python"}},"cells":[
              {"cell_type":"markdown","source":"# Python"},
              {"cell_type":"code","source":["print(1)","\\n"]}
            ]}
            """;
        var script = new NotebookDocument(python);
        assert script.cells().stream().noneMatch(NotebookCell::isSql);
        assert JsonParser.parseString(script.serialize()).equals(JsonParser.parseString(python));

        String mixed = """
            {"nbformat":4,"metadata":{"language_info":{"name":"python"}},"cells":[
              {"id":"a","cell_type":"markdown","source":["# Hi","\\n","there"]},
              {"id":"b","cell_type":"code","source":"print(1)","outputs":[{"text":"1"}],"execution_count":null},
              {"id":"c","cell_type":"code","source":"SELECT 1","metadata":{"language":"SQL"}}
            ]}
            """;
        checkInsertion(mixed);
        checkReorder(mixed);
        var document = new NotebookDocument(mixed);
        assert document.cells().getFirst().source().equals("# Hi\nthere");
        assert !document.cells().get(1).isSql();
        assert document.cells().getLast().isSql();
        assert JsonParser.parseString(document.serialize()).equals(JsonParser.parseString(mixed));
        document.cells().getFirst().setSource("**Привет**");
        var reopened = new NotebookDocument(document.serialize());
        assert reopened.cells().getFirst().source().equals("**Привет**");
        assert JsonParser.parseString(reopened.serialize()).getAsJsonObject().getAsJsonArray("cells").get(1)
            .equals(JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells").get(1));
        try {
            new NotebookDocument("{\"nbformat\":3,\"cells\":[]}");
            throw new AssertionError("Unexpected v3 support");
        } catch (JsonSyntaxException expected) {
            assert expected.getMessage().contains("v4");
        }
    }

    private static void checkInsertion(@NotNull String mixed) {
        var document = new NotebookDocument(mixed);
        var original = document.cells().get(1);
        var sql = document.insert(original, NotebookCell.Kind.SQL);
        sql.setSource("SELECT 'Привет'");
        var heading = document.insert(sql, NotebookCell.Kind.MARKDOWN);
        heading.setSource("# Results");
        document.insert(null, NotebookCell.Kind.CODE).setSource("print(2)");
        var saved = document.serialize();
        var entries = JsonParser.parseString(saved).getAsJsonObject().getAsJsonArray("cells");
        var old = JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells");
        assert entries.size() == 6 && entries.get(3).equals(old.get(1)) && entries.get(4).equals(old.get(2));
        assert !entries.get(1).getAsJsonObject().has("outputs");
        var added = entries.get(2).getAsJsonObject();
        assert added.getAsJsonArray("outputs").isEmpty() && added.get("execution_count").isJsonNull();
        assert added.getAsJsonObject("metadata").get("language").getAsString().equals("sql");
        assert !added.has("id");
        var reopened = new NotebookDocument(saved);
        assert reopened.cells().get(1).isMarkdown() && reopened.cells().get(1).source().equals("# Results");
        assert reopened.cells().get(2).isSql() && reopened.cells().get(2).source().equals(sql.source());
        assert !reopened.cells().getLast().isSql() && reopened.cells().getLast().source().equals("print(2)");

        var empty = new NotebookDocument("""
            {"nbformat":4,"nbformat_minor":5,"metadata":{"kernelspec":{"language":"sql"}},"cells":[]}
            """);
        assert empty.isSqlNotebook();
        var last = empty.insert(null, NotebookCell.Kind.SQL);
        empty.insert(last, NotebookCell.Kind.MARKDOWN);
        var cells = JsonParser.parseString(empty.serialize()).getAsJsonObject().getAsJsonArray("cells");
        var id = cells.get(0).getAsJsonObject().get("id").getAsString();
        assert id.matches("[a-zA-Z0-9_-]{1,64}") && !id.equals(cells.get(1).getAsJsonObject().get("id").getAsString());
        assert new NotebookDocument(empty.serialize()).cells().getLast().isSql();
    }

    private static void checkReorder(@NotNull String mixed) {
        var document = new NotebookDocument(mixed);
        var first = document.cells().getFirst();
        var code = document.cells().get(1);
        var sql = document.cells().getLast();
        assert !document.move(first, first) && !document.move(first, code) && !document.move(sql, null);
        assert document.move(first, null);
        assert document.move(sql, code);
        assert document.cells().equals(java.util.List.of(sql, code, first));
        assert document.move(code, null);
        var moved = JsonParser.parseString(document.serialize()).getAsJsonObject().getAsJsonArray("cells");
        assert moved.get(2).equals(JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells").get(1));
        sql.setSource("SELECT 77");
        assert document.delete(code) && !document.delete(code);
        assert !document.move(code, first) && !document.move(first, code);
        var added = document.insert(first, NotebookCell.Kind.CODE);
        assert !added.id().equals(sql.id()) && !added.id().equals(code.id());
        var saved = document.serialize();
        var entries = JsonParser.parseString(saved).getAsJsonObject().getAsJsonArray("cells");
        assert entries.size() == 3 && entries.get(0).getAsJsonObject().get("id").getAsString().equals("c");
        assert entries.get(2).equals(JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells").get(0));
        var reopened = new NotebookDocument(saved);
        assert reopened.cells().getFirst().isSql() && reopened.cells().getFirst().source().equals("SELECT 77");
        assert document.delete(sql) && document.delete(first) && document.delete(added);
        assert new NotebookDocument(document.serialize()).cells().isEmpty();
    }
}
