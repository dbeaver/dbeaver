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
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;

import java.sql.Types;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;

public class OpenEdgeDataTypeCacheTest extends DBeaverUnitTest {

    private final OpenEdgeDataTypeCache cache = assertInstanceOf(
        OpenEdgeDataTypeCache.class,
        new OpenEdgeMetaModel().createDataTypeCache(mock(GenericStructContainer.class)));

    @Test
    public void clobTypesListedAsLongVarcharBecomeClob() {
        assertType("clob", Types.LONGVARCHAR, Types.CLOB, DBPDataKind.CONTENT);
        assertType("lvarchar", Types.LONGVARCHAR, Types.CLOB, DBPDataKind.CONTENT);
    }

    @Test
    public void otherTypesAreUnchanged() {
        assertType("varchar", Types.VARCHAR, Types.VARCHAR, DBPDataKind.STRING);
        assertType("lvarbinary", Types.LONGVARBINARY, Types.LONGVARBINARY, DBPDataKind.BINARY);
    }

    private void assertType(@NotNull String name, int reportedType, int expectedType, @NotNull DBPDataKind expectedKind) {
        GenericDataType type = cache.makeDataType(mock(JDBCResultSet.class), name, reportedType);
        assertEquals(expectedType, type.getTypeID(), name);
        assertEquals(expectedKind, type.getDataKind(), name);
    }
}
