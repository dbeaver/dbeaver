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
package org.jkiss.dbeaver.ui.ai.chat;

import org.jkiss.dbeaver.model.ai.internal.AIChatMessages;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;

public class AIChatUtilsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 6);

    @Test
    public void formatsTwelveHourTimeWithPeriodAndTwentyFourHourTimeWithoutIt() {
        LocalDateTime time = TODAY.atTime(14, 15);
        Assertions.assertTrue(AIChatUtils.formatHistoryTime(time, TODAY, Locale.US).endsWith("PM"));
        Assertions.assertEquals(AIChatMessages.ai_chat_date_today + ", 14:15",
            AIChatUtils.formatHistoryTime(time, TODAY, Locale.UK));
        Assertions.assertTrue(AIChatUtils.formatHistoryTime(TODAY.atTime(9, 5), TODAY, Locale.US).endsWith("AM"));
    }

    @Test
    public void historyShowsYesterdayWithItsTime() {
        Assertions.assertEquals(AIChatMessages.ai_chat_date_yesterday + ", 09:05",
            AIChatUtils.formatHistoryTime(TODAY.minusDays(1).atTime(9, 5), TODAY, Locale.UK));
    }

    @Test
    public void addsYearForOlderYearAndDoesNotConfuseSameDayOfYear() {
        Assertions.assertEquals("2025年11月6日, 22:30",
            AIChatUtils.formatHistoryTime(LocalDateTime.of(2025, 11, 6, 22, 30), TODAY, Locale.JAPAN));
        Assertions.assertEquals("3 Nov, 16:40",
            AIChatUtils.formatHistoryTime(LocalDateTime.of(2026, 11, 3, 16, 40), TODAY, Locale.UK));
        Assertions.assertEquals("6 Nov 2025, 22:30",
            AIChatUtils.formatHistoryTime(LocalDateTime.of(2025, 11, 6, 22, 30), TODAY, Locale.UK));
    }
}
