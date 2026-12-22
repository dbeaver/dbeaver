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
package org.jkiss.dbeaver.ext.mysql.ui.editors;

import org.eclipse.jface.layout.PixelConverter;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Table;
import org.jkiss.dbeaver.ext.mysql.ui.controls.PrivilegeTableControl;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;

public class MySQLPrivilegeLayoutTest extends DBeaverUnitTest {
    @Test
    public void shortSchemaPageUsesTheFullHeightOfBothPanes() {
        PixelConverter pixels = Mockito.mock(PixelConverter.class);
        Mockito.when(pixels.convertWidthInCharsToPixels(Mockito.anyInt())).thenAnswer(call -> 7 * (int) call.getArgument(0));
        Mockito.when(pixels.convertHeightInCharsToPixels(Mockito.anyInt())).thenAnswer(call -> 16 * (int) call.getArgument(0));
        var shortPage = new Rectangle(0, 0, 800, 430);
        var tallPage = new Rectangle(0, 0, 800, 740);
        var narrowPage = new Rectangle(0, 0, 480, 430);
        for (boolean columns : new boolean[] {false, true}) {
            var shortLayout = MySQLObjectPrivilegesEditor.chooseLayout(shortPage, pixels, true, columns);
            Assertions.assertEquals(SWT.HORIZONTAL, shortLayout.orientation());
            Assertions.assertEquals(1, shortLayout.columns());
            var tallLayout = MySQLObjectPrivilegesEditor.chooseLayout(tallPage, pixels, true, columns);
            Assertions.assertEquals(SWT.VERTICAL, tallLayout.orientation());
            Assertions.assertEquals(columns ? 3 : 2, tallLayout.columns());
            var narrowLayout = MySQLObjectPrivilegesEditor.chooseLayout(narrowPage, pixels, true, columns);
            Assertions.assertEquals(SWT.VERTICAL, narrowLayout.orientation());
        }
    }

    @Test
    public void listHeightIncludesThreeRowsAndTheOptionalHeader() {
        Table table = Mockito.mock(Table.class);
        Mockito.when(table.getItemHeight()).thenReturn(18);
        Mockito.when(table.getHeaderHeight()).thenReturn(0, 24);
        Assertions.assertEquals(54, PrivilegeTableControl.listLayoutData(table).heightHint);
        Assertions.assertEquals(78, PrivilegeTableControl.listLayoutData(table).heightHint);
    }

    @Test
    public void switchingUsersRecalculatesTheScrollableHeightOfVisibleSections() {
        Composite content = Mockito.mock(Composite.class);
        ScrolledComposite scroll = Mockito.mock(ScrolledComposite.class);
        Mockito.when(content.getParent()).thenReturn(scroll);
        Mockito.when(content.computeSize(SWT.DEFAULT, SWT.DEFAULT, true))
            .thenReturn(new Point(300, 540), new Point(300, 270));
        MySQLObjectPrivilegesEditor.updateScrollHeight(content);
        MySQLObjectPrivilegesEditor.updateScrollHeight(content);
        ArgumentCaptor<Integer> heights = ArgumentCaptor.forClass(Integer.class);
        Mockito.verify(scroll, Mockito.times(2)).setMinHeight(heights.capture());
        Assertions.assertEquals(List.of(540, 270), heights.getAllValues());
    }
}
