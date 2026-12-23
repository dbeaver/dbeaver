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
package org.jkiss.dbeaver.tools.compare.simple;

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceFolder;
import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseFolder;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNEvent;
import org.jkiss.dbeaver.model.navigator.DBNLocalFolder;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNProjectDatabases;
import org.jkiss.dbeaver.model.navigator.DBNUtils;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.List;

public class CompareObjectsExecutorTest extends DBeaverUnitTest {

    @Test
    public void testCompareObjectsRefreshMetadataSuccess() throws Exception {
        CompareObjectsSettings settings = new CompareObjectsSettings();
        settings.setRefreshMetadata(true);

        DBNDatabaseNode parentNode = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        DBSObject object = Mockito.mock(DBSObject.class);
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(node.getParentNode()).thenReturn(parentNode);
        Mockito.when(parentNode.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{node});
        Mockito.when(node.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(parentNode);
        Mockito.when(node.isDisposed()).thenReturn(false);

        settings.setNodes(List.of(node));

        try (MockedStatic<DBNUtils> dbnUtils = Mockito.mockStatic(DBNUtils.class)) {
            dbnUtils.when(() -> DBNUtils.getNodeByObject(Mockito.any(), Mockito.eq(object), Mockito.eq(false)))
                .thenReturn(node);

            CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
            CompareReport report = executor.compareObjects(new VoidProgressMonitor(), List.of(node));
            Assertions.assertNotNull(report);
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataDelegatedRefreshSuccess() throws Exception {
        CompareObjectsSettings settings = new CompareObjectsSettings();
        settings.setRefreshMetadata(true);

        DBNDatabaseNode ancestorNode = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode childNode = Mockito.mock(DBNDatabaseNode.class);
        DBSObject object = Mockito.mock(DBSObject.class);
        Mockito.when(childNode.getObject()).thenReturn(object);
        Mockito.when(childNode.getParentNode()).thenReturn(ancestorNode);
        Mockito.when(ancestorNode.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{childNode});
        // Delegated refresh returns ancestorNode instead of childNode
        Mockito.when(childNode.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(ancestorNode);
        Mockito.when(childNode.isDisposed()).thenReturn(false);

        settings.setNodes(List.of(childNode));

        try (MockedStatic<DBNUtils> dbnUtils = Mockito.mockStatic(DBNUtils.class)) {
            dbnUtils.when(() -> DBNUtils.getNodeByObject(Mockito.any(), Mockito.eq(object), Mockito.eq(false)))
                .thenReturn(childNode);

            CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
            CompareReport report = executor.compareObjects(new VoidProgressMonitor(), List.of(childNode));
            Assertions.assertNotNull(report);
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataFolderRootSuccess() throws Exception {
        CompareObjectsSettings settings = new CompareObjectsSettings();
        settings.setRefreshMetadata(true);

        DBNDatabaseFolder folderNode = Mockito.mock(DBNDatabaseFolder.class);
        DBSObject object = Mockito.mock(DBSObject.class);
        Mockito.when(folderNode.getObject()).thenReturn(object);
        Mockito.when(folderNode.getParentNode()).thenReturn(null);
        Mockito.when(folderNode.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(folderNode);
        Mockito.when(folderNode.isDisposed()).thenReturn(false);

        settings.setNodes(List.of(folderNode));

        try (MockedStatic<DBNUtils> dbnUtils = Mockito.mockStatic(DBNUtils.class)) {
            dbnUtils.when(() -> DBNUtils.getNodeByObject(Mockito.any(), Mockito.eq(object), Mockito.eq(false)))
                .thenReturn(folderNode);

            CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
            CompareReport report = executor.compareObjects(new VoidProgressMonitor(), List.of(folderNode));
            Assertions.assertNotNull(report);
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataInNestedConnectionFolder() throws Exception {
        DBNProjectDatabases project = Mockito.mock(DBNProjectDatabases.class);
        DBPDataSourceFolder outerFolder = Mockito.mock(DBPDataSourceFolder.class);
        DBPDataSourceFolder innerFolder = Mockito.mock(DBPDataSourceFolder.class);
        Mockito.when(outerFolder.getChildren()).thenReturn(new DBPDataSourceFolder[]{innerFolder});
        Mockito.when(innerFolder.getParent()).thenReturn(outerFolder);

        DBNLocalFolder outerNode = new DBNLocalFolder(project, outerFolder);
        DBNLocalFolder innerNode = new DBNLocalFolder(project, innerFolder);
        Mockito.when(project.getFolderNode(outerFolder)).thenReturn(outerNode);
        Mockito.when(project.getFolderNode(innerFolder)).thenReturn(innerNode);
        Mockito.when(project.getChildren(Mockito.any())).thenReturn(new DBNNode[]{outerNode});

        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(container.getFolder()).thenReturn(innerFolder);
        DBNDataSource connection = Mockito.mock(DBNDataSource.class);
        Mockito.when(connection.getDataSourceContainer()).thenReturn(container);
        Mockito.when(connection.getParentNode()).thenReturn(innerNode);
        Mockito.when(connection.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(connection);
        Mockito.when(project.getDataSources()).thenReturn(new DBNDataSource[]{connection});

        DBNDatabaseFolder root = Mockito.mock(DBNDatabaseFolder.class);
        Mockito.when(root.getParentNode()).thenReturn(connection);
        Mockito.when(connection.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{root});

        CompareObjectsSettings settings = new CompareObjectsSettings();
        settings.setRefreshMetadata(true);
        settings.setNodes(List.of(root));
        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            Assertions.assertNotNull(executor.compareObjects(new VoidProgressMonitor(), List.of(root)));
        } finally {
            executor.dispose();
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataStaleDetachedNodeThrowsException() throws Exception {
        CompareObjectsSettings settings = new CompareObjectsSettings();
        settings.setRefreshMetadata(true);

        DBNDatabaseNode parentNode = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        DBSObject object = Mockito.mock(DBSObject.class);
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(node.getParentNode()).thenReturn(parentNode);
        // Simulate that parent's children no longer contain node (detached node remaining undisposed)
        Mockito.when(parentNode.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[0]);
        Mockito.when(node.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(parentNode);
        Mockito.when(node.isDisposed()).thenReturn(false);
        Mockito.when(node.getNodeFullName()).thenReturn("TestTable");

        settings.setNodes(List.of(node));

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        Assertions.assertThrows(DBException.class, () -> {
            executor.compareObjects(new VoidProgressMonitor(), List.of(node));
        });
    }

    @Test
    public void testCompareObjectsRefreshMetadataDroppedRootThrowsException() throws Exception {
        CompareObjectsSettings settings = new CompareObjectsSettings();
        settings.setRefreshMetadata(true);

        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        DBSObject object = Mockito.mock(DBSObject.class);
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(node.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(node);
        Mockito.when(node.isDisposed()).thenReturn(false);
        Mockito.when(node.getNodeFullName()).thenReturn("TestTable");

        settings.setNodes(List.of(node));

        try (MockedStatic<DBNUtils> dbnUtils = Mockito.mockStatic(DBNUtils.class)) {
            // Simulate that the object/node is no longer attached (dropped during refresh)
            dbnUtils.when(() -> DBNUtils.getNodeByObject(Mockito.any(), Mockito.eq(object), Mockito.eq(false)))
                .thenReturn(null);

            CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
            Assertions.assertThrows(DBException.class, () -> {
                executor.compareObjects(new VoidProgressMonitor(), List.of(node));
            });
        }
    }
}
