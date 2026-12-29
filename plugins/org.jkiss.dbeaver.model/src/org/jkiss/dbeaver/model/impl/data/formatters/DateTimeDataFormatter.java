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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.data.DBDDataFormatter;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.time.ExtendedDateFormat;

import java.text.DateFormat;
import java.text.FieldPosition;
import java.text.ParseException;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalQuery;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class DateTimeDataFormatter implements DBDDataFormatter {

    public static final String PROP_PATTERN = "pattern";
    public static final String PROP_TIMEZONE = "timezone";

    // Pattern letters whose output never starts with a digit: am/pm, era, offsets and zone names
    private static final String TEXT_LETTERS = "aGXZz";

    private static final Pattern TRAILING_OFFSET = Pattern.compile(
        "(.+?)\\s*((?<!\\p{L})Z|[+-](?:0\\d|1[0-4])(?::?[0-5]\\d)?)\\s*");

    private String pattern;
    private ZoneId zone;
    private DateFormat dateFormat;
    private StringBuffer buffer;
    private FieldPosition position;
    private DateTimeFormatter dateTimeFormatter;
    private DateTimeFormatter zeroNanosFormatter;
    private DateTimeFormatter parseFormatter;
    private boolean hasZone;

    @Override
    public void init(DBSTypedObject type, @NotNull Locale locale, @NotNull Map<String, Object> properties)
    {
        pattern = CommonUtils.toString(properties.get(PROP_PATTERN));
        final String timezone = CommonUtils.toString(properties.get(PROP_TIMEZONE));
        zone = CommonUtils.isEmptyTrimmed(timezone) ? null : ZoneId.of(timezone);
        String sdfPattern = pattern.replace("n", "f");
        dateFormat = new ExtendedDateFormat(
            sdfPattern,
            locale);
        // We shouldn't use lenient formatter (#7244)
        dateFormat.setLenient(false);
        buffer = new StringBuffer();
        position = new FieldPosition(0);
        dateTimeFormatter = buildJavaTimeFormatter(pattern, locale, false, false);
        zeroNanosFormatter = buildJavaTimeFormatter(pattern, locale, true, false);
        parseFormatter = buildJavaTimeFormatter(pattern, locale, false, true);
        hasZone = pattern.contains("Z");
    }

    @Nullable
    public ZoneId getZone() {
        return zone;
    }

    @NotNull
    public DateFormat getDateFormat() {
        return dateFormat;
    }

    @Override
    public String getPattern()
    {
        return pattern;
    }

    @Override
    public String formatValue(Object value)
    {
        // java.sql.Time and java.sql.Date hold a clock time and a calendar day, not an instant to convert to the timezone,
        // and their toInstant() throws UnsupportedOperationException
        if (value instanceof Date && !(value instanceof java.sql.Time) && !(value instanceof java.sql.Date) && zone != null) {
            return formatTemporal(ZonedDateTime.ofInstant(((Date) value).toInstant(), zone));
        }
        if (value instanceof TemporalAccessor) {
            if (zone != null) {
                if (value instanceof LocalDateTime) {
                    return formatTemporal(((LocalDateTime) value).atZone(zone));
                }
                if (value instanceof ZonedDateTime) {
                    return formatTemporal(((ZonedDateTime) value).withZoneSameInstant(zone));
                }
                if (value instanceof OffsetDateTime) {
                    return formatTemporal(((OffsetDateTime) value).atZoneSameInstant(zone));
                }
            }
            return formatTemporal((TemporalAccessor) value);
        }
        synchronized (dateFormat) {
            buffer.setLength(0);
            return value == null ? null : dateFormat.format(value, buffer, position).toString();
        }
    }

    @Override
    public Object parseValue(String value, Class<?> typeHint) throws ParseException
    {
        if (typeHint != null) {
            if (LocalDateTime.class.isAssignableFrom(typeHint)) {
                try {
                    return parseTemporal(value, LocalDateTime::from);
                } catch (DateTimeParseException e) {
                    throw new ParseException(e.getParsedString(), e.getErrorIndex());
                }
            }
            if (OffsetDateTime.class.isAssignableFrom(typeHint)) {
                try {
                    return parseTemporal(value, OffsetDateTime::from);
                } catch (DateTimeParseException e) {
                    throw new ParseException(e.getParsedString(), e.getErrorIndex());
                }
            }
        }
        try {
            if (hasZone) {
                return parseTemporal(value, OffsetDateTime::from);
            } else {
                return parseTemporal(value, LocalDateTime::from);
            }
        } catch (Exception e) {
            return dateFormat.parse(value);
        }
    }

    /**
     * Reads back the text {@link #formatValue} prints for an instant when a timezone is set.
     * A zone in the pattern or an offset at the end of the text is used, any other text is local time in the configured timezone.
     *
     * @return null if no timezone is set
     */
    @Nullable
    public ZonedDateTime parseZonedValue(@NotNull String value) throws ParseException {
        if (zone == null) {
            return null;
        }
        Matcher matcher = TRAILING_OFFSET.matcher(value);
        if (matcher.matches()) {
            String localText = matcher.group(1);
            try {
                // The offset can also be the end of a zone name, as in "GMT+03:00". Then the rest still has the zone "GMT"
                if (!hasOwnZone(localText)) {
                    return parseZonedValue(localText, ZoneOffset.of(matcher.group(2)));
                }
            } catch (ParseException ignored) {
                // The pattern itself has an offset or ends with something similar
            }
        }
        return parseZonedValue(value, zone);
    }

    /**
     * Tells whether the text is the same instant in any timezone
     */
    private boolean hasOwnZone(@NotNull String value) throws ParseException {
        return parseZonedValue(value, ZoneOffset.UTC).toInstant().equals(parseZonedValue(value, ZoneOffset.MAX).toInstant());
    }

    @NotNull
    private ZonedDateTime parseZonedValue(@NotNull String value, @NotNull ZoneId localZone) throws ParseException {
        try {
            return parseTemporal(value, temporal -> temporal.isSupported(ChronoField.INSTANT_SECONDS)
                ? ZonedDateTime.from(temporal)
                // Timestamp.valueOf also takes the later instant when clocks go back
                : LocalDateTime.from(temporal).atZone(localZone).withLaterOffsetAtOverlap());
        } catch (DateTimeException e) {
            // Such as a pattern without time. The shared format must stay in the default timezone
            DateFormat zonedFormat = (DateFormat) dateFormat.clone();
            zonedFormat.setTimeZone(TimeZone.getTimeZone(localZone));
            return ZonedDateTime.ofInstant(zonedFormat.parse(value).toInstant(), localZone);
        }
    }

    @NotNull
    private <T> T parseTemporal(@NotNull String value, @NotNull TemporalQuery<T> query) {
        try {
            return parseFormatter.parse(value, query);
        } catch (DateTimeParseException e) {
            // Text printed without the optional fraction can go on with what looks like one, as "09:09:09.16.12.2022"
            // for HH:mm:ss[.fff].dd.MM.yyyy, and java.time does not go back once the section matched,
            // so try the formatter that printed it
            try {
                return zeroNanosFormatter.parse(value, query);
            } catch (DateTimeParseException ignored) {
                throw e;
            }
        }
    }

    @NotNull
    private String formatTemporal(@NotNull TemporalAccessor value) {
        // ExtendedDateFormat omits an optional fraction section when there are no nanoseconds
        if (value.isSupported(ChronoField.NANO_OF_SECOND) && value.getLong(ChronoField.NANO_OF_SECOND) == 0) {
            return zeroNanosFormatter.format(value);
        }
        return dateTimeFormatter.format(value);
    }

    /**
     * Builds a java.time formatter from an ExtendedDateFormat pattern.
     * There each 'f' is one digit of the fraction of second, while java.time 'n' is the nano-of-second
     * number without leading zeros, so every run of 'f' becomes a fixed-width fraction.
     * A parsed zone name with several meanings, such as CST, is the configured timezone if that has the same name.
     *
     * @param skipOptionalFraction drop optional sections holding only 'f' and literals, as ExtendedDateFormat does for zero nanos
     * @param forParse accept a fraction of 1 to 9 digits, unless a pattern letter sits directly before it
     *                 or what follows it may start with a digit (see isFollowedByDigits)
     */
    @NotNull
    private DateTimeFormatter buildJavaTimeFormatter(
        @NotNull String pattern,
        @NotNull Locale locale,
        boolean skipOptionalFraction,
        boolean forParse
    ) {
        DateTimeFormatterBuilder builder = new DateTimeFormatterBuilder();
        StringBuilder chunk = new StringBuilder();
        int length = pattern.length();
        int sectionEnd;
        for (int i = 0; i < length; i++) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                int end = pattern.indexOf('\'', i + 1);
                // An unterminated literal is passed as is, so appendPattern reports it
                end = end < 0 ? length : end + 1;
                chunk.append(pattern, i, end);
                i = end - 1;
            } else if (c == 'f') {
                int end = i;
                while (end < length && pattern.charAt(end) == 'f') {
                    end++;
                }
                flushPattern(builder, chunk);
                int width = Math.min(end - i, 9);
                // With no separator before the fraction, or with digits right after it,
                // only the fixed width is unambiguous
                boolean flexible = forParse
                    && !(i > 0 && isAsciiLetter(pattern.charAt(i - 1)))
                    && !isFollowedByDigits(pattern, end);
                builder.appendFraction(ChronoField.NANO_OF_SECOND, flexible ? 1 : width, flexible ? 9 : width, false);
                i = end - 1;
            } else if (c == 'z' && zone != null) {
                int end = i;
                while (end < length && pattern.charAt(end) == 'z') {
                    end++;
                }
                flushPattern(builder, chunk);
                builder.appendZoneText(end - i < 4 ? TextStyle.SHORT : TextStyle.FULL, Set.of(zone));
                i = end - 1;
            } else if (c == '[' && skipOptionalFraction && (sectionEnd = getFractionSectionEnd(pattern, i)) > 0) {
                // Flush first, so the tokens around the dropped section keep their boundaries
                flushPattern(builder, chunk);
                i = sectionEnd;
            } else {
                chunk.append(c);
            }
        }
        flushPattern(builder, chunk);
        return builder.toFormatter(locale);
    }

    private static void flushPattern(@NotNull DateTimeFormatterBuilder builder, @NotNull StringBuilder chunk) {
        if (!chunk.isEmpty()) {
            builder.appendPattern(chunk.toString());
            chunk.setLength(0);
        }
    }

    /**
     * Tells whether what comes right after {@code index} may start with a digit, skipping optional section brackets:
     * a digit literal, unquoted or quoted, or a pattern letter other than am/pm, era, offset, zone name
     * and day-of-week up to 4 letters, whose text never starts with a digit in any locale.
     */
    private static boolean isFollowedByDigits(@NotNull String pattern, int index) {
        int length = pattern.length();
        for (int i = index; i < length; i++) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                // A doubled quote is a literal apostrophe, so only a quoted text can start with a digit
                return i + 1 < length && isAsciiDigit(pattern.charAt(i + 1));
            }
            if (c != '[' && c != ']') {
                if (c == 'E') {
                    // Only the narrow day-of-week form is a digit in some locales
                    return pattern.startsWith("EEEEE", i);
                }
                return isAsciiLetter(c) ? TEXT_LETTERS.indexOf(c) < 0 : isAsciiDigit(c);
            }
        }
        return false;
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /**
     * Returns the index of the ']' closing the optional section that starts at {@code start}
     * if that section holds a fraction ('f' outside quotes) and otherwise only literals, or -1 otherwise.
     * A section with another field or a nested section is kept, so its field is still printed with a zero fraction.
     */
    private static int getFractionSectionEnd(@NotNull String pattern, int start) {
        boolean hasFraction = false;
        for (int i = start + 1; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                int end = pattern.indexOf('\'', i + 1);
                if (end < 0) {
                    return -1;
                }
                i = end;
            } else if (c == 'f') {
                hasFraction = true;
            } else if (c == '[' || isAsciiLetter(c)) {
                return -1;
            } else if (c == ']') {
                return hasFraction ? i : -1;
            }
        }
        return -1;
    }

}
