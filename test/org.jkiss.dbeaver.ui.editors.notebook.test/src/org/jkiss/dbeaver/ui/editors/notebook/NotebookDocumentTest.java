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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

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

    @Test
    void roundTripSqlNotebook() {
        var sql = new NotebookDocument(SQL_NOTEBOOK);
        Assertions.assertTrue(sql.cells().getFirst().isMarkdown());
        Assertions.assertTrue(sql.cells().stream().filter(NotebookCell::isSql).count() == 2);
        Assertions.assertEquals(JsonParser.parseString(SQL_NOTEBOOK), JsonParser.parseString(sql.serialize()));
    }

    @Test
    void preserveNonStringLanguageMetadata() {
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
        Assertions.assertTrue(extended.cells().get(0).isMarkdown() && extended.cells().get(1).isMarkdown());
        Assertions.assertTrue(extended.cells().get(2).isSql() && extended.cells().get(3).isSql());
        Assertions.assertFalse(extended.cells().get(4).isSql());
        Assertions.assertEquals(JsonParser.parseString(extensions), JsonParser.parseString(extended.serialize()));
    }

    @Test
    void roundTripPythonNotebook() {
        String python = """
            {"nbformat":4,"metadata":{"kernelspec":{"language":"python"}},"cells":[
              {"cell_type":"markdown","source":"# Python"},
              {"cell_type":"code","source":["print(1)","\\n"]}
            ]}
            """;
        var script = new NotebookDocument(python);
        Assertions.assertTrue(script.cells().stream().noneMatch(NotebookCell::isSql));
        Assertions.assertEquals(JsonParser.parseString(python), JsonParser.parseString(script.serialize()));
    }

    @Test
    void editMixedNotebook() {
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
        Assertions.assertTrue(document.cells().getFirst().source().equals("# Hi\nthere"));
        Assertions.assertFalse(document.cells().get(1).isSql());
        Assertions.assertTrue(document.cells().getLast().isSql());
        Assertions.assertEquals(JsonParser.parseString(mixed), JsonParser.parseString(document.serialize()));
        document.cells().getFirst().setSource("**Привет**");
        var reopened = new NotebookDocument(document.serialize());
        Assertions.assertTrue(reopened.cells().getFirst().source().equals("**Привет**"));
        Assertions.assertTrue(JsonParser.parseString(reopened.serialize()).getAsJsonObject().getAsJsonArray("cells").get(1)
            .equals(JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells").get(1)));
    }

    @Test
    void rejectUnsupportedVersion() {
        var error = Assertions.assertThrows(JsonSyntaxException.class, () -> new NotebookDocument("{\"nbformat\":3,\"cells\":[]}"));
        Assertions.assertTrue(error.getMessage().contains("v4"));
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
        Assertions.assertTrue(entries.size() == 6 && entries.get(3).equals(old.get(1)) && entries.get(4).equals(old.get(2)));
        Assertions.assertFalse(entries.get(1).getAsJsonObject().has("outputs"));
        var added = entries.get(2).getAsJsonObject();
        Assertions.assertTrue(added.getAsJsonArray("outputs").isEmpty() && added.get("execution_count").isJsonNull());
        Assertions.assertTrue(added.getAsJsonObject("metadata").get("language").getAsString().equals("sql"));
        Assertions.assertFalse(added.has("id"));
        var reopened = new NotebookDocument(saved);
        Assertions.assertTrue(reopened.cells().get(1).isMarkdown() && reopened.cells().get(1).source().equals("# Results"));
        Assertions.assertTrue(reopened.cells().get(2).isSql() && reopened.cells().get(2).source().equals(sql.source()));
        Assertions.assertTrue(!reopened.cells().getLast().isSql() && reopened.cells().getLast().source().equals("print(2)"));

        var empty = new NotebookDocument("""
            {"nbformat":4,"nbformat_minor":5,"metadata":{"kernelspec":{"language":"sql"}},"cells":[]}
            """);
        Assertions.assertTrue(empty.isSqlNotebook());
        var last = empty.insert(null, NotebookCell.Kind.SQL);
        empty.insert(last, NotebookCell.Kind.MARKDOWN);
        var cells = JsonParser.parseString(empty.serialize()).getAsJsonObject().getAsJsonArray("cells");
        var id = cells.get(0).getAsJsonObject().get("id").getAsString();
        Assertions.assertTrue(id.matches("[a-zA-Z0-9_-]{1,64}") && !id.equals(cells.get(1).getAsJsonObject().get("id").getAsString()));
        Assertions.assertTrue(new NotebookDocument(empty.serialize()).cells().getLast().isSql());
    }

    private static void checkReorder(@NotNull String mixed) {
        var document = new NotebookDocument(mixed);
        var first = document.cells().getFirst();
        var code = document.cells().get(1);
        var sql = document.cells().getLast();
        Assertions.assertTrue(!document.move(first, first) && !document.move(first, code) && !document.move(sql, null));
        Assertions.assertTrue(document.move(first, null));
        Assertions.assertTrue(document.move(sql, code));
        Assertions.assertTrue(document.cells().equals(java.util.List.of(sql, code, first)));
        Assertions.assertTrue(document.move(code, null));
        var moved = JsonParser.parseString(document.serialize()).getAsJsonObject().getAsJsonArray("cells");
        Assertions.assertTrue(moved.get(2).equals(JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells").get(1)));
        sql.setSource("SELECT 77");
        Assertions.assertTrue(document.delete(code) && !document.delete(code));
        Assertions.assertTrue(!document.move(code, first) && !document.move(first, code));
        var added = document.insert(first, NotebookCell.Kind.CODE);
        Assertions.assertTrue(!added.id().equals(sql.id()) && !added.id().equals(code.id()));
        var saved = document.serialize();
        var entries = JsonParser.parseString(saved).getAsJsonObject().getAsJsonArray("cells");
        Assertions.assertTrue(entries.size() == 3 && entries.get(0).getAsJsonObject().get("id").getAsString().equals("c"));
        Assertions.assertTrue(entries.get(2).equals(JsonParser.parseString(mixed).getAsJsonObject().getAsJsonArray("cells").get(0)));
        var reopened = new NotebookDocument(saved);
        Assertions.assertTrue(reopened.cells().getFirst().isSql() && reopened.cells().getFirst().source().equals("SELECT 77"));
        Assertions.assertTrue(document.delete(sql) && document.delete(first) && document.delete(added));
        Assertions.assertTrue(new NotebookDocument(document.serialize()).cells().isEmpty());
    }
}
