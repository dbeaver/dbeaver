/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2013-2015 Denis Forveille (titou10.titou10@gmail.com)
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
package org.jkiss.dbeaver.ext.db2.editors;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.db2.model.*;
import org.jkiss.dbeaver.ext.db2.model.fed.DB2Nickname;
import org.jkiss.dbeaver.ext.db2.model.module.DB2Module;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;

/**
 * DB2 Object type used by Search, Content Assist and object dependency resolution
 *
 * @author Denis Forveille
 */
public final class DB2ObjectType extends AbstractObjectType {
    private static final Log LOG = Log.getLog(DB2ObjectType.class);
    private static final String SPLIT_DOT = "\\.";
    private static final Registry<DB2ObjectType> TYPES = new Registry<>(DB2ObjectType[]::new);

    public static final DB2ObjectType ALIAS = new DB2ObjectType("ALIAS", DBIcon.TREE_SYNONYM, DB2Alias.class,
        (monitor, schema, name) -> schema.getAliasCache().getObject(monitor, schema, name));
    public static final DB2ObjectType CHECK = new DB2ObjectType("CHECK", DBIcon.TREE_CONSTRAINT, DB2TableCheckConstraint.class,
        (monitor, schema, name) -> schema.getCheckCache().getObject(monitor, schema, name));
    public static final DB2ObjectType COLUMN = new DB2ObjectType("COLUMN", DBIcon.TREE_COLUMN, DB2TableColumn.class, null);
    public static final DB2ObjectType FOREIGN_KEY = new DB2ObjectType("FOREIGN_KEY", DBIcon.TREE_FOREIGN_KEY, DB2TableForeignKey.class,
        (monitor, schema, name) -> schema.getAssociationCache().getObject(monitor, schema, name));
    public static final DB2ObjectType MODULE = new DB2ObjectType("MODULE", DBIcon.TREE_PACKAGE, DB2Module.class,
        (monitor, schema, name) -> schema.getModuleCache().getObject(monitor, schema, name));
    public static final DB2ObjectType MQT = new DB2ObjectType("MQT", DBIcon.TREE_TABLE, DB2MaterializedQueryTable.class,
        (monitor, schema, name) -> schema.getMaterializedQueryTableCache().getObject(monitor, schema, name));
    public static final DB2ObjectType INDEX = new DB2ObjectType("INDEX", DBIcon.TREE_INDEX, DB2Index.class,
        (monitor, schema, name) -> schema.getIndexCache().getObject(monitor, schema, name));
    public static final DB2ObjectType NICKNAME = new DB2ObjectType("NICKNAME", DBIcon.TREE_SYNONYM, DB2View.class,
        (monitor, schema, name) -> schema.getNicknameCache().getObject(monitor, schema, name, DB2Nickname.class));
    public static final DB2ObjectType PACKAGE = new DB2ObjectType("PACKAGE", DBIcon.TREE_PACKAGE, DB2Package.class,
        (monitor, schema, name) -> schema.getPackageCache().getObject(monitor, schema, name));
    public static final DB2ObjectType PROCEDURE = new DB2ObjectType("PROCEDURE", DBIcon.TREE_PROCEDURE, DB2Routine.class,
        (monitor, schema, name) -> {
            String[] tokens = name.split(SPLIT_DOT);
            if (tokens.length == 1) {
                return schema.getProcedureCache().getObject(monitor, schema, tokens[0]);
            }
            DB2Module module = schema.getModuleCache().getObject(monitor, schema, tokens[0]);
            return module.getProcedureCache().getObject(monitor, module, tokens[1]);
        });
    public static final DB2ObjectType REFERENCE = new DB2ObjectType("REFERENCE", DBIcon.TREE_REFERENCE, DB2TableReference.class,
        (monitor, schema, name) -> schema.getReferenceCache().getObject(monitor, schema, name));
    public static final DB2ObjectType ROUTINE = new DB2ObjectType("ROUTINE", DBIcon.TREE_PROCEDURE, DB2Routine.class,
        DB2ObjectType::findRoutine);
    public static final DB2ObjectType SCHEMA = new DB2ObjectType("SCHEMA", DBIcon.TREE_SCHEMA, DB2Schema.class, null);
    public static final DB2ObjectType SEQUENCE = new DB2ObjectType("SEQUENCE", DBIcon.TREE_SEQUENCE, DB2Sequence.class,
        (monitor, schema, name) -> schema.getSequenceCache().getObject(monitor, schema, name));
    public static final DB2ObjectType TABLE = new DB2ObjectType("TABLE", DBIcon.TREE_TABLE, DB2Table.class,
        (monitor, schema, name) -> schema.getTableCache().getObject(monitor, schema, name));
    public static final DB2ObjectType TABLESPACE = new DB2ObjectType("TABLESPACE", DBIcon.TREE_TABLESPACE, DB2Tablespace.class, null);
    public static final DB2ObjectType TRIGGER = new DB2ObjectType("TRIGGER", DBIcon.TREE_TABLE, DB2Trigger.class,
        (monitor, schema, name) -> schema.getTriggerCache().getObject(monitor, schema, name));
    public static final DB2ObjectType UDF = new DB2ObjectType("UDF", DBIcon.TREE_PROCEDURE, DB2Routine.class,
        (monitor, schema, name) -> {
            String[] tokens = name.split(SPLIT_DOT);
            if (tokens.length == 1) {
                return schema.getUdfCache().getObject(monitor, schema, tokens[0]);
            }
            DB2Module module = schema.getModuleCache().getObject(monitor, schema, tokens[0]);
            return module.getFunctionCache().getObject(monitor, module, tokens[1]);
        });
    public static final DB2ObjectType UDT = new DB2ObjectType("UDT", DBIcon.TREE_DATA_TYPE, DB2DataType.class,
        (monitor, schema, name) -> {
            String[] tokens = name.split(SPLIT_DOT);
            if (tokens.length == 1) {
                return schema.getUdtCache().getObject(monitor, schema, tokens[0]);
            }
            DB2Module module = schema.getModuleCache().getObject(monitor, schema, tokens[0]);
            return module.getTypeCache().getObject(monitor, module, tokens[1]);
        });
    public static final DB2ObjectType UNIQUE_KEY = new DB2ObjectType("UNIQUE_KEY", DBIcon.TREE_UNIQUE_KEY, DB2TableUniqueKey.class,
        (monitor, schema, name) -> schema.getConstraintCache().getObject(monitor, schema, name));
    public static final DB2ObjectType VIEW = new DB2ObjectType("VIEW", DBIcon.TREE_VIEW, DB2View.class,
        (monitor, schema, name) -> schema.getViewCache().getObject(monitor, schema, name, DB2View.class));
    public static final DB2ObjectType VARIABLE = new DB2ObjectType("VARIABLE", DBIcon.TREE_ATTRIBUTE, DB2Variable.class,
        (monitor, schema, name) -> {
            DB2Variable variable = schema.getVariable(monitor, name);
            if (variable == null && schema.getModuleCache() != null) {
                String[] tokens = name.split(SPLIT_DOT);
                if (tokens.length > 1) {
                    DB2Module module = schema.getModuleCache().getObject(monitor, schema, tokens[0]);
                    variable = module == null ? null : module.getVariableCache().getObject(monitor, module, tokens[1]);
                }
            }
            return variable;
        });
    public static final DB2ObjectType XML_SCHEMA = new DB2ObjectType("XML_SCHEMA", DBIcon.TREE_DATA_TYPE, DB2XMLSchema.class,
        (monitor, schema, name) -> schema.getXmlSchemaCache().getObject(monitor, schema, name));

    @FunctionalInterface
    private interface SchemaObjectFinder {
        @Nullable
        DBSObject findObject(@NotNull DBRProgressMonitor monitor, @NotNull DB2Schema schema, @NotNull String name) throws DBException;
    }

    @Nullable
    private final SchemaObjectFinder finder;

    private DB2ObjectType(
        @NotNull String name,
        @NotNull DBPImage image,
        @NotNull Class<? extends DBSObject> typeClass,
        @Nullable SchemaObjectFinder finder
    ) {
        super(name, null, image, typeClass);
        this.finder = finder;
        TYPES.register(this);
    }

    @NotNull
    public static DB2ObjectType valueOf(@NotNull String id) {
        return TYPES.valueOf(id);
    }

    @NotNull
    public static DB2ObjectType[] values() {
        return TYPES.values();
    }

    @Nullable
    public static DB2ObjectType getByType(@Nullable String typeName) {
        return TYPES.get(typeName);
    }

    @NotNull
    @Override
    public String toString() {
        return name();
    }

    public boolean isBrowsable() {
        return finder != null || this == COLUMN || this == TABLESPACE;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DB2DataSource db2DataSource,
        @NotNull String objectName
    ) throws DBException {
        return this == TABLESPACE ? db2DataSource.getTablespace(monitor, objectName) : null;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DB2Schema schema,
        @NotNull String objectName
    ) throws DBException {
        return finder == null ? null : finder.findObject(monitor, schema, objectName);
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DB2Table db2Table,
        @NotNull String objectName
    ) throws DBException {
        return this == COLUMN ? db2Table.getAttribute(monitor, objectName) : null;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DB2View db2View,
        @NotNull String objectName
    ) throws DBException {
        return this == COLUMN ? db2View.getAttribute(monitor, objectName) : null;
    }

    @Nullable
    private static DB2Routine findRoutine(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DB2Schema schema,
        @NotNull String name
    ) throws DBException {
        // Resolve functions before procedures and methods in both schema and module caches.
        String[] tokens = name.split(SPLIT_DOT);
        if (tokens.length == 1) {
            DB2Routine routine = schema.getUdfCache().getObject(monitor, schema, tokens[0]);
            if (routine == null) {
                routine = schema.getProcedureCache().getObject(monitor, schema, tokens[0]);
            }
            return routine != null ? routine : schema.getMethodCache().getObject(monitor, schema, tokens[0]);
        }
        DB2Module module = schema.getModuleCache().getObject(monitor, schema, tokens[0]);
        DB2Routine routine = module.getFunctionCache().getObject(monitor, module, tokens[1]);
        if (routine == null) {
            routine = module.getProcedureCache().getObject(monitor, module, tokens[1]);
        }
        return routine != null ? routine : module.getMethodCache().getObject(monitor, module, tokens[1]);
    }

    @NotNull
    public static Object resolveObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DB2DataSource dataSource,
        @Nullable String objectTypeName,
        @NotNull String objectOwner,
        @NotNull String objectName
    ) throws DBException {
        DB2ObjectType objectType = DB2ObjectType.getByType(objectTypeName);
        if (objectType == null) {
            LOG.debug("Unrecognized object type: " + objectTypeName);
            return objectName;
        }
        if (!objectType.isBrowsable()) {
            LOG.debug("Unsupported object type: " + objectTypeName);
            return objectName;
        }
        final DB2Schema schema = dataSource.getSchema(monitor, objectOwner);
        if (schema == null) {
            LOG.debug("Schema '" + objectOwner + "' not found");
            return objectName;
        }
        final DBSObject object = objectType.findObject(monitor, schema, objectName);
        if (object == null) {
            LOG.debug(objectTypeName + " '" + objectName + "' not found in '" + schema.getName() + "'");
            return objectName;
        }
        return object;
    }
}
