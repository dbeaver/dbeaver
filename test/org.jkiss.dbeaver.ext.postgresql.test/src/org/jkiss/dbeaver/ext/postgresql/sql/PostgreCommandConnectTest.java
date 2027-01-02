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
package org.jkiss.dbeaver.ext.postgresql.sql;

import org.jkiss.dbeaver.DBException;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

public class PostgreCommandConnectTest extends DBeaverUnitTest {

    @Test
    public void parsesPlainAndQuotedArguments() {
        Assertions.assertEquals(List.of("mydb", "-"), PostgreCommandConnect.parseArguments("  mydb   - "));
        Assertions.assertEquals(List.of("My DB"), PostgreCommandConnect.parseArguments("\"My DB\""));
        Assertions.assertEquals(List.of("it's"), PostgreCommandConnect.parseArguments("'it''s'"));
        Assertions.assertEquals(List.of("a\"b"), PostgreCommandConnect.parseArguments("\"a\"\"b\""));
        Assertions.assertEquals(List.of(), PostgreCommandConnect.parseArguments("   "));
    }

    @Test
    public void returnsDatabaseName() throws DBException {
        Assertions.assertEquals("mydb", PostgreCommandConnect.getDatabaseName("mydb"));
        Assertions.assertEquals("My DB", PostgreCommandConnect.getDatabaseName("\"My DB\""));
        Assertions.assertEquals("mydb", PostgreCommandConnect.getDatabaseName("mydb;"));
        Assertions.assertEquals("mydb", PostgreCommandConnect.getDatabaseName("-reuse-previous=on mydb - - -"));
    }

    @Test
    public void keepsDatabaseWithoutName() throws DBException {
        Assertions.assertNull(PostgreCommandConnect.getDatabaseName(""));
        Assertions.assertNull(PostgreCommandConnect.getDatabaseName("-"));
        Assertions.assertNull(PostgreCommandConnect.getDatabaseName("-reuse-previous=off"));
    }

    @Test
    public void rejectsOtherConnectionSettings() {
        Assertions.assertThrows(DBException.class, () -> PostgreCommandConnect.getDatabaseName("mydb otheruser"));
        Assertions.assertThrows(DBException.class, () -> PostgreCommandConnect.getDatabaseName("mydb - otherhost"));
        Assertions.assertThrows(DBException.class, () -> PostgreCommandConnect.getDatabaseName("dbname=mydb host=h"));
        Assertions.assertThrows(DBException.class, () -> PostgreCommandConnect.getDatabaseName("postgresql://h/mydb"));
    }
}
