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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPKeywordType;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCSQLDialect;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLBatchDelimiterElement;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLControlCommand;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialectMetadataRegistry;
import org.jkiss.dbeaver.model.sql.SQLModelPreferences;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.sql.SQLScriptVariableScope;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLBatchDelimiterRule;
import org.jkiss.dbeaver.model.sql.parser.tokens.SQLBatchDelimiterToken;
import org.jkiss.dbeaver.model.sql.parser.tokens.SQLTokenType;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.tracking.SQLScriptVariablesTracker;
import org.jkiss.dbeaver.model.text.parser.TPRule;
import org.jkiss.dbeaver.model.text.parser.TPRuleBasedScanner;
import org.jkiss.dbeaver.model.text.parser.TPRuleProvider;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.jkiss.util.SQLEditorTestUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.stream.Collectors;

public class SQLScriptParserTest extends DBeaverUnitTest {

    public static final String POSTGRESQL_DIALECT_NAME = "postgresql";
    public static final String ORACLE_DIALECT_NAME = "oracle";
    public static final String SQLSERVER_DIALECT_NAME = "sqlserver";

    @Mock
    private JDBCDataSource dataSource;
    @Mock
    private DBPDataSourceContainer dataSourceContainer;
    @Mock
    private DBCExecutionContext executionContext;
    @Mock
    private JDBCSession session;
    @Mock
    private JDBCDatabaseMetaData databaseMetaData;
    @Mock
    private DBPDriver driver;

    @BeforeEach
    public void init() {
        DBPConnectionConfiguration connectionConfiguration = new DBPConnectionConfiguration();
        DBPPreferenceStore preferenceStore = DBWorkbench.getPlatform().getPreferenceStore();
        Mockito.when(dataSource.getContainer()).thenReturn(dataSourceContainer);
        Mockito.lenient().when(dataSourceContainer.getConnectionConfiguration()).thenReturn(connectionConfiguration);
        Mockito.when(dataSourceContainer.getActualConnectionConfiguration()).thenReturn(connectionConfiguration);
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferenceStore);
        Mockito.lenient().when(executionContext.getDataSource()).thenReturn(dataSource);
        Mockito.when(dataSourceContainer.getDriver()).thenReturn(driver);
    }

    @Test
    void lazyScriptKeepsParameterScansWithinEachStatementAcrossBufferBoundary() {
        Mockito.when(dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
        DBPPreferenceStore preferences = Mockito.mock(
            DBPPreferenceStore.class, AdditionalAnswers.delegatesTo(dataSourceContainer.getPreferenceStore())
        );
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferences);
        Mockito.doReturn(true).when(preferences).getBoolean(ModelPreferences.SQL_PARAMETERS_ENABLED);
        String script = "select '" + "x".repeat(8192) + "', :first; select :second";

        try (var reader = new StringReader(script); var queries = SQLScriptParser.parseScriptLazily(dataSource, reader)) {
            SQLQuery first = (SQLQuery) queries.next();
            SQLQuery second = (SQLQuery) queries.next();
            Assertions.assertEquals(1, first.getParameters().size());
            Assertions.assertEquals("first", first.getParameters().getFirst().getName());
            Assertions.assertEquals(1, second.getParameters().size());
            Assertions.assertEquals("second", second.getParameters().getFirst().getName());
            Assertions.assertFalse(queries.hasNext());
        }
    }

    @Test
    void lazyScriptMatchesEagerScriptAcrossBufferBoundaries() throws DBException {
        setDialect(POSTGRESQL_DIALECT_NAME);
        DBPPreferenceStore preferences = Mockito.mock(
            DBPPreferenceStore.class, AdditionalAnswers.delegatesTo(dataSourceContainer.getPreferenceStore())
        );
        Mockito.when(dataSourceContainer.getPreferenceStore()).thenReturn(preferences);
        Mockito.doReturn("SMART").when(preferences).getString(ModelPreferences.SCRIPT_STATEMENT_DELIMITER_BLANK);
        Mockito.doReturn(true).when(preferences).getBoolean(ModelPreferences.SQL_VARIABLES_ENABLED);

        assertLazyScriptMatchesEager("");
        assertLazyScriptMatchesEager("-- only a comment");
        assertLazyScriptMatchesEager(
            "select '" + "α".repeat(9000) + "';\r\n" +
                "select ${value}\r\n\r\nfrom t\r\n\r\nwhere id = 1;\r\n" +
                "select $$a;b$$;\n".repeat(500) +
                "select 3"
        );
    }

    @Test
    void lazyScriptRecognizesBatchDelimiterAtEndOfInput() throws DBException {
        setDialect(SQLSERVER_DIALECT_NAME);
        assertLazyScriptMatchesEager("select 1\r\nGO\r\nselect 2\r\n" + " ".repeat(8200) + "GO");
        assertLazyScriptMatchesEager("select 1; ".repeat(2000) + "select 2 " + " ".repeat(8200) + "GO");
    }

    @Test
    void lazyScriptPreservesDelimiterChangesBetweenStatements() throws DBException {
        setDialect("mysql");
        assertLazyScriptMatchesEager(
            "DELIMITER //\nselect 'a;b'//\nselect 2//\nDELIMITER ;\nselect 3;\nselect 4"
        );
    }

    @Test
    void lazyScriptReusesEvictedBuffersAcrossFullAndShortReads() {
        Mockito.when(dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
        int statementCount = 3000;
        StringBuilder script = new StringBuilder();
        for (int i = 0; i < statementCount; i++) {
            script.append("select ").append(i).append(";\n");
        }
        Set<char[]> buffers = Collections.newSetFromMap(new IdentityHashMap<>());
        try (var reader = new StringReader(script.toString()) {
            private int reads;

            @Override
            public int read(@NotNull char[] buffer, int offset, int length) throws IOException {
                buffers.add(buffer);
                return super.read(buffer, offset, reads++ % 2 == 0 ? length : Math.min(256, length));
            }
        }; var elements = SQLScriptParser.parseScriptLazily(dataSource, reader)) {
            SQLScriptElement first = elements.next();
            for (int i = 1; i < statementCount; i++) {
                Assertions.assertEquals("select " + i, elements.next().getText());
            }
            Assertions.assertFalse(elements.hasNext());
            Assertions.assertEquals("select 0", first.getText());
            Assertions.assertTrue(buffers.size() <= 4, "Allocated " + buffers.size() + " read buffers");
        }
    }

    @Test
    void lazyScriptYieldsBeforeReadingEntireInputAndReportsLateFailure() {
        Mockito.when(dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
        Reader reader = new Reader() {
            private final String prefix = "select 1;\nselect ";
            private boolean read;

            @Override
            public int read(@NotNull char[] buffer, int offset, int length) throws IOException {
                if (read) {
                    throw new IOException("test read failure");
                }
                read = true;
                prefix.getChars(0, prefix.length(), buffer, offset);
                return prefix.length();
            }

            @Override
            public void close() {
            }
        };
        try (var elements = SQLScriptParser.parseScriptLazily(dataSource, reader)) {
            Assertions.assertTrue(elements.hasNext());
            Assertions.assertTrue(elements.hasNext());
            Assertions.assertEquals("select 1", elements.next().getText());
            Assertions.assertThrows(UncheckedIOException.class, elements::hasNext);
        }
    }

    private void assertLazyScriptMatchesEager(@NotNull String script) {
        List<SQLScriptElement> expected = SQLScriptParser.parseScript(dataSource, script);
        try (var reader = new StringReader(script); var actual = SQLScriptParser.parseScriptLazily(dataSource, reader)) {
            for (SQLScriptElement element : expected) {
                Assertions.assertTrue(actual.hasNext());
                SQLScriptElement next = actual.next();
                Assertions.assertEquals(element.getClass(), next.getClass());
                Assertions.assertEquals(element.getText(), next.getText());
                Assertions.assertEquals(element.getOffset(), next.getOffset());
                Assertions.assertEquals(element.getLength(), next.getLength());
                if (element instanceof SQLQuery expectedQuery && next instanceof SQLQuery actualQuery) {
                    var expectedParameters = expectedQuery.getParameters();
                    var actualParameters = actualQuery.getParameters();
                    if (expectedParameters == null) {
                        Assertions.assertNull(actualParameters);
                    } else {
                        Assertions.assertNotNull(actualParameters);
                        Assertions.assertEquals(expectedParameters.size(), actualParameters.size());
                        for (int i = 0; i < expectedParameters.size(); i++) {
                            Assertions.assertEquals(expectedParameters.get(i).getName(), actualParameters.get(i).getName());
                            Assertions.assertEquals(expectedParameters.get(i).getTokenOffset(), actualParameters.get(i).getTokenOffset());
                        }
                    }
                }
            }
            Assertions.assertFalse(actual.hasNext());
            Assertions.assertThrows(NoSuchElementException.class, actual::next);
        }
    }

    @Test
    public void parsePostgresDoubleDollar() throws DBException {
        assertParse(
            POSTGRESQL_DIALECT_NAME,
            "CREATE OR REPLACE FUNCTION fn_TestDelimiter()\n" +
                "RETURNS BOOLEAN AS\n" +
                "$$\n" +
                "BEGIN  \n" +
                "\tINSERT INTO tbl_Students VALUES (1,'Anvesh');\n" +
                "\tRETURN TRUE; \n" +
                "END;\n" +
                "$$\n" +
                "LANGUAGE plpgsql; \n\n" +
                "CREATE FUNCTION sales_tax(subtotal real) RETURNS real AS $$\n" +
                "BEGIN\n" +
                "    RETURN subtotal * 0.06;\n" +
                "END;\n" +
                "$$ LANGUAGE plpgsql;",
            new String[] {
                "CREATE OR REPLACE FUNCTION fn_TestDelimiter()\n" +
                    "RETURNS BOOLEAN AS\n" +
                    "$$\n" +
                    "BEGIN  \n" +
                    "\tINSERT INTO tbl_Students VALUES (1,'Anvesh');\n" +
                    "\tRETURN TRUE; \n" +
                    "END;\n" +
                    "$$\n" +
                    "LANGUAGE plpgsql",
                "CREATE FUNCTION sales_tax(subtotal real) RETURNS real AS $$\n" +
                    "BEGIN\n" +
                    "    RETURN subtotal * 0.06;\n" +
                    "END;\n" +
                    "$$ LANGUAGE plpgsql",
            }
        );
    }

    @Test
    public void parseOracleDeclareBlock() throws DBException {
        assertParse(
            ORACLE_DIALECT_NAME,
            "DECLARE\n" +
                "BEGIN\n" +
                "    NULL;\n" +
                "END;\n" +

                "DECLARE\n" +
                "    text VARCHAR(10);\n" +
                "    PROCEDURE greet(text IN VARCHAR2)\n" +
                "    IS\n" +
                "    BEGIN\n" +
                "        dbms_output.put_line(text);\n" +
                "    END;\n" +
                "BEGIN\n" +
                "    text := 'hello';\n" +
                "    greet(text);\n" +
                "END;\n" +

                "DECLARE\n" +
                "    text VARCHAR(10);\n" +
                "    PROCEDURE greet(text IN VARCHAR2)\n" +
                "    IS\n" +
                "    BEGIN\n" +
                "        dbms_output.put_line(text);\n" +
                "    END;\n" +
                "BEGIN\n" +
                "    DECLARE\n" +
                "    BEGIN\n" +
                "        text := 'hello';\n" +
                "        greet(text);\n" +
                "    END;\n" +
                "END;\n" +

                "DECLARE\n" +
                "    TYPE EmpRecTyp IS RECORD (\n" +
                "        emp_id     NUMBER(6),\n" +
                "        emp_sal    NUMBER(8,2)\n" +
                "    );\n" +
                "    PROCEDURE raise_salary (emp_info EmpRecTyp) IS\n" +
                "    BEGIN\n" +
                "        UPDATE employees SET salary = salary + salary * 0.10\n" +
                "        WHERE employee_id = emp_info.emp_id;\n" +
                "    END raise_salary;\n" +
                "BEGIN\n" +
                "    NULL;\n" +
                "END;\n" +

                "DECLARE\n" +
                "  TYPE rec1_t IS RECORD (field1 VARCHAR2(16), field2 NUMBER, field3 DATE);\n" +
                "  TYPE rec2_t IS RECORD (id INTEGER NOT NULL := -1, \n" +
                "  name VARCHAR2(64) NOT NULL := '[anonymous]');\n" +
                "  rec1 rec1_t;\n" +
                "  rec2 rec2_t;\n" +
                "  rec3 employees%ROWTYPE;\n" +
                "  TYPE rec4_t IS RECORD (first_name employees.first_name%TYPE, \n" +
                "                         last_name employees.last_name%TYPE, \n" +
                "                         rating NUMBER);\n" +
                "  rec4 rec4_t;\n" +
                "BEGIN\n" +
                "  rec1.field1 := 'Yesterday';\n" +
                "  rec1.field2 := 65;\n" +
                "  rec1.field3 := TRUNC(SYSDATE-1);\n" +
                "  DBMS_OUTPUT.PUT_LINE(rec2.name);\n" +
                "END;\n" +

                "DECLARE\n" +
                "    test_v NUMBER:=0;\n" +
                "    FUNCTION test_f(value_in_v IN number)\n" +
                "    RETURN\n" +
                "        varchar2\n" +
                "    IS\n" +
                "        value_char_out VARCHAR2(10);\n" +
                "    BEGIN\n" +
                "        SELECT to_char(value_in_v) INTO value_char_out FROM dual;\n" +
                "        RETURN value_char_out;\n" +
                "    END; \n" +
                "BEGIN\n" +
                "    dbms_output.put_line('Start');\n" +
                "    dbms_output.put_line(test_v||chr(9)||test_f(test_v));\n" +
                "    dbms_output.put_line('End');\n" +
                "END;\n" +

                "DECLARE\n" +
                "    i int;\n" +
                "BEGIN\n" +
                "    i := 0;\n" +
                "    IF i < 5 THEN\n" +
                "        i := i + 1;\n" +
                "        DBMS_OUTPUT.PUT_LINE ('This is: '||i);\n" +
                "    END IF;\n" +
                "END;\n" +

                "CREATE TRIGGER TRI_CODE_SYSTEM\n" +
                "BEFORE INSERT ON CODE_SYSTEM\n" +
                "REFERENCING NEW AS NEWROW FOR EACH ROW\n" +
                "BEGIN ATOMIC\n" +
                "IF TRUE THEN\n" +
                "SIGNAL SQLSTATE '45000';\n" +
                "END IF;\n" +
                "END;\n" +

                "CREATE OR REPLACE PACKAGE MIG2 AUTHID CURRENT_USER AS\n" +
                "    PROCEDURE LOG(SEVERITY VARCHAR2, MSG CLOB);\n" +
                "END;" +

                "CREATE OR REPLACE PACKAGE emp_mgmt AS \n" +
                "    FUNCTION hire (last_name VARCHAR2, job_id VARCHAR2, \n" +
                "        manager_id NUMBER, salary NUMBER, \n" +
                "        commission_pct NUMBER, department_id NUMBER) \n" +
                "        RETURN NUMBER; \n" +
                "    FUNCTION create_dept(department_id NUMBER, location_id NUMBER) \n" +
                "        RETURN NUMBER; \n" +
                "    PROCEDURE remove_emp(employee_id NUMBER) IS BEGIN NULL; END;\n" +
                "    PROCEDURE remove_dept(department_id NUMBER) IS BEGIN NULL; END;\n" +
                "    PROCEDURE increase_sal(employee_id NUMBER, salary_incr NUMBER) IS BEGIN NULL; END;\n" +
                "    PROCEDURE increase_comm(employee_id NUMBER, comm_incr NUMBER) IS BEGIN NULL; END;\n" +
                "    no_comm EXCEPTION; \n" +
                "    no_sal EXCEPTION; \n" +
                "END emp_mgmt;",
            new String[] {
                "DECLARE\n" +
                    "BEGIN\n" +
                    "    NULL;\n" +
                    "END;",

                "DECLARE\n" +
                    "    text VARCHAR(10);\n" +
                    "    PROCEDURE greet(text IN VARCHAR2)\n" +
                    "    IS\n" +
                    "    BEGIN\n" +
                    "        dbms_output.put_line(text);\n" +
                    "    END;\n" +
                    "BEGIN\n" +
                    "    text := 'hello';\n" +
                    "    greet(text);\n" +
                    "END;",

                "DECLARE\n" +
                    "    text VARCHAR(10);\n" +
                    "    PROCEDURE greet(text IN VARCHAR2)\n" +
                    "    IS\n" +
                    "    BEGIN\n" +
                    "        dbms_output.put_line(text);\n" +
                    "    END;\n" +
                    "BEGIN\n" +
                    "    DECLARE\n" +
                    "    BEGIN\n" +
                    "        text := 'hello';\n" +
                    "        greet(text);\n" +
                    "    END;\n" +
                    "END;",

                "DECLARE\n" +
                    "    TYPE EmpRecTyp IS RECORD (\n" +
                    "        emp_id     NUMBER(6),\n" +
                    "        emp_sal    NUMBER(8,2)\n" +
                    "    );\n" +
                    "    PROCEDURE raise_salary (emp_info EmpRecTyp) IS\n" +
                    "    BEGIN\n" +
                    "        UPDATE employees SET salary = salary + salary * 0.10\n" +
                    "        WHERE employee_id = emp_info.emp_id;\n" +
                    "    END raise_salary;\n" +
                    "BEGIN\n" +
                    "    NULL;\n" +
                    "END;",

                "DECLARE\n" +
                    "  TYPE rec1_t IS RECORD (field1 VARCHAR2(16), field2 NUMBER, field3 DATE);\n" +
                    "  TYPE rec2_t IS RECORD (id INTEGER NOT NULL := -1, \n" +
                    "  name VARCHAR2(64) NOT NULL := '[anonymous]');\n" +
                    "  rec1 rec1_t;\n" +
                    "  rec2 rec2_t;\n" +
                    "  rec3 employees%ROWTYPE;\n" +
                    "  TYPE rec4_t IS RECORD (first_name employees.first_name%TYPE, \n" +
                    "                         last_name employees.last_name%TYPE, \n" +
                    "                         rating NUMBER);\n" +
                    "  rec4 rec4_t;\n" +
                    "BEGIN\n" +
                    "  rec1.field1 := 'Yesterday';\n" +
                    "  rec1.field2 := 65;\n" +
                    "  rec1.field3 := TRUNC(SYSDATE-1);\n" +
                    "  DBMS_OUTPUT.PUT_LINE(rec2.name);\n" +
                    "END;",

                "DECLARE\n" +
                    "    test_v NUMBER:=0;\n" +
                    "    FUNCTION test_f(value_in_v IN number)\n" +
                    "    RETURN\n" +
                    "        varchar2\n" +
                    "    IS\n" +
                    "        value_char_out VARCHAR2(10);\n" +
                    "    BEGIN\n" +
                    "        SELECT to_char(value_in_v) INTO value_char_out FROM dual;\n" +
                    "        RETURN value_char_out;\n" +
                    "    END; \n" +
                    "BEGIN\n" +
                    "    dbms_output.put_line('Start');\n" +
                    "    dbms_output.put_line(test_v||chr(9)||test_f(test_v));\n" +
                    "    dbms_output.put_line('End');\n" +
                    "END;",

                "DECLARE\n" +
                    "    i int;\n" +
                    "BEGIN\n" +
                    "    i := 0;\n" +
                    "    IF i < 5 THEN\n" +
                    "        i := i + 1;\n" +
                    "        DBMS_OUTPUT.PUT_LINE ('This is: '||i);\n" +
                    "    END IF;\n" +
                    "END;",

                "CREATE TRIGGER TRI_CODE_SYSTEM\n" +
                    "BEFORE INSERT ON CODE_SYSTEM\n" +
                    "REFERENCING NEW AS NEWROW FOR EACH ROW\n" +
                    "BEGIN ATOMIC\n" +
                    "IF TRUE THEN\n" +
                    "SIGNAL SQLSTATE '45000';\n" +
                    "END IF;\n" +
                    "END;",

                "CREATE OR REPLACE PACKAGE MIG2 AUTHID CURRENT_USER AS\n" +
                    "    PROCEDURE LOG(SEVERITY VARCHAR2, MSG CLOB);\n" +
                    "END;",

                "CREATE OR REPLACE PACKAGE emp_mgmt AS \n" +
                    "    FUNCTION hire (last_name VARCHAR2, job_id VARCHAR2, \n" +
                    "        manager_id NUMBER, salary NUMBER, \n" +
                    "        commission_pct NUMBER, department_id NUMBER) \n" +
                    "        RETURN NUMBER; \n" +
                    "    FUNCTION create_dept(department_id NUMBER, location_id NUMBER) \n" +
                    "        RETURN NUMBER; \n" +
                    "    PROCEDURE remove_emp(employee_id NUMBER) IS BEGIN NULL; END;\n" +
                    "    PROCEDURE remove_dept(department_id NUMBER) IS BEGIN NULL; END;\n" +
                    "    PROCEDURE increase_sal(employee_id NUMBER, salary_incr NUMBER) IS BEGIN NULL; END;\n" +
                    "    PROCEDURE increase_comm(employee_id NUMBER, comm_incr NUMBER) IS BEGIN NULL; END;\n" +
                    "    no_comm EXCEPTION; \n" +
                    "    no_sal EXCEPTION; \n" +
                    "END emp_mgmt;"
            }
        );
    }

    @Test
    public void parseOracleWithBlock() throws DBException {
        String[] withStatements = new String[] {
            "WITH dept_count AS (\n" +
                "  SELECT deptno, COUNT(*) AS dept_count\n" +
                "    FROM emp\n" +
                "   GROUP BY deptno)\n" +
                "SELECT e.ename AS employee_name,\n" +
                "       dc.dept_count AS emp_dept_count\n" +
                "  FROM emp e\n" +
                "  JOIN dept_count dc ON e.deptno = dc.deptno;",
            null,
            "WITH\n" +
                "  dept_costs AS (\n" +
                "    SELECT dname, SUM(sal) dept_total\n" +
                "      FROM   emp e, dept d\n" +
                "     WHERE  e.deptno = d.deptno\n" +
                "     GROUP BY dname\n" +
                "\t ),\n" +
                "  avg_cost AS (\n" +
                "    SELECT SUM(dept_total)/COUNT(*) avg\n" +
                "      FROM dept_costs\n" +
                "\t  )\n" +
                "SELECT *\n" +
                "  FROM dept_costs\n" +
                " WHERE  dept_total > (SELECT avg FROM avg_cost)\n" +
                " ORDER BY dname;",
            null,
            "WITH\n" +
                "  FUNCTION with_function(p_id IN NUMBER) RETURN NUMBER IS\n" +
                "  BEGIN\n" +
                "    RETURN p_id;\n" +
                "  END;\n" +
                "  FUNCTION with_function2(p_id IN NUMBER) RETURN NUMBER IS\n" +
                "  BEGIN\n" +
                "    RETURN p_id;\n" +
                "  END;\n" +
                "SELECT with_function(id)\n" +
                "  FROM   t1\n" +
                " WHERE  rownum = 1;",
            null,
            "WITH\n" +
                "  PROCEDURE with_procedure(p_id IN NUMBER) IS\n" +
                "  BEGIN\n" +
                "    DBMS_OUTPUT.put_line('p_id=' || p_id);\n" +
                "  END;\n" +
                "SELECT id\n" +
                "  FROM   t1\n" +
                " WHERE  rownum = 1;",
            null,
        };
        assertParse(ORACLE_DIALECT_NAME, withStatements);
    }

    @Test
    public void parseOraclePackageBodyBlock() throws DBException {
        String[] packageBodyStatements = new String[] {
            "CREATE OR REPLACE NONEDITIONABLE PACKAGE BODY order_mgmt\n" +
                "AS\n" +
                "  -- get net value of a order\n" +
                "  FUNCTION get_net_value(\n" +
                "      p_order_id NUMBER)\n" +
                "    RETURN NUMBER\n" +
                "  IS\n" +
                "    ln_net_value NUMBER \n" +
                "  BEGIN\n" +
                "    SELECT\n" +
                "      SUM(unit_price * quantity)\n" +
                "    INTO\n" +
                "      ln_net_value\n" +
                "    FROM\n" +
                "      order_items\n" +
                "    WHERE\n" +
                "      order_id = p_order_id;\n" +
                "\n" +
                "    RETURN p_order_id;\n" +
                "\n" +
                "  EXCEPTION\n" +
                "  WHEN no_data_found THEN\n" +
                "    DBMS_OUTPUT.PUT_LINE( SQLERRM );\n" +
                "  END get_net_value;\n" +
                "\n" +
                "-- Get net value by customer\n" +
                "  FUNCTION get_net_value_by_customer(\n" +
                "      p_customer_id NUMBER,\n" +
                "      p_year        NUMBER)\n" +
                "    RETURN NUMBER\n" +
                "  IS\n" +
                "    ln_net_value NUMBER \n" +
                "  BEGIN\n" +
                "    SELECT\n" +
                "      SUM(quantity * unit_price)\n" +
                "    INTO\n" +
                "      ln_net_value\n" +
                "    FROM\n" +
                "      order_items\n" +
                "    INNER JOIN orders USING (order_id)\n" +
                "    WHERE\n" +
                "      extract(YEAR FROM order_date) = p_year\n" +
                "    AND customer_id                 = p_customer_id\n" +
                "    AND status                      = gc_shipped_status;\n" +
                "    RETURN ln_net_value;\n" +
                "  EXCEPTION\n" +
                "  WHEN no_data_found THEN\n" +
                "    DBMS_OUTPUT.PUT_LINE( SQLERRM );\n" +
                "  END get_net_value_by_customer;\n" +
                "\n" +
                "END order_mgmt;",

            "CREATE OR REPLACE EDITIONABLE PACKAGE BODY synchronize_my_data \n" +
                "IS\n" +
                "  PROCEDURE synchronize_data(p_run_date IN date) IS\n" +
                "      PROCEDURE process_deletes(p_run_date IN date) IS\n" +
                "      BEGIN\n" +
                "          dbms_output.put_line('Run Date: ' || to_char(p_run_date, 'MM/DD/YYYY'));      \n" +
                "      END;\n" +
                "  BEGIN\n" +
                "    process_deletes(p_run_date);\n" +
                "  END;\n" +
                "\n" +
                "END;",

            "CREATE OR REPLACE PACKAGE BODY synchronize_my_data \n" +
                "IS\n" +
                "  PROCEDURE process_deletes(p_run_date IN date) \n" +
                "  IS\n" +
                "  BEGIN\n" +
                "      dbms_output.put_line('Run Date: ' || to_char(p_run_date, 'MM/DD/YYYY'));      \n" +
                "  END process_deletes;\n" +
                "\n" +
                "  PROCEDURE synchronize_data(p_run_date IN date) \n" +
                "  IS\n" +
                "  BEGIN\n" +
                "    process_deletes(p_run_date);\n" +
                "  END synchronize_data;\n" +
                "\n" +
                "END synchronize_my_data;"

        };
        assertParse(ORACLE_DIALECT_NAME, packageBodyStatements);
    }

    /**
     * Issue 37925
     */
    @Test
    public void parseOracleProcedureFunctionAs() throws DBException {
        String[] statements = new String[] {
            "CREATE OR REPLACE FUNCTION TEST_1.FUNC_1 \n" +
                "RETURN NUMBER IS \n" +
                "n NUMBER := 0;\n" +
                "BEGIN\n" +
                "SELECT 1 INTO n from dual;\n" +
                "RETURN n;\n" +
                "END;",

            "CREATE OR REPLACE PROCEDURE my_procedure (\n" +
                "    p_id IN NUMBER\n" +
                ")\n" +
                "AS\n" +
                "    v_name VARCHAR2(100) DEFAULT 'Unknown';\n" +
                "BEGIN\n" +
                "    SELECT name INTO v_name\n" +
                "    FROM employees\n" +
                "    WHERE  employee_id = p_id;\n" +
                "\n" +
                "    DBMS_OUTPUT.PUT_LINE('Employee Name: ' || v_name);\n" +
                "END;"
        };
        assertParse(ORACLE_DIALECT_NAME, statements);
    }

    /**
     * Issue 40779.
     * CREATE VIEW with trailing CASE...END must not retain the
     * statement delimiter — Oracle JDBC rejects ';' with ORA-00911.
     */
    @Test
    public void parseOracleCreateViewWithCaseEnd() throws DBException {
        String query =
            "CREATE OR REPLACE view VM_TEST as(\n" +
                "\tSELECT C,Q\n" +
                "\tFROM (\n" +
                "\t\tSELECT 1 AS C,0 AS Q FROM dual\n" +
                "\t) A WHERE CASE WHEN C = 1 THEN Q ELSE 1 END <> 0\n" +
                ");";
        SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), query);
        // scriptMode=true matches editor behaviour (Execute SQL Script).
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context, 0, context.getDocument().getLength(), true, false, false);
        String text = elements.getFirst().getText();
        Assertions.assertEquals(
            "CREATE OR REPLACE view VM_TEST as(\n" +
                "\tSELECT C,Q\n" +
                "\tFROM (\n" +
                "\t\tSELECT 1 AS C,0 AS Q FROM dual\n" +
                "\t) A WHERE CASE WHEN C = 1 THEN Q ELSE 1 END <> 0\n" +
                ")",
            text
        );
    }

    /**
     * Issue 43435.
     * CASE inside a DECLARE section is an expression, not the executable BEGIN.
     * Ctrl+Enter must keep the anonymous block together through its final END.
     */
    @Test
    public void parseOracleDeclareCaseDoesNotEndAtCursorSemicolon() throws DBException {
        String cursorBlock =
            "DECLARE\n" +
                "    CURSOR c_test IS\n" +
                "        SELECT CASE WHEN 1 = 1 THEN 'Y' ELSE 'N' END AS x\n" +
                "        FROM DUAL;\n" +
                "    l_x VARCHAR2(1);\n" +
                "BEGIN\n" +
                "    OPEN c_test;\n" +
                "    FETCH c_test INTO l_x;\n" +
                "    CLOSE c_test;\n" +
                "    dbms_output.put_line(l_x);\n" +
                "END;";
        String assignmentBlock =
            "DECLARE\n" +
                "    l_x VARCHAR2(1) := CASE WHEN 1 = 1 THEN 'Y' ELSE 'N' END;\n" +
                "BEGIN\n" +
                "    dbms_output.put_line(l_x);\n" +
                "END;";
        assertParse(ORACLE_DIALECT_NAME, new String[] {
            cursorBlock,
            "SELECT 1 FROM DUAL;",
            null,
        });
        assertParse(ORACLE_DIALECT_NAME, new String[] {
            assignmentBlock,
            "SELECT 1 FROM DUAL;",
            null,
        });

        String script = cursorBlock + "SELECT 1 FROM DUAL;";
        SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), script);
        SQLScriptElement element = SQLScriptParser.extractQueryAtPos(context, script.indexOf("OPEN c_test"), false);
        Assertions.assertNotNull(element);
        Assertions.assertEquals(cursorBlock.trim(), element.getText().trim());
        Assertions.assertFalse(element.getText().contains("SELECT 1"));
    }

    @Test
    public void parseNonProceduralDeclareCursorWithCaseSplitsStatements() throws DBException {
        SQLDialect dialect = new BasicSQLDialect() {
            @Override
            public String[][] getBlockBoundStrings() {
                return new String[][] {
                    {SQLConstants.BLOCK_BEGIN, SQLConstants.BLOCK_END},
                    {SQLConstants.KEYWORD_CASE, SQLConstants.BLOCK_END},
                    {"LOOP", SQLConstants.BLOCK_END + " LOOP"}
                };
            }

            @Override
            public String[] getBlockHeaderStrings() {
                return new String[] {SQLConstants.KEYWORD_DECLARE};
            }
        };
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        String script = "DECLARE c CURSOR FOR SELECT CASE WHEN 1=1 THEN 1 ELSE 0 END; SELECT 2;";
        SQLParserContext context = createParserContext(dialect, script);
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context,
            0,
            script.length(),
            false,
            false,
            false
        );
        Assertions.assertEquals(2, elements.size());
        Assertions.assertEquals("DECLARE c CURSOR FOR SELECT CASE WHEN 1=1 THEN 1 ELSE 0 END", elements.get(0).getText().trim());
        Assertions.assertEquals("SELECT 2", elements.get(1).getText().trim());
    }

    @Test
    public void parseCurrentControlCommandsCursorHead() throws DBException {
        String query = """
            @set col1 = '1'
            @set col2 = '2'
            @set col3 = '3'
            @set col4 = '4'
            @set col5 = '5'<-|
            
            SELECT 'test1' FROM dual;
            
            SELECT 'test2' FROM dual;
            """;
        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);

        SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), modifiedQuery);
        SQLScriptElement element = SQLScriptParser.parseQuery(
            context, 0, modifiedQuery.length(), positions[0], false, false
        );
        Assertions.assertEquals("@set col5 = '5'", element.getText());
    }

    @Test
    public void parseCurrentControlCommandsCursorTail() throws DBException {
        String query = """
            @set col1 = '1'<-|
            @set col2 = '2'
            @set col3 = '3'
            @set col4 = '4'
            @set col5 = '5'
            
            SELECT 'test1' FROM dual;
            
            SELECT 'test2' FROM dual;
            """;
        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);
        SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), modifiedQuery);
        SQLScriptElement element = SQLScriptParser.parseQuery(
            context, 0, modifiedQuery.length(), positions[0], false, false
        );
        Assertions.assertEquals("@set col1 = '1'", element.getText());
    }

    @Test
    public void parseMultilineCommandFromCursorPosition() throws DBException {
        String query = """
            <-|@@set<-| var1<-| = 'I have a<-| long text for
            mul<-|tiple<-| lines'@@
            
            SELEC<-|T var1 FROM dual;""";
        String expected = """
            @@set var1 = 'I have a long text for
            multiple lines'@@""";
        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);
        SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), modifiedQuery);
        for (var pos : positions) {
            SQLScriptElement element = SQLScriptParser.parseQuery(
                context, 0, modifiedQuery.length(), pos, false, false
            );
            Assertions.assertEquals(expected, element.getText());
        }
    }

    @Test
    public void parseOracleQStringRule() throws DBException {
        final List<String> qstrings = List.of(
            "q'[What's a quote among friends?]';",
            "q'!What's a quote among friends?!';",
            "q'(That's a really funny 'joke'.)';",
            "q'#That's a really funny 'joke'.#';",
            "q''All the king's horses'';",
            "q'>All the king's horses>';",
            "q'['Hello,' said the child, who didn't like goodbyes.]';",
            "q'{'Hello,' said the child, who didn't like goodbyes.}';",
            "Q'('Hello,' said the child, who didn't like goodbyes.)';",
            "q'<'Hello,' said the child, who didn't like goodbyes.>';"
        );

        for (String qstring : qstrings) {
            SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), qstring);
            TPRuleBasedScanner scanner = context.getScanner();
            scanner.setRange(context.getDocument(), 0, qstring.length());
            Assertions.assertEquals(SQLTokenType.T_STRING, scanner.nextToken().getData());
            Assertions.assertEquals(qstring.length() - 1, scanner.getTokenLength());
            scanner.nextToken();
        }
        final List<String> badQstrings = List.of(
            "q'(That''s a really funny ''joke''.(';",
            "q'#That's a really funny 'joke'.$';",
            "q'>All the king's horses<';",
            "q'<All the king's horses<';",
            "q'<All the king's horses<;",
            "q'<All the king's horses>;'",
            "q'abcd'"
        );

        for (String badQstring : badQstrings) {
            SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), badQstring);
            TPRuleBasedScanner scanner = context.getScanner();
            scanner.setRange(context.getDocument(), 0, badQstring.length());
            Assertions.assertNotEquals(SQLTokenType.T_STRING, scanner.nextToken().getData());
            Assertions.assertNotEquals(badQstring.length() - 1, scanner.getTokenLength());
        }
    }

    /**
     * Check that QStringRule doesn't interfere in this case
     * See #19319
     */
    @Test
    public void parseOracleNamedByQTable() throws DBException {
        String query = "select * from q;";
        SQLParserContext context = createParserContext(setDialect(ORACLE_DIALECT_NAME), query);
        TPRuleBasedScanner scanner = context.getScanner();
        scanner.setRange(context.getDocument(), 14, query.length());
        Assertions.assertEquals(SQLTokenType.T_OTHER, scanner.nextToken().getData());
        Assertions.assertEquals(1, scanner.getTokenLength());

        Assertions.assertEquals(SQLTokenType.T_DELIMITER, scanner.nextToken().getData());
        Assertions.assertEquals(1, scanner.getTokenLength());
    }

    @Test
    public void parseBeginTransaction() throws DBException {
        String[] dialects = new String[] {POSTGRESQL_DIALECT_NAME, SQLSERVER_DIALECT_NAME};
        for (String dialect : dialects) {
            assertParse(
                dialect,
                "begin transaction;\nselect 1 from dual;",
                new String[] {"begin transaction", "select 1 from dual"}
            );
        }
    }

    @Test
    public void parseFromCursorPositionBeginTransaction() throws DBException {
        String[] dialects = new String[] {POSTGRESQL_DIALECT_NAME, SQLSERVER_DIALECT_NAME};
        String query = """
            begi<-|n transaction;<-|
            select 1 from dual;
            """;
        SQLScriptElement element;
        SQLParserContext context;

        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);

        for (var entry : modifiedQueryAndPositions.entrySet()) {
            String modifiedQuery = entry.getKey();
            int[] positions = entry.getValue();

            for (String dialect : dialects) {
                context = createParserContext(setDialect(dialect), modifiedQuery);
                for (int pos : positions) {
                    element = SQLScriptParser.parseQuery(
                        context, 0, modifiedQuery.length(), pos, false, false
                    );
                    Assertions.assertEquals("begin transaction", element.getText());
                }
            }
        }
    }

    /**
     * Issue 34731
     */
    @Test
    public void parseFromCursorPositionSmartModeNoDelimiterAndSpaceInside() throws DBException {
        String[] dialects = new String[] {POSTGRESQL_DIALECT_NAME};
        String query = """
            select *\s
            from (values(<-|random())
                   \s
                ) as s(v)
            wh<-|ere s.v is not null
            """;

        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);

        SQLScriptElement element;
        SQLParserContext context;
        for (String dialect : dialects) {
            context = createParserContext(setDialect(dialect), modifiedQuery);
            for (int pos : positions) {
                element = SQLScriptParser.parseQuery(context, 0, modifiedQuery.length(), pos, false, false);
                Assertions.assertEquals(modifiedQuery, element.getText());
            }
        }
    }

    /**
     * Issue 34815
     */
    @Test
    public void parseFromCursorPositionSmartModeShowStatement() throws DBException {
        String[] queriesWithMarkers = {
            """
                sel<-|ect *
                fro<-|m film_actor<-|

                sho<-|w search_path;<-|
                """,
            """
                sel<-|ect *
                fro<-|m film_actor;<-|
                sho<-|w search_path;<-|
                """
        };

        SQLScriptElement element;
        SQLParserContext context;

        for (String queryWithMarkers : queriesWithMarkers) {
            Map<String, int[]> modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(queryWithMarkers);
            String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
            int[] positions = modifiedQueryAndPositions.get(modifiedQuery);

            context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), modifiedQuery);

            for (int pos : positions) {
                if (pos >= modifiedQuery.length()) {
                    continue;
                }
                element = SQLScriptParser.parseQuery(context, 0, modifiedQuery.length(), pos, false, false);

                if (pos < modifiedQuery.indexOf("show search_path")) {
                    Assertions.assertEquals(
                        """
                            select *
                            from film_actor""", element.getText()
                    );
                } else {
                    Assertions.assertEquals("show search_path", element.getText());
                }
            }
        }
    }

    /**
     * Issue 26416
     */
    @Test
    public void parseFromCursorPositionDelimitersAndMultilineComments() throws DBException {
        String query = """
            sel<-|ect 10 ; -- Comments
            selec<-|t 10 ; /* Comments */
            """;

        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);

        SQLParserContext context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), modifiedQuery);
        SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, modifiedQuery.length(), positions[0], false, false);
        Assertions.assertEquals("select 10 ", element.getText());

        element = SQLScriptParser.parseQuery(context, 0, modifiedQuery.length(), positions[1], false, false);
        Assertions.assertEquals("-- Comments\nselect 10 ", element.getText());
    }

    /**
     * Issue 22489
     */
    @Test
    public void parseFromCursorPositionUpdateWithWhereAndBlankLineInBetween() throws DBException {
        String query = """
            UPDATE o<-|rders
            SET is_<-|deleted = true
            
            WHERE id in (1,23)
            """;
        var modifiedQueryAndPositions = SQLEditorTestUtil.getCursorPositions(query);
        String modifiedQuery = modifiedQueryAndPositions.keySet().iterator().next();
        int[] positions = modifiedQueryAndPositions.get(modifiedQuery);
        SQLScriptElement element;
        SQLParserContext context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), modifiedQuery);
        if (!context.getSyntaxManager().getStatementDelimiterMode().useSmart) {

            for (int pos : positions) {
                element = SQLScriptParser.parseQuery(
                    context, 0, modifiedQuery.length(), pos, false, false
                );
                Assertions.assertEquals(
                    """
                        UPDATE orders
                        SET is_deleted = true""", element.getText()
                );
            }
        }
    }

    /**
     * Issue 26843
     */
    @Test
    public void parseFromCursorPositionSelectWithWhereAndDelimiterBeforeSecondCondition() throws DBException {
        String query = """
            SELECT *
            FROM foo
            WHERE 1=1;
            
            AND bar=1
            """;
        SQLParserContext context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), query);
        SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 8, false, false);
        Assertions.assertEquals(
            """
                SELECT *
                FROM foo
                WHERE 1=1""", element.getText()
        );
    }

    @Test
    public void parsedQueryKeepsFirstKeywordForCheapSafetyChecks() throws DBException {
        String script = """
            -- leading comment
            INSERT INTO test_table VALUES (1);

            SELECT 1;

            WITH selected AS (SELECT 1) SELECT * FROM selected;
            """;
        SQLParserContext context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), script);
        List<SQLQuery> queries = SQLScriptParser.extractScriptQueries(
            context,
            0,
            context.getDocument().getLength(),
            true,
            false,
            false
        ).stream()
            .filter(SQLQuery.class::isInstance)
            .map(SQLQuery.class::cast)
            .toList();

        Assertions.assertEquals(3, queries.size());
        Assertions.assertEquals("INSERT", queries.get(0).getFirstKeyword());
        Assertions.assertFalse(queries.get(0).mayBeDDLStatement());
        Assertions.assertFalse(queries.get(0).isDropDangerous());
        Assertions.assertFalse(queries.get(0).isDeleteUpdateDangerous());

        Assertions.assertEquals("SELECT", queries.get(1).getFirstKeyword());
        Assertions.assertFalse(queries.get(1).mayBeDDLStatement());

        Assertions.assertEquals("WITH", queries.get(2).getFirstKeyword());
        Assertions.assertTrue(queries.get(2).mayBeDDLStatement());
    }

    @Test
    public void parsedWithDeleteKeepsWithKeywordAndStaysDangerous() throws DBException {
        String script = """
            WITH deleted AS (SELECT id FROM test_table)
            DELETE FROM other_table;
            """;
        SQLParserContext context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), script);
        List<SQLQuery> queries = SQLScriptParser.extractScriptQueries(
            context,
            0,
            context.getDocument().getLength(),
            true,
            false,
            false
        ).stream()
            .filter(SQLQuery.class::isInstance)
            .map(SQLQuery.class::cast)
            .toList();

        Assertions.assertEquals(1, queries.size());
        Assertions.assertEquals("WITH", queries.get(0).getFirstKeyword());
        Assertions.assertTrue(queries.get(0).mayBeDDLStatement());
        Assertions.assertTrue(queries.get(0).isDeleteUpdateDangerous());
    }

    @Test
    public void smartModeExtendedQueryKeepsFirstKeyword() throws DBException {
        String query = """
            select *

            from test_table
            where id = 1
            """;

        SQLParserContext context = createParserContext(setDialect(POSTGRESQL_DIALECT_NAME), query);
        context.getSyntaxManager().setStatementDelimiterMode(ModelPreferences.SQLScriptStatementDelimiterMode.SMART);
        SQLScriptElement element = SQLScriptParser.parseQuery(context, 0, query.length(), 0, false, false);

        Assertions.assertInstanceOf(SQLQuery.class, element);
        Assertions.assertEquals("SELECT", ((SQLQuery) element).getFirstKeyword());
    }

    @Test
    public void extractSqlServerBatchDelimiterAfterTerminatedStatement() throws DBException {
        String script = "select 1;\n  GO\nselect 2\nGO -- final batch";
        List<SQLQuery> queries = extractWithBatchSeparators(script);

        Assertions.assertEquals(
            List.of("select 1", "select 2"), queries.stream()
                .map(element -> element.getText().trim())
                .toList()
        );
    }

    @Test
    public void extractStandaloneSqlServerBatchDelimitersInStructuralMode() throws DBException {
        String script = "select 1;\nGO 2\nselect 2;\nGO";
        SQLDialect dialect = setDialect(SQLSERVER_DIALECT_NAME);
        SQLParserContext context = createParserContext(dialect, script);

        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context,
            0,
            script.length(),
            false,
            false,
            false,
            true
        );

        Assertions.assertEquals(4, elements.size());
        Assertions.assertInstanceOf(SQLQuery.class, elements.get(0));
        Assertions.assertInstanceOf(SQLBatchDelimiterElement.class, elements.get(1));
        Assertions.assertInstanceOf(SQLQuery.class, elements.get(2));
        Assertions.assertInstanceOf(SQLBatchDelimiterElement.class, elements.get(3));
        Assertions.assertEquals("GO 2", elements.get(1).getText());
        Assertions.assertEquals(script.indexOf("GO"), elements.get(1).getOffset());
        Assertions.assertEquals(script.lastIndexOf("GO"), elements.get(3).getOffset());

        Assertions.assertEquals(2, extractWithBatchSeparators(script).size());
    }

    @Test
    public void standaloneSqlServerBatchDelimiterBoundsVisibleVariables() throws DBException {
        String script = "DECLARE @x INT;\nSELECT @x;\nGO\nSELECT @x;";
        SQLDialect dialect = setDialect(SQLSERVER_DIALECT_NAME);
        SQLParserContext context = createParserContext(dialect, script);
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context,
            0,
            script.length(),
            false,
            false,
            false,
            true
        );
        SQLScriptVariablesTracker tracker = SQLScriptVariablesTracker.create(dialect.getScriptVariableScope());
        tracker.trackElements(elements);
        SQLQueryRecognitionContext recognitionContext = new SQLQueryRecognitionContext(
            new VoidProgressMonitor(),
            executionContext,
            true,
            true,
            context.getSyntaxManager(),
            dialect
        );

        Assertions.assertFalse(tracker.getVisibleVariablesAt(
            recognitionContext,
            script.indexOf("SELECT @x")
        ).getVariables().isEmpty());
        Assertions.assertTrue(tracker.getVisibleVariablesAt(
            recognitionContext,
            script.lastIndexOf("SELECT @x")
        ).getVariables().isEmpty());
    }

    @Test
    public void extractLeadingTrailingConsecutiveSqlServerBatchDelimiters() throws DBException {
        String script = "GO\n go \nselect 1;\nGO\nGO";
        List<SQLScriptElement> elements = extractStructuralElementsWithBatchSeparators(script);

        Assertions.assertEquals(
            List.of("GO", "go", "select 1", "GO", "GO"), elements.stream()
                .map(SQLScriptElement::getText)
                .toList()
        );
        Assertions.assertEquals(4, elements.stream().filter(SQLBatchDelimiterElement.class::isInstance).count());
    }

    @Test
    public void extractSqlServerBatchDelimiterWithRepeatCount() throws DBException {
        String script = "select 1;\nGO 2 -- repeat batch\nselect 2";
        List<SQLQuery> queries = extractWithBatchSeparators(script);

        Assertions.assertEquals(
            List.of("select 1", "-- repeat batch\nselect 2"), queries.stream()
                .map(element -> element.getText().trim())
                .toList()
        );
    }

    @Test
    public void extractDirectSqlServerBatchDelimiterWithTrailingComment() throws DBException {
        String script = "select 1\nGO 2 -- repeat batch\nselect 2";
        List<SQLQuery> queries = extractWithBatchSeparators(script);

        Assertions.assertEquals(
            List.of("select 1", "-- repeat batch\nselect 2"), queries.stream()
                .map(element -> element.getText().trim())
                .toList()
        );
    }

    @Test
    public void tokenizeSqlServerBatchDelimiterAndCommentSeparately() throws DBException {
        String script = "GO 2 -- repeat batch";
        SQLParserContext context = createParserContext(setDialect(SQLSERVER_DIALECT_NAME), script);
        TPRuleBasedScanner scanner = context.getScanner();
        scanner.setRange(context.getDocument(), 0, script.length());

        Assertions.assertInstanceOf(SQLBatchDelimiterToken.class, scanner.nextToken());
        Assertions.assertEquals("GO 2".length(), scanner.getTokenLength());
        Assertions.assertTrue(scanner.nextToken().isWhitespace());
        Assertions.assertEquals(SQLTokenType.T_COMMENT, scanner.nextToken().getData());
    }

    @Test
    void batchDelimiterPrefixUsesPhysicalLineWithoutMovingScanner() {
        String script = "select 1 \tGO\r\n \tGO";
        Document document = new Document(script);
        TPRuleBasedScanner scanner = Mockito.spy(new TPRuleBasedScanner());
        SQLBatchDelimiterRule rule = new SQLBatchDelimiterRule("GO");

        int inlineOffset = script.indexOf("GO");
        scanner.setRange(document, inlineOffset, document.getLength() - inlineOffset);
        Assertions.assertFalse(scanner.hasOnlyWhitespaceBeforeOnLine());
        Assertions.assertEquals(inlineOffset, scanner.getOffset());

        int standaloneOffset = script.lastIndexOf("GO");
        scanner.setRange(document, standaloneOffset, document.getLength() - standaloneOffset);
        Assertions.assertTrue(scanner.hasOnlyWhitespaceBeforeOnLine());
        Assertions.assertEquals(standaloneOffset, scanner.getOffset());
        Mockito.verify(scanner, Mockito.never()).read();
        Mockito.verify(scanner, Mockito.never()).unread();
        Assertions.assertInstanceOf(SQLBatchDelimiterToken.class, rule.evaluate(scanner));

        scanner.setRange(document, inlineOffset, document.getLength() - inlineOffset);
        Assertions.assertTrue(rule.evaluate(scanner).isUndefined());
        Assertions.assertEquals(inlineOffset, scanner.getOffset());
    }

    @Test
    public void provideDefaultBatchDelimiterRule() {
        SQLDialect dialect = Mockito.mock(SQLDialect.class);
        Mockito.doReturn(new String[] {"--"}).when(dialect).getSingleLineComments();
        SQLSyntaxManager syntaxManager = Mockito.mock(SQLSyntaxManager.class);
        Mockito.doReturn(dialect).when(syntaxManager).getDialect();
        Mockito.doReturn(new String[] {";", "GO"}).when(syntaxManager).getStatementDelimiters();
        Mockito.doReturn(new String[] {"go"}).when(syntaxManager).getBatchDelimiters();
        SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);

        ruleManager.loadRules((DBPDataSourceContainer) null, true);

        Assertions.assertTrue(Arrays.stream(ruleManager.getAllRules()).anyMatch(SQLBatchDelimiterRule.class::isInstance));
    }

    @Test
    public void provideFallbackForUnclaimedBatchDelimiter() {
        SQLDialect dialect = Mockito.mock(SQLDialect.class, Mockito.withSettings().extraInterfaces(TPRuleProvider.class));
        TPRuleProvider ruleProvider = (TPRuleProvider) dialect;
        Mockito.doReturn(new String[] {"--"}).when(dialect).getSingleLineComments();
        Mockito.doReturn(new TPRule[0]).when(ruleProvider).extendRules(Mockito.any(), Mockito.any());
        Mockito.doReturn(new TPRule[] {new SQLBatchDelimiterRule("GO")}).when(ruleProvider)
            .extendRules(Mockito.any(), Mockito.eq(TPRuleProvider.RulePosition.INITIAL));
        SQLSyntaxManager syntaxManager = Mockito.mock(SQLSyntaxManager.class);
        Mockito.doReturn(dialect).when(syntaxManager).getDialect();
        Mockito.doReturn(new String[] {";", "GO", "/"}).when(syntaxManager).getStatementDelimiters();
        Mockito.doReturn(new String[] {"GO", "/"}).when(syntaxManager).getBatchDelimiters();
        SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);

        ruleManager.loadRules((DBPDataSourceContainer) null, true);

        Assertions.assertTrue(Arrays.stream(ruleManager.getAllRules())
            .filter(SQLBatchDelimiterRule.class::isInstance)
            .map(SQLBatchDelimiterRule.class::cast)
            .anyMatch(rule -> rule.matches("/")));
    }

    @Test
    public void rejectBatchDelimiterAtArtificialRangeEnd() throws DBException {
        String script = "GOfoo";
        SQLParserContext context = createParserContext(setDialect(SQLSERVER_DIALECT_NAME), script);
        TPRuleBasedScanner scanner = context.getScanner();
        scanner.setRange(context.getDocument(), 0, "GO".length());

        Assertions.assertFalse(scanner.nextToken() instanceof SQLBatchDelimiterToken);
    }

    @Test
    public void findSqlServerBatchDelimiterMatchEndInLine() throws DBException {
        SQLDialect dialect = setDialect(SQLSERVER_DIALECT_NAME);
        SQLSyntaxManager syntaxManager = Mockito.mock(SQLSyntaxManager.class);
        Mockito.doReturn(dialect).when(syntaxManager).getDialect();
        Mockito.doReturn(dialect.getBatchDelimiters()).when(syntaxManager).getBatchDelimiters();
        SQLBatchDelimiterRule rule = SQLRuleManager.createBatchDelimiterRules(syntaxManager, null).get(0);

        Assertions.assertEquals(2, rule.findMatchEnd("GO", 0));
        Assertions.assertEquals(4, rule.findMatchEnd("GO 5", 0));
        // The repeat count is a part of the delimiter, a trailing comment is not
        Assertions.assertEquals("  go 12".length(), rule.findMatchEnd("  go 12 -- repeat", 2));
        Assertions.assertEquals(-1, rule.findMatchEnd("GO 0", 0));
        Assertions.assertEquals(-1, rule.findMatchEnd("GO 5x", 0));
        Assertions.assertEquals(-1, rule.findMatchEnd("GO /* comment */", 0));
        Assertions.assertEquals(-1, rule.findMatchEnd("GOfoo", 0));
        String alias = "SELECT 1 AS GO";
        Assertions.assertEquals(-1, rule.findMatchEnd(alias, alias.indexOf("GO")));
    }

    @Test
    public void findGenericBatchDelimiterMatchEndInLine() {
        SQLDialect dialect = Mockito.mock(SQLDialect.class);
        Mockito.doReturn(new String[] {"--"}).when(dialect).getSingleLineComments();
        SQLSyntaxManager syntaxManager = Mockito.mock(SQLSyntaxManager.class);
        Mockito.doReturn(dialect).when(syntaxManager).getDialect();
        Mockito.doReturn(new String[] {"go"}).when(syntaxManager).getBatchDelimiters();
        SQLBatchDelimiterRule rule = SQLRuleManager.createBatchDelimiterRules(syntaxManager, null).get(0);

        Assertions.assertEquals(2, rule.findMatchEnd("GO", 0));
        Assertions.assertEquals(2, rule.findMatchEnd("go -- comment", 0));
        // The repeat count is supported only by the SQL Server rule
        Assertions.assertEquals(-1, rule.findMatchEnd("GO 5", 0));
    }

    @Test
    public void rejectInvalidSqlServerBatchDelimiters() throws DBException {
        String script = "select 1\nGO 0\nselect 2;\nGO 2 text\nselect 3;\nGO /* comment */";
        assertNoBatchSeparators(script);
    }

    @Test
    public void extractControlCommandAfterSqlServerBatchDelimiter() throws DBException {
        String script = "select 1;\nGO\n@set value = 1\nselect 2";
        List<SQLScriptElement> elements = extractElementsWithBatchSeparators(script, false, false);
        List<SQLQuery> queries = elements.stream()
            .filter(SQLQuery.class::isInstance)
            .map(SQLQuery.class::cast)
            .toList();
        SQLControlCommand command = elements.stream()
            .filter(SQLControlCommand.class::isInstance)
            .map(SQLControlCommand.class::cast)
            .findFirst()
            .orElseThrow();

        Assertions.assertEquals(
            List.of("select 1", "select 2"), queries.stream()
                .map(element -> element.getText().trim())
                .toList()
        );
        Assertions.assertEquals("@set value = 1", command.getText());
    }

    @Test
    public void doNotClassifyInlineStringOrCommentSqlServerBatchDelimiters() throws DBException {
        String script = "select GO value;\nselect 'GO';\n-- GO\n/*\nGO\n*/\nselect 1 -- GO";
        assertNoBatchSeparators(script);
    }

    @Test
    public void captureVariableKeywordsFromSqlTokens() throws DBException {
        String script = """
            DeClArE @value INT;
            SeT @value = 1;
            SELECT 'DECLARE', [SET] -- SET DECLARE
            ;
            UPDATE test SET value = 1;
            SELECT MULTISET FROM test
            """;

        Assertions.assertEquals(
            List.of(true, true, false, false, false),
            extractWithBatchSeparators(script).stream()
                .map(SQLQuery::hasVariableKeyword)
                .toList()
        );
    }

    @Test
    public void captureSetVariableKeywordAfterLeadingComment() throws DBException {
        String script = "-- initialize variable\nSET @value = 1;";

        SQLQuery query = extractWithBatchSeparators(script).getFirst();

        Assertions.assertTrue(query.hasVariableKeyword());
    }

    @Test
    public void captureVariableKeywordsFromFunctionAndOtherTokens() {
        String script = "SET @value = 1";
        for (SQLTokenType tokenType : List.of(SQLTokenType.T_FUNCTION, SQLTokenType.T_OTHER)) {
            SQLDialect dialect = Mockito.mock(
                SQLDialect.class,
                AdditionalAnswers.delegatesTo(BasicSQLDialect.INSTANCE)
            );
            Mockito.doReturn(SQLScriptVariableScope.SESSION).when(dialect).getScriptVariableScope();
            if (tokenType == SQLTokenType.T_FUNCTION) {
                Mockito.doReturn(List.of(SQLConstants.KEYWORD_SET)).when(dialect).getReservedWords();
                Mockito.doReturn(DBPKeywordType.OTHER).when(dialect).getKeywordType(SQLConstants.KEYWORD_SET);
            } else {
                Mockito.doReturn(List.of()).when(dialect).getReservedWords();
            }
            Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
            SQLParserContext context = createParserContext(dialect, script);
            TPRuleBasedScanner scanner = context.getScanner();
            scanner.setRange(context.getDocument(), 0, script.length());
            Assertions.assertEquals(tokenType, scanner.nextToken().getData());

            SQLQuery query = Assertions.assertInstanceOf(
                SQLQuery.class,
                SQLScriptParser.extractScriptQueries(
                    context,
                    0,
                    script.length(),
                    false,
                    false,
                    false
                ).getFirst()
            );
            Assertions.assertTrue(query.hasVariableKeyword());
        }
    }

    @Test
    public void doNotCaptureVariableKeywordsWhenTrackingIsDisabled() throws DBException {
        String script = "SET @value = 1";
        SQLDialect dialect = setDialect(SQLSERVER_DIALECT_NAME);
        DBPPreferenceStore preferenceStore = Mockito.mock(
            DBPPreferenceStore.class,
            AdditionalAnswers.delegatesTo(dataSourceContainer.getPreferenceStore())
        );
        Mockito.doReturn(false).when(preferenceStore).getBoolean(SQLModelPreferences.TRACK_SCRIPT_VARIABLES);
        SQLParserContext context = createParserContext(dialect, script, preferenceStore);
        context.setPreferenceStore(preferenceStore);

        SQLQuery query = Assertions.assertInstanceOf(
            SQLQuery.class,
            SQLScriptParser.extractScriptQueries(
                context,
                0,
                script.length(),
                false,
                false,
                false
            ).getFirst()
        );
        Assertions.assertFalse(query.hasVariableKeyword());
    }

    @Test
    public void doNotCaptureVariableKeywordsWhenDialectHasNoVariableScope() {
        String script = "SET @value = 1";
        SQLDialect dialect = BasicSQLDialect.INSTANCE;
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        SQLParserContext context = createParserContext(dialect, script);

        SQLQuery query = Assertions.assertInstanceOf(
            SQLQuery.class,
            SQLScriptParser.extractScriptQueries(
                context,
                0,
                script.length(),
                false,
                false,
                false
            ).getFirst()
        );
        Assertions.assertFalse(query.hasVariableKeyword());
    }

    @Test
    public void doNotExtractSqlServerBatchDelimitersWhenNativeDelimitersAreDisabled() throws DBException {
        String script = "select 1;\nGO\nselect 2";
        assertNoBatchSeparators(extractElementsWithBatchSeparators(script, true, true));
    }

    @NotNull
    private List<SQLQuery> extractWithBatchSeparators(@NotNull String script) throws DBException {
        return extractElementsWithBatchSeparators(script, false, false).stream()
            .filter(SQLQuery.class::isInstance)
            .map(SQLQuery.class::cast)
            .toList();
    }

    @NotNull
    private List<SQLScriptElement> extractElementsWithBatchSeparators(
        @NotNull String script,
        boolean ignoreNativeDelimiters,
        boolean includeBatchDelimiterElements
    ) throws DBException {
        SQLDialect dialect = setDialect(SQLSERVER_DIALECT_NAME);
        DBPPreferenceStore preferenceStore = dataSourceContainer.getPreferenceStore();
        if (ignoreNativeDelimiters) {
            preferenceStore = Mockito.mock(
                DBPPreferenceStore.class,
                AdditionalAnswers.delegatesTo(preferenceStore)
            );
            Mockito.doReturn(true).when(preferenceStore).getBoolean(ModelPreferences.SCRIPT_IGNORE_NATIVE_DELIMITER);
        }
        SQLParserContext context = createParserContext(dialect, script, preferenceStore);
        return SQLScriptParser.extractScriptQueries(
            context, 0, script.length(), false, false, false, includeBatchDelimiterElements
        );
    }

    @NotNull
    private List<SQLScriptElement> extractStructuralElementsWithBatchSeparators(@NotNull String script) throws DBException {
        return extractElementsWithBatchSeparators(script, false, true);
    }

    private void assertNoBatchSeparators(@NotNull String script) throws DBException {
        assertNoBatchSeparators(extractStructuralElementsWithBatchSeparators(script));
    }

    private static void assertNoBatchSeparators(@NotNull List<? extends SQLScriptElement> elements) {
        Assertions.assertTrue(elements.stream().noneMatch(SQLBatchDelimiterElement.class::isInstance));
    }

    private void assertParse(String dialectName, String[] expected) throws DBException {
        String source = Arrays.stream(expected)
            .filter(Objects::nonNull)
            .collect(Collectors.joining());

        List<String> expectedParts = new ArrayList<>();
        for (int i = 0; i < expected.length; ) {
            String segment = expected[i];
            if (i + 1 < expected.length && expected[i + 1] == null) {
                expectedParts.add(segment.replaceAll(";+$", ""));
                i += 2;
            } else {
                expectedParts.add(segment);
                i++;
            }
        }

        assertParse(dialectName, source, expectedParts.toArray(String[]::new));
    }

    private void assertParse(String dialectName, String query, String[] expected) throws DBException {
        SQLParserContext context = createParserContext(setDialect(dialectName), query);
        List<SQLScriptElement> elements = SQLScriptParser.extractScriptQueries(
            context,
            0,
            context.getDocument().getLength(),
            false,
            false,
            false
        );
        Assertions.assertEquals(expected.length, elements.size());
        for (int index = 0; index < expected.length; index++) {
            Assertions.assertEquals(expected[index], elements.get(index).getText());
        }
    }

    private SQLParserContext createParserContext(SQLDialect dialect, String query) {
        return createParserContext(dialect, query, dataSourceContainer.getPreferenceStore());
    }

    private SQLParserContext createParserContext(SQLDialect dialect, String query, DBPPreferenceStore preferenceStore) {
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, preferenceStore);
        SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);
        ruleManager.loadRules(dataSource, false);
        Document document = new Document(query);
        return new SQLParserContext(dataSource, syntaxManager, ruleManager, document);
    }

    private SQLDialect setDialect(String name) throws DBException {
        SQLDialectMetadataRegistry registry = DBWorkbench.getPlatform().getSQLDialectRegistry();
        if (name.equals(ORACLE_DIALECT_NAME)) {
            Mockito.when(dataSource.isServerVersionAtLeast(12, 1)).thenReturn(true);
        }
        if (name.equals(SQLSERVER_DIALECT_NAME)) {
            Mockito.when(driver.getSampleURL()).thenReturn("jdbc:sqlserver://localhost;user=MyUserName;password=*****;");
        }
        SQLDialect dialect = registry.getDialect(name).createInstance();
        ((JDBCSQLDialect) dialect).initDriverSettings(session, dataSource, databaseMetaData);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        return dialect;
    }

}
