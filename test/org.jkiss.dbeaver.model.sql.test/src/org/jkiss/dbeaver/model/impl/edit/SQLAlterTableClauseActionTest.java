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
package org.jkiss.dbeaver.model.impl.edit;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

public class SQLAlterTableClauseActionTest extends DBeaverUnitTest {

    private static final String ALTER_T = "ALTER TABLE db.t";
    private static final String ALTER_U = "ALTER TABLE db.u";

    private final Object columnA = new Object();
    private final Object columnB = new Object();
    private final Object columnC = new Object();

    @Test
    public void adjacentClausesOfOneTableAreMerged() {
        DBEPersistAction[] result = SQLAlterTableClauseAction.mergeAdjacent(List.of(
            clause(ALTER_T, "ADD a int NULL", columnA),
            clause(ALTER_T, "ADD b varchar(100) NOT NULL DEFAULT 'N/A'", columnB),
            clause(ALTER_T, "MODIFY COLUMN c varchar(200) NOT NULL", columnC)
        ));

        Assertions.assertEquals(3, result.length);
        Assertions.assertEquals(
            "ALTER TABLE db.t\n\tADD a int NULL,\n\tADD b varchar(100) NOT NULL DEFAULT 'N/A',\n\tMODIFY COLUMN c varchar(200) NOT NULL",
            result[0].getScript());
        Assertions.assertNull(result[1]);
        Assertions.assertNull(result[2]);
    }

    @Test
    public void singleClauseIsKeptAsIs() {
        SQLAlterTableClauseAction action = clause(ALTER_T, "DROP COLUMN a", columnA);

        DBEPersistAction[] result = SQLAlterTableClauseAction.mergeAdjacent(List.of(action));

        Assertions.assertSame(action, result[0]);
        Assertions.assertEquals("ALTER TABLE db.t DROP COLUMN a", result[0].getScript());
    }

    @Test
    public void clausesOfDifferentTablesAreNotMerged() {
        SQLAlterTableClauseAction first = clause(ALTER_T, "DROP COLUMN a", columnA);
        SQLAlterTableClauseAction second = clause(ALTER_U, "DROP COLUMN b", columnB);

        DBEPersistAction[] result = SQLAlterTableClauseAction.mergeAdjacent(List.of(first, second));

        Assertions.assertSame(first, result[0]);
        Assertions.assertSame(second, result[1]);
    }

    @Test
    public void otherActionBetweenClausesKeepsTheOrder() {
        SQLDatabasePersistAction other = new SQLDatabasePersistAction("Create index", "CREATE INDEX i ON db.t(a)");

        DBEPersistAction[] result = SQLAlterTableClauseAction.mergeAdjacent(List.of(
            clause(ALTER_T, "ADD a int", columnA),
            clause(ALTER_T, "ADD b int", columnB),
            other,
            clause(ALTER_T, "ADD c int", columnC)
        ));

        Assertions.assertEquals("ALTER TABLE db.t\n\tADD a int,\n\tADD b int", result[0].getScript());
        Assertions.assertNull(result[1]);
        Assertions.assertSame(other, result[2]);
        Assertions.assertEquals("ALTER TABLE db.t ADD c int", result[3].getScript());
    }

    @Test
    public void secondChangeOfOneColumnStartsANewStatement() {
        // The server resolves all clauses of a statement against the table before it: a renamed column
        // can't be modified by its new name in the same statement
        DBEPersistAction[] result = SQLAlterTableClauseAction.mergeAdjacent(List.of(
            clause(ALTER_T, "CHANGE x y bigint", columnA),
            clause(ALTER_T, "ADD b int", columnB),
            clause(ALTER_T, "MODIFY COLUMN y varchar(10)", columnA),
            clause(ALTER_T, "ADD c int", columnC)
        ));

        Assertions.assertEquals("ALTER TABLE db.t\n\tCHANGE x y bigint,\n\tADD b int", result[0].getScript());
        Assertions.assertNull(result[1]);
        Assertions.assertEquals("ALTER TABLE db.t\n\tMODIFY COLUMN y varchar(10),\n\tADD c int", result[2].getScript());
        Assertions.assertNull(result[3]);
    }

    @NotNull
    private static SQLAlterTableClauseAction clause(@NotNull String prefix, @NotNull String clause, @NotNull Object subject) {
        return new SQLAlterTableClauseAction("Alter column", prefix, clause, subject);
    }
}
