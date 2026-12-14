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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class DDMcpConnectionLimiter {
    private static final int FREE_LIMIT = 2;
    private static final long WINDOW = TimeUnit.HOURS.toNanos(1);

    private final Map<Caller, Window> callers = new HashMap<>();
    private final LongSupplier clock;
    private long lastCleanup;

    DDMcpConnectionLimiter(@NotNull LongSupplier clock) {
        this.clock = clock;
        lastCleanup = clock.getAsLong();
    }

    // Reserve before connecting, without holding the lock during database I/O.
    @NotNull
    synchronized Reservation reserve(
        @Nullable DDMcpRequestContext context,
        @NotNull String projectId,
        @NotNull String datasourceId
    ) throws DDMcpFunctionException {
        long now = clock.getAsLong();
        if (now - lastCleanup >= WINDOW) {
            callers.values().removeIf(window -> window.entries.values().stream().allMatch(usage -> usage.expired(now)));
            lastCleanup = now;
        }
        Integer configured = context == null || context.limits() == null ? null : context.limits().connectionsPerHour();
        int limit = configured == null || configured < 0 ? FREE_LIMIT : configured;
        if (limit == 0) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                "Your subscription does not allow MCP database connections.");
        }

        var caller = context == null ? new Caller(null, null) : new Caller(context.accountId(), context.userId());
        var window = callers.computeIfAbsent(caller, ignored -> new Window());
        window.entries.values().removeIf(usage -> usage.expired(now));
        window.limit = limit;
        var key = new Connection(projectId, datasourceId);
        if (!window.allows(key)) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                "MCP limit reached (" + limit + " distinct database connections per hour). "
                    + "Reuse a recently used connection or try again later.");
        }
        Usage usage = window.entries.get(key);
        if (usage == null) {
            usage = new Usage();
            window.entries.putFirst(key, usage);
        }
        usage.pending++;
        return new Reservation(window, key, usage);
    }

    private static final class Window {
        private final LinkedHashMap<Connection, Usage> entries = new LinkedHashMap<>();
        private int limit;

        // A lower limit restricts reuse to the most recent entries without erasing hourly history.
        boolean allows(@NotNull Connection key) {
            if (entries.size() <= limit) {
                return entries.size() < limit || entries.containsKey(key);
            }
            return entries.reversed().keySet().stream().limit(limit).anyMatch(key::equals);
        }
    }

    final class Reservation implements AutoCloseable {
        private final Window window;
        private final Connection key;
        private final Usage usage;
        private boolean connected;
        private boolean closed;

        private Reservation(@NotNull Window window, @NotNull Connection key, @NotNull Usage usage) {
            this.window = window;
            this.key = key;
            this.usage = usage;
        }

        void connected() {
            connected = true;
        }

        @Override
        public void close() {
            synchronized (DDMcpConnectionLimiter.this) {
                if (closed) {
                    return;
                }
                closed = true;
                usage.pending--;
                if (connected) {
                    usage.lastUsed = clock.getAsLong();
                    // A late completion must not displace a connection retained by a downgrade.
                    if (window.allows(key)) {
                        window.entries.putLast(key, usage);
                    }
                } else if (usage.pending == 0 && usage.lastUsed == null) {
                    window.entries.remove(key);
                }
            }
        }
    }

    private static final class Usage {
        int pending;
        @Nullable
        Long lastUsed;

        boolean expired(long now) {
            return pending == 0 && lastUsed != null && now - lastUsed >= WINDOW;
        }
    }

    private record Caller(@Nullable UUID accountId, @Nullable UUID userId) {
    }

    private record Connection(@NotNull String projectId, @NotNull String datasourceId) {
    }
}
