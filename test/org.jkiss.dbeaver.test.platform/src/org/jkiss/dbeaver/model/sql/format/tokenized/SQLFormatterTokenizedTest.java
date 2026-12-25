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
package org.jkiss.dbeaver.model.sql.format.tokenized;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerDialectMssql;
import org.jkiss.dbeaver.model.DBPIdentifierCase;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.format.SQLFormatterConfiguration;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.util.List;

public class SQLFormatterTokenizedTest extends DBeaverUnitTest {

    SQLFormatterTokenized formatter = new SQLFormatterTokenized();
    @Mock
    private SQLFormatterConfiguration configuration;
    @Mock
    private DBPPreferenceStore preferenceStore;
    @Mock
    private SQLSyntaxManager syntaxManager;

    private SQLDialect dialect = BasicSQLDialect.INSTANCE;
    private final SQLDialect executableCommentsDialect = new BasicSQLDialect() {
        @NotNull
        @Override
        public List<String> getExecutableCommentPrefixes() {
            return List.of("/*!", "/*M!");
        }
    };
    private final String lineBreak = System.lineSeparator();

    @NotNull
    private String format(@NotNull String sql) {
        return formatter.format(sql, configuration);
    }

    /**
     * Makes the formatter use the real SQL Server dialect with its own batch delimiter rule (GO [count])
     */
    private void useSqlServerDialect() {
        SQLDialect sqlServerDialect = new SQLServerDialectMssql();
        Mockito.when(syntaxManager.getDialect()).thenReturn(sqlServerDialect);
        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(sqlServerDialect.getScriptDelimiters());
        Mockito.when(syntaxManager.getBatchDelimiters()).thenReturn(sqlServerDialect.getBatchDelimiters());
    }

    @BeforeEach
    public void init() throws Exception {
        Mockito.when(configuration.getSyntaxManager()).thenReturn(syntaxManager);
        String[] delimiters = new String[]{";"};
        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(delimiters);
        Mockito.lenient().when(syntaxManager.getBatchDelimiters()).thenReturn(new String[0]);
        Mockito.when(syntaxManager.getDialect()).thenReturn(dialect);
        Mockito.when(syntaxManager.getCatalogSeparator()).thenReturn(".");
        Mockito.when(configuration.getKeywordCase()).thenReturn(DBPIdentifierCase.UPPER);
        Mockito.when(syntaxManager.getStructSeparator()).thenReturn('.');
        Mockito.when(syntaxManager.getEscapeChar()).thenReturn('\\');
        Mockito.when(configuration.getIndentString()).thenReturn("\t");
        Mockito.doReturn(preferenceStore).when(configuration).getPreferenceStore();

    }

    @Test
    public void shouldKeepMultiwordDelimiterCommandsOnSeparateLines() {
        SQLDialect firebird = Mockito.spy(dialect);
        Mockito.when(firebird.getScriptDelimiterRedefiner()).thenReturn("SET TERM");
        Mockito.when(syntaxManager.getDialect()).thenReturn(firebird);
        String script = SQLUtils.wrapWithDelimiterRedefinition(firebird, "CREATE PROCEDURE p AS BEGIN EXIT; END", lineBreak);
        Assertions.assertNotNull(script);

        String formatted = format(script);
        Assertions.assertTrue(formatted.startsWith("SET TERM $$" + lineBreak), formatted);
        Assertions.assertTrue(formatted.stripTrailing().endsWith(lineBreak + "SET TERM ;"), formatted);
    }

    @Test
    public void shouldDoDefaultFormat() {
        //given
        String expectedString = getExpectedString();
        String inputString = "SELECT * FROM TABLE1 t WHERE a > 100 AND b BETWEEN 12 AND 45;  SELECT t.*, j1.x, j2.y FROM TABLE1 t JOIN JT1 j1 ON j1.a = t.a LEFT OUTER JOIN JT2 j2 ON j2.a = t.a AND j2.b = j1.b WHERE t.xxx IS NOT NULL;  DELETE FROM TABLE1 WHERE a = 1;  UPDATE TABLE1 SET a = 2 WHERE a = 1;  SELECT table1.id, table2.number, SUM(table1.amount) FROM table1 INNER JOIN table2 ON table1.id = table2.table1_id WHERE table1.id IN ( SELECT table1_id FROM table3 WHERE table3.name = 'Foo Bar' AND table3.type = 'unknown_type') GROUP BY table1.id, table2.number ORDER BY table1.id;\n";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_LF_BEFORE_COMMA))).thenReturn(false);

        //when
        String formattedString = format(inputString);

        //then

        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldReturnEmptyStringWhenThereIsOnlyOneSpace() {
        //given
        String expectedString = "";
        String inputString = " ";

        //when
        String format = format(inputString);

        //then
        Assertions.assertEquals(expectedString, format);
    }

    @Test
    public void shouldMakeUpperCaseForKeywords() {
        //given
        String expectedString = "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tmytable;";
        String inputString = "select * from mytable;";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    void formatsCorrelatedExistsInMySqlSelectList() throws DBException {
        var metadata = DBWorkbench.getPlatform().getSQLDialectRegistry().getDialect("mysql");
        Assertions.assertNotNull(metadata, "MySQL dialect must be registered");
        Mockito.when(syntaxManager.getDialect()).thenReturn(metadata.createInstance());
        String sql = "SELECT f.title, EXISTS(SELECT 1 FROM sakila.film_actor fa JOIN sakila.actor a ON a.actor_id = fa.actor_id "
            + "WHERE fa.film_id = f.film_id AND a.last_name = 'AKROYD') AS has_actor, f.description "
            + "FROM sakila.film f WHERE f.rating = 'PG';";

        String formatted = format(sql);

        Assertions.assertTrue(formatted.contains(lineBreak), formatted);
        Assertions.assertEquals(sql.replaceAll("\\s+", ""), formatted.replaceAll("\\s+", ""), formatted);
    }

    @Test
    public void shouldRemoveSpacesBeforeCommentSymbol() {
        //given
        String expectedString = "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\ttable1;" + lineBreak + "-- SELECT * FROM mytable;";
        String inputString = "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\ttable1;" + lineBreak +" -- SELECT * FROM mytable;";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldAddLineBreakAfterCommentInTheScript() {
        //given
        String expectedString = "-- test" + lineBreak + "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tmytable;";
        String inputString = "-- test" + lineBreak + "SELECT * FROM mytable;";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldNotTreatNextLineAsPartOfEmptyComment() {
        //given
        String expectedString = "--" + lineBreak + "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tmytable;";
        String inputString = "--" + lineBreak + "select * from mytable;";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldNotInsertDelimiterAfterCommentFollowedByEmptyLine() {
        //given
        String expectedString = "-- test" + lineBreak + lineBreak +
            "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tmytable;";
        String inputString = "-- test" + lineBreak + lineBreak + "SELECT * FROM mytable;";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldEndCommentAtAnyLineSeparator() {
        for (String separator : new String[]{"\n", "\r\n"}) {
            //given
            String inputString = "-- test" + separator + "select * from mytable;";

            //when
            String formattedString = format(inputString);

            //then
            Assertions.assertTrue(formattedString.startsWith("-- test"), formattedString);
            Assertions.assertTrue(formattedString.endsWith("SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tmytable;"), formattedString);
        }
    }

    @Test
    public void shouldNotInsertDelimiterAfterBlockCommentFollowedByEmptyLine() {
        //given
        String expectedString = "/* test */" + lineBreak + lineBreak +
            "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tmytable;";
        String inputString = "/* test */" + lineBreak + lineBreak + "SELECT * FROM mytable;";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldInsertDelimiterAfterBlockCommentEndingQueryFollowedByEmptyLine() {
        //given
        String inputString = "SELECT 1 /* note */" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("/* note */;"), formattedString);
    }

    @Test
    public void shouldNotInsertDelimiterAfterCommentFollowingDelimiter() {
        //given
        String expectedString = "SELECT" + lineBreak + "\t1;" + lineBreak + "-- test" + lineBreak + lineBreak +
            "SELECT" + lineBreak + "\t2";
        String inputString = "SELECT 1;" + lineBreak + "-- test" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldInsertDelimiterBeforeSingleLineCommentEndingQuery() {
        //given
        String inputString = "SELECT 1 -- note" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains("-- note;"), formattedString);
        int delimiterIndex = formattedString.indexOf(';');
        Assertions.assertTrue(delimiterIndex >= 0 && delimiterIndex < formattedString.indexOf("-- note"), formattedString);
    }

    @Test
    public void shouldInsertDelimiterAfterExecutableComment() {
        //given
        String inputString = "/*!40101 SET @x=1 */" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getDialect()).thenReturn(executableCommentsDialect);
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("*/;"), formattedString);
    }

    @Test
    public void shouldInsertDelimiterAfterMariaDbExecutableComment() {
        //given
        String inputString = "/*M!100100 SET @x=1 */" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getDialect()).thenReturn(executableCommentsDialect);
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("*/;"), formattedString);
    }

    @Test
    public void shouldNotTreatExecutableCommentAsQueryWhenDialectHasNoSuchComments() {
        //given
        String inputString = "/*!40101 SET @x=1 */" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldNotInsertDelimiterAfterStandaloneBlockComment() {
        //given
        String inputString = "SELECT 1;" + lineBreak + "/* test */" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains("*/;"), formattedString);
    }

    @Test
    public void shouldNotInsertDelimitersBetweenCommentOnlyParagraphs() {
        //given
        String inputString = "-- first" + lineBreak + lineBreak + "/* second */" + lineBreak + lineBreak + "-- third";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldInsertDelimiterOnlyAfterQueryFollowingCommentParagraphs() {
        //given
        String inputString = "-- header" + lineBreak + lineBreak + "SELECT 1" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(1, formattedString.chars().filter(c -> c == ';').count(), formattedString);
        Assertions.assertTrue(formattedString.indexOf(';') > formattedString.indexOf("SELECT"), formattedString);
    }

    @Test
    public void shouldInsertDelimiterBeforeAllTrailingSingleLineComments() {
        //given
        String inputString = "SELECT 1" + lineBreak + "-- first" + lineBreak + "-- second" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains("-- first;"), formattedString);
        Assertions.assertFalse(formattedString.contains("-- second;"), formattedString);
        int delimiterIndex = formattedString.indexOf(';');
        Assertions.assertTrue(delimiterIndex >= 0 && delimiterIndex < formattedString.indexOf("-- first"), formattedString);
    }

    @Test
    public void shouldRecognizeWordDelimiterWrittenInOtherCase() {
        //given
        String inputString = "SELECT 1" + lineBreak + "go" + lineBreak + "-- note" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(new String[] { "GO" });
        Mockito.when(syntaxManager.getBatchDelimiters()).thenReturn(new String[] { "go" });
        Mockito.when(configuration.getKeywordCase()).thenReturn(DBPIdentifierCase.LOWER);
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains("go;"), formattedString);
    }

    @Test
    public void shouldNotTreatIdentifierNamedLikeWordDelimiterAsDelimiter() {
        //given
        String inputString = "SELECT 1 AS GO /* note */" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(new String[] { ";", "GO" });
        Mockito.when(syntaxManager.getBatchDelimiters()).thenReturn(new String[] { "go" });
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("*/;"), formattedString);
    }

    @Test
    public void shouldKeepWordDelimiterFollowedByLineComment() {
        //given
        String inputString = "SELECT 1" + lineBreak + "GO -- note" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(new String[] { ";", "GO" });
        Mockito.when(syntaxManager.getBatchDelimiters()).thenReturn(new String[] { "go" });
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldKeepSqlServerBatchDelimiterFollowedByRepeatCount() {
        //given
        String inputString = "SELECT 1" + lineBreak + "GO 5" + lineBreak + lineBreak + "SELECT 2";

        useSqlServerDialect();
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldKeepSqlServerBatchDelimiterFollowedByRepeatCountAndComment() {
        //given
        String inputString = "SELECT 1" + lineBreak + "GO 5 -- repeat" + lineBreak + lineBreak + "SELECT 2";

        useSqlServerDialect();
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertFalse(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldNotTreatSqlServerBatchDelimiterWithZeroRepeatCountAsDelimiter() {
        //given
        String inputString = "SELECT 1" + lineBreak + "GO 0" + lineBreak + lineBreak + "SELECT 2";

        useSqlServerDialect();
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldNotTreatInlineIdentifierNamedLikeSqlServerBatchDelimiterAsDelimiter() {
        //given
        String inputString = "SELECT 1 AS GO /* note */" + lineBreak + lineBreak + "SELECT 2";

        useSqlServerDialect();
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("*/;"), formattedString);
    }

    @Test
    public void shouldNotTreatRepeatCountAsPartOfBatchDelimiterInDialectWithoutIt() {
        //given
        String inputString = "SELECT 1" + lineBreak + "GO 5" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(new String[] { ";", "GO" });
        Mockito.when(syntaxManager.getBatchDelimiters()).thenReturn(new String[] { "go" });
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        // Only the SQL Server batch delimiter rule accepts a repeat count, so GO 5 is a part of the query here
        Assertions.assertTrue(formattedString.contains(";"), formattedString);
    }

    @Test
    public void shouldKeepInlineWordDelimiterWhichIsNotBatchDelimiter() {
        //given
        String inputString = "SELECT 1 TERM" + lineBreak + lineBreak + "SELECT 2";

        Mockito.when(syntaxManager.getStatementDelimiters()).thenReturn(new String[] { "TERM" });
        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(1, formattedString.split("TERM", -1).length - 1, formattedString);
    }

    @Test
    public void shouldInsertDelimiterInEmptyLineBetweenQueries() {
        //given
        String expectedString = "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tt1;" + lineBreak + lineBreak +
            "SELECT" + lineBreak + "\t*" + lineBreak + "FROM" + lineBreak + "\tt2";
        String inputString = "SELECT * FROM t1" + lineBreak + lineBreak + "SELECT * FROM t2";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldAddLineBreakBeforeBraceBySpecialSetting() {
        //given
        String expectedString = getExpectedStringWithLineBreakBeforeBraces();
        String inputString = "SELECT (SELECT thecol FROM thetable) FROM dual";

        Mockito.lenient().when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_LF_BEFORE_COMMA))).thenReturn(false);
        Mockito.lenient().when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldAddIndentForName() {
        //given
        String expectedString = "SELECT"+lineBreak + "\tmy_field" + lineBreak + "FROM" + lineBreak + "\tmy_table";
        String inputString = "SELECT my_field FROM my_table";

        Mockito.lenient().when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_LF_BEFORE_COMMA))).thenReturn(false);
        Mockito.lenient().when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForCreateStatementWhenIndentSubstatementsInParenthesesOff() {
        //given
        String inputString = "CREATE TABLE Persons (PersonID int, LastName varchar(255), FirstName varchar(255), Address varchar(255), City varchar(255));";
        String expectedString = "CREATE TABLE Persons (PersonID int," + lineBreak + "LastName varchar(255)," + lineBreak + "FirstName varchar(255)," + lineBreak + "Address varchar(255)," + lineBreak + "City varchar(255));";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET))).thenReturn(false);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForCreateStatementWhenIndentSubstatementsInParenthesesOn() {
        //given
        String inputString = "CREATE TABLE Persons (PersonID int, LastName varchar(255), FirstName varchar(255), Address varchar(255), City varchar(255));";
        String expectedString = "CREATE TABLE Persons (" + lineBreak +
                "\tPersonID int," + lineBreak +
                "\tLastName varchar(255)," + lineBreak +
                "\tFirstName varchar(255)," + lineBreak +
                "\tAddress varchar(255)," + lineBreak +
                "\tCity varchar(255)" + lineBreak +
                ");";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldKeepTableConstraintColumnsOnTheSameLine() {
        String inputString = "CREATE TABLE Persons (PersonID int, LastName varchar(255), " +
            "CONSTRAINT PersonPK PRIMARY KEY (PersonID, LastName), UNIQUE (PersonID, LastName), " +
            "FOREIGN KEY (PersonID, LastName) REFERENCES Parent (PersonID, LastName));";
        String expectedString = "CREATE TABLE Persons (" + lineBreak +
            "\tPersonID int," + lineBreak +
            "\tLastName varchar(255)," + lineBreak +
            "\tCONSTRAINT PersonPK PRIMARY KEY (PersonID, LastName)," + lineBreak +
            "\tUNIQUE (PersonID, LastName)," + lineBreak +
            "\tFOREIGN KEY (PersonID, LastName) REFERENCES Parent (PersonID, LastName)" + lineBreak +
            ");";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET))).thenReturn(true);

        Assertions.assertEquals(expectedString, format(inputString));
    }

    @Test
    public void shouldDoDefaultFormatForAlterStatementWhenIndentSubstatementsInParenthesesOn() {
        //given
        String inputString = "ALTER TABLE `users` ADD COLUMN (count_copy smallint(6) NOT NULL, status int(10) unsigned NOT NULL) AFTER `lastname`;";
        String expectedString = "ALTER TABLE `users` ADD COLUMN (" + lineBreak +
                "\tcount_copy SMALLINT(6) NOT NULL," + lineBreak +
                "\tstatus int(10) unsigned NOT NULL" + lineBreak +
                ") AFTER `lastname`;";

        Mockito.when(preferenceStore.getBoolean(Mockito.eq(ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET))).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForValuesNestedInTheFunctionAndDoNotMakeALineBreakAfterTheCommaForThem() {
        //given
        String inputString = "SELECT to_date(CONCAT(YEAR('2019-12-31'),'-',lpad(CEIL(MONTH('2019-12-31')/3)*3-2, 2, 0),'-01')) AS season_first_day"; //#7509
        String expectedString = "SELECT" + lineBreak +
                "\tto_date(CONCAT(YEAR('2019-12-31'), '-', lpad(CEIL(MONTH('2019-12-31')/ 3)* 3-2, 2, 0), '-01')) AS season_first_day";

        Mockito.when(configuration.isFunction("to_date")).thenReturn(true);
        Mockito.when(configuration.isFunction("lpad")).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForSubSelectAndForValuesNestedInTheFunctionAndDoNotMakeALineBreakAfterTheCommaForThem() {
        //given
        String inputString = "CREATE VIEW bi_gaz_check_curve AS (SELECT cal.date, pay.check_id, COALESCE(pay.base_amount, pay.amount) amount_ars, pay.future_pay_due_date due_date, pay.cleared_date, pay.check_date issued_date FROM (SELECT generate_series('2010-01-01'::date, '2050-12-31'::date, INTERVAL '1 day') date, 1 payment_id) cal LEFT JOIN oracle.ap_checks_all pay ON cal.date >= pay.check_date AND cal.date <= (pay.future_pay_due_date::date + 30));"; //#9365
        String expectedString = "CREATE VIEW bi_gaz_check_curve AS (" + lineBreak +
                "SELECT" + lineBreak +
                "\tcal.date," + lineBreak +
                "\tpay.check_id," + lineBreak +
                "\tCOALESCE(pay.base_amount, pay.amount) amount_ars," + lineBreak +
                "\tpay.future_pay_due_date due_date," + lineBreak +
                "\tpay.cleared_date," + lineBreak +
                "\tpay.check_date issued_date" + lineBreak +
                "FROM" + lineBreak +
                "\t(" + lineBreak +
                "\tSELECT" + lineBreak +
                "\t\tgenerate_series('2010-01-01'::date, '2050-12-31'::date, INTERVAL '1 day') date," + lineBreak +
                "\t\t1 payment_id) cal" + lineBreak +
                "LEFT JOIN oracle.ap_checks_all pay ON" + lineBreak +
                "\tcal.date >= pay.check_date" + lineBreak +
                "\tAND cal.date <= (pay.future_pay_due_date::date + 30));";

        Mockito.when(configuration.isFunction("COALESCE")).thenReturn(true);
        Mockito.when(configuration.isFunction("generate_series")).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForStatementWidthManyConditionsAndAddIndentForFirstConditionInExpressionInsideBrackets() {
        //given
        String inputString = "SELECT * FROM table_name WHERE lname = 'Ivanov' AND (fname = 'Ivan' OR fname = 'Alex' OR fname = 'Ted' OR (1 = 1 AND 2 = 2));"; //#11063
        String expectedString = "SELECT" + lineBreak +
                "\t*" + lineBreak +
                "FROM" + lineBreak +
                "\ttable_name" + lineBreak +
                "WHERE" + lineBreak +
                "\tlname = 'Ivanov'" + lineBreak +
                "\tAND (fname = 'Ivan'" + lineBreak +
                "\t\tOR fname = 'Alex'" + lineBreak +
                "\t\tOR fname = 'Ted'" + lineBreak +
                "\t\tOR (1 = 1" + lineBreak +
                "\t\t\tAND 2 = 2));";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    private String getExpectedStringWithLineBreakBeforeBraces() {
        StringBuilder sb = new StringBuilder();
        sb.append("SELECT").append(lineBreak)
                .append("\t(").append(lineBreak)
                .append("\t\tSELECT").append(lineBreak)
                .append("\t\t\tthecol").append(lineBreak)
                .append("\t\tFROM").append(lineBreak)
                .append("\t\t\tthetable").append(lineBreak)
                .append("\t)").append(lineBreak)
                .append("FROM").append(lineBreak).append("\tdual");
        return sb.toString();
    }

    private String getExpectedString() {
        StringBuilder sb = new StringBuilder();
        sb.append("SELECT").append(lineBreak)
                .append("\t*").append(lineBreak)
                .append("FROM").append(lineBreak)
                .append("\tTABLE1 t").append(lineBreak)
                .append("WHERE").append(lineBreak)
                .append("\ta > 100").append(lineBreak)
                .append("\tAND b BETWEEN 12 AND 45;").append(lineBreak).append(lineBreak)
                .append("SELECT").append(lineBreak)
                .append("\tt.*,").append(lineBreak)
                .append("\tj1.x,").append(lineBreak)
                .append("\tj2.y").append(lineBreak)
                .append("FROM").append(lineBreak)
                .append("\tTABLE1 t").append(lineBreak)
                .append("JOIN JT1 j1 ON").append(lineBreak)
                .append("\tj1.a = t.a").append(lineBreak)
                .append("LEFT OUTER JOIN JT2 j2 ON").append(lineBreak)
                .append("\tj2.a = t.a").append(lineBreak)
                .append("\tAND j2.b = j1.b").append(lineBreak)
                .append("WHERE").append(lineBreak)
                .append("\tt.xxx IS NOT NULL;").append(lineBreak).append(lineBreak)
                .append("DELETE").append(lineBreak)
                .append("FROM").append(lineBreak)
                .append("\tTABLE1").append(lineBreak)
                .append("WHERE").append(lineBreak)
                .append("\ta = 1;").append(lineBreak).append(lineBreak)
                .append("UPDATE").append(lineBreak)
                .append("\tTABLE1").append(lineBreak)
                .append("SET").append(lineBreak)
                .append("\ta = 2").append(lineBreak)
                .append("WHERE").append(lineBreak)
                .append("\ta = 1;").append(lineBreak).append(lineBreak)
                .append("SELECT").append(lineBreak)
                .append("\ttable1.id,").append(lineBreak)
                .append("\ttable2.number,").append(lineBreak)
                .append("\tSUM(table1.amount)").append(lineBreak)
                .append("FROM").append(lineBreak)
                .append("\ttable1").append(lineBreak)
                .append("INNER JOIN table2 ON").append(lineBreak)
                .append("\ttable1.id = table2.table1_id").append(lineBreak)
                .append("WHERE").append(lineBreak)
                .append("\ttable1.id IN (").append(lineBreak)
                .append("\tSELECT").append(lineBreak)
                .append("\t\ttable1_id").append(lineBreak)
                .append("\tFROM").append(lineBreak)
                .append("\t\ttable3").append(lineBreak)
                .append("\tWHERE").append(lineBreak)
                .append("\t\ttable3.name = 'Foo Bar'").append(lineBreak)
                .append("\t\tAND table3.type = 'unknown_type')").append(lineBreak)
                .append("GROUP BY").append(lineBreak)
                .append("\ttable1.id,").append(lineBreak)
                .append("\ttable2.number").append(lineBreak)
                .append("ORDER BY").append(lineBreak)
                .append("\ttable1.id;").append(lineBreak);
        return sb.toString();
    }

    @Test
    public void shouldDoDefaultFormatWhenThereIsNoSpaceBetweenSelectKeywordAndAsterisk() {
        String sql = "SELECT* FROM Album a;"; //$NON-NLS-1$
        String expected = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\t*" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\tAlbum a;"; //$NON-NLS-1$
        Assertions.assertEquals(
            expected,
            format(sql),
            "SQLFormatterTokenized does not properly format query with SELECT* (no space between keyword and asterisk)"
        );

        sql = "SELECT* FROM Album a UNION ALL SELECT* FROM Album a;"; //$NON-NLS-1$
        expected = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\t*" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\tAlbum a" + lineBreak +
            "UNION ALL" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_SELECT + lineBreak +
            "\t*" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\tAlbum a;";
        Assertions.assertEquals(
            expected,
            format(sql),
            "SQLFormatterTokenized does not properly format query with multiple SELECT* (no space between keyword and asterisk)"
        );
    }

    @Test
    public void shouldDoDefaultFormatWhenThereAreCommentsInsideQuery() {
        String sql = SQLConstants.KEYWORD_SELECT + lineBreak + //$NON-NLS-1$
            "\t--comment" + lineBreak + //$NON-NLS-1$
            "\t'x' AS x, 'y' AS y, 'z' AS z FROM dual;"; //$NON-NLS-1$
        String expected = SQLConstants.KEYWORD_SELECT + lineBreak + //$NON-NLS-1$
            "\t--comment" + lineBreak + //$NON-NLS-1$
            "\t'x' AS x," + lineBreak + //$NON-NLS-1$
            "\t'y' AS y," + lineBreak + //$NON-NLS-1$
            "\t'z' AS z" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_FROM + lineBreak + //$NON-NLS-1$
            "\tdual;"; //$NON-NLS-1$
        Assertions.assertEquals(expected, format(sql), "SQLFormatterTokenized does not properly format query with a comment between SELECT and FROM");

        sql = "SELECT 'x' AS X FROM dual" + lineBreak + //$NON-NLS-1$
            "--comment" + lineBreak + //$NON-NLS-1$
            "WHERE 1 = 1;"; //$NON-NLS-1$
        expected = SQLConstants.KEYWORD_SELECT + lineBreak + //$NON-NLS-1$
            "\t'x' AS X" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_FROM + lineBreak + //$NON-NLS-1$
            "\tdual" + lineBreak + //$NON-NLS-1$
            "\t--comment" + lineBreak + //$NON-NLS-1$
            SQLConstants.KEYWORD_WHERE + lineBreak + //$NON-NLS-1$
            "\t1 = 1;"; //$NON-NLS-1$
        Assertions.assertEquals(expected, format(sql), "SQLFormatterTokenized does not properly format query with a comment between FROM and WHERE");

        sql = SQLConstants.KEYWORD_SELECT + lineBreak + "\t--comment" + lineBreak + "a, b FROM a ;";
        expected = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\t--comment" + lineBreak +
            "\ta," + lineBreak +
            "\tb" + lineBreak +
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\ta ;";
        Assertions.assertEquals(
            expected,
            format(sql),
            "SQLFormatterTokenized does not properly format query with a comment right before [NAME] without indent before the name"
        );

        sql = SQLConstants.KEYWORD_SELECT + lineBreak + "\t--comment" + lineBreak + "\t\ta, b FROM a ;";
        Assertions.assertEquals(
            expected,
            format(sql),
            "SQLFormatterTokenized does not properly format query with a comment right before [NAME] with 2 indents before the name"
        );
    }

    @Test
    public void shouldDoDefaultFormatForNestedCaseEndConditionWithFunctionsKeywords() {
        //given
        String inputString = "SELECT CASE REPLACE(SUBSTRING_INDEX(NAME, ']', 1), '[', '') WHEN 'IP' THEN '1' ELSE '3' END AS IMAGENAME FROM IMAGES";
        String expectedString =
            SQLConstants.KEYWORD_SELECT + lineBreak +
                "\t" + SQLConstants.KEYWORD_CASE + lineBreak +
                "\t\tREPLACE(SUBSTRING_INDEX(NAME, ']', 1), '[', '') WHEN 'IP' THEN '1'" + lineBreak +
                "\t\tELSE '3'" + lineBreak +
                "\tEND AS IMAGENAME" + lineBreak +
                SQLConstants.KEYWORD_FROM + lineBreak +
                "\tIMAGES";

        Mockito.when(configuration.isFunction("REPLACE")).thenReturn(true);
        Mockito.when(configuration.isFunction("SUBSTRING_INDEX")).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expectedString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForNestedCaseEndCondition() {
        //given
        String inputString = "SELECT player_name, weight, CASE WHEN weight > 90 THEN 'over 90' WHEN weight > 70 THEN '71-90' ELSE '70 or under' END AS weight_group FROM football_players";

        String expString = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\tplayer_name," + lineBreak +
            "\tweight," + lineBreak +
            "\tCASE" + lineBreak +
            "\t\tWHEN weight > 90 THEN 'over 90'" + lineBreak +
            "\t\tWHEN weight > 70 THEN '71-90'" + lineBreak +
            "\t\tELSE '70 or under'" + lineBreak +
            "\tEND AS weight_group" + lineBreak +
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\tfootball_players";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForNestedCaseEndConditionWithWordBeforeCase() {
        //given
        String inputString = "SELECT cust_last_name, CASE credit_limit WHEN 100 THEN 'Low' WHEN 5000 THEN 'High' ELSE 'Medium' END FROM customers";

        String expString = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\tcust_last_name," + lineBreak +
            "\tCASE" + lineBreak +
            "\t\tcredit_limit WHEN 100 THEN 'Low'" + lineBreak +
            "\t\tWHEN 5000 THEN 'High'" + lineBreak +
            "\t\tELSE 'Medium'" + lineBreak +
            "\tEND" + lineBreak +
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\tcustomers";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForNestedIntoFunctionCaseEndCondition() {
        //given
        String inputString = "SELECT AVG(CASE WHEN e.salary > 2000 THEN e.salary ELSE 2000 END) Average_Salary FROM employees e";

        String expString = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\tAVG(CASE WHEN e.salary > 2000 THEN e.salary ELSE 2000 END) Average_Salary" + lineBreak +
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\temployees e";

        Mockito.when(configuration.isFunction("AVG")).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expString, formattedString);
    }

    @Test
    public void shouldDoDefaultFormatForSimpleSelectAndCaseEndConditionInOrderBlock() {
        //given
        String inputString = "SELECT CustomerName, City, Country FROM Customers ORDER BY (CASE WHEN City IS NULL THEN Country ELSE City END)";

        String expString = SQLConstants.KEYWORD_SELECT + lineBreak +
            "\tCustomerName," + lineBreak +
            "\tCity," + lineBreak +
            "\tCountry" + lineBreak +
            SQLConstants.KEYWORD_FROM + lineBreak +
            "\tCustomers" + lineBreak +
            "ORDER BY" + lineBreak +
            "\t(CASE" + lineBreak +
            "\t\tWHEN City IS NULL THEN Country" + lineBreak +
            "\t\tELSE City" + lineBreak +
            "\tEND)";

        Mockito.lenient().when(configuration.isFunction("AVG")).thenReturn(true);

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(expString, formattedString);
    }

    @Test
    public void shouldCorrectlyHandleBackslashEscapedQuotesInStringLiterals() {
        //given
        String inputString = "'D d\\'D D'";

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertEquals(inputString, formattedString);
    }

    @Test
    public void shouldPreservePostgresAtQuestionOperator() {
        //given
        String inputString = "SELECT * FROM t WHERE c @? CAST('$.x' AS JSONPATH)"; //$NON-NLS-1$

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("c @? CAST"), //$NON-NLS-1$
            "SQLFormatterTokenized must keep PostgreSQL @? operator intact, got: " + formattedString);
        Assertions.assertFalse(formattedString.contains("@ ?"), //$NON-NLS-1$
            "SQLFormatterTokenized must not split @? into @ ?, got: " + formattedString);
    }

    @Test
    public void shouldKeepAtVariablesIntact() {
        //given
        String inputString = "SELECT @myvar FROM mytable"; //$NON-NLS-1$

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("@myvar"), //$NON-NLS-1$
            "SQLFormatterTokenized must keep @var variables intact, got: " + formattedString);
        Assertions.assertFalse(formattedString.contains("@ myvar"), //$NON-NLS-1$
            "SQLFormatterTokenized must not split @var into @ myvar, got: " + formattedString);
    }

    @Test
    public void shouldPreserveAtQuestionOperatorTouchingLeftOperand() {
        //given
        String inputString = "SELECT * FROM t WHERE c@?'$.x'"; //$NON-NLS-1$

        //when
        String formattedString = format(inputString);

        //then
        Assertions.assertTrue(formattedString.contains("c @?"), //$NON-NLS-1$
            "SQLFormatterTokenized must keep @? intact without left whitespace, got: " + formattedString);
        Assertions.assertFalse(formattedString.contains("@ ?"), //$NON-NLS-1$
            "SQLFormatterTokenized must not split @? into @ ?, got: " + formattedString);
    }
}
