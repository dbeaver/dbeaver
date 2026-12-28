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
package org.jkiss.dbeaver.ext.postgresql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionSource;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.struct.DBSAttributeBase;
import org.jkiss.dbeaver.model.struct.DBSDataBulkLoader;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bulk loader based on CopyManager
 *
 * //        new CopyManager((BaseConnection) conn)
 * //            .copyIn(
 * //                "COPY table1 FROM STDIN (FORMAT csv)",
 * //                new BufferedReader(new FileReader("data.csv"))
 * //            );
 */
public class PostgreCopyLoader implements DBSDataBulkLoader, DBSDataBulkLoader.BulkLoadManager {

    private static final Log log = Log.getLog(PostgreCopyLoader.class);

    private final PostgreDataSource dataSource;
    private PostgreTableReal table;
    private Object copyManager;
    private Method copyInMethod;
    private Writer csvWriter;
    private Path csvFile;

    private AttrMapping[] mappings;
    // Target table may contain columns that are not mapped from the source (extra, skipped or generated columns).
    private String copyColumnList;

    private int copyBufferSize = 100 * 1024;

    private static class AttrMapping {
        PostgreTableColumn tableAttr;
        DBDValueHandler valueHandler;
        int srcPos;

        AttrMapping(PostgreTableColumn tableAttr, DBDValueHandler valueHandler, int srcPos) {
            this.tableAttr = tableAttr;
            this.valueHandler = valueHandler;
            this.srcPos = srcPos;
        }
    }

    public PostgreCopyLoader(PostgreDataSource dataSource) {
        this.dataSource = dataSource;
    }

    @NotNull
    @Override
    public BulkLoadManager createBulkLoad(
        @NotNull DBCSession session,
        @NotNull DBSDataContainer dataContainer,
        @NotNull DBSAttributeBase[] attributes,
        @NotNull DBCExecutionSource source,
        int batchSize,
        @NotNull Map<String, Object> options) throws DBCException
    {
        this.table = (PostgreTableReal) dataContainer;
        try {
            // Use reflection to create copy manager
            Connection pgConnection = ((JDBCSession) session).getOriginal();
            ClassLoader driverClassLoader = pgConnection.getClass().getClassLoader();

            Class<?> baseConnectionClass = Class.forName("org.postgresql.core.BaseConnection", true, driverClassLoader);
            Class<?> copyManagerClass = Class.forName("org.postgresql.copy.CopyManager", true, driverClassLoader);

            // Get method copyIn(final String sql, Reader from, int bufferSize)
            copyInMethod = copyManagerClass.getMethod("copyIn", String.class, Reader.class, Integer.TYPE);

            copyManager = copyManagerClass.getConstructor(baseConnectionClass).newInstance(pgConnection);

            Path tempFolder = DBWorkbench.getPlatform().getTempFolder(session.getProgressMonitor(), "postgesql-copy-datasets");
            csvFile = tempFolder.resolve(CommonUtils.escapeFileName(table.getFullyQualifiedName(DBPEvaluationContext.DML)) + "-" + System.currentTimeMillis() + ".csv");  //$NON-NLS-1$ //$NON-NLS-2$
            try {
                Files.createFile(csvFile);
            } catch (IOException ex) {
                throw new IOException("Can't create CSV file " + csvFile);
            }

            csvWriter = new BufferedWriter(
                Files.newBufferedWriter(csvFile, StandardCharsets.UTF_8),
                copyBufferSize
                );

            List<? extends PostgreTableColumn> tableAttrs = CommonUtils.safeList(table.getAttributes(session.getProgressMonitor()));
            tableAttrs.removeIf(a -> a.getOrdinalPosition() < 0);
            mappings = new AttrMapping[tableAttrs.size()];

            List<PostgreTableColumn> copyColumns = new ArrayList<>(tableAttrs.size());
            for (int i = 0; i < tableAttrs.size(); i++) {
                PostgreTableColumn attr = tableAttrs.get(i);
                DBDValueHandler valueHandler = DBUtils.findValueHandler(session, attr);
                // Creating another table can refresh the schema and replace the mapped column instances.
                int srcPos = ArrayUtils.indexOf(attributes, attribute -> attr.getName().equals(attribute.getName()));
                if (srcPos >= 0 && attr.getGeneratedValue() != null) {
                    // Generated columns are computed by PostgreSQL and cannot be referenced in COPY.
                    srcPos = -1;
                }
                mappings[i] = new AttrMapping(attr, valueHandler, srcPos);
                if (srcPos >= 0) {
                    copyColumns.add(attr);
                }
            }
            copyColumnList = buildCopyColumnList(copyColumns, session.getDataSource());
        } catch (Exception e) {
            throw new DBCException("Can't instantiate CopyManager", e);
        }
        return this;
    }

    @Override
    public void addRow(@NotNull DBCSession session, @NotNull Object[] attributeValues) throws DBCException {
        StringBuilder line = new StringBuilder();
        boolean hasCell = false;
        for (AttrMapping mapping : mappings) {
            if (mapping.srcPos >= 0) {
                if (hasCell) {
                    line.append(",");
                }
                Object srcValue = attributeValues[mapping.srcPos];
                if (!DBUtils.isNullValue(srcValue)) {
                    if (srcValue instanceof Number number) {
                        line.append(convertNumberValueToCell(number, mapping.tableAttr.getTypeID()));
                    } else {
                        String strValue = mapping.valueHandler.getValueDisplayString(
                            mapping.tableAttr, srcValue, DBDDisplayFormat.NATIVE);
                        strValue = convertStringValueToCell(strValue);
                        line.append(strValue);
                    }
                }
                hasCell = true;
            }
        }
        line.append("\n");
        try {
            csvWriter.write(line.toString());
        } catch (IOException e) {
            throw new DBCException("Error writing CSV line", e);
        }
    }

    @NotNull
    static String convertNumberValueToCell(@NotNull Number value, int targetType) {
        if (targetType != Types.SMALLINT && targetType != Types.INTEGER && targetType != Types.BIGINT) {
            return value.toString();
        }
        if (value instanceof BigDecimal decimal) {
            try {
                return Long.toString(decimal.longValueExact());
            } catch (ArithmeticException ignored) {
                // Let COPY reject fractional or out-of-range values without truncating them.
            }
        } else if (value instanceof Double || value instanceof Float) {
            double number = value.doubleValue();
            // The upper bound is exclusive: converting Long.MAX_VALUE to double rounds it to 2^63.
            if (number >= -0x1.0p63 && number < 0x1.0p63 && number == Math.rint(number)) {
                return Long.toString((long) number);
            }
        }
        return value.toString();
    }

    @NotNull
    static String convertStringValueToCell(@NotNull String strValue) {
        // COPY uses backslash as ESCAPE: escape existing backslashes before adding escaped quotes.
        return '"' +
            strValue.replace("\\", "\\\\").replace("\"", "\\\"") +
            '"';
    }

    @NotNull
    static String buildCopyColumnList(
        @NotNull List<? extends DBSAttributeBase> columns,
        @NotNull DBPDataSource dataSource
    ) {
        StringBuilder columnList = new StringBuilder();
        for (DBSAttributeBase column : columns) {
            if (!columnList.isEmpty()) {
                columnList.append(", ");
            }
            columnList.append(DBUtils.getQuotedIdentifier(dataSource, column.getName()));
        }
        return columnList.toString();
    }

    @Override
    public void flushRows(@NotNull DBCSession session) throws DBCException {
        try {
            csvWriter.flush();
        } catch (IOException e) {
            throw new DBCException("Error saving CSV data", e);
        }
    }

    @Override
    public void finishBulkLoad(@NotNull DBCSession session) throws DBCException {
        try {
            csvWriter.flush();
            csvWriter.close();
        } catch (IOException e) {
            log.debug(e);
        }
        csvWriter = null;

        String tableFQN = table.getFullyQualifiedName(DBPEvaluationContext.DML);

        session.getProgressMonitor().subTask("Copy into " + tableFQN);

        String queryText = "COPY " + tableFQN
            + (CommonUtils.isEmpty(copyColumnList) ? "" : " (" + copyColumnList + ")")
            + " FROM STDIN (FORMAT CSV, ESCAPE E'\\\\')";

        try {
            Object rowCount;
            try (Reader csvReader = Files.newBufferedReader(csvFile, StandardCharsets.UTF_8)) {
                rowCount = copyInMethod.invoke(copyManager, queryText, csvReader, copyBufferSize);
            }

            // Commit changes
            DBCTransactionManager txnManager = DBUtils.getTransactionManager(session.getExecutionContext());
            if (txnManager != null && !txnManager.isAutoCommit()) {
                session.getProgressMonitor().subTask("Commit COPY");
                txnManager.commit(session);
            }

            log.debug("CSV has been imported (" + rowCount + ")");
        } catch (Throwable e) {
            if (e instanceof InvocationTargetException) {
                e = ((InvocationTargetException) e).getTargetException();
            }
            throw new DBCException("Error copying dataset on remote server", e);
        }
    }

    @Override

    public void close() {
        if (csvFile != null && Files.exists(csvFile)) {
            try {
                Files.delete(csvFile);
            } catch (IOException e) {
                log.debug("Error deleting CSV file " + csvFile, e);
                csvFile.toFile().deleteOnExit();
            }
        }
    }
}
