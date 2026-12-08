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

import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

public class SQLQueryDangerousDetectionTest extends DBeaverUnitTest {

    @Test
    public void noDropStatementShouldReturnNoneTypeDrop() {
        // given
        var query = new SQLQuery(null, "SELECT * FROM table WHERE id = ?");
        // then
        Assertions.assertFalse(query.isDropDangerous());
    }

    @Test
    public void noDangerousUpdateShouldReturnNotDangerous() {
        // given
        var query = new SQLQuery(null, "UPDATE table SET a = 1 WHERE id = 1");
        // then
        Assertions.assertFalse(query.isDeleteUpdateDangerous());
    }

    @Test
    public void noDangerousDeleteShouldReturnNotDangerous() {
        // given
        var query = new SQLQuery(null, "DELETE FROM table SET a = 1 WHERE id = 1");
        // then
        Assertions.assertFalse(query.isDeleteUpdateDangerous());
    }

    @Test
    public void dangerousUpdateShouldReturnDangerous() {
        // given
        var query = new SQLQuery(null, "UPDATE table SET a = 1");
        // then
        Assertions.assertTrue(query.isDeleteUpdateDangerous());
    }

    @Test
    public void unrecognizedKeywordHintShouldNotBypassDangerousDeleteCheck() {
        var query = new SQLQuery(null, "DELETE FROM table");
        query.setFirstKeyword("UNRECOGNIZED_KEYWORD");

        Assertions.assertTrue(query.isDeleteUpdateDangerous());
    }

    @Test
    public void copyConstructorKeepsFirstKeywordForUnchangedText() {
        var source = new SQLQuery(null, "SELECT * FROM table");
        source.setFirstKeyword("SELECT");

        var copy = new SQLQuery(null, source.getText(), source);

        Assertions.assertEquals("SELECT", copy.getFirstKeyword());
    }

    @Test
    public void copyConstructorClearsFirstKeywordForChangedText() {
        var source = new SQLQuery(null, "SELECT * FROM table");
        source.setFirstKeyword("SELECT");

        var copy = new SQLQuery(null, "DELETE FROM table", source);

        Assertions.assertNull(copy.getFirstKeyword());
    }

    @Test
    public void resetKeepsFirstKeywordForOriginalText() {
        var query = new SQLQuery(null, "SELECT * FROM table");
        query.setFirstKeyword("SELECT");

        query.reset();

        Assertions.assertEquals("SELECT", query.getFirstKeyword());
        Assertions.assertFalse(query.mayBeDDLStatement());
    }

    @Test
    public void resetRestoresOriginalFirstKeywordAfterTextChange() {
        var query = new SQLQuery(null, "SELECT * FROM table");
        query.setFirstKeyword("SELECT");
        query.setText("DELETE FROM table WHERE id = 1");
        Assertions.assertNull(query.getFirstKeyword());

        query.reset();

        Assertions.assertEquals("SELECT", query.getFirstKeyword());
        Assertions.assertFalse(query.mayBeDDLStatement());
    }

    @Test
    public void copyAfterResetKeepsFirstKeyword() {
        var query = new SQLQuery(null, "SELECT * FROM table");
        query.setFirstKeyword("SELECT");
        query.reset();

        var copy = new SQLQuery(null, query.getText(), query);

        Assertions.assertEquals("SELECT", copy.getFirstKeyword());
        Assertions.assertFalse(copy.mayBeDDLStatement());
    }

    @Test
    public void changingOriginalTextInvalidatesKeywordAfterReset() {
        var query = new SQLQuery(null, "SELECT * FROM table");
        query.setFirstKeyword("SELECT");

        query.setOriginalText("DELETE FROM table", true);
        query.reset();

        Assertions.assertNull(query.getFirstKeyword());
        Assertions.assertTrue(query.mayBeDDLStatement());
    }

    @Test
    public void dangerousDeleteShouldReturnDangerous() {
        // given
        var query = new SQLQuery(null, "DELETE FROM table");
        // then
        Assertions.assertTrue(query.isDeleteUpdateDangerous());
    }

    @Test
    public void dropAfterBlockCommentShouldStillBeDangerous() {
        var query = new SQLQuery(null, "/* nightly maintenance */ DROP TABLE users");
        query.setFirstKeyword("DROP");

        Assertions.assertTrue(query.mayBeDDLStatement());
        Assertions.assertTrue(query.isDropDangerous());
    }

    @Test
    public void changingTextToDangerousDeleteShouldInvalidateKeywordHint() {
        var query = new SQLQuery(null, "SELECT * FROM table");
        query.setFirstKeyword("SELECT");
        Assertions.assertFalse(query.isDeleteUpdateDangerous());

        query.setText("DELETE FROM table");
        Assertions.assertNull(query.getFirstKeyword());
        Assertions.assertTrue(query.isDeleteUpdateDangerous());
    }

    @Test
    public void withDeleteShouldBeDangerous() {
        var query = new SQLQuery(null, "WITH deleted AS (SELECT id FROM table) DELETE FROM other_table");
        query.setFirstKeyword("WITH");

        Assertions.assertTrue(query.mayBeDDLStatement());
        Assertions.assertTrue(query.isDeleteUpdateDangerous());
    }

    @Test
    public void dropTableStatementShouldReturnTableDropType() {
        // given
        var query = new SQLQuery(null, "DROP table users");
        // then
        Assertions.assertTrue(query.isDropDangerous());
    }

    @Test
    public void dropSchemaStatementShouldReturnDropType() {
        // given
        var query = new SQLQuery(null, "DROP schema users");
        // then
        Assertions.assertTrue(query.isDropDangerous());
    }

    @Test
    public void allSelectStatementsShouldHaveSelectType() {
        for (String queryText : List.of(
            "SELECT * FROM test",
            "SELECT id FROM test UNION SELECT id FROM other_test",
            "(SELECT * FROM test)"
        )) {
            var query = new SQLQuery(null, queryText);
            Assertions.assertEquals(SQLQueryType.SELECT, query.getType(), queryText);
        }
    }

    @Test
    public void schemaChangingStatementsShouldHaveDdlType() {
        for (String queryText : List.of(
            "CREATE TABLE test (id INT)",
            "CREATE VIEW test_view AS SELECT 1",
            "CREATE INDEX test_index ON test (id)",
            "CREATE SCHEMA test_schema",
            "CREATE SEQUENCE test_sequence",
            "CREATE FUNCTION test_function() RETURNS INT RETURN 1",
            "CREATE PROCEDURE test_procedure() AS 'SELECT 1'",
            "ALTER TABLE test ADD name VARCHAR(10)",
            "ALTER VIEW test_view AS SELECT 2",
            "ALTER SEQUENCE test_sequence RESTART WITH 2",
            "DROP TABLE test"
        )) {
            var query = new SQLQuery(null, queryText);
            Assertions.assertEquals(SQLQueryType.DDL, query.getType(), queryText);
        }
    }

    @Test
    public void qualifiedDdlShouldExposeItsQualifiedObjectName() {
        for (String queryText : List.of(
            "CREATE TABLE test_catalog.test_schema.test (id INT)",
            "CREATE VIEW test_catalog.test_schema.test_view AS SELECT 1",
            "CREATE SEQUENCE test_catalog.test_schema.test_sequence",
            "CREATE SYNONYM test_catalog.test_schema.test_synonym FOR test",
            "CREATE FUNCTION test_catalog.test_schema.test_function() RETURNS INT RETURN 1",
            "CREATE PROCEDURE test_catalog.test_schema.test_procedure() AS 'SELECT 1'",
            "ALTER VIEW test_catalog.test_schema.test_view AS SELECT 2",
            "ALTER SEQUENCE test_catalog.test_schema.test_sequence RESTART WITH 2"
        )) {
            var query = new SQLQuery(null, queryText);
            var objectOperation = query.getObjectOperation();

            Assertions.assertNotNull(objectOperation, queryText);
            Assertions.assertEquals("test_catalog", objectOperation.qualifiedNameParts().get(0), queryText);
            Assertions.assertEquals("test_schema", objectOperation.qualifiedNameParts().get(1), queryText);
        }
    }

    @Test
    public void temporaryTableFallbackPreservesCreateOptions() {
        var operation = new SQLQuery(null, "CREATE TEMPORARY TABLE IF NOT EXISTS test.t (id INT)").getObjectOperation();
        Assertions.assertNotNull(operation);
        Assertions.assertTrue(operation.temporary());
        Assertions.assertTrue(operation.ifNotExists());
        Assertions.assertEquals(List.of("test", "t"), operation.qualifiedNameParts());
    }

    @Test
    public void deeplyQualifiedFunctionShouldPreserveItsFullName() {
        var query = new SQLQuery(null, "CREATE FUNCTION server.test_catalog.test_schema.test_function() " +
            "RETURNS INT RETURN 1");
        var objectOperation = query.getObjectOperation();

        Assertions.assertNotNull(objectOperation);
        Assertions.assertEquals(SQLObjectOperation.ObjectKind.FUNCTION, objectOperation.objectKind());
        Assertions.assertEquals(
            List.of("server", "test_catalog", "test_schema", "test_function"),
            objectOperation.qualifiedNameParts()
        );
        Assertions.assertNull(query.getEntityMetadata(false));
    }

    @Test
    public void createSchemaShouldExposeItsObjectOperation() {
        var query = new SQLQuery(null, "CREATE SCHEMA test_schema");
        var objectOperation = query.getObjectOperation();

        Assertions.assertNotNull(objectOperation);
        Assertions.assertEquals(SQLObjectOperation.Operation.CREATE, objectOperation.operation());
        Assertions.assertEquals(SQLObjectOperation.ObjectKind.SCHEMA, objectOperation.objectKind());
        Assertions.assertEquals(List.of("test_schema"), objectOperation.qualifiedNameParts());
        Assertions.assertNull(query.getEntityMetadata(false));
    }

    @Test
    public void qualifiedIndexShouldPreserveItsTableContainer() {
        var objectOperation = new SQLQuery(null, "CREATE INDEX test_index ON test_catalog.test_schema.test_table (id)")
            .getObjectOperation();

        Assertions.assertNotNull(objectOperation);
        Assertions.assertEquals(SQLObjectOperation.ObjectKind.INDEX, objectOperation.objectKind());
        Assertions.assertEquals(List.of("test_catalog", "test_schema", "test_index"), objectOperation.qualifiedNameParts());
    }

    @Test
    public void nullDialectQuotesShouldPreserveSeparatorsInsideQuotedFunctionName() {
        var dialect = new BasicSQLDialect() {
            @Nullable
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return null;
            }
        };
        var dataSource = Mockito.mock(DBPDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        var query = new SQLQuery(dataSource, "CREATE FUNCTION \"test.catalog\".test_schema.test_function() " +
            "RETURNS INT RETURN 1");
        var objectOperation = query.getObjectOperation();

        Assertions.assertNotNull(objectOperation);
        Assertions.assertEquals(
            List.of("\"test.catalog\"", "test_schema", "test_function"),
            objectOperation.qualifiedNameParts()
        );
    }

    @Test
    public void readOnlySelectStatementsShouldNotBeMutating() {
        for (String queryText : List.of(
            "SELECT * FROM test",
            "SELECT id FROM test UNION SELECT id FROM other_test",
            "WITH selected AS (SELECT * FROM test) SELECT * FROM selected",
            "(SELECT * FROM test)"
        )) {
            var query = new SQLQuery(null, queryText);
            Assertions.assertFalse(query.isMutatingStatement(), queryText);
            Assertions.assertFalse(query.isModifying(), queryText);
        }
    }

    @Test
    public void selectStatementShouldNotFailWhenMutationClassificationFails() {
        var query = new SQLQuery(
            null,
            "SELECT string_agg(x::text, ',' ORDER BY x) FILTER (WHERE true) FROM (VALUES (1), (2)) t(x)"
        );

        Assertions.assertFalse(query.isMutatingStatement());
        Assertions.assertFalse(query.isModifying());
    }

    @Test
    public void modifyingSelectStatementsShouldBeMutating() {
        for (String queryText : List.of(
            "SELECT * INTO copy FROM test",
            "SELECT * FROM (SELECT * INTO copy FROM test) nested",
            "WITH changed AS (DELETE FROM test RETURNING *) SELECT * FROM changed",
            "WITH changed AS (INSERT INTO test VALUES (1) RETURNING *) SELECT * FROM changed",
            "WITH changed AS (UPDATE test SET id = 1 RETURNING *) SELECT * FROM changed",
            "WITH safe AS (SELECT 1), changed AS (DELETE FROM test RETURNING *) SELECT * FROM safe",
            "SELECT 1 ORDER BY (WITH changed AS (DELETE FROM test RETURNING *) SELECT count(*) FROM changed)",
            "SELECT 1 UNION SELECT 2 " +
                "ORDER BY (WITH changed AS (DELETE FROM test RETURNING *) SELECT count(*) FROM changed)",
            "SELECT 1 GROUP BY (WITH changed AS (DELETE FROM test RETURNING *) SELECT count(*) FROM changed)"
        )) {
            var query = new SQLQuery(null, queryText);
            Assertions.assertTrue(query.isMutatingStatement(), queryText);
            Assertions.assertTrue(query.isModifying(), queryText);
        }

        var lockingQuery = new SQLQuery(null, "SELECT * FROM test FOR UPDATE");
        Assertions.assertFalse(lockingQuery.isMutatingStatement());
        Assertions.assertTrue(lockingQuery.isModifying());
    }

}
