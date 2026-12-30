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
package org.jkiss.dbeaver.data.office.export;

import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.*;
import org.jkiss.dbeaver.model.data.storage.BytesContentStorage;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBExecUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tools.transfer.DTUtils;
import org.jkiss.dbeaver.tools.transfer.stream.IAppendableDataExporter;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;
import org.jkiss.dbeaver.tools.transfer.stream.StreamConsumerSettings;
import org.jkiss.dbeaver.tools.transfer.stream.StreamConsumerSettings.LobEncoding;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferUtils;
import org.jkiss.dbeaver.tools.transfer.stream.exporter.StreamExporterAbstract;
import org.jkiss.dbeaver.utils.ContentUtils;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Streaming XLSX export using the writer-only FastExcel dependency.
 */
public class DataExporterXLSX extends StreamExporterAbstract implements IAppendableDataExporter {
    private static final Log log = Log.getLog(DataExporterXLSX.class);
    private static final String PROP_HEADER = "header";
    private static final String PROP_NULL_STRING = "nullString";
    private static final String PROP_ROWNUMBER = "rownumber";
    private static final String PROP_BORDER = "border";
    private static final String PROP_HEADER_FONT = "headerfont";
    private static final String PROP_TRUESTRING = "trueString";
    private static final String PROP_FALSESTRING = "falseString";
    private static final String PROP_TRIM_STRINGS = "trimString";
    private static final String PROP_EXPORT_SQL = "exportSql";
    private static final String PROP_SPLIT_SQLTEXT = "splitSqlText";
    private static final String PROP_SPLIT_BYROWCOUNT = "splitByRowCount";
    private static final String PROP_SPLIT_BYCOL = "splitByColNum";
    private static final String PROP_DATE_FORMAT = "dateFormat";
    private static final String PROP_APPEND_STRATEGY = "appendStrategy";
    private static final String PROP_USE_DEFAULT_SPREADSHEET_NAMES = "useDefaultSpreadsheetNames";
    private static final String PROP_SHEET_NAME_PATTERN = "sheetNamePattern";
    private static final String VARIABLE_SHEET_NUMBER = "n";
    private static final int EXCEL_MAX_ROWS = Worksheet.MAX_ROWS;
    private static final int EXCEL_MAX_CELL_CHARACTERS = 32_767;
    private static final String DEFAULT_DATE_FORMAT = "MM/dd/yy";
    private static final Date EXCEL_MIN_DATE = new GregorianCalendar(1900, Calendar.JANUARY, 1).getTime();

    private LobEncoding lobEncoding = LobEncoding.BINARY;
    private final List<XlsxWorksheet> sheets = new ArrayList<>();
    private final Map<Object, XlsxWorksheet> worksheets = new HashMap<>();
    private DBDAttributeBinding[] columns;
    private DBDAttributeDecorator decorator;
    private String nullString;
    private String dateFormat;
    private String border;
    private String headerFont;
    private String header;
    private String boolTrue;
    private String boolFalse;
    private String exportTableName = XlsxWorksheetUtils.DEFAULT_SHEET_NAME;
    private String sheetNamePattern;
    private boolean rowNumber;
    private boolean trimStrings;
    private boolean exportSql;
    private boolean splitSqlText;
    private boolean useExistingSheets;
    private boolean useDefaultSheetNames;
    private int splitByRowCount;
    private int splitByCol;
    private int sheetIndex;
    private int existingSheetCount;
    private int rowCount;

    @NotNull
    public static Map<String, Object> getDefaultProperties() {
        Map<String, Object> properties = new HashMap<>();
        properties.put(PROP_ROWNUMBER, false);
        properties.put(PROP_BORDER, "THIN");
        properties.put(PROP_HEADER, "label");
        properties.put(PROP_NULL_STRING, null);
        properties.put(PROP_HEADER_FONT, "BOLD");
        properties.put(PROP_TRUESTRING, "true");
        properties.put(PROP_FALSESTRING, "false");
        properties.put(PROP_TRIM_STRINGS, false);
        properties.put(PROP_EXPORT_SQL, false);
        properties.put(PROP_SPLIT_SQLTEXT, false);
        properties.put(PROP_SPLIT_BYROWCOUNT, EXCEL_MAX_ROWS - 1);
        properties.put(PROP_SPLIT_BYCOL, 0);
        properties.put(PROP_DATE_FORMAT, DEFAULT_DATE_FORMAT);
        properties.put(PROP_APPEND_STRATEGY, "create new sheets");
        properties.put(PROP_USE_DEFAULT_SPREADSHEET_NAMES, true);
        properties.put(PROP_SHEET_NAME_PATTERN, "");
        return properties;
    }

    @Override
    public void init(@NotNull IStreamDataExporterSite site) throws DBException {
        Map<String, Object> properties = site.getProperties();
        lobEncoding = CommonUtils.valueOf(
            LobEncoding.class,
            CommonUtils.toString(properties.get(StreamConsumerSettings.PROP_LOB_ENCODING)),
            LobEncoding.BINARY
        );
        nullString = CommonUtils.toString(properties.get(PROP_NULL_STRING), null);
        dateFormat = CommonUtils.toString(properties.get(PROP_DATE_FORMAT), DEFAULT_DATE_FORMAT);
        if (dateFormat.isEmpty()) {
            dateFormat = DEFAULT_DATE_FORMAT;
        }
        border = switch (CommonUtils.toString(properties.get(PROP_BORDER), "THIN")) {
            case "NONE" -> "none";
            case "THICK" -> "thick";
            default -> "thin";
        };
        headerFont = CommonUtils.toString(properties.get(PROP_HEADER_FONT), "BOLD");
        header = switch (CommonUtils.toString(properties.get(PROP_HEADER), "label")) {
            case "none" -> "none";
            case "description" -> "description";
            case "both" -> "both";
            default -> "label";
        };
        rowNumber = CommonUtils.getBoolean(properties.get(PROP_ROWNUMBER), false);
        boolTrue = CommonUtils.toString(properties.get(PROP_TRUESTRING), "true");
        boolFalse = CommonUtils.toString(properties.get(PROP_FALSESTRING), "false");
        trimStrings = CommonUtils.getBoolean(properties.get(PROP_TRIM_STRINGS), false);
        exportSql = CommonUtils.getBoolean(properties.get(PROP_EXPORT_SQL), false);
        splitSqlText = CommonUtils.getBoolean(properties.get(PROP_SPLIT_SQLTEXT), false);
        splitByRowCount = Math.max(1, Math.min(EXCEL_MAX_ROWS,
            CommonUtils.toInt(properties.get(PROP_SPLIT_BYROWCOUNT), EXCEL_MAX_ROWS - 1)));
        splitByCol = CommonUtils.toInt(properties.get(PROP_SPLIT_BYCOL), 0);
        useExistingSheets = "use existing sheets".equals(properties.get(PROP_APPEND_STRATEGY));
        useDefaultSheetNames = CommonUtils.getBoolean(properties.get(PROP_USE_DEFAULT_SPREADSHEET_NAMES), true);
        sheetNamePattern = CommonUtils.toString(properties.get(PROP_SHEET_NAME_PATTERN));
        existingSheetCount = sheets.size();
        sheetIndex = 0;
        rowCount = 0;
        worksheets.clear();
        super.init(site);
    }

    @Override
    public void exportHeader(@NotNull DBCSession session) throws DBException {
        columns = getSite().getAttributes();
        if (hasDescription()) {
            DBSEntity entity = DBUtils.getAdapter(DBSEntity.class, getSite().getSource());
            DBExecUtils.bindAttributes(session, entity, null, columns, null);
        }
        decorator = GeneralUtils.adapt(getSite().getSource(), DBDAttributeDecorator.class);
        if (columns != null && columns.length > 0) {
            exportTableName = DTUtils.getTableName(columns[0].getDataSource(), getSite().getSource(), true,
                XlsxWorksheetUtils.DEFAULT_SHEET_NAME);
        }
    }

    @NotNull
    private XlsxWorksheet createSheet() throws IOException {
        if (useExistingSheets && sheetIndex < existingSheetCount) {
            XlsxWorksheet sheet = sheets.get(sheetIndex++);
            if (sheet.getCurrentRow() == 0) {
                printHeader(sheet);
            }
            return sheet;
        }
        String name;
        if (!sheetNamePattern.isEmpty()) {
            name = GeneralUtils.replaceVariables(sheetNamePattern, variable -> {
                if (VARIABLE_SHEET_NUMBER.equals(variable)) {
                    return String.valueOf(sheets.size() + 1);
                }
                return StreamTransferConsumer.VARIABLE_TABLE.equals(variable) ? exportTableName : null;
            });
        } else {
            name = useDefaultSheetNames ? "Sheet" + (sheets.size() + 1) : exportTableName;
        }
        name = XlsxWorksheetUtils.makeUniqueSheetName(sheets.stream().map(XlsxWorksheet::getName).toList(), name);
        XlsxWorksheet sheet = new XlsxWorksheet(name);
        sheets.add(sheet);
        printHeader(sheet);
        return sheet;
    }

    private void printHeader(@NotNull XlsxWorksheet sheet) throws IOException {
        int offset = rowNumber ? 1 : 0;
        if ("label".equals(header) || "both".equals(header)) {
            Object[] values = new Object[columns.length + offset];
            for (int c = 0; c < columns.length; c++) {
                values[c + offset] = CommonUtils.isEmpty(columns[c].getLabel()) ? columns[c].getName() : columns[c].getLabel();
            }
            sheet.addRow(sheet.getCurrentRow(), values, null, null, true);
        }
        if (hasDescription() && Arrays.stream(columns).anyMatch(c -> CommonUtils.isNotEmpty(c.getDescription()))) {
            Object[] values = new Object[columns.length + offset];
            for (int c = 0; c < columns.length; c++) {
                values[c + offset] = CommonUtils.notEmpty(columns[c].getDescription());
            }
            sheet.addRow(sheet.getCurrentRow(), values, null, null, true);
        }
    }

    private boolean hasDescription() {
        return "description".equals(header) || "both".equals(header);
    }

    @Override
    public void exportRow(@Nullable DBCSession session, @Nullable DBCResultSet resultSet, @NotNull Object[] row)
        throws DBException, IOException {
        if (rowCount == 0 && hasDescription() && resultSet != null) {
            // Query sources may need the statement's parsed SQL to resolve column descriptions.
            DBSEntity entity = DBUtils.getAdapter(DBSEntity.class, getSite().getSource());
            DBExecUtils.bindAttributes(resultSet.getSession(), entity, resultSet, columns, null);
        }
        Object key = splitByCol > 0 && splitByCol < columns.length ? row[splitByCol] : "";
        XlsxWorksheet sheet = worksheets.get(key);
        if (sheet == null || sheet.getCurrentRow() >= splitByRowCount) {
            sheet = createSheet();
            if (sheet.getCurrentRow() >= EXCEL_MAX_ROWS) {
                throw new DBException("XLSX sheet has no space for additional rows");
            }
            worksheets.put(key, sheet);
        }
        int offset = rowNumber ? 1 : 0;
        Object[] values = new Object[row.length + offset];
        String[] formats = new String[values.length];
        String[] backgrounds = new String[values.length];
        if (rowNumber) {
            values[0] = String.valueOf(sheet.getCurrentRow());
        }
        for (int c = 0; c < row.length; c++) {
            Object value = row[c];
            if (DBUtils.isNullValue(value)) {
                value = CommonUtils.notEmpty(nullString);
            } else if (value instanceof DBDContent content) {
                try {
                    DBDContentStorage storage = content.getContents(session.getProgressMonitor());
                    if (storage == null) {
                        value = DBConstants.NULL_VALUE_LABEL;
                    } else if (ContentUtils.isTextContent(content)) {
                        try (Reader reader = storage.getContentReader()) {
                            StringBuilder text = new StringBuilder();
                            char[] buffer = new char[2000];
                            for (int count; (count = reader.read(buffer)) != -1;) {
                                text.append(buffer, 0, count);
                            }
                            value = prepareString(text.toString());
                        }
                    } else {
                        value = getBinaryCellValue(session.getProgressMonitor(), storage, session.getDataSource());
                    }
                } finally {
                    content.release();
                }
            } else if (value instanceof Boolean bool) {
                if (!"true".equals(boolTrue) || !"false".equals(boolFalse)) {
                    value = bool ? boolTrue : boolFalse;
                }
            } else if (value instanceof Number number) {
                value = number.doubleValue();
            } else if (value instanceof Date date) {
                if (date.before(EXCEL_MIN_DATE)) {
                    value = new SimpleDateFormat(dateFormat).format(date);
                } else {
                    formats[c + offset] = dateFormat;
                }
            } else {
                value = prepareString(super.getValueDisplayString(columns[c], value));
            }
            values[c + offset] = value;
            if (decorator != null) {
                String background = decorator.getCellBackground(columns[c], rowCount);
                if (background != null) {
                    String[] rgb = background.split(",");
                    backgrounds[c + offset] = String.format(Locale.ROOT, "%02X%02X%02X",
                        Integer.parseInt(rgb[0].trim()), Integer.parseInt(rgb[1].trim()), Integer.parseInt(rgb[2].trim()));
                }
            }
        }
        sheet.addRow(sheet.getCurrentRow(), values, formats, backgrounds, false);
        rowCount++;
    }

    @Nullable
    private String getBinaryCellValue(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBDContentStorage contentStorage,
        @NotNull DBPDataSource dataSource
    ) throws IOException {
        if (monitor.isCanceled()) {
            return null;
        }
        String value;
        // Read one extra character to distinguish a full cell from a truncated value.
        int limit = EXCEL_MAX_CELL_CHARACTERS + 1;
        if (lobEncoding == LobEncoding.BINARY) {
            // XLSX cells need decoded text without the JSON escaping used by stream exporters.
            try (InputStream stream = contentStorage.getContentStream();
                 Reader reader = new InputStreamReader(stream, contentStorage.getCharset())) {
                char[] buffer = new char[limit];
                int length = 0;
                while (length < buffer.length && !monitor.isCanceled()) {
                    int count = reader.read(buffer, length, buffer.length - length);
                    if (count < 0) {
                        break;
                    }
                    length += count;
                }
                value = new String(buffer, 0, length);
            }
        } else {
            // This prefix is sufficient for hex, Base64 and native hex literals, including their prefixes/suffixes.
            // Bound the input before encoding: NATIVE buffers and formats all supplied bytes.
            byte[] buffer = new byte[limit];
            int length = 0;
            try (InputStream stream = contentStorage.getContentStream()) {
                while (length < buffer.length && !monitor.isCanceled()) {
                    int count = stream.read(buffer, length, buffer.length - length);
                    if (count < 0) {
                        break;
                    }
                    length += count;
                }
            }
            if (monitor.isCanceled()) {
                return null;
            }
            value = encodeBinaryData(buffer, length, contentStorage.getCharset(), dataSource);
            if (value.length() > EXCEL_MAX_CELL_CHARACTERS) {
                if (monitor.isCanceled()) {
                    return null;
                }
                // Search whole-byte prefixes rather than cutting encoding groups or native formatter wrappers.
                int low = 0;
                int high = length - 1;
                value = encodeBinaryData(buffer, 0, contentStorage.getCharset(), dataSource);
                if (value.length() > EXCEL_MAX_CELL_CHARACTERS) {
                    throw new IOException("Binary format exceeds the maximum XLSX cell length");
                }
                while (low < high) {
                    if (monitor.isCanceled()) {
                        return null;
                    }
                    int count = low + (high - low + 1) / 2;
                    String candidate = encodeBinaryData(buffer, count, contentStorage.getCharset(), dataSource);
                    if (candidate.length() <= EXCEL_MAX_CELL_CHARACTERS) {
                        low = count;
                        value = candidate;
                    } else {
                        high = count - 1;
                    }
                }
                log.warn("The binary value of the row " + (rowCount + 1) + " exceeded the maximum cell length, so it was cropped.");
            }
        }
        return monitor.isCanceled() ? null : prepareString(value);
    }

    @NotNull
    private String encodeBinaryData(
        @NotNull byte[] buffer,
        int length,
        @NotNull String charset,
        @NotNull DBPDataSource dataSource
    ) throws IOException {
        StringWriter writer = new StringWriter();
        StreamTransferUtils.writeBinaryData(
            new BytesContentStorage(Arrays.copyOf(buffer, length), charset), lobEncoding, dataSource, writer
        );
        return writer.toString();
    }

    @Nullable
    private String prepareString(@Nullable String value) {
        if (value != null && value.length() > EXCEL_MAX_CELL_CHARACTERS) {
            log.warn("The string value of row " + (rowCount + 1) + " exceeded the XLSX cell length and was cropped.");
            value = CommonUtils.truncateString(value, EXCEL_MAX_CELL_CHARACTERS);
        }
        return value != null && trimStrings ? value.trim() : value;
    }

    @Override
    public void exportFooter(@NotNull DBRProgressMonitor monitor) throws DBException, IOException {
        if (rowCount == 0) {
            exportRow(null, null, new Object[columns.length]);
        }
    }

    @Override
    public void dispose() throws IOException {
        try {
            if (exportSql) {
                XlsxWorksheet sql = new XlsxWorksheet(XlsxWorksheetUtils.makeUniqueSheetName(
                    sheets.stream().map(XlsxWorksheet::getName).toList(), "Sheet" + (sheets.size() + 1)));
                sheets.add(sql);
                String text = getSite().getSource().getName();
                if (splitSqlText) {
                    for (String line : text.split("\n", EXCEL_MAX_ROWS)) {
                        sql.addRow(sql.getCurrentRow(), new Object[] {prepareString(line)}, null, null, false);
                    }
                } else {
                    sql.addRow(0, new Object[] {prepareString(text)}, null, null, false);
                }
            }
            if (!sheets.isEmpty()) {
                try (Workbook workbook = new Workbook(getSite().getOutputStream(), "DBeaver", null)) {
                    for (XlsxWorksheet sheet : sheets) {
                        sheet.write(workbook, border, headerFont);
                    }
                }
            }
        } finally {
            for (XlsxWorksheet sheet : sheets) {
                try {
                    sheet.close();
                } catch (IOException e) {
                    log.warn("Error removing XLSX temporary data", e);
                }
            }
            sheets.clear();
            worksheets.clear();
        }
    }

    @Override
    public boolean isAppendSupported() {
        return DBWorkbench.findService(XlsxAppendService.class) != null;
    }

    @Override
    public void importData(@NotNull IStreamDataExporterSite site) throws DBException {
        Path file = site.getOutputFile();
        if (file == null || !Files.exists(file)) {
            return;
        }
        XlsxAppendService service = DBWorkbench.findService(XlsxAppendService.class);
        if (service == null) {
            throw new DBException("XLSX append requires the Pro XLSX reader");
        }
        try {
            sheets.addAll(service.readWorkbook(file));
        } catch (IOException e) {
            throw new DBException("Error reading existing XLSX workbook", e);
        }
    }

    @Override
    public boolean shouldTruncateOutputFileBeforeExport() {
        return true;
    }

    public static boolean fontsAvailable() {
        try {
            String[] fonts = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            return fonts != null && fonts.length > 0;
        } catch (Throwable e) {
            log.error("Error checking available fonts", e);
            return false;
        }
    }
}
