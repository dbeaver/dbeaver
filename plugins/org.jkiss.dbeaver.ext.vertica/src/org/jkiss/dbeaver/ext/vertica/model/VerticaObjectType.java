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
package org.jkiss.dbeaver.ext.vertica.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericObjectContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;

/**
 * VerticaObjectType
 */
public final class VerticaObjectType extends AbstractObjectType {
    private static final Log log = Log.getLog(VerticaObjectType.class);
    private static final Registry<VerticaObjectType> TYPES = new Registry<>(VerticaObjectType[]::new);

    public static final VerticaObjectType TABLE =
        new VerticaObjectType("TABLE", "Table", "Vertica table", VerticaTable.class, DBIcon.TREE_TABLE);
    public static final VerticaObjectType SYSTEM_TABLE =
        new VerticaObjectType("SYSTEM_TABLE", "System table", "Vertica system table", VerticaSystemTable.class, DBIcon.TREE_TABLE);
    public static final VerticaObjectType VIEW =
        new VerticaObjectType("VIEW", "View", "Vertica View", VerticaView.class, DBIcon.TREE_VIEW);
    public static final VerticaObjectType PROJECTION =
        new VerticaObjectType("PROJECTION", "Projection", "Vertica Projection", VerticaProjection.class, DBIcon.TREE_TABLE_INDEX);
    public static final VerticaObjectType NODE =
        new VerticaObjectType("NODE", "Node", "Vertica Node", VerticaNode.class, DBIcon.TREE_SERVERS);
    public static final VerticaObjectType SEQUENCE =
        new VerticaObjectType("SEQUENCE", "Sequence", "Vertica Sequence", VerticaSequence.class, DBIcon.TREE_SEQUENCE);

    private VerticaObjectType(
        @NotNull String id,
        @NotNull String type,
        @NotNull String description,
        @NotNull Class<? extends DBSObject> theClass,
        @NotNull DBPImage icon
    ) {
        super(id, type, description, icon, theClass);
        TYPES.register(this);
    }

    @NotNull
    public static VerticaObjectType valueOf(@NotNull String id) {
        return TYPES.valueOf(id);
    }

    @NotNull
    public static VerticaObjectType[] values() {
        return TYPES.values();
    }

    @NotNull
    @Override
    public String toString() {
        return name();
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
        if (GenericTable.class.isAssignableFrom(theClass) || VerticaView.class.isAssignableFrom(theClass)) {
            return schema.getChild(monitor, objectName);
        }
        if (schema instanceof VerticaSchema && VerticaProjection.class.isAssignableFrom(theClass)) {
            return ((VerticaSchema) schema).getProjection(monitor, objectName);
        }
        GenericDataSource dataSource = schema.getDataSource();
        if (dataSource instanceof VerticaDataSource && VerticaNode.class.isAssignableFrom(theClass)) {
            return (((VerticaDataSource) dataSource).getClusterNode(monitor, objectName));
        }

        log.debug("Unsupported object for Vertica search: " + name());
        return null;
    }
}
