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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

/**
 * Unit tests for the ON SCHEDULE clause of {@link MySQLEvent}.
 */
public class MySQLEventScheduleTest extends DBeaverUnitTest {

    @NotNull
    private static String schedule(@NotNull MySQLEvent event) {
        StringBuilder sql = new StringBuilder();
        event.appendSchedule(sql);
        return sql.toString();
    }

    @Test
    public void newEventRunsOnce() {
        MySQLEvent event = new MySQLEvent(null, "e");
        Assertions.assertEquals(MySQLEvent.EVENT_TYPE_ONE_TIME, event.getEventType());
        Assertions.assertEquals("ON SCHEDULE AT CURRENT_TIMESTAMP\n", schedule(event));

        event.setExecuteAt(LocalDateTime.of(2026, 12, 31, 23, 30, 15));
        Assertions.assertEquals("ON SCHEDULE AT '2026-12-31 23:30:15'\n", schedule(event));
    }

    @Test
    public void recurringEventWithStartsAndEnds() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setEventType(MySQLEvent.EVENT_TYPE_RECURRING);
        event.setIntervalValue(5L);
        event.setIntervalField("MINUTE");
        event.setStarts(LocalDateTime.of(2026, 1, 1, 0, 0));
        event.setEnds(LocalDateTime.of(2027, 1, 1, 0, 0));
        Assertions.assertEquals(
            "ON SCHEDULE EVERY 5 MINUTE\nSTARTS '2026-01-01 00:00:00'\nENDS '2027-01-01 00:00:00'\n",
            schedule(event));
    }

    @Test
    public void compoundIntervalIsQuoted() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setEventType(MySQLEvent.EVENT_TYPE_RECURRING);
        event.setIntervalExpression("1 12");
        event.setIntervalField("DAY_HOUR");
        Assertions.assertEquals("ON SCHEDULE EVERY '1 12' DAY_HOUR\n", schedule(event));

        // Value as read from INFORMATION_SCHEMA.EVENTS is already quoted
        event.setIntervalExpression("'1 12'");
        Assertions.assertEquals("ON SCHEDULE EVERY '1 12' DAY_HOUR\n", schedule(event));
    }

    @Test
    public void switchingToOneTimeIgnoresInterval() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setIntervalValue(1L);
        event.setIntervalField("DAY");
        event.setStarts(LocalDateTime.of(2026, 1, 1, 0, 0));
        event.setEventType(MySQLEvent.EVENT_TYPE_ONE_TIME);
        event.setExecuteAt(LocalDateTime.of(2026, 6, 1, 8, 0));
        // STARTS/ENDS are only valid with EVERY
        Assertions.assertEquals("ON SCHEDULE AT '2026-06-01 08:00:00'\n", schedule(event));
    }

    @Test
    public void recurringEventGetsDefaultInterval() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setEventType(MySQLEvent.EVENT_TYPE_RECURRING);
        Assertions.assertEquals(1L, event.getIntervalValue());
        Assertions.assertEquals("DAY", event.getIntervalField());
        Assertions.assertEquals("ON SCHEDULE EVERY 1 DAY\n", schedule(event));
    }

    @NotNull
    private static String status(@NotNull MySQLEvent event) {
        StringBuilder sql = new StringBuilder();
        event.appendStatus(sql);
        return sql.toString();
    }

    @Test
    public void newEventIsEnabled() {
        MySQLEvent event = new MySQLEvent(null, "e");
        Assertions.assertTrue(event.isEnabled());
        Assertions.assertEquals("ENABLE\n", status(event));
    }

    @Test
    public void enabledCheckboxTogglesStatus() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setEnabled(false);
        Assertions.assertFalse(event.isEnabled());
        Assertions.assertEquals(MySQLEvent.STATUS_DISABLED, event.getStatus());
        Assertions.assertEquals("DISABLE\n", status(event));

        event.setEnabled(true);
        Assertions.assertEquals(MySQLEvent.STATUS_ENABLED, event.getStatus());
        Assertions.assertEquals("ENABLE\n", status(event));
    }

    @Test
    public void replicaSideDisabledEventStaysDisabledOnReplica() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setStatus("REPLICA_SIDE_DISABLED");
        Assertions.assertFalse(event.isEnabled());
        Assertions.assertEquals("DISABLE ON SLAVE\n", status(event));
    }

    @Test
    public void intervalValueAsNumber() {
        MySQLEvent event = new MySQLEvent(null, "e");
        event.setIntervalExpression("'15'");
        Assertions.assertEquals(15L, event.getIntervalValue());
        // A compound value is not a number
        event.setIntervalExpression("'1 12'");
        Assertions.assertNull(event.getIntervalValue());
    }
}
