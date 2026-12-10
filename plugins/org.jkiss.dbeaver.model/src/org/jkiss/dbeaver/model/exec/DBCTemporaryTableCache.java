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
package org.jkiss.dbeaver.model.exec;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPRefreshableObject;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.SessionOperation;
import org.jkiss.dbeaver.model.struct.DBSEntity;

import java.util.List;

/** Provides access to temporary tables tracked for one execution context. */
public interface DBCTemporaryTableCache {
    /** Returns the session objects affected by this statement for the standard DDL refresh. */
    @NotNull
    List<? extends TemporaryTable> applySessionOperations(
        @NotNull List<SessionOperation> operations, boolean successful
    );

    @Nullable
    TemporaryTable resolveTemporaryTable(@NotNull DBCEntityMetaData metadata);

    /** A table whose metadata is available in the originating connection. */
    interface TemporaryTable extends DBSEntity, DBPRefreshableObject {
    }
}
