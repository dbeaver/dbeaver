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

import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSEntityAttributeRef;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableColumn;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableConstraint;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndexColumn;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableIndexDetails;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DBVUtilsTest extends DBeaverUnitTest {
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
        when(accountKey.getAttributeReferences(monitor)).thenReturn(List.of(accountRef));
        when(groupKey.getAttributeReferences(monitor)).thenReturn(List.of(groupAccountRef, groupRef));
        when(accounts.getConstraints(monitor)).thenReturn(List.of(accountKey));
        when(accountsGroups.getConstraints(monitor)).thenReturn(List.of(groupKey));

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
        when(index.isValidForIdentifier()).thenReturn(true);
        when(table.getIndexes(monitor)).thenReturn(List.of(index));
        when(index.getAttributeReferences(monitor)).thenReturn(List.of(accountRef, groupRef));
        when(index.getKeyAttributeReferences(monitor)).thenReturn(List.of(accountRef, groupRef));

        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));

        // INCLUDE columns are returned by some drivers, but only key columns determine uniqueness.
        when(groupId.isRequired()).thenReturn(false);
        when(index.getKeyAttributeReferences(monitor)).thenReturn(List.of(accountRef));
        Assertions.assertTrue(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));

        when(accountId.isRequired()).thenReturn(false);
        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));

        when(accountId.isRequired()).thenReturn(true);
        when(index.isValidForIdentifier()).thenReturn(false);
        Assertions.assertFalse(DBVUtils.isIdentifyingAttributes(monitor, List.of(accountId)));
    }

    @Test
    void evaluatesExtensionNamespaceFunction() {
        var expression = DBVUtils.parseExpression("geo.wktPoint(1, 2)");
        var context = new DBVDataContext(
            mock(DBSObject.class),
            new DBDAttributeBinding[0],
            new Object[0],
            null
        );

        Object result = expression.evaluate(context);

        Assertions.assertNotNull(result);
        Assertions.assertEquals("POINT(1 2)", result.toString());
    }
}
