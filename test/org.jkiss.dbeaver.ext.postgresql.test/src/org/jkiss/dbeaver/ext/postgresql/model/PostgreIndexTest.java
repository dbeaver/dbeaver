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
package org.jkiss.dbeaver.ext.postgresql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.postgresql.PostgreConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.sql.SQLException;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PostgreIndexTest extends DBeaverUnitTest {

    private static final String EXCLUSION_NAME = "foo_ck";
    private static final String CHECK_NAME = "positive_ck";

    private PostgreTableRegular table;

    @BeforeEach
    public void setUp() throws Exception {
        DBPDataSourceContainer dataSourceContainer = configureTestContainer("postgresql");
        PostgreDataSource dataSource = new PostgreDataSource(dataSourceContainer, "PG Test", "postgres") {
            @Override
            public boolean isServerVersionAtLeast(int major, int minor) {
                return major <= 10;
            }
        };
        PostgreRole testUser = new PostgreRole(null, "tester", "test", true);
        PostgreDatabase database = dataSource.createDatabaseImpl(monitor, "testdb", testUser, null, null, null);
        PostgreSchema schema = new PostgreSchema(database, "test_schema", testUser);
        table = new PostgreTableRegular(schema) {
            @Nullable
            @Override
            public PostgreTableConstraintBase getConstraint(@NotNull DBRProgressMonitor monitor, @NotNull String ukName) {
                if (EXCLUSION_NAME.equals(ukName)) {
                    return new PostgreTableConstraint(this, EXCLUSION_NAME, PostgreConstants.CONSTRAINT_EXCLUSIVE);
                }
                if (CHECK_NAME.equals(ukName)) {
                    return new PostgreTableConstraint(this, CHECK_NAME, DBSEntityConstraintType.CHECK);
                }
                return null;
            }
        };
        table.setName("t");
    }

    @Test
    public void exclusionConstraintIndexIsConstraintIndex() throws Exception {
        PostgreIndex index = new PostgreIndex(monitor, table, EXCLUSION_NAME, indexResult(true));
        Assertions.assertTrue(index.isPrimaryKeyIndex());
    }

    @Test
    public void plainIndexNamedAfterCheckConstraintIsNotConstraintIndex() throws Exception {
        PostgreIndex index = new PostgreIndex(monitor, table, CHECK_NAME, indexResult(false));
        Assertions.assertFalse(index.isPrimaryKeyIndex());
    }

    @NotNull
    private static ResultSet indexResult(boolean exclusion) throws SQLException {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getBoolean("indisunique")).thenReturn(false);
        when(resultSet.getBoolean("indisexclusion")).thenReturn(exclusion);
        return resultSet;
    }
}
