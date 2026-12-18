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
package org.jkiss.dbeaver.ext.generic.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.generic.GenericConstants;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaObject;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConstants;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCStructureAssistant;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectReference;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectReference;
import org.jkiss.dbeaver.model.struct.DBSObjectType;
import org.jkiss.dbeaver.model.struct.DBStructUtils;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * GenericStructureAssistant
 */
public class GenericStructureAssistant extends JDBCStructureAssistant<GenericExecutionContext> {
    private static final Log log = Log.getLog(GenericStructureAssistant.class);

    private final GenericDataSource dataSource;

    GenericStructureAssistant(GenericDataSource dataSource) {
        this.dataSource = dataSource;
    }

    @NotNull
    @Override
    protected GenericDataSource getDataSource() {
        return dataSource;
    }

    @NotNull
    @Override
    public DBSObjectType[] getSupportedObjectTypes() {
        List<DBSObjectType> types = getBaseObjectTypes();
        if (supportsTriggerSearch()) {
            types.add(RelationalObjectType.TYPE_TRIGGER);
        }
        return types.toArray(new DBSObjectType[0]);
    }

    @NotNull
    private List<DBSObjectType> getBaseObjectTypes() {
        List<DBSObjectType> types = new ArrayList<>();
        types.add(RelationalObjectType.TYPE_TABLE);
        if (dataSource.getInfo().supportsStoredCode()) {
            types.add(RelationalObjectType.TYPE_PROCEDURE);
        }
        if (DBStructUtils.isSchemasSupported(dataSource.getContainer())) {
            types.add(RelationalObjectType.TYPE_SCHEMA);
        }
        return types;
    }

    private boolean supportsTriggerSearch() {
        GenericMetaModel metaModel = dataSource.getMetaModel();
        return metaModel.supportsTriggers(dataSource) || metaModel.supportsDatabaseTriggers(dataSource);
    }

    @NotNull
    public DBSObjectType[] getHyperlinkObjectTypes() {
        // Triggers are searched through the object model which is too slow for hyperlinks and autocompletion
        return getBaseObjectTypes().toArray(new DBSObjectType[0]);
    }

    @NotNull
    @Override
    public DBSObjectType[] getAutoCompleteObjectTypes() {
        return getBaseObjectTypes().toArray(new DBSObjectType[0]);
    }

    @Override
    public boolean supportsSearchInDefinitionsFor(@NotNull DBSObjectType objectType) {
        return objectType == RelationalObjectType.TYPE_TRIGGER;
    }

    @Override
    protected void findObjectsByMask(
        @NotNull GenericExecutionContext executionContext,
        @NotNull JDBCSession session,
        @NotNull DBSObjectType objectType,
        @NotNull ObjectsSearchParams params,
        @NotNull List<DBSObjectReference> references
    ) throws DBException, SQLException {
        DBSObject parentObject = params.getParentObject();
        boolean globalSearch = params.isGlobalSearch();
        String objectNameMask = params.getMask();
        GenericSchema schema = parentObject instanceof GenericSchema ? (GenericSchema) parentObject
            : (params.isGlobalSearch() ? null : executionContext.getDefaultSchema());
        GenericCatalog catalog = parentObject instanceof GenericCatalog ? (GenericCatalog) parentObject :
            schema == null ? (globalSearch ? null : executionContext.getDefaultCatalog()) : schema.getCatalog();

        final GenericDataSource dataSource = getDataSource();
        DBPIdentifierCase convertCase = params.isCaseSensitive() ? dataSource.getSQLDialect().storesQuotedCase()
            : dataSource.getSQLDialect().storesUnquotedCase();
        objectNameMask = convertCase.transform(objectNameMask);

        if (objectType == RelationalObjectType.TYPE_TABLE) {
            findTablesByMask(session, catalog, schema, objectNameMask, params.getMaxResults(), references);
        } else if (objectType == RelationalObjectType.TYPE_PROCEDURE) {
            findProceduresByMask(session, catalog, schema, objectNameMask, params.getMaxResults(), references);
        } else if (objectType == RelationalObjectType.TYPE_SCHEMA) {
            findSchemasByMask(session, catalog, params, references);
        } else if (objectType == RelationalObjectType.TYPE_TRIGGER && supportsTriggerSearch()) {
            findTriggersByMask(
                session.getProgressMonitor(),
                dataSource,
                getTriggerContainers(session.getProgressMonitor(), catalog, schema),
                params,
                references
            );
        }
    }

    /**
     * There is no standard JDBC metadata call for triggers, so triggers are read through the object model
     * (the same caches the navigator uses) and their names (and optionally DDL) are matched against the mask.
     */
    public static void findTriggersByMask(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericDataSource dataSource,
        @Nullable Collection<? extends GenericStructContainer> containers,
        @NotNull ObjectsSearchParams params,
        @NotNull List<DBSObjectReference> objects
    ) {
        if (CommonUtils.isEmpty(containers)) {
            return;
        }
        GenericMetaModel metaModel = dataSource.getMetaModel();
        boolean tableTriggers = metaModel.supportsTriggers(dataSource);
        boolean containerTriggers = metaModel.supportsDatabaseTriggers(dataSource);
        int flags = Pattern.DOTALL | (params.isCaseSensitive() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        Pattern pattern = Pattern.compile(SQLUtils.makeLikePattern(params.getMask()), flags);

        for (GenericStructContainer container : containers) {
            List<GenericTrigger<?>> triggers = new ArrayList<>();
            try {
                if (containerTriggers) {
                    triggers.addAll(container.getTriggers(monitor));
                }
                if (tableTriggers) {
                    triggers.addAll(container.getTableTriggers(monitor));
                }
            } catch (DBException e) {
                log.debug("Error reading triggers of '" + container.getName() + "'", e);
                continue;
            }
            for (GenericTrigger<?> trigger : triggers) {
                if (monitor.isCanceled() || objects.size() >= params.getMaxResults()) {
                    return;
                }
                if (matchesTrigger(monitor, trigger, pattern, params.isSearchInDefinitions())) {
                    objects.add(new TriggerReference(container, trigger));
                }
            }
        }
    }

    private static boolean matchesTrigger(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericTrigger<?> trigger,
        @NotNull Pattern pattern,
        boolean searchInDefinitions
    ) {
        if (pattern.matcher(trigger.getName()).matches()) {
            return true;
        }
        if (!searchInDefinitions) {
            return false;
        }
        try {
            String definition = trigger.getObjectDefinitionText(monitor, Collections.emptyMap());
            return definition != null && pattern.matcher(definition).matches();
        } catch (DBException e) {
            log.debug("Error reading definition of trigger '" + trigger.getName() + "'", e);
            return false;
        }
    }

    @NotNull
    private Collection<? extends GenericStructContainer> getTriggerContainers(
        @NotNull DBRProgressMonitor monitor,
        @Nullable GenericCatalog catalog,
        @Nullable GenericSchema schema
    ) throws DBException {
        if (schema != null) {
            return List.of(schema);
        }
        if (catalog != null) {
            return getCatalogContainers(monitor, catalog);
        }
        if (!CommonUtils.isEmpty(dataSource.getCatalogs())) {
            List<GenericStructContainer> containers = new ArrayList<>();
            for (GenericCatalog dsCatalog : dataSource.getCatalogs()) {
                containers.addAll(getCatalogContainers(monitor, dsCatalog));
            }
            return containers;
        }
        if (!CommonUtils.isEmpty(dataSource.getSchemas())) {
            return dataSource.getSchemas();
        }
        return List.of(dataSource);
    }

    @NotNull
    private static Collection<? extends GenericStructContainer> getCatalogContainers(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericCatalog catalog
    ) throws DBException {
        Collection<GenericSchema> schemas = catalog.getSchemas(monitor);
        return CommonUtils.isEmpty(schemas) ? List.of(catalog) : schemas;
    }

    private void findTablesByMask(
        @NotNull JDBCSession session,
        @Nullable GenericCatalog catalog,
        @Nullable GenericSchema schema,
        @NotNull String tableNameMask,
        int maxResults,
        @NotNull List<DBSObjectReference> objects
    ) throws SQLException, DBException {
        final GenericMetaObject tableObject = getDataSource().getMetaObject(GenericConstants.OBJECT_TABLE);
        final DBRProgressMonitor monitor = session.getProgressMonitor();
        try (
            JDBCResultSet dbResult = session.getMetaData().getTables(
                catalog == null ? null : catalog.getName(),
                schema == null ? null : schema.getName(),
                tableNameMask,
                null
            )
        ) {
            while (dbResult.next()) {
                if (monitor.isCanceled()) {
                    break;
                }
                String catalogName = GenericUtils.safeGetStringTrimmed(tableObject, dbResult, JDBCConstants.TABLE_CAT);
                String schemaName = GenericUtils.safeGetStringTrimmed(tableObject, dbResult, JDBCConstants.TABLE_SCHEM);
                String tableName = GenericUtils.safeGetStringTrimmed(tableObject, dbResult, JDBCConstants.TABLE_NAME);
                if (CommonUtils.isEmpty(tableName)) {
                    continue;
                }
                objects.add(new TableReference(
                    findContainer(session.getProgressMonitor(), catalog, schema, catalogName, schemaName),
                    tableName,
                    GenericUtils.safeGetString(tableObject, dbResult, JDBCConstants.REMARKS)
                ));
                if (objects.size() >= maxResults) {
                    break;
                }
            }
        }
    }

    private void findSchemasByMask(
        JDBCSession session,
        GenericCatalog catalog,
        ObjectsSearchParams params,
        List<DBSObjectReference> objects
    ) throws SQLException {
        final GenericMetaObject schemaObject = getDataSource().getMetaObject(GenericConstants.OBJECT_SCHEMA);
        final DBRProgressMonitor monitor = session.getProgressMonitor();
        try (JDBCResultSet dbResult = session.getMetaData().getSchemas(catalog == null ? null : catalog.getName(), params.getMask())) {
            while (dbResult.next()) {
                if (monitor.isCanceled()) {
                    break;
                }
                String catalogName = GenericUtils.safeGetStringTrimmed(schemaObject, dbResult, JDBCConstants.TABLE_CAT);
                String schemaName = GenericUtils.safeGetStringTrimmed(schemaObject, dbResult, JDBCConstants.TABLE_SCHEM);
                if (CommonUtils.isEmpty(schemaName)) {
                    continue;
                }

                objects.add(new SchemaReference(
                    catalog != null ? catalog : CommonUtils.isEmpty(catalogName) ? null : dataSource.getCatalog(catalogName),
                    schemaName,
                    GenericUtils.safeGetString(schemaObject, dbResult, JDBCConstants.REMARKS)
                ));
                if (objects.size() >= params.getMaxResults()) {
                    break;
                }
            }
        }
    }

    private void findProceduresByMask(
        @NotNull JDBCSession session,
        @Nullable GenericCatalog catalog,
        @Nullable GenericSchema schema,
        @NotNull String procNameMask,
        int maxResults,
        @NotNull List<DBSObjectReference> objects
    ) throws SQLException, DBException {
        final GenericMetaObject procObject = getDataSource().getMetaObject(GenericConstants.OBJECT_PROCEDURE);
        DBRProgressMonitor monitor = session.getProgressMonitor();
        try (
            JDBCResultSet dbResult = session.getMetaData().getProcedures(
                catalog == null ? null : catalog.getName(),
                schema == null ? null : JDBCUtils.escapeWildCards(session, schema.getName()),
                procNameMask
            )
        ) {
            while (dbResult.next()) {
                if (monitor.isCanceled()) {
                    break;
                }
                String catalogName = GenericUtils.safeGetStringTrimmed(procObject, dbResult, JDBCConstants.PROCEDURE_CAT);
                String schemaName = GenericUtils.safeGetStringTrimmed(procObject, dbResult, JDBCConstants.PROCEDURE_SCHEM);
                String procName = GenericUtils.safeGetStringTrimmed(procObject, dbResult, JDBCConstants.PROCEDURE_NAME);
                String uniqueName = GenericUtils.safeGetStringTrimmed(procObject, dbResult, JDBCConstants.SPECIFIC_NAME);
                if (CommonUtils.isEmpty(procName)) {
                    continue;
                }
                if (CommonUtils.isEmpty(uniqueName)) {
                    uniqueName = procName;
                }
                // Some driver return specific name for regular name
                procName = GenericUtils.normalizeProcedureName(procName);

                objects.add(new ProcedureReference(
                    findContainer(session.getProgressMonitor(), catalog, schema, catalogName, schemaName),
                    catalogName,
                    procName,
                    uniqueName
                ));
                if (objects.size() >= maxResults) {
                    break;
                }
            }
        }
    }

    @Nullable
    private GenericStructContainer findContainer(
        @NotNull DBRProgressMonitor monitor,
        @Nullable GenericCatalog parentCatalog,
        @Nullable GenericSchema parentSchema,
        @Nullable String catalogName,
        @Nullable String schemaName
    ) throws DBException {
        GenericCatalog tableCatalog = parentCatalog != null ? parentCatalog
            : CommonUtils.isEmpty(catalogName) ? null : dataSource.getCatalog(catalogName);
        if (tableCatalog == null && CommonUtils.isEmpty(catalogName) && !CommonUtils.isEmpty(dataSource.getCatalogs())
            && dataSource.getCatalogs().size() == 1
        ) {
            // there is only one catalog - let's use it (PostgreSQL)
            tableCatalog = dataSource.getCatalogs().getFirst();
        }
        GenericSchema tableSchema = parentSchema != null ?
            parentSchema :
            CommonUtils.isEmpty(schemaName) ? null :
                tableCatalog == null ? dataSource.getSchema(schemaName) : tableCatalog.getSchema(monitor, schemaName);
        return tableSchema != null ? tableSchema : tableCatalog != null ? tableCatalog : dataSource;
    }

    private abstract static class ObjectReference extends AbstractObjectReference<DBSObject> {

        ObjectReference(GenericStructContainer container, String name, String description, Class<?> objectClass, DBSObjectType type) {
            super(name, container, description, objectClass, type);
        }

        @NotNull
        @Override
        public GenericStructContainer getContainer() {
            return (GenericStructContainer) super.getContainer();
        }
    }

    private class TableReference extends ObjectReference {

        private TableReference(GenericStructContainer container, String tableName, String description) {
            super(container, tableName, description, GenericTable.class, RelationalObjectType.TYPE_TABLE);
        }

        @NotNull
        @Override
        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
            GenericTableBase table = getContainer().getTable(monitor, getName());
            if (table == null) {
                throw new DBException(
                    "Can't find table '" + getName() + "' in '" + DBUtils.getFullQualifiedName(dataSource, getContainer()) + "'");
            }
            return table;
        }
    }

    private class SchemaReference extends ObjectReference {

        private SchemaReference(GenericStructContainer container, String schemaName, String description) {
            super(container, schemaName, description, GenericTable.class, RelationalObjectType.TYPE_SCHEMA);
        }

        @NotNull
        @Override
        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
            GenericSchema schema = getContainer().getCatalog().getSchema(monitor, getName());
            if (schema == null) {
                throw new DBException(
                    "Can't find schema '" + getName() + "' in '" + DBUtils.getFullQualifiedName(dataSource, getContainer()) + "'");
            }
            return schema;
        }
    }

    private static class TriggerReference extends ObjectReference {

        private final GenericTrigger<?> trigger;

        private TriggerReference(GenericStructContainer container, GenericTrigger<?> trigger) {
            super(container, trigger.getName(), trigger.getDescription(), trigger.getClass(), RelationalObjectType.TYPE_TRIGGER);
            this.trigger = trigger;
        }

        @NotNull
        @Override
        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) {
            return trigger;
        }
    }

    private class ProcedureReference extends ObjectReference {

        private final String catalogName;
        private final String uniqueName;

        private ProcedureReference(GenericStructContainer container, String catalogName, String procedureName, String uniqueName) {
            super(container, procedureName, null, GenericProcedure.class, RelationalObjectType.TYPE_PROCEDURE);
            this.catalogName = catalogName;
            this.uniqueName = uniqueName;
        }

        @NotNull
        @Override
        public DBSObject resolveObject(@NotNull DBRProgressMonitor monitor) throws DBException {
            GenericProcedure procedure = null;
            if (getContainer() instanceof GenericSchema) {
                // Try to use catalog name as package name (Oracle)
                if (!CommonUtils.isEmpty(catalogName)) {
                    GenericPackage procPackage = ((GenericSchema) getContainer()).getPackage(monitor, catalogName);
                    if (procPackage != null) {
                        procedure = procPackage.getProcedure(monitor, uniqueName);
                    }
                }
            }
            if (procedure == null) {
                procedure = getContainer().getProcedure(monitor, uniqueName);
            }
            if (procedure == null) {
                throw new DBException(
                    "Can't find procedure '" + getName() + "' (" + uniqueName + ")" + "' in '" + DBUtils.getFullQualifiedName(
                        dataSource,
                        getContainer()
                    ) + "'");
            }
            return procedure;
        }
    }
}
