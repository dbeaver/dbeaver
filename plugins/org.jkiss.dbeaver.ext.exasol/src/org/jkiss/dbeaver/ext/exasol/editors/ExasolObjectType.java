/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2016-2016 Karl Griesser (fullref@gmail.com)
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
package org.jkiss.dbeaver.ext.exasol.editors;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.exasol.model.*;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.impl.struct.AbstractObjectType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;

public final class ExasolObjectType extends AbstractObjectType {
    private static final Registry<ExasolObjectType> TYPES = new Registry<>(ExasolObjectType[]::new);

    public static final ExasolObjectType COLUMN = new ExasolObjectType("COLUMN", DBIcon.TREE_COLUMN, ExasolTableColumn.class);
    public static final ExasolObjectType SCHEMA = new ExasolObjectType("SCHEMA", DBIcon.TREE_SCHEMA, ExasolSchema.class);
    public static final ExasolObjectType TABLE = new ExasolObjectType("TABLE", DBIcon.TREE_TABLE, ExasolTable.class);
    public static final ExasolObjectType VIEW = new ExasolObjectType("VIEW", DBIcon.TREE_VIEW, ExasolView.class);
    public static final ExasolObjectType SCRIPT = new ExasolObjectType("SCRIPT", DBIcon.TREE_PROCEDURE, ExasolScript.class);
    public static final ExasolObjectType FOREIGNKEY =
        new ExasolObjectType("FOREIGNKEY", DBIcon.TREE_FOREIGN_KEY, ExasolTableForeignKey.class);
    public static final ExasolObjectType PRIMARYKEY =
        new ExasolObjectType("PRIMARYKEY", DBIcon.TREE_UNIQUE_KEY, ExasolTableUniqueKey.class);

    private ExasolObjectType(@NotNull String name, @NotNull DBPImage image, @NotNull Class<? extends DBSObject> typeClass) {
        super(name, null, image, typeClass);
        TYPES.register(this);
    }

    @NotNull
    public static ExasolObjectType valueOf(@NotNull String id) {
        return TYPES.valueOf(id);
    }

    @NotNull
    public static ExasolObjectType[] values() {
        return TYPES.values();
    }

    @Nullable
    public static ExasolObjectType getByType(@Nullable String typeName) {
        return TYPES.get(typeName);
    }

    @NotNull
    @Override
    public String toString() {
        return name();
    }

    public boolean isBrowsable() {
        return this == COLUMN || this == TABLE;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull ExasolDataSource exasolDataSource,
        @NotNull String objectName
    ) throws DBException {
        return null;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull ExasolSchema schema,
        @NotNull String objectName
    ) throws DBException {
        return this == TABLE ? schema.getTableCache().getObject(monitor, schema, objectName) : null;
    }

    @Nullable
    public DBSObject findObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull ExasolTable exasolTable,
        @NotNull String objectName
    ) throws DBException {
        return this == COLUMN ? exasolTable.getAttribute(monitor, objectName) : null;
    }
}
