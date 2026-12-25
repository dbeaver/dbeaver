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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.model.GenericExecutionContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCConnectionImpl;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import java.util.concurrent.atomic.AtomicBoolean;

final class ClickhouseExecutionContext extends GenericExecutionContext {
    private final AtomicBoolean userSessionActive = new AtomicBoolean();

    ClickhouseExecutionContext(@NotNull JDBCRemoteInstance instance, @NotNull String purpose) {
        super(instance, purpose);
    }

    @Override
    public boolean supportsCatalogChange() {
        // The modern driver uses setSchema for the database. setCatalog silently does nothing.
        return !getDataSource().isOmitCatalog() && super.supportsCatalogChange();
    }

    @NotNull
    @Override
    public JDBCSession openSession(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionPurpose purpose,
        @NotNull String taskTitle
    ) {
        if (!purpose.isUser() || !getDataSource().isDriverVersionAtLeast(0, 8)
            || !DBUtils.isOpenSeparateEditorConnection(getDataSource().getContainer())
        ) {
            return super.openSession(monitor, purpose, taskTitle);
        }

        // ClickHouse locks the HTTP session until the result is consumed. Keep sequential work
        // on the editor connection (including temporary tables), and isolate only overlapping jobs.
        boolean primary = userSessionActive.compareAndSet(false, true);
        var target = primary ? this : createConcurrentContext();
        return new JDBCConnectionImpl(target, monitor, purpose, taskTitle) {
            private boolean closed;

            @Override
            public synchronized void close() {
                if (closed) {
                    return;
                }
                closed = true;
                try {
                    super.close();
                } finally {
                    if (primary) {
                        userSessionActive.set(false);
                    } else {
                        target.close();
                    }
                }
            }
        };
    }

    @NotNull
    private GenericExecutionContext createConcurrentContext() {
        // JDBC sessions connect lazily. Use the normal bootstrap and copy the editor's active database.
        return new GenericExecutionContext(getOwnerInstance(), "Concurrent query") {
            @Override
            public void connect(@NotNull DBRProgressMonitor monitor) throws DBCException {
                connect(monitor, null, null, ClickhouseExecutionContext.this, true);
            }
        };
    }
}
