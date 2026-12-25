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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ModelPreferences.SeparateConnectionBehavior;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class ClickhouseExecutionContextTest extends DBeaverUnitTest {
    @NotNull
    private ClickhouseExecutionContext createContext(boolean modernDriver) throws DBException {
        var container = configureTestContainer(modernDriver ? "com_clickhouse" : "yandex_clickhouse");
        var dataSource = new GenericDataSource(monitor, new ClickhouseMetaModel(), container, new ClickhouseSQLDialect()) {
            @Override
            public boolean isDriverVersionAtLeast(int major, int minor) {
                return modernDriver;
            }

            @Override
            public boolean isOmitCatalog() {
                return modernDriver;
            }

            @NotNull
            @Override
            protected Connection openConnection(
                @NotNull DBRProgressMonitor monitor,
                @Nullable JDBCExecutionContext context,
                @NotNull String purpose
            ) {
                return mock(Connection.class);
            }
        };
        return new ClickhouseExecutionContext(new JDBCRemoteInstance(dataSource) {}, "Editor");
    }

    @Test
    public void activeDatabaseUsesSchemaInsteadOfCatalog() throws Exception {
        try (var context = createContext(true)) {
            when(context.getConnection(monitor).getSchema()).thenReturn("analytics");
            context.refreshDefaults(monitor, false);
            assertTrue(context.supportsSchemaChange());
            assertFalse(context.supportsCatalogChange());
        }
    }

    @Test
    public void overlappingQueriesUseIndependentConnectionsUntilSessionClose() throws Exception {
        try (var context = createContext(true)) {
            Connection primary;
            try (var first = context.openSession(monitor, DBCExecutionPurpose.USER, "First")) {
                primary = first.getOriginal();
                Connection temporary;
                try (var second = context.openSession(monitor, DBCExecutionPurpose.USER_SCRIPT, "Second")) {
                    temporary = second.getOriginal();
                    assertNotSame(primary, temporary);
                    assertSame(temporary, second.getOriginal());
                }
                verify(temporary).close();
                try (var third = context.openSession(monitor, DBCExecutionPurpose.USER_FILTERED, "Third")) {
                    assertNotSame(primary, third.getOriginal());
                }
            }
            try (var next = context.openSession(monitor, DBCExecutionPurpose.USER, "Next")) {
                assertSame(primary, next.getOriginal());
            }
            verify(primary, never()).close();
            assertArrayEquals(new JDBCExecutionContext[] {context}, context.getOwnerInstance().getAllContexts());
        }
    }

    @Test
    public void closingPrimaryFirstLetsNextQueryReuseIt() throws Exception {
        try (var context = createContext(true);
             var first = context.openSession(monitor, DBCExecutionPurpose.USER, "First");
             var second = context.openSession(monitor, DBCExecutionPurpose.USER, "Second")) {
            first.close();
            try (var next = context.openSession(monitor, DBCExecutionPurpose.USER, "Next")) {
                assertSame(context, next.getExecutionContext());
                assertNotSame(context, second.getExecutionContext());
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"true, ALWAYS, true", "true, NEVER, false", "false, ALWAYS, false"})
    public void respectsDriverAndConnectionPreference(
        boolean modern,
        @NotNull SeparateConnectionBehavior behavior,
        boolean isolate
    ) throws Exception {
        try (var context = createContext(modern)) {
            context.getDataSource().getContainer().getPreferenceStore()
                .setValue(ModelPreferences.EDITOR_SEPARATE_CONNECTION, behavior.name());
            try (var first = context.openSession(monitor, DBCExecutionPurpose.USER, "First");
                 var second = context.openSession(monitor, DBCExecutionPurpose.USER, "Second")) {
                assertEquals(isolate, first.getExecutionContext() != second.getExecutionContext());
            }
        }
    }
}
