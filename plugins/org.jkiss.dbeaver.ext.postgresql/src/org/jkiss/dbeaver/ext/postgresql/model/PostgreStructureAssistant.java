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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBDatabaseException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.postgresql.PostgreUtils;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectReference;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * PostgreStructureAssistant
 */
public class PostgreStructureAssistant implements DBSStructureAssistant<PostgreExecutionContext> {
    private static final Log log = Log.getLog(PostgreStructureAssistant.class);

    private final PostgreDataSource dataSource;

    public PostgreStructureAssistant(@NotNull PostgreDataSource dataSource)
    {
        this.dataSource = dataSource;
    }

    @NotNull
    protected JDBCDataSource getDataSource()
    {
        return dataSource;
    }

    @NotNull
    @Override
    public DBSObjectType[] getSupportedObjectTypes() {
        return new DBSObjectType[] {
            RelationalObjectType.TYPE_TABLE,
            RelationalObjectType.TYPE_CONSTRAINT,
            RelationalObjectType.TYPE_PROCEDURE,
            RelationalObjectType.TYPE_TABLE_COLUMN,
            RelationalObjectType.TYPE_DATA_TYPE,
            RelationalObjectType.TYPE_TRIGGER,
            };
    }

    @NotNull
    @Override
    public DBSObjectType[] getHyperlinkObjectTypes() {
        return new DBSObjectType[] {
            RelationalObjectType.TYPE_TABLE,
            RelationalObjectType.TYPE_PROCEDURE
        };
    }

    @NotNull
    @Override
    public DBSObjectType[] getAutoCompleteObjectTypes() {
        return new DBSObjectType[] {
            RelationalObjectType.TYPE_TABLE,
            RelationalObjectType.TYPE_PROCEDURE,
        };
    }

    @NotNull
    @Override
    public DBSObjectType[] getSearchObjectTypes() {
        return new DBSObjectType[]{
            RelationalObjectType.TYPE_SCHEMA,
            RelationalObjectType.TYPE_TABLE,
            RelationalObjectType.TYPE_CONSTRAINT,
            RelationalObjectType.TYPE_PROCEDURE,
            RelationalObjectType.TYPE_TABLE_COLUMN,
            RelationalObjectType.TYPE_DATA_TYPE,
            RelationalObjectType.TYPE_TRIGGER,
        };
    }

    @NotNull
    @Override
    public List<DBSObjectReference> findObjectsByMask(
        @NotNull DBRProgressMonitor monitor,
        @NotNull PostgreExecutionContext executionContext,
        @NotNull ObjectsSearchParams params
    ) throws DBException {
        DBSObject parentObject = params.getParentObject();
        PostgreSchema ownerSchema = parentObject instanceof PostgreSchema ? (PostgreSchema) parentObject : null;
        PostgreDataSource dataSource = executionContext.getDataSource();

        PostgreDatabase database = parentObject instanceof PostgreObject ?
            ((PostgreObject) parentObject).getDatabase() : executionContext.getDefaultCatalog();
        if (database == null) {
            database = dataSource.getDefaultInstance();
        }
        List<PostgreSchema> nsList = new ArrayList<>();
        if (ownerSchema != null) {
            nsList.add(0, ownerSchema);
        } else if (!params.isGlobalSearch()) {
            // Limit object search with search path
            for (String sn : executionContext.computeSearchPath()) {
                PostgreSchema schema = database.getSchema(monitor, PostgreUtils.getRealSchemaName(executionContext, sn));
                if (schema != null) {
                    nsList.add(schema);
                }
            }
            PostgreSchema pgCatalog = database.getCatalogSchema(monitor);
            if (pgCatalog != null) {
                nsList.add(pgCatalog);
            }
        } else {
            // Limit object search with available schemas (use filters - #648)
            DBSObjectFilter schemaFilter = dataSource.getContainer().getObjectFilter(PostgreSchema.class, database, true);
            if (schemaFilter != null && schemaFilter.isEnabled()) {
                for (PostgreSchema schema : database.getSchemas(monitor)) {
                    if (schemaFilter.matches(schema.getName())) {
                        nsList.add(schema);
                    }
                }
            }
        }

        if (executionContext.getDefaultCatalog() != database) {
            // A database selected as the search scope may not have been opened in the navigator yet.
            database.checkInstanceConnection(monitor);
            executionContext = database.getMetaContext();
        }

        List<DBSObjectReference> references = new ArrayList<>();
        try (JDBCSession session = executionContext.openSession(monitor, DBCExecutionPurpose.META, ModelMessages.model_jdbc_find_objects_by_name)) {
            for (DBSObjectType type : params.getObjectTypes()) {
                if (type == RelationalObjectType.TYPE_TABLE) {
                    findTablesByMask(session, database, nsList, params, references);
                } else if (type == RelationalObjectType.TYPE_CONSTRAINT) {
                    findConstraintsByMask(session, database, nsList, params, references);
                } else if (type == RelationalObjectType.TYPE_PROCEDURE) {
                    findProceduresByMask(session, database, nsList, params, references);
                } else if (type == RelationalObjectType.TYPE_TABLE_COLUMN) {
                    findTableColumnsByMask(session, database, nsList, params, references);
                } else if (type == RelationalObjectType.TYPE_SCHEMA) {
                    findSchemaByMask(session, database, params, references);
                } else if (type == RelationalObjectType.TYPE_DATA_TYPE) {
                    findDataTypesByMask(session, database, nsList, params, references);
                } else if (type == RelationalObjectType.TYPE_TRIGGER) {
                    findTriggersByMask(session, database, nsList, params, references);
                }
                if (references.size() >= params.getMaxResults()) {
                    break;
                }
            }
        } catch (SQLException ex) {
            throw new DBDatabaseException(ex, getDataSource());
        }
        return references;
    }

    private static void findDataTypesByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull List<PostgreSchema> schemas,
        @NotNull ObjectsSearchParams params,
        @NotNull Collection<? super DBSObjectReference> objects
    ) throws SQLException, DBException {
        DBRProgressMonitor monitor = session.getProgressMonitor();

        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "t.oid, t.typname, t.typnamespace",
            "pg_catalog.pg_type t",
            "t.typname",
            schemas,
            "t.typnamespace",
            "t.typname"
        );
        // Exclude implicit array types (named _typename) and pseudo-types
        queryParams.setWhereClause("t.typname NOT LIKE '\\_%' AND t.typtype <> 'p'");
        queryParams.setCaseSensitive(params.isCaseSensitive());
        if (params.isSearchInComments()) {
            queryParams.setDescriptionClause("obj_description(t.oid, 'pg_type')");
        }
        queryParams.setMaxResults(params.getMaxResults() - objects.size());
        String sql = queryParams.build();

        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            fillParams(dbStat, params, schemas, false);
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    final long schemaId = JDBCUtils.safeGetLong(dbResult, "typnamespace");
                    final long typeOid = JDBCUtils.safeGetLong(dbResult, "oid");
                    final String typeName = JDBCUtils.safeGetString(dbResult, "typname");
                    final PostgreSchema typeSchema = database.getSchema(session.getProgressMonitor(), schemaId);
                    if (typeSchema == null) {
                        log.debug("Data type's schema '" + schemaId + "' not found");
                        continue;
                    }
                    objects.add(new AbstractObjectReference<>(typeName, typeSchema, null, PostgreDataType.class, RelationalObjectType.TYPE_DATA_TYPE) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            PostgreDataType dataType = database.getDataType(monitor, typeOid);
                            if (dataType == null) {
                                throw new DBException("Data type '" + typeName + "' not found in schema '" + typeSchema.getName() + "'");
                            }
                            return dataType;
                        }
                    });
                }
            }
        }
    }

    private void findSchemaByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull ObjectsSearchParams params,
        @NotNull List<DBSObjectReference> references
    ) throws SQLException, DBException {

        DBRProgressMonitor monitor = session.getProgressMonitor();
        PostgreQueryBuilder queryParams = buildQueryParamsForSchemaSearch(params, references);
        String sql = queryParams.build();

        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            dbStat.setString(1, params.getMask());
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    final long schemaId = JDBCUtils.safeGetLong(dbResult, "oid");
                    final String schemaName = JDBCUtils.safeGetString(dbResult, "schema_name");
                    final PostgreSchema schema = database.getSchema(session.getProgressMonitor(), schemaId);
                    if (schema == null) {
                        log.debug("Can't resolve schema '" + schemaName + " not found");
                        continue;
                    }
                    references.add(new AbstractObjectReference<>(schemaName, database, null,
                        PostgreSchema.class,
                        RelationalObjectType.TYPE_SCHEMA) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            return schema;
                        }
                    });
                }
            }
        }

    }

    @NotNull
    private PostgreQueryBuilder buildQueryParamsForSchemaSearch(
        @NotNull ObjectsSearchParams params,
        @NotNull List<DBSObjectReference> references
    ) {
        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "n.oid AS oid, n.nspname AS schema_name",
            "pg_namespace n",
            "n.nspname",
            Collections.emptyList(),
            "",
            "n.nspname"
        );
        queryParams.setWhereClause("has_schema_privilege(n.nspname, 'USAGE')");
        queryParams.setCaseSensitive(params.isCaseSensitive());
        queryParams.setMaxResults(params.getMaxResults() - references.size());
        return queryParams;
    }

    private static void findTablesByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull List<PostgreSchema> schemas,
        @NotNull ObjectsSearchParams params,
        @NotNull Collection<? super DBSObjectReference> objects
    ) throws SQLException, DBException {
        DBRProgressMonitor monitor = session.getProgressMonitor();

        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "pc.oid,pc.relname,pc.relnamespace,pc.relkind",
            "pg_catalog.pg_class pc",
            "pc.relname",
            schemas,
            "pc.relnamespace",
            "pc.relname"
        );
        queryParams.setWhereClause("pc.relkind in('r','v','m','f','p')"); // r = ordinary table, v = view, m = materialized view, f = foreign table, p = partitioned table
        queryParams.setCaseSensitive(params.isCaseSensitive());
        if (params.isSearchInComments()) {
            queryParams.setDescriptionClause("obj_description(pc.oid, 'pg_class')");
        }
        if (params.isSearchInDefinitions()) {
            queryParams.setDefinitionClause("pc.relkind = 'v' AND pg_get_viewdef(pc.\"oid\")");
        }
        queryParams.setMaxResults(params.getMaxResults() - objects.size());
        String sql = queryParams.build();

        // Load tables
        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            fillParams(dbStat, params, schemas, params.isSearchInDefinitions());
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    final long schemaId = JDBCUtils.safeGetLong(dbResult, "relnamespace");
                    final long tableId = JDBCUtils.safeGetLong(dbResult, "oid");
                    final String tableName = JDBCUtils.safeGetString(dbResult, "relname");
                    final PostgreClass.RelKind tableType = PostgreClass.RelKind.valueOf(JDBCUtils.safeGetString(dbResult, "relkind"));
                    final PostgreSchema tableSchema = database.getSchema(session.getProgressMonitor(), schemaId);
                    if (tableSchema == null) {
                        log.debug("Can't resolve table '" + tableName + "' - owner schema " + schemaId + " not found");
                        continue;
                    }
                    objects.add(new AbstractObjectReference<>(tableName, tableSchema, null,
                        tableType == PostgreClass.RelKind.r ? PostgreTable.class :
                            (tableType == PostgreClass.RelKind.v ? PostgreView.class : PostgreMaterializedView.class),
                        RelationalObjectType.TYPE_TABLE) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            PostgreTableBase table = tableSchema.getTable(monitor, tableId);
                            if (table == null) {
                                throw new DBException("Table '" + tableName + "' not found in schema '" + tableSchema.getName() + "'");
                            }
                            if (table instanceof PostgreTablePartition partition) {
                                partition.resolveParentTable(monitor);
                            }
                            return table;
                        }
                    });
                }
            }
        }
    }

    private static void findProceduresByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull List<PostgreSchema> schemas,
        @NotNull ObjectsSearchParams params,
        @NotNull Collection<? super DBSObjectReference> objects
    ) throws SQLException, DBException {
        DBRProgressMonitor monitor = session.getProgressMonitor();

        PostgreServerExtension serverType = database.getDataSource().getServerType();
        String proceduresOidColumn = serverType.getProceduresOidColumn();
        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "pp." + proceduresOidColumn + " as poid, pp.*",
            "pg_catalog." + serverType.getProceduresSystemTable() + " pp",
            "pp.proname",
            schemas,
            "pp.pronamespace",
            "pp.proname"
        );
        //queryParams.setWhereClause("pp.proname NOT LIKE '\\_%'");
        queryParams.setCaseSensitive(params.isCaseSensitive());
        if (params.isSearchInComments()) {
            queryParams.setDescriptionClause("obj_description(pp.oid, 'pg_proc')");
        }
        if (params.isSearchInDefinitions()) {
            queryParams.setDefinitionClause("pp.prokind <> 'm' AND pp.prokind <> 'a' AND pg_get_functiondef(pp.\"" + proceduresOidColumn + "\")");
        }
        queryParams.setMaxResults(params.getMaxResults() - objects.size());
        String sql = queryParams.build();

        // Load procedures
        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            fillParams(dbStat, params, schemas, params.isSearchInDefinitions());
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    final long schemaId = JDBCUtils.safeGetLong(dbResult, "pronamespace");
                    final String procName = JDBCUtils.safeGetString(dbResult, "proname");
                    final long procId = JDBCUtils.safeGetLong(dbResult, "poid");
                    final PostgreSchema procSchema = database.getSchema(session.getProgressMonitor(), schemaId);
                    if (procSchema == null) {
                        log.debug("Procedure's schema '" + schemaId + "' not found");
                        continue;
                    }
                    PostgreProcedure proc = new PostgreProcedure(monitor, procSchema, dbResult);

                    objects.add(new AbstractObjectReference<>(procName, procSchema, null, PostgreProcedure.class, RelationalObjectType.TYPE_PROCEDURE,
                        DBUtils.getQuotedIdentifier(procSchema) + "." + proc.getOverloadedName()) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            PostgreProcedure procedure = procSchema.getProcedure(monitor, procId);
                            if (procedure == null) {
                                throw new DBException("Procedure '" + procName + "' not found in schema '" + procSchema.getName() + "'");
                            }
                            return procedure;
                        }
                    });
                }
            }
        }
    }

    private static void findConstraintsByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull List<PostgreSchema> schemas,
        @NotNull ObjectsSearchParams params,
        @NotNull Collection<? super DBSObjectReference> objects
    ) throws SQLException, DBException {
        DBRProgressMonitor monitor = session.getProgressMonitor();

        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "pc.oid, pc.conname, pc.connamespace",
            "pg_catalog.pg_constraint pc",
            "pc.conname",
            schemas,
            "pc.connamespace",
            "pc.conname"
        );
        queryParams.setCaseSensitive(params.isCaseSensitive());
        if (params.isSearchInComments()) {
            queryParams.setDescriptionClause("obj_description(pc.oid, 'pg_constraint')");
        }
        if (params.isSearchInDefinitions()) {
            queryParams.setDefinitionClause("pg_get_constraintdef(pc.\"oid\")");
        }
        queryParams.setMaxResults(params.getMaxResults() - objects.size());
        String sql = queryParams.build();

        // Load constraints
        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            fillParams(dbStat, params, schemas, params.isSearchInDefinitions());
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    long schemaId = JDBCUtils.safeGetLong(dbResult, "connamespace");
                    long constrId = JDBCUtils.safeGetLong(dbResult, "oid");
                    String constrName = JDBCUtils.safeGetString(dbResult, "conname");
                    PostgreSchema constrSchema = database.getSchema(session.getProgressMonitor(), schemaId);
                    if (constrSchema == null) {
                        log.debug("Constraint's schema '" + schemaId + "' not found");
                        continue;
                    }
                    objects.add(new AbstractObjectReference<>(constrName, constrSchema, null, PostgreTableConstraintBase.class, RelationalObjectType.TYPE_CONSTRAINT) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            PostgreTableConstraintBase constraint = PostgreUtils.getObjectById(monitor, constrSchema.getConstraintCache(), constrSchema, constrId);
                            if (constraint == null) {
                                throw new DBException("Constraint '" + constrName + "' not found in schema '" + constrSchema.getName() + "'");
                            }
                            return constraint;
                        }
                    });
                }
            }
        }
    }

    private static void findTableColumnsByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull List<PostgreSchema> schemas,
        @NotNull ObjectsSearchParams objectsSearchParams,
        @NotNull Collection<? super DBSObjectReference> objects
    ) throws SQLException, DBException {
        DBRProgressMonitor monitor = session.getProgressMonitor();

        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "x.attname,x.attrelid,x.atttypid,c.relnamespace",
            "pg_catalog.pg_attribute x, pg_catalog.pg_class c",
            "x.attname",
            schemas,
            "c.relnamespace",
            "x.attname"
        );
        queryParams.setWhereClause("c.oid=x.attrelid");
        if (objectsSearchParams.isSearchInComments()) {
            queryParams.setDescriptionClause("col_description(c.oid, x.attnum)");
        }
        queryParams.setMaxResults(objectsSearchParams.getMaxResults() - objects.size());
        queryParams.setCaseSensitive(objectsSearchParams.isCaseSensitive());

        String sql = queryParams.build();

        // Load constraints
        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            fillParams(dbStat, objectsSearchParams, schemas, false);
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    long schemaId = JDBCUtils.safeGetLong(dbResult, "relnamespace");
                    long tableId = JDBCUtils.safeGetLong(dbResult, "attrelid");
                    String attributeName = JDBCUtils.safeGetString(dbResult, "attname");
                    PostgreSchema constrSchema = database.getSchema(session.getProgressMonitor(), schemaId);
                    if (constrSchema == null) {
                        log.debug("Attribute's schema '" + schemaId + "' not found");
                        continue;
                    }
                    objects.add(new AbstractObjectReference<>(
                        attributeName,
                        constrSchema,
                        null,
                        PostgreTableBase.class,
                        RelationalObjectType.TYPE_TABLE_COLUMN
                    ) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            final PostgreTableBase table = PostgreUtils.getObjectById(monitor, constrSchema.getTableCache(), constrSchema, tableId);
                            if (table == null) {
                                throw new DBException("Table '" + tableId + "' not found in schema '" + constrSchema.getName() + "'");
                            }
                            return table.getAttribute(monitor, attributeName);
                        }
                    });
                }
            }
        }
    }

    private static void findTriggersByMask(
        @NotNull JDBCSession session,
        @NotNull PostgreDatabase database,
        @NotNull List<PostgreSchema> schemas,
        @NotNull ObjectsSearchParams params,
        @NotNull Collection<? super DBSObjectReference> objects
    ) throws SQLException, DBException {
        PostgreDataSource dataSource = database.getDataSource();
        if (!dataSource.getServerType().supportsTriggers()) {
            return;
        }
        DBRProgressMonitor monitor = session.getProgressMonitor();

        PostgreQueryBuilder queryParams = new PostgreQueryBuilder(
            "t.tgname, t.tgrelid, c.relname, c.relnamespace",
            "pg_catalog.pg_trigger t JOIN pg_catalog.pg_class c ON c.oid=t.tgrelid" +
                " LEFT OUTER JOIN pg_catalog.pg_proc p ON p.oid=t.tgfoid",
            "t.tgname",
            schemas,
            "c.relnamespace",
            "t.tgname"
        );
        if (dataSource.isServerVersionAtLeast(9, 0)) {
            // Skip triggers created by the server itself (e.g. for foreign keys)
            queryParams.setWhereClause("NOT t.tgisinternal");
        }
        queryParams.setCaseSensitive(params.isCaseSensitive());
        if (params.isSearchInComments()) {
            queryParams.setDescriptionClause("obj_description(t.oid, 'pg_trigger')");
        }
        if (params.isSearchInDefinitions()) {
            // A trigger's logic lives in its trigger function, so search both the trigger declaration and the function body
            queryParams.setDefinitionClause("pg_catalog.pg_get_triggerdef(t.oid) || ' ' || COALESCE(p.prosrc, '')");
        }
        queryParams.setMaxResults(params.getMaxResults() - objects.size());
        String sql = queryParams.build();

        try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
            fillParams(dbStat, params, schemas, params.isSearchInDefinitions());
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (!monitor.isCanceled() && dbResult.next()) {
                    final long schemaId = JDBCUtils.safeGetLong(dbResult, "relnamespace");
                    final long tableId = JDBCUtils.safeGetLong(dbResult, "tgrelid");
                    final String tableName = JDBCUtils.safeGetString(dbResult, "relname");
                    final String triggerName = JDBCUtils.safeGetString(dbResult, "tgname");
                    final PostgreSchema triggerSchema = database.getSchema(monitor, schemaId);
                    if (triggerSchema == null) {
                        log.debug("Trigger's schema '" + schemaId + "' not found");
                        continue;
                    }
                    objects.add(new AbstractObjectReference<>(
                        triggerName,
                        triggerSchema,
                        null,
                        PostgreTrigger.class,
                        RelationalObjectType.TYPE_TRIGGER,
                        DBUtils.getQuotedIdentifier(triggerSchema) + "." + DBUtils.getQuotedIdentifier(dataSource, tableName)
                    ) {
                        @NotNull
                        @Override
                        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
                            PostgreTableBase table = PostgreUtils.getObjectById(monitor, triggerSchema.getTableCache(), triggerSchema, tableId);
                            if (!(table instanceof PostgreTableReal realTable)) {
                                throw new DBException("Table '" + tableName + "' not found in schema '" + triggerSchema.getName() + "'");
                            }
                            PostgreTrigger trigger = realTable.getTrigger(monitor, triggerName);
                            if (trigger == null) {
                                throw new DBException("Trigger '" + triggerName + "' not found in table '" + tableName + "'");
                            }
                            return trigger;
                        }
                    });
                }
            }
        }
    }

    private static void fillParams(
        @NotNull JDBCPreparedStatement statement,
        @NotNull ObjectsSearchParams params,
        @Nullable List<? extends PostgreSchema> schema,
        boolean fillSearchInDefinitions
    ) throws SQLException {
        statement.setString(1, params.getMask());
        int idx = 2;
        if (params.isSearchInComments()) {
            statement.setString(idx, params.getMask());
            idx++;
        }
        if (fillSearchInDefinitions) {
            statement.setString(idx, params.getMask());
            idx++;
        }
        if (!CommonUtils.isEmpty(schema)) {
            PostgreUtils.setArrayParameter(statement, idx, schema);
        }
    }
    
    @Override
    public boolean supportsSearchInCommentsFor(@NotNull DBSObjectType objectType) {
        return objectType == RelationalObjectType.TYPE_TABLE
            || objectType == RelationalObjectType.TYPE_CONSTRAINT
            || objectType == RelationalObjectType.TYPE_PROCEDURE
            || objectType == RelationalObjectType.TYPE_TABLE_COLUMN
            || objectType == RelationalObjectType.TYPE_TRIGGER;
    }

    @Override
    public boolean supportsSearchInDefinitionsFor(@NotNull DBSObjectType objectType) {
        return objectType == RelationalObjectType.TYPE_CONSTRAINT ||
            objectType == RelationalObjectType.TYPE_PROCEDURE ||
            objectType == RelationalObjectType.TYPE_TRIGGER;
    }
}
