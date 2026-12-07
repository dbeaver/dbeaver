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

import org.jkiss.dbeaver.ext.mssql.model.SQLServerTableBase;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerTableIndex;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerTableIndexColumn;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerTableColumn;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerTableUniqueKey;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreIndex;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreIndexColumn;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreTableBase;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntityAttributeRef;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableColumn;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableConstraint;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndexColumn;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndexDetails;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.util.List;

import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IdentifierIndexTest {
    @Test
    void postgresIncludesOnlyCatalogKeyAttributes() throws Exception {
        var monitor = mock(DBRProgressMonitor.class);
        var table = mock(PostgreTableBase.class, RETURNS_DEEP_STUBS);
        var row = mock(ResultSet.class);
        when(table.getDataSource().isServerVersionAtLeast(11, 0)).thenReturn(true);
        when(row.getInt("indnkeyatts")).thenReturn(1);
        var index = new PostgreIndex(monitor, table, "idx", row);
        var key = mock(PostgreIndexColumn.class);
        var payload = mock(PostgreIndexColumn.class);
        index.addColumn(key);
        index.addColumn(payload);
        Assertions.assertEquals(List.of(key, payload), index.getAttributeReferences(monitor));
        Assertions.assertEquals(List.of(key), index.getKeyAttributeReferences(monitor));
    }

    @Test
    void disabledSqlServerIndexCannotIdentifyRows() throws Exception {
        var monitor = mock(DBRProgressMonitor.class);
        var table = mock(SQLServerTableBase.class);
        var row = mock(ResultSet.class);
        when(row.getInt("is_unique")).thenReturn(1);
        when(row.getBoolean("is_disabled")).thenReturn(false, true);
        Assertions.assertTrue(new SQLServerTableIndex(table, "idx", DBSIndexType.OTHER, row, false).isValidForIdentifier(monitor));
        Assertions.assertFalse(new SQLServerTableIndex(table, "idx", DBSIndexType.OTHER, row, false).isValidForIdentifier(monitor));
    }

    @Test
    void filteredSqlServerIndexWithHiddenDefinitionCannotIdentifyRows() throws Exception {
        var row = mock(ResultSet.class);
        when(row.getBoolean("has_filter")).thenReturn(true);
        when(row.getInt("is_unique")).thenReturn(1);
        var index = new SQLServerTableIndex(mock(SQLServerTableBase.class), "filtered", DBSIndexType.OTHER, row, false);
        Assertions.assertFalse(index.isValidForIdentifier(mock(DBRProgressMonitor.class)));
    }

    @Test
    void uniqueConstraintUsesItsBackingIndexState() throws Exception {
        var monitor = mock(DBRProgressMonitor.class);
        var table = mock(SQLServerTableBase.class);
        var column = mock(SQLServerTableColumn.class);
        var ref = mock(SQLServerTableIndexColumn.class);
        var index = mock(SQLServerTableIndex.class);
        var constraint = new SQLServerTableUniqueKey(table, "uq", null, DBSEntityConstraintType.UNIQUE_KEY, index, true);
        when(column.getParentObject()).thenReturn(table);
        when(column.isRequired()).thenReturn(true);
        when(ref.getAttribute()).thenReturn(column);
        when(ref.getTableColumn()).thenReturn(column);
        when(index.isUnique()).thenReturn(true);
        when(index.getAttributeReferences(monitor)).thenReturn(List.of(ref));
        when(index.getKeyAttributeReferences(monitor)).thenReturn(List.of(ref));
        doReturn(List.of(constraint)).when(table).getConstraints(monitor);
        when(table.getIndexes(monitor)).thenReturn(List.of(index));

        when(index.isValidForIdentifier(monitor)).thenReturn(false);
        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(column)));
        when(index.isValidForIdentifier(monitor)).thenReturn(true);
        Assertions.assertTrue(DBVUtils.isIdentifyingAttributes(monitor, List.of(column)));
    }

    @Test
    void compositePrimaryKeyColumnCannotBeReferencedAsUniqueKey() throws Exception {
        DBRProgressMonitor monitor = mock(DBRProgressMonitor.class);
        DBSTable accounts = mock(DBSTable.class);
        DBSTable accountsGroups = mock(DBSTable.class);
        DBSTableColumn accountId = mock(DBSTableColumn.class);
        DBSTableColumn groupAccountId = mock(DBSTableColumn.class);
        DBSTableColumn groupId = mock(DBSTableColumn.class);
        DBSTableConstraint accountKey = mock(DBSTableConstraint.class);
        DBSTableConstraint groupKey = mock(DBSTableConstraint.class);
        DBSEntityAttributeRef accountRef = mock(DBSEntityAttributeRef.class);
        DBSEntityAttributeRef groupAccountRef = mock(DBSEntityAttributeRef.class);
        DBSEntityAttributeRef groupRef = mock(DBSEntityAttributeRef.class);

        when(accountId.getParentObject()).thenReturn(accounts);
        when(groupAccountId.getParentObject()).thenReturn(accountsGroups);
        when(accountId.isRequired()).thenReturn(true);
        when(groupAccountId.isRequired()).thenReturn(true);
        when(groupId.isRequired()).thenReturn(true);
        when(accountRef.getAttribute()).thenReturn(accountId);
        when(groupAccountRef.getAttribute()).thenReturn(groupAccountId);
        when(groupRef.getAttribute()).thenReturn(groupId);
        when(accountKey.getConstraintType()).thenReturn(DBSEntityConstraintType.PRIMARY_KEY);
        when(groupKey.getConstraintType()).thenReturn(DBSEntityConstraintType.PRIMARY_KEY);
        doReturn(List.of(accountRef)).when(accountKey).getAttributeReferences(monitor);
        doReturn(List.of(groupAccountRef, groupRef)).when(groupKey).getAttributeReferences(monitor);
        doReturn(List.of(accountKey)).when(accounts).getConstraints(monitor);
        doReturn(List.of(groupKey)).when(accountsGroups).getConstraints(monitor);

        Assertions.assertTrue(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));
        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(groupAccountId)));
    }

    @Test
    void identifyingAttributesRequireCompleteNonNullableUniqueIndex() throws Exception {
        DBRProgressMonitor monitor = mock(DBRProgressMonitor.class);
        DBSTable table = mock(DBSTable.class);
        DBSTableColumn accountId = mock(DBSTableColumn.class);
        DBSTableColumn groupId = mock(DBSTableColumn.class);
        DBSTableIndexDetails index = mock(DBSTableIndexDetails.class);
        DBSTableIndexColumn accountRef = mock(DBSTableIndexColumn.class);
        DBSTableIndexColumn groupRef = mock(DBSTableIndexColumn.class);

        when(accountId.getParentObject()).thenReturn(table);
        when(accountId.getName()).thenReturn("IDAccount");
        when(accountId.isRequired()).thenReturn(true);
        when(groupId.isRequired()).thenReturn(true);
        when(accountRef.getTableColumn()).thenReturn(accountId);
        when(accountRef.getAttribute()).thenReturn(accountId);
        when(groupRef.getTableColumn()).thenReturn(groupId);
        when(index.isUnique()).thenReturn(true);
        when(index.isValidForIdentifier(monitor)).thenReturn(true);
        doReturn(List.of(index)).when(table).getIndexes(monitor);
        doReturn(List.of(accountRef, groupRef)).when(index).getAttributeReferences(monitor);
        doReturn(List.of(accountRef, groupRef)).when(index).getKeyAttributeReferences(monitor);

        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));

        // INCLUDE columns are returned by some drivers, but only key columns determine uniqueness.
        when(groupId.isRequired()).thenReturn(false);
        doReturn(List.of(accountRef)).when(index).getKeyAttributeReferences(monitor);
        Assertions.assertTrue(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));

        when(accountId.isRequired()).thenReturn(false);
        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));
        Assertions.assertTrue(DBVUtils.isReferenceableKey(monitor, List.of(accountId)));

        when(accountId.isRequired()).thenReturn(true);
        when(index.isValidForIdentifier(monitor)).thenReturn(false);
        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));
    }
}
