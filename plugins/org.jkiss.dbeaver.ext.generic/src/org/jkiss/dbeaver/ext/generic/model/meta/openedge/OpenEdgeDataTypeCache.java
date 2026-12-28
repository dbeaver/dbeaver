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
package org.jkiss.dbeaver.ext.generic.model.meta.openedge;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.model.GenericDataType;
import org.jkiss.dbeaver.ext.generic.model.GenericDataTypeCache;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;

import java.sql.Types;

/**
 * The OpenEdge driver lists CLOB types as LONGVARCHAR but returns {@link java.sql.Clob} values for them.
 * Result sets call the type "clob", table metadata calls it "lvarchar".
 */
class OpenEdgeDataTypeCache extends GenericDataTypeCache {

    private static final String TYPE_CLOB = "clob";
    private static final String TYPE_LVARCHAR = "lvarchar";

    OpenEdgeDataTypeCache(@NotNull GenericStructContainer owner) {
        super(owner);
    }

    @NotNull
    @Override
    protected GenericDataType makeDataType(@NotNull JDBCResultSet dbResult, @NotNull String name, int valueType) {
        if (TYPE_CLOB.equalsIgnoreCase(name) || TYPE_LVARCHAR.equalsIgnoreCase(name)) {
            valueType = Types.CLOB;
        }
        return super.makeDataType(dbResult, name, valueType);
    }
}
