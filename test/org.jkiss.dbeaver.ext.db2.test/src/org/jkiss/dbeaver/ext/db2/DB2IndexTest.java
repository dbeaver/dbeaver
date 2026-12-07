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
package org.jkiss.dbeaver.ext.db2;

import org.jkiss.dbeaver.ext.db2.model.DB2Index;
import org.jkiss.dbeaver.ext.db2.model.DB2IndexColumn;
import org.jkiss.dbeaver.ext.db2.model.dict.DB2IndexColOrder;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DB2IndexTest {
    @Test
    void includedColumnsDoNotParticipateInUniqueKey() {
        var monitor = mock(DBRProgressMonitor.class);
        var index = mock(DB2Index.class);
        var key = mock(DB2IndexColumn.class);
        var payload = mock(DB2IndexColumn.class);
        when(key.getColOrder()).thenReturn(DB2IndexColOrder.D);
        when(payload.getColOrder()).thenReturn(DB2IndexColOrder.I);
        when(index.getAttributeReferences(monitor)).thenReturn(List.of(key, payload));
        when(index.getKeyAttributeReferences(monitor)).thenCallRealMethod();

        assertEquals(List.of(key), index.getKeyAttributeReferences(monitor));
    }
}
