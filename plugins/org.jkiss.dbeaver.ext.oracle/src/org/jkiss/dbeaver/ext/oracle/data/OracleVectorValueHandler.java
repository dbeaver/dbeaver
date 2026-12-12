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
package org.jkiss.dbeaver.ext.oracle.data;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.oracle.model.OracleConstants;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDCollection;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCLogicalOperator;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.data.JDBCCollection;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCArrayValueHandler;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;

import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

/**
 * Value handler for Oracle VECTOR columns (23ai and newer).
 * Reads rely on the oracle.jdbc.vectorDefaultGetObjectType=double[] driver property, so
 * ResultSet.getObject returns a primitive array which gets wrapped in a JDBCCollection.
 * VECTOR_BINARY is read as text instead (the driver can't convert it) and VECTOR_FLOAT32
 * as float[]. Otherwise, 0.1 would show up as 0.10000000149011612.
 * Writes convert the elements back to a primitive array and bind it with the vector type
 * code (OracleConstants.DATA_TYPE_VECTOR*, matching oracle.jdbc.OracleTypes.VECTOR*) via
 * PreparedStatement.setObject(int, Object, int).
 */
public class OracleVectorValueHandler extends JDBCArrayValueHandler {

    public static final OracleVectorValueHandler INSTANCE = new OracleVectorValueHandler();

    private static final DBCLogicalOperator[] SUPPORTED_OPERATORS = {
        DBCLogicalOperator.IS_NULL,
        DBCLogicalOperator.IS_NOT_NULL
    };

    // same 2000-char limit as OracleCLOBValueHandler
    private static final int MAX_LITERAL_PART_SIZE = 2000;

    @Override
    protected void bindParameter(
        @NotNull JDBCSession session,
        @NotNull JDBCPreparedStatement statement,
        @NotNull DBSTypedObject paramType,
        int paramIndex,
        @Nullable Object value
    ) throws DBCException, SQLException {
        if (value == null) {
            statement.setNull(paramIndex, resolveVectorTypeCode(paramType));
            return;
        }
        if (!(value instanceof DBDCollection collection)) {
            throw new DBCException("Array parameter type '" + value.getClass().getName() + "' not supported");
        }
        if (collection.isNull()) {
            statement.setNull(paramIndex, resolveVectorTypeCode(paramType));
            return;
        }
        if (paramType.getTypeID() == OracleConstants.DATA_TYPE_VECTOR_BINARY) {
            // The driver cannot convert double[] to VECTOR_BINARY (ORA-17004)
            throw new DBCException("Editing VECTOR_BINARY columns is not supported");
        }
        statement.setObject(paramIndex, toVectorValues(collection), resolveVectorTypeCode(paramType));
    }

    @NotNull
    @Override
    public DBCLogicalOperator[] getSupportedOperators(@NotNull DBSTypedObject attribute) {
        return SUPPORTED_OPERATORS;
    }

    @Override
    protected Object fetchColumnValue(
        @NotNull DBCSession session,
        @NotNull JDBCResultSet resultSet,
        @NotNull DBSTypedObject type,
        int index
    ) throws DBCException, SQLException {
        // The driver cannot convert VECTOR_BINARY to double[], so we want to read it as text instead as a happy medium.
        if (type.getTypeID() == OracleConstants.DATA_TYPE_VECTOR_BINARY) {
            return JDBCCollection.makeCollectionFromString((JDBCSession) session, resultSet.getString(index));
        }
        // Read FLOAT32 vectors as float[] so that displaying them does not show up with any unnecessary double pollution.
        if (type.getTypeID() == OracleConstants.DATA_TYPE_VECTOR_FLOAT32) {
            try {
                return JDBCCollection.makeCollectionFromJavaArray((JDBCSession) session, resultSet.getObject(index, float[].class));
            } catch (SQLException e) {
                // Fall back to the default conversion below if anything does not match here
            }
        }

        try {
            return super.fetchColumnValue(session, resultSet, type, index);
        } catch (SQLException e) {
            if (e.getErrorCode() == 17004) {
                // driver refuses the conversion (binary reported as plain VECTOR), read as text
                return JDBCCollection.makeCollectionFromString((JDBCSession) session, resultSet.getString(index));
            }
            throw e;
        }
    }

    private Object toVectorValues(@NotNull DBDCollection collection) throws DBCException {
        final int size = collection.size();
        switch (collection.getComponentType().getTypeID()) {
            case Types.REAL: {
                final float[] values = new float[size];
                for (int i = 0; i < size; i++) {
                    values[i] = toNumber(collection, i).floatValue();
                }
                return values;
            }
            case Types.DOUBLE:
            case Types.FLOAT: {
                final double[] values = new double[size];
                for (int i = 0; i < size; i++) {
                    values[i] = toNumber(collection, i).doubleValue();
                }
                return values;
            }
            case Types.INTEGER:
            case Types.BIGINT:
            case Types.SMALLINT:
            case Types.TINYINT: {
                final int[] values = new int[size];
                for (int i = 0; i < size; i++) {
                    values[i] = toNumber(collection, i).intValue();
                }
                return values;
            }
            case Types.BINARY:
            case Types.VARBINARY: {
                final byte[] values = new byte[size];
                for (int i = 0; i < size; i++) {
                    values[i] = (byte) toNumber(collection, i).intValue();
                }
                return values;
            }
            case Types.VARCHAR:
            case Types.NVARCHAR:
            case Types.LONGVARCHAR:
            case Types.CHAR: {
                // Collections created from text (e.g. the collection editor) have string components
                final double[] values = new double[size];
                for (int i = 0; i < size; i++) {
                    values[i] = toNumber(collection, i).doubleValue();
                }
                return values;
            }
            default:
                throw new DBCException("Unsupported VECTOR element type '" + collection.getComponentType().getName() + "'");
        }
    }

    @NotNull
    private Number toNumber(@NotNull DBDCollection collection, int index) throws DBCException {
        final Object element = collection.get(index);
        switch (element) {
            case null -> throw new DBCException("NULL elements are not allowed in VECTOR");
            case Number number -> {
                return number;
            }
            case String string -> {
                try {
                    final double value = Double.parseDouble(string.trim());
                    if (!Double.isFinite(value)) {
                        throw new DBCException("Invalid VECTOR element '" + string + "'");
                    }
                    return value;
                } catch (NumberFormatException e) {
                    throw new DBCException("Invalid VECTOR element '" + string + "'", e);
                }
            }
            default -> {
            }
        }
        throw new DBCException("Unsupported VECTOR element '" + element.getClass().getName() + "'");
    }

    private int resolveVectorTypeCode(@NotNull DBSTypedObject paramType) {
        return switch (paramType.getTypeID()) {
            case OracleConstants.DATA_TYPE_VECTOR, OracleConstants.DATA_TYPE_VECTOR_INT8,
                 OracleConstants.DATA_TYPE_VECTOR_FLOAT32, OracleConstants.DATA_TYPE_VECTOR_FLOAT64,
                 OracleConstants.DATA_TYPE_VECTOR_BINARY -> paramType.getTypeID();
            default -> OracleConstants.DATA_TYPE_VECTOR;
        };
    }

    @Override
    public String getValueDisplayString(DBSTypedObject column, Object value, DBDDisplayFormat format) {
        if (value instanceof JDBCCollection collection) {
            if (collection.isNull()) {
                return super.getValueDisplayString(column, value, format);
            }
            String vectorText = collection.makeArrayString('[', ']');
            if (format != DBDDisplayFormat.NATIVE) {
                return vectorText;
            }
            String vectorFormat = column.getTypeID() == OracleConstants.DATA_TYPE_VECTOR_BINARY ? "BINARY" : "FLOAT64";
            return "TO_VECTOR(" + toVectorLiteral(vectorText) + ", *, " + vectorFormat + ")";
        }
        return super.getValueDisplayString(column, value, format);
    }

    /**
     * Wraps the vector text as a SQL string literal. When it comes to long text, it is split into TO_CLOB parts to stay
     * under the 4000-character literal limit (ORA-01704), like OracleCLOBValueHandler does.
     */
    @NotNull
    private static String toVectorLiteral(@NotNull String vectorText) {
        StringBuilder literal = new StringBuilder(vectorText.length() + 16);
        for (int offset = 0; offset < vectorText.length(); offset += MAX_LITERAL_PART_SIZE) {
            String part = vectorText.substring(offset, Math.min(vectorText.length(), offset + MAX_LITERAL_PART_SIZE));
            if (offset > 0) {
                literal.append("||");
            }
            if (vectorText.length() <= MAX_LITERAL_PART_SIZE) {
                literal.append('\'').append(part.replace("'", "''")).append('\'');
            } else {
                literal.append("TO_CLOB('").append(part.replace("'", "''")).append("')");
            }
        }
        return literal.toString();
    }

    @Override
    public Object getValueFromObject(DBCSession session, DBSTypedObject type, Object object, boolean copy, boolean validateValue) throws DBCException {
        if (object instanceof String string) {
            if (string.trim().isEmpty()) {
                return super.getValueFromObject(session, type, null, copy, validateValue);
            }
            double[] vector = parseVectorString(string);
            return JDBCCollection.makeCollectionFromJavaArray((JDBCSession) session, vector);
        }
        return super.getValueFromObject(session, type, object, copy, validateValue);
    }

    @NotNull
    private double[] parseVectorString(@NotNull String value) throws DBCException {
        List<String> items = DBUtils.convertArrayStringToList(value.trim());
        double[] vector = new double[items.size()];
        for (int i = 0; i < items.size(); i++) {
            String item = items.get(i);
            try {
                vector[i] = Double.parseDouble(item.trim());
            } catch (NumberFormatException e) {
                throw new DBCException("Invalid VECTOR literal: " + value, e);
            }
            if (!Double.isFinite(vector[i])) {
                throw new DBCException("Invalid VECTOR literal: " + value);
            }
        }
        return vector;
    }
}
