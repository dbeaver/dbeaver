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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.postgresql.PostgreConstants;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDataSource;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.data.*;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCDateTimeValueHandler;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;

import java.sql.SQLException;
import java.sql.Types;
import java.text.FieldPosition;
import java.text.Format;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * PostgreDateTimeValueHandler.
 */
public class PostgreDateTimeValueHandler extends JDBCDateTimeValueHandler {
    private static final String POSITIVE_INFINITY_STRING_REPRESENTATION = "infinity";
    private static final String NEGATIVE_INFINITY_STRING_REPRESENTATION = "-infinity";

    private static final String TIME_END_OF_DAY_STRING = "24:00:00";

    // https://jdbc.postgresql.org/documentation/publicapi/constant-values.html
    private static final long NEGATIVE_INFINITY = -9223372036832400000L;
    private static final long NEGATIVE_SMALLER_INFINITY = -185543533774800000L;
    private static final long POSITIVE_INFINITY = 9223372036825200000L;
    private static final long POSITIVE_SMALLER_INFINITY = 185543533774800000L;

    // SimpleDateFormat's "Z" writes the offset as hours and minutes only, so a local-mean-time offset such as
    // +00:09:21 (Europe/Paris before 1911) would lose its seconds. The date part stays on SimpleDateFormat so
    // pre-1582 values keep the Julian calendar of java.util.Date, and "xxxxx" adds offset seconds only when present.
    // There is no space before the offset because CrateDB, which also uses this handler, rejects it.
    private static final ThreadLocal<SimpleDateFormat> NATIVE_TIMESTAMPTZ_DATE_FORMAT =
        ThreadLocal.withInitial(() -> new SimpleDateFormat("''" + DBConstants.DEFAULT_TIMESTAMP_FORMAT, Locale.ROOT));
    private static final DateTimeFormatter NATIVE_TIMESTAMPTZ_OFFSET_FORMAT = DateTimeFormatter.ofPattern("xxxxx''", Locale.ROOT);
    private static final Format NATIVE_TIMESTAMPTZ_FORMAT = new NativeTimestampTzFormat();

    public PostgreDateTimeValueHandler(DBDFormatSettings formatSettings) {
        super(formatSettings);
    }

    @Override
    public Object getValueFromObject(@NotNull DBCSession session, @NotNull DBSTypedObject type, @Nullable Object object, boolean copy, boolean validateValue) throws DBCException {
        if (!(object instanceof Date date)) {
            return super.getValueFromObject(session, type, object, copy, validateValue);
        }
        final long time = date.getTime();
        if (time == NEGATIVE_INFINITY || time == NEGATIVE_SMALLER_INFINITY) {
            return NEGATIVE_INFINITY_STRING_REPRESENTATION;
        }
        if (time == POSITIVE_INFINITY || time == POSITIVE_SMALLER_INFINITY) {
            return POSITIVE_INFINITY_STRING_REPRESENTATION;
        }
        return super.getValueFromObject(session, type, object, copy, validateValue);
    }

    @Override
    protected boolean isReadDateAsObject() {
        return true;
    }

    @Override
    public Object fetchValueObject(
        @NotNull DBCSession session,
        @NotNull DBCResultSet resultSet,
        @NotNull DBSTypedObject type,
        int index
    ) throws DBCException {
        if (resultSet instanceof JDBCResultSet jdbc) {
            if (type.getTypeID() == Types.TIME && !formatSettings.isUseNativeDateTimeFormat()) {
                try {
                    //
                    // psql driver carries all the values in a byte arrays inside the PgResultSet::thisRow::data field,
                    // which is being parsed by get-methods without reloading, so it is ok to access one multiple times
                    // (previous approach WAS doing that always anyway)
                    String rawString = jdbc.getString(index + 1);
                    if (rawString == null) {
                        return null;
                    } else {
                        // org.postgresql.jdbc.TypeInfoCache has hardcoded Types.TIME for both TIMETZ and TIME, so it itself recognizes them
                        // but DOES NOT EXPOSE this information for us. While should have been returning Types.TIME_WITH_TIMEZONE for TIMETZ
                        // jdbc.getObject<OffsetTime> on a LocalTime value throws conversion exception and vice versa, we don't want that!
                        if (rawString.contains("+")) {
                            // psql driver does the same startsWith(..) then custom string parsing manually, see
                            // org.postgresql.jdbc.TimestampUtils::toOffsetTime called from PgResultSet::getOffsetTime
                            // let's do the same
                            if (rawString.startsWith(TIME_END_OF_DAY_STRING)) {
                                // but instead of OffsetTime.MAX which is '23:59:59.999999999-18:00', we want zone-specific END_OF_DAY
                                return DBDOffsetEndOfDayValue.withOffset(
                                    ZoneOffset.of(rawString.substring(TIME_END_OF_DAY_STRING.length()))
                                );
                            } else {
                                return jdbc.getObject(index + 1, OffsetTime.class);
                            }
                        } else {
                            // psql driver does literally the same, see
                            // org.postgresql.jdbc.TimestampUtils::toLocalTime called from PgResultSet::getLocalTime
                            // let's do the same as postgresql jdbc driver
                            if (TIME_END_OF_DAY_STRING.equals(rawString)) {
                                // but instead of LocalTime.MAX which is '23:59:59.999999999' in-the-day, we want zone-less END_OF_DAY
                                return DBDEndOfDayValue.withoutOffset();
                            } else {
                                return jdbc.getObject(index + 1, LocalTime.class);
                            }
                        }
                    }
                } catch (SQLException e) {
                    log.debug("Exception caught when fetching time value", e);
                }
            }
        }
        return super.fetchValueObject(session, resultSet, type, index);
    }

    @Override
    public void bindValueObject(@NotNull DBCSession session, @NotNull DBCStatement statement, @NotNull DBSTypedObject type, int index, Object value) throws DBCException {
        if (value instanceof String) {
            try {
                ((JDBCPreparedStatement)statement).setObject(index + 1, value.toString(),
                    ((PostgreDataSource)session.getDataSource()).getServerType().getParameterBindType(type, value));
            }
            catch (SQLException e) {
                throw new DBCException(ModelMessages.model_jdbc_exception_could_not_bind_statement_parameter, e);
            }
            return;
        }
        super.bindValueObject(session, statement, type, index, value);
    }

    @NotNull
    @Override
    public String getValueDisplayString(@NotNull DBSTypedObject column, Object value, @NotNull DBDDisplayFormat format) {
        if (format == DBDDisplayFormat.NATIVE) {
            if (value instanceof DBDOffsetEndOfDayValue endOfDay) {
                return "'" + TIME_END_OF_DAY_STRING + endOfDay.getOffset() + "'";
            } else if (value instanceof DBDEndOfDayValue) {
                return "'" + TIME_END_OF_DAY_STRING + "'";
            }
        }
        return super.getValueDisplayString(column, value, format);
    }

    @NotNull
    @Override
    protected String getFormatterId(DBSTypedObject column) {
        switch (column.getTypeName()) {
            case PostgreConstants.TYPE_TIMETZ:
                return DBDDataFormatter.TYPE_NAME_TIME_TZ;
            case PostgreConstants.TYPE_TIMESTAMPTZ:
                return DBDDataFormatter.TYPE_NAME_TIMESTAMP_TZ;
        }
        return super.getFormatterId(column);
    }

    @Nullable
    @Override
    protected Format getNativeValueFormat(@NotNull DBSTypedObject type) {
        // PgJDBC reports timestamptz as Types.TIMESTAMP, so check the type name to keep the offset
        if (PostgreConstants.TYPE_TIMESTAMPTZ.equals(type.getTypeName())) {
            return NATIVE_TIMESTAMPTZ_FORMAT;
        }
        return super.getNativeValueFormat(type);
    }

    /**
     * Formats the date part with SimpleDateFormat in the JVM default zone and appends the offset with seconds when present.
     */
    private static class NativeTimestampTzFormat extends Format {
        @NotNull
        @Override
        public StringBuffer format(@NotNull Object obj, @NotNull StringBuffer toAppendTo, @NotNull FieldPosition pos) {
            Date date = (Date) obj;
            TimeZone zone = TimeZone.getDefault();
            SimpleDateFormat dateFormat = NATIVE_TIMESTAMPTZ_DATE_FORMAT.get();
            dateFormat.setTimeZone(zone);
            dateFormat.format(date, toAppendTo, pos);
            ZoneOffset offset = ZoneOffset.ofTotalSeconds(zone.getOffset(date.getTime()) / 1000);
            NATIVE_TIMESTAMPTZ_OFFSET_FORMAT.formatTo(offset, toAppendTo);
            return toAppendTo;
        }

        @Nullable
        @Override
        public Object parseObject(@NotNull String source, @NotNull ParsePosition pos) {
            // Used for formatting only
            pos.setErrorIndex(pos.getIndex());
            return null;
        }
    }

}