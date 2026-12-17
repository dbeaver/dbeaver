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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SQLScriptDataSourceSelectionTest {
    private final SQLScriptDataSourceSelection selection = new SQLScriptDataSourceSelection();
    private final DBNLocalFolder root = mock(DBNLocalFolder.class);
    private final DBNLocalFolder nested = mock(DBNLocalFolder.class);
    private final DBNDataSource dev = mock(DBNDataSource.class);
    private final DBNDataSource prod = mock(DBNDataSource.class);
    private final DBNDataSource other = mock(DBNDataSource.class);
    private final DBNDataSource[] sources = {dev, prod, other};

    @BeforeEach
    void setUp() {
        when(nested.getLogicalParent()).thenReturn(root);
        when(dev.getParentNode()).thenReturn(nested);
        when(prod.getParentNode()).thenReturn(nested);
    }

    @Test
    void folderOnlyChecksMatchingConnections() {
        selection.update(sources, root, true, source -> source == dev);
        assertEquals(List.of(dev), selection.getSelectedDataSources());
        assertTrue(selection.isChecked(dev));
        assertFalse(selection.isChecked(prod));
        assertTrue(selection.isChecked(root));
        assertFalse(selection.isGrayed(root));

        selection.update(sources, null, false, source -> true);
        assertTrue(selection.isGrayed(root));
        assertTrue(selection.isGrayed(nested));
        assertFalse(selection.isChecked(prod));

        selection.update(sources, null, false, source -> source != dev);
        assertTrue(selection.isEmpty());
        assertFalse(selection.isChecked(root));
    }

    @Test
    void uncheckingOneConnectionUpdatesAllAncestors() {
        selection.update(sources, root, true, source -> true);
        assertEquals(List.of(dev, prod), selection.getSelectedDataSources());
        assertTrue(selection.isChecked(nested));
        assertTrue(selection.isChecked(prod));

        selection.update(sources, prod, false, source -> true);
        assertEquals(List.of(dev), selection.getSelectedDataSources());
        assertFalse(selection.isChecked(prod));
        assertTrue(selection.isGrayed(nested));
        assertTrue(selection.isGrayed(root));

        selection.update(sources, nested, true, source -> true);
        assertEquals(List.of(dev, prod), selection.getSelectedDataSources());
        assertFalse(selection.isGrayed(root));

        selection.update(sources, other, true, source -> true);
        selection.update(sources, root, false, source -> true);
        assertEquals(List.of(other), selection.getSelectedDataSources());
        assertFalse(selection.isChecked(nested));
        assertFalse(selection.isChecked(root));
    }
}
