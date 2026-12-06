/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2025 DBeaver Corp and others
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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.IPropertyValueListProvider;
import org.jkiss.dbeaver.model.meta.IPropertyValueValidator;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * MySQLEvent
 */
public class MySQLEvent implements MySQLSourceObject, DBPSaveableObject, DBPQualifiedObject, DBPNamedObject2 {

    private static final String CAT_DETAILS = "Details";

    public static final String EVENT_TYPE_ONE_TIME = "ONE TIME";
    public static final String EVENT_TYPE_RECURRING = "RECURRING";
    private static final String[] EVENT_TYPES = {EVENT_TYPE_ONE_TIME, EVENT_TYPE_RECURRING};
    // Units of ON SCHEDULE EVERY (https://dev.mysql.com/doc/refman/8.4/en/create-event.html)
    private static final String[] INTERVAL_FIELDS = {
        "YEAR", "QUARTER", "MONTH", "DAY", "HOUR", "MINUTE", "WEEK", "SECOND",
        "YEAR_MONTH", "DAY_HOUR", "DAY_MINUTE", "DAY_SECOND", "HOUR_MINUTE", "HOUR_SECOND", "MINUTE_SECOND"
    };
    private static final String DEFAULT_INTERVAL_FIELD = "DAY";
    private static final String[] COMPLETION_OPTIONS = {"PRESERVE", "NOT PRESERVE"};
    // Values of INFORMATION_SCHEMA.EVENTS.STATUS; any other value means the event is disabled on a replica
    static final String STATUS_ENABLED = "ENABLED";
    static final String STATUS_DISABLED = "DISABLED";
    private static final Pattern NUMERIC_INTERVAL = Pattern.compile("\\d+");
    private static final DateTimeFormatter SCHEDULE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private MySQLCatalog catalog;
    private boolean persisted;
    private String name;
    private String definer;
    private String timeZone;
    private String eventBody;
    private String eventDefinition;
    private String eventType;
    private LocalDateTime executeAt;
    private String intervalValue;
    private String intervalField;
    private String sqlMode;
    private LocalDateTime starts;
    private LocalDateTime ends;
    private String status;
    private String onCompletion;
    private Date created;
    private Date lastAltered;
    private Date lastExecuted;
    private String eventComment;
    private long originator;
    private MySQLCharset characterSetClient;
    private MySQLCollation collationConnection;
    private MySQLCollation databaseCollation;

    private transient String eventFullDefinitionText;

    public MySQLEvent(MySQLCatalog catalog, ResultSet dbResult)
        throws SQLException {
        this.catalog = catalog;
        this.persisted = true;

        this.loadInfo(dbResult);
    }

    public MySQLEvent(MySQLCatalog catalog, String name) {
        this.catalog = catalog;
        this.name = name;
        this.eventType = EVENT_TYPE_ONE_TIME;
        this.status = STATUS_ENABLED;

        this.persisted = false;
    }

    private void loadInfo(ResultSet dbResult)
        throws SQLException {
        this.name = JDBCUtils.safeGetString(dbResult, "EVENT_NAME");
        this.definer = JDBCUtils.safeGetString(dbResult, "DEFINER");
        this.timeZone = JDBCUtils.safeGetString(dbResult, "TIME_ZONE");
        this.eventBody = JDBCUtils.safeGetString(dbResult, "EVENT_BODY");
        this.eventDefinition = JDBCUtils.safeGetString(dbResult, "EVENT_DEFINITION");
        this.eventType = JDBCUtils.safeGetString(dbResult, "EVENT_TYPE");
        this.executeAt = toLocalDateTime(JDBCUtils.safeGetTimestamp(dbResult, "EXECUTE_AT"));
        this.intervalValue = JDBCUtils.safeGetString(dbResult, "INTERVAL_VALUE");
        this.intervalField = JDBCUtils.safeGetString(dbResult, "INTERVAL_FIELD");
        this.sqlMode = JDBCUtils.safeGetString(dbResult, "SQL_MODE");
        this.starts = toLocalDateTime(JDBCUtils.safeGetTimestamp(dbResult, "STARTS"));
        this.ends = toLocalDateTime(JDBCUtils.safeGetTimestamp(dbResult, "ENDS"));
        this.status = JDBCUtils.safeGetString(dbResult, "STATUS");
        this.onCompletion = JDBCUtils.safeGetString(dbResult, "ON_COMPLETION");
        this.created = JDBCUtils.safeGetTimestamp(dbResult, "CREATED");
        this.lastAltered = JDBCUtils.safeGetTimestamp(dbResult, "LAST_ALTERED");
        this.lastExecuted = JDBCUtils.safeGetTimestamp(dbResult, "LAST_EXECUTED");
        this.eventComment = JDBCUtils.safeGetString(dbResult, "EVENT_COMMENT");
        this.originator = JDBCUtils.safeGetLong(dbResult, "ORIGINATOR");
        this.characterSetClient = getDataSource().getCharset(JDBCUtils.safeGetString(dbResult, "CHARACTER_SET_CLIENT"));
        this.collationConnection = getDataSource().getCollation(JDBCUtils.safeGetString(dbResult, "COLLATION_CONNECTION"));
        this.databaseCollation = getDataSource().getCollation(JDBCUtils.safeGetString(dbResult, "DATABASE_COLLATION"));
    }

    @NotNull
    @Override
    @Property(viewable = true, editable = true, order = 1)
    public String getName() {
        return name;
    }

    @Override
    public void setName(@NotNull String name) {
        this.name = name;
    }

    @Nullable
    @Override
    @Property(viewable = true, length = PropertyLength.MULTILINE, category = CAT_DETAILS, order = 100, editable = true, updatable = true)
    public String getDescription() {
        return eventComment;
    }

    @Override
    public DBSObject getParentObject() {
        return catalog;
    }

    @Override
    public MySQLDataSource getDataSource() {
        return catalog.getDataSource();
    }

    @Override
    public boolean isPersisted() {
        return persisted;
    }

    @Override
    public void setPersisted(boolean persisted) {
        this.persisted = persisted;
    }

    @Nullable
    private static LocalDateTime toLocalDateTime(@Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    @Property(viewable = true, editable = true, updatable = true, listProvider = EventTypeListProvider.class, order = 10)
    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
        if (isRecurring()) {
            // A recurring event needs an interval: start with "every 1 day"
            if (CommonUtils.isEmpty(intervalValue)) {
                intervalValue = "1";
            }
            if (CommonUtils.isEmpty(intervalField)) {
                intervalField = DEFAULT_INTERVAL_FIELD;
            }
        }
    }

    boolean isRecurring() {
        return EVENT_TYPE_RECURRING.equalsIgnoreCase(eventType);
    }

    @Property(viewable = true, editable = true, updatable = true, order = 11, visibleIf = OneTimeEventValidator.class)
    public LocalDateTime getExecuteAt() {
        return executeAt;
    }

    public void setExecuteAt(LocalDateTime executeAt) {
        this.executeAt = executeAt;
    }

    /**
     * Number of interval units. A compound interval value (e.g. '1 12' for DAY_HOUR) is not a number:
     * it is kept as is in the event definition, but shown empty.
     */
    @Nullable
    @Property(viewable = true, editable = true, order = 12, updatable = true, min = 1, visibleIf = RecurringEventValidator.class)
    public Long getIntervalValue() {
        String value = intervalValue == null ? null : intervalValue.trim();
        if (value != null && value.length() > 2 && value.startsWith("'") && value.endsWith("'")) {
            value = value.substring(1, value.length() - 1).trim();
        }
        return value != null && NUMERIC_INTERVAL.matcher(value).matches() ? CommonUtils.toLong(value) : null;
    }

    public void setIntervalValue(@Nullable Long intervalValue) {
        this.intervalValue = intervalValue == null ? null : String.valueOf(intervalValue);
    }

    /**
     * Sets the interval value as written in ON SCHEDULE EVERY, e.g. '1 12' for a compound DAY_HOUR interval.
     */
    void setIntervalExpression(@Nullable String intervalValue) {
        this.intervalValue = intervalValue;
    }

    @Property(viewable = true, editable = true, order = 13, updatable = true, listProvider = IntervalFieldListProvider.class,
        visibleIf = RecurringEventValidator.class)
    public String getIntervalField() {
        return intervalField;
    }

    @Property(viewable = true, category = CAT_DETAILS, order = 14, updatable = true)
    public String getEventBody() {
        return eventBody;
    }

    @Property(category = CAT_DETAILS, order = 30)
    public String getDefiner() {
        return definer;
    }

    @Property(category = CAT_DETAILS, order = 31)
    public String getTimeZone() {
        return timeZone;
    }

    @Property(category = CAT_DETAILS, order = 32)
    public String getSqlMode() {
        return sqlMode;
    }

    @Property(editable = true, updatable = true, order = 15, visibleIf = RecurringEventValidator.class)
    public LocalDateTime getStarts() {
        return starts;
    }

    public void setStarts(LocalDateTime starts) {
        this.starts = starts;
    }

    @Property(editable = true, updatable = true, order = 16, visibleIf = RecurringEventValidator.class)
    public LocalDateTime getEnds() {
        return ends;
    }

    public void setEnds(LocalDateTime ends) {
        this.ends = ends;
    }

    @Property(viewable = true, editable = true, updatable = true, order = 17)
    public boolean isEnabled() {
        return STATUS_ENABLED.equals(status);
    }

    public void setEnabled(boolean enabled) {
        this.status = enabled ? STATUS_ENABLED : STATUS_DISABLED;
    }

    @Property(category = DBConstants.CAT_STATISTICS, order = 35)
    public String getStatus() {
        return status;
    }

    @Property(order = 18, editable = true, updatable = true, listProvider = CompletionListProvider.class)
    public String getOnCompletion() {
        return onCompletion;
    }

    @Property(category = DBConstants.CAT_STATISTICS, order = 37)
    public Date getCreated() {
        return created;
    }

    @Property(category = DBConstants.CAT_STATISTICS, order = 38)
    public Date getLastAltered() {
        return lastAltered;
    }

    @Property(category = DBConstants.CAT_STATISTICS, order = 39)
    public Date getLastExecuted() {
        return lastExecuted;
    }

    @Property(category = CAT_DETAILS, order = 40)
    public long getOriginator() {
        return originator;
    }

    @Property(category = CAT_DETAILS, order = 41)
    public MySQLCharset getCharacterSetClient() {
        return characterSetClient;
    }

    @Property(category = CAT_DETAILS, order = 42)
    public MySQLCollation getCollationConnection() {
        return collationConnection;
    }

    @Property(category = CAT_DETAILS, order = 43)
    public MySQLCollation getDatabaseCollation() {
        return databaseCollation;
    }

    @NotNull
    @Override
    @Property(hidden = true, editable = true, updatable = true, order = -1)
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        if (eventFullDefinitionText != null) {
            return eventFullDefinitionText;
        }
        StringBuilder sql = new StringBuilder();
        sql.append(CommonUtils.getOption(options, OPTION_OBJECT_ALTER) ? "ALTER" : "CREATE");
        sql.append(" EVENT ").append(DBUtils.getQuotedIdentifier(this)).append("\n");
        appendSchedule(sql);
        if (!CommonUtils.isEmpty(onCompletion)) {
            sql.append("ON COMPLETION ").append(onCompletion).append("\n");
        }
        appendStatus(sql);

        if (!CommonUtils.isEmpty(eventComment)) {
            sql.append("COMMENT '").append(SQLUtils.escapeString(getDataSource(), eventComment)).append("'\n");
        }
        sql.append("DO ").append(eventDefinition);
        return sql.toString();
    }

    /**
     * ENABLE/DISABLE clause. An event replicated from a source (STATUS SLAVESIDE_DISABLED or REPLICA_SIDE_DISABLED)
     * keeps DISABLE ON SLAVE, which both MySQL and MariaDB accept.
     */
    void appendStatus(@NotNull StringBuilder sql) {
        if (status == null || STATUS_ENABLED.equals(status)) {
            sql.append("ENABLE");
        } else if (STATUS_DISABLED.equals(status)) {
            sql.append("DISABLE");
        } else {
            sql.append("DISABLE ON SLAVE");
        }
        sql.append("\n");
    }

    /**
     * ON SCHEDULE clause: EVERY with optional STARTS/ENDS for a recurring event, AT for a one-time event.
     */
    void appendSchedule(@NotNull StringBuilder sql) {
        boolean hasInterval = !CommonUtils.isEmpty(intervalValue) && !CommonUtils.isEmpty(intervalField);
        boolean recurring = eventType == null ? hasInterval : isRecurring();
        if (recurring && hasInterval) {
            sql.append("ON SCHEDULE EVERY ").append(formatIntervalValue(intervalValue)).append(" ").append(intervalField).append("\n");
            if (starts != null) {
                sql.append("STARTS '").append(SCHEDULE_TIME_FORMAT.format(starts)).append("'\n");
            }
            if (ends != null) {
                sql.append("ENDS '").append(SCHEDULE_TIME_FORMAT.format(ends)).append("'\n");
            }
        } else if (executeAt != null) {
            sql.append("ON SCHEDULE AT '").append(SCHEDULE_TIME_FORMAT.format(executeAt)).append("'\n");
        } else {
            sql.append("ON SCHEDULE AT CURRENT_TIMESTAMP\n");
        }
    }

    // A compound interval such as DAY_HOUR needs a quoted value, e.g. EVERY '1 12' DAY_HOUR
    @NotNull
    private static String formatIntervalValue(@NotNull String value) {
        String trimmed = value.trim();
        if (NUMERIC_INTERVAL.matcher(trimmed).matches()) {
            return trimmed;
        }
        if (trimmed.length() >= 2 && trimmed.startsWith("'") && trimmed.endsWith("'")) {
            // INFORMATION_SCHEMA.EVENTS returns compound values already quoted, e.g. '1 12'
            return trimmed;
        }
        return "'" + trimmed.replace("'", "''") + "'";
    }

    public void setEventDefinition(String eventDefinition) {
        this.eventDefinition = eventDefinition;
    }

    @Override
    public void setObjectDefinitionText(String sourceText) {
        eventFullDefinitionText = sourceText;
    }

    public void setDescription(String description) {
        this.eventComment = description;
    }

    public void setEventBody(String eventBody) {
        this.eventBody = eventBody;
    }

    public void setIntervalField(String intervalField) {
        this.intervalField = intervalField;
    }


    public void setStatus(String status) {
        this.status = status;
    }

    public void setOnCompletion(String onCompletion) {
        this.onCompletion = onCompletion;
    }

    public MySQLCatalog getCatalog() {
        return catalog;
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
        return DBUtils.getFullQualifiedName(getDataSource(),
                catalog,
                this);
    }

    public static class EventTypeListProvider implements IPropertyValueListProvider<MySQLEvent> {
        @Override
        public boolean allowCustomValue() {
            return false;
        }

        @Override
        public Object[] getPossibleValues(MySQLEvent object) {
            return EVENT_TYPES;
        }
    }

    public static class IntervalFieldListProvider implements IPropertyValueListProvider<MySQLEvent> {
        @Override
        public boolean allowCustomValue() {
            return false;
        }

        @Override
        public Object[] getPossibleValues(MySQLEvent object) {
            return INTERVAL_FIELDS;
        }
    }

    public static class CompletionListProvider implements IPropertyValueListProvider<MySQLEvent> {
        @Override
        public boolean allowCustomValue() {
            return false;
        }

        @Override
        public Object[] getPossibleValues(MySQLEvent object) {
            return COMPLETION_OPTIONS;
        }
    }

    public static class RecurringEventValidator implements IPropertyValueValidator<MySQLEvent, Object> {
        @Override
        public boolean isValidValue(@NotNull MySQLEvent object, @Nullable Object value) throws IllegalArgumentException {
            return object.isRecurring();
        }
    }

    public static class OneTimeEventValidator implements IPropertyValueValidator<MySQLEvent, Object> {
        @Override
        public boolean isValidValue(@NotNull MySQLEvent object, @Nullable Object value) throws IllegalArgumentException {
            return !object.isRecurring();
        }
    }
}
