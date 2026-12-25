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
package org.jkiss.dbeaver.model.impl.jdbc.exec;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.exec.DBCFileWriteDeniedException;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

final class JDBCQueryScope {
    private static final Consumer<String> DIAGNOSTICS = message -> Log.getLog(JDBCQueryScope.class).warn(message);
    private static final Function<AtomicBoolean, ScopedValue.Carrier> SCOPE = loadScope();

    private JDBCQueryScope() {
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static Function<AtomicBoolean, ScopedValue.Carrier> loadScope() {
        String provider = System.getProperty("dbeaver.jdbcGuard.scopeProvider");
        if (provider == null) {
            return null;
        }
        try {
            // The optional agent lives on the bootstrap path outside the OSGi bundle graph.
            Class<?> guard = Class.forName(provider, true, null);
            var factory = guard.getMethod("queryScopeFactory", Consumer.class).invoke(null, DIAGNOSTICS);
            return (Function<AtomicBoolean, ScopedValue.Carrier>) java.util.Objects.requireNonNull(factory);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot initialize JDBC query scope", e);
        }
    }

    static <T> T call(@NotNull ScopedValue.CallableOp<T, SQLException> action) throws SQLException {
        if (SCOPE == null) {
            return action.call();
        }
        var denied = new AtomicBoolean();
        T result;
        try {
            result = SCOPE.apply(denied).call(action);
        } catch (SQLException | RuntimeException e) {
            if (!denied.get()) {
                throw e;
            }
            throw new DBCFileWriteDeniedException(e);
        }
        // Some drivers consume the I/O failure without reporting it to the caller.
        if (denied.get()) {
            throw new DBCFileWriteDeniedException(null);
        }
        return result;
    }

    @FunctionalInterface
    interface Binding {
        void bind() throws SQLException;
    }

    static void bind(@NotNull Binding binding) throws SQLException {
        if (SCOPE == null) {
            binding.bind();
        } else {
            call(() -> {
                binding.bind();
                return null;
            });
        }
    }
}
