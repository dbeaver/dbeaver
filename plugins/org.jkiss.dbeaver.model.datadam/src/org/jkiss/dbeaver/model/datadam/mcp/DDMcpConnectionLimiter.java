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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

final class DDMcpConnectionLimiter {
    private static final long WINDOW = TimeUnit.HOURS.toNanos(1);

    private final Map<Caller, ConnectionWindow> callers = new HashMap<>();
    private final LongSupplier clock;
    private long lastCleanup;

    DDMcpConnectionLimiter(@NotNull LongSupplier clock) {
        this.clock = clock;
        lastCleanup = clock.getAsLong();
    }

    @NotNull
    synchronized Reservation reserve(
        @Nullable DDMcpRequestContext context,
        @NotNull String projectId,
        @NotNull String datasourceId
    ) throws DDMcpFunctionException {
        if (context == null || context.limits() == null || context.limits().connectionsPerHour() == null) {
            return Reservation.UNLIMITED;
        }
        int limit = context.limits().connectionsPerHour();
        if (limit <= 0) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                "Your subscription does not allow MCP database connections.");
        }

        long now = clock.getAsLong();
        if (now - lastCleanup >= WINDOW) {
            callers.values().removeIf(window -> window.isExpired(now));
            lastCleanup = now;
        }
        var caller = new Caller(context.accountId(), context.userId());
        var window = callers.computeIfAbsent(caller, ignored -> new ConnectionWindow());
        var usage = window.reserve(new Connection(projectId, datasourceId), limit, now);
        return new Reservation(connected -> finish(window, usage, connected));
    }

    // Only accounting uses the limiter lock. Database I/O runs between reserve and close.
    private synchronized void finish(@NotNull ConnectionWindow window, @NotNull Usage usage, boolean connected) {
        window.finish(usage, connected, clock.getAsLong());
    }

    private static final class ConnectionWindow {
        // Most recently used first. After a downgrade only the first limit entries can be reused.
        private final List<Usage> entries = new ArrayList<>();
        private int limit;

        boolean isExpired(long now) {
            return entries.stream().allMatch(usage -> usage.expired(now));
        }

        @NotNull
        Usage reserve(@NotNull Connection key, int limit, long now) throws DDMcpFunctionException {
            entries.removeIf(usage -> usage.expired(now));
            this.limit = limit;
            int index = 0;
            while (index < entries.size() && !entries.get(index).key.equals(key)) {
                index++;
            }
            if (index >= limit) {
                throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                    "MCP limit reached (" + limit + " distinct database connections per hour). "
                        + "Reuse a recently used connection or try again later.");
            }
            if (index == entries.size()) {
                entries.add(new Usage(key));
            }
            Usage usage = entries.get(index);
            usage.pending++;
            return usage;
        }

        void finish(@NotNull Usage usage, boolean connected, long now) {
            usage.pending--;
            if (connected) {
                usage.lastUsed = now;
                // A late success still counts for an hour, but cannot undo a downgrade.
                int index = entries.indexOf(usage);
                if (index > 0 && index < limit) {
                    entries.remove(index);
                    entries.addFirst(usage);
                }
            } else if (usage.pending == 0 && usage.lastUsed == null) {
                entries.remove(usage);
            }
        }
    }

    static final class Reservation implements AutoCloseable {
        private static final Reservation UNLIMITED = new Reservation(null);

        @Nullable
        private Consumer<Boolean> onClose;
        private boolean connected;

        private Reservation(@Nullable Consumer<Boolean> onClose) {
            this.onClose = onClose;
        }

        synchronized void connected() {
            if (onClose != null) {
                connected = true;
            }
        }

        @Override
        public synchronized void close() {
            if (onClose != null) {
                onClose.accept(connected);
                onClose = null;
            }
        }
    }

    private static final class Usage {
        @NotNull
        final Connection key;
        int pending;
        @Nullable
        Long lastUsed;

        Usage(@NotNull Connection key) {
            this.key = key;
        }

        boolean expired(long now) {
            return pending == 0 && lastUsed != null && now - lastUsed >= WINDOW;
        }
    }

    private record Caller(@Nullable UUID accountId, @NotNull UUID userId) {
    }

    private record Connection(@NotNull String projectId, @NotNull String datasourceId) {
    }
}
