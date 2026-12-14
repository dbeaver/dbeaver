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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class DDMcpConnectionLimiter {
    private static final int FREE_LIMIT = 2;
    private static final long WINDOW = TimeUnit.HOURS.toNanos(1);

    private final Map<Key, Usage> connections = new HashMap<>();
    private final LongSupplier clock;

    DDMcpConnectionLimiter(@NotNull LongSupplier clock) {
        this.clock = clock;
    }

    // Reserve before connecting, without holding the lock during database I/O.
    @NotNull
    synchronized Reservation reserve(
        @Nullable DDMcpFunctionCall.Limits limits,
        @NotNull String projectId,
        @NotNull String datasourceId
    ) throws DDMcpFunctionException {
        long now = clock.getAsLong();
        connections.values().removeIf(usage -> usage.pending == 0 && now - usage.lastUsed >= WINDOW);
        var caller = limits == null ? new Caller(null, null) : new Caller(limits.accountId(), limits.userId());
        var key = new Key(caller, projectId, datasourceId);
        Integer configured = limits == null ? null : limits.connectionsPerHour();
        int limit = configured == null || configured < 0 ? FREE_LIMIT : configured;
        if (limit == 0) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                "Your subscription does not allow MCP database connections.");
        }
        if (!connections.containsKey(key) && connections.keySet().stream().filter(k -> k.caller().equals(caller)).count() >= limit) {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED,
                "MCP limit reached (" + limit + " distinct database connections per hour). "
                    + "Reuse a recently used connection or try again later.");
        }
        connections.computeIfAbsent(key, ignored -> new Usage()).pending++;
        return new Reservation(key);
    }

    final class Reservation implements AutoCloseable {
        private final Key key;
        private boolean connected;

        private Reservation(@NotNull Key key) {
            this.key = key;
        }

        void connected() {
            connected = true;
        }

        @Override
        public void close() {
            synchronized (DDMcpConnectionLimiter.this) {
                Usage usage = connections.get(key);
                if (connected) {
                    usage.lastUsed = clock.getAsLong();
                    usage.used = true;
                }
                if (--usage.pending == 0 && !usage.used) {
                    connections.remove(key);
                }
            }
        }
    }

    private static final class Usage {
        int pending;
        boolean used;
        long lastUsed;
    }

    private record Caller(@Nullable UUID accountId, @Nullable UUID userId) {
    }

    private record Key(@NotNull Caller caller, @NotNull String projectId, @NotNull String datasourceId) {
    }
}
