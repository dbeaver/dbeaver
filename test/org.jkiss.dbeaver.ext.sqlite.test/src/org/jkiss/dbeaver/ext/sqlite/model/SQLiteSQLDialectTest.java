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
package org.jkiss.dbeaver.ext.sqlite.model;

import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBValueFormatting;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

public class SQLiteSQLDialectTest extends DBeaverUnitTest {

    @Mock
    DBSTypedObject mockAttribute;

    @Test
    public void quoteInfinities() {
        final SQLiteSQLDialect dialect = new SQLiteSQLDialect();
        Assertions.assertEquals("'Infinity'", dialect.escapeScriptValue(mockAttribute, Float.POSITIVE_INFINITY, ""));
        Assertions.assertEquals("'-Infinity'", dialect.escapeScriptValue(mockAttribute, Float.NEGATIVE_INFINITY, ""));
        Assertions.assertEquals("'Infinity'", dialect.escapeScriptValue(mockAttribute, Double.POSITIVE_INFINITY, ""));
        Assertions.assertEquals("'-Infinity'", dialect.escapeScriptValue(mockAttribute, Double.NEGATIVE_INFINITY, ""));
    }

    @Test
    public void quoteNaNs() {
        final SQLiteSQLDialect dialect = new SQLiteSQLDialect();
        Assertions.assertEquals("'NaN'", dialect.escapeScriptValue(mockAttribute, Float.NaN, ""));
        Assertions.assertEquals("'NaN'", dialect.escapeScriptValue(mockAttribute, Float.POSITIVE_INFINITY - Float.POSITIVE_INFINITY, ""));
        Assertions.assertEquals("'NaN'", dialect.escapeScriptValue(mockAttribute, Double.NaN, ""));
        Assertions.assertEquals("'NaN'", dialect.escapeScriptValue(mockAttribute, Double.NEGATIVE_INFINITY * 0, ""));
    }

    @Test
    public void formatBinaryValueAsBlobLiteral() {
        final SQLiteSQLDialect dialect = new SQLiteSQLDialect();
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        byte[] value = {0x00, 0x7F, 0x13, (byte) 0x8C};
        Assertions.assertEquals("x'007F138C'", DBValueFormatting.formatBinaryString(dataSource, value, DBDDisplayFormat.NATIVE));
    }
}
