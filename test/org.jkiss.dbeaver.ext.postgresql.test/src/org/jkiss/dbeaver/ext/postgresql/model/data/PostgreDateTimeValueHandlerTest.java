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
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.FutureTask;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PostgreDateTimeValueHandlerTest extends DBeaverUnitTest {

    private final DBSTypedObject column = mock(DBSTypedObject.class);
    private final PostgreDateTimeValueHandler handler = new PostgreDateTimeValueHandler(mock(DBDFormatSettings.class));

    @Test
    public void nativeFormatKeepsTimestamptzLocalTimeAndOffset() {
        // PgJDBC reports timestamptz columns as Types.TIMESTAMP
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP);
        when(column.getTypeName()).thenReturn(PostgreConstants.TYPE_TIMESTAMPTZ);
        TimeZone originalZone = TimeZone.getDefault();
        try {
            // Before 1911 Europe/Paris used +00:09:21, which an hours-and-minutes offset cannot express
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"));
            Assertions.assertEquals(
                "'2026-10-14 13:12:34.841+02:00'",
                handler.getValueDisplayString(column, Timestamp.from(Instant.parse("2026-10-14T11:12:34.841Z")), DBDDisplayFormat.NATIVE)
            );
            Assertions.assertEquals(
                "'1905-01-01 00:09:21.000+00:09:21'",
                handler.getValueDisplayString(column, Timestamp.from(Instant.parse("1905-01-01T00:00:00Z")), DBDDisplayFormat.NATIVE)
            );

            // java.util.Date uses the Julian calendar before 1582-10-15, so the date must not move
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            Assertions.assertEquals(
                "'1582-10-04 12:00:00.000+00:00'",
                handler.getValueDisplayString(column, Timestamp.valueOf("1582-10-04 12:00:00"), DBDDisplayFormat.NATIVE)
            );
        } finally {
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    public void nativeFormatIgnoresDefaultLocaleForTimestamptz() throws Exception {
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP);
        when(column.getTypeName()).thenReturn(PostgreConstants.TYPE_TIMESTAMPTZ);
        TimeZone originalZone = TimeZone.getDefault();
        Locale originalLocale = Locale.getDefault();
        try {
            // With the Thai locale SimpleDateFormat uses the Buddhist calendar, so the year would be 2569
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"));
            Locale.setDefault(Locale.forLanguageTag("th-TH"));
            // The handler caches its format per thread, so a new thread is needed to create it with this locale
            FutureTask<String> task = new FutureTask<>(() ->
                handler.getValueDisplayString(column, Timestamp.from(Instant.parse("2026-10-14T11:12:34.841Z")), DBDDisplayFormat.NATIVE));
            new Thread(task).start();
            Assertions.assertEquals("'2026-10-14 13:12:34.841+02:00'", task.get());
        } finally {
            Locale.setDefault(originalLocale);
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    public void nativeFormatOmitsOffsetForTimestamp() {
        when(column.getTypeID()).thenReturn(Types.TIMESTAMP);
        when(column.getTypeName()).thenReturn(PostgreConstants.TYPE_TIMESTAMP);

        Assertions.assertEquals(
            "'2026-10-14 13:12:34.841'",
            handler.getValueDisplayString(column, Timestamp.valueOf("2026-10-14 13:12:34.841"), DBDDisplayFormat.NATIVE)
        );
    }
}
