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

import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SQLUtils#wrapWithDelimiterRedefinition}, used for Generate SQL - DDL of stored routines.
 */
public class MySQLRoutineDDLDelimiterTest extends DBeaverUnitTest {

    private static final String PROCEDURE = """
        CREATE DEFINER=`root`@`%` PROCEDURE `sp_test`()
        BEGIN
          SELECT 'test';
        END""";

    @Test
    public void routineIsWrappedInDelimiter() {
        Assertions.assertEquals(
            "DELIMITER $$\n" + PROCEDURE + "\n$$\nDELIMITER ;",
            SQLUtils.wrapWithDelimiterRedefinition(new MySQLDialect(), PROCEDURE, "\n"));
    }

    @Test
    public void delimiterDoesNotSplitUserVariable() {
        String function = "CREATE FUNCTION f() RETURNS INT RETURN @value$$";
        Assertions.assertEquals(
            "DELIMITER $$1$$\n" + function + "\n$$1$$\nDELIMITER ;",
            SQLUtils.wrapWithDelimiterRedefinition(new MySQLDialect(), function, "\n"));
    }

    @Test
    public void delimiterSkipsConflictingAlternatives() {
        String function = "CREATE FUNCTION f() RETURNS INT RETURN @value$$1$$ + @value$$2$$";
        Assertions.assertEquals(
            "DELIMITER $$3$$\n" + function + "\n$$3$$\nDELIMITER ;",
            SQLUtils.wrapWithDelimiterRedefinition(new MySQLDialect(), function + ";", "\n"));
    }

    @Test
    public void trailingDelimiterIsRemoved() {
        Assertions.assertEquals(
            "DELIMITER $$\n" + PROCEDURE + "\n$$\nDELIMITER ;",
            SQLUtils.wrapWithDelimiterRedefinition(new MySQLDialect(), "\n" + PROCEDURE + ";\n", "\n"));
    }

    @Test
    public void dialectWithoutRedefinerIsNotWrapped() {
        Assertions.assertNull(SQLUtils.wrapWithDelimiterRedefinition(BasicSQLDialect.INSTANCE, PROCEDURE, "\n"));
    }
}
