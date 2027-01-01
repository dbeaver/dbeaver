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
package org.jkiss.dbeaver.model.impl.data.formatters;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.text.ParseException;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class DateTimeDataFormatterTest extends DBeaverUnitTest {

    private static final String OPTIONAL_NANOS_PATTERN = "yyyy-MM-dd HH:mm:ss[.fffffffff]";

    private static DateTimeDataFormatter formatter(String pattern, String timezone) {
        return formatter(pattern, timezone, Locale.US);
    }

    private static DateTimeDataFormatter formatter(String pattern, String timezone, Locale locale) {
        Map<String, Object> props = new HashMap<>();
        props.put(DateTimeDataFormatter.PROP_PATTERN, pattern);
        if (timezone != null) {
            props.put(DateTimeDataFormatter.PROP_TIMEZONE, timezone);
        }
        DateTimeDataFormatter formatter = new DateTimeDataFormatter();
        formatter.init(null, locale, props);
        return formatter;
    }

    private static LocalDateTime dateTime(int nanos) {
        return LocalDateTime.of(2022, 12, 16, 9, 9, 9, nanos);
    }

    private static Timestamp utcTimestamp(int nanos) {
        return Timestamp.from(dateTime(nanos).toInstant(ZoneOffset.UTC));
    }

    @Test
    public void fractionKeepsLeadingZerosWithTimezone() {
        DateTimeDataFormatter formatter = formatter(OPTIONAL_NANOS_PATTERN, "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09.080000000", formatter.formatValue(utcTimestamp(80_000_000)));
        Assertions.assertEquals("2022-12-16 09:09:09.080000000", formatter.formatValue(dateTime(80_000_000)));
        Assertions.assertEquals("2022-12-16 09:09:09.000000123", formatter.formatValue(utcTimestamp(123)));
        Assertions.assertEquals("2022-12-16 09:09:09.000000123", formatter.formatValue(dateTime(123)));
    }

    @Test
    public void zeroNanosOmitOptionalFractionWithTimezone() {
        DateTimeDataFormatter formatter = formatter(OPTIONAL_NANOS_PATTERN, "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09", formatter.formatValue(utcTimestamp(0)));
        Assertions.assertEquals("2022-12-16 09:09:09", formatter.formatValue(dateTime(0)));
    }

    @Test
    public void timezoneOutputMatchesNoTimezoneOutput() {
        // Without a timezone a Timestamp goes through ExtendedDateFormat in the default timezone
        DateTimeDataFormatter withZone = formatter(OPTIONAL_NANOS_PATTERN, ZoneId.systemDefault().getId());
        DateTimeDataFormatter withoutZone = formatter(OPTIONAL_NANOS_PATTERN, null);
        for (int nanos : new int[]{0, 123, 80_000_000, 500_000_000, 999_999_999}) {
            Timestamp value = utcTimestamp(nanos);
            Assertions.assertEquals(withoutZone.formatValue(value), withZone.formatValue(value), "nanos " + nanos);
        }
    }

    @Test
    public void namesUseChosenLocale() throws ParseException {
        // Two locales, so at least one of them is not the default locale
        Map<Locale, String> expected = Map.of(
            Locale.GERMANY, "Freitag 16 Dezember 2022 09:09:09",
            Locale.FRANCE, "vendredi 16 décembre 2022 09:09:09");
        for (Map.Entry<Locale, String> entry : expected.entrySet()) {
            for (String timezone : new String[]{"UTC", null}) {
                DateTimeDataFormatter formatter = formatter("EEEE dd MMMM yyyy HH:mm:ss[.fff]", timezone, entry.getKey());
                String zeroNanos = entry.getValue();
                String millis = zeroNanos + ".080";
                Assertions.assertEquals(zeroNanos, formatter.formatValue(dateTime(0)));
                Assertions.assertEquals(millis, formatter.formatValue(dateTime(80_000_000)));
                Assertions.assertEquals(dateTime(0), formatter.parseValue(zeroNanos, LocalDateTime.class));
                Assertions.assertEquals(dateTime(80_000_000), formatter.parseValue(millis, LocalDateTime.class));
            }
            DateTimeDataFormatter formatter = formatter("EEEE dd MMMM yyyy HH:mm:ss", "UTC", entry.getKey());
            Assertions.assertEquals(entry.getValue(), formatter.formatValue(utcTimestamp(0)));
        }
    }

    @Test
    public void pastedIsoYearsStayIsoInThaiLocale() throws ParseException {
        // Text with date and time is read by java.time first, so its year is an ISO year,
        // although the calendar of this locale is Buddhist
        Locale thai = Locale.of("th", "TH");
        DateTimeDataFormatter seconds = formatter("yyyy-MM-dd HH:mm:ss", null, thai);
        DateTimeDataFormatter fraction = formatter("yyyy-MM-dd HH:mm:ss[.fff]", null, thai);
        DateTimeDataFormatter offset = formatter("yyyy-MM-dd HH:mm:ss.fff Z", null, thai);
        for (Class<?> typeHint : new Class<?>[]{null, Timestamp.class}) {
            Assertions.assertEquals(dateTime(0), seconds.parseValue("2022-12-16 09:09:09", typeHint));
            Assertions.assertEquals(LocalDateTime.of(2024, 2, 29, 9, 9, 9), seconds.parseValue("2024-02-29 09:09:09", typeHint));
            Assertions.assertEquals(LocalDateTime.of(9999, 12, 31, 0, 0), seconds.parseValue("9999-12-31 00:00:00", typeHint));
            Assertions.assertEquals(dateTime(123_456_789), fraction.parseValue("2022-12-16 09:09:09.123456789", typeHint));
            Assertions.assertEquals(
                dateTime(123_000_000).atOffset(ZoneOffset.UTC),
                offset.parseValue("2022-12-16 09:09:09.123 +0000", typeHint));
        }
    }

    @Test
    public void thaiNamesRoundTripWithIsoYears() throws ParseException {
        // java.time values, and all values when a timezone is set, are printed with ISO years.
        // A java.util.Date without a timezone is printed with a Buddhist year and is not covered here
        Locale thai = Locale.of("th", "TH");
        String text = "16 ธันวาคม 2022 09:09:09";
        DateTimeDataFormatter withoutZone = formatter("dd MMMM yyyy HH:mm:ss", null, thai);
        Assertions.assertEquals(text, withoutZone.formatValue(dateTime(0)));
        Assertions.assertEquals(dateTime(0), withoutZone.parseValue(text, null));
        Assertions.assertEquals(dateTime(0), withoutZone.parseValue(text, LocalDateTime.class));
        DateTimeDataFormatter withZone = formatter("dd MMMM yyyy HH:mm:ss", "UTC", thai);
        Assertions.assertEquals(text, withZone.formatValue(utcTimestamp(0)));
        Assertions.assertEquals(dateTime(0), withZone.parseValue(text, null));
    }

    @Test
    public void zeroNanosKeepEnclosingOptionalSection() throws ParseException {
        DateTimeDataFormatter formatter = formatter("yyyy-MM-dd[ HH:mm:ss[.fffffffff]]", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09", formatter.formatValue(dateTime(0)));
        Assertions.assertEquals("2022-12-16 09:09:09.080000000", formatter.formatValue(dateTime(80_000_000)));
        Assertions.assertEquals(dateTime(0), formatter.parseValue(formatter.formatValue(dateTime(0)), LocalDateTime.class));
    }

    @Test
    public void zeroNanosKeepTokensAroundDroppedSection() throws ParseException {
        DateTimeDataFormatter quoted = formatter("yyyy-MM-dd HH:mm:ss'A'[.fffffffff]'B'", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09AB", quoted.formatValue(dateTime(0)));
        Assertions.assertEquals("2022-12-16 09:09:09A.080000000B", quoted.formatValue(dateTime(80_000_000)));
        Assertions.assertEquals(dateTime(0), quoted.parseValue(quoted.formatValue(dateTime(0)), LocalDateTime.class));
        DateTimeDataFormatter letters = formatter("yyyy-MM-dd HH:mm[.fff]m", "UTC");
        Assertions.assertEquals("2022-12-16 09:099", letters.formatValue(dateTime(0)));
        Assertions.assertEquals("2022-12-16 09:09.0809", letters.formatValue(dateTime(80_000_000)));
    }

    @Test
    public void zeroNanosKeepOptionalSectionWithAnotherField() throws ParseException {
        DateTimeDataFormatter formatter = formatter("yyyy-MM-dd HH:mm:ss[.fff Z]", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09.000 +0000", formatter.formatValue(dateTime(0)));
        Assertions.assertEquals("2022-12-16 09:09:09.080 +0000", formatter.formatValue(dateTime(80_000_000)));
        for (int nanos : new int[]{0, 80_000_000}) {
            OffsetDateTime value = dateTime(nanos).atOffset(ZoneOffset.UTC);
            Assertions.assertEquals(value, formatter.parseValue(formatter.formatValue(dateTime(nanos)), OffsetDateTime.class));
        }
    }

    @Test
    public void sqlTimeKeepsClockTimeWithTimezone() {
        Time value = Time.valueOf("21:09:09");
        for (String timezone : new String[]{null, "UTC", "Asia/Tokyo"}) {
            Assertions.assertEquals("09:09 PM", formatter("hh:mm a", timezone).formatValue(value), "timezone " + timezone);
        }
    }

    @Test
    public void sqlTimeMatchesLocalTimeWithTimezone() {
        LocalTime localTime = LocalTime.of(21, 9, 9, 80_000_000);
        Time value = new Time(Time.valueOf("21:09:09").getTime() + 80);
        for (String timezone : new String[]{null, "UTC", "Asia/Tokyo"}) {
            DateTimeDataFormatter formatter = formatter("HH:mm:ss.fff", timezone);
            Assertions.assertEquals("21:09:09.080", formatter.formatValue(value), "timezone " + timezone);
            Assertions.assertEquals("21:09:09.080", formatter.formatValue(localTime), "timezone " + timezone);
        }
    }

    @Test
    public void sqlDateKeepsCalendarDayWithTimezone() {
        Date value = Date.valueOf("2022-12-16");
        for (String timezone : new String[]{null, "UTC", "Asia/Tokyo"}) {
            Assertions.assertEquals("16/12/2022", formatter("dd/MM/yyyy", timezone).formatValue(value), "timezone " + timezone);
        }
    }

    @Test
    public void fractionWidthFollowsPattern() {
        DateTimeDataFormatter millis = formatter("yyyy-MM-dd HH:mm:ss.fff", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09.080", millis.formatValue(dateTime(80_123_456)));
        Assertions.assertEquals("2022-12-16 09:09:09.000", millis.formatValue(dateTime(0)));
        DateTimeDataFormatter centis = formatter("yyyy-MM-dd HH:mm:ss.ff", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09.08", centis.formatValue(dateTime(80_123_456)));
        Assertions.assertEquals("2022-12-16 09:09:09.08", centis.formatValue(utcTimestamp(80_123_456)));
    }

    @Test
    public void fractionIsParsedAsFractionOfSecond() throws ParseException {
        DateTimeDataFormatter formatter = formatter(OPTIONAL_NANOS_PATTERN, "UTC");
        Assertions.assertEquals(dateTime(80_000_000), formatter.parseValue("2022-12-16 09:09:09.080", LocalDateTime.class));
        Assertions.assertEquals(dateTime(80_000_000), formatter.parseValue("2022-12-16 09:09:09.08", LocalDateTime.class));
        Assertions.assertEquals(dateTime(500_000_000), formatter.parseValue("2022-12-16 09:09:09.5", LocalDateTime.class));
        Assertions.assertEquals(dateTime(123), formatter.parseValue("2022-12-16 09:09:09.000000123", LocalDateTime.class));
        Assertions.assertEquals(dateTime(0), formatter.parseValue("2022-12-16 09:09:09", LocalDateTime.class));
    }

    @Test
    public void fractionFollowedByFieldRoundTrips() throws ParseException {
        DateTimeDataFormatter adjacent = formatter("yyyy-MM-dd HH:mm.fffss", "UTC");
        Assertions.assertEquals("2022-12-16 09:09.08009", adjacent.formatValue(dateTime(80_000_000)));
        Assertions.assertEquals(dateTime(80_000_000), adjacent.parseValue("2022-12-16 09:09.08009", LocalDateTime.class));
        DateTimeDataFormatter optional = formatter("yyyy-MM-dd HH:mm[.fff]ss", "UTC");
        Assertions.assertEquals(dateTime(80_000_000), optional.parseValue("2022-12-16 09:09.08009", LocalDateTime.class));
        Assertions.assertEquals(dateTime(0), optional.parseValue("2022-12-16 09:0909", LocalDateTime.class));
    }

    @Test
    public void fractionFollowedByDigitLiteralRoundTrips() throws ParseException {
        DateTimeDataFormatter unquoted = formatter("yyyy-MM-dd HH:mm:ss[.fff000]", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09.080000", unquoted.formatValue(dateTime(80_000_000)));
        Assertions.assertEquals(dateTime(80_000_000), unquoted.parseValue("2022-12-16 09:09:09.080000", LocalDateTime.class));
        Assertions.assertEquals("2022-12-16 09:09:09", unquoted.formatValue(dateTime(0)));
        Assertions.assertEquals(dateTime(0), unquoted.parseValue("2022-12-16 09:09:09", LocalDateTime.class));
        DateTimeDataFormatter quoted = formatter("yyyy-MM-dd HH:mm:ss.fff'0'", "UTC");
        Assertions.assertEquals("2022-12-16 09:09:09.0800", quoted.formatValue(dateTime(80_000_000)));
        Assertions.assertEquals(dateTime(80_000_000), quoted.parseValue("2022-12-16 09:09:09.0800", LocalDateTime.class));
        // A literal apostrophe cannot hold digits, so the fraction stays flexible
        DateTimeDataFormatter apostrophe = formatter("yyyy-MM-dd HH:mm:ss.fff''", "UTC");
        Assertions.assertEquals(dateTime(80_000_000), apostrophe.parseValue("2022-12-16 09:09:09.08'", LocalDateTime.class));
    }

    @Test
    public void patternsWithoutFractionAreUnchanged() {
        LocalDateTime value = dateTime(80_123_456);
        for (String pattern : new String[]{"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm:ss"}) {
            Assertions.assertEquals(
                DateTimeFormatter.ofPattern(pattern).format(value),
                formatter(pattern, "UTC").formatValue(value),
                pattern);
        }
        // A quoted 'f' is a literal, not a fraction
        Assertions.assertEquals("2022-12-16 f09", formatter("yyyy-MM-dd 'f'HH", "UTC").formatValue(value));
    }

    @Test
    public void fractionBeforeOffsetOrTextAcceptsAnyPrecision() throws ParseException {
        OffsetDateTime expected = dateTime(80_000_000).atOffset(ZoneOffset.UTC);
        DateTimeDataFormatter iso = formatter("yyyy-MM-dd'T'HH:mm:ss[.fffffffff]XXX", "UTC");
        Assertions.assertEquals(expected, iso.parseValue("2022-12-16T09:09:09.08Z", OffsetDateTime.class));
        Assertions.assertEquals(expected, iso.parseValue("2022-12-16T09:09:09.080+00:00", OffsetDateTime.class));
        Assertions.assertEquals(dateTime(0).atOffset(ZoneOffset.UTC), iso.parseValue("2022-12-16T09:09:09Z", OffsetDateTime.class));
        DateTimeDataFormatter rfc = formatter("yyyy-MM-dd HH:mm:ss.fffZ", "UTC");
        Assertions.assertEquals(expected, rfc.parseValue("2022-12-16 09:09:09.08+0000", OffsetDateTime.class));
        Assertions.assertEquals(
            dateTime(123_456_789).atOffset(ZoneOffset.UTC),
            rfc.parseValue("2022-12-16 09:09:09.123456789+0000", OffsetDateTime.class));
        // The input is the formatted value with a shorter fraction
        for (String letters : new String[]{"z", "a", "G", "E", "EEEE"}) {
            DateTimeDataFormatter text = formatter("yyyy-MM-dd HH:mm:ss.fff" + letters, "UTC");
            String input = text.formatValue(dateTime(80_000_000)).replace(".080", ".08");
            Assertions.assertEquals(dateTime(80_000_000), text.parseValue(input, LocalDateTime.class), input);
        }
    }

    @Test
    public void fractionNextToFieldKeepsItsWidth() throws ParseException {
        // The month name starts with a digit in Japanese ("12月") and the narrow weekday in Azerbaijani ("5")
        String[][] cases = {
            {"yyyyMMddHHmmssfff", "en-US"},
            {"yyyy-MM-dd HH:mm:ss.fffMMM", "ja"},
            {"yyyy-MM-dd HH:mm:ss.fffEEEEE", "az"},
        };
        for (String[] testCase : cases) {
            DateTimeDataFormatter formatter = formatter(testCase[0], "UTC", Locale.forLanguageTag(testCase[1]));
            for (int nanos : new int[]{0, 80_000_000}) {
                Assertions.assertEquals(
                    dateTime(nanos),
                    formatter.parseValue(formatter.formatValue(dateTime(nanos)), LocalDateTime.class),
                    testCase[0] + ", " + testCase[1] + ", nanos " + nanos);
            }
        }
        Assertions.assertEquals("20221216090909080", formatter("yyyyMMddHHmmssfff", "UTC").formatValue(dateTime(80_000_000)));
    }

    @Test
    public void zeroNanosOutputParsesBackWhenTextAfterSectionLooksLikeFraction() throws ParseException {
        for (String pattern : new String[]{"HH:mm:ss[.fff].dd.MM.yyyy", "yyyy-MM-dd HH:mm:ss[ fff] yyyy"}) {
            DateTimeDataFormatter formatter = formatter(pattern, "UTC");
            for (int nanos : new int[]{0, 80_000_000}) {
                Assertions.assertEquals(
                    dateTime(nanos),
                    formatter.parseValue(formatter.formatValue(dateTime(nanos)), LocalDateTime.class),
                    pattern + ", nanos " + nanos);
            }
        }
    }

    @Test
    public void quotedZIsNotAnOffset() throws ParseException {
        Timestamp value = Timestamp.valueOf(dateTime(80_000_000));
        for (String fraction : new String[]{".SSS", ".fff"}) {
            String pattern = "yyyy-MM-dd'T'HH:mm:ss" + fraction + "'Z'";
            // Without a timezone a Timestamp is printed in the default timezone
            DateTimeDataFormatter withoutZone = formatter(pattern, null);
            Assertions.assertEquals("2022-12-16T09:09:09.080Z", withoutZone.formatValue(value));
            Assertions.assertEquals(dateTime(80_000_000), withoutZone.parseValue(withoutZone.formatValue(value), null), pattern);
            DateTimeDataFormatter utc = formatter(pattern, "UTC");
            Assertions.assertEquals("2022-12-16T09:09:09.080Z", utc.formatValue(utcTimestamp(80_000_000)));
            Assertions.assertEquals(dateTime(80_000_000), utc.parseValue("2022-12-16T09:09:09.080Z", null), pattern);
        }
    }

    @Test
    public void explicitOffsetIsKept() throws ParseException {
        OffsetDateTime expected = dateTime(0).atOffset(ZoneOffset.ofHours(2));
        String[][] cases = {
            {"yyyy-MM-dd HH:mm:ssXXX", "2022-12-16 09:09:09+02:00"},
            {"yyyy-MM-dd HH:mm:ss Z", "2022-12-16 09:09:09 +0200"},
            {"yyyy-MM-dd HH:mm:ss 'Z'Z", "2022-12-16 09:09:09 Z+0200"},
            {"yyyy-MM-dd HH:mm:ss[ XXX]", "2022-12-16 09:09:09 +02:00"},
        };
        for (String[] testCase : cases) {
            for (String timezone : new String[]{null, "UTC"}) {
                Assertions.assertEquals(expected, formatter(testCase[0], timezone).parseValue(testCase[1], null), testCase[0]);
            }
        }
    }

    @Test
    public void optionalOffsetMayBeMissing() throws ParseException {
        for (String pattern : new String[]{"yyyy-MM-dd HH:mm:ss[.fff][ Z]", "yyyy-MM-dd HH:mm:ss[.fff][ XXX]"}) {
            Assertions.assertEquals(dateTime(80_000_000), formatter(pattern, null).parseValue("2022-12-16 09:09:09.080", null), pattern);
        }
    }
}
