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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.firebird.edit.FireBirdTableColumnManager;
import org.jkiss.dbeaver.ext.firebird.edit.FireBirdTableManager;
import org.jkiss.dbeaver.ext.generic.edit.GenericIndexManager;
import org.jkiss.dbeaver.ext.generic.edit.GenericPrimaryKeyManager;
import org.jkiss.dbeaver.ext.generic.model.ConstraintKeysCache;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndexColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericUniqueKey;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

public class FireBirdTableConstraintTest extends DBeaverUnitTest {

    private final FireBirdTableManager manager = new FireBirdTableManager();

    @Test
    public void extractsConditionFromCheckSource() {
        Assertions.assertEquals("PRICE >= 0", FireBirdTableConstraint.extractCheckCondition("CHECK (PRICE >= 0)"));
        // The keyword keeps the case written by the user
        Assertions.assertEquals(
            "(PRICE * QTY) < 1000 AND NAME <> ''",
            FireBirdTableConstraint.extractCheckCondition("check ((PRICE * QTY) < 1000 AND NAME <> '')"));
        Assertions.assertEquals("QTY > 0", FireBirdTableConstraint.extractCheckCondition("  CHECK(QTY > 0)\n"));
        Assertions.assertNull(FireBirdTableConstraint.extractCheckCondition(null));
    }

    @Test
    public void keepsParenthesesThatDoNotEncloseTheWholeCondition() {
        // The first parenthesis closes before the end, so it must not be stripped
        Assertions.assertEquals(
            "(A > 0) AND (B > 0)",
            FireBirdTableConstraint.extractCheckCondition("CHECK ((A > 0) AND (B > 0))"));
        Assertions.assertEquals(
            "(A > 0) AND (B > 0)",
            FireBirdTableConstraint.extractCheckCondition("CHECK (A > 0) AND (B > 0)"));
        // Parentheses inside string literals and quoted names are ignored
        Assertions.assertEquals(
            "NAME <> ')' AND \"Col)\" > 0",
            FireBirdTableConstraint.extractCheckCondition("CHECK (NAME <> ')' AND \"Col)\" > 0)"));
    }

    @Test
    public void keepsLineBreakAfterTrailingLineComment() {
        // The closing parenthesis added in DDL must not end up inside the comment
        Assertions.assertEquals(
            "PRICE >= 0 -- disallow negative prices\n",
            FireBirdTableConstraint.extractCheckCondition("CHECK (PRICE >= 0 -- disallow negative prices\n)"));
        // Parentheses inside comments are ignored, a comment marker inside a literal is not a comment
        Assertions.assertEquals(
            "A > 0 /* ) */ AND B <> '--'",
            FireBirdTableConstraint.extractCheckCondition("CHECK (A > 0 /* ) */ AND B <> '--')"));
        Assertions.assertEquals(
            "A > 0 -- )\nAND B > 0",
            FireBirdTableConstraint.extractCheckCondition("CHECK (A > 0 -- )\nAND B > 0)"));
    }

    @Test
    public void skipsAlternativeQuotedLiterals() {
        // The apostrophe inside the literal must not pair with the one in the comment
        Assertions.assertEquals(
            "TXT <> q'{Bob's}' -- don't allow Bob\n",
            FireBirdTableConstraint.extractCheckCondition("CHECK (TXT <> q'{Bob's}' -- don't allow Bob\n)"));
        // Any other delimiter closes the literal itself, parentheses inside the literal are ignored
        Assertions.assertEquals(
            "A = Q'!it's ) !' AND B > 0",
            FireBirdTableConstraint.extractCheckCondition("CHECK (A = Q'!it's ) !' AND B > 0)"));
        // A name ending in q followed by a literal is no alternative literal
        Assertions.assertEquals(
            "SEQ'X' IS NOT NULL",
            FireBirdTableConstraint.extractCheckCondition("CHECK (SEQ'X' IS NOT NULL)"));
    }

    @Test
    public void addsCommaAfterCheckWithLineCommentInTableDdl() throws Exception {
        String check = "CONSTRAINT CK CHECK (PRICE >= 0 -- note\n)";
        Assertions.assertEquals(
            "CREATE TABLE T (\n\tPRICE INTEGER,\n\t" + check + ",\n\tCHECK (PRICE < 10)\n)",
            createTable(false, "PRICE INTEGER", check, "CHECK (PRICE < 10)"));
        Assertions.assertEquals(
            "CREATE TABLE T (\n\tPRICE INTEGER,\n\t" + check + ", -- remark\n\tCHECK (PRICE < 10)\n)",
            createTable(false, "PRICE INTEGER", check + " -- remark", "CHECK (PRICE < 10)"));
    }

    @Test
    public void insertsCommaBeforeConsecutiveTrailingComments() throws Exception {
        Assertions.assertEquals(
            "CREATE TABLE T (\n\tQTY INTEGER DEFAULT 0, -- first\n-- second\n" +
                "\tCHECK (QTY > 0 -- inside\n), -- first\n  -- second\n\n\tCHECK (QTY < 10)\n)",
            createTable(false, "QTY INTEGER DEFAULT 0 -- first\n-- second",
                "CHECK (QTY > 0 -- inside\n) -- first\r\n  -- second\n", "CHECK (QTY < 10)"));
    }

    @Test
    public void ignoresCommentMarkersInsideCheckExpressions() throws Exception {
        for (String declaration : List.of(
            "CHECK (PRICE >= 0 /* -- note */)",
            "CHECK (PRICE >= 0 /* outer /* -- note */)",
            "CHECK (TXT <> q'{Bob's--here}')"
        )) {
            Assertions.assertEquals("CREATE TABLE T (\n\t" + declaration + ",\n\tCHECK (QTY > 0)\n)",
                createTable(false, declaration, "CHECK (QTY > 0)"));
            Assertions.assertEquals("CREATE TABLE T ( " + declaration + ")", createTable(true, declaration));
        }
    }

    @Test
    public void compactDdlKeepsTheRestOfTheCheckAfterLineComments() throws Exception {
        Assertions.assertEquals(
            "CREATE TABLE T ( PRICE INTEGER, CONSTRAINT CK CHECK (PRICE >= 0 AND QTY > 0 ), CHECK (PRICE >= 0 ))",
            createTable(true, "PRICE INTEGER-- note", "CONSTRAINT CK CHECK (PRICE >= 0-- note\nAND QTY > 0-- stock\r\n) -- end",
                "CHECK (PRICE >= 0 -- note\r)"));
    }

    @Test
    public void createsCheckBeforeSeparateIndexAndKeepsSqlAfterBlockComment() throws Exception {
        FireBirdTable table = Mockito.mock(FireBirdTable.class);
        FireBirdDataSource source = Mockito.mock(FireBirdDataSource.class);
        FireBirdSQLDialect dialect = Mockito.mock(FireBirdSQLDialect.class);
        Mockito.when(dialect.getQuotedIdentifier(Mockito.anyString(), Mockito.anyBoolean(), Mockito.anyBoolean()))
            .thenAnswer(invocation -> invocation.getArgument(0));
        Mockito.when(source.getSQLDialect()).thenReturn(dialect);
        Mockito.when(table.getDataSource()).thenReturn(source);
        Mockito.when(table.getFullyQualifiedName(Mockito.any())).thenReturn("T");
        Mockito.when(table.isPersisted()).thenReturn(true);
        FireBirdTableColumn price = Mockito.mock(FireBirdTableColumn.class);
        Mockito.when(price.getName()).thenReturn("PRICE");
        Mockito.when(price.getTable()).thenReturn(table);
        Mockito.when(price.getParentObject()).thenReturn(table);
        Mockito.when(price.getDataSource()).thenReturn(source);
        Mockito.when(price.getDomainName()).thenReturn("INTEGER");
        String condition = "PRICE >= 0 /* marker /* */ -- comment\nAND PRICE < 10";
        var check = new FireBirdTableConstraint(table, "CK_PRICE", DBSEntityConstraintType.CHECK, condition, true);
        var index = new GenericTableIndex(table, true, null, 0, "IX_PRICE", DBSIndexType.OTHER, true);
        index.addColumn(new GenericTableIndexColumn(index, price, 1, true));

        Map<String, Object> options = Map.of(DBPScriptObject.OPTION_SCRIPT_FORMAT_COMPACT, true);
        var command = manager.makeCreateCommand(table, options);
        command.aggregateCommand(new GenericIndexManager().makeCreateCommand(index, options));
        command.aggregateCommand(new GenericPrimaryKeyManager().makeCreateCommand(check, options));
        command.aggregateCommand(new FireBirdTableColumnManager().makeCreateCommand(price, options));
        var actions = command.getPersistActions(new VoidProgressMonitor(), Mockito.mock(DBCExecutionContext.class), options);
        Assertions.assertNotNull(actions);
        Assertions.assertEquals(2, actions.length);
        Assertions.assertEquals(
            "CREATE TABLE T ( PRICE INTEGER, CONSTRAINT CK_PRICE CHECK(PRICE >= 0 /* marker /* */ AND PRICE < 10))",
            actions[0].getScript());
        Assertions.assertEquals("CREATE INDEX IX_PRICE ON T (PRICE)", actions[1].getScript());
    }

    @NotNull
    private String createTable(boolean compact, @NotNull String... declarations) throws Exception {
        FireBirdTable table = Mockito.mock(FireBirdTable.class);
        Mockito.when(table.getFullyQualifiedName(Mockito.any())).thenReturn("T");
        Mockito.when(table.isPersisted()).thenReturn(true);
        Map<String, Object> options = Map.of(DBPScriptObject.OPTION_SCRIPT_FORMAT_COMPACT, compact);
        var command = manager.makeCreateCommand(table, options);
        var monitor = new VoidProgressMonitor();
        GenericPrimaryKeyManager keys = new GenericPrimaryKeyManager();
        for (String declaration : declarations) {
            GenericUniqueKey key = Mockito.mock(GenericUniqueKey.class);
            var child = Mockito.spy(keys.makeCreateCommand(key, options));
            Mockito.doReturn(declaration).when(child).getNestedDeclaration(Mockito.eq(monitor), Mockito.eq(table), Mockito.anyMap());
            command.getObjectCommands().put(key, child);
        }
        var actions = command.getPersistActions(monitor, Mockito.mock(DBCExecutionContext.class), options);
        Assertions.assertNotNull(actions);
        Assertions.assertEquals(1, actions.length);
        return actions[0].getScript().replace("\r\n", "\n");
    }

    @Test
    public void checkConstraintDoesNotMakeColumnUnique() {
        GenericTableBase table = Mockito.mock(GenericTableBase.class);
        GenericStructContainer container = Mockito.mock(GenericStructContainer.class);
        ConstraintKeysCache cache = Mockito.mock(ConstraintKeysCache.class);
        Mockito.when(table.getContainer()).thenReturn(container);
        Mockito.when(container.getConstraintKeysCache()).thenReturn(cache);
        FireBirdTableColumn column = Mockito.mock(FireBirdTableColumn.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doReturn(table).when(column).getTable();

        GenericUniqueKey check = constraintWithColumn(column, DBSEntityConstraintType.CHECK);
        Mockito.when(cache.getCachedObjects(table)).thenReturn(List.of(check));
        Assertions.assertFalse(column.isInUniqueKey());

        GenericUniqueKey unique = constraintWithColumn(column, DBSEntityConstraintType.UNIQUE_KEY);
        Mockito.when(cache.getCachedObjects(table)).thenReturn(List.of(check, unique));
        Assertions.assertTrue(column.isInUniqueKey());
    }

    @Test
    public void readsConstraintTypes() throws Exception {
        FireBirdMetaModel metaModel = new FireBirdMetaModel();
        Assertions.assertEquals(DBSEntityConstraintType.CHECK, metaModel.getUniqueConstraintType(constraintRow("CHECK      ")));
        Assertions.assertEquals(DBSEntityConstraintType.PRIMARY_KEY, metaModel.getUniqueConstraintType(constraintRow("PRIMARY KEY")));
        Assertions.assertEquals(DBSEntityConstraintType.UNIQUE_KEY, metaModel.getUniqueConstraintType(constraintRow("UNIQUE     ")));
        Assertions.assertTrue(metaModel.supportsCheckConstraints());
    }

    @Test
    public void createsCheckConstraintWithCondition() throws Exception {
        GenericTableBase table = Mockito.mock(GenericTableBase.class);
        Mockito.when(table.getDataSource()).thenReturn(Mockito.mock(GenericDataSource.class));
        JDBCResultSet resultSet = Mockito.mock(JDBCResultSet.class);
        Mockito.when(resultSet.getString("CHECK_SOURCE")).thenReturn("CHECK (PRICE >= 0)");

        GenericUniqueKey constraint = new FireBirdMetaModel()
            .createConstraintImpl(table, "CK_PRICE", DBSEntityConstraintType.CHECK, resultSet, true);

        FireBirdTableConstraint check = Assertions.assertInstanceOf(FireBirdTableConstraint.class, constraint);
        Assertions.assertEquals("PRICE >= 0", check.getCheckConstraintDefinition());
        Assertions.assertTrue(new FireBirdTableConstraint.CheckConstraintValidator().isValidValue(check, null));
    }

    @Test
    public void createsNewConstraintThatCanBecomeCheckConstraint() {
        GenericTableBase table = Mockito.mock(GenericTableBase.class);
        Mockito.when(table.getDataSource()).thenReturn(Mockito.mock(GenericDataSource.class));

        // A constraint created in the UI starts as primary key without a result set
        GenericUniqueKey constraint = new FireBirdMetaModel()
            .createConstraintImpl(table, "NEW_CONSTRAINT", DBSEntityConstraintType.PRIMARY_KEY, null, false);

        FireBirdTableConstraint check = Assertions.assertInstanceOf(FireBirdTableConstraint.class, constraint);
        Assertions.assertNull(check.getCheckConstraintDefinition());
        Assertions.assertFalse(new FireBirdTableConstraint.CheckConstraintValidator().isValidValue(check, null));

        check.setConstraintType(DBSEntityConstraintType.CHECK);
        check.setCheckConstraintDefinition("PRICE >= 0 -- nonnegative");
        Assertions.assertEquals("PRICE >= 0 -- nonnegative\n", check.getCheckConstraintDefinition());
        check.setCheckConstraintDefinition(check.getCheckConstraintDefinition());
        Assertions.assertEquals("PRICE >= 0 -- nonnegative\n", check.getCheckConstraintDefinition());
        check.setCheckConstraintDefinition("TXT <> '--'");
        Assertions.assertEquals("TXT <> '--'", check.getCheckConstraintDefinition());
        check.setCheckConstraintDefinition(null);
        Assertions.assertNull(check.getCheckConstraintDefinition());
    }

    @NotNull
    private GenericUniqueKey constraintWithColumn(@NotNull GenericTableColumn column, @NotNull DBSEntityConstraintType type) {
        GenericUniqueKey key = Mockito.mock(GenericUniqueKey.class);
        Mockito.when(key.getConstraintType()).thenReturn(type);
        Mockito.when(key.hasColumn(column)).thenReturn(true);
        return key;
    }

    @NotNull
    private JDBCResultSet constraintRow(@NotNull String constraintType) throws Exception {
        JDBCResultSet resultSet = Mockito.mock(JDBCResultSet.class);
        Mockito.when(resultSet.getString("CONSTRAINT_TYPE")).thenReturn(constraintType);
        return resultSet;
    }
}
