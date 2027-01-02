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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class MySQLDialectTest extends DBeaverUnitTest {

    private final MySQLDialect dialect = new MySQLDialect();

    @Test
    public void builtInFunctionsIncludeConditionalAndComparisonFunctions() {
        dialect.initDriverSettings(null, null, Mockito.mock(JDBCDatabaseMetaData.class));

        Assertions.assertTrue(dialect.getFunctions().contains("IF"));
        Assertions.assertTrue(dialect.getFunctions().contains("GREATEST"));
    }

    @Test
    public void automaticTimestampNamesAreRegisteredAsDatetimeGlobals() {
        var datetimeGlobals = Arrays.stream(dialect.getDialectFeatures().getGlobalVariables())
            .filter(variable -> variable.type() == DBPDataKind.DATETIME)
            .map(SQLDialectFeatures.GlobalVariableInfo::name)
            .collect(Collectors.toSet());
        Assertions.assertTrue(datetimeGlobals.containsAll(Set.of("CURRENT_TIMESTAMP", "LOCALTIME", "LOCALTIMESTAMP")));
    }

    @Test
    public void quoteStringTest() {
        Assertions.assertEquals("`a ' b`", dialect.getQuotedIdentifier("a ' b", false, true));
        Assertions.assertEquals("`a `` b`", dialect.getQuotedIdentifier("a ` b", false, true));
        Assertions.assertEquals("`a b`", dialect.getQuotedIdentifier("a b", false, true));
    }

    @Test
    public void offsetColumnNameIsQuoted() {
        dialect.initDriverSettings(null, null, Mockito.mock(JDBCDatabaseMetaData.class));

        Assertions.assertEquals("`Offset`", dialect.getQuotedIdentifier("Offset", false, false));
        Assertions.assertEquals("`offset`", dialect.getQuotedIdentifier("offset", false, false));
        Assertions.assertEquals("`OFFSET`", dialect.getQuotedIdentifier("OFFSET", false, false));
    }

    @Test
    public void escapeString_whenSimpleStringPasses_thenSameStringReturn(){
        // GIVEN
        String expected = "There is simple string without any quotes and slashes";
        // WHEN
        String actual = dialect.escapeString(expected);
        // THEN
        Assertions.assertEquals(expected, actual);
    }

    @Test
    public void escapeString_whenStringWithQuotes_thenSameStringReturn() {
        // GIVEN
        String given = "[\"{\"subjectId\":3,\"levelId\":2,\"isOur\":true}\"]";
        // WHEN
        String actual = dialect.escapeString(given);
        // THEN
        Assertions.assertEquals("[\"{\"subjectId\":3,\"levelId\":2,\"isOur\":true}\"]", actual);
    }

    @Test
    public void escapeString_whenStringWithinSlash_thenStringEscapedSlashReturn() {
        // GIVEN
        String given = "[\"{\\\"subjectId\\\":3,\\\"levelId\\\":2,\\\"isOur\\\":true}\"]";
        // WHEN
        String actual = dialect.escapeString(given);
        // THEN
        Assertions.assertEquals("[\"{\\\\\"subjectId\\\\\":3,\\\\\"levelId\\\\\":2,\\\\\"isOur\\\\\":true}\"]", actual);
    }

    @Test
    public void getExecutableCommentPrefixes_whenMySqlDialect_thenMySqlAndMariaDbPrefixesReturn() {
        Assertions.assertEquals(List.of("/*!", "/*M!", "/*m!"), dialect.getExecutableCommentPrefixes());
    }
}
