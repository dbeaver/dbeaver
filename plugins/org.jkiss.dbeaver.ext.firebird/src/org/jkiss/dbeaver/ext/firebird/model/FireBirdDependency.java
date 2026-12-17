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
import org.jkiss.dbeaver.ext.firebird.internal.FireBirdDependencyMessages;
import org.jkiss.dbeaver.ext.firebird.internal.FireBirdMessages;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericPackage;
import org.jkiss.dbeaver.ext.generic.model.GenericProcedure;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.DBPImageProvider;
import org.jkiss.dbeaver.model.DBPUniqueObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSPackage;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * An object another object depends on, or an object that depends on another object, read from RDB$DEPENDENCIES.
 * Internal objects are shown as the object they implement: a CHECK_n trigger as its check constraint,
 * an RDB$n field as its computed column.
 */
public class FireBirdDependency implements DBSObject, DBPImageProvider, DBPUniqueObject {

    // Object types of RDB$DEPENDENCIES (RDB$TYPES where RDB$FIELD_NAME = 'RDB$OBJECT_TYPE')
    public static final int TYPE_TABLE = 0;
    public static final int TYPE_VIEW = 1;
    public static final int TYPE_TRIGGER = 2;
    public static final int TYPE_COMPUTED_FIELD = 3;
    public static final int TYPE_VALIDATION = 4;
    public static final int TYPE_PROCEDURE = 5;
    public static final int TYPE_INDEX_EXPRESSION = 6;
    public static final int TYPE_EXCEPTION = 7;
    public static final int TYPE_USER = 8;
    public static final int TYPE_DOMAIN = 9;
    public static final int TYPE_INDEX = 10;
    public static final int TYPE_CHARACTER_SET = 11;
    public static final int TYPE_ROLE = 13;
    public static final int TYPE_GENERATOR = 14;
    /** UDFs and PSQL functions (Firebird 3+) */
    // RDB$DEPENDENCIES uses 15 for both legacy UDFs and stored functions.
    public static final int TYPE_FUNCTION = 15;
    public static final int TYPE_BLOB_FILTER = 16;
    public static final int TYPE_COLLATION = 17;
    public static final int TYPE_PACKAGE = 18;
    public static final int TYPE_PACKAGE_BODY = 19;
    public static final int TYPE_INDEX_CONDITION = 37;

    /**
     * Tables and views are both relations. A view may be referenced with either type, e.g. by a trigger on it.
     */
    public static final int[] RELATION_TYPES = {TYPE_TABLE, TYPE_VIEW};

    /**
     * Kind of the dependency as shown in the navigator. Internal objects of RDB$DEPENDENCIES
     * (computed fields, CHECK triggers, index expressions) are mapped to the objects they belong to.
     */
    public enum Kind {
        TABLE(DBIcon.TREE_TABLE),
        VIEW(DBIcon.TREE_VIEW),
        TABLE_TRIGGER(DBIcon.TREE_TRIGGER),
        DATABASE_TRIGGER(DBIcon.TREE_TRIGGER),
        CHECK_CONSTRAINT(DBIcon.TREE_CONSTRAINT),
        COMPUTED_COLUMN(DBIcon.TREE_COLUMN),
        PROCEDURE(DBIcon.TREE_PROCEDURE),
        FUNCTION(DBIcon.TREE_FUNCTION),
        INDEX(DBIcon.TREE_INDEX),
        EXCEPTION(DBIcon.TREE_REFERENCE),
        DOMAIN(DBIcon.TREE_DATA_TYPE),
        SEQUENCE(DBIcon.TREE_SEQUENCE),
        PACKAGE(DBIcon.TREE_PACKAGE),
        PACKAGE_BODY(DBIcon.TREE_PACKAGE),
        COLLATION(DBIcon.TREE_REFERENCE),
        OTHER(DBIcon.TREE_REFERENCE);

        private final DBPImage icon;

        Kind(@NotNull DBPImage icon) {
            this.icon = icon;
        }

        @NotNull
        public String getTitle() {
            return switch (this) {
                case TABLE -> FireBirdDependencyMessages.dependency_kind_table;
                case VIEW -> FireBirdDependencyMessages.dependency_kind_view;
                case TABLE_TRIGGER -> FireBirdDependencyMessages.dependency_kind_table_trigger;
                case DATABASE_TRIGGER -> FireBirdDependencyMessages.dependency_kind_database_trigger;
                case CHECK_CONSTRAINT -> FireBirdDependencyMessages.dependency_kind_check_constraint;
                case COMPUTED_COLUMN -> FireBirdDependencyMessages.dependency_kind_computed_column;
                case PROCEDURE -> FireBirdDependencyMessages.dependency_kind_procedure;
                case FUNCTION -> FireBirdDependencyMessages.dependency_kind_function;
                case INDEX -> FireBirdDependencyMessages.dependency_kind_index;
                case EXCEPTION -> FireBirdDependencyMessages.dependency_kind_exception;
                case DOMAIN -> FireBirdDependencyMessages.dependency_kind_domain;
                case SEQUENCE -> FireBirdDependencyMessages.dependency_kind_sequence;
                case PACKAGE -> FireBirdDependencyMessages.dependency_kind_package;
                case PACKAGE_BODY -> FireBirdDependencyMessages.dependency_kind_package_body;
                case COLLATION -> FireBirdDependencyMessages.dependency_kind_collation;
                case OTHER -> FireBirdDependencyMessages.dependency_kind_other;
            };
        }
    }

    @NotNull
    private final DBSObject owner;
    @NotNull
    private final String name;
    @NotNull
    private final Kind kind;
    @Nullable
    private final String tableName;
    @Nullable
    private final String packageName;
    @Nullable
    private final String backingTriggerName;
    private final Set<String> fieldNames = new LinkedHashSet<>();
    @Nullable
    private DBSObject targetObject;
    private boolean targetResolved;

    FireBirdDependency(@NotNull DBSObject owner, @NotNull String name, @NotNull Kind kind, @Nullable String tableName) {
        this(owner, name, kind, tableName, null);
    }

    FireBirdDependency(
        @NotNull DBSObject owner,
        @NotNull String name,
        @NotNull Kind kind,
        @Nullable String tableName,
        @Nullable String packageName
    ) {
        this(owner, name, kind, tableName, packageName, null);
    }

    private FireBirdDependency(
        @NotNull DBSObject owner,
        @NotNull String name,
        @NotNull Kind kind,
        @Nullable String tableName,
        @Nullable String packageName,
        @Nullable String backingTriggerName
    ) {
        this.owner = owner;
        this.name = name;
        this.kind = kind;
        this.tableName = tableName;
        this.packageName = packageName;
        this.backingTriggerName = backingTriggerName;
    }

    @NotNull
    @Override
    @Property(viewable = true, order = 1, localizationOwner = DBSObject.class)
    public String getName() {
        return packageName == null ? name : packageName + "." + name;
    }

    @NotNull
    @Override
    public String getUniqueName() {
        return kind.name() + identityPart(tableName) + identityPart(packageName) + identityPart(name);
    }

    @NotNull
    private static String identityPart(@Nullable String value) {
        // Length prefixes keep quoted identifiers containing separators distinct.
        return value == null ? "-1:" : value.length() + ":" + value;
    }

    @NotNull
    @Property(viewable = true, order = 2)
    public String getObjectType() {
        return kind.getTitle();
    }

    @NotNull
    public Kind getKind() {
        return kind;
    }

    /**
     * Table of a trigger, check constraint, computed column or index
     */
    @Nullable
    @Property(viewable = true, order = 3)
    public String getTableName() {
        return tableName;
    }

    /**
     * Columns used by the dependency, empty if it uses the object as a whole
     */
    @NotNull
    @Property(viewable = true, order = 4)
    public String getFieldNames() {
        return String.join(", ", fieldNames);
    }

    /**
     * The object itself, if DBeaver knows its type
     */
    @Nullable
    @Property(viewable = true, order = 5)
    public DBSObject getTargetObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!targetResolved) {
            targetObject = findTargetObject(monitor);
            targetResolved = true;
        }
        return targetObject;
    }

    @Nullable
    @Override
    public String getDescription() {
        return null;
    }

    @Override
    public boolean isPersisted() {
        return true;
    }

    @NotNull
    @Override
    public DBSObject getParentObject() {
        return owner;
    }

    @Nullable
    @Override
    public DBPDataSource getDataSource() {
        return owner.getDataSource();
    }

    @NotNull
    @Override
    public DBPImage getObjectImage() {
        return kind.icon;
    }

    @NotNull
    @Override
    public String toString() {
        return kind.getTitle() + " " + (tableName == null ? getName() : tableName + "." + getName());
    }

    @Nullable
    private DBSObject findTargetObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!(owner.getDataSource() instanceof GenericDataSource dataSource)) {
            return null;
        }
        if (packageName != null) {
            if (dataSource instanceof FireBirdDataSource firebirdDataSource) {
                FireBirdPackage routinePackage = DBUtils.findObject(firebirdDataSource.getFireBirdPackages(monitor), packageName);
                if (routinePackage == null) {
                    return null;
                }
                return routinePackage.getRoutines(monitor).stream()
                    .filter(routine -> routine.isFunction() == (kind == Kind.FUNCTION))
                    .filter(routine -> name.equals(routine.getName()))
                    .findFirst().orElse(null);
            }
            GenericPackage routinePackage = DBUtils.findObject(dataSource.getPackages(monitor), packageName);
            if (routinePackage == null) {
                return null;
            }
            return switch (kind) {
                case PROCEDURE -> findRoutine(routinePackage.getProceduresOnly(monitor));
                case FUNCTION -> findRoutine(routinePackage.getFunctionsOnly(monitor));
                default -> null;
            };
        }
        GenericTableBase table = tableName == null ? null : dataSource.getTable(monitor, tableName);
        return switch (kind) {
            case TABLE, VIEW -> dataSource.getTable(monitor, name);
            case PROCEDURE -> findRoutine(dataSource.getProceduresOnly(monitor));
            case FUNCTION -> findRoutine(dataSource.getFunctionsOnly(monitor));
            case SEQUENCE -> DBUtils.findObject(dataSource.getSequences(monitor), name);
            case DOMAIN -> dataSource.getLocalDataType(name);
            case COLLATION -> dataSource instanceof FireBirdDataSource firebirdDataSource
                ? DBUtils.findObject(firebirdDataSource.getCollations(monitor), name) : null;
            case EXCEPTION -> dataSource instanceof FireBirdDataSource firebirdDataSource
                ? firebirdDataSource.getException(monitor, name) : null;
            case PACKAGE, PACKAGE_BODY -> dataSource instanceof FireBirdDataSource firebirdDataSource
                ? DBUtils.findObject(firebirdDataSource.getFireBirdPackages(monitor), name)
                : DBUtils.findObject(dataSource.getPackages(monitor), name);
            case DATABASE_TRIGGER -> DBUtils.findObject(dataSource.getTriggers(monitor), name);
            case TABLE_TRIGGER -> table == null ? null : DBUtils.findObject(table.getTriggers(monitor), name);
            // The generic constraint cache contains unique keys only; CHECKs are represented by their backing triggers.
            case CHECK_CONSTRAINT -> table == null || backingTriggerName == null
                ? null : DBUtils.findObject(table.getTriggers(monitor), backingTriggerName);
            case COMPUTED_COLUMN -> table == null ? null : table.getAttribute(monitor, name);
            case INDEX -> table == null ? null : DBUtils.findObject(table.getIndexes(monitor), name);
            default -> null;
        };
    }

    @Nullable
    private GenericProcedure findRoutine(@Nullable Collection<? extends GenericProcedure> routines) {
        DBSProcedureType type = kind == Kind.FUNCTION ? DBSProcedureType.FUNCTION : DBSProcedureType.PROCEDURE;
        return CommonUtils.safeCollection(routines).stream()
            .filter(routine -> routine.getProcedureType() == type && name.equals(routine.getName()))
            .findFirst().orElse(null);
    }

    /**
     * Reads the objects the given object depends on, or the objects that depend on it.
     *
     * @param owner       object whose dependencies are read
     * @param objectTypes types of the object in RDB$DEPENDENCIES, e.g. both table and view for a relation
     * @param dependents  true for the objects that depend on the given object ("Used by"),
     *                    false for the objects the given object depends on ("Depends on")
     */
    @NotNull
    public static List<FireBirdDependency> readDependencies(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSObject owner,
        @NotNull int[] objectTypes,
        boolean dependents
    ) throws DBException {
        try (JDBCSession session = DBUtils.openMetaSession(monitor, owner, FireBirdMessages.task_load_object_dependencies)) {
            return readDependencies(session, owner, objectTypes, dependents);
        } catch (SQLException e) {
            throw new DBException("Error reading dependencies of " + owner.getName(), e);
        }
    }

    @NotNull
    static List<FireBirdDependency> readDependencies(
        @NotNull JDBCSession session,
        @NotNull DBSObject owner,
        @NotNull int[] objectTypes,
        boolean dependents
    ) throws SQLException {
        boolean supportsPackages = owner.getDataSource() instanceof GenericDataSource dataSource
            && dataSource.isServerVersionAtLeast(3, 0);
        DBSObject parent = owner.getParentObject();
        String ownerPackage = parent instanceof DBSPackage || parent instanceof FireBirdPackage ? parent.getName() : null;
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            getDependenciesQuery(objectTypes, dependents, supportsPackages, ownerPackage))) {
            dbStat.setString(1, owner.getName());
            if (supportsPackages && !dependents && ownerPackage != null) {
                dbStat.setString(2, ownerPackage);
            }
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                // RDB$DEPENDENCIES has a row per used column; collect them into one dependency per object
                Map<DependencyKey, FireBirdDependency> dependencies = new LinkedHashMap<>();
                while (dbResult.next()) {
                    FireBirdDependency dependency = createDependency(owner, dbResult);
                    if (dependency == null) {
                        continue;
                    }
                    DependencyKey key = new DependencyKey(dependency.kind, dependency.name, dependency.tableName, dependency.packageName);
                    FireBirdDependency existing = dependencies.putIfAbsent(key, dependency);
                    String fieldName = JDBCUtils.safeGetStringTrimmed(dbResult, "FIELD_NAME");
                    if (CommonUtils.isNotEmpty(fieldName)) {
                        (existing == null ? dependency : existing).fieldNames.add(fieldName);
                    }
                }
                return new ArrayList<>(dependencies.values());
            }
        }
    }

    /**
     * The query reads one side of RDB$DEPENDENCIES and resolves internal objects to the objects they belong to:
     * computed fields to their column, CHECK triggers to their constraint and index expressions to their table.
     */
    @NotNull
    static String getDependenciesQuery(@NotNull int[] objectTypes, boolean dependents) {
        return getDependenciesQuery(objectTypes, dependents, false, null);
    }

    @NotNull
    static String getDependenciesQuery(
        @NotNull int[] objectTypes,
        boolean dependents,
        boolean supportsPackages,
        @Nullable String ownerPackage
    ) {
        String objName = dependents ? "D.RDB$DEPENDENT_NAME" : "D.RDB$DEPENDED_ON_NAME";
        String objType = dependents ? "D.RDB$DEPENDENT_TYPE" : "D.RDB$DEPENDED_ON_TYPE";
        String ownerName = dependents ? "D.RDB$DEPENDED_ON_NAME" : "D.RDB$DEPENDENT_NAME";
        String ownerType = dependents ? "D.RDB$DEPENDED_ON_TYPE" : "D.RDB$DEPENDENT_TYPE";
        String types = Arrays.stream(objectTypes).mapToObj(String::valueOf).collect(Collectors.joining(","));
        // RDB$PACKAGE_NAME identifies the dependent routine, not the object it depends on; absent before Firebird 3.
        String packageColumn = supportsPackages && dependents ? "D.RDB$PACKAGE_NAME" : "CAST(NULL AS VARCHAR(63))";
        String packageFilter = supportsPackages && !dependents
            ? " AND D.RDB$PACKAGE_NAME" + (ownerPackage == null ? " IS NULL" : "=?") : "";
        return "SELECT " + objName + " AS OBJECT_NAME," + objType + " AS OBJECT_TYPE,D.RDB$FIELD_NAME AS FIELD_NAME,\n" +
            "COALESCE(RF.RDB$RELATION_NAME,TR.RDB$RELATION_NAME,I.RDB$RELATION_NAME) AS TABLE_NAME,\n" +
            "CASE WHEN R.RDB$VIEW_BLR IS NOT NULL THEN 1 ELSE 0 END AS IS_VIEW,\n" +
            "RF.RDB$FIELD_NAME AS COLUMN_NAME,RC.RDB$CONSTRAINT_NAME AS CONSTRAINT_NAME," + packageColumn + " AS PACKAGE_NAME\n" +
            "FROM RDB$DEPENDENCIES D\n" +
            "LEFT JOIN RDB$RELATIONS R ON " + objType + " IN (" + TYPE_TABLE + "," + TYPE_VIEW +
            ") AND R.RDB$RELATION_NAME=" + objName + "\n" +
            "LEFT JOIN RDB$RELATION_FIELDS RF ON " + objType + "=" + TYPE_COMPUTED_FIELD +
            " AND RF.RDB$FIELD_SOURCE=" + objName + "\n" +
            "LEFT JOIN RDB$TRIGGERS TR ON " + objType + "=" + TYPE_TRIGGER + " AND TR.RDB$TRIGGER_NAME=" + objName + "\n" +
            "LEFT JOIN RDB$CHECK_CONSTRAINTS CC ON " + objType + "=" + TYPE_TRIGGER + " AND CC.RDB$TRIGGER_NAME=" + objName + "\n" +
            "LEFT JOIN RDB$RELATION_CONSTRAINTS RC ON RC.RDB$CONSTRAINT_NAME=CC.RDB$CONSTRAINT_NAME" +
            " AND RC.RDB$CONSTRAINT_TYPE='CHECK'\n" +
            "LEFT JOIN RDB$INDICES I ON " + objType + " IN (" + TYPE_INDEX_EXPRESSION + "," + TYPE_INDEX + "," +
            TYPE_INDEX_CONDITION + ") AND I.RDB$INDEX_NAME=" + objName + "\n" +
            "WHERE " + ownerName + "=? AND " + ownerType + " IN (" + types + ")" + packageFilter + "\n" +
            "ORDER BY 2,1,3";
    }

    @Nullable
    private static FireBirdDependency createDependency(@NotNull DBSObject owner, @NotNull JDBCResultSet dbResult) {
        String objectName = JDBCUtils.safeGetStringTrimmed(dbResult, "OBJECT_NAME");
        if (CommonUtils.isEmpty(objectName)) {
            return null;
        }
        int objectType = JDBCUtils.safeGetInt(dbResult, "OBJECT_TYPE");
        String tableName = JDBCUtils.safeGetStringTrimmed(dbResult, "TABLE_NAME");
        String columnName = JDBCUtils.safeGetStringTrimmed(dbResult, "COLUMN_NAME");
        String constraintName = JDBCUtils.safeGetStringTrimmed(dbResult, "CONSTRAINT_NAME");
        String packageName = JDBCUtils.safeGetStringTrimmed(dbResult, "PACKAGE_NAME");
        return switch (objectType) {
            case TYPE_TABLE, TYPE_VIEW -> new FireBirdDependency(owner, objectName,
                objectType == TYPE_VIEW || JDBCUtils.safeGetBoolean(dbResult, "IS_VIEW") ? Kind.VIEW : Kind.TABLE, null);
            case TYPE_TRIGGER -> {
                if (constraintName != null) {
                    yield new FireBirdDependency(owner, constraintName, Kind.CHECK_CONSTRAINT, tableName, null, objectName);
                }
                yield tableName == null
                    ? new FireBirdDependency(owner, objectName, Kind.DATABASE_TRIGGER, null)
                    : new FireBirdDependency(owner, objectName, Kind.TABLE_TRIGGER, tableName);
            }
            case TYPE_COMPUTED_FIELD -> columnName == null
                ? new FireBirdDependency(owner, objectName, Kind.OTHER, null)
                : new FireBirdDependency(owner, columnName, Kind.COMPUTED_COLUMN, tableName);
            case TYPE_PROCEDURE -> new FireBirdDependency(owner, objectName, Kind.PROCEDURE, null, packageName);
            case TYPE_FUNCTION -> new FireBirdDependency(owner, objectName, Kind.FUNCTION, null, packageName);
            case TYPE_INDEX_EXPRESSION, TYPE_INDEX, TYPE_INDEX_CONDITION ->
                new FireBirdDependency(owner, objectName, Kind.INDEX, tableName);
            case TYPE_EXCEPTION -> new FireBirdDependency(owner, objectName, Kind.EXCEPTION, null);
            case TYPE_DOMAIN -> new FireBirdDependency(owner, objectName, Kind.DOMAIN, null);
            case TYPE_GENERATOR -> new FireBirdDependency(owner, objectName, Kind.SEQUENCE, null);
            case TYPE_PACKAGE -> new FireBirdDependency(owner, objectName, Kind.PACKAGE, null);
            case TYPE_PACKAGE_BODY -> new FireBirdDependency(owner, objectName, Kind.PACKAGE_BODY, null);
            case TYPE_COLLATION -> new FireBirdDependency(owner, objectName, Kind.COLLATION, null);
            default -> new FireBirdDependency(owner, objectName, Kind.OTHER, null);
        };
    }

    private record DependencyKey(
        @NotNull Kind kind,
        @NotNull String name,
        @Nullable String tableName,
        @Nullable String packageName
    ) {
    }
}
