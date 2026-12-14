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
package org.jkiss.dbeaver.model.datadam.mcp;

import com.dbeaver.datadam.mcp.api.exception.DDMcpFunctionException;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

class DDMcpConnectionLimiterTest {
    private long now;
    private final DDMcpConnectionLimiter limiter = new DDMcpConnectionLimiter(() -> now);

    @Test
    void legacyCallsUseRollingFreeLimit() throws Exception {
        use(null, "a");
        use(null, "b");
        now = TimeUnit.MINUTES.toNanos(30);
        use(null, "a");
        var error = Assertions.assertThrows(DDMcpFunctionException.class, () -> use(null, "c"));
        Assertions.assertEquals(DDMcpFunctionErrorCode.ACCESS_DENIED, error.getCode());
        Assertions.assertTrue(error.getMessage().contains("2 distinct database connections per hour"));
        now = TimeUnit.HOURS.toNanos(1);
        use(null, "c");
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(null, "b"));
    }

    @Test
    void scopesPaidLimitByUserAndAccount() throws Exception {
        var paid = new DDMcpFunctionCall.Limits(UUID.randomUUID(), UUID.randomUUID(), 10);
        for (int i = 0; i < 10; i++) {
            use(paid, Integer.toString(i));
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(paid, "extra"));
        use(new DDMcpFunctionCall.Limits(paid.accountId(), UUID.randomUUID(), 2), "extra");
        use(new DDMcpFunctionCall.Limits(UUID.randomUUID(), paid.userId(), 2), "extra");
    }

    @Test
    void overlappingAttemptsShareOneSlotAndFailuresReleaseIt() throws Exception {
        var limits = new DDMcpFunctionCall.Limits(UUID.randomUUID(), UUID.randomUUID(), 1);
        try (var first = limiter.reserve(limits, "project", "a");
             var second = limiter.reserve(limits, "project", "a")) {
            Assertions.assertThrows(DDMcpFunctionException.class, () -> limiter.reserve(limits, "other", "a"));
        }
        use(limits, "b");
        try (var failed = limiter.reserve(limits, "project", "b")) {
            Assertions.assertThrows(DDMcpFunctionException.class, () -> use(limits, "a"));
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(limits, "a"));
    }

    private void use(@Nullable DDMcpFunctionCall.Limits limits, @NotNull String id) throws DDMcpFunctionException {
        try (var reservation = limiter.reserve(limits, "project", id)) {
            reservation.connected();
        }
    }
}
