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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPNamedObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDContent;
import org.jkiss.dbeaver.model.data.DBDContentStorage;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.tools.transfer.DTUtils;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;
import org.jkiss.dbeaver.utils.ContentUtils;
import org.jkiss.utils.Base64;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.xml.XMLUtils;

import java.io.*;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * DbUnit Dataset Exporter
 * 
 * DbUnit is a framework for populating a database with test data before
 * running an integration test. This export uses the format used by FlatXmlDataSet/ReplacementDataSet
 * described at http://dbunit.sourceforge.net/components.html
 */
public class DataExporterDbUnit extends StreamExporterAbstract {

    private static final String PROP_UPPER_CASE_TABLE_NAME = "upperCaseTableName";
    private static final String PROP_NULL_VALUE_STRING = "nullValueString";
    private static final String PROP_UPPER_CASE_COLUMN_NAMES = "upperCaseColumnNames";
    private static final String PROP_INCLUDE_NULL_VALUES = "includeNullValues";


    private DBDAttributeBinding[] columns;
    private String[] columnNames;
    private String tableName;
    private boolean upperCaseTableName;
    private boolean upperCaseColumnNames;
    private boolean includeNullValues;

    @Override
    public void init(IStreamDataExporterSite site) throws DBException
    {
        super.init(site);
        upperCaseTableName = CommonUtils.getBoolean(site.getProperties().get(PROP_UPPER_CASE_TABLE_NAME), true);
        upperCaseColumnNames = CommonUtils.getBoolean(site.getProperties().get(PROP_UPPER_CASE_COLUMN_NAMES), true);
        includeNullValues = CommonUtils.getBoolean(site.getProperties().get(PROP_INCLUDE_NULL_VALUES), true);
    }

    @Override
    public void dispose() {
        tableName = null;
        columns = null;
        columnNames = null;
    }

    private String getTableName()
    {
        DBPNamedObject sourceObject = getSite().getSource();
        String result = sourceObject.getName();
        if (upperCaseTableName) {
            result = result.toUpperCase();
        }
        return DTUtils.escapeXmlElementName(result, getSite().getOutputEncoding());
    }

    @Override
    public void exportHeader(DBCSession session) throws DBException, IOException
    {
        PrintWriter out = getWriter();
        columns = getSite().getAttributes();
        columnNames = getColumnNames(columns);
        tableName = getTableName();
        String outputEncoding = getSite().getOutputEncoding();
        out.append("<?xml version=\"1.0\" encoding=\"").append(outputEncoding).append("\"?>").append(CommonUtils.getLineSeparator());
        out.append("<dataset>").append(CommonUtils.getLineSeparator());
    }

    @Override
    public void exportRow(DBCSession session, DBCResultSet resultSet, Object[] row) throws DBException, IOException
    {
        PrintWriter out = getWriter();
        out.write("    <" + tableName);
        for (int i = 0; i < row.length; i++) {
            if (DBUtils.isNullValue(row[i]) && !includeNullValues) {
                continue;
            }
            DBDAttributeBinding column = columns[i];
            out.write(" " + columnNames[i] + "=\"");
            Object columnValue = row[i];
            if (DBUtils.isNullValue(columnValue)) {
                writeTextCell("" + getSite().getProperties().get(PROP_NULL_VALUE_STRING));
            } else if (columnValue instanceof Float || columnValue instanceof Double || columnValue instanceof BigDecimal) {
                int scale = column.getMetaAttribute().getScale() != null && column.getMetaAttribute().getScale() > 0 ? column.getMetaAttribute().getScale() : 1;
                try {
                    out.write(String.format(Locale.ROOT, "%." + scale + "f", columnValue));
                } catch (Exception e) {
                    out.write(columnValue.toString());
                }
            } else if (columnValue instanceof Boolean) {
                out.write(columnValue.toString());
            } else if (columnValue instanceof Number) {
                out.write(columnValue.toString());
            } else if (columnValue instanceof Timestamp) {
                try {
                    int nanoseconds = ((Timestamp) columnValue).getNanos();
                    out.write(String.format(Locale.ROOT, "%1$tY-%1$tm-%1$td %1$tH:%1$tM:%1$tS.%2$d", columnValue, nanoseconds));
                } catch (Exception e) {
                    out.write(columnValue.toString());
                }
            } else if (columnValue instanceof Time) {
                try {
                    out.write(String.format(Locale.ROOT, "%1$tH:%1$tM:%1$tS", columnValue));
                } catch (Exception e) {
                    out.write(columnValue.toString());
                }
            } else if (columnValue instanceof Date) {
                try {
                    out.write(String.format(Locale.ROOT, "%1$tY-%1$tm-%1$td", columnValue));
                } catch (Exception e) {
                    out.write(columnValue.toString());
                }
            } else if (columnValue instanceof DBDContent) {
                // Content
                // Inline textual content and handle binaries in some special way
                DBDContent content = (DBDContent) columnValue;
                try {
                    DBDContentStorage cs = content.getContents(session.getProgressMonitor());
                    if (cs != null) {
                        if (ContentUtils.isTextContent(content)) {
                            try (Reader reader = cs.getContentReader()) {
                                writeCellValue(reader);
                            }
                        } else {
                            try (final InputStream stream = cs.getContentStream()) {
                                Base64.encode(stream, cs.getContentLength(), getSite().getWriter());
                            }
                        }
                    }
                }
                finally {
                    DTUtils.closeContents(resultSet, content);
                }
            } else {
                writeTextCell(super.getValueDisplayString(column, columnValue));
            }
            out.write("\"");
        }
        out.write("/>" + CommonUtils.getLineSeparator());
    }

    @NotNull
    private String[] getColumnNames(@NotNull DBDAttributeBinding[] columns) {
        String[] names = new String[columns.length];
        Set<String> reservedNames = new HashSet<>();
        for (int i = 0; i < columns.length; i++) {
            String name = columns[i].getName();
            if (upperCaseColumnNames) {
                // Before escaping, since upper case can need characters the output encoding doesn't have
                name = name.toUpperCase();
            }
            names[i] = DTUtils.escapeXmlElementName(name, getSite().getOutputEncoding());
            reservedNames.add(names[i]);
        }

        Set<String> usedNames = new HashSet<>();
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            if (!usedNames.add(name)) {
                int suffix = 2;
                String uniqueName;
                do {
                    uniqueName = name + "_" + suffix++;
                } while (reservedNames.contains(uniqueName) || !usedNames.add(uniqueName));
                names[i] = uniqueName;
            }
        }
        return names;
    }

    @Override
    public void exportFooter(DBRProgressMonitor monitor) {
        getWriter().write("</dataset>\n");
    }

    private void writeTextCell(@Nullable String value) throws IOException {
        if (value != null) {
            writeCellValue(new StringReader(value));
        }
    }

    private void writeCellValue(Reader reader) throws IOException
    {
        PrintWriter out = getWriter();
        // Copy reader
        char buffer[] = new char[2000];
        for (;;) {
            int count = reader.read(buffer);
            if (count <= 0) {
                break;
            }
            for (int i = 0; i < count; i++) {
                String escaped = XMLUtils.encodeXMLChar(buffer[i]);
                if (escaped != null) {
                    out.write(escaped);
                } else {
                    out.write(buffer[i]);
                }
            }
        }
    }
}
