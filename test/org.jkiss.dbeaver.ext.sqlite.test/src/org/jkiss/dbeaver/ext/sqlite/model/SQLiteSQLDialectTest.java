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
import org.jkiss.dbeaver.model.exec.DBCEntityMetaData;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.util.List;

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
    public void normalizesGlobOperatorForParser() {
        final SQLiteSQLDialect dialect = new SQLiteSQLDialect();
        Assertions.assertEquals(
            "select * from results where positionText LIKE '*W*' order by resultId",
            dialect.normalizeQueryForParser("select * from results where positionText glob '*W*' order by resultId"));
        Assertions.assertEquals(
            "SELECT * FROM t WHERE a LIKE 'x' AND b NOT LIKE 'y*'",
            dialect.normalizeQueryForParser("SELECT * FROM t WHERE a GLOB 'x' AND b NOT GLOB 'y*'"));
        Assertions.assertEquals(
            "SELECT * FROM t WHERE a /* comment */ LIKE 'x' -- trailing GLOB",
            dialect.normalizeQueryForParser("SELECT * FROM t WHERE a /* comment */ GLOB 'x' -- trailing GLOB"));
        Assertions.assertEquals(
            "SELECT \"glob\" FROM t WHERE x LIKE 'a*'",
            dialect.normalizeQueryForParser("SELECT \"glob\" FROM t WHERE x GLOB 'a*'"));
    }

    @Test
    public void doesNotNormalizeGlobInLiteralsIdentifiersOrComments() {
        final SQLiteSQLDialect dialect = new SQLiteSQLDialect();
        for (String sql : List.of(
            "SELECT 'GLOB' FROM t",
            "SELECT \"GLOB\" FROM t",
            "SELECT [glob] FROM t",
            "SELECT glob FROM t",
            "SELECT t.glob FROM t",
            "SELECT 1 -- x GLOB 'y'",
            "SELECT 1 /* x GLOB 'y' */")) {
            Assertions.assertEquals(sql, dialect.normalizeQueryForParser(sql), sql);
        }
    }

    @Test
    public void globQueryResolvesEntityMetadata() {
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new SQLiteSQLDialect());
        SQLQuery query = new SQLQuery(dataSource, "SELECT * FROM results WHERE positionText glob '*W*' ORDER BY resultId");
        Assertions.assertNull(query.getParseError());
        DBCEntityMetaData metaData = query.getEntityMetadata(false);
        Assertions.assertNotNull(metaData);
        Assertions.assertEquals("results", metaData.getEntityName());
        Assertions.assertEquals("SELECT * FROM results WHERE positionText glob '*W*' ORDER BY resultId", query.getText());
    }
}
