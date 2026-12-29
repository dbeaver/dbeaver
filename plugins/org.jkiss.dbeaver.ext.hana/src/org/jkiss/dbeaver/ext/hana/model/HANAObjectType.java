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
package org.jkiss.dbeaver.ext.hana.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.generic.model.GenericObjectContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;

public final class HANAObjectType extends AbstractObjectType {
    private static final Log log = Log.getLog(HANAObjectType.class);
    private static final Registry<HANAObjectType> TYPES = new Registry<>(HANAObjectType[]::new);

    public static final HANAObjectType PROCEDURE =
        new HANAObjectType("PROCEDURE", "HANA procedure", HANAProcedure.class, DBIcon.TREE_PROCEDURE);
    public static final HANAObjectType SYNONYM = new HANAObjectType("SYNONYM", "HANA synonym", HANASynonym.class, DBIcon.TREE_SYNONYM);
    public static final HANAObjectType TABLE = new HANAObjectType("TABLE", "HANA table", GenericTable.class, DBIcon.TREE_TABLE);
    public static final HANAObjectType VIEW = new HANAObjectType("VIEW", "HANA view", HANAView.class, DBIcon.TREE_VIEW);
    public static final HANAObjectType SCHEMA = new HANAObjectType("SCHEMA", "HANA schema", HANASchema.class, DBIcon.TREE_SCHEMA);

    private HANAObjectType(
        @NotNull String type,
        @NotNull String description,
        @NotNull Class<? extends DBSObject> theClass,
        @NotNull DBPImage icon
    ) {
        super(type, description, icon, theClass);
        TYPES.register(this);
    }

    @NotNull
    public static HANAObjectType valueOf(@NotNull String id) {
        return TYPES.valueOf(id);
    }

    @NotNull
    public static HANAObjectType[] values() {
        return TYPES.values();
    }

    @NotNull
    @Override
    public String toString() {
        return getTypeName();
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @Nullable GenericObjectContainer schema,
        @NotNull String objectName
    ) throws DBException {
        if (schema == null) {
            log.debug("Null schema in table " + objectName + " search (" + objectName + ")");
            return null;
        }

        Class<? extends DBSObject> theClass = getTypeClass();
        if (GenericTable.class.isAssignableFrom(theClass) || HANAView.class.isAssignableFrom(theClass)) {
            return schema.getChild(monitor, objectName);
        } else if (HANAProcedure.class.isAssignableFrom(theClass)) {
            return schema.getProcedure(monitor, objectName);
        } else if (HANASynonym.class.isAssignableFrom(theClass)) {
            return schema.getSynonym(monitor, objectName);
        } else {
            log.debug("Unsupported object for SQL Server search: " + name());
            return null;
        }
    }
}
