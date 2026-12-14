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
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DBVUtilsTest extends DBeaverUnitTest {
    @Test
    void evaluatesTableProperties() {
        var table = mock(DBSObject.class);
        var schema = mock(DBSObject.class);
        when(table.getName()).thenReturn("orders");
        when(table.getParentObject()).thenReturn(schema);
        var context = new DBVDataContext(table, new DBDAttributeBinding[0], new Object[0], null);

        Assertions.assertAll(
            () -> Assertions.assertEquals("orders", DBVUtils.parseExpression("table.name").evaluate(context)),
            () -> Assertions.assertSame(schema, DBVUtils.parseExpression("table.schema").evaluate(context)),
            () -> Assertions.assertSame(schema, DBVUtils.parseExpression("table.container").evaluate(context))
        );
    }

    @Test
    void evaluatesRowColumnByLabel() {
        var column = mock(DBDAttributeBinding.class);
        when(column.getLabel()).thenReturn("quantity");
        when(column.getTopParent()).thenReturn(column);
        var context = new DBVDataContext(mock(DBSObject.class), new DBDAttributeBinding[] { column }, new Object[] { 3 }, null);

        Assertions.assertEquals(3, DBVUtils.parseExpression("row.quantity").evaluate(context));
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
