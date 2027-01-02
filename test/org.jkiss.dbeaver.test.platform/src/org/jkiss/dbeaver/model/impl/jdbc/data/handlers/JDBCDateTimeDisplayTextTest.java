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
package org.jkiss.dbeaver.model.impl.jdbc.data.handlers;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.data.DBDDataFormatterProfile;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.impl.data.formatters.DateTimeDataFormatter;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import static org.mockito.Mockito.*;

/**
 * Text typed or pasted in the data editor when the JVM and Data Formats timezones differ
 */
public class JDBCDateTimeDisplayTextTest extends DBeaverUnitTest {
    private static final String PATTERN = "yyyy-MM-dd HH:mm:ss";

    private final TimeZone jvmZone = TimeZone.getDefault();
    private final DBCSession session = mock(DBCSession.class);
    private final DBSTypedObject column = mock(DBSTypedObject.class);
    private final DBDFormatSettings settings = mock(DBDFormatSettings.class);
    private final JDBCDateTimeValueHandler handler = new JDBCDateTimeValueHandler(settings);

    @AfterEach
    public void restoreTimeZone() {
        TimeZone.setDefault(jvmZone);
    }

    @ParameterizedTest
    @CsvSource({
        "Europe/Berlin, UTC, 2022-12-16 09:09:09, 2022-12-16 08:09:09, 2022-12-16 08:09:05",
        "UTC, Asia/Tokyo, 2022-12-16 08:09:09, 2022-12-16 17:09:09, 2022-12-16 17:09:05",
        "America/New_York, Asia/Kolkata, 2022-12-16 03:09:09, 2022-12-16 13:39:09, 2022-12-16 13:39:05"
    })
    public void savesEditedTextInDisplayTimezone(
        @NotNull String jvm,
        @NotNull String display,
        @NotNull String stored,
        @NotNull String shown,
        @NotNull String edited
    ) throws Exception {
        for (int typeId : new int[]{Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE}) {
            useFormatter(jvm, typeId, PATTERN, display);
            Timestamp original = Timestamp.valueOf(stored);
            Assertions.assertEquals(shown, handler.getValueDisplayString(column, original, DBDDisplayFormat.EDIT));

            Object value = handler.getValueFromDisplayText(session, column, edited, false, true);
            JDBCPreparedStatement statement = mock(JDBCPreparedStatement.class);
            handler.bindValueObject(session, statement, column, 0, value);

            verify(statement).setTimestamp(1, Timestamp.from(original.toInstant().minusSeconds(4)));
            Assertions.assertEquals(edited, handler.getValueDisplayString(column, value, DBDDisplayFormat.EDIT));
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // An offset in the text wins over the timezone
        "yyyy-MM-dd HH:mm:ss Z    | UTC           | 2022-12-16 08:09:05 +0530 | 2022-12-16T02:39:05Z",
        "yyyy-MM-dd HH:mm:ssXXX   | UTC           | 2022-12-16 08:09:05+05:30 | 2022-12-16T02:39:05Z",
        "yyyy-MM-dd HH:mm:ss      | UTC           | 2022-12-16 08:09:05 +0530 | 2022-12-16T02:39:05Z",
        "yyyy-MM-dd HH:mm:ss      | Asia/Tokyo    | 2022-12-16 08:09:05Z      | 2022-12-16T08:09:05Z",
        "yyyy-MM-dd HH:mm:ss      | UTC           | 2022-12-16 08:09:05.1-05  | 2022-12-16T13:09:05Z",
        "yyyy-MM-dd HH:mm:ss.SSS  | UTC           | 2022-12-16 08:09:05.080+05:30 | 2022-12-16T02:39:05.080Z",
        "yyyy-MM-dd hh:mm:ss a    | UTC           | 2022-12-16 08:09:05 PM -05:00 | 2022-12-17T01:09:05Z",
        "yyyy-MM-dd               | UTC           | 2022-12-05                | 2022-12-05T00:00:00Z",
        // Other text after the pattern is ignored
        "yyyy-MM-dd HH:mm:ss      | Asia/Tokyo    | 2022-12-16 08:09:05.123   | 2022-12-15T23:09:05Z",
        "yyyy-MM-dd HH:mm:ss[XXX] | Asia/Tokyo    | 2022-12-16 08:09:05       | 2022-12-15T23:09:05Z",
        "yyyy-MM-dd HH:mm:ss''Z'' | Asia/Tokyo    | 2022-12-16 08:09:05Z      | 2022-12-15T23:09:05Z",
        "yyyy-MM-dd HH:mm:ss.SSS  | UTC           | 2022-12-16 08:09:05.080   | 2022-12-16T08:09:05.080Z",
        "yyyy-MM-dd               | Asia/Tokyo    | 2022-12-16                | 2022-12-15T15:00:00Z",
        "yyyy-MM-dd HH:mm:ss      | UTC           | 0001-01-01 00:00:00       | 0001-01-01T00:00:00Z",
        // The name of a zone can end with an offset too
        "yyyy-MM-dd HH:mm:ss z    | UTC           | 2022-12-16 08:09:05 UTC+05:30 | 2022-12-16T02:39:05Z",
        "yyyy-MM-dd z             | UTC           | 2022-12-16 GMT+03:00      | 2022-12-15T21:00:00Z",
        // Clocks go forward, then back
        "yyyy-MM-dd HH:mm:ss      | Europe/Berlin | 2022-03-27 02:30:00       | 2022-03-27T01:30:00Z",
        "yyyy-MM-dd HH:mm:ss      | Europe/Berlin | 2022-10-30 02:30:00       | 2022-10-30T01:30:00Z"
    })
    public void readsDisplayTextAsInstant(
        @NotNull String pattern,
        @NotNull String display,
        @NotNull String text,
        @NotNull String expected
    ) throws Exception {
        useFormatter("America/New_York", Types.TIMESTAMP, pattern.replace("''", "'"), display);
        Assertions.assertEquals(
            Timestamp.from(Instant.parse(expected)),
            handler.getValueFromDisplayText(session, column, text, false, true)
        );
    }

    @ParameterizedTest
    @CsvSource({
        "z, Asia/Shanghai, 2022-12-16T01:09:09Z, 2022-12-16 09:09:09 CST",
        "z, Asia/Kolkata, 2022-12-16T03:39:09Z, 2022-12-16 09:09:09 IST",
        "zzzz, Europe/Dublin, 2022-07-16T08:09:09Z, 2022-07-16 09:09:09 Irish Standard Time",
        "z, Etc/GMT-3, 2022-12-16T06:09:09Z, 2022-12-16 09:09:09 GMT+03:00",
        "zzzz, Etc/GMT+5, 2022-12-16T14:09:09Z, 2022-12-16 09:09:09 GMT-05:00",
        // Clocks go back
        "z, America/Havana, 2022-11-06T04:30:00Z, 2022-11-06 00:30:00 CDT",
        "z, America/Havana, 2022-11-06T05:30:00Z, 2022-11-06 00:30:00 CST"
    })
    public void readsBackZoneName(
        @NotNull String zoneName,
        @NotNull String display,
        @NotNull String instant,
        @NotNull String shown
    ) throws Exception {
        useFormatter(display, Types.TIMESTAMP, PATTERN + " " + zoneName, display);
        Timestamp value = Timestamp.from(Instant.parse(instant));
        Assertions.assertEquals(shown, handler.getValueDisplayString(column, value, DBDDisplayFormat.EDIT));
        Assertions.assertEquals(value, handler.getValueFromDisplayText(session, column, shown, false, true));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
        // No timezone is set
        "TIMESTAMP, yyyy-MM-dd HH:mm:ss, null, 2022-12-16 08:09:05",
        "TIMESTAMP, yyyy-MM-dd HH:mm:ss Z, null, 2022-12-16 08:09:05 +0530",
        "TIMESTAMP_WITH_TIMEZONE, yyyy-MM-dd HH:mm:ssXXX, null, 2022-12-16 08:09:05+05:30",
        "TIMESTAMP, yyyy-MM-dd, null, 2022-12-16",
        // Dates and times are displayed without conversion
        "DATE, yyyy-MM-dd, Asia/Tokyo, 2022-12-16",
        "DATE, yyyy-MM-dd HH:mm:ss, Asia/Tokyo, 2022-12-16 00:00:00",
        "TIME, HH:mm:ss, Asia/Tokyo, 08:09:05",
        "TIME, yyyy-MM-dd HH:mm:ss, Asia/Tokyo, 1970-01-01 08:09:05",
        "TIME_WITH_TIMEZONE, HH:mm:ss, Asia/Tokyo, 08:09:05",
        // The text does not match the pattern
        "TIMESTAMP, yyyy-MM-dd HH:mm:ss, Asia/Tokyo, infinity",
        "TIMESTAMP, yyyy-MM-dd HH:mm:ss, Asia/Tokyo, 16 Dec 2022 08:09:05",
        "TIMESTAMP, yyyy-MM-dd HH:mm:ss, Asia/Tokyo, ''",
        "TIMESTAMP, yyyy-MM-dd HH:mm:ss, Asia/Tokyo, null"
    })
    public void readsOtherDisplayTextAsBefore(
        @NotNull String typeName,
        @NotNull String pattern,
        @Nullable String display,
        @Nullable String text
    ) throws Exception {
        useFormatter("Europe/Berlin", Types.class.getField(typeName).getInt(null), pattern, display);
        Assertions.assertEquals(
            handler.getValueFromObject(session, column, text, false, true),
            handler.getValueFromDisplayText(session, column, text, false, true)
        );
    }

    @Test
    public void keepsNativeDisplayText() throws Exception {
        useFormatter("Europe/Berlin", Types.TIMESTAMP, PATTERN, "UTC");
        when(session.isUseNativeDateTimeFormat()).thenReturn(true);
        String text = "2022-12-16 08:09:05";
        Assertions.assertEquals(text, handler.getValueFromDisplayText(session, column, text, false, true));
    }

    @Test
    public void ignoresDisplayTimezoneForDriverAndImportStrings() throws Exception {
        useFormatter("Europe/Berlin", Types.TIMESTAMP, PATTERN, "UTC");
        Assertions.assertEquals(
            Timestamp.valueOf("2022-12-16 08:09:05"),
            handler.getValueFromObject(session, column, "2022-12-16 08:09:05", false, true)
        );
    }

    private void useFormatter(
        @NotNull String jvm,
        int typeId,
        @NotNull String pattern,
        @Nullable String display
    ) throws ReflectiveOperationException {
        TimeZone.setDefault(TimeZone.getTimeZone(jvm));
        when(column.getTypeID()).thenReturn(typeId);
        Map<String, Object> properties = new HashMap<>();
        properties.put(DateTimeDataFormatter.PROP_PATTERN, pattern);
        properties.put(DateTimeDataFormatter.PROP_TIMEZONE, display);
        DateTimeDataFormatter formatter = new DateTimeDataFormatter();
        formatter.init(column, Locale.US, properties);
        DBDDataFormatterProfile profile = mock(DBDDataFormatterProfile.class);
        when(settings.getDataFormatterProfile()).thenReturn(profile);
        when(profile.createFormatter(anyString(), same(column))).thenReturn(formatter);
        handler.refreshValueHandlerConfiguration(column);
    }
}
