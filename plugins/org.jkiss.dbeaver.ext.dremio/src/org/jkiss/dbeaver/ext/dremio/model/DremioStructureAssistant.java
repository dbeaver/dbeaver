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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericExecutionContext;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCStructureAssistant;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectReference;
import org.jkiss.dbeaver.model.impl.struct.DirectObjectReference;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectReference;
import org.jkiss.dbeaver.model.struct.DBSObjectType;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.List;

final class DremioStructureAssistant extends JDBCStructureAssistant<GenericExecutionContext> {
    private final DremioDataSource dataSource;

    DremioStructureAssistant(@NotNull DremioDataSource dataSource) {
        this.dataSource = dataSource;
    }

    @NotNull
    @Override
    protected DremioDataSource getDataSource() {
        return dataSource;
    }

    @NotNull
    @Override
    public DBSObjectType[] getSupportedObjectTypes() {
        return new DBSObjectType[]{RelationalObjectType.TYPE_TABLE, RelationalObjectType.TYPE_SCHEMA};
    }

    @NotNull
    @Override
    public DBSObjectType[] getAutoCompleteObjectTypes() {
        return getSupportedObjectTypes();
    }

    @NotNull
    @Override
    public DBSObjectType[] getHyperlinkObjectTypes() {
        return getSupportedObjectTypes();
    }

    @Override
    protected void findObjectsByMask(
        @NotNull GenericExecutionContext context,
        @NotNull JDBCSession session,
        @NotNull DBSObjectType objectType,
        @NotNull ObjectsSearchParams params,
        @NotNull List<DBSObjectReference> references
    ) throws SQLException {
        boolean tables = objectType == RelationalObjectType.TYPE_TABLE;
        if (!tables && objectType != RelationalObjectType.TYPE_SCHEMA) {
            return;
        }
        var parent = params.getParentObject() instanceof DremioSchema folder ? folder
            : params.isGlobalSearch() ? null : context.getDefaultSchema();
        if (tables && parent instanceof DremioSchema schema && !schema.isDirectSchema()) {
            return;
        }
        // JDBC expects the flat schema path, while the navigator exposes only the last folder as its name.
        String pattern = parent == null ? null : DremioMetaModel.resolveJdbcSchemaPattern(session, parent);
        try (JDBCResultSet rows = tables
            ? session.getMetaData().getTables(null, pattern, params.getMask(), null)
            : session.getMetaData().getSchemas(null, params.getMask())) {
            while (references.size() < params.getMaxResults() && !session.getProgressMonitor().isCanceled() && rows.next()) {
                if (!(dataSource.getSchema(rows.getString(JDBCConstants.TABLE_SCHEM)) instanceof DremioSchema schema)) {
                    continue;
                }
                if (!tables) {
                    references.add(new DirectObjectReference(schema.getParentObject(), objectType, schema) {
                        @NotNull
                        @Override
                        public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
                            return schema.getFullyQualifiedName(context);
                        }
                    });
                } else if (parent == null || parent == schema) {
                    String name = rows.getString(JDBCConstants.TABLE_NAME);
                    if (!CommonUtils.isEmpty(name)) {
                        references.add(tableReference(schema, name, rows));
                    }
                }
            }
        }
    }

    @NotNull
    private static DBSObjectReference tableReference(@NotNull DremioSchema schema, @NotNull String name, @NotNull JDBCResultSet rows) {
        String remarks = JDBCUtils.safeGetString(rows, JDBCConstants.REMARKS);
        return new AbstractObjectReference<>(name, schema, remarks, GenericTable.class, RelationalObjectType.TYPE_TABLE) {
            @NotNull
            @Override
            public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
                return schema.getQualifiedTableName(context, name);
            }

            @NotNull
            @Override
            public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                var table = schema.getTable(monitor, name);
                if (table == null) {
                    throw new DBException("Can't find table " + getFullyQualifiedName(DBPEvaluationContext.DML));
                }
                return table;
            }
        };
    }
}
