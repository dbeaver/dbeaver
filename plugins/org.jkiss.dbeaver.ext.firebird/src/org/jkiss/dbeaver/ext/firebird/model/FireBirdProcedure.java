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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBDatabaseException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.*;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectWithScript;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameterKind;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

public class FireBirdProcedure extends GenericProcedure implements DBSObjectWithScript {

    private static final int LEGACY_PROCEDURE_TYPE = 0;
    private static final int EXECUTABLE_PROCEDURE_TYPE = 2;

    private volatile AtomicReference<ProcedureParameters> parameterCache = new AtomicReference<>();

    @Override
    public GenericCatalog getCatalog() {
        return super.getCatalog();
    }

    @Override
    public GenericSchema getSchema() {
        return super.getSchema();
    }

    @Override
    public GenericPackage getPackage() {
        return super.getPackage();
    }

    public FireBirdProcedure(GenericStructContainer container, String procedureName, String specificName, String description, DBSProcedureType procedureType, GenericFunctionResultType functionResultType) {
        super(container, procedureName, specificName, description, procedureType, functionResultType);
    }

    @NotNull
    @Override
    @Property(hidden = true, editable = true, updatable = true)
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        return super.getObjectDefinitionText(monitor, options);
    }

    @NotNull
    @Override
    public Collection<GenericProcedureParameter> getParameters(@NotNull DBRProgressMonitor monitor) throws DBException {
        AtomicReference<ProcedureParameters> cache = parameterCache;
        ProcedureParameters cached = cache.get();
        if (cached != null) {
            return cached;
        }
        ProcedureParameters loaded = readParameters(monitor);
        return CommonUtils.notNull(cache.compareAndExchange(null, loaded), loaded);
    }

    @Nullable
    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        // in-flight loads can only populate the previous cache
        parameterCache = new AtomicReference<>();
        return super.refreshObject(monitor);
    }

    @Override
    public void loadProcedureColumns(@NotNull DBRProgressMonitor monitor) throws DBException {
        AtomicReference<ProcedureParameters> cache = parameterCache;
        cache.set(readParameters(monitor));
    }

    @NotNull
    ProcedureParameters readParameters(@NotNull DBRProgressMonitor monitor) throws DBException {
        List<GenericProcedureParameter> parameters = new ArrayList<>();
        boolean executableProcedure = false;
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Load procedure columns")) {
            String sql;
            boolean isProcedure = getProcedureType() == DBSProcedureType.PROCEDURE;
            boolean versionAtLeast3 = getDataSource().isServerVersionAtLeast(3, 0);
            if (!isProcedure && versionAtLeast3) {
                sql = "SELECT\n" +
                        "COALESCE(FUNA.RDB$ARGUMENT_NAME, 'PARAM_' || FUNA.RDB$ARGUMENT_POSITION) AS COLUMN_NAME,\n" +
                        "COALESCE(F.RDB$FIELD_TYPE, FUNA.RDB$FIELD_TYPE) AS DATA_TYPE,\n" +
                        "COALESCE(F.RDB$FIELD_SUB_TYPE, FUNA.RDB$FIELD_SUB_TYPE) AS FIELD_SUB_TYPE,\n" +
                        "COALESCE(F.RDB$FIELD_PRECISION, FUNA.RDB$FIELD_PRECISION) AS \"PRECISION\",\n" +
                        "COALESCE(F.RDB$FIELD_SCALE, FUNA.RDB$FIELD_SCALE) AS \"SCALE\",\n" +
                        "COALESCE(F.RDB$FIELD_LENGTH, FUNA.RDB$FIELD_LENGTH) AS \"LENGTH\",\n" +
                        "COALESCE(F.RDB$CHARACTER_LENGTH, FUNA.RDB$CHARACTER_LENGTH) AS CHAR_LEN,\n" +
                        "COALESCE(FUNA.RDB$DEFAULT_SOURCE, F.RDB$DEFAULT_SOURCE) AS DEFAULT_VALUE,\n" +
                        "COALESCE(F.RDB$CHARACTER_SET_ID, FUNA.RDB$CHARACTER_SET_ID) AS CHARACTER_SET_ID,\n" +
                        "COALESCE(FUNA.RDB$FIELD_NAME, F.RDB$FIELD_NAME) AS FIELD_NAME,\n" +
                        "FUNA.RDB$RELATION_NAME AS RELATION_NAME,\n" +
                        "CASE\n" +
                        "   WHEN FUN.RDB$RETURN_ARGUMENT = FUNA.RDB$ARGUMENT_POSITION THEN 0\n" +
                        "   ELSE FUNA.RDB$ARGUMENT_POSITION\n" +
                        "END AS ORDINAL_POSITION,\n" +
                        "CASE\n" +
                        "   WHEN COALESCE(F.RDB$NULL_FLAG, FUNA.RDB$NULL_FLAG) = 1 THEN TRUE\n" +
                        "   ELSE FALSE\n" +
                        "END AS NOT_NULL\n" +
                        "FROM\n" +
                        "   RDB$FUNCTIONS FUN\n" +
                        "INNER JOIN RDB$FUNCTION_ARGUMENTS FUNA ON\n" +
                        "   FUNA.RDB$FUNCTION_NAME = FUN.RDB$FUNCTION_NAME\n" +
                        "   AND FUNA.RDB$PACKAGE_NAME IS NOT DISTINCT\n" +
                        "FROM\n" +
                        "   FUN.RDB$PACKAGE_NAME\n" +
                        "LEFT JOIN RDB$FIELDS F ON\n" +
                        "   F.RDB$FIELD_NAME = FUNA.RDB$FIELD_SOURCE\n" +
                        "WHERE\n" +
                        "   FUN.RDB$FUNCTION_NAME=?";
            } else {
                sql = "SELECT\n" +
                        "CAST(PP.RDB$PARAMETER_NAME AS varchar(63)) AS COLUMN_NAME,\n" +
                        "PP.RDB$PARAMETER_TYPE AS COLUMN_TYPE,\n" +
                        "F.RDB$FIELD_TYPE AS DATA_TYPE,\n" +
                        "F.RDB$FIELD_SUB_TYPE AS FIELD_SUB_TYPE,\n" +
                        "F.RDB$FIELD_PRECISION AS \"PRECISION\",\n" +
                        "F.RDB$FIELD_SCALE AS \"SCALE\",\n" +
                        "F.RDB$FIELD_LENGTH AS \"LENGTH\",\n" +
                        "PP.RDB$NULL_FLAG AS NOT_NULL,\n" +
                        "PP.RDB$DESCRIPTION AS REMARKS,\n" +
                        "F.RDB$CHARACTER_LENGTH AS CHAR_LEN,\n" +
                        "PP.RDB$PARAMETER_NUMBER + 1 AS ORDINAL_POSITION,\n" +
                        "F.RDB$CHARACTER_SET_ID,\n" +
                        "P.RDB$PROCEDURE_TYPE,\n" +
                        "P.RDB$PROCEDURE_OUTPUTS,\n" +
                        "COALESCE(PP.RDB$DEFAULT_SOURCE, F.RDB$DEFAULT_SOURCE) AS DEFAULT_VALUE\n" +
                        (versionAtLeast3 ? ",PP.RDB$FIELD_NAME AS FIELD_NAME,\nPP.RDB$RELATION_NAME AS RELATION_NAME\n" : "") +
                        "FROM\n" +
                        "   RDB$PROCEDURES P\n" +
                        "LEFT JOIN RDB$PROCEDURE_PARAMETERS PP ON PP.RDB$PROCEDURE_NAME = P.RDB$PROCEDURE_NAME\n" +
                        (versionAtLeast3 ? "   AND PP.RDB$PACKAGE_NAME IS NOT DISTINCT FROM P.RDB$PACKAGE_NAME\n" : "") +
                        "LEFT JOIN RDB$FIELDS F ON F.RDB$FIELD_NAME = PP.RDB$FIELD_SOURCE\n" +
                        "WHERE P.RDB$PROCEDURE_NAME = ?\n" +
                        (versionAtLeast3 ? "   AND P.RDB$PACKAGE_NAME IS NOT DISTINCT FROM ?\n" : "") +
                        "ORDER BY\n" +
                        "   PP.RDB$PARAMETER_NUMBER";
            }
            try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
                dbStat.setString(1, getName());
                if (isProcedure && versionAtLeast3) {
                    GenericPackage procedurePackage = getPackage();
                    dbStat.setString(2, procedurePackage == null ? null : procedurePackage.getName());
                }
                try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                    while (dbResult.next()) {
                        if (isProcedure) {
                            // JDBC maps a null type to zero, which also denotes a legacy procedure
                            int procedureType = dbResult.getInt("RDB$PROCEDURE_TYPE");
                            executableProcedure = procedureType == EXECUTABLE_PROCEDURE_TYPE
                                || (procedureType == LEGACY_PROCEDURE_TYPE && dbResult.getInt("RDB$PROCEDURE_OUTPUTS") == 0);
                        }
                        String parameterName = JDBCUtils.safeGetStringTrimmed(dbResult, JDBCConstants.COLUMN_NAME);
                        if (parameterName == null) {
                            continue;
                        }
                        int dataType = JDBCUtils.safeGetInt(dbResult, JDBCConstants.DATA_TYPE);
                        int subType = JDBCUtils.safeGetInt(dbResult, "FIELD_SUB_TYPE");
                        FireBirdFieldType fieldDT = FireBirdFieldType.getById(dataType, subType);

                        String typeName = "";
                        if (fieldDT != null) {
                            typeName = fieldDT.getName();
                        }

                        int columnSize;
                        if ((fieldDT == FireBirdFieldType.CHAR || fieldDT == FireBirdFieldType.VARCHAR) && isProcedure) {
                            columnSize = JDBCUtils.safeGetInt(dbResult, "CHAR_LEN");
                        } else {
                            columnSize = JDBCUtils.safeGetInt(dbResult, JDBCConstants.LENGTH);
                        }

                        boolean notNull = JDBCUtils.safeGetBoolean(dbResult, "NOT_NULL");
                        int scale = Math.abs(JDBCUtils.safeGetInt(dbResult, JDBCConstants.SCALE)); // For some reason, FireBird returns the negative value in the scale field.
                        int precision = JDBCUtils.safeGetInt(dbResult, JDBCConstants.PRECISION);
                        String remarks = JDBCUtils.safeGetStringTrimmed(dbResult, JDBCConstants.REMARKS);
                        int position = JDBCUtils.safeGetInt(dbResult, JDBCConstants.ORDINAL_POSITION);

                        String defaultValue = JDBCUtils.safeGetStringTrimmed(dbResult, "DEFAULT_VALUE");
                        String fieldName = null;
                        String relationName = null;
                        if (versionAtLeast3) {
                            fieldName = JDBCUtils.safeGetStringTrimmed(dbResult, "FIELD_NAME");
                            relationName = JDBCUtils.safeGetStringTrimmed(dbResult, "RELATION_NAME");
                        }

                        DBSProcedureParameterKind parameterType;
                        if (isProcedure) {
                            int paramTypeNum = JDBCUtils.safeGetInt(dbResult, JDBCConstants.COLUMN_TYPE);
                            switch (paramTypeNum) {
                                case 0:
                                    parameterType = DBSProcedureParameterKind.IN;
                                    break;
                                case 1:
                                    parameterType = DBSProcedureParameterKind.OUT;
                                    break;
                                default:
                                    parameterType = DBSProcedureParameterKind.UNKNOWN;
                                    break;
                            }
                        } else {
                            if (position == 0) { // Firebird functions don't have parameter type field in system table and they don't have parameter types. But they have RDB$RETURN_ARGUMENT, which sets the value 0 for position field
                                parameterType = DBSProcedureParameterKind.RETURN;
                            } else {
                                parameterType = DBSProcedureParameterKind.IN;
                            }
                        }
                        FireBirdProcedureParameter parameter = new FireBirdProcedureParameter(
                                this,
                                parameterName,
                                typeName,
                                dataType,
                                position,
                                columnSize,
                                scale,
                                precision,
                                notNull,
                                remarks,
                                parameterType,
                                defaultValue,
                                fieldName,
                                relationName);
                        parameters.add(parameter);
                    }
                }
            }
        } catch (SQLException e) {
            throw new DBDatabaseException(e, getDataSource());
        }
        return new ProcedureParameters(parameters, executableProcedure);
    }

    @Override
    public void setObjectDefinitionText(String source) {
        setSource(source);
    }

    /**
     * Objects this procedure or function depends on, from RDB$DEPENDENCIES
     */
    @NotNull
    public List<FireBirdDependency> getDependencies(@NotNull DBRProgressMonitor monitor) throws DBException {
        return FireBirdDependency.readDependencies(monitor, this, getRoutineDependencyTypes(), false);
    }

    /**
     * Objects that use this procedure or function, from RDB$DEPENDENCIES
     */
    @NotNull
    public List<FireBirdDependency> getDependents(@NotNull DBRProgressMonitor monitor) throws DBException {
        return FireBirdDependency.readDependencies(monitor, this, getRoutineDependencyTypes(), true);
    }

    @NotNull
    private int[] getRoutineDependencyTypes() {
        return new int[] {
            getProcedureType() == DBSProcedureType.FUNCTION ? FireBirdDependency.TYPE_FUNCTION : FireBirdDependency.TYPE_PROCEDURE
        };
    }

    static final class ProcedureParameters extends AbstractList<GenericProcedureParameter> {
        private final List<GenericProcedureParameter> parameters;
        private final boolean executable;

        ProcedureParameters(@NotNull List<GenericProcedureParameter> parameters, boolean executable) {
            this.parameters = List.copyOf(parameters);
            this.executable = executable;
        }

        boolean isExecutable() {
            return executable;
        }

        @NotNull
        @Override
        public GenericProcedureParameter get(int index) {
            return parameters.get(index);
        }

        @Override
        public int size() {
            return parameters.size();
        }
    }
}
