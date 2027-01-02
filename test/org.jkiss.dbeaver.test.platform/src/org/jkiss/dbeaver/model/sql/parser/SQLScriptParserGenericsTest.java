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
package org.jkiss.dbeaver.model.sql.parser;

import org.eclipse.jface.text.Document;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.data.DBDDataReceiver;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCSQLDialect;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.model.sql.parser.rules.ScriptParameterRule;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.jkiss.util.SQLEditorTestUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.io.StringWriter;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class SQLScriptParserGenericsTest extends DBeaverUnitTest {
    @Mock
    private DBPDriver driver;
    @Mock
    private GenericDataSource dataSource;
    @Mock
    private GenericMetaModel metaModel;
    @Mock
    private DBPDataSourceContainer dataSourceContainer;
    @Mock
    private DBCExecutionContext executionContext;
    @Mock
    private JDBCSession session;
    @Mock
    private JDBCDatabaseMetaData databaseMetaData;

    @BeforeEach
    public void init() {
        DBPConnectionConfiguration connectionConfiguration = new DBPConnectionConfiguration();
        DBPPreferenceStore preferenceStore = DBWorkbench.getPlatform().getPreferenceStore();
        Mockito.when(dataSource.getContainer()).thenReturn(dataSourceContainer);
        Mockito.lenient().when(dataSourceContainer.getConnectionConfiguration()).thenReturn(connectionConfiguration);
        Mockito.lenient().when(dataSourceContainer.getActualConnectionConfiguration()).thenReturn(connectionConfiguration);
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferenceStore);
        Mockito.when(dataSourceContainer.getDriver()).thenReturn(driver);
        Mockito.lenient().when(executionContext.getDataSource()).thenReturn(dataSource);
        Mockito.when(driver.getDriverParameter(Mockito.anyString())).thenReturn(null);
        Mockito.when(dataSource.getMetaModel()).thenReturn(metaModel);
        Mockito.when(metaModel.supportsUpsertStatement()).thenReturn(false);
    }

    @Test
    public void parseBeginTransaction() throws DBException {
        assertParse("snowflake",
            "begin transaction;\nselect 1 from dual;",
            new String[]{"begin transaction", "select 1 from dual"}
        );
    }

    @Test
    public void parseFromCursorPositionBeginTransaction() throws DBException {
        String query = """
            begi<-|n transaction;<-|
            select 1 from dual;
            """;
        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);
        SQLScriptElement element;
        SQLParserContext context = createParserContext(setDialect("snowflake"), modifiedQuery);
        for (int pos : positions) {
            element = SQLScriptParser.parseQuery(context, 0, modifiedQuery.length(), pos, false, false);
            Assertions.assertEquals("begin transaction", element.getText());
        }
    }

    /**
     * Issue 41618.
     * A semicolon inside a trigger body must not end the CREATE TRIGGER statement.
     */
    @Test
    public void parseSQLiteTrigger() throws DBException {
        assertParse("sqlite",
            "CREATE TABLE Test (\n    Id INTEGER PRIMARY KEY\n);\n\n" +
                "CREATE TRIGGER TestTrigger\nAFTER INSERT ON Test\nBEGIN\n    SELECT 1;\nEND;\n",
            new String[]{
                "CREATE TABLE Test (\n    Id INTEGER PRIMARY KEY\n)",
                "CREATE TRIGGER TestTrigger\nAFTER INSERT ON Test\nBEGIN\n    SELECT 1;\nEND"
            }
        );

        String trigger = "CREATE TEMPORARY TRIGGER IF NOT EXISTS log_test AFTER UPDATE ON Test\n" +
            "WHEN CASE WHEN new.Id > 0 THEN 1 ELSE 0 END\n" +
            "BEGIN\n" +
            "    INSERT INTO Log VALUES (new.Id);\n" +
            "    DELETE FROM Log WHERE Id < 0;\n" +
            "END";
        assertParse("sqlite", trigger + ";\nSELECT 1;", new String[]{trigger, "SELECT 1"});
    }

    /**
     * Issue 39525.
     * The END of a CASE expression must not close the trigger body.
     */
    @Test
    public void parseSQLiteTriggerWithCaseExpression() throws DBException {
        String trigger = "create trigger if not exists trg_test\n" +
            "   after insert on test for each row\n" +
            "   begin\n" +
            "     update test set somecol = case when 1=1 then 42 end\n" +
            "     ;\n" +
            "   end";
        String script = "create table test (somecol integer);\n\n" + trigger + ";\n";
        assertParse("sqlite", script, new String[]{"create table test (somecol integer)", trigger});

        SQLParserContext context = createParserContext(setDialect("sqlite"), script);
        SQLScriptElement element = SQLScriptParser.extractQueryAtPos(context, script.indexOf("update test"), false);
        Assertions.assertNotNull(element);
        Assertions.assertEquals(trigger, element.getText());
    }

    /**
     * The semicolon before the END of a trigger body must still close the body after the editor stops
     * treating it as a delimiter, which it was when the connection opened.
     */
    @Test
    public void parseSQLiteTriggerAfterDelimiterChange() throws DBException {
        SQLDialect dialect = setDialect("sqlite");
        DBPPreferenceStore preferenceStore = Mockito.mock(
            DBPPreferenceStore.class,
            AdditionalAnswers.delegatesTo(dataSourceContainer.getPreferenceStore())
        );
        Mockito.doReturn(true).when(preferenceStore).getBoolean(ModelPreferences.SCRIPT_IGNORE_NATIVE_DELIMITER);
        Mockito.doReturn("$$").when(preferenceStore).getString(ModelPreferences.SCRIPT_STATEMENT_DELIMITER);
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferenceStore);

        String trigger = "CREATE TRIGGER TestTrigger\nAFTER INSERT ON Test\nBEGIN\n    SELECT 1;\nEND";
        String script = "CREATE TABLE Test (Id INTEGER PRIMARY KEY)\n$$\n" + trigger + "\n$$\nSELECT 2\n$$\n";
        SQLParserContext context = createParserContext(dialect, script);
        List<String> queries = SQLScriptParser.extractScriptQueries(context, 0, script.length(), false, false, false)
            .stream()
            .map(element -> element.getText().strip())
            .toList();
        Assertions.assertEquals(List.of("CREATE TABLE Test (Id INTEGER PRIMARY KEY)", trigger, "SELECT 2"), queries);
    }

    /**
     * Issue 41256.
     * BEGIN TRANSACTION must not open a block that swallows the rest of the script.
     */
    @Test
    public void parseSQLiteScriptWithTransaction() throws DBException {
        String[] statements = {
            "-- 1. Disable foreign key constraints temporarily to prevent errors\nPRAGMA foreign_keys=OFF",
            "-- 2. Start a transaction so the migration is safe and atomic\nBEGIN TRANSACTION",
            "-- 3. Rename the existing table to a temporary name\nALTER TABLE Event RENAME TO EventOld",
            "-- 4. Create the new table with your desired column data types\nCREATE TABLE \"Event\" (\n" +
                "\tevent_id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,\n" +
                "\tathlete_id INTEGER NOT NULL,\n" +
                "\tevent_id TEXT(2) NOT NULL,\n" +
                "\tevent_name TEXT(10) NOT NULL,\n" +
                "\tevent_date TEXT(25) NOT NULL,\n" +
                "\tFOREIGN KEY (athlete_id) REFERENCES Athlete(athlete_id)\n" +
                ")",
            "-- 5. Copy the data from the old table into the new table\n" +
                "--INSERT INTO my_table (id, column1, column2)\n" +
                "--SELECT id, column1, column2 \n" +
                "--FROM my_table_old;\n" +
                "-- 6. Drop the old table\nDROP TABLE EventOld",
            "-- 7. Commit the transaction to save all changes safely\nCOMMIT",
            "-- 8. Re-enable foreign key constraints\nPRAGMA foreign_keys=ON"
        };
        assertParse("sqlite", String.join(";\n", statements) + ";\n", statements);
    }

    @Test
    public void parseSQLiteTransactionStatements() throws DBException {
        String[] statements = {
            "BEGIN", "SELECT 1", "END",
            "begin immediate", "select 2", "commit",
            "BEGIN DEFERRED TRANSACTION", "SELECT 3", "END TRANSACTION",
            "BEGIN EXCLUSIVE", "SELECT 4", "ROLLBACK",
            "BEGIN TRANSACTION", "SELECT 5", "COMMIT"
        };
        assertParse("sqlite", String.join(";\n", statements) + ";", statements);
    }

    @Test
    public void parseQueryBeforeBlockDeclaration() throws DBException {
        SQLDialect hanaDialect = setDialect("sap_hana");
        Assertions.assertTrue(hanaDialect.isStripCommentsBeforeBlocks());
        {
            String query = "/* Issue */\n" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;";
            SQLParserContext context = createParserContext(hanaDialect, query);
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);
            Assertions.assertEquals("DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END", element.getText());
        }
        {
            String query = "/* Issue */" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;";
            SQLParserContext context = createParserContext(hanaDialect, query);
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);
            Assertions.assertEquals("DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END", element.getText());
        }
        {
            String query = "/* Issue */\n" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;";
            SQLParserContext context = createParserContext(setDialect("snowflake"), query);
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);
            Assertions.assertEquals("/* Issue */\n" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END", element.getText());
        }
        {
            String query = "/* Issue */\n\n" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;";
            SQLParserContext context = createParserContext(hanaDialect, query);
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);
            Assertions.assertEquals("DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END", element.getText());
        }
        {
            String query = "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;";
            SQLParserContext context = createParserContext(hanaDialect, query);
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);
            Assertions.assertEquals("DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END", element.getText());
        }
        {
            String query = "/* Issue */\n" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;";
            SQLDialect oracle = setDialect("oracle");
            Assertions.assertFalse(oracle.isStripCommentsBeforeBlocks());
            SQLParserContext context = createParserContext(oracle, query);
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);
            Assertions.assertEquals("/* Issue */\n" + "DO BEGIN\n" + "SELECT * FROM dummy;\n" + "END;", element.getText());
        }
    }


    @Test
    public void parseSnowflakeCreateProcedureWithIfStatements() throws DBException {
        String[] query = new String[]{
            "CREATE OR REPLACE PROCEDURE testproc()\n"
                + "RETURNS varchar\n"
                + "LANGUAGE SQL AS\n"
                + "$$\n"
                + "  DECLARE\n"
                + "    i int;\n"
                + "  BEGIN\n"
                + "    i:=1;\n"
                + "    IF (i=1) THEN\n"
                + "      i:=2;\n"
                + "    END IF;\n"
                + "    IF (i=2) THEN\n"
                + "      i:=3;\n"
                + "    END IF;\n"
                + "  END\n"
                + "$$"
        };
        assertParse("snowflake", query);
    }

    @Test
    public void parseBigQueryDdlStatementsContainingIf() throws DBException {
        List<String> statements = List.of(
            "CREATE SCHEMA IF NOT EXISTS project_id.dataset_name",
            "CREATE CONNECTION IF NOT EXISTS `project_id.us.connection_name`",
            "CREATE MODEL IF NOT EXISTS dataset_name.model_name OPTIONS(model_type='linear_reg') AS SELECT 1 AS label",
            "CREATE PROPERTY GRAPH IF NOT EXISTS dataset_name.graph_name NODE TABLES (dataset_name.nodes)",
            "CREATE FUNCTION IF NOT EXISTS dataset_name.increment(x INT64) AS (x + 1)",
            "CREATE PROCEDURE IF NOT EXISTS dataset_name.proc_name() BEGIN SELECT 1; END",
            "CREATE TABLE IF NOT EXISTS dataset_name.table_name (id INT64)",
            "CREATE VIEW IF NOT EXISTS dataset_name.view_name AS SELECT 1",
            "CREATE SEARCH INDEX IF NOT EXISTS index_name ON dataset_name.table_name(ALL COLUMNS)",
            "CREATE ROW ACCESS POLICY IF NOT EXISTS policy_name ON dataset_name.table_name " +
                "GRANT TO ('allAuthenticatedUsers') FILTER USING (TRUE)",
            "CREATE DATA_POLICY IF NOT EXISTS `project_id.region-us.data_policy_name` " +
                "OPTIONS(data_policy_type='DATA_MASKING_POLICY', masking_expression='DEFAULT_MASKING_VALUE')",
            "ALTER TABLE dataset_name.table_name ADD COLUMN IF NOT EXISTS value STRING",
            "ALTER TABLE dataset_name.table_name ADD CONSTRAINT IF NOT EXISTS fk FOREIGN KEY(id) " +
                "REFERENCES dataset_name.parent_table(id) NOT ENFORCED",
            "ALTER TABLE dataset_name.table_name DROP PRIMARY KEY IF EXISTS",
            "DROP SCHEMA IF EXISTS project_id.dataset_name",
            "DROP CONNECTION IF EXISTS `project_id.us.connection_name`",
            "DROP MODEL IF EXISTS dataset_name.model_name",
            "DROP PROPERTY GRAPH IF EXISTS dataset_name.graph_name",
            "DROP FUNCTION IF EXISTS dataset_name.increment",
            "DROP PROCEDURE IF EXISTS dataset_name.proc_name",
            "DROP TABLE IF EXISTS dataset_name.table_name",
            "DROP VIEW IF EXISTS dataset_name.view_name",
            "DROP SEARCH INDEX IF EXISTS index_name ON dataset_name.table_name",
            "DROP ROW ACCESS POLICY IF EXISTS policy_name ON dataset_name.table_name",
            "DROP DATA_POLICY IF EXISTS `project_id.region-us.data_policy_name`",
            "DROP CAPACITY IF EXISTS project_id.us.capacity_commitment_id",
            "DROP RESERVATION IF EXISTS project_id.us.reservation_name",
            "DROP ASSIGNMENT IF EXISTS project_id.us.reservation_name.assignment_id",
            "UNDROP SCHEMA IF NOT EXISTS project_id.dataset_name"
        );

        for (String statement : statements) {
            assertBigQueryStatementSeparation(statement);
        }
    }

    @Test
    public void parseBigQueryNonDdlStatementsContainingIf() throws DBException {
        List<String> statements = List.of(
            "IF TRUE THEN SELECT 1; END IF",
            "IF NOT EXISTS (SELECT 1) THEN SELECT 1; END IF",
            "IF TRUE THEN SELECT 1; ELSEIF FALSE THEN SELECT 2; ELSE SELECT 3; END IF",
            "IF TRUE THEN IF FALSE THEN SELECT 1; END IF; END IF",
            "BEGIN IF TRUE THEN SELECT 1; END IF; END",
            "IF TRUE THEN SELECT 1; END /* comment */ IF",
            "-- leading comment\nCREATE SCHEMA IF NOT EXISTS project_id.dataset_name",
            "CREATE SCHEMA /* object */ IF /* condition */ NOT /* existence */ EXISTS project_id.dataset_name",
            "BEGIN CREATE TABLE IF NOT EXISTS dataset_name.table_name (id INT64); SELECT 1; END"
        );

        for (String statement : statements) {
            assertBigQueryStatementSeparation(statement);
        }
    }

    public void checkSmartBlankLineIsAStatementDelimiterMode() throws DBException {
        String[] query = new String[]{
            "DECLARE EXIT HANDLER FOR SQLEXCEPTION\n" +
                    "BEGIN\n" +
                    "GET DIAGNOSTICS CONDITION 1\n" +
                    "v_error_message = MESSAGE_TEXT, v_sqlstate = RETURNED_SQLSTATE, v_error_schema = SCHEMA_NAME, v_error_TABLE = TABLE_NAME, v_err_nbr = MYSQL_ERRNO;\n" +
                    "SELECT v_error_message, v_sqlstate, v_error_schema, v_error_table, v_err_nbr;\n" +
                    "SET v_updt_row_count = 1;\n" +
                    "END;\n",
            null,
            "use Elizabeth;\n",
            null,
            "SELECT Column1\n" +
            "FROM Elizabeth.Elis;\n",
            null,
            "use DBeaver;\n",
            null,
            "SELECT Column1, name\n" +
            "FROM DBeaver.NewTable;\n",
            null,
            "use Yan;\n",
            null,
            "SELECT AlbumId, Title, ArtistId, Column1\n" +
            "FROM Yan.Album;\n",
            null,
            "CREATE TABLE T_PARK_REQUIREMENT_APPLICATION(\n" +
                    "ID VARCHAR2(32) DEFAULT SYS_GUID() NOT NULL,\n" +
                    "COMPANY_NAME VARCHAR2(500),\n" +
                    "APPLICANT_NAME VARCHAR2(200),\n" +
                    "CONTACT_PHONE VARCHAR2(100),\n" +
                    "DATE_RAISED DATE,\n" +
                    "DEMAND_TYPE VARCHAR2(50),\n" +
                    "REPORT_TYPE VARCHAR2(50),\n" +
                    "REPORT_CONTENT VARCHAR2(4000),\n" +
                    "STATUS INT,\n" +
                    "CREATE_BY VARCHAR2(32),\n" +
                    "CREATE_TIME DATE,\n" +
                    "UPDATE_BY VARCHAR2(32),\n" +
                    "UPDATE_TIME DATE,\n" +
                    "PRIMARY KEY (ID)\n" +
                    ");\n",
            null,
            "COMMENT ON TABLE T_PARK_REQUIREMENT_APPLICATION IS '园区需求申请';\n",
            null,
            "COMMENT ON COLUMN T_PARK_REQUIREMENT_APPLICATION.ID IS '主键';\n",
            null,
            "COMMENT ON COLUMN T_PARK_REQUIREMENT_APPLICATION.COMPANY_NAME IS '公司名称';\n",
            null,
            "COMMENT ON COLUMN T_PARK_REQUIREMENT_APPLICATION.APPLICANT_NAME IS '申请人';\n",
            null,
            "select 1;\n",
            null,
            "select 2;\n",
            "select 10 ; -- Comments\n",
            null,
            "select 10 ; /* Comments */",
            null
        };
        assertParse("snowflake", query);
    }

    @Test
    public void parseSnowflakeIfExistsStatements() throws DBException {
        String[] query = new String[]{
            "DROP TABLE\r\n"
                + "IF\n"
                + "EXISTS dim_appt;",
            null,
            "DROP TABLE\n"
                + "IF EXISTS dim_test;",
            null,
            "CREATE or replace PROCEDURE example_if(flag INTEGER)\n" +
                "RETURNS VARCHAR\n" +
                "LANGUAGE SQL\n" +
                "AS\n" +
                "BEGIN\n" +
                "    IF (FLAG = 1) THEN\n" +
                "        RETURN 'one';\n" +
                "    ELSEIF (FLAG = 2) THEN\n" +
                "        RETURN 'two';\n" +
                "    ELSE\n" +
                "        RETURN 'Unexpected input.';\n" +
                "    END IF;\n" +
                "END;",
            null,
            "create or replace procedure test (customer_number integer)\n" +
                "    returns integer not null\n" +
                "    language sql\n" +
                "    as \n" +
                "$$\n" +
                "declare \n" +
                "seq integer;\n" +
                "\n" +
                "begin seq := 0;\n" +
                "if (customer_number = 1) then seq := 1;\n" +
                "    else if (customer_number = 0) then seq := seq + 10;\n" +
                "    end if;\n" +
                "end if;\n" +
                "    return seq;\n" +
                "end;\n" +
                "$$;",
            null,
            "CREATE TABLE IF NOT EXISTS MART_FLSEDW_CI.DEPLOYMENT_SCRIPTS\n"
                + "(\r\n"
                + "    DEPLOYMENT_SCRIPTS_ID INTEGER IDENTITY(1,1) NOT NULL\n"
                + "    , MODEL VARCHAR NOT NULL\n"
                + "    , TYPE VARCHAR NOT NULL\n"
                + "    , EXECUTION_DATE TIMESTAMP_LTZ NOT NULL DEFAULT CURRENT_TIMESTAMP\n"
                + "    , SCRIPT VARCHAR NOT NULL\n"
                + "    , HASHDIFF BINARY(16)\n"
                + ");",
            null,
            "ALTER PROCEDURE IF EXISTS procedure1(FLOAT) RENAME TO procedure2;",
            null
        };
        assertParse("snowflake", query);
    }

    @Test
    public void parseNamedParameters() throws DBException {
        List<String> inputParamNames = List.of("1", "\"SYs_B_1\"", "\"MyVar8\"", "AbC", "\"#d2\"");
        List<String> invalidParamNames = List.of("&6^34", "%#2", "\"\"\"\"");
        StringJoiner joiner = new StringJoiner(", ", "select ", " from dual");
        inputParamNames.stream().forEach(p -> joiner.add(":" + p));
        invalidParamNames.stream().forEach(p -> joiner.add(":" + p));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("1", "\"SYs_B_1\"", "\"MyVar8\"", "AbC", "\"#d2\""), actualParamNames);
    }

    @Test
    public void parseAnonymousParametersOnlyWhenEnabled() throws DBException {
        String query = "SELECT '?', ? -- ?";
        SQLParserContext disabled = createParameterParserContext(query, false);
        Assertions.assertNull(SQLScriptParser.parseParametersAndVariables(disabled, 0, query.length()));

        SQLParserContext enabled = createParameterParserContext(query, true);
        List<SQLQueryParameter> parameters = SQLScriptParser.parseParametersAndVariables(enabled, 0, query.length());
        Assertions.assertNotNull(parameters);
        Assertions.assertEquals(1, parameters.size());
        Assertions.assertEquals(query.indexOf(", ?") + 2, parameters.get(0).getTokenOffset());
        Assertions.assertFalse(parameters.get(0).isNativeBinding());
    }

    @Test
    public void skipParametersInDDL() throws DBException {
        String query = "CREATE TABLE t (id INT DEFAULT :value, other_id INT DEFAULT ?)";
        SQLParserContext context = createParameterParserContext(query, true);
        Assertions.assertNull(SQLScriptParser.parseParametersAndVariables(context, 0, query.length()));
    }

    @Test
    public void parseVariables() throws DBException {
        List<String> inputParamNames = List.of("aBc", "PrE#%&@T", "a@c=");
        StringJoiner joiner = new StringJoiner(", ", "select ", " from dual");
        inputParamNames.stream().forEach(p -> joiner.add("${" + p + "}"));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("aBc", "PrE#%&@T", "a@c="), actualParamNames);
    }

    @Test
    public void markVariablesInComments() throws DBException {
        String query = """
            -- ${timestamp}
            /* ${block} */
            SELECT /*+ ${hint} */ /*!50000 ${executable} */ /*M! ${mariadb} */ '${inString}', ${inCode}""";
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        Assertions.assertEquals(
            List.of("timestamp=true", "block=true", "hint=false", "executable=false", "mariadb=false", "inString=false", "inCode=false"),
            params.stream().map(p -> p.getName() + "=" + p.isInComment()).toList()
        );
    }

    @Test
    public void markVariablesInCommentsWithParametersDisabled() throws DBException {
        DBPPreferenceStore preferences = Mockito.mock(DBPPreferenceStore.class);
        Mockito.when(preferences.getBoolean(ModelPreferences.SQL_VARIABLES_ENABLED)).thenReturn(true);
        Mockito.when(preferences.getString(ModelPreferences.SQL_NAMED_PARAMETERS_PREFIX)).thenReturn(":");
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferences);
        String query = "-- ${timestamp}\nSELECT ${id}";
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        context.setPreferenceStore(preferences);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        Assertions.assertEquals(
            List.of("timestamp=true", "id=false"),
            params.stream().map(p -> p.getName() + "=" + p.isInComment()).toList()
        );
    }

    @Test
    public void unsetVariableInCommentDoesNotPrompt() throws DBException {
        // dbeaver/dbeaver#42360: a commented-out ${timestamp} opened the Bind Parameters dialog
        List<SQLQuery> prompted = new ArrayList<>();
        SQLQuery query = fillScriptQueryParameters("-- ${timestamp}\n\nSELECT 1;", prompted, scriptContext -> {});

        Assertions.assertTrue(prompted.isEmpty());
        Assertions.assertEquals("-- ${timestamp}\n\nSELECT 1", query.getText());
    }

    @Test
    public void setVariableInCommentIsStillSubstituted() throws DBException {
        List<SQLQuery> prompted = new ArrayList<>();
        SQLQuery query = fillScriptQueryParameters("-- ${timestamp}\n\nSELECT 1;", prompted, scriptContext -> scriptContext.setVariable("timestamp", "2026"));

        Assertions.assertTrue(prompted.isEmpty());
        Assertions.assertEquals("-- 2026\n\nSELECT 1", query.getText());
    }

    @Test
    public void variableInCommentAndCodeStillPrompts() throws DBException {
        List<SQLQuery> prompted = new ArrayList<>();
        fillScriptQueryParameters("-- ${id}\nSELECT ${id};", prompted, scriptContext -> {});

        Assertions.assertEquals(1, prompted.size());
    }

    @Test
    public void unusedDefaultInCommentDoesNotPrompt() throws DBException {
        // Without useDefaults the provider ignores parameter defaults, so a default alone must not keep the variable
        List<SQLQuery> prompted = new ArrayList<>();
        SQLQuery query = fillScriptQueryParameters(
            "-- ${timestamp}\n\nSELECT 1;", prompted, scriptContext -> scriptContext.setParameterDefaultValue("timestamp", "2026"));

        Assertions.assertTrue(prompted.isEmpty());
        Assertions.assertEquals("-- ${timestamp}\n\nSELECT 1", query.getText());
    }

    @Test
    public void parentOnlyDefaultInCommentDoesNotPrompt() throws DBException {
        // The provider reads defaults from the current context only, so a default saved on the parent must not keep the variable
        SQLScriptContext parent = new SQLScriptContext(null, () -> null, null, new StringWriter(), null);
        parent.setParameterDefaultValue("timestamp", "2026");
        List<SQLQuery> prompted = new ArrayList<>();
        SQLQuery query = fillScriptQueryParameters("-- ${timestamp}\n\nSELECT 1;", prompted, parent, true, scriptContext -> {});

        Assertions.assertTrue(prompted.isEmpty());
        Assertions.assertEquals("-- ${timestamp}\n\nSELECT 1", query.getText());
    }

    @NotNull
    private SQLQuery fillScriptQueryParameters(
        @NotNull String script,
        @NotNull List<SQLQuery> prompted,
        @NotNull Consumer<SQLScriptContext> setup
    ) throws DBException {
        return fillScriptQueryParameters(script, prompted, null, false, setup);
    }

    @NotNull
    private SQLQuery fillScriptQueryParameters(
        @NotNull String script,
        @NotNull List<SQLQuery> prompted,
        @Nullable SQLScriptContext parentContext,
        boolean useDefaults,
        @NotNull Consumer<SQLScriptContext> setup
    ) throws DBException {
        SQLParserContext context = createParserContext(setDialect("snowflake"), script);
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(context, 0, script.length(), true, false, true);
        SQLQuery query = (SQLQuery) elements.get(0);
        // Same decision as the SQL editor: only unresolved parameters reach the bind dialog
        SQLParametersProvider provider = new SQLParametersProviderBase() {
            @Override
            protected Boolean collectAndAssignVariables(
                @NotNull SQLScriptContext scriptContext,
                @NotNull SQLQuery sqlStatement,
                @NotNull List<SQLQueryParameter> parameters,
                @NotNull Supplier<DBDDataReceiver> dataReceiverSupplier
            ) {
                prompted.add(sqlStatement);
                return true;
            }
        };
        SQLScriptContext scriptContext = new SQLScriptContext(parentContext, () -> null, null, new StringWriter(), provider);
        setup.accept(scriptContext);
        Assertions.assertTrue(scriptContext.fillQueryParameters(query, () -> null, useDefaults));
        return query;
    }

    @Test
    public void parseDoubleCurlyVariables() throws DBException {
        List<String> inputParamNames = List.of("aBc", "PrE#%&@T", "a@c=");
        StringJoiner joiner = new StringJoiner(", ", "select ", " from dual");
        inputParamNames.stream().forEach(p -> joiner.add("{{" + p + "}}"));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("aBc", "PrE#%&@T", "a@c="), actualParamNames);
    }

    @Test
    public void parseVariablesInStrings() throws DBException {
        List<String> inputParamNames = List.of("aBc", "PrET", "ac");
        StringJoiner joiner = new StringJoiner(", ", "select ", " from dual");
        inputParamNames.stream().forEach(p -> joiner.add("'${" + p + "}'"));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("aBc", "PrET", "ac"), actualParamNames);
    }

    @Test
    public void parseDoubleCurlyVariablesInStrings() throws DBException {
        List<String> inputParamNames = List.of("aBc", "PrET", "ac");
        StringJoiner joiner = new StringJoiner(", ", "select ", " from dual");
        inputParamNames.stream().forEach(p -> joiner.add("'{{" + p + "}}'"));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("aBc", "PrET", "ac"), actualParamNames);
    }

    @Test
    public void parseVariablesInComment() throws DBException {
        List<String> inputParamNames = List.of("aBc", "PrET", "ac");
        StringJoiner joiner = new StringJoiner(", ", "-- ", " ");
        inputParamNames.stream().forEach(p -> joiner.add("${" + p + "}"));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("aBc", "PrET", "ac"), actualParamNames);
    }

    @Test
    public void parseDoubleCurlyVariablesInComment() throws DBException {
        List<String> inputParamNames = List.of("aBc", "PrET", "ac");
        StringJoiner joiner = new StringJoiner(", ", "-- ", " ");
        inputParamNames.stream().forEach(p -> joiner.add("{{" + p + "}}"));
        String query = joiner.toString();
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        List<SQLQueryParameter> params = SQLScriptParser.parseParametersAndVariables(context, 0, query.length());
        List<String> actualParamNames = new ArrayList<String>();
        for (SQLQueryParameter sqlQueryParameter : params) {
            actualParamNames.add(sqlQueryParameter.getName());
        }
        Assertions.assertEquals(List.of("aBc", "PrET", "ac"), actualParamNames);
    }

    @Test
    public void parseParameterFromSetCommand() throws DBException {
        List<String> varNames = List.of("aBc", "\"aBc\"", "\"a@c=\"");
        ArrayList<String> expectedCommandsText = new ArrayList<>();
        StringBuilder script = new StringBuilder();
        for (int i = 0; i < varNames.size(); i++) {
            expectedCommandsText.add("@set " + varNames.get(i) + " = 1");
            script.append(expectedCommandsText.get(i)).append("\n");
        }
        SQLParserContext context = createParserContext(setDialect("snowflake"), script.toString());
        assert context.getDataSource() != null;
        List<SQLScriptElement> elements = SQLScriptParser.parseScript(context.getDataSource(), script.toString());
        List<SQLControlCommand> commands = new ArrayList<>();
        List<String> actualCommandsText = new ArrayList<>();
        for (SQLScriptElement sqlScriptElement : elements) {
            if (sqlScriptElement instanceof SQLControlCommand cmd) {
                commands.add(cmd);
                actualCommandsText.add(cmd.getText());
            }
        }
        Assertions.assertEquals(expectedCommandsText, actualCommandsText);
        String text;
        int end;
        for (int i = 0; i < varNames.size(); i++) {
            text = commands.get(i).getParameter();
            end = ScriptParameterRule.tryConsumeParameterName(context.getDialect(), text, 0);
            Assertions.assertEquals(varNames.get(i), text.substring(0, end).trim());
        }
    }


    @Test
    public void parseMultilineParametersFromSetCommand() throws DBException {
        String commandText = """
            @@set myVar=the first line
            and the second line
            works@@""";
        SQLParserContext context = createParserContext(setDialect("snowflake"), commandText);
        assert context.getDataSource() != null;
        List<SQLScriptElement> elements = SQLScriptParser.parseScript(context.getDataSource(), commandText);
        Assertions.assertEquals(1, elements.size());
        SQLScriptElement sqlScriptElement = elements.get(0);
        Assertions.assertTrue(sqlScriptElement instanceof SQLControlCommand);
        SQLControlCommand cmd = (SQLControlCommand) sqlScriptElement;
        Assertions.assertEquals(commandText, cmd.getText());
        int end = ScriptParameterRule.tryConsumeParameterName(context.getDialect(), cmd.getParameter(), 0);
        Assertions.assertEquals("myVar", cmd.getParameter().substring(0, end).trim());
    }


    @Test
    public void nestedProcedureTemporaryTablesStayInOneScriptElement() {
        String sql = """
            CREATE PROCEDURE qa_temps AS BEGIN
                CREATE TEMP TABLE removed (id INT);
                CREATE TEMP TABLE replaced (id INT);
                CREATE TEMP TABLE retained (id INT);
                BEGIN
                    DROP TABLE removed, replaced;
                    CREATE TEMP TABLE replaced (id TEXT);
                END;
                SELECT id FROM removed;
                SELECT id FROM replaced;
                SELECT id FROM retained;
            END;
            """;
        Mockito.when(dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
        SQLParserContext context = createParserContext(BasicSQLDialect.INSTANCE, sql);
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context, 0, sql.length(), false, false, false
        );
        Assertions.assertEquals(1, elements.size());
        for (String name : List.of("removed", "replaced", "retained")) {
            int caret = sql.lastIndexOf("FROM " + name) + "FROM ".length() + 1;
            SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, sql.length(), caret, false, false);
            Assertions.assertNotNull(element);
            Assertions.assertTrue(element.getText().startsWith("CREATE PROCEDURE qa_temps"), name);
            Assertions.assertTrue(element.getText().contains("SELECT id FROM retained"), name);
        }
    }

    private void assertParse(String dialectName, String[] expected) throws DBException {
        String source = Arrays.stream(expected).filter(e -> e != null).collect(Collectors.joining());
        List<String> expectedParts = new ArrayList<>(expected.length);
        for (int i = 0; i < expected.length; i++) {
            if (i + 1 < expected.length && expected[i + 1] == null) {
                expectedParts.add(expected[i].replaceAll("[\\;]+$", ""));
                i++;
            } else {
                expectedParts.add(expected[i]);
            }
        }
        assertParse(dialectName, source, expectedParts.toArray(new String[0]));
    }

    private void assertParse(String dialectName, String query, String[] expected) throws DBException {
        SQLParserContext context = createParserContext(setDialect(dialectName), query);
        int docLen = context.getDocument().getLength();
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(context, 0, docLen, false, false, false);
        for (int index = 0; index < expected.length; index++) {
            Assertions.assertEquals(expected[index], elements.get(index).getText());
        }
        Assertions.assertEquals(expected.length, elements.size());
    }

    private void assertBigQueryStatementSeparation(String statement) throws DBException {
        String sentinel = "SELECT 'sentinel'";
        String script = statement + ";\n" + sentinel + ";";
        SQLParserContext context = createParserContext(setDialect("google_bigquery"), script);
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context,
            0,
            context.getDocument().getLength(),
            false,
            false,
            false
        );
        Assertions.assertEquals(2, elements.size(), statement);
        Assertions.assertEquals(statement, elements.get(0).getText().replaceFirst(";$", ""), statement);
        Assertions.assertEquals(sentinel, elements.get(1).getText(), statement);
    }

    @NotNull
    private SQLParserContext createParameterParserContext(@NotNull String query, boolean anonymousEnabled) throws DBException {
        DBPPreferenceStore preferences = Mockito.mock(DBPPreferenceStore.class);
        Mockito.when(preferences.getBoolean(ModelPreferences.SQL_PARAMETERS_ENABLED)).thenReturn(true);
        Mockito.when(preferences.getBoolean(ModelPreferences.SQL_ANONYMOUS_PARAMETERS_ENABLED)).thenReturn(anonymousEnabled);
        Mockito.when(preferences.getString(ModelPreferences.SQL_NAMED_PARAMETERS_PREFIX)).thenReturn(":");
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferences);
        SQLParserContext context = createParserContext(setDialect("snowflake"), query);
        context.setPreferenceStore(preferences);
        return context;
    }

    private SQLParserContext createParserContext(SQLDialect dialect, String query) {
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, dataSourceContainer.getPreferenceStore());
        SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);
        ruleManager.loadRules(dataSource, false);
        return new SQLParserContext(dataSource, syntaxManager, ruleManager, new Document(query));
    }

    private SQLDialect setDialect(String name) throws DBException {
        SQLDialectMetadataRegistry registry = DBWorkbench.getPlatform().getSQLDialectRegistry();
        SQLDialect dialect = registry.getDialect(name).createInstance();
        try {
            Mockito.when(databaseMetaData.getIdentifierQuoteString()).thenReturn("\"");
        } catch (SQLException e) {
            throw new DBException("Can't initialize identifier quote string for dialect " + name, e);
        }
        ((JDBCSQLDialect) dialect).initDriverSettings(session, dataSource, databaseMetaData);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);

        return dialect;
    }

}
