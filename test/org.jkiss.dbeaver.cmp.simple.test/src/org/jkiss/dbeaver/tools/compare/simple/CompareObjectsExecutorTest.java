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
import org.jkiss.dbeaver.model.DBPRefreshableObject;
import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseFolder;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNEvent;
import org.jkiss.dbeaver.model.navigator.DBNLocalFolder;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNProjectDatabases;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

public class CompareObjectsExecutorTest extends DBeaverUnitTest {

    @Test
    public void testCompareObjectsRefreshPreservesSelectedOccurrence() throws Exception {
        DBNDatabaseNode parentNode = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode canonicalNode = Mockito.mock(DBNDatabaseNode.class);
        DBPDataSourceContainer object = Mockito.mock(
            DBPDataSourceContainer.class,
            Mockito.withSettings().extraInterfaces(DBPRefreshableObject.class).defaultAnswer(Mockito.RETURNS_DEEP_STUBS)
        );
        DBNModel navigator = object.getRegistry().getProject().getNavigatorModel();
        Mockito.when(navigator.getNodeByObject(Mockito.any(), Mockito.eq(object), Mockito.eq(false))).thenReturn(canonicalNode);
        Mockito.when(canonicalNode.getObject()).thenReturn(object);
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(node.getParentNode()).thenReturn(parentNode);
        Mockito.when(parentNode.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{node});
        Mockito.when(node.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(node);

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(node));
        settings.setRefreshMetadata(true);

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            CompareReport report = executor.compareObjects(new VoidProgressMonitor(), List.of(node));
            Assertions.assertSame(node, report.getReportLines().getFirst().nodes[0]);
        } finally {
            executor.dispose();
        }
    }

    @Test
    public void testCompareObjectsRefreshUsesNearestRefreshableAncestorWhenFoldersAreHidden() throws Exception {
        DBNDataSource connection = Mockito.mock(DBNDataSource.class);
        DBNDatabaseNode ancestorNode = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode childNode = Mockito.mock(DBNDatabaseNode.class);
        Mockito.when(ancestorNode.getObject()).thenReturn(Mockito.mock(DBPRefreshableObject.class));
        Mockito.when(ancestorNode.getParentNode()).thenReturn(connection);
        Mockito.when(connection.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{ancestorNode});
        Mockito.when(childNode.getParentNode()).thenReturn(ancestorNode);
        Mockito.when(ancestorNode.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{childNode});
        Mockito.when(ancestorNode.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(ancestorNode);

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(childNode));
        settings.setRefreshMetadata(true);

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            VoidProgressMonitor monitor = new VoidProgressMonitor();
            Assertions.assertNotNull(executor.compareObjects(monitor, List.of(childNode)));
            Mockito.verify(ancestorNode).refreshNode(monitor, DBNEvent.FORCE_REFRESH);
            Mockito.verify(connection, Mockito.never()).refreshNode(Mockito.any(), Mockito.any());
        } finally {
            executor.dispose();
        }
    }

    @Test
    public void testCompareObjectsRefreshDoesNotFallBackToConnection() throws Exception {
        DBNDataSource connection = Mockito.mock(DBNDataSource.class);
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        Mockito.when(node.getParentNode()).thenReturn(connection);

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(node));
        settings.setRefreshMetadata(true);

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            Assertions.assertThrows(DBException.class, () -> executor.compareObjects(new VoidProgressMonitor(), List.of(node)));
            Mockito.verify(connection, Mockito.never()).refreshNode(Mockito.any(), Mockito.any());
        } finally {
            executor.dispose();
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataFolderRootSuccess() throws Exception {
        DBNDatabaseNode parent = Mockito.mock(DBNDatabaseNode.class);
        Mockito.when(parent.getObject()).thenReturn(Mockito.mock(DBPRefreshableObject.class));
        Mockito.when(parent.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(parent);
        DBNDatabaseFolder folderNode = Mockito.mock(DBNDatabaseFolder.class);
        DBSObjectContainer object = Mockito.mock(DBSObjectContainer.class);
        Mockito.when(folderNode.getObject()).thenReturn(object);
        Mockito.when(folderNode.getParentNode()).thenReturn(parent);
        Mockito.when(parent.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{folderNode});

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(folderNode));
        settings.setRefreshMetadata(true);

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            VoidProgressMonitor monitor = new VoidProgressMonitor();
            Assertions.assertNotNull(executor.compareObjects(monitor, List.of(folderNode)));
            Mockito.verify(object).cacheStructure(monitor, DBSObjectContainer.STRUCT_ALL);
        } finally {
            executor.dispose();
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
        Mockito.when(project.getDataSources()).thenReturn(new DBNDataSource[]{connection});

        DBNDatabaseNode root = Mockito.mock(DBNDatabaseNode.class);
        Mockito.when(root.getObject()).thenReturn(Mockito.mock(DBPRefreshableObject.class));
        Mockito.when(root.getParentNode()).thenReturn(connection);
        Mockito.when(root.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(root);
        Mockito.when(connection.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{root});

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(root));
        settings.setRefreshMetadata(true);
        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            Assertions.assertNotNull(executor.compareObjects(new VoidProgressMonitor(), List.of(root)));
        } finally {
            executor.dispose();
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataStaleDetachedNodeThrowsException() throws Exception {
        DBNDatabaseNode parentNode = Mockito.mock(DBNDatabaseNode.class);
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        DBPRefreshableObject object = Mockito.mock(DBPRefreshableObject.class);
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(node.getParentNode()).thenReturn(parentNode);
        DBNDatabaseNode otherOccurrence = Mockito.mock(DBNDatabaseNode.class);
        Mockito.when(otherOccurrence.getObject()).thenReturn(object);
        Mockito.when(parentNode.getChildren(Mockito.any())).thenReturn(new DBNDatabaseNode[]{otherOccurrence});
        Mockito.when(node.refreshNode(Mockito.any(), Mockito.eq(DBNEvent.FORCE_REFRESH))).thenReturn(node);
        Mockito.when(node.isDisposed()).thenReturn(false);
        Mockito.when(node.getNodeFullName()).thenReturn("TestTable");

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(node));
        settings.setRefreshMetadata(true);

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            Assertions.assertThrows(DBException.class, () -> executor.compareObjects(new VoidProgressMonitor(), List.of(node)));
        } finally {
            executor.dispose();
        }
    }

    @Test
    public void testCompareObjectsRefreshMetadataDroppedRootThrowsException() throws Exception {
        DBNDatabaseNode node = Mockito.mock(DBNDatabaseNode.class);
        DBPRefreshableObject object = Mockito.mock(DBPRefreshableObject.class);
        Mockito.when(node.getObject()).thenReturn(object);
        Mockito.when(node.getNodeFullName()).thenReturn("TestTable");

        CompareObjectsSettings settings = new CompareObjectsSettings(List.of(node));
        settings.setRefreshMetadata(true);

        CompareObjectsExecutor executor = new CompareObjectsExecutor(settings);
        try {
            Assertions.assertThrows(DBException.class, () -> executor.compareObjects(new VoidProgressMonitor(), List.of(node)));
        } finally {
            executor.dispose();
        }
    }
}
