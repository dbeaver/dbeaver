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
import org.jkiss.dbeaver.model.data.DBDCollection;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCLogicalOperator;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.data.JDBCCollection;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCArrayValueHandler;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;

import java.sql.SQLException;
import java.sql.Types;

/**
 * Value handler for Oracle VECTOR columns (Oracle Database 23ai and newer).
 * <p>
 * Reading relies on the {@code oracle.jdbc.vectorDefaultGetObjectType=double[]} driver
 * property: {@link java.sql.ResultSet#getObject(int)} then returns a primitive array
 * which {@link JDBCArrayValueHandler} wraps into a {@link JDBCCollection} that is rendered
 * and explorable in the results grid and value panel.
 * <p>
 * Writing converts the elements back into a primitive array and passes it together with
 * the vector type code (see {@link OracleConstants#DATA_TYPE_VECTOR} and friends, matching
 * {@code oracle.jdbc.OracleTypes.VECTOR*}) through
 * {@link java.sql.PreparedStatement#setObject(int, Object, int)}.
 */
public class OracleVectorValueHandler extends JDBCArrayValueHandler {

    public static final OracleVectorValueHandler INSTANCE = new OracleVectorValueHandler();

    private static final DBCLogicalOperator[] SUPPORTED_OPERATORS = {
        DBCLogicalOperator.IS_NULL,
        DBCLogicalOperator.IS_NOT_NULL
    };

    @Override
    protected void bindParameter(
        @NotNull JDBCSession session,
        @NotNull JDBCPreparedStatement statement,
        @NotNull DBSTypedObject paramType,
        int paramIndex,
        @Nullable Object value
    ) throws DBCException, SQLException {
        if (value == null) {
            statement.setNull(paramIndex, Types.ARRAY);
            return;
        }
        if (!(value instanceof DBDCollection collection)) {
            throw new DBCException("Array parameter type '" + value.getClass().getName() + "' not supported");
        }
        if (collection.isNull()) {
            statement.setNull(paramIndex, Types.ARRAY);
            return;
        }
        statement.setObject(paramIndex, toVectorValues(collection), resolveVectorTypeCode(paramType));
    }

    @NotNull
    @Override
    public DBCLogicalOperator[] getSupportedOperators(@NotNull DBSTypedObject attribute) {
        return SUPPORTED_OPERATORS;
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
            default:
                throw new DBCException("Unsupported VECTOR element type '" + collection.getComponentType().getName() + "'");
        }
    }

    @NotNull
    private Number toNumber(@NotNull DBDCollection collection, int index) throws DBCException {
        final Object element = collection.get(index);
        if (element == null) {
            throw new DBCException("NULL elements are not allowed in VECTOR");
        }
        if (element instanceof Number number) {
            return number;
        }
        throw new DBCException("Unsupported VECTOR element '" + element.getClass().getName() + "'");
    }

    private int resolveVectorTypeCode(@NotNull DBSTypedObject paramType) {
        switch (paramType.getTypeID()) {
            case OracleConstants.DATA_TYPE_VECTOR:
            case OracleConstants.DATA_TYPE_VECTOR_INT8:
            case OracleConstants.DATA_TYPE_VECTOR_FLOAT32:
            case OracleConstants.DATA_TYPE_VECTOR_FLOAT64:
            case OracleConstants.DATA_TYPE_VECTOR_BINARY:
                return paramType.getTypeID();
            default:
                return OracleConstants.DATA_TYPE_VECTOR;
        }
    }
}
