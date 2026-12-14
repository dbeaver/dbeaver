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
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import com.dbeaver.datadam.mcp.api.model.DDMcpRequestContext;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

class DDMcpConnectionLimiterTest {
    private long now;
    private final DDMcpConnectionLimiter limiter = new DDMcpConnectionLimiter(() -> now);

    @Test
    void missingAllowanceDoesNotReserveConnectionsOrResetExistingUsage() throws Exception {
        var account = UUID.randomUUID();
        var user = UUID.randomUUID();
        var limited = DDMcpRequestContext.forAccount(account, user, 1);
        var noLimits = DDMcpRequestContext.forAccount(account, user, null);
        var noValue = new DDMcpRequestContext(null, user, null, account, new DDMcpRequestContext.Limits(null));
        use(noLimits, "untracked");
        use(limited, "a");
        for (String id : new String[] {"b", "c", "d"}) {
            use(null, id);
            use(noLimits, id);
            use(noValue, id);
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(limited, "b"));
    }

    @Test
    void appliesConfiguredLimitOverRollingHour() throws Exception {
        var context = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 2);
        use(context, "a");
        use(context, "b");
        now = TimeUnit.MINUTES.toNanos(30);
        use(context, "a");
        var error = Assertions.assertThrows(DDMcpFunctionException.class, () -> use(context, "c"));
        Assertions.assertEquals(DDMcpFunctionErrorCode.ACCESS_DENIED, error.getCode());
        Assertions.assertTrue(error.getMessage().contains("2 distinct database connections per hour"));
        now = TimeUnit.HOURS.toNanos(1);
        use(context, "c");
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(context, "b"));
    }

    @Test
    void clientAndSourceChangesDoNotResetTheAllowance() throws Exception {
        var userId = UUID.randomUUID();
        var accountId = UUID.randomUUID();
        var limits = new DDMcpRequestContext.Limits(2);
        var first = new DDMcpRequestContext("client-a", userId, "127.0.0.1", accountId, limits);
        var second = new DDMcpRequestContext("client-b", userId, "127.0.0.2", accountId, limits);
        use(first, "a");
        use(first, "b");
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(second, "c"));
        use(second, "a");
    }

    @Test
    void scopesPaidLimitByUserAndAccount() throws Exception {
        var paid = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 10);
        for (int i = 0; i < 10; i++) {
            use(paid, Integer.toString(i));
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(paid, "extra"));
        use(DDMcpRequestContext.forAccount(paid.accountId(), UUID.randomUUID(), 2), "extra");
        use(DDMcpRequestContext.forAccount(UUID.randomUUID(), paid.userId(), 2), "extra");
    }

    @Test
    void overlappingAttemptsShareOneSlotAndFailuresReleaseIt() throws Exception {
        var context = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 1);
        try (var first = limiter.reserve(context, "project", "a");
             var second = limiter.reserve(context, "project", "a")) {
            Assertions.assertThrows(DDMcpFunctionException.class, () -> limiter.reserve(context, "other", "a"));
        }
        use(context, "b");
        try (var failed = limiter.reserve(context, "project", "b")) {
            Assertions.assertThrows(DDMcpFunctionException.class, () -> use(context, "a"));
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(context, "a"));
    }

    @Test
    void temporaryDowngradeDoesNotResetHourlyHistory() throws Exception {
        var paid = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 10);
        for (int i = 0; i < 10; i++) {
            use(paid, Integer.toString(i));
        }

        now = TimeUnit.MINUTES.toNanos(30);
        var free = DDMcpRequestContext.forAccount(paid.accountId(), paid.userId(), 2);
        use(free, "9");
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(free, "0"));
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(paid, "10"));
        use(paid, "0");

        now = TimeUnit.HOURS.toNanos(1);
        for (int i = 10; i < 18; i++) {
            use(paid, Integer.toString(i));
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(paid, "18"));
    }

    @Test
    void pendingSuccessDuringDowngradeStillCountsAfterUpgrade() throws Exception {
        var paid = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 2);
        var reduced = DDMcpRequestContext.forAccount(paid.accountId(), paid.userId(), 1);
        use(paid, "a");
        try (var pending = limiter.reserve(paid, "project", "b")) {
            use(reduced, "a");
            pending.connected();
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(reduced, "b"));
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(paid, "c"));
        use(paid, "b");
    }

    @Test
    void lateSuccessExpiresFromCompletionWithoutDisplacingRetainedConnection() throws Exception {
        var paid = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 2);
        var reduced = DDMcpRequestContext.forAccount(paid.accountId(), paid.userId(), 1);
        use(paid, "a");
        try (var pending = limiter.reserve(paid, "project", "b")) {
            use(reduced, "a");
            now = TimeUnit.MINUTES.toNanos(30);
            pending.connected();
        }
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(reduced, "b"));
        now = TimeUnit.HOURS.toNanos(1);
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(reduced, "c"));
        now = TimeUnit.MINUTES.toNanos(90);
        use(reduced, "c");
    }

    @Test
    void downgradeRetainsOnlyTheMostRecentlyUsedConnections() throws Exception {
        var paid = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 10);
        final var free = DDMcpRequestContext.forAccount(paid.accountId(), paid.userId(), 2);
        use(paid, "a");
        use(paid, "b");
        use(paid, "c");
        use(paid, "a");
        try (var pending = limiter.reserve(paid, "project", "d")) {
            Assertions.assertThrows(DDMcpFunctionException.class, () -> use(free, "b"));
            pending.connected();
        }
        use(free, "c");
        use(free, "a");
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(free, "d"));
        use(paid, "b");
    }

    @Test
    void downgradeKeepsEarlierPendingConnectionUntilItFails() throws Exception {
        var paid = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 2);
        var reduced = DDMcpRequestContext.forAccount(paid.accountId(), paid.userId(), 1);
        try (var first = limiter.reserve(paid, "project", "a");
             var second = limiter.reserve(paid, "project", "b")) {
            Assertions.assertThrows(DDMcpFunctionException.class, () -> use(reduced, "b"));
            second.connected();
        }
        use(reduced, "b");
        Assertions.assertThrows(DDMcpFunctionException.class, () -> use(reduced, "a"));
    }

    @Test
    void concurrentRequestsCannotTakeTheSameLastSlotTwice() throws Exception {
        var caller = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 1);
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> {
                try (var pending = limiter.reserve(caller, "project", "a")) {
                    started.countDown();
                    Assertions.assertTrue(finish.await(2, TimeUnit.SECONDS));
                }
                return null;
            });
            try {
                Assertions.assertTrue(started.await(2, TimeUnit.SECONDS));
                Assertions.assertThrows(DDMcpFunctionException.class, () -> use(caller, "b"));
                use(caller, "a");
            } finally {
                finish.countDown();
            }
            first.get(2, TimeUnit.SECONDS);
            Assertions.assertThrows(DDMcpFunctionException.class, () -> use(caller, "b"));
        }
    }

    @Test
    void closingTwiceDoesNotReleaseAnotherPendingAttempt() throws Exception {
        var caller = DDMcpRequestContext.forAccount(UUID.randomUUID(), UUID.randomUUID(), 1);
        try (var pending = limiter.reserve(caller, "project", "a")) {
            var second = limiter.reserve(caller, "project", "a");
            second.close();
            second.close();
            Assertions.assertThrows(DDMcpFunctionException.class, () -> use(caller, "b"));
        }
        use(caller, "b");
    }

    private void use(@Nullable DDMcpRequestContext context, @NotNull String id) throws DDMcpFunctionException {
        try (var reservation = limiter.reserve(context, "project", id)) {
            Assertions.assertNotNull(reservation);
            reservation.connected();
        }
    }
}
