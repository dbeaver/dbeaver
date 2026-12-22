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
package org.jkiss.dbeaver.model.ai;

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPHiddenObject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseFolder;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseItem;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.registry.DBNRegistry;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityAttribute;
import org.jkiss.dbeaver.model.struct.DBSEntityType;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.registry.DataSourceNavigatorSettings;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AIScopeNavigatorTest {
    @Test
    void failedConnectionLookupRestoresThePreviousView() {
        var connection = mock(DBPDataSourceContainer.class);
        var workspace = mock(DBPWorkspace.class);
        var view = new DataSourceNavigatorSettings(DataSourceNavigatorSettings.PRESET_ADVANCED.getSettings());
        view.setShowSystemObjects(false);
        try (var extensions = mockStatic(DBNRegistry.class, withSettings().mockMaker("mock-maker-inline"))) {
            var registry = mock(DBNRegistry.class);
            extensions.when(DBNRegistry::getInstance).thenReturn(registry);
            var navigator = new AIScopeNavigator(workspace, view);
            try {
                view.setShowSystemObjects(true);
                view.setHideFolders(true);
                when(connection.getProject()).thenThrow(new IllegalStateException("Project closed"));
                assertThrows(IllegalStateException.class, () -> navigator.withConnection(connection, view, node -> node));
                assertFalse(navigator.getBrowseSettings(connection).isHideFolders());
                assertFalse(navigator.isShowSystemObjects());
            } finally {
                navigator.dispose();
            }
        }
    }

    @Test
    void acceptsOnlyScopeObjectsFromSimpleView() {
        assertEquals(AIScopeNavigator.Type.CATALOG, AIScopeNavigator.getType(mock(DBSCatalog.class)));
        assertEquals(AIScopeNavigator.Type.SCHEMA, AIScopeNavigator.getType(mock(DBSSchema.class)));
        DBSEntity entity = mock(DBSEntity.class);
        when(entity.getEntityType()).thenReturn(DBSEntityType.TABLE);
        assertEquals(AIScopeNavigator.Type.TABLE, AIScopeNavigator.getType(entity));
        when(entity.getEntityType()).thenReturn(DBSEntityType.VIEW);
        assertEquals(AIScopeNavigator.Type.VIEW, AIScopeNavigator.getType(entity));
        when(entity.getEntityType()).thenReturn(DBSEntityType.TYPE);
        assertNull(AIScopeNavigator.getType(entity));
        assertNull(AIScopeNavigator.getType(mock(DBSEntityAttribute.class)));
    }

    @Test
    void returnsOnlySelectableChildrenAndPreservesTheirNodes() throws DBException {
        var monitor = mock(DBRProgressMonitor.class);
        var parent = mock(DBNDatabaseNode.class);
        var schema = mock(DBNDatabaseItem.class);
        var hidden = mock(DBNDatabaseItem.class);
        var column = mock(DBNDatabaseItem.class);
        var hiddenSchema = mock(DBSSchema.class, withSettings().extraInterfaces(DBPHiddenObject.class));
        when(((DBPHiddenObject) hiddenSchema).isHidden()).thenReturn(true);
        when(schema.getObject()).thenReturn(mock(DBSSchema.class));
        when(hidden.getObject()).thenReturn(hiddenSchema);
        when(column.getObject()).thenReturn(mock(DBSEntityAttribute.class));
        when(parent.getChildren(monitor)).thenReturn(new DBNDatabaseNode[] {schema, hidden, column});

        var items = AIScopeNavigator.getScopeChildren(monitor, parent);
        assertEquals(List.of(new AIScopeNavigator.ScopeItem(schema, AIScopeNavigator.Type.SCHEMA)), items);
        assertSame(schema.getObject(), items.getFirst().object());
    }

    @Test
    void exposesEntityFoldersForBrowsingOnly() throws DBException {
        var monitor = mock(DBRProgressMonitor.class);
        var parent = mock(DBNDatabaseNode.class);
        var tables = mock(DBNDatabaseFolder.class);
        var columns = mock(DBNDatabaseFolder.class);
        doReturn(DBSEntity.class).when(tables).getChildrenClass();
        doReturn(DBSEntityAttribute.class).when(columns).getChildrenClass();
        when(parent.getChildren(monitor)).thenReturn(new DBNDatabaseNode[] {tables, columns});

        assertEquals(
            List.of(new AIScopeNavigator.ScopeItem(tables, AIScopeNavigator.Type.FOLDER)),
            AIScopeNavigator.getScopeChildren(monitor, parent)
        );
        assertNull(AIScopeNavigator.getType(tables));
    }

    @Test
    void cancellationIsNotAnEmptyBranch() throws DBException {
        var monitor = mock(DBRProgressMonitor.class);
        var parent = mock(DBNDatabaseNode.class);
        assertTrue(AIScopeNavigator.getScopeChildren(monitor, parent).isEmpty());
        when(monitor.isCanceled()).thenReturn(true);
        assertThrows(DBInterruptedException.class, () -> AIScopeNavigator.getScopeChildren(monitor, parent));
    }
}
