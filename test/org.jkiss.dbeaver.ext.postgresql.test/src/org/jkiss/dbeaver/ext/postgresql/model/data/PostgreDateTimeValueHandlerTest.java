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
package org.jkiss.dbeaver.ext.postgresql.model.data;

import org.jkiss.dbeaver.ext.postgresql.PostgreConstants;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCDateTimeValueHandler;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.sql.Types;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.TimeZone;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PostgreDateTimeValueHandlerTest extends DBeaverUnitTest {

    private final DBSTypedObject column = mock(DBSTypedObject.class);
    private final PostgreDateTimeValueHandler handler = new PostgreDateTimeValueHandler(mock(DBDFormatSettings.class));

    @Test
    public void getValueDisplayString_whenTimestamptzInNativeFormat_thenKeepsOffset() {
        // PgJDBC reports timestamptz columns as Types.TIMESTAMP
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP);
        when(column.getTypeName()).thenReturn(PostgreConstants.TYPE_TIMESTAMPTZ);
        SimpleDateFormat nativeFormat = JDBCDateTimeValueHandler.DEFAULT_DATETIME_TZ_FORMAT.get();
        TimeZone originalZone = nativeFormat.getTimeZone();
        try {
            nativeFormat.setTimeZone(TimeZone.getTimeZone("GMT+02:00"));
            Timestamp value = Timestamp.from(Instant.parse("2026-10-14T11:12:34.841Z"));

            Assertions.assertEquals(
                "'2026-10-14 13:12:34.841 +0200'",
                handler.getValueDisplayString(column, value, DBDDisplayFormat.NATIVE)
            );
        } finally {
            nativeFormat.setTimeZone(originalZone);
        }
    }

    @Test
    public void getValueDisplayString_whenTimestampInNativeFormat_thenNoOffset() {
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP);
        when(column.getTypeName()).thenReturn(PostgreConstants.TYPE_TIMESTAMP);

        Assertions.assertEquals(
            "'2026-10-14 13:12:34.841'",
            handler.getValueDisplayString(column, Timestamp.valueOf("2026-10-14 13:12:34.841"), DBDDisplayFormat.NATIVE)
        );
    }
}
