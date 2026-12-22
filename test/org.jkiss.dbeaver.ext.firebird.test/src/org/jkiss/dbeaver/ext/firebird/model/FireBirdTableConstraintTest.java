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
import org.jkiss.dbeaver.ext.firebird.edit.FireBirdTableManager;
import org.jkiss.dbeaver.ext.generic.model.ConstraintKeysCache;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericUniqueKey;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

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
    public void addsCommaAfterCheckWithLineCommentInTableDdl() {
        FireBirdSQLDialect dialect = new FireBirdSQLDialect();
        // The comment is inside the CHECK condition, so the comma goes after the closing parenthesis
        StringBuilder query = new StringBuilder("CREATE TABLE T (\n\tPRICE INTEGER,\n\tCONSTRAINT CK CHECK (PRICE >= 0 -- note\n)");
        manager.appendDeclarationSeparator(query, dialect, 0);
        Assertions.assertEquals("CREATE TABLE T (\n\tPRICE INTEGER,\n\tCONSTRAINT CK CHECK (PRICE >= 0 -- note\n),", query.toString());
        // A comment trailing the last declaration still gets the comma before it
        query = new StringBuilder("CREATE TABLE T (\n\tCONSTRAINT CK CHECK (PRICE >= 0 -- note\n) -- remark");
        manager.appendDeclarationSeparator(query, dialect, 0);
        Assertions.assertEquals("CREATE TABLE T (\n\tCONSTRAINT CK CHECK (PRICE >= 0 -- note\n), -- remark", query.toString());
    }

    @Test
    public void insertsCommaBeforeConsecutiveTrailingComments() {
        FireBirdSQLDialect dialect = new FireBirdSQLDialect();
        StringBuilder query = new StringBuilder("CREATE TABLE T (QTY INTEGER DEFAULT 0 -- first\n-- second");
        int start = manager.appendDeclarationSeparator(query, dialect, 0);
        Assertions.assertEquals("CREATE TABLE T (QTY INTEGER DEFAULT 0, -- first\n-- second", query.toString());

        query.append("\nCHECK (QTY > 0 -- inside\n) -- first\r\n  -- second\n");
        manager.appendDeclarationSeparator(query, dialect, start);
        Assertions.assertEquals("\nCHECK (QTY > 0 -- inside\n), -- first\r\n  -- second\n", query.substring(start));
    }

    @Test
    public void ignoresCommentMarkersInsideCheckExpressions() {
        FireBirdSQLDialect dialect = new FireBirdSQLDialect();
        for (String declaration : List.of(
            "CHECK (PRICE >= 0 /* -- note */)",
            "CHECK (PRICE >= 0 /* outer /* nested */ -- note */)",
            "CHECK (TXT <> q'{Bob's--here}')"
        )) {
            StringBuilder query = new StringBuilder("CREATE TABLE T (PRICE INTEGER, ");
            int start = query.length();
            query.append(declaration);
            manager.appendDeclarationSeparator(query, dialect, start);
            Assertions.assertEquals(declaration + ",", query.substring(start));
            Assertions.assertEquals(declaration, manager.getCompactDeclaration(declaration, dialect));
        }
    }

    @Test
    public void compactDdlKeepsTheRestOfTheCheckAfterLineComments() {
        FireBirdSQLDialect dialect = new FireBirdSQLDialect();
        Assertions.assertEquals(
            "CONSTRAINT CK CHECK (PRICE >= 0 AND QTY > 0 )",
            manager.getCompactDeclaration("CONSTRAINT CK CHECK (PRICE >= 0-- note\nAND QTY > 0-- stock\r\n) -- end", dialect));
        Assertions.assertEquals("PRICE INTEGER", manager.getCompactDeclaration("PRICE INTEGER-- note", dialect));
        Assertions.assertEquals("CHECK (PRICE >= 0 )", manager.getCompactDeclaration("CHECK (PRICE >= 0 -- note\r)", dialect));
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
