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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.firebird.model.plan.FireBirdPlanAnalyser;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatementProducer;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.plan.DBCPlan;
import org.jkiss.dbeaver.model.exec.plan.DBCPlanStyle;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlanner;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlannerConfiguration;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.parser.SQLQueryParameterParser;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.IntKeyMap;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class FireBirdDataSource extends GenericDataSource
    implements DBCQueryPlanner {

    private static final Log log = Log.getLog(FireBirdDataSource.class);
    private static final SQLQueryParameterParser PARAMETER_PARSER = new FireBirdQueryParameterParser();
    private static final DBCStatementProducer STATEMENT_PRODUCER = new FireBirdStatementProducer();

    public static final String PLANNER_PARAM_VERBOSE = "VERBOSE";

    private static class MetaFieldInfo {
        int type;
        String name;
        String description;

        MetaFieldInfo(int type, String name, String description) {
            this.type = type;
            this.name = name;
            this.description = description;
        }

        @Override
        public String toString() {
            return name + ":" + type;
        }
    }

    private Map<String, IntKeyMap<MetaFieldInfo>> metaFields = new HashMap<>();
    private FireBirdIndexCache indexCache;
    private final FireBirdUserCache userCache = new FireBirdUserCache();
    private final FireBirdPackageCache packageCache = new FireBirdPackageCache();
    private final FireBirdRoleCache roleCache = new FireBirdRoleCache();
    private final FireBirdExceptionCache exceptionCache = new FireBirdExceptionCache();
    private final FireBirdCharacterSetCache characterSetCache = new FireBirdCharacterSetCache();
    private final FireBirdCollationCache collationCache = new FireBirdCollationCache();

    public FireBirdDataSource(DBRProgressMonitor monitor, DBPDataSourceContainer container, GenericMetaModel metaModel)
        throws DBException
    {
        super(monitor, container, metaModel, new FireBirdSQLDialect());
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (adapter == SQLQueryParameterParser.class) {
            return adapter.cast(PARAMETER_PARSER);
        } else if (adapter == DBCStatementProducer.class) {
            return adapter.cast(STATEMENT_PRODUCER);
        }
        return super.getAdapter(adapter);
    }

    public String getMetaFieldValue(String name, int type) {
        IntKeyMap<MetaFieldInfo> fieldMap = metaFields.get(name);
        if (fieldMap != null) {
            MetaFieldInfo info = fieldMap.get(type);
            if (info != null) {
                return info.name;
            }
        }
        return null;
    }

    @Override
    public void initialize(@NotNull DBRProgressMonitor monitor) throws DBException {
        // Read metadata
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read generic metadata")) {
            // Read metadata
            try (JDBCPreparedStatement dbStat = session.prepareStatement("SELECT * FROM RDB$TYPES")) {
                monitor.subTask("Load Firebird types");
                try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                    while (dbResult.next()) {
                        if (monitor.isCanceled()) {
                            break;
                        }
                        String fieldName = JDBCUtils.safeGetString(dbResult, "RDB$FIELD_NAME");
                        if (fieldName == null) {
                            continue;
                        }
                        fieldName = fieldName.trim();
                        int fieldType = JDBCUtils.safeGetInt(dbResult, "RDB$TYPE");
                        String typeName = JDBCUtils.safeGetString(dbResult, "RDB$TYPE_NAME");
                        if (typeName == null) {
                            continue;
                        }
                        typeName = typeName.trim();
                        String fieldDescription = JDBCUtils.safeGetString(dbResult, "RDB$SYSTEM_FLAG");
                        IntKeyMap<MetaFieldInfo> metaFields = this.metaFields.get(fieldName);
                        if (metaFields == null) {
                            metaFields = new IntKeyMap<>();
                            this.metaFields.put(fieldName, metaFields);
                        }
                        metaFields.put(fieldType, new MetaFieldInfo(fieldType, typeName, fieldDescription));
                    }
                }
            }

        } catch (SQLException ex) {
            log.error("Error reading FB metadata", ex);
        }


        // Init
        super.initialize(monitor);
        indexCache = new FireBirdIndexCache(getTableCache());
    }

    @Nullable
    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        userCache.clearCache();
        packageCache.clearCache();
        roleCache.clearCache();
        exceptionCache.clearCache();
        // Domains live in the data type cache, which the generic refresh keeps. Clear it so that
        // initialize() reloads RDB$FIELDS and created or dropped domains become visible.
        getDataTypeCache().clearCache();
        characterSetCache.clearCache();
        collationCache.clearCache();
        return super.refreshObject(monitor);
    }

    public boolean supportsVerbosePlans() {
        return isServerVersionAtLeast(3, 0);
    }

    @NotNull
    @Override
    public DBCPlan planQueryExecution(
        @NotNull DBCSession session,
        @NotNull String query,
        @NotNull DBCQueryPlannerConfiguration configuration
    ) throws DBException {
        boolean verbose = supportsVerbosePlans() && Boolean.TRUE.equals(configuration.getParameters().get(PLANNER_PARAM_VERBOSE));
        FireBirdPlanAnalyser plan = new FireBirdPlanAnalyser((JDBCSession) session, query, verbose);
        plan.explain();
        return plan;
    }

    @NotNull
    @Override
    public DBCPlanStyle getPlanStyle() {
        return DBCPlanStyle.PLAN;
    }

    /**
     * Firebird has stored procedures and functions (PSQL functions since Firebird 3, UDFs before), which are shown
     * in separate folders. Not read from the driver parameter: saved driver settings keep its default (false).
     */
    @Override
    public boolean splitProceduresAndFunctions() {
        return true;
    }

    @Nullable
    @Override
    public List<FireBirdTable> getPhysicalTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        return (List<FireBirdTable>) super.getPhysicalTables(monitor);
    }

    /**
     * Tables without system tables, shown in the navigator "Tables" folder.
     */
    @NotNull
    public List<FireBirdTable> getUserTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        return CommonUtils.safeList(getPhysicalTables(monitor)).stream()
            .filter(table -> !table.isSystem())
            .toList();
    }

    /**
     * The navigator hides system objects unless they are shown in the connection settings,
     * so the "System Tables" folder is only shown together with them.
     */
    public boolean showSystemTables() {
        return getContainer().getNavigatorSettings().isShowSystemObjects();
    }

    /**
     * System tables (RDB$, MON$, SEC$), shown in the navigator "System Info" folder.
     * They are only loaded if system objects are shown in the navigator.
     */
    @NotNull
    public List<FireBirdTable> getSystemTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        return CommonUtils.safeList(getPhysicalTables(monitor)).stream()
            .filter(FireBirdTable::isSystem)
            .toList();
    }

    @Nullable
    @Override
    public List<FireBirdTable> getTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        return (List<FireBirdTable>) super.getTables(monitor);
    }

    @NotNull
    public FireBirdIndexCache getFireBirdIndexCache() {
        return indexCache;
    }

    @NotNull
    @Override
    public List<GenericTableIndex> getIndexes(@NotNull DBRProgressMonitor monitor) throws DBException {
        for (GenericTableBase table : loadColumnsOfLookalikeTables(monitor)) {
            if (table instanceof FireBirdTable fireBirdTable) {
                getFireBirdIndexCache().getObjects(monitor, this, fireBirdTable);
            }
        }
        return getFireBirdIndexCache().getAllObjects(monitor, this);
    }

    @Override
    public void cacheStructure(@NotNull DBRProgressMonitor monitor, int scope) throws DBException {
        if ((scope & (STRUCT_ATTRIBUTES | STRUCT_ASSOCIATIONS)) != 0) {
            // Bulk loading of keys also loads columns in bulk, so columns go first.
            for (GenericTableBase table : loadColumnsOfLookalikeTables(monitor)) {
                if ((scope & STRUCT_ASSOCIATIONS) != 0) {
                    getConstraintKeysCache().getObjects(monitor, this, table);
                    getForeignKeysCache().getObjects(monitor, this, table);
                }
            }
        }
        if ((scope & STRUCT_ASSOCIATIONS) != 0 && !monitor.isCanceled() && !monitor.isForceCacheUsage()) {
            // GenericObjectContainer preloads indexes before foreign keys. Reuse the Firebird
            // objects so it does not issue a second, incomplete getIndexInfo() query.
            try {
                List<GenericTableIndex> indexes = getIndexes(monitor);
                if (!monitor.isCanceled()) {
                    getIndexCache().setCache(new ArrayList<>(indexes));
                }
            } catch (DBException e) {
                // Keep the other associations available if bulk index loading fails.
                log.debug("Error caching Firebird indexes", e);
            }
        }
        super.cacheStructure(monitor, scope);
    }

    /**
     * Shared bulk loading trims the parent table name on both sides, so it would give the columns, keys
     * and indexes of {@code " T"} to {@code T}. Both are read one by one first; bulk loading then skips them.
     *
     * @return tables whose names differ only by leading spaces, or have leading spaces
     */
    @NotNull
    private List<GenericTableBase> loadColumnsOfLookalikeTables(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (monitor.isCanceled() || monitor.isForceCacheUsage()) {
            return List.of();
        }
        List<GenericTableBase> tables = getTableCache().getAllObjects(monitor, this);
        Set<String> names = tables.stream()
            .map(GenericTableBase::getName)
            .filter(name -> name.startsWith(" "))
            .map(String::stripLeading)
            .collect(Collectors.toSet());
        List<GenericTableBase> lookalikes = tables.stream()
            .filter(table -> names.contains(table.getName().stripLeading()))
            .toList();
        for (GenericTableBase table : lookalikes) {
            getTableCache().getChildren(monitor, this, table);
        }
        return lookalikes;
    }

    @Nullable
    @Override
    public List<FireBirdProcedure> getProcedures(@NotNull DBRProgressMonitor monitor) throws DBException {
        return (List<FireBirdProcedure>) super.getProcedures(monitor);
    }

    /**
     * The precise element type lets the navigator find {@code FireBirdSequenceManager} to create sequences.
     */
    @Nullable
    @Override
    @SuppressWarnings("unchecked")
    public Collection<FireBirdSequence> getSequences(@NotNull DBRProgressMonitor monitor) throws DBException {
        return (Collection<FireBirdSequence>) super.getSequences(monitor);
    }

    @NotNull
    public Collection<FireBirdRole> getRoles(@NotNull DBRProgressMonitor monitor) throws DBException {
        return roleCache.getAllObjects(monitor, this);
    }

    @Nullable
    public FireBirdRole getRole(@NotNull DBRProgressMonitor monitor, @NotNull String name) throws DBException {
        return roleCache.getObject(monitor, this, name);
    }

    @NotNull
    public Collection<FireBirdException> getExceptions(@NotNull DBRProgressMonitor monitor) throws DBException {
        return exceptionCache.getAllObjects(monitor, this);
    }

    @Nullable
    public FireBirdException getException(@NotNull DBRProgressMonitor monitor, @NotNull String name) throws DBException {
        return exceptionCache.getObject(monitor, this, name);
    }

    @NotNull
    public Collection<FireBirdCharacterSet> getCharacterSets(@NotNull DBRProgressMonitor monitor) throws DBException {
        return characterSetCache.getAllObjects(monitor, this);
    }

    @Nullable
    public FireBirdCharacterSet getCharacterSet(@NotNull DBRProgressMonitor monitor, int id) throws DBException {
        for (FireBirdCharacterSet characterSet : getCharacterSets(monitor)) {
            if (characterSet.getId() == id) {
                return characterSet;
            }
        }
        return null;
    }

    @NotNull
    public Collection<FireBirdCollation> getCollations(@NotNull DBRProgressMonitor monitor) throws DBException {
        return collationCache.getAllObjects(monitor, this);
    }

    /**
     * Users can be read with SQL (SEC$USERS) since Firebird 3.
     */
    public boolean supportsUsers() {
        return isServerVersionAtLeast(3, 0);
    }

    @NotNull
    public Collection<FireBirdUser> getUsers(@NotNull DBRProgressMonitor monitor) throws DBException {
        return userCache.getAllObjects(monitor, this);
    }

    /**
     * Built-in data types, shown in the navigator "Data Types" folder. Domains are listed separately.
     */
    @NotNull
    public List<FireBirdDataType> getBuiltInDataTypes(@NotNull DBRProgressMonitor monitor) throws DBException {
        return getFireBirdDataTypes(monitor).stream()
            .filter(dataType -> !dataType.isDomain())
            .toList();
    }

    /**
     * User-defined domains, shown in the navigator "Domains" folder.
     * System domains and implicit RDB$ domains created for each column are excluded.
     */
    @NotNull
    public List<FireBirdDataType> getDomains(@NotNull DBRProgressMonitor monitor) throws DBException {
        return getFireBirdDataTypes(monitor).stream()
            .filter(dataType -> dataType.isDomain() && !dataType.isSystem())
            .toList();
    }

    @NotNull
    private List<FireBirdDataType> getFireBirdDataTypes(@NotNull DBRProgressMonitor monitor) throws DBException {
        List<FireBirdDataType> result = new ArrayList<>();
        for (DBSDataType dataType : getDataTypes(monitor)) {
            if (dataType instanceof FireBirdDataType fireBirdDataType) {
                result.add(fireBirdDataType);
            }
        }
        return result;
    }

    /**
     * Packages exist since Firebird 3.
     */
    public boolean supportsPackages() {
        return isServerVersionAtLeast(3, 0);
    }

    @NotNull
    public Collection<FireBirdPackage> getFireBirdPackages(@NotNull DBRProgressMonitor monitor) throws DBException {
        return packageCache.getAllObjects(monitor, this);
    }

    @NotNull
    @Override
    public Class<? extends DBSObject> getPrimaryChildType(@Nullable DBRProgressMonitor monitor) throws DBException {
        return FireBirdTable.class;
    }
}
