/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2017 Andrew Khitrin (ahitrin@gmail.com)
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

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * Spools rows so that unsorted split-by-value exports can write each sheet sequentially.
 * FastExcel cannot stream two unfinished worksheets into the same ZIP simultaneously.
 */
public class XlsxWorksheet implements AutoCloseable {
    private static final int ROW_WINDOW = 100;
    private final String name;
    private final Path spool;
    private final DataOutputStream output;
    private final Map<Integer, Double> widths = new HashMap<>();
    private int currentRow;
    private int rowCount;
    private int firstCellRow = Worksheet.MAX_ROWS;
    private int lastCellRow;
    private int columnCount;

    public XlsxWorksheet(@NotNull String name) throws IOException {
        this.name = name;
        spool = Files.createTempFile("dbeaver-xlsx-", ".rows");
        try {
            output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(spool)));
        } catch (IOException e) {
            try {
                Files.deleteIfExists(spool);
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    @NotNull
    public String getName() {
        return name;
    }

    public int getCurrentRow() {
        return currentRow;
    }

    public void addRow(
        int row,
        @NotNull Object[] values,
        @Nullable String[] formats,
        @Nullable String[] backgrounds,
        boolean header
    ) throws IOException {
        if (row < 0 || row >= Worksheet.MAX_ROWS
            || values.length > Worksheet.MAX_COLS) {
            throw new IOException("XLSX row exceeds spreadsheet limits");
        }
        output.writeInt(row);
        output.writeInt(values.length);
        output.writeBoolean(header);
        for (int c = 0; c < values.length; c++) {
            Object value = values[c];
            if (value == null) {
                output.writeByte(0);
            } else if (value instanceof Boolean bool) {
                output.writeByte(1);
                output.writeBoolean(bool);
            } else if (value instanceof Number number) {
                // XLSX has no numeric representation for NaN/infinity; retain their text instead.
                output.writeByte((number instanceof Double || number instanceof Float) && !Double.isFinite(number.doubleValue())
                    ? 5 : 2);
                writeString(output, number.toString());
            } else if (value instanceof Date date) {
                output.writeByte(3);
                output.writeLong(date.getTime());
            } else if (value instanceof LocalDateTime date) {
                output.writeByte(4);
                writeString(output, date.toString());
            } else {
                output.writeByte(5);
                writeString(output, value.toString());
            }
            writeString(output, formats == null ? null : formats[c]);
            writeString(output, backgrounds == null ? null : backgrounds[c]);
            if (value != null) {
                widths.merge(c, Math.min(255, Math.max(10, value.toString().length() + 2.0)), Math::max);
            }
        }
        if (values.length > 0) {
            firstCellRow = Math.min(firstCellRow, row);
            lastCellRow = Math.max(lastCellRow, row);
            columnCount = Math.max(columnCount, values.length);
        }
        currentRow = Math.max(currentRow, row + 1);
        rowCount++;
    }

    public void write(@NotNull Workbook workbook, @NotNull String border, @NotNull String headerFont) throws IOException {
        output.close();
        Worksheet sheet = workbook.newWorksheet(name);
        if (columnCount > 0) {
            // FastExcel writes the dimension in the header on the first flush, before all rows have been replayed.
            sheet.setDimension(firstCellRow, 0, lastCellRow, columnCount - 1);
        }
        widths.forEach(sheet::width);
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(spool)))) {
            for (int n = 0; n < rowCount; n++) {
                int row = input.readInt();
                int columns = input.readInt();
                boolean header = input.readBoolean();
                for (int c = 0; c < columns; c++) {
                    switch (input.readByte()) {
                        case 0 -> sheet.inlineString(row, c, "");
                        case 1 -> sheet.value(row, c, input.readBoolean());
                        case 2 -> sheet.value(row, c, new java.math.BigDecimal(readString(input)));
                        case 3 -> sheet.value(row, c, LocalDateTime.ofInstant(
                            java.time.Instant.ofEpochMilli(input.readLong()), ZoneId.systemDefault()));
                        case 4 -> sheet.value(row, c, LocalDateTime.parse(readString(input)));
                        case 5 -> sheet.inlineString(row, c, readString(input));
                        default -> throw new IOException("Invalid XLSX spool cell type");
                    }
                    String format = readString(input);
                    String background = readString(input);
                    var style = sheet.style(row, c).borderStyle(border);
                    if (format != null) {
                        style.format(format);
                    }
                    if (background != null) {
                        style.fillColor(background);
                    }
                    if (header) {
                        switch (headerFont) {
                            case "BOLD" -> style.bold();
                            case "ITALIC" -> style.italic();
                            case "STRIKEOUT" -> style.strikethrough();
                            case "UNDERLINE" -> style.underlined();
                            default -> { }
                        }
                    }
                    style.set();
                }
                if ((n + 1) % ROW_WINDOW == 0) {
                    sheet.flush();
                }
            }
        }
        sheet.finish();
    }

    @Override
    public void close() throws IOException {
        try {
            output.close();
        } finally {
            Files.deleteIfExists(spool);
        }
    }

    private static void writeString(@NotNull DataOutputStream output, @Nullable String value) throws IOException {
        if (value == null) {
            output.writeInt(-1);
        } else {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            output.writeInt(bytes.length);
            output.write(bytes);
        }
    }

    @Nullable
    private static String readString(@NotNull DataInputStream input) throws IOException {
        int size = input.readInt();
        if (size < 0) {
            return null;
        }
        byte[] bytes = new byte[size];
        input.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
