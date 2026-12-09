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
package org.jkiss.dbeaver.model.virtual;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntityAttribute;
import org.jkiss.dbeaver.model.struct.DBSEntityAttributeRef;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableColumn;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableConstraint;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class VirtualForeignKeyDirectionTest {
    @Test
    void bothDragsReferenceAccounts() throws DBException {
        var monitor = mock(DBRProgressMonitor.class);
        var accounts = primaryKey(monitor, "IDAccount");
        var accountsGroups = primaryKey(monitor, "IDAccount", "IDGroup");
        var parent = List.of(accounts.getFirst());
        var child = List.of(accountsGroups.getFirst());

        assertFalse(DBVUtils.shouldSwapVirtualForeignKeyDirection(monitor, child, parent));
        assertTrue(DBVUtils.shouldSwapVirtualForeignKeyDirection(monitor, parent, child));
    }

    @NotNull
    private static List<DBSEntityAttribute> primaryKey(
        @NotNull DBRProgressMonitor monitor, @NotNull String... columnNames
    ) throws DBException {
        var table = mock(DBSTable.class);
        var pk = mock(DBSTableConstraint.class);
        var refs = new ArrayList<DBSEntityAttributeRef>();
        var columns = new ArrayList<DBSEntityAttribute>();
        for (String name : columnNames) {
            var column = mock(DBSTableColumn.class);
            when(column.getName()).thenReturn(name);
            when(column.getParentObject()).thenReturn(table);
            when(column.isRequired()).thenReturn(true);
            var ref = mock(DBSEntityAttributeRef.class);
            when(ref.getAttribute()).thenReturn(column);
            columns.add(column);
            refs.add(ref);
        }
        when(pk.getConstraintType()).thenReturn(DBSEntityConstraintType.PRIMARY_KEY);
        doReturn(refs).when(pk).getAttributeReferences(monitor);
        doReturn(List.of(pk)).when(table).getConstraints(monitor);
        return columns;
    }
}
