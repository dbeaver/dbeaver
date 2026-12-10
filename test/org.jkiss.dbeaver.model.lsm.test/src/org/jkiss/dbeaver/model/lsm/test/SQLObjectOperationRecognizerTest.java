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
package org.jkiss.dbeaver.model.lsm.test;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.semantics.SQLObjectOperationRecognizer;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

public class SQLObjectOperationRecognizerTest extends DBeaverUnitTest {
    private static final SQLDialect BRACKET_DIALECT = new BasicSQLDialect() {
        @Override
        public String[][] getIdentifierQuoteStrings() {
            return new String[][]{{"[", "]"}};
        }
    };

    @Test
    void recognizesObjectOperations() {
        assertOperation("CREATE TABLE cat.sch.tab (id INT)", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.TABLE, "cat", "sch", "tab");
        assertOperation("ALTER TABLE cat.sch.tab ADD value INT", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.TABLE, "cat", "sch", "tab");
        assertOperation("ALTER TABLE ONLY cat.sch.tab ADD value INT", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.TABLE, "cat", "sch", "tab");
        assertOperation("DROP TABLE IF EXISTS cat.sch.tab", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.TABLE, "cat", "sch", "tab");

        assertOperation("CREATE VIEW sch.view_name AS SELECT 1", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.VIEW, "sch", "view_name");
        assertOperation("CREATE OR REPLACE MATERIALIZED VIEW sch.view_name AS SELECT 1", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.VIEW, "sch", "view_name");
        assertOperation("ALTER VIEW sch.view_name AS SELECT 2", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.VIEW, "sch", "view_name");
        assertOperation("DROP MATERIALIZED VIEW sch.view_name", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.VIEW, "sch", "view_name");

        assertOperation("CREATE INDEX idx ON cat.sch.tab(id)", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.INDEX, "cat", "sch", "idx");
        assertOperation("DROP INDEX cat.sch.idx", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.INDEX, "cat", "sch", "idx");
        assertOperation("DROP INDEX CONCURRENTLY IF EXISTS cat.sch.idx", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.INDEX, "cat", "sch", "idx");
        assertOperation("DROP INDEX idx ON cat.sch.tab", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.INDEX, "cat", "sch", "idx");

        assertOperation("CREATE FUNCTION sch.func() RETURNS INT RETURN 1", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.FUNCTION, "sch", "func");
        assertOperation("DROP FUNCTION sch.func", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.FUNCTION, "sch", "func");
        assertOperation("ALTER FUNCTION sch.func() RENAME TO renamed", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.FUNCTION, "sch", "func");
        assertOperation("CREATE PROCEDURE sch.proc() AS 'SELECT 1'", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "proc");
        assertOperation("DROP PROCEDURE sch.proc", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "proc");
        assertOperation("DROP PROCEDURE sch.proc(INT) CASCADE", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "proc");
        assertOperation("ALTER PROCEDURE sch.proc() OWNER TO admin", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "proc");

        assertOperation("CREATE SEQUENCE sch.seq", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SEQUENCE, "sch", "seq");
        assertOperation("ALTER SEQUENCE sch.seq RESTART WITH 2", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.SEQUENCE, "sch", "seq");
        assertOperation("DROP SEQUENCE sch.seq", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.SEQUENCE, "sch", "seq");
        assertOperation("CREATE SYNONYM sch.syn FOR sch.tab", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SYNONYM, "sch", "syn");
        assertOperation("DROP SYNONYM sch.syn", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.SYNONYM, "sch", "syn");
        assertOperation("ALTER SYNONYM sch.syn COMPILE", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.SYNONYM, "sch", "syn");
        assertOperation("ALTER INDEX sch.idx REBUILD", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.INDEX, "sch", "idx");
        assertOperation("RENAME TABLE sch.old_name TO sch.new_name", SQLObjectOperation.Operation.RENAME, SQLObjectOperation.ObjectKind.TABLE, "sch", "old_name");

        assertOperation("CREATE OR REPLACE SCHEMA root.child", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA, "root", "child");
        assertOperation("DROP SCHEMA IF EXISTS `root`.`child`", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.SCHEMA, "`root`", "`child`");
        assertOperation("ALTER SCHEMA root.old_name RENAME TO root.new_name", SQLObjectOperation.Operation.RENAME, SQLObjectOperation.ObjectKind.SCHEMA, "root", "old_name");
        assertOperation("ALTER SCHEMA root.child OWNER TO admin", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.SCHEMA, "root", "child");

        assertOperation("CREATE DATABASE db;", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.DATABASE, "db");
        assertOperation("DROP DATABASE IF EXISTS db", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.DATABASE, "db");
        assertOperation(BRACKET_DIALECT, "ALTER /* kind */ DATABASE [old database] RENAME TO [new database]", SQLObjectOperation.Operation.RENAME, SQLObjectOperation.ObjectKind.DATABASE, "[old database]");
        assertOperation("ALTER DATABASE db SET OWNER admin", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.DATABASE, "db");

        assertOperation("CREATE OR REPLACE CATALOG \"my catalog\"", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.CATALOG, "\"my catalog\"");
        assertOperation("DROP CATALOG IF EXISTS catalog_name", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.CATALOG, "catalog_name");
        assertOperation("ALTER CATALOG old_name RENAME TO new_name", SQLObjectOperation.Operation.RENAME, SQLObjectOperation.ObjectKind.CATALOG, "old_name");
        assertOperation("ALTER CATALOG main SET OWNER admin", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.CATALOG, "main");

        assertOperation("CREATE ROLE role_name", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.OTHER, "role_name");
        assertOperation("DROP ROLE role_name", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.OTHER, "role_name");
        assertOperation("CREATE SCHEMA AUTHORIZATION user_name", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA);
    }

    @Test
    void recognizesMultipleDropTargetsInSourceOrder() {
        assertMultipleDropTargets(
            "DROP TABLE schema1.a, schema2.b",
            SQLObjectOperation.ObjectKind.TABLE
        );
        assertMultipleDropTargets(
            "DROP VIEW schema1.a, schema2.b",
            SQLObjectOperation.ObjectKind.VIEW
        );
        assertMultipleDropTargets(
            "DROP MATERIALIZED VIEW schema1.a, schema2.b",
            SQLObjectOperation.ObjectKind.VIEW
        );
        assertMultipleDropTargets(
            "DROP FUNCTION schema1.a(INT), schema2.b(TEXT)",
            SQLObjectOperation.ObjectKind.FUNCTION
        );
    }

    @Test
    void recognizesRenameSourceAndDestinationInOrder() {
        Assertions.assertEquals(
            List.of(
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.RENAME,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("db1", "source")
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.RENAME,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("db2", "destination")
                )
            ),
            recognizeAll(BasicSQLDialect.INSTANCE, "RENAME TABLE db1.source TO db2.destination")
        );
        Assertions.assertEquals(
            List.of(
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.RENAME,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("db1", "source1")
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.RENAME,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("db1", "destination1")
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.RENAME,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("db2", "source2")
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.RENAME,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("db2", "destination2")
                )
            ),
            recognizeAll(
                BasicSQLDialect.INSTANCE,
                "RENAME TABLE db1.source1 TO db1.destination1, db2.source2 TO db2.destination2"
            )
        );
    }

    @Test
    void recognizesTableSetSchemaSourceAndDestinationInOrder() {
        Assertions.assertEquals(
            List.of(
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.ALTER,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("old_schema", "table_name")
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.ALTER,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("new_schema", "table_name")
                )
            ),
            recognizeAll(BasicSQLDialect.INSTANCE, "ALTER TABLE old_schema.table_name SET SCHEMA new_schema")
        );
        Assertions.assertEquals(
            List.of(
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.ALTER,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("catalog", "old_schema", "table_name")
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.ALTER,
                    SQLObjectOperation.ObjectKind.TABLE,
                    List.of("catalog", "new_schema", "table_name")
                )
            ),
            recognizeAll(BasicSQLDialect.INSTANCE, "ALTER TABLE catalog.old_schema.table_name SET SCHEMA new_schema")
        );
    }

    @Test
    void recognizesNamedObjectSetSchemaSourceAndDestinationInOrder() {
        assertSetSchemaTargets(
            "ALTER SEQUENCE old_schema.seq SET SCHEMA new_schema",
            SQLObjectOperation.ObjectKind.SEQUENCE,
            "seq"
        );
        assertSetSchemaTargets(
            "ALTER FUNCTION old_schema.func(IN value INT) SET SCHEMA new_schema",
            SQLObjectOperation.ObjectKind.FUNCTION,
            "func"
        );
    }

    @Test
    void ignoresNonDdl() {
        Assertions.assertNull(parse("SELECT * FROM example"));
    }

    @Test
    void explainedDdlIsNotAnObjectOperation() {
        for (String sql : List.of(
            "EXPLAIN QUERY PLAN DROP TABLE Album",
            "EXPLAIN PLAN FOR CREATE TABLE Album (id integer)",
            "EXPLAIN PLAN FOR ALTER INDEX album_idx REBUILD"
        )) {
            Assertions.assertEquals(List.of(), recognizeAll(BasicSQLDialect.INSTANCE, sql), sql);
        }
    }

    @Test
    void ignoresMalformedQueries() {
        Assertions.assertNull(parse("CREATE DATABASE"));
        Assertions.assertNull(parse("CREATE DATABASE \"unterminated"));
    }

    @Test
    void recognizesOperationsInSubmittedBatch() {
        List<SQLObjectOperation> expected = List.of(
            new SQLObjectOperation(
                SQLObjectOperation.Operation.CREATE,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("first")
            ),
            new SQLObjectOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("second")
            )
        );

        String sql = "CREATE DATABASE first; DROP DATABASE second";
        Assertions.assertEquals(expected, recognizeAll(BasicSQLDialect.INSTANCE, sql));
        Assertions.assertEquals(expected.getFirst(), recognize(BasicSQLDialect.INSTANCE, sql));
    }

    @Test
    void tracksOneStatementRepresentationAcrossCopiesAndReset() {
        SQLQuery query = new SQLQuery(null, "CREATE DATABASE first; DROP DATABASE second");
        Assertions.assertFalse(query.representsOneStatement());

        query.setEndsWithDelimiter(false);
        Assertions.assertTrue(query.representsOneStatement());
        Assertions.assertTrue(new SQLQuery(null, query.getText(), query).representsOneStatement());

        query.setOriginalText("CREATE DATABASE original; DROP DATABASE second", false);
        query.setText("CREATE DATABASE transformed", true);
        Assertions.assertTrue(query.representsOneStatement());
        query.reset();
        Assertions.assertFalse(query.representsOneStatement());
        Assertions.assertEquals("CREATE DATABASE original; DROP DATABASE second", query.getText());
    }

    @Test
    void queryOverloadSeparatesOnlyUnknownText() {
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(BasicSQLDialect.INSTANCE, syntaxManager.getPreferenceStore());
        SQLQuery batch = new SQLQuery(null, "CREATE DATABASE first; DROP DATABASE second");
        List<SQLObjectOperation> expected = List.of(
            new SQLObjectOperation(
                SQLObjectOperation.Operation.CREATE,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("first")
            ),
            new SQLObjectOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("second")
            )
        );

        Assertions.assertEquals(expected, SQLObjectOperationRecognizer.recognizeAll(
            null,
            BasicSQLDialect.INSTANCE,
            syntaxManager,
            batch
        ));

        SQLQuery statement = new SQLQuery(null, "CREATE DATABASE first; DROP DATABASE second");
        statement.setEndsWithDelimiter(false);
        Assertions.assertEquals(List.of(), SQLObjectOperationRecognizer.recognizeAll(
            null,
            BasicSQLDialect.INSTANCE,
            syntaxManager,
            statement
        ));
    }

    @Test
    void unsupportedStatementDoesNotHideFollowingOperations() {
        List<SQLObjectOperation> expected = List.of(
            new SQLObjectOperation(
                SQLObjectOperation.Operation.CREATE,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("first")
            ),
            new SQLObjectOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("second")
            )
        );

        String sql = "CREATE DATABASE first; VACUUM unsupported; DROP DATABASE second";
        Assertions.assertEquals(expected, recognizeAll(BasicSQLDialect.INSTANCE, sql));
    }

    @Test
    void recognizesOperationsSeparatedByDialectDelimiter() {
        SQLDialect dialect = new BasicSQLDialect() {
            @Override
            public String[] getScriptDelimiters() {
                return new String[]{"GO"};
            }
        };
        List<SQLObjectOperation> expected = List.of(
            new SQLObjectOperation(
                SQLObjectOperation.Operation.CREATE,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("first")
            ),
            new SQLObjectOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.DATABASE,
                List.of("second")
            )
        );

        String sql = "CREATE DATABASE first\nGO\nDROP DATABASE second";
        Assertions.assertEquals(expected, recognizeAll(dialect, sql));
    }

    @Test
    void recognizesSupportedCommentsAndOptionalSemicolon() {
        assertOperation("-- comment\nCREATE DATABASE db;", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.DATABASE, "db");
    }

    @Test
    void recognizesCreateOrReplaceAndContainerAlterKinds() {
        assertOperation("CREATE OR REPLACE DATABASE db", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.DATABASE, "db");
        assertOperation("ALTER DATABASE old_name RENAME TO new_name", SQLObjectOperation.Operation.RENAME, SQLObjectOperation.ObjectKind.DATABASE, "old_name");
        assertOperation("ALTER DATABASE db SET OWNER admin", SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.DATABASE, "db");
    }

    @Test
    void recognizesConfiguredAndEscapedIdentifierQuotes() {
        assertOperation(BRACKET_DIALECT, "CREATE SCHEMA [catalog].[schema]", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA, "[catalog]", "[schema]");
        assertOperation(quotedDialect("<", ">"), "CREATE SCHEMA <catalog>.<schema>", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA, "<catalog>", "<schema>");
        assertOperation("CREATE SCHEMA \"cat\"\"alog\".\"sche\"\"ma\"", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA, "\"cat\"\"alog\"", "\"sche\"\"ma\"");
    }

    @Test
    void acceptsNullIdentifierQuoteMetadata() {
        SQLDialect dialect = new BasicSQLDialect() {
            @Nullable
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return null;
            }
        };

        assertOperation(dialect, "CREATE FUNCTION \"test.catalog\".sch.func() RETURNS INT RETURN 1", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.FUNCTION, "\"test.catalog\"", "sch", "func");
    }

    @Test
    void recognizesRoutineDefinitionByHeaderOnly() {
        // Statements in the body are stored, not executed: the DROP inside must not be reported
        String alterProcedure = """
            -- install script
            /* version 1 */
            ALTER PROCEDURE [dbo].[sp_check]
                @Help TINYINT = 0
            AS
            BEGIN
                DROP TABLE #temp;
                UPDATE t SET a = 1 WHERE b = 2;
            END""";
        Assertions.assertEquals(
            List.of(new SQLObjectOperation(SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.PROCEDURE, List.of("[dbo]", "[sp_check]"))),
            recognizeAll(BRACKET_DIALECT, alterProcedure)
        );
        assertOperation("create or alter procedure sch.proc as drop table sch.tab", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "proc");
    }

    @Test
    void recognizesLargeRoutineDefinitionQuickly() {
        // A routine with a large body of nested expressions used to exhaust the heap (dbeaver/dbeaver#43412)
        StringBuilder sql = new StringBuilder("ALTER PROCEDURE sch.big_proc AS\nBEGIN\n");
        for (int i = 0; i < 2000; i++) {
            sql.append("    UPDATE t SET a = CASE WHEN b = ").append(i)
                .append(" THEN (SELECT CASE c WHEN 1 THEN 2 ELSE 3 END FROM u WHERE d = e) ELSE a END WHERE f = ")
                .append(i).append(";\n");
        }
        sql.append("END");
        Assertions.assertTimeoutPreemptively(
            Duration.ofSeconds(5),
            () -> assertOperation(sql.toString(), SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "big_proc")
        );
    }

    @Test
    void skipsLargeNonDdlStatementsWithoutParsing() {
        // Statements of a procedure body are split into separate queries; most start with IF/SET/SELECT
        StringBuilder sql = new StringBuilder("IF @mode = 1 INSERT INTO results (a, b) SELECT ");
        for (int i = 0; i < 2000; i++) {
            sql.append("CASE WHEN x = ").append(i).append(" THEN (SELECT CASE y WHEN 1 THEN 2 ELSE 3 END FROM u) END, ");
        }
        sql.append("1 FROM t");
        Assertions.assertTimeoutPreemptively(
            Duration.ofSeconds(5),
            () -> Assertions.assertEquals(List.of(), recognizeAll(BasicSQLDialect.INSTANCE, sql.toString()))
        );
        assertOperation("/* leading comment */ DROP TABLE sch.tab", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.TABLE, "sch", "tab");
    }

    @Test
    void routineHeaderMismatchFallsBackToFullRecognition() {
        assertOperation("DROP PROCEDURE sch.proc", SQLObjectOperation.Operation.DROP, SQLObjectOperation.ObjectKind.PROCEDURE, "sch", "proc");
        assertOperation("CREATE TABLE sch.procedure_log (id INT)", SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.TABLE, "sch", "procedure_log");
        // Routine statements without a body keep the targets that follow the name
        Assertions.assertEquals(
            List.of(
                new SQLObjectOperation(SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.FUNCTION, List.of("old_schema", "func")),
                new SQLObjectOperation(SQLObjectOperation.Operation.ALTER, SQLObjectOperation.ObjectKind.FUNCTION, List.of("new_schema", "func"))
            ),
            recognizeAll(BasicSQLDialect.INSTANCE, "ALTER FUNCTION old_schema.func(a NUMERIC(10,2)) SET SCHEMA new_schema")
        );
    }

    private static void assertOperation(
        @NotNull String sql,
        @NotNull SQLObjectOperation.Operation operation,
        @NotNull SQLObjectOperation.ObjectKind objectKind,
        @NotNull String... nameParts
    ) {
        assertOperation(BasicSQLDialect.INSTANCE, sql, operation, objectKind, nameParts);
    }

    private static void assertOperation(
        @NotNull SQLDialect dialect,
        @NotNull String sql,
        @NotNull SQLObjectOperation.Operation operation,
        @NotNull SQLObjectOperation.ObjectKind objectKind,
        @NotNull String... nameParts
    ) {
        Assertions.assertEquals(
            new SQLObjectOperation(operation, objectKind, List.of(nameParts)),
            recognize(dialect, sql),
            sql
        );
    }

    private static SQLObjectOperation parse(@NotNull String sql) {
        return recognize(BasicSQLDialect.INSTANCE, sql);
    }

    private static void assertMultipleDropTargets(
        @NotNull String sql,
        @NotNull SQLObjectOperation.ObjectKind objectKind
    ) {
        List<SQLObjectOperation> expected = List.of(
            new SQLObjectOperation(SQLObjectOperation.Operation.DROP, objectKind, List.of("schema1", "a")),
            new SQLObjectOperation(SQLObjectOperation.Operation.DROP, objectKind, List.of("schema2", "b"))
        );
        Assertions.assertEquals(expected, recognizeAll(BasicSQLDialect.INSTANCE, sql));
        Assertions.assertEquals(expected.getFirst(), recognize(BasicSQLDialect.INSTANCE, sql));
    }

    private static void assertSetSchemaTargets(
        @NotNull String sql,
        @NotNull SQLObjectOperation.ObjectKind objectKind,
        @NotNull String objectName
    ) {
        Assertions.assertEquals(
            List.of(
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.ALTER,
                    objectKind,
                    List.of("old_schema", objectName)
                ),
                new SQLObjectOperation(
                    SQLObjectOperation.Operation.ALTER,
                    objectKind,
                    List.of("new_schema", objectName)
                )
            ),
            recognizeAll(BasicSQLDialect.INSTANCE, sql)
        );
    }

    @NotNull
    private static List<SQLObjectOperation> recognizeAll(@NotNull SQLDialect dialect, @NotNull String sql) {
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, syntaxManager.getPreferenceStore());
        return SQLObjectOperationRecognizer.recognizeAll(null, dialect, syntaxManager, new SQLQuery(null, sql));
    }

    @Nullable
    private static SQLObjectOperation recognize(@NotNull SQLDialect dialect, @NotNull String sql) {
        return recognizeAll(dialect, sql).stream().findFirst().orElse(null);
    }

    @NotNull
    private static SQLDialect quotedDialect(@NotNull String openQuote, @NotNull String closeQuote) {
        return new BasicSQLDialect() {
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return new String[][]{{openQuote, closeQuote}};
            }
        };
    }
}
