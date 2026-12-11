/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2026 DBeaver Corp and others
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
package org.jkiss.dbeaver.data.office.export;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPNamedObject;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDContent;
import org.jkiss.dbeaver.model.data.DBDContentStorage;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.data.storage.BytesContentStorage;
import org.jkiss.dbeaver.model.data.storage.StreamContentStorage;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.impl.data.formatters.BinaryFormatterHexString;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;
import org.jkiss.dbeaver.tools.transfer.stream.StreamConsumerSettings;
import org.jkiss.dbeaver.tools.transfer.stream.StreamConsumerSettings.LobEncoding;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

class XlsxWorksheetTest {
    @TempDir
    Path directory;

    @Test
    void writesInterleavedSheetsWithBoundedRowWindows() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XlsxWorksheet first = new XlsxWorksheet("First"); XlsxWorksheet second = new XlsxWorksheet("Second")) {
            for (int r = 0; r < 205; r++) {
                first.addRow(r, new Object[] {"a" + r}, null, null, false);
                second.addRow(r, new Object[] {"b" + r}, null, null, false);
            }
            try (Workbook workbook = new Workbook(output, "Test", null)) {
                first.write(workbook, "thin", "BOLD");
                second.write(workbook, "thin", "BOLD");
            }
        }
        Map<String, String> zip = entries(output.toByteArray());
        Assertions.assertEquals(205, zip.get("xl/worksheets/sheet1.xml").split("<row ", -1).length - 1);
        Assertions.assertEquals(205, zip.get("xl/worksheets/sheet2.xml").split("<row ", -1).length - 1);
        Assertions.assertTrue(zip.get("xl/worksheets/sheet1.xml").contains(">a204</t>"));
        Assertions.assertTrue(zip.get("xl/worksheets/sheet2.xml").contains(">b204</t>"));
        assertDimension(zip.get("xl/worksheets/sheet1.xml"), "A1:A205");
        assertDimension(zip.get("xl/worksheets/sheet2.xml"), "A1:A205");
    }

    @Test
    void writesFinalDimensionBeforeFlushingRows() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XlsxWorksheet sheet = new XlsxWorksheet("Dimension")) {
            sheet.addRow(0, new Object[] {"Header"}, null, null, true);
            for (int row = 1; row <= 205; row++) {
                sheet.addRow(row, new Object[] {row}, null, null, false);
            }
            // New columns, including an empty cell, appear only after two row windows have been flushed.
            sheet.addRow(206, new Object[] {206, null, ""}, null, null, false);
            try (Workbook workbook = new Workbook(output, "Test", null)) {
                sheet.write(workbook, "thin", "BOLD");
            }
        }
        String xml = entries(output.toByteArray()).get("xl/worksheets/sheet1.xml");
        assertDimension(xml, "A1:C207");
        Assertions.assertEquals(207, xml.split("<row ", -1).length - 1);
        Assertions.assertTrue(xml.contains("r=\"C207\""));
    }

    @Test
    void writesDimensionsForSparseRowsAndEmptySheets() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XlsxWorksheet sparse = new XlsxWorksheet("Sparse");
             XlsxWorksheet empty = new XlsxWorksheet("Empty");
             XlsxWorksheet emptyRows = new XlsxWorksheet("Empty rows")) {
            sparse.addRow(0, new Object[0], null, null, false);
            sparse.addRow(2, new Object[] {"Value"}, null, null, false);
            sparse.addRow(7, new Object[] {null, null}, null, null, false);
            sparse.addRow(9, new Object[0], null, null, false);
            emptyRows.addRow(7, new Object[0], null, null, false);
            try (Workbook workbook = new Workbook(output, "Test", null)) {
                sparse.write(workbook, "thin", "BOLD");
                empty.write(workbook, "thin", "BOLD");
                emptyRows.write(workbook, "thin", "BOLD");
            }
        }
        Map<String, String> zip = entries(output.toByteArray());
        assertDimension(zip.get("xl/worksheets/sheet1.xml"), "A3:B8");
        assertDimension(zip.get("xl/worksheets/sheet2.xml"), "A1");
        assertDimension(zip.get("xl/worksheets/sheet3.xml"), "A1");
    }

    @Test
    void preservesTypesUnicodeLongTextAndStyles() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        String text = "水".repeat(32_767);
        try (XlsxWorksheet sheet = new XlsxWorksheet("Types")) {
            sheet.addRow(0, new Object[] {"Header"}, null, null, true);
            sheet.addRow(1, new Object[] {text, true, 123.5, LocalDateTime.of(2026, 1, 2, 12, 0), "=1+1"},
                new String[] {null, null, null, "yyyy-MM-dd HH:mm:ss", null},
                new String[] {"FF8000", null, null, null, null}, false);
            try (Workbook workbook = new Workbook(output, "Test", null)) {
                sheet.write(workbook, "thick", "UNDERLINE");
            }
        }
        Map<String, String> zip = entries(output.toByteArray());
        String sheet = zip.get("xl/worksheets/sheet1.xml");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(sheet.getBytes(StandardCharsets.UTF_8)));
        Assertions.assertEquals(text, document.getElementsByTagName("t").item(1).getTextContent());
        Assertions.assertTrue(sheet.contains("t=\"b\""));
        Assertions.assertTrue(sheet.contains(">123.5</v>"));
        Assertions.assertTrue(sheet.contains(">=1+1</t>"));
        Assertions.assertFalse(sheet.contains("<f>"));
        String styles = zip.get("xl/styles.xml");
        Assertions.assertTrue(styles.contains("FF8000"));
        Assertions.assertTrue(styles.contains("yyyy-MM-dd HH:mm:ss"));
        Assertions.assertTrue(styles.contains("<u/>"));
        Assertions.assertTrue(styles.contains("thick"));
    }

    @Test
    void writesNonFiniteNumbersAsTextAndRejectsOutOfRangeRows() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XlsxWorksheet sheet = new XlsxWorksheet("Numbers")) {
            sheet.addRow(0, new Object[] {Double.NaN, Double.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY},
                null, null, false);
            Assertions.assertThrows(java.io.IOException.class,
                () -> sheet.addRow(Worksheet.MAX_ROWS, new Object[0], null, null, false));
            try (Workbook workbook = new Workbook(output, "Test", null)) {
                sheet.write(workbook, "none", "BOLD");
            }
        }
        String xml = entries(output.toByteArray()).get("xl/worksheets/sheet1.xml");
        Assertions.assertTrue(xml.contains(">NaN</t>"));
        Assertions.assertTrue(xml.contains(">Infinity</t>"));
        Assertions.assertTrue(xml.contains(">-Infinity</t>"));
    }

    @Test
    void exportsInterleavedGroupsWithHeadersAndCustomValues() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DataExporterXLSX exporter = exporter(output, Map.of(
            "splitByColNum", 1, "trueString", "yes", "falseString", "no", "nullString", "NULL",
            "trimString", true, "sheetNamePattern", "Report${n}"
        ));
        try {
            exporter.exportRow(null, null, new Object[] {" first ", 1, true});
            exporter.exportRow(null, null, new Object[] {null, 2, false});
            exporter.exportRow(null, null, new Object[] {" last ", 1, true});
        } finally {
            exporter.dispose();
        }
        Map<String, String> zip = entries(output.toByteArray());
        String first = zip.get("xl/worksheets/sheet1.xml");
        Assertions.assertEquals(3, first.split("<row ", -1).length - 1);
        Assertions.assertTrue(first.contains(">first</t>"));
        Assertions.assertTrue(first.contains(">last</t>"));
        Assertions.assertTrue(first.contains(">yes</t>"));
        assertDimension(first, "A1:C3");
        String second = zip.get("xl/worksheets/sheet2.xml");
        Assertions.assertTrue(second.contains(">NULL</t>"));
        Assertions.assertTrue(second.contains(">no</t>"));
        assertDimension(second, "A1:C2");
        Assertions.assertTrue(zip.get("xl/workbook.xml").contains("Report1"));
    }

    @Test
    void bindsQueryDescriptionsBeforeWritingHeaders() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DBCSession session = Mockito.mock(DBCSession.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(session.getProgressMonitor()).thenReturn(new VoidProgressMonitor());
        DBCResultSet resultSet = Mockito.mock(DBCResultSet.class);
        Mockito.when(resultSet.getSession()).thenReturn(session);
        DataExporterXLSX exporter = exporter(output, Map.of("header", "both"), session);
        try {
            exporter.exportRow(session, resultSet, new Object[] {1, 2, true});
            exporter.exportRow(session, resultSet, new Object[] {3, 4, false});
        } finally {
            exporter.dispose();
        }
        // Resolving query descriptions requires inspecting the result set's source statement.
        Mockito.verify(resultSet).getSourceStatement();
        String xml = entries(output.toByteArray()).get("xl/worksheets/sheet1.xml");
        Assertions.assertTrue(xml.contains(">Column1</t>"));
        Assertions.assertEquals(3, xml.split("<row ", -1).length - 1);
    }

    @Test
    void splitsByRowsAndExportsEmptyResults() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DataExporterXLSX exporter = exporter(output, Map.of("splitByRowCount", 3));
        try {
            for (int i = 0; i < 5; i++) {
                exporter.exportRow(null, null, new Object[] {i, i, true});
            }
        } finally {
            exporter.dispose();
        }
        Map<String, String> zip = entries(output.toByteArray());
        Assertions.assertEquals(3, zip.keySet().stream().filter(n -> n.startsWith("xl/worksheets/sheet")).count());
        assertDimension(zip.get("xl/worksheets/sheet1.xml"), "A1:C3");
        assertDimension(zip.get("xl/worksheets/sheet2.xml"), "A1:C3");
        assertDimension(zip.get("xl/worksheets/sheet3.xml"), "A1:C2");
        output.reset();
        exporter = exporter(output, Map.of());
        try {
            exporter.exportFooter(null);
        } finally {
            exporter.dispose();
        }
        String xml = entries(output.toByteArray()).get("xl/worksheets/sheet1.xml");
        Assertions.assertTrue(xml.contains(">Column1</t>"));
        assertDimension(xml, "A1:C2");
    }

    @NotNull
    private DataExporterXLSX exporter(@NotNull ByteArrayOutputStream output, @NotNull Map<String, Object> properties)
        throws Exception {
        return exporter(output, properties, null);
    }

    @Test
    void exportsBinaryValuesUsingSelectedEncoding() throws Exception {
        byte[] bytes = "a\"b\\c\n水".getBytes(StandardCharsets.UTF_8);
        for (LobEncoding encoding : LobEncoding.values()) {
            String expected = switch (encoding) {
                case BINARY -> new String(bytes, StandardCharsets.UTF_8);
                case BASE64 -> java.util.Base64.getEncoder().encodeToString(bytes);
                case HEX -> "0x" + HexFormat.of().formatHex(bytes);
                case NATIVE -> BinaryFormatterHexString.INSTANCE.toString(bytes, 0, bytes.length);
            };
            Assertions.assertEquals(expected, exportBinary(
                new BytesContentStorage(bytes, StandardCharsets.UTF_8), encoding, Mockito.mock(DBRProgressMonitor.class)
            ), encoding.name());
        }
    }

    @Test
    void boundsUnknownLengthBinaryReadsAndPreservesCompleteEncodings() throws Exception {
        for (LobEncoding encoding : List.of(LobEncoding.HEX, LobEncoding.BASE64, LobEncoding.NATIVE)) {
            ByteArrayInputStream stream = new ByteArrayInputStream(new byte[100_000]);
            String value = exportBinary(new StreamContentStorage(stream), encoding, Mockito.mock(DBRProgressMonitor.class));
            Assertions.assertEquals(100_000 - 32_768, stream.available(), encoding.name());
            Assertions.assertTrue(value.length() <= 32_767, encoding.name());
            switch (encoding) {
                case HEX -> {
                    Assertions.assertTrue(value.startsWith("0x"));
                    Assertions.assertEquals(16_382, HexFormat.of().parseHex(value.substring(2)).length);
                }
                case BASE64 -> Assertions.assertEquals(24_573, java.util.Base64.getDecoder().decode(value).length);
                case NATIVE -> {
                    Assertions.assertTrue(value.startsWith("x'") && value.endsWith("'"));
                    Assertions.assertEquals(16_382, HexFormat.of().parseHex(value.substring(2, value.length() - 1)).length);
                }
                default -> Assertions.fail("Unexpected encoding");
            }
        }
    }

    @Test
    void boundsDecodedBinaryTextAndSkipsCanceledReads() throws Exception {
        String text = "水".repeat(40_000);
        ByteArrayInputStream stream = new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals(text.substring(0, 32_767), exportBinary(
            new StreamContentStorage(stream), LobEncoding.BINARY, Mockito.mock(DBRProgressMonitor.class)
        ));
        Assertions.assertTrue(stream.available() > 0);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        Mockito.when(monitor.isCanceled()).thenReturn(true);
        for (LobEncoding encoding : LobEncoding.values()) {
            DBDContentStorage storage = Mockito.mock(DBDContentStorage.class);
            exportBinary(storage, encoding, monitor);
            Mockito.verify(storage, Mockito.never()).getContentStream();
        }
    }

    @Test
    void closesBinaryStreamAndReleasesContentAfterCancellation() throws Exception {
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        for (LobEncoding encoding : LobEncoding.values()) {
            Mockito.when(monitor.isCanceled()).thenReturn(false, false, true);
            InputStream stream = Mockito.spy(new ByteArrayInputStream(new byte[40_000]));
            Assertions.assertEquals("", exportBinary(new StreamContentStorage(stream), encoding, monitor));
            Mockito.verify(stream, Mockito.atLeastOnce()).close();
        }
    }

    @NotNull
    private String exportBinary(
        @NotNull DBDContentStorage storage, @NotNull LobEncoding encoding, @NotNull DBRProgressMonitor monitor
    ) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DBCSession session = Mockito.mock(DBCSession.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(session.getProgressMonitor()).thenReturn(monitor);
        Mockito.when(session.getDataSource().getSQLDialect().getNativeBinaryFormatter())
            .thenReturn(BinaryFormatterHexString.INSTANCE);
        DBDContent content = Mockito.mock(DBDContent.class);
        Mockito.when(content.getContentType()).thenReturn("application/octet-stream");
        Mockito.when(content.getContents(monitor)).thenReturn(storage);
        DataExporterXLSX exporter = exporter(output, Map.of(
            "header", "none", StreamConsumerSettings.PROP_LOB_ENCODING, encoding.name()
        ), session);
        try {
            exporter.exportRow(session, null, new Object[] {content});
        } finally {
            exporter.dispose();
        }
        Mockito.verify(content).release();
        String xml = entries(output.toByteArray()).get("xl/worksheets/sheet1.xml");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        var values = document.getElementsByTagName("t");
        return values.getLength() == 0 ? "" : values.item(0).getTextContent();
    }

    @NotNull
    private DataExporterXLSX exporter(
        @NotNull ByteArrayOutputStream output, @NotNull Map<String, Object> properties, @Nullable DBCSession session
    ) throws Exception {
        IStreamDataExporterSite site = Mockito.mock(IStreamDataExporterSite.class);
        Mockito.when(site.getProperties()).thenReturn(properties);
        Mockito.when(site.getOutputStream()).thenReturn(output);
        Mockito.when(site.getSource()).thenReturn((DBPNamedObject) () -> "SELECT 1");
        DBDValueHandler handler = Mockito.mock(DBDValueHandler.class);
        Mockito.when(handler.getValueDisplayString(Mockito.any(), Mockito.any(), Mockito.any()))
            .thenAnswer(call -> call.getArgument(1).toString());
        DBDAttributeBinding[] columns = new DBDAttributeBinding[3];
        for (int i = 0; i < columns.length; i++) {
            columns[i] = Mockito.mock(DBDAttributeBinding.class);
            Mockito.when(columns[i].getName()).thenReturn("Column" + (i + 1));
            Mockito.when(columns[i].getValueHandler()).thenReturn(handler);
        }
        Mockito.when(site.getAttributes()).thenReturn(columns);
        DataExporterXLSX exporter = new DataExporterXLSX();
        exporter.init(site);
        exporter.exportHeader(session);
        return exporter;
    }

    @Test
    void generatesUniqueCaseInsensitiveSheetNames() {
        Assertions.assertEquals("Report1", XlsxWorksheetUtils.makeUniqueSheetName(List.of("report"), "Report"));
        Assertions.assertEquals("a_b", XlsxWorksheetUtils.makeUniqueSheetName(List.of(), "a/b"));
        Assertions.assertEquals("CustomQuery", XlsxWorksheetUtils.makeUniqueSheetName(List.of(), "History"));
    }

    private void assertDimension(@NotNull String xml, @NotNull String dimension) {
        Assertions.assertTrue(xml.contains("<dimension ref=\"" + dimension + "\"/>"), "Worksheet dimension must be " + dimension);
    }

    @NotNull
    private Map<String, String> entries(@NotNull byte[] bytes) throws Exception {
        Map<String, String> result = new HashMap<>();
        Path file = directory.resolve("output.xlsx");
        Files.write(file, bytes);
        // FastExcel uses ZIP64 data descriptors; inspect the finalized ZIP central directory.
        try (ZipFile zip = new ZipFile(file.toFile())) {
            for (var entry : zip.stream().toList()) {
                try (var input = zip.getInputStream(entry)) {
                    result.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return result;
    }
}
