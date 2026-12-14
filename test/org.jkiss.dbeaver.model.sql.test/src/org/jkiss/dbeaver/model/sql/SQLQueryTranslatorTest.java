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
package org.jkiss.dbeaver.model.sql;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.h2.model.H2SQLDialect;
import org.jkiss.dbeaver.ext.mssql.model.SQLServerDialectMssql;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDialect;
import org.jkiss.dbeaver.ext.oracle.model.OracleSQLDialect;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDialect;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.sql.translate.SQLQueryTranslator;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

public class SQLQueryTranslatorTest extends DBeaverUnitTest {
    @Test
    public void createSimpleTable() {
        var basicSql = "CREATE TABLE CB_AUTH_SUBJECT (SUBJECT_ID VARCHAR(128) NOT NULL," +
            " SUBJECT_TYPE VARCHAR(8) NOT NULL," +
            " IS_SECRET_STORAGE CHAR(1) DEFAULT 'Y' NOT NULL," +
            " PRIMARY KEY (SUBJECT_ID));\n";

        Map<SQLDialect, String> expectedSqlByDialect = new LinkedHashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(
            new PostgreDialect(),
            "CREATE TABLE CB_AUTH_SUBJECT (SUBJECT_ID VARCHAR (128) NOT NULL," + System.lineSeparator() +
                "SUBJECT_TYPE VARCHAR (8) NOT NULL," + System.lineSeparator() +
                "IS_SECRET_STORAGE CHAR (1) DEFAULT 'Y' NOT NULL," + System.lineSeparator() +
                "PRIMARY KEY (SUBJECT_ID));"
        );
        expectedSqlByDialect.put(new MySQLDialect(),
            "CREATE TABLE CB_AUTH_SUBJECT (SUBJECT_ID VARCHAR (128) NOT NULL," + System.lineSeparator() +
                "SUBJECT_TYPE VARCHAR (8) NOT NULL," + System.lineSeparator() +
                "IS_SECRET_STORAGE CHAR (1) DEFAULT 'Y' NOT NULL," + System.lineSeparator() +
                "PRIMARY KEY (SUBJECT_ID));");
        expectedSqlByDialect.put(new OracleSQLDialect(), basicSql);
        expectedSqlByDialect.put(new SQLServerDialectMssql(), basicSql);

        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @Test
    public void addColumn() {
        var basicSql = "ALTER TABLE CB_AUTH_ATTEMPT ADD ERROR_CODE VARCHAR(128) NULL;\n";
        //same for all dialects
        Map<SQLDialect, String> expectedSqlByDialect = new HashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(new PostgreDialect(), basicSql);
        expectedSqlByDialect.put(new MySQLDialect(), basicSql);
        expectedSqlByDialect.put(new OracleSQLDialect(), basicSql);
        expectedSqlByDialect.put(new SQLServerDialectMssql(), basicSql);

        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @Test
    public void alterColumn() {
        var basicSql = "ALTER TABLE CB_TABLE ALTER COLUMN CB_COLUMN SET NULL;\n";

        Assertions.assertAll(translationChecks(basicSql, Map.of(new H2SQLDialect(), basicSql)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NULL", "NOT NULL"})
    public void translatesOracleAlterColumnNullability(@NotNull String nullability) throws DBException {
        String translated = SQLQueryTranslator.translateScript(
            BasicSQLDialect.INSTANCE,
            new OracleSQLDialect(),
            DBWorkbench.getPlatform().getPreferenceStore(),
            "ALTER TABLE CB_TABLE ALTER COLUMN CB_COLUMN SET " + nullability + ";\n"
        );

        Assertions.assertEquals("ALTER TABLE CB_TABLE MODIFY CB_COLUMN " + nullability + ";\n", translated);
    }

    @Test
    public void createTableWithUuid() {
        var basicSql = "CREATE TABLE CB_TEST_TYPES (UUID_COLUMN UUID);\n";

        Map<SQLDialect, String> expectedSqlByDialect = new HashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(new PostgreDialect(), basicSql);
        expectedSqlByDialect.put(
            new MySQLDialect(),
            "CREATE TABLE CB_TEST_TYPES (UUID_COLUMN CHAR(36));\n"
        );
        expectedSqlByDialect.put(new OracleSQLDialect(), "CREATE TABLE CB_TEST_TYPES (UUID_COLUMN VARCHAR2(36));\n");
        expectedSqlByDialect.put(
            new SQLServerDialectMssql(),
            "CREATE TABLE CB_TEST_TYPES (UUID_COLUMN UNIQUEIDENTIFIER);\n"
        );
        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @Test
    public void createTableWithBoolean() {
        var basicSql = "CREATE TABLE CB_TEST_TYPES (BOOLEAN_COLUMN BOOLEAN);\n";

        Map<SQLDialect, String> expectedSqlByDialect = new HashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(new PostgreDialect(), basicSql);
        expectedSqlByDialect.put(new MySQLDialect(), "CREATE TABLE CB_TEST_TYPES (BOOLEAN_COLUMN TINYINT(1));\n");

        expectedSqlByDialect.put(
            new OracleSQLDialect(),
            "CREATE TABLE CB_TEST_TYPES (BOOLEAN_COLUMN VARCHAR(1));\n"
        );
        expectedSqlByDialect.put(
            new SQLServerDialectMssql(),
            "CREATE TABLE CB_TEST_TYPES (BOOLEAN_COLUMN BIT);\n"
        );
        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @Test
    public void createTableWithBlob() {
        var basicSql = "CREATE TABLE CB_TEST_TYPES (BLOB_COLUMN BLOB);\n";

        Map<SQLDialect, String> expectedSqlByDialect = new HashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(new PostgreDialect(), "CREATE TABLE CB_TEST_TYPES (BLOB_COLUMN BYTEA);\n");
        expectedSqlByDialect.put(new MySQLDialect(), basicSql);

        expectedSqlByDialect.put(new OracleSQLDialect(), basicSql);
        expectedSqlByDialect.put(new SQLServerDialectMssql(), "CREATE TABLE CB_TEST_TYPES (BLOB_COLUMN IMAGE);\n");
        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @Test
    public void createTableWithBigint() {
        var basicSql = "CREATE TABLE CB_TEST_TYPES (BIGINT_COLUMN BIGINT);\n";

        Map<SQLDialect, String> expectedSqlByDialect = new HashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(new PostgreDialect(), basicSql);
        expectedSqlByDialect.put(new MySQLDialect(), basicSql);

        expectedSqlByDialect.put(new OracleSQLDialect(), "CREATE TABLE CB_TEST_TYPES (BIGINT_COLUMN NUMBER);\n");
        expectedSqlByDialect.put(new SQLServerDialectMssql(), basicSql);
        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @Test
    public void createTableWithAutoincrement() {
        var basicSql = "CREATE TABLE CB_TEST_TYPES (AUTOINC_COLUMN BIGINT AUTO_INCREMENT NOT NULL);\n";

        Map<SQLDialect, String> expectedSqlByDialect = new HashMap<>();
        expectedSqlByDialect.put(new H2SQLDialect(), basicSql);
        expectedSqlByDialect.put(new PostgreDialect(), "CREATE SEQUENCE CB_TEST_TYPES_AUTOINC_COLUMN;\n" +
            "CREATE TABLE CB_TEST_TYPES (AUTOINC_COLUMN BIGINT NOT NULL DEFAULT NEXTVAL" +
                "('CB_TEST_TYPES_AUTOINC_COLUMN'));\n" +
            "ALTER SEQUENCE CB_TEST_TYPES_AUTOINC_COLUMN OWNED BY CB_TEST_TYPES.AUTOINC_COLUMN;\n"
        );
        expectedSqlByDialect.put(new MySQLDialect(), basicSql);

        expectedSqlByDialect.put(
            new OracleSQLDialect(),
            "CREATE TABLE CB_TEST_TYPES (AUTOINC_COLUMN NUMBER GENERATED ALWAYS AS IDENTITY NOT NULL);\n");
        expectedSqlByDialect.put(
            new SQLServerDialectMssql(),
            "CREATE TABLE CB_TEST_TYPES (AUTOINC_COLUMN BIGINT IDENTITY NOT NULL);\n");
        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));

    }

    @Test
    public void createTableWithAscii() {
        Map<SQLDialect, String> expectedSqlByDialect = new LinkedHashMap<>();
        expectedSqlByDialect.put(
            new MySQLDialect(),
            "CREATE TABLE CB_TEST_TYPES (ASCII_COLUMN VARCHAR (128) CHARACTER SET latin1 NOT NULL);"
        );
        expectedSqlByDialect.put(new H2SQLDialect(), "CREATE TABLE CB_TEST_TYPES (ASCII_COLUMN VARCHAR (128) NOT NULL);\n");
        expectedSqlByDialect.put(new PostgreDialect(), "CREATE TABLE CB_TEST_TYPES (ASCII_COLUMN VARCHAR (128) NOT NULL);\n");

        var basicSql = "CREATE TABLE CB_TEST_TYPES (ASCII_COLUMN VARCHAR(128) ASCII NOT NULL);\n";
        Assertions.assertAll(translationChecks(basicSql, expectedSqlByDialect));
    }

    @NotNull
    private static Stream<Executable> translationChecks(
        @NotNull String basicSql,
        @NotNull Map<SQLDialect, String> expectedSqlByDialect
    ) {
        var preferenceStore = DBWorkbench.getPlatform().getPreferenceStore();
        SQLDialect sourceDialect = new BasicSQLDialect() {
        };
        return expectedSqlByDialect.entrySet().stream().map(entry -> () -> {
            String translated = SQLQueryTranslator.translateScript(
                sourceDialect,
                entry.getKey(),
                preferenceStore,
                basicSql
            );
            Assertions.assertEquals(
                normalizeScript(entry.getValue()),
                normalizeScript(translated),
                entry.getKey().getDialectId() + " has invalid syntax " + translated
            );
        });
    }

    @NotNull
    private static String normalizeScript(@NotNull String script) {
        // Unify for tests
        return script.toLowerCase()
            .replaceAll("\\s", " ")
            .replace(GeneralUtils.getDefaultLineSeparator(), "\n")
            .trim();
    }

}
