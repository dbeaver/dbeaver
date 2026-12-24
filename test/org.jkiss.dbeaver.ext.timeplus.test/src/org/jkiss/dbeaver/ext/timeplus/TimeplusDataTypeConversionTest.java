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
package org.jkiss.dbeaver.ext.timeplus;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.timeplus.model.TimeplusSQLDialect;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Types;

public class TimeplusDataTypeConversionTest extends DBeaverUnitTest {

    private final TimeplusSQLDialect dialect = new TimeplusSQLDialect();

    @Test
    public void vendorNumericTypesKeepTheirSize() {
        Assertions.assertEquals("int16", convert("int2", Types.SMALLINT));
        Assertions.assertEquals("int32", convert("int4", Types.INTEGER));
        Assertions.assertEquals("int64", convert("int8", Types.BIGINT));
        Assertions.assertEquals("float64", convert("float8", Types.DOUBLE));
    }

    @Test
    public void oneByteInt8IsNotWidened() {
        Assertions.assertEquals("int8", convert("Int8", Types.TINYINT));
    }

    @Test
    public void unsignedAndSinglePrecisionTypesAreLeftToGenericMapping() {
        Assertions.assertNull(convert("uint32", Types.INTEGER));
        Assertions.assertNull(convert("BIGINT UNSIGNED", Types.BIGINT));
        Assertions.assertNull(convert("float4", Types.REAL));
    }

    @Nullable
    private String convert(@NotNull String typeName, int typeId) {
        DBSTypedObject type = Mockito.mock(DBSTypedObject.class);
        Mockito.when(type.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(type.getTypeName()).thenReturn(typeName);
        Mockito.when(type.getTypeID()).thenReturn(typeId);
        return dialect.convertExternalDataType(dialect, type, null);
    }
}
