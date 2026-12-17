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
package org.jkiss.dbeaver.tools.sql;

import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNLocalFolder;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

class SQLScriptDataSourceSelectionTest extends DBeaverUnitTest {
    private final SQLScriptDataSourceSelection selection = new SQLScriptDataSourceSelection();
    private final DBNLocalFolder root = Mockito.mock(DBNLocalFolder.class);
    private final DBNLocalFolder nested = Mockito.mock(DBNLocalFolder.class);
    private final DBNDataSource dev = Mockito.mock(DBNDataSource.class);
    private final DBNDataSource prod = Mockito.mock(DBNDataSource.class);
    private final DBNDataSource other = Mockito.mock(DBNDataSource.class);
    private final DBNDataSource[] sources = {dev, prod, other};

    @BeforeEach
    void setUp() {
        Mockito.when(nested.getLogicalParent()).thenReturn(root);
        Mockito.when(dev.getParentNode()).thenReturn(nested);
        Mockito.when(prod.getParentNode()).thenReturn(nested);
    }

    @Test
    void folderOnlyChecksMatchingConnections() {
        selection.update(sources, root, true, source -> source == dev);
        Assertions.assertEquals(List.of(dev), selection.getSelectedDataSources());
        Assertions.assertTrue(selection.isChecked(dev));
        Assertions.assertFalse(selection.isChecked(prod));
        Assertions.assertTrue(selection.isChecked(root));
        Assertions.assertFalse(selection.isGrayed(root));

        selection.update(sources, null, false, source -> true);
        Assertions.assertTrue(selection.isGrayed(root));
        Assertions.assertTrue(selection.isGrayed(nested));
        Assertions.assertFalse(selection.isChecked(prod));

        selection.update(sources, null, false, source -> source != dev);
        Assertions.assertTrue(selection.isEmpty());
        Assertions.assertFalse(selection.isChecked(root));
    }

    @Test
    void uncheckingOneConnectionUpdatesAllAncestors() {
        selection.update(sources, root, true, source -> true);
        Assertions.assertEquals(List.of(dev, prod), selection.getSelectedDataSources());
        Assertions.assertTrue(selection.isChecked(nested));
        Assertions.assertTrue(selection.isChecked(prod));

        selection.update(sources, prod, false, source -> true);
        Assertions.assertEquals(List.of(dev), selection.getSelectedDataSources());
        Assertions.assertFalse(selection.isChecked(prod));
        Assertions.assertTrue(selection.isGrayed(nested));
        Assertions.assertTrue(selection.isGrayed(root));

        selection.update(sources, nested, true, source -> true);
        Assertions.assertEquals(List.of(dev, prod), selection.getSelectedDataSources());
        Assertions.assertFalse(selection.isGrayed(root));

        selection.update(sources, other, true, source -> true);
        selection.update(sources, root, false, source -> true);
        Assertions.assertEquals(List.of(other), selection.getSelectedDataSources());
        Assertions.assertFalse(selection.isChecked(nested));
        Assertions.assertFalse(selection.isChecked(root));
    }
}
