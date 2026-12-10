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
package org.jkiss.dbeaver.model.sql;

import org.jkiss.code.NotNull;

import java.util.List;

/**
 * Object operations and connection-local effects recognized for one statement.
 */
public record SQLStatementAnalysis(
    @NotNull List<SQLObjectOperation> objectOperations,
    @NotNull List<SessionOperation> sessionOperations
) {
    public SQLStatementAnalysis {
        objectOperations = List.copyOf(objectOperations);
        sessionOperations = List.copyOf(sessionOperations);
    }

    /** An effect on the current database or temporary tables in the connection. */
    public sealed interface SessionOperation
        permits UseDatabase, CreateTemporaryTable, RefreshTable, RenameTable, DropTable, RefreshAllTables {
    }

    public record UseDatabase(@NotNull String name) implements SessionOperation {
    }

    public record CreateTemporaryTable(@NotNull List<String> name, boolean ifNotExists, boolean replace) implements SessionOperation {
    }

    public record RefreshTable(@NotNull List<String> name) implements SessionOperation {
    }

    public record RenameTable(
        @NotNull List<String> source, @NotNull List<String> destination, boolean standalone
    ) implements SessionOperation {
    }

    public record DropTable(@NotNull List<String> name) implements SessionOperation {
    }

    public enum RefreshAllTables implements SessionOperation {
        INSTANCE
    }
}
