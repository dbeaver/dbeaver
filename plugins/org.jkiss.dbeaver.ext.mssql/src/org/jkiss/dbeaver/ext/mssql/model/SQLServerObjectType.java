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
package org.jkiss.dbeaver.ext.mssql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;

import java.util.List;

/**
 * Object type
 */
public final class SQLServerObjectType extends AbstractObjectType {
    private static final Log log = Log.getLog(SQLServerObjectType.class);
    private static final Registry<SQLServerObjectType> TYPES = new Registry<>(SQLServerObjectType[]::new);

    public static final SQLServerObjectType AF = new SQLServerObjectType("AF", DBSObject.class, DBIcon.TREE_FUNCTION,
        "Aggregate function (CLR)");
    public static final SQLServerObjectType C = new SQLServerObjectType("C", SQLServerTableCheckConstraint.class, DBIcon.TREE_CONSTRAINT,
        "CHECK constraint");
    public static final SQLServerObjectType D = new SQLServerObjectType("D", DBSObject.class, DBIcon.TREE_CONSTRAINT,
        "DEFAULT (constraint or stand-alone)");
    public static final SQLServerObjectType F = new SQLServerObjectType("F", SQLServerTableForeignKey.class, DBIcon.TREE_CONSTRAINT,
        "FOREIGN KEY constraint");
    public static final SQLServerObjectType FN = new SQLServerObjectType("FN", SQLServerProcedure.class, DBIcon.TREE_FUNCTION,
        "SQL scalar function");
    public static final SQLServerObjectType FS = new SQLServerObjectType("FS", SQLServerProcedure.class, DBIcon.TREE_FUNCTION,
        "Assembly (CLR) scalar-function");
    public static final SQLServerObjectType FT = new SQLServerObjectType("FT", SQLServerProcedure.class, DBIcon.TREE_FUNCTION,
        "Assembly (CLR) table-valued function");
    public static final SQLServerObjectType IF = new SQLServerObjectType("IF", SQLServerProcedure.class, DBIcon.TREE_FUNCTION,
        "SQL inline table-valued function");
    public static final SQLServerObjectType IT = new SQLServerObjectType("IT", SQLServerTable.class, DBIcon.TREE_TABLE_SYSTEM,
        "Internal table");
    public static final SQLServerObjectType P = new SQLServerObjectType("P", SQLServerProcedure.class, DBIcon.TREE_PROCEDURE,
        "SQL Stored Procedure");
    public static final SQLServerObjectType PC = new SQLServerObjectType("PC", SQLServerProcedure.class, DBIcon.TREE_PROCEDURE,
        "Assembly (CLR) stored-procedure");
    public static final SQLServerObjectType PG = new SQLServerObjectType("PG", DBSObject.class, null, "Plan guide");
    public static final SQLServerObjectType PK = new SQLServerObjectType("PK", SQLServerTableUniqueKey.class, DBIcon.TREE_UNIQUE_KEY,
        "PRIMARY KEY constraint");
    public static final SQLServerObjectType R = new SQLServerObjectType("R", DBSObject.class, null, "Rule (old-style, stand-alone)");
    public static final SQLServerObjectType RF = new SQLServerObjectType("RF", DBSObject.class, DBIcon.TREE_PROCEDURE,
        "Replication-filter-procedure");
    public static final SQLServerObjectType S = new SQLServerObjectType("S", SQLServerTable.class, DBIcon.TREE_TABLE, "System base table");
    public static final SQLServerObjectType SN = new SQLServerObjectType("SN", SQLServerSynonym.class, DBIcon.TREE_SYNONYM, "Synonym");
    public static final SQLServerObjectType SQ = new SQLServerObjectType("SQ", DBSObject.class, null, "Service queue");
    public static final SQLServerObjectType TA = new SQLServerObjectType("TA", DBSObject.class, DBIcon.TREE_TRIGGER,
        "Assembly (CLR) DML trigger");
    public static final SQLServerObjectType TF = new SQLServerObjectType("TF", SQLServerProcedure.class, DBIcon.TREE_FUNCTION,
        "SQL table-valued-function");
    public static final SQLServerObjectType TR = new SQLServerObjectType("TR", SQLServerTableTrigger.class, DBIcon.TREE_TRIGGER,
        "SQL DML trigger");
    public static final SQLServerObjectType TT = new SQLServerObjectType("TT", DBSObject.class, DBIcon.TREE_DATA_TYPE, "Table type");
    public static final SQLServerObjectType U = new SQLServerObjectType("U", SQLServerTable.class, DBIcon.TREE_TABLE, "Table");
    public static final SQLServerObjectType UQ = new SQLServerObjectType("UQ", SQLServerTableUniqueKey.class, DBIcon.TREE_CONSTRAINT,
        "UNIQUE constraint");
    public static final SQLServerObjectType V = new SQLServerObjectType("V", SQLServerView.class, DBIcon.TREE_VIEW, "View");
    public static final SQLServerObjectType X = new SQLServerObjectType("X", SQLServerProcedure.class, DBIcon.TREE_PROCEDURE,
        "Extended stored procedure");
    public static final SQLServerObjectType SCHEMA = new SQLServerObjectType("SCHEMA", SQLServerSchema.class, DBIcon.TREE_SCHEMA,
        "Schema", false);

    private final boolean isRealType;

    private SQLServerObjectType(
        @NotNull String id,
        @NotNull Class<? extends DBSObject> theClass,
        @Nullable DBPImage icon,
        @NotNull String description
    ) {
        this(id, theClass, icon, description, true);
    }

    private SQLServerObjectType(
        @NotNull String id,
        @NotNull Class<? extends DBSObject> theClass,
        @Nullable DBPImage icon,
        @NotNull String description,
        boolean isRealType
    ) {
        super(id, description, description, icon, theClass);
        this.isRealType = isRealType;
        TYPES.register(this);
    }

    @NotNull
    public static SQLServerObjectType valueOf(@NotNull String id) {
        return TYPES.valueOf(id);
    }

    @NotNull
    public static SQLServerObjectType[] values() {
        return TYPES.values();
    }

    @NotNull
    @Override
    public String toString() {
        return name();
    }

    @NotNull
    public String getTypeID() {
        return name();
    }

    public boolean isRealType() {
        return isRealType;
    }

    /**
     * Finds and retrieves an object by name from the given SQL Server schema based on its type.
     * If the object type is unsupported or the schema is null, returns {@code null} and logs a debug message.
     *
     * @param monitor    the progress monitor for tracking progress of the operation.
     * @param schema     the schema to search in, can be {@code null}.
     * @param objectName the name of the object to find.
     * @return the found object, or {@code null} if not found or unsupported.
     * @throws DBException if an error occurs during the search.
     */
    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @Nullable SQLServerSchema schema,
        @NotNull String objectName
    ) throws DBException {
        if (schema == null) {
            log.debug("Null schema in table " + objectName + " search (" + name() + ")");
            return null;
        }

        Class<? extends DBSObject> theClass = getTypeClass();
        if (SQLServerSchema.class.isAssignableFrom(theClass)) {
            return schema;
        } else if (SQLServerTableBase.class.isAssignableFrom(theClass)) {
            return schema.getChild(monitor, objectName);
        } else if (SQLServerProcedure.class.isAssignableFrom(theClass)) {
            return schema.getProcedure(monitor, objectName);
        } else if (SQLServerSynonym.class.isAssignableFrom(theClass)) {
            SQLServerSynonym synonym = schema.getSynonym(monitor, objectName);
            return synonym;
        } else {
            log.debug("Unsupported object for SQL Server search: " + name());
            return null;
        }
    }

    @NotNull
    public static List<SQLServerObjectType> getTypesForClass(@NotNull Class<?> theClass) {
        return TYPES.getTypesForClass(theClass);
    }
}
