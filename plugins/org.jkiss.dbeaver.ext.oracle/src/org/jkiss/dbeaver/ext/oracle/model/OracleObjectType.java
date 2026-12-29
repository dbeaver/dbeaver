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
package org.jkiss.dbeaver.ext.oracle.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;

import java.util.HashMap;
import java.util.Map;

public final class OracleObjectType extends AbstractObjectType {
    private static final Log log = Log.getLog(OracleObjectType.class);
    private static final Registry<OracleObjectType> TYPES = new Registry<>(OracleObjectType[]::new);
    private static final Map<String, OracleObjectType> TYPES_BY_NAME = new HashMap<>();

    public static final OracleObjectType CLUSTER = new OracleObjectType("CLUSTER");
    public static final OracleObjectType CONSTRAINT =
        new OracleObjectType("CONSTRAINT", DBIcon.TREE_CONSTRAINT, OracleTableConstraint.class, null);
    public static final OracleObjectType CONSUMER_GROUP = new OracleObjectType("CONSUMER GROUP");
    public static final OracleObjectType CONTEXT = new OracleObjectType("CONTEXT");
    public static final OracleObjectType DIRECTORY = new OracleObjectType("DIRECTORY");
    public static final OracleObjectType EVALUATION_CONTEXT = new OracleObjectType("EVALUATION CONTEXT");
    public static final OracleObjectType FOREIGN_KEY =
        new OracleObjectType("FOREIGN KEY", DBIcon.TREE_FOREIGN_KEY, OracleTableForeignKey.class, null);
    public static final OracleObjectType FUNCTION = new OracleObjectType("FUNCTION", DBIcon.TREE_PROCEDURE, OracleProcedureStandalone.class,
        (monitor, schema, name) -> schema.getProceduresCache().getObject(monitor, schema, name));
    public static final OracleObjectType UDF = new OracleObjectType("UDF", DBIcon.TREE_PROCEDURE, OracleProcedureStandalone.class,
        FUNCTION.finder);
    public static final OracleObjectType INDEX = new OracleObjectType("INDEX", DBIcon.TREE_INDEX, OracleTableIndex.class,
        (monitor, schema, name) -> schema.getIndexCache().getObject(monitor, schema, name));
    public static final OracleObjectType INDEX_PARTITION = new OracleObjectType("INDEX PARTITION");
    public static final OracleObjectType INDEXTYPE = new OracleObjectType("INDEXTYPE");
    public static final OracleObjectType JAVA_CLASS = new OracleObjectType("JAVA CLASS", DBIcon.TREE_JAVA_CLASS, OracleJavaClass.class,
        (monitor, schema, name) -> schema.javaCache.getObject(monitor, schema, name));
    public static final OracleObjectType JAVA_DATA = new OracleObjectType("JAVA DATA");
    public static final OracleObjectType JAVA_RESOURCE = new OracleObjectType("JAVA RESOURCE");
    public static final OracleObjectType JOB = new OracleObjectType("JOB");
    public static final OracleObjectType JOB_CLASS = new OracleObjectType("JOB CLASS");
    public static final OracleObjectType LIBRARY = new OracleObjectType("LIBRARY");
    public static final OracleObjectType LOB = new OracleObjectType("LOB", "CONTENT", null, DBSObject.class, null, true);
    public static final OracleObjectType MATERIALIZED_VIEW =
        new OracleObjectType("MATERIALIZED VIEW", DBIcon.TREE_VIEW, DBSObject.class, null);
    public static final OracleObjectType OPERATOR = new OracleObjectType("OPERATOR");
    public static final OracleObjectType PACKAGE = new OracleObjectType("PACKAGE", DBIcon.TREE_PACKAGE, OraclePackage.class,
        (monitor, schema, name) -> schema.getPackageCache().getObject(monitor, schema, name));
    public static final OracleObjectType PACKAGE_BODY =
        new OracleObjectType("PACKAGE BODY", DBIcon.TREE_PACKAGE, OraclePackage.class, PACKAGE.finder);
    public static final OracleObjectType PROCEDURE =
        new OracleObjectType("PROCEDURE", DBIcon.TREE_PROCEDURE, OracleProcedureStandalone.class, FUNCTION.finder);
    public static final OracleObjectType PROGRAM = new OracleObjectType("PROGRAM");
    public static final OracleObjectType QUEUE = new OracleObjectType("QUEUE", null, OracleQueue.class,
        (monitor, schema, name) -> schema.queueCache.getObject(monitor, schema, name));
    public static final OracleObjectType RULE = new OracleObjectType("RULE");
    public static final OracleObjectType RULE_SET = new OracleObjectType("RULE SET");
    public static final OracleObjectType SCHEDULE = new OracleObjectType("SCHEDULE");
    public static final OracleObjectType SEQUENCE = new OracleObjectType("SEQUENCE", DBIcon.TREE_SEQUENCE, OracleSequence.class,
        (monitor, schema, name) -> schema.sequenceCache.getObject(monitor, schema, name));
    public static final OracleObjectType SYNONYM = new OracleObjectType("SYNONYM", DBIcon.TREE_SYNONYM, OracleSynonym.class,
        (monitor, schema, name) -> schema.synonymCache.getObject(monitor, schema, name));
    public static final OracleObjectType TABLE = new OracleObjectType("TABLE", DBIcon.TREE_TABLE, OracleTable.class,
        (monitor, schema, name) -> schema.getTableCache().getObject(monitor, schema, name));
    public static final OracleObjectType TABLE_PARTITION = new OracleObjectType("TABLE PARTITION");
    public static final OracleObjectType TRIGGER = new OracleObjectType("TRIGGER", DBIcon.TREE_TRIGGER, OracleTrigger.class,
        (monitor, schema, name) -> {
            OracleTableTrigger trigger = schema.getTableTriggerCache().getObject(monitor, schema, name);
            return trigger != null ? trigger : schema.triggerCache.getObject(monitor, schema, name);
        });
    public static final OracleObjectType TYPE = new OracleObjectType("TYPE", DBIcon.TREE_DATA_TYPE, OracleDataType.class,
        (monitor, schema, name) -> schema.getDataTypeCache().getObject(monitor, schema, name));
    public static final OracleObjectType TYPE_BODY =
        new OracleObjectType("TYPE BODY", DBIcon.TREE_DATA_TYPE, OracleDataType.class, TYPE.finder);
    public static final OracleObjectType VIEW = new OracleObjectType("VIEW", DBIcon.TREE_VIEW, OracleView.class,
        (monitor, schema, name) -> schema.getTableCache().getObject(monitor, schema, name, OracleView.class));
    public static final OracleObjectType WINDOW = new OracleObjectType("WINDOW");
    public static final OracleObjectType WINDOW_GROUP = new OracleObjectType("WINDOW GROUP");
    public static final OracleObjectType XML_SCHEMA = new OracleObjectType("XML SCHEMA");
    public static final OracleObjectType SCHEMA =
        new OracleObjectType("SCHEMA", "SCHEMA", DBIcon.TREE_SCHEMA, OracleSchema.class, (monitor, schema, name) -> schema, false);

    @FunctionalInterface
    private interface ObjectFinder {
        @Nullable
        DBSObject findObject(
            @NotNull DBRProgressMonitor monitor,
            @NotNull OracleSchema schema,
            @NotNull String objectName
        ) throws DBException;
    }

    @Nullable
    private final ObjectFinder finder;
    private final boolean isRealType;

    private OracleObjectType(@NotNull String typeName) {
        this(typeName, null, DBSObject.class, null);
    }

    private OracleObjectType(
        @NotNull String typeName,
        @Nullable DBPImage image,
        @NotNull Class<? extends DBSObject> typeClass,
        @Nullable ObjectFinder finder
    ) {
        this(typeName.replace(' ', '_'), typeName, image, typeClass, finder, true);
    }

    private OracleObjectType(
        @NotNull String id,
        @NotNull String typeName,
        @Nullable DBPImage image,
        @NotNull Class<? extends DBSObject> typeClass,
        @Nullable ObjectFinder finder,
        boolean isRealType
    ) {
        super(id, typeName, null, image, typeClass);
        this.finder = finder;
        this.isRealType = isRealType;
        TYPES.register(this);
        TYPES_BY_NAME.put(typeName, this);
    }

    @NotNull
    public static OracleObjectType valueOf(@NotNull String id) {
        return TYPES.valueOf(id);
    }

    @NotNull
    public static OracleObjectType[] values() {
        return TYPES.values();
    }

    @Nullable
    public static OracleObjectType getByType(@Nullable String typeName) {
        return TYPES_BY_NAME.get(typeName);
    }

    public boolean isBrowsable() {
        return finder != null;
    }

    public boolean isRealType() {
        return isRealType;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull OracleSchema schema,
        @NotNull String objectName
    ) throws DBException {
        return finder == null ? null : finder.findObject(monitor, schema, objectName);
    }

    @NotNull
    public static Object resolveObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull OracleDataSource dataSource,
        @Nullable String dbLink,
        @Nullable String objectTypeName,
        @NotNull String objectOwner,
        @NotNull String objectName
    ) throws DBException {
        if (dbLink != null) {
            return objectName;
        }
        OracleObjectType objectType = OracleObjectType.getByType(objectTypeName);
        if (objectType == null) {
            log.debug("Unrecognized Oracle object type: " + objectTypeName);
            return objectName;
        }
        if (!objectType.isBrowsable()) {
            log.debug("Unsupported Oracle object type: " + objectTypeName);
            return objectName;
        }
        final OracleSchema schema = dataSource.getSchema(monitor, objectOwner);
        if (schema == null) {
            log.debug("Schema '" + objectOwner + "' not found");
            return objectName;
        }
        final DBSObject object = objectType.findObject(monitor, schema, objectName);
        if (object == null) {
            log.debug(objectTypeName + " '" + objectName + "' not found in '" + schema.getName() + "'");
            return objectName;
        }
        return object;
    }

    @NotNull
    @Override
    public String toString() {
        return getTypeName();
    }
}
