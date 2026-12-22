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
package org.jkiss.dbeaver.ext.mysql.edit;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLCatalog;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDialect;
import org.jkiss.dbeaver.ext.mysql.model.MySQLProcedure;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

public class MySQLProcedureManagerTest extends DBeaverUnitTest {
    private static final String PROCEDURE = "CREATE DEFINER=`owner`@`localhost` PROCEDURE `testdb`.`testproc`() SELECT 1";

    private final TestProcedureManager manager = new TestProcedureManager();
    private final DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);

    @Test
    public void mariaDBSendsEvenInvalidBodyAsOneReplacement() throws DBException {
        String header = "/* original body below */\ncreate /* owner */ DEFINER=`owner`@`localhost` PROCEDURE `testdb`.`testproc`()";
        String brokenBody = "\nBEGIN\nSELECT 1\nEND";
        MySQLProcedure routine = createMariaDBRoutine(header + brokenBody);

        assertSingleAction(
            "/* original body below */\ncreate OR REPLACE /* owner */ DEFINER=`owner`@`localhost` PROCEDURE `testdb`.`testproc`()"
                + brokenBody,
            manager.modify(monitor, context, routine)
        );
    }

    @Test
    public void qualifiesUnqualifiedFunctionWithoutAddingASecondReplaceClause() throws DBException {
        MySQLProcedure routine = createMariaDBRoutine(
            "CREATE OR /* keep */ REPLACE FUNCTION `test``proc`() RETURNS INT RETURN 1"
        );
        routine.setName("test`proc");
        routine.setProcedureType(DBSProcedureType.FUNCTION);

        assertSingleAction(
            "CREATE OR /* keep */ REPLACE FUNCTION `testdb`.`test``proc`() RETURNS INT RETURN 1",
            manager.modify(monitor, context, routine)
        );
    }

    @Test
    public void acceptsAnonymousDefinerFromShowCreate() throws DBException {
        String declaration = "CREATE DEFINER=``@`localhost` PROCEDURE `testdb`.`testproc`() SELECT 1";
        MySQLProcedure routine = createMariaDBRoutine(declaration);

        assertSingleAction(
            "CREATE OR REPLACE DEFINER=``@`localhost` PROCEDURE `testdb`.`testproc`() SELECT 1",
            manager.modify(monitor, context, routine)
        );
        routine.setPersisted(false);
        assertSingleAction(declaration, manager.makeCreateCommand(routine, Map.of()).getPersistActions(monitor, context, Map.of()));
    }

    @Test
    public void acceptsBackslashEscapesInDefinerWithDefaultSqlMode() throws DBException, SQLException {
        stubSessionSqlMode("");
        String header = "DEFINER='o\\'wner'@'localhost' PROCEDURE `testdb`.`testproc`() SELECT 1";
        MySQLProcedure routine = createMariaDBRoutine("CREATE " + header);

        assertSingleAction("CREATE OR REPLACE " + header, manager.modify(monitor, context, routine));
    }

    @Test
    public void treatsBackslashLiterallyWhenNoBackslashEscapesIsSet() throws DBException, SQLException {
        stubSessionSqlMode("STRICT_TRANS_TABLES,NO_BACKSLASH_ESCAPES");
        String header = "DEFINER='owner\\'@'localhost' PROCEDURE `testdb`.`testproc`() SELECT 1";
        MySQLProcedure routine = createMariaDBRoutine("CREATE " + header);

        assertSingleAction("CREATE OR REPLACE " + header, manager.modify(monitor, context, routine));
        routine.setDeclaration("CREATE DEFINER='o\\'wner'@'localhost' PROCEDURE `testdb`.`testproc`() SELECT 1");
        Assertions.assertThrows(DBException.class, () -> manager.modify(monitor, context, routine));
    }

    @Test
    public void treatsDoubleQuotedDefinerAsIdentifierWhenAnsiQuotesIsSet() throws DBException, SQLException {
        stubSessionSqlMode("ANSI_QUOTES");
        String header = "DEFINER=\"owner\\\"@'localhost' PROCEDURE `testdb`.`testproc`() SELECT 1";
        MySQLProcedure routine = createMariaDBRoutine("CREATE " + header);

        assertSingleAction("CREATE OR REPLACE " + header, manager.modify(monitor, context, routine));
    }

    @Test
    public void routineNameIgnoresCaseEvenOnCaseSensitiveCatalogs() throws DBException {
        MySQLProcedure routine = createMariaDBRoutine("CREATE PROCEDURE TESTPROC() SELECT 2");

        assertSingleAction("CREATE OR REPLACE PROCEDURE `testdb`.`testproc`() SELECT 2", manager.modify(monitor, context, routine));
    }

    @Test
    public void preservesLiteralBackslashesWhenRequotingRoutineName() throws DBException {
        MySQLProcedure routine = createMariaDBRoutine("CREATE PROCEDURE `test\\``proc`() SELECT 2");
        routine.setName("Test\\`Proc");

        assertSingleAction(
            "CREATE OR REPLACE PROCEDURE `testdb`.`Test\\``Proc`() SELECT 2",
            manager.modify(monitor, context, routine)
        );
    }

    @Test
    public void preservesSourceOffsetsAfterSupplementaryUnicodeCharacters() throws DBException {
        String prefix = "# 😀\nCREATE";
        MySQLProcedure routine = createMariaDBRoutine(prefix + " PROCEDURE TESTPROC() SELECT 2");

        assertSingleAction(
            prefix + " OR REPLACE PROCEDURE `testdb`.`testproc`() SELECT 2",
            manager.modify(monitor, context, routine)
        );
        Mockito.verifyNoInteractions(context);
    }

    @Test
    public void acceptsDoubleQuotedRoutineNamesInAnsiQuotesMode() throws DBException, SQLException {
        stubSessionSqlMode("ANSI_QUOTES");
        MySQLProcedure routine = createMariaDBRoutine("CREATE PROCEDURE \"testdb\".\"testproc\"() SELECT 2");

        assertSingleAction(
            "CREATE OR REPLACE PROCEDURE \"testdb\".\"testproc\"() SELECT 2",
            manager.modify(monitor, context, routine)
        );
    }

    @Test
    public void rejectsDoubleQuotedRoutineNamesWithoutAnsiQuotes() throws SQLException {
        stubSessionSqlMode("");
        MySQLProcedure routine = createMariaDBRoutine("CREATE PROCEDURE \"testdb\".\"testproc\"() SELECT 2");

        Assertions.assertThrows(DBException.class, () -> manager.modify(monitor, context, routine));
    }

    @Test
    public void doesNotParseOracleStyleRoutineBody() throws DBException {
        String tail = " PROCEDURE `testdb`.`testproc` AS\nBEGIN\n'not a closed quote";
        MySQLProcedure routine = createMariaDBRoutine("CREATE" + tail);

        assertSingleAction("CREATE OR REPLACE" + tail, manager.modify(monitor, context, routine));
    }

    @Test
    public void acceptsCurrentRoleAndStopsAtIsMarker() throws DBException {
        String header = " -- ordinary comment\nDEFINER=CURRENT_ROLE() PROCEDURE `testdb`.`testproc` /* keep */ IS";
        String body = "\n\"not a closed quote";
        MySQLProcedure routine = createMariaDBRoutine("CREATE" + header + body);

        assertSingleAction("CREATE OR REPLACE" + header + body, manager.modify(monitor, context, routine));
        Mockito.verifyNoInteractions(context);
    }

    @Test
    public void catalogCaseFollowsServerSetting() throws DBException {
        MySQLProcedure routine = createMariaDBRoutine("CREATE PROCEDURE `TESTDB`.`TESTPROC`() SELECT 2");

        Assertions.assertThrows(DBException.class, () -> manager.modify(monitor, context, routine));

        MySQLDialect dialect = Mockito.spy(new MySQLDialect());
        Mockito.doReturn(true).when(dialect).useCaseInsensitiveNameLookup();
        Mockito.when(routine.getDataSource().getSQLDialect()).thenReturn(dialect);
        assertSingleAction("CREATE OR REPLACE PROCEDURE `testdb`.`testproc`() SELECT 2", manager.modify(monitor, context, routine));
    }

    @Test
    public void rejectsReplacementOfDifferentRoutineAndIncompatibleClause() {
        MySQLProcedure routine = createMariaDBRoutine(PROCEDURE);
        for (String declaration : List.of(
            "CREATE PROCEDURE `otherdb`.`testproc`() SELECT 1",
            "CREATE OR REPLACE PROCEDURE `testdb`.`otherproc`() SELECT 1",
            "CREATE FUNCTION `testdb`.`testproc`() RETURNS INT RETURN 1",
            "CREATE PROCEDURE IF NOT EXISTS `testdb`.`testproc`() SELECT 1"
        )) {
            routine.setDeclaration(declaration);
            Assertions.assertThrows(DBException.class, () -> manager.modify(monitor, context, routine), declaration);
        }
    }

    @Test
    public void doesNotRecoverFromUnexpectedTokensOrSkipExecutableCommentsInHeader() {
        MySQLProcedure routine = createMariaDBRoutine(PROCEDURE);
        for (String declaration : List.of(
            "CREATE /*m!100300 comment */ PROCEDURE `testdb`.`testproc`() SELECT 1",
            "CREATE /*!50000 comment */ PROCEDURE `testdb`.`testproc`() SELECT 1",
            "CREATE /*+ hint */ PROCEDURE `testdb`.`testproc`() SELECT 1",
            "CREATE --not a comment\nPROCEDURE `testdb`.`testproc`() SELECT 1",
            "CREATE , PROCEDURE `testdb`.`testproc`() SELECT 1"
        )) {
            routine.setDeclaration(declaration);
            Assertions.assertThrows(DBException.class, () -> manager.modify(monitor, context, routine), declaration);
        }
    }

    @Test
    public void creatingRoutineNeverAddsDropOrReplace() throws DBException {
        MySQLProcedure mysql = createMariaDBRoutine(PROCEDURE);
        Mockito.when(mysql.getDataSource().isMariaDB()).thenReturn(false);
        for (MySQLProcedure routine : List.of(createMariaDBRoutine(PROCEDURE), mysql)) {
            routine.setPersisted(false);
            assertSingleAction(PROCEDURE, manager.makeCreateCommand(routine, Map.of()).getPersistActions(monitor, context, Map.of()));
        }
        Mockito.verifyNoInteractions(context);
    }

    @Test
    public void newMariaDBRoutineCannotExplicitlyReplaceExistingRoutine() {
        MySQLProcedure routine = createMariaDBRoutine("CREATE OR REPLACE PROCEDURE testproc() SELECT 1");
        routine.setPersisted(false);
        Assertions.assertThrows(
            DBException.class,
            () -> manager.makeCreateCommand(routine, Map.of()).getPersistActions(monitor, context, Map.of())
        );
    }

    @Test
    public void olderMariaDBAndMySQLStillUseDropAndCreateForEdits() throws DBException {
        MySQLProcedure olderMariaDB = createMariaDBRoutine(PROCEDURE);
        Mockito.when(olderMariaDB.getDataSource().isServerVersionAtLeast(10, 1)).thenReturn(false);
        MySQLProcedure mysql = createMariaDBRoutine(PROCEDURE);
        Mockito.when(mysql.getDataSource().isMariaDB()).thenReturn(false);
        for (MySQLProcedure routine : List.of(olderMariaDB, mysql)) {
            DBEPersistAction[] actions = manager.modify(monitor, context, routine);
            Assertions.assertEquals(2, actions.length);
            Assertions.assertEquals(
                "DROP PROCEDURE IF EXISTS " + routine.getFullyQualifiedName(DBPEvaluationContext.DDL),
                actions[0].getScript()
            );
            Assertions.assertEquals(PROCEDURE, actions[1].getScript());
        }
    }

    private static void assertSingleAction(@NotNull String expected, @NotNull DBEPersistAction[] actions) {
        Assertions.assertEquals(1, actions.length);
        Assertions.assertEquals(expected, actions[0].getScript());
        Assertions.assertTrue(actions[0].isComplex());
    }

    private void stubSessionSqlMode(@NotNull String sqlMode) throws SQLException {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(context.openSession(Mockito.eq(monitor), Mockito.eq(DBCExecutionPurpose.META), Mockito.anyString())).thenReturn(session);
        Mockito.when(session.prepareStatement("SELECT @@SESSION.sql_mode")).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(result);
        Mockito.when(result.next()).thenReturn(true);
        Mockito.when(result.getString(1)).thenReturn(sqlMode);
    }

    @NotNull
    private static MySQLProcedure createMariaDBRoutine(@NotNull String declaration) {
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(new MySQLDialect());
        Mockito.when(dataSource.isMariaDB()).thenReturn(true);
        Mockito.when(dataSource.isServerVersionAtLeast(10, 1)).thenReturn(true);
        MySQLCatalog catalog = new MySQLCatalog(dataSource, null);
        catalog.setName("testdb");
        MySQLProcedure routine = new MySQLProcedure(catalog);
        routine.setName("testproc");
        routine.setPersisted(true);
        routine.setDeclaration(declaration);
        return routine;
    }

    private static class TestProcedureManager extends MySQLProcedureManager {
        @NotNull
        DBEPersistAction[] modify(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBCExecutionContext context,
            @NotNull MySQLProcedure routine
        ) throws DBException {
            return new ObjectChangeCommand(routine).getPersistActions(monitor, context, Map.of());
        }
    }
}
