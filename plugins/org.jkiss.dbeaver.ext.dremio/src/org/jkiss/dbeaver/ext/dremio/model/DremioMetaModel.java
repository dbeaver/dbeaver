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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.dremio.DremioConstants;
import org.jkiss.dbeaver.ext.generic.model.GenericCatalog;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericSchema;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericUtils;
import org.jkiss.dbeaver.ext.generic.model.GenericView;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaObject;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.data.DBDValueHandlerProvider;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCDateTimeValueHandler;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Dremio metadata model.
 * Organizes Dremio's flat dot-separated schemas into a hierarchical folder tree and
 * resolves table, column, and view metadata using the full underlying Dremio schema path.
 */
public class DremioMetaModel extends GenericMetaModel implements DBDValueHandlerProvider {

    private static final Log log = Log.getLog(DremioMetaModel.class);
    private static final String DDL_UNAVAILABLE = "-- View definition not available";
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    @Nullable
    @Override
    public DBDValueHandler getValueHandler(
        @NotNull DBPDataSource dataSource,
        @NotNull DBDFormatSettings preferences,
        @NotNull DBSTypedObject typedObject
    ) {
        if (typedObject.getTypeID() != Types.TIMESTAMP) {
            return null;
        }
        return new JDBCDateTimeValueHandler(preferences) {
            @Nullable
            @Override
            public Object fetchValueObject(
                @NotNull DBCSession session,
                @NotNull DBCResultSet resultSet,
                @NotNull DBSTypedObject type,
                int index
            ) throws DBCException {
                if (!(resultSet instanceof JDBCResultSet rows) || formatSettings.isUseNativeDateTimeFormat()) {
                    return super.fetchValueObject(session, resultSet, type, index);
                }
                try {
                    // Flight's getObject applies the client offset to Dremio's zone-less timestamps.
                    return rows.getTimestamp(index + 1, Calendar.getInstance(UTC));
                } catch (SQLException e) {
                    throw new DBCException(e, session.getExecutionContext());
                }
            }
        };
    }

    @NotNull
    @Override
    public GenericDataSource createDataSourceImpl(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSourceContainer container
    ) throws DBException {
        return new DremioDataSource(monitor, container, this);
    }

    @Nullable
    @Override
    public List<GenericSchema> loadSchemas(
        @NotNull JDBCSession session,
        @NotNull GenericDataSource dataSource,
        @Nullable GenericCatalog catalog
    ) throws DBException {
        List<GenericSchema> flatSchemas = super.loadSchemas(session, dataSource, catalog);
        if (flatSchemas == null || flatSchemas.isEmpty()) {
            if (dataSource instanceof DremioDataSource dremioDataSource) {
                dremioDataSource.setRawSchemaIndex(Map.of());
            }
            return flatSchemas;
        }

        List<String> rawNames = new ArrayList<>(flatSchemas.size());
        for (GenericSchema schema : flatSchemas) {
            if (!DBUtils.isVirtualObject(schema) && !CommonUtils.isEmpty(schema.getName())) {
                rawNames.add(schema.getName());
            }
        }

        Map<String, DremioSchema> flatIndex = new HashMap<>();
        List<GenericSchema> tree = DremioSchemaTreeBuilder.buildTree(dataSource, catalog, rawNames, flatIndex);
        if (dataSource instanceof DremioDataSource dremioDataSource) {
            dremioDataSource.setRawSchemaIndex(flatIndex);
        }
        return tree;
    }

    @Override
    public JDBCStatement prepareTableLoadStatement(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @Nullable GenericTableBase object,
        @Nullable String objectName
    ) throws SQLException {
        String tableNamePattern;
        if (object == null && objectName == null) {
            DBSObjectFilter tableFilters = session.getDataSource().getContainer().getObjectFilter(
                GenericTable.class,
                owner,
                false
            );
            if (tableFilters != null && tableFilters.hasSingleMask()) {
                tableNamePattern = tableFilters.getSingleMask();
                if (!CommonUtils.isEmpty(tableNamePattern)) {
                    tableNamePattern = SQLUtils.makeSQLLike(tableNamePattern);
                }
            } else {
                tableNamePattern = owner.getDataSource().getAllObjectsPattern();
            }
        } else {
            tableNamePattern = JDBCUtils.escapeWildCards(session, object != null ? object.getName() : objectName);
        }

        return session.getMetaData().getTables(
            owner.getCatalog() == null ? null : owner.getCatalog().getName(),
            resolveJdbcSchemaPattern(session, owner),
            tableNamePattern,
            null
        ).getSourceStatement();
    }

    @Override
    public JDBCStatement prepareTableColumnLoadStatement(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @Nullable GenericTableBase forTable
    ) throws SQLException {
        return session.getMetaData().getColumns(
            owner.getCatalog() == null ? null : owner.getCatalog().getName(),
            resolveJdbcSchemaPattern(session, owner),
            forTable == null
                ? owner.getDataSource().getAllObjectsPattern()
                : JDBCUtils.escapeWildCards(session, forTable.getName()),
            owner.getDataSource().getAllObjectsPattern()
        ).getSourceStatement();
    }

    @Override
    public GenericTableBase createTableImpl(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner,
        @NotNull GenericMetaObject tableObject,
        @NotNull JDBCResultSet dbResult
    ) {
        // Guard against drivers that do not escape '_' wildcards in schemaPattern
        if (owner instanceof DremioSchema dremioSchema && dremioSchema.getRawSchemaName() != null) {
            String tableSchema = GenericUtils.safeGetStringTrimmed(tableObject, dbResult, JDBCConstants.TABLE_SCHEM);
            if (!CommonUtils.isEmpty(tableSchema) && !tableSchema.equals(dremioSchema.getRawSchemaName())) {
                return null;
            }
        }
        return super.createTableImpl(session, owner, tableObject, dbResult);
    }

    @NotNull
    @Override
    public GenericTableBase createTableOrViewImpl(
        @NotNull GenericStructContainer container,
        @Nullable String tableName,
        @Nullable String tableType,
        @Nullable JDBCResultSet dbResult
    ) {
        if (tableType != null && isView(tableType)) {
            return new DremioView(container, tableName, tableType, dbResult);
        }
        return new DremioTable(container, tableName, tableType, dbResult);
    }

    @Override
    public String getViewDDL(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericView sourceObject,
        @NotNull Map<String, Object> options
    ) throws DBException {
        GenericSchema schema = sourceObject.getSchema();
        String schemaName = schema instanceof DremioSchema dremioSchema
            ? dremioSchema.getRawSchemaName()
            : (schema == null ? null : schema.getName());
        if (CommonUtils.isEmpty(schemaName)) {
            return DDL_UNAVAILABLE;
        }

        String sql = "SELECT VIEW_DEFINITION FROM INFORMATION_SCHEMA.VIEWS "
            + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?";
        try (JDBCSession session = DBUtils.openMetaSession(monitor, sourceObject, "Read Dremio view definition")) {
            String definition = JDBCUtils.queryString(session, sql, schemaName, sourceObject.getName());
            if (CommonUtils.isEmpty(definition)) {
                return DDL_UNAVAILABLE;
            }
            return "CREATE OR REPLACE VIEW "
                + sourceObject.getFullyQualifiedName(DBPEvaluationContext.DDL)
                + " AS\n"
                + definition;
        } catch (SQLException e) {
            log.debug("Error reading Dremio view definition for " + sourceObject.getName(), e);
            return DDL_UNAVAILABLE;
        }
    }

    @Override
    public boolean isSystemSchema(GenericSchema schema) {
        if (schema instanceof DremioSchema dremioSchema) {
            return dremioSchema.isSystem();
        }
        return schema != null && DremioConstants.SYSTEM_SCHEMAS.contains(schema.getName().toUpperCase(Locale.ENGLISH));
    }

    @Override
    public boolean supportsViews(@NotNull GenericDataSource dataSource) {
        return true;
    }

    @Nullable
    static String resolveJdbcSchemaPattern(
        @NotNull JDBCSession session,
        @NotNull GenericStructContainer owner
    ) {
        GenericSchema schema = owner.getSchema();
        if (schema == null || DBUtils.isVirtualObject(schema)) {
            return null;
        }
        String rawName = schema instanceof DremioSchema dremioSchema
            ? dremioSchema.getRawSchemaName()
            : schema.getName();
        if (CommonUtils.isEmpty(rawName)) {
            return null;
        }
        return JDBCUtils.escapeWildCards(session, rawName);
    }
}
