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
package org.jkiss.dbeaver.tools.transfer.stream.exporter;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mock;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.stream.IntStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.xml.sax.InputSource;

public class DataExporterDbUnitExpertRowTest extends DBeaverUnitTest {

    private String outputEncoding = "UTF-8";

    private String tableName = "test_table";

    private String columnName = "test_column";

    private DataExporterDbUnit exporter;

    private StringWriter stringWriter;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private DBCSession session;

    @Mock
    private DBCResultSet resultSet;

    @Test
    public void simpleTextRowNoSubstitutions() throws DBException, IOException {
        // given
        String simpleTextRow = "simple text row";
        // when
        writeRow(simpleTextRow);
        // then
        assertOutputMatches(simpleTextRow);
    }

    @Test
    public void textRowWithSingleQuoteShouldBeEscaped() throws DBException, IOException {
        // given
        String textRowWithSingleQuote = "'";
        String expectedRow = "&#39;";

        // when
        writeRow(textRowWithSingleQuote);

        // then
        assertOutputMatches(expectedRow);
    }

    @Test
    public void textRowWithAllSpecialSymbolsShouldBeReplaced() throws DBException, IOException {
        // given
        String textRowWithSpecialXmlChars = """
            <>&"'abc'""";
        String expectedRow = "&lt;&gt;&amp;&quot;&#39;abc&#39;";

        // when
        writeRow(textRowWithSpecialXmlChars);

        // then
        assertOutputMatches(expectedRow);
    }

    @Test
    public void textRowWithQuotesShouldBeReplaced() throws DBException, IOException {
        // given
        String textRowWithSpecialXmlChars = """
            {"delivery":"express","type":"'vip'"}""";

        String expectedRow =
            "{&quot;delivery&quot;:&quot;express&quot;,&quot;type&quot;:&quot;&#39;vip&#39;&quot;}";

        // when
        writeRow(textRowWithSpecialXmlChars);

        // then
        assertOutputMatches(expectedRow);
    }

    @Test
    public void attributeNamesKeepLettersOfOtherScripts() throws DBException, IOException {
        Assertions.assertEquals("    <注文 数量=\"value\"/>", exportWithNames("注文", "数量").get(2));
    }

    @Test
    public void attributeNamesStartingWithDigitGetUnderscorePrefix() throws DBException, IOException {
        Assertions.assertEquals("    <T _1ST=\"value\"/>", exportWithNames("t", "1st").get(2));
    }

    @Test
    public void tableNamesNotEncodableInOutputEncodingAreEscaped() throws DBException, IOException {
        Assertions.assertEquals("    <_ ID=\"value\"/>", exportWithNames("商品", "id", "US-ASCII").get(2));
    }

    @Test
    public void upperCaseTableNamesAreCheckedAgainstTheOutputEncoding() throws DBException, IOException {
        Assertions.assertEquals("    <_ ID=\"value\"/>", exportWithNames("ÿ", "id", "ISO-8859-1").get(2));
    }

    @Test
    public void tableNamesStartingWithDigitGetUnderscorePrefix() throws DBException, IOException {
        Assertions.assertEquals("    <_1ST ID=\"value\"/>", exportWithNames("1st", "id").get(2));
    }

    @BeforeEach
    public void setUp() throws DBException {
        stringWriter = new StringWriter();
        IStreamDataExporterSite mockSite = ExporterTestsUtils.getIStreamDataExporterSiteMock(
            tableName,
            columnName,
            stringWriter,
            outputEncoding
        );

        exporter = new DataExporterDbUnit();
        exporter.init(mockSite);
    }

    private void writeRow(@NotNull String row) throws DBException, IOException {
        exporter.exportHeader(session);
        exporter.exportRow(session, resultSet, new Object[]{row});
        exporter.exportFooter(null);
    }

    @Test
    public void emptyAttributeNameBecomesUnderscore() throws DBException, IOException {
        Assertions.assertEquals("    <T _=\"value\"/>", exportWithNames("t", "").get(2));
    }

    @Test
    public void upperCaseAttributeNamesAreCheckedAgainstTheOutputEncoding() throws DBException, IOException {
        // ISO-8859-1 has ÿ but not its upper case Ÿ
        Assertions.assertEquals("    <T _=\"value\"/>", exportWithNames("t", "ÿ", "ISO-8859-1").get(2));
    }

    @Test
    public void collidingAttributeNamesRemainUniqueAndKeepTheirValues() throws Exception {
        String[] columnNames = {"Gr\u00f6\u00dfe", "ID", "Gr\u00fc\u00dfe", "Gr\u00e5\u00dfe", "Gr_e_2"};
        String[] values = {"first", "ascii", "second", "third", "natural suffix"};

        String output = exportWithNames(columnNames, values, "US-ASCII", false);
        var row = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(new InputSource(new StringReader(output)))
            .getDocumentElement()
            .getElementsByTagName("TEST_TABLE")
            .item(0);
        var attributes = row.getAttributes();

        Assertions.assertEquals(5, attributes.getLength());
        Assertions.assertEquals("first", attributes.getNamedItem("Gr_e").getNodeValue());
        Assertions.assertEquals("ascii", attributes.getNamedItem("ID").getNodeValue());
        Assertions.assertEquals("natural suffix", attributes.getNamedItem("Gr_e_2").getNodeValue());
        Assertions.assertEquals("second", attributes.getNamedItem("Gr_e_3").getNodeValue());
        Assertions.assertEquals("third", attributes.getNamedItem("Gr_e_4").getNodeValue());
        Assertions.assertEquals(output, exportWithNames(columnNames, values, "US-ASCII", false));
    }

    @Test
    public void columnNamesRemainUnchangedWithUtf8() throws Exception {
        String output = exportWithNames(
            new String[]{"ID", "NAME", "\u540d\u524d"},
            new String[]{"1", "Ada", "name"},
            "UTF-8"
        );

        var row = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(new InputSource(new StringReader(output)))
            .getDocumentElement()
            .getElementsByTagName("TEST_TABLE")
            .item(0);
        Assertions.assertEquals("1", row.getAttributes().getNamedItem("ID").getNodeValue());
        Assertions.assertEquals("Ada", row.getAttributes().getNamedItem("NAME").getNodeValue());
        Assertions.assertEquals("name", row.getAttributes().getNamedItem("\u540d\u524d").getNodeValue());
    }

    @NotNull
    private List<String> exportWithNames(@NotNull String table, @NotNull String column) throws DBException, IOException {
        return exportWithNames(table, column, outputEncoding);
    }

    @NotNull
    private List<String> exportWithNames(
        @NotNull String table,
        @NotNull String column,
        @NotNull String encoding
    ) throws DBException, IOException {
        return exportWithNames(new String[]{column}, new String[]{"value"}, table, encoding, true).lines().toList();
    }

    @NotNull
    private String exportWithNames(
        @NotNull String[] columns,
        @NotNull String[] values,
        @NotNull String encoding
    ) throws DBException, IOException {
        return exportWithNames(columns, values, tableName, encoding, true);
    }

    @NotNull
    private String exportWithNames(
        @NotNull String[] columns,
        @NotNull String[] values,
        @NotNull String encoding,
        boolean upperCaseColumnNames
    ) throws DBException, IOException {
        return exportWithNames(columns, values, tableName, encoding, upperCaseColumnNames);
    }

    @NotNull
    private String exportWithNames(
        @NotNull String[] columns,
        @NotNull String[] values,
        @NotNull String table,
        @NotNull String encoding,
        boolean upperCaseColumnNames
    ) throws DBException, IOException {
        StringWriter writer = new StringWriter();
        DataExporterDbUnit dbUnitExporter = new DataExporterDbUnit();
        dbUnitExporter.init(ExporterTestsUtils.getIStreamDataExporterSiteMockForColumns(
            table, columns, writer, encoding, upperCaseColumnNames
        ));
        dbUnitExporter.exportHeader(session);
        dbUnitExporter.exportRow(session, resultSet, values);
        dbUnitExporter.exportFooter(null);
        return writer.toString();
    }

    private void assertOutputMatches(@NotNull String expectedRow) {
        //EOT independent comparison
        var actualOutput = stringWriter.toString().lines().toList();
        var expectedOutput = constructExpectedOutput(expectedRow).lines().toList();
        IntStream.range(0, actualOutput.size())
            .forEach(i -> Assertions.assertEquals(expectedOutput.get(i), actualOutput.get(i)));
    }

    private String constructExpectedOutput(@NotNull String row) {
        return """
            <?xml version="1.0" encoding="%s"?>
            <dataset>
                <%s %s="%s"/>
            </dataset>
            """.formatted(outputEncoding, tableName.toUpperCase(), columnName.toUpperCase(), row);
    }
}
