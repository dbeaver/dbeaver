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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.struct.DBSEntity;

import java.util.List;

public interface DBCTemporaryTableManager {
    /** Track a completed statement and return temporary tables and remaining navigator operations. */
    @NotNull
    Changes handleSessionQuery(
        @NotNull DBCSession session, @NotNull SQLQuery query, boolean successful,
        boolean autoRefresh, @NotNull List<SQLObjectOperation> operations
    );

    record Changes(@NotNull List<? extends TemporaryTable> tables, @NotNull List<SQLObjectOperation> navigatorOperations) {
    }

    @Nullable
    TemporaryTable resolveTemporaryTable(@NotNull DBRProgressMonitor monitor, @NotNull DBCEntityMetaData metadata) throws DBException;

    interface TemporaryTable extends DBSEntity {
        /** Whether this metadata still represents the table in its original physical session. */
        default boolean isCurrentTemporaryTable() {
            return true;
        }

        boolean refreshTemporaryMetadata(@NotNull DBRProgressMonitor monitor) throws DBException;
    }
}
