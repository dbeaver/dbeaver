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
package org.jkiss.dbeaver.model.navigator;

import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPObjectWithLongId;
import org.jkiss.dbeaver.model.DBPUniqueObject;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.navigator.meta.DBXTreeItem;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

public class DBNDatabaseNodeTest {
    @Test
    public void uniqueObjectNameUsedAsNodeId() {
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class, Mockito.CALLS_REAL_METHODS);
        DBSObject object = Mockito.mock(
            DBSObject.class,
            Mockito.withSettings().extraInterfaces(DBPUniqueObject.class));
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(((DBPUniqueObject) object).getUniqueName()).thenReturn("procedure#2");

        Assertions.assertEquals("procedure#2", node.getNodeId());
    }

    @Test
    public void objectIdUsedAsNodeIdFallback() {
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class, Mockito.CALLS_REAL_METHODS);
        DBSObject object = Mockito.mock(
            DBSObject.class,
            Mockito.withSettings().extraInterfaces(DBPObjectWithLongId.class));
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.doReturn("table").when(node).getNodeDisplayName();
        Mockito.when(((DBPObjectWithLongId) object).getObjectId()).thenReturn(42L);

        Assertions.assertEquals("table_42", node.getNodeId());
    }

    @Test
    public void isolatedNavigatorIgnoresFiltersWithoutChangingTheSessionNavigator() {
        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        DBPWorkspace workspace = Mockito.mock(DBPWorkspace.class);
        DBNModel session = new DBNModel(platform, workspace);
        DBNModel isolated = new DBNModel(platform, workspace) {
            @Override
            protected boolean isObjectFilteringEnabled() {
                return false;
            }
        };
        DBPDataSourceContainer connection = Mockito.mock(DBPDataSourceContainer.class);
        DBSObjectFilter filter = new DBSObjectFilter();
        filter.addExclude("users");
        Mockito.when(connection.getObjectFilter(DBSEntity.class, null, false)).thenReturn(filter);
        DBXTreeItem meta = Mockito.mock(DBXTreeItem.class);
        DBNDatabaseNode parent = Mockito.mock(DBNDatabaseNode.class);
        Mockito.when(parent.getDataSourceContainer()).thenReturn(connection);
        Mockito.doReturn(DBSEntity.class).when(parent).getChildrenOrFolderClass(meta);
        Mockito.when(parent.getNodeFilter(meta, false)).thenCallRealMethod();
        Mockito.when(parent.getModel()).thenReturn(session, isolated, session);

        Assertions.assertSame(filter, parent.getNodeFilter(meta, false));
        Assertions.assertNull(parent.getNodeFilter(meta, false));
        Assertions.assertSame(filter, parent.getNodeFilter(meta, false));
        Assertions.assertFalse(filter.matches("users"));
    }
}
