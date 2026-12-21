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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

/**
 * Unit tests for {@link MySQLGrant}: object matching, column privileges, emptiness/relevance checks.
 */
public class MySQLGrantTest extends DBeaverUnitTest {

    private static final MySQLUser USER = new MySQLUser(null, null);

    @NotNull
    private static MySQLPrivilege priv(@NotNull String name, @NotNull MySQLPrivilege.Kind kind) {
        return new MySQLPrivilege(null, name, "Tables", "", kind);
    }

    @NotNull
    private static MySQLPrivilege object(@NotNull String name) {
        return priv(name, MySQLPrivilege.Kind.OBJECTS);
    }

    @NotNull
    private static MySQLGrant tableGrant(
        @NotNull String catalog,
        @NotNull String table,
        @NotNull List<MySQLPrivilege> privileges,
        boolean grantOption
    ) {
        return new MySQLGrant(
            USER, new ArrayList<>(privileges), catalog, table, false, grantOption, MySQLGrant.ObjectType.TABLE);
    }

    @NotNull
    private static MySQLGrant procedureGrant(@NotNull String catalog, @NotNull String name, @NotNull MySQLGrant.ObjectType type) {
        return new MySQLGrant(USER, List.of(object("EXECUTE")), catalog, name, false, false, type);
    }

    @NotNull
    private static MySQLCatalog catalog(@NotNull String name) {
        MySQLCatalog catalog = Mockito.mock(MySQLCatalog.class);
        Mockito.when(catalog.getName()).thenReturn(name);
        return catalog;
    }

    @NotNull
    private static MySQLTableBase table(@NotNull String name) {
        MySQLTableBase table = Mockito.mock(MySQLTableBase.class);
        Mockito.when(table.getName()).thenReturn(name);
        return table;
    }

    @NotNull
    private static MySQLProcedure procedure(@NotNull String name, @NotNull DBSProcedureType type) {
        MySQLProcedure procedure = Mockito.mock(MySQLProcedure.class);
        Mockito.when(procedure.getName()).thenReturn(name);
        Mockito.when(procedure.getProcedureType()).thenReturn(type);
        return procedure;
    }

    // ---- catalog matching ----

    @Test
    public void matchesCatalogByName() {
        MySQLGrant grant = tableGrant("mydb", "t", List.of(object("SELECT")), false);
        Assertions.assertTrue(grant.matches(catalog("mydb")));
        Assertions.assertFalse(grant.matches(catalog("otherdb")));
    }

    @Test
    public void matchesCatalogCaseInsensitively() {
        // Catalog names are matched case-insensitively (SQLUtils.matchesLike), consistent with table matching
        MySQLGrant grant = tableGrant("mydb", "t", List.of(object("SELECT")), false);
        Assertions.assertTrue(grant.matches(catalog("MYDB")));
    }

    @Test
    public void globalGrantMatchesNullCatalogOnly() {
        MySQLGrant global = tableGrant("*", "*", List.of(object("SELECT")), false);
        Assertions.assertTrue(global.isAllCatalogs());
        Assertions.assertTrue(global.matches((MySQLCatalog) null));
        // A global grant deliberately does not match a concrete catalog
        Assertions.assertFalse(global.matches(catalog("mydb")));
    }

    @Test
    public void nonGlobalGrantDoesNotMatchNullCatalog() {
        MySQLGrant grant = tableGrant("mydb", "t", List.of(object("SELECT")), false);
        Assertions.assertFalse(grant.matches((MySQLCatalog) null));
    }

    // ---- table matching ----

    @Test
    public void matchesTableCaseInsensitively() {
        MySQLGrant grant = tableGrant("mydb", "MyTable", List.of(object("SELECT")), false);
        Assertions.assertTrue(grant.matches(table("mytable")));
        Assertions.assertFalse(grant.matches(table("other")));
    }

    @Test
    public void allTablesGrantMatchesNullTable() {
        MySQLGrant grant = tableGrant("mydb", "*", List.of(object("SELECT")), false);
        Assertions.assertTrue(grant.isAllTables());
        Assertions.assertTrue(grant.matches((MySQLTableBase) null));
    }

    @Test
    public void procedureGrantDoesNotMatchTable() {
        MySQLGrant grant = procedureGrant("mydb", "myproc", MySQLGrant.ObjectType.PROCEDURE);
        Assertions.assertFalse(grant.matches(table("myproc")));
    }

    // ---- procedure matching ----

    @Test
    public void matchesProcedureByTypeAndName() {
        MySQLGrant grant = procedureGrant("mydb", "myproc", MySQLGrant.ObjectType.PROCEDURE);
        Assertions.assertTrue(grant.matchesProcedure(procedure("MyProc", DBSProcedureType.PROCEDURE)));
        Assertions.assertFalse(grant.matchesProcedure(procedure("other", DBSProcedureType.PROCEDURE)));
    }

    @Test
    public void functionGrantDoesNotMatchProcedureOfSameName() {
        MySQLGrant grant = procedureGrant("mydb", "f", MySQLGrant.ObjectType.FUNCTION);
        Assertions.assertTrue(grant.matchesProcedure(procedure("f", DBSProcedureType.FUNCTION)));
        Assertions.assertFalse(grant.matchesProcedure(procedure("f", DBSProcedureType.PROCEDURE)));
    }

    @Test
    public void tableGrantNeverMatchesProcedure() {
        MySQLGrant grant = tableGrant("mydb", "t", List.of(object("SELECT")), false);
        Assertions.assertFalse(grant.matchesProcedure(procedure("t", DBSProcedureType.PROCEDURE)));
        Assertions.assertFalse(grant.matchesProcedure(null));
    }

    // ---- isStatic / isAllCatalogs / isAllTables ----

    @Test
    public void isStaticForGlobalOrEmptyCatalog() {
        Assertions.assertTrue(tableGrant("*", "*", List.of(object("SELECT")), false).isStatic());
        Assertions.assertFalse(tableGrant("mydb", "t", List.of(object("SELECT")), false).isStatic());
    }

    // ---- emptiness ----

    @Test
    public void isEmptyOnlyWhenNothingGranted() {
        Assertions.assertTrue(tableGrant("mydb", "t", List.of(), false).isEmpty());
        Assertions.assertFalse(tableGrant("mydb", "t", List.of(object("SELECT")), false).isEmpty());
        Assertions.assertFalse(tableGrant("mydb", "t", List.of(), true).isEmpty());
    }

    @Test
    public void grantWithOnlyColumnPrivilegesIsNotEmpty() {
        MySQLGrant grant = tableGrant("mydb", "t", List.of(), false);
        grant.addColumnPrivilege(object("SELECT"), "col1");
        Assertions.assertFalse(grant.isEmpty());
    }

    // ---- hasNonAdminPrivileges (regression: column-only grants must count) ----

    @Test
    public void hasNonAdminPrivilegesForTablePrivilege() {
        Assertions.assertTrue(tableGrant("mydb", "t", List.of(object("SELECT")), false).hasNonAdminPrivileges());
    }

    @Test
    public void hasNoNonAdminPrivilegesForAdminOnly() {
        MySQLGrant grant = tableGrant("mydb", "t", List.of(priv("SUPER", MySQLPrivilege.Kind.ADMIN)), false);
        Assertions.assertFalse(grant.hasNonAdminPrivileges());
    }

    @Test
    public void hasNonAdminPrivilegesForColumnOnlyGrant() {
        // Regression: a column-only grant keeps its privilege in the column map. If this is not
        // counted, processGrants() treats the grant as empty and drops the column grant entirely.
        MySQLGrant grant = tableGrant("mydb", "t", List.of(), false);
        grant.addColumnPrivilege(object("SELECT"), "col1");
        Assertions.assertTrue(grant.hasNonAdminPrivileges());
    }

    // ---- column privileges: case-insensitive, original case preserved ----

    @Test
    public void columnPrivilegePreservesOriginalCaseButMatchesCaseInsensitively() {
        MySQLPrivilege select = object("SELECT");
        MySQLGrant grant = tableGrant("mydb", "t", List.of(), false);
        grant.addColumnPrivilege(select, "MyColumn");
        Assertions.assertTrue(grant.hasColumnPrivilege(select, "mycolumn"));
        Assertions.assertTrue(grant.hasColumnPrivileges("MYCOLUMN"));
        Assertions.assertEquals("MyColumn", grant.getColumnPrivileges().get(select).iterator().next());
    }

    @Test
    public void addColumnPrivilegeIsIdempotentIgnoringCase() {
        MySQLPrivilege select = object("SELECT");
        MySQLGrant grant = tableGrant("mydb", "t", List.of(), false);
        grant.addColumnPrivilege(select, "col");
        grant.addColumnPrivilege(select, "COL");
        Assertions.assertEquals(1, grant.getColumnPrivileges().get(select).size());
    }

    @Test
    public void removeColumnPrivilegeDropsPrivilegeWhenLastColumnGone() {
        MySQLPrivilege select = object("SELECT");
        MySQLGrant grant = tableGrant("mydb", "t", List.of(), false);
        grant.addColumnPrivilege(select, "col");
        grant.removeColumnPrivilege(select, "COL");
        Assertions.assertFalse(grant.getColumnPrivileges().containsKey(select));
        Assertions.assertFalse(grant.hasColumnPrivilege(select, "col"));
    }

    @Test
    public void objectSpecUsesStoredWildcardSchema() {
        // A `tenant\_%`.* grant shows up under tenant_1, but must be revoked by its stored pattern
        MySQLGrant grant = tableGrant("tenant\\_%", "*", List.of(object("SELECT")), false);
        Assertions.assertTrue(grant.matches(catalog("tenant_1")));
        Assertions.assertEquals("`tenant\\_%`.*", grant.getObjectSpec());
    }

    @Test
    public void objectSpecForTableAndRoutineGrants() {
        Assertions.assertEquals("`mydb`.`t`", tableGrant("mydb", "t", List.of(), false).getObjectSpec());
        Assertions.assertEquals(
            "PROCEDURE `mydb`.`p`", procedureGrant("mydb", "p", MySQLGrant.ObjectType.PROCEDURE).getObjectSpec());
        Assertions.assertEquals(
            "FUNCTION `mydb`.`f`", procedureGrant("mydb", "f", MySQLGrant.ObjectType.FUNCTION).getObjectSpec());
    }

    @Test
    public void objectSpecEscapesBackticks() {
        Assertions.assertEquals("`my``db`.`t``1`", tableGrant("my`db", "t`1", List.of(), false).getObjectSpec());
    }

    @NotNull
    private static MySQLUser userWithLowerCaseTableNames(int lowerCaseTableNames) {
        MySQLDialect dialect = Mockito.mock(MySQLDialect.class);
        Mockito.when(dialect.useCaseInsensitiveNameLookup()).thenReturn(lowerCaseTableNames != 0);
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        return new MySQLUser(dataSource, null);
    }

    @Test
    public void tableAndSchemaMatchingIsCaseSensitiveWhenServerIs() {
        // lower_case_table_names=0: Foo and foo are different tables (and schemas) with distinct grants
        MySQLUser user = userWithLowerCaseTableNames(0);
        MySQLGrant grant = new MySQLGrant(user, new ArrayList<>(), "MyDb", "Foo", false, false, MySQLGrant.ObjectType.TABLE);
        Assertions.assertTrue(grant.matches(table("Foo")));
        Assertions.assertFalse(grant.matches(table("foo")));
        Assertions.assertTrue(grant.matches(catalog("MyDb")));
        Assertions.assertFalse(grant.matches(catalog("mydb")));
    }

    @Test
    public void tableAndSchemaMatchingIgnoresCaseWhenServerDoes() {
        MySQLUser user = userWithLowerCaseTableNames(1);
        MySQLGrant grant = new MySQLGrant(user, new ArrayList<>(), "MyDb", "Foo", false, false, MySQLGrant.ObjectType.TABLE);
        Assertions.assertTrue(grant.matches(table("foo")));
        Assertions.assertTrue(grant.matches(catalog("mydb")));
    }

    @Test
    public void caseSensitiveSchemaMatchingKeepsWildcards() {
        MySQLGrant grant = new MySQLGrant(
            userWithLowerCaseTableNames(0), new ArrayList<>(), "Tenant\\_%", "*", false, false, MySQLGrant.ObjectType.TABLE);
        Assertions.assertTrue(grant.matches(catalog("Tenant_1")));
        Assertions.assertFalse(grant.matches(catalog("tenant_1")));
        Assertions.assertFalse(grant.matches(catalog("TenantX1")));
    }

    @Test
    public void expandAllPrivilegesAllowsRevokingOnePrivilege() {
        MySQLPrivilege select = object("SELECT");
        MySQLPrivilege insert = object("INSERT");
        MySQLPrivilege grantOption = new MySQLPrivilege(null, MySQLPrivilege.GRANT_PRIVILEGE, "Tables", "", MySQLPrivilege.Kind.OBJECTS);
        MySQLGrant grant = new MySQLGrant(USER, new ArrayList<>(), "mydb", "*", true, false, MySQLGrant.ObjectType.TABLE);
        grant.expandAllPrivileges(List.of(select, insert, grantOption));
        grant.removePrivilege(select);
        Assertions.assertFalse(grant.isAllPrivileges());
        Assertions.assertEquals(List.of(insert), List.of(grant.getPrivileges()));
    }

    @Test
    public void expandAllPrivilegesKeepsExplicitGrantUntouched() {
        MySQLPrivilege select = object("SELECT");
        MySQLGrant grant = tableGrant("mydb", "t", List.of(select), false);
        grant.expandAllPrivileges(List.of(select, object("INSERT")));
        Assertions.assertEquals(List.of(select), List.of(grant.getPrivileges()));
    }

    @Test
    public void wildcardSchemaPatternForPatternGrantShownUnderConcreteSchema() {
        MySQLGrant grant = tableGrant("tenant\\_%", "*", List.of(object("SELECT")), false);
        Assertions.assertEquals("tenant\\_%", grant.getWildcardSchemaPattern(catalog("tenant_1")));
    }

    @Test
    public void noWildcardSchemaPatternForOrdinaryGrants() {
        Assertions.assertNull(tableGrant("mydb", "*", List.of(), false).getWildcardSchemaPattern(catalog("mydb")));
        // Table-level and routine grants can't use schema wildcards
        Assertions.assertNull(tableGrant("mydb", "t", List.of(), false).getWildcardSchemaPattern(catalog("mydb")));
        Assertions.assertNull(
            procedureGrant("mydb", "p", MySQLGrant.ObjectType.PROCEDURE).getWildcardSchemaPattern(catalog("mydb")));
        Assertions.assertNull(tableGrant("*", "*", List.of(), false).getWildcardSchemaPattern(catalog("mydb")));
    }

    @Test
    public void escapeSchemaWildcardsOfConcreteSchema() {
        Assertions.assertEquals("tenant\\_1", MySQLGrant.escapeSchemaWildcards("tenant_1"));
        Assertions.assertEquals("a\\%b\\_c", MySQLGrant.escapeSchemaWildcards("a%b_c"));
        Assertions.assertEquals("mydb", MySQLGrant.escapeSchemaWildcards("mydb"));
    }

    @Test
    public void escapedSchemaGrantAppliesToConcreteSchemaOnly() {
        // GRANT ... ON `tenant\_1`.* is stored as tenant\_1: it covers tenant_1 but not tenantX1
        MySQLGrant grant = tableGrant(MySQLGrant.escapeSchemaWildcards("tenant_1"), "*", List.of(object("SELECT")), false);
        Assertions.assertTrue(grant.matches(catalog("tenant_1")));
        Assertions.assertFalse(grant.matches(catalog("tenantX1")));
        // Revokes address the stored escaped row
        Assertions.assertEquals("tenant\\_1", grant.getWildcardSchemaPattern(catalog("tenant_1")));
    }

    @NotNull
    private static MySQLUser userWithPartialRevokes(int lowerCaseTableNames) {
        MySQLUser user = userWithLowerCaseTableNames(lowerCaseTableNames);
        Mockito.when(user.getDataSource().isPartialRevokes()).thenReturn(true);
        return user;
    }

    @Test
    public void matchingSchemaPatternsAreReadOnlyEvenWhenAnExactGrantExists() {
        MySQLCatalog schema = catalog("tenant1");
        MySQLGrant pattern = tableGrant("tenant%", "*", List.of(object("SELECT")), true);
        MySQLGrant direct = tableGrant("tenant1", "*", List.of(object("UPDATE")), false);
        Assertions.assertTrue(pattern.matches(schema));
        Assertions.assertTrue(pattern.matches(catalog("tenant2")));
        Assertions.assertFalse(pattern.matchesDirectly(schema));
        Assertions.assertTrue(direct.matchesDirectly(schema));
        Assertions.assertFalse(direct.matches(catalog("tenant2")));
        Assertions.assertFalse(tableGrant("tenant_", "*", List.of(), false).matchesDirectly(schema));
    }

    @Test
    public void editingAnIndividualSchemaNeverPicksThePatternForGrantOrRevoke() {
        MySQLCatalog schema = catalog("tenant1");
        MySQLPrivilege select = object("SELECT");
        MySQLPrivilege update = object("UPDATE");
        MySQLGrant pattern = tableGrant("tenant%", "*", List.of(select), false);
        MySQLGrant direct = tableGrant("tenant1", "*", List.of(select), false);
        Assertions.assertNull(MySQLGrant.findDirectGrant(List.of(pattern), schema, null, null, null, update));
        List<MySQLGrant> rows = List.of(pattern, direct);
        Assertions.assertSame(direct, MySQLGrant.findDirectGrant(rows, schema, null, null, null, update));
        Assertions.assertSame(direct, MySQLGrant.findDirectGrant(rows, schema, null, null, null, select));
    }

    @Test
    public void tableAndColumnEditsPreferTheRowHoldingThePrivilege() {
        MySQLPrivilege update = object("UPDATE");
        MySQLGrant whole = tableGrant("tenant1", "orders", List.of(update), false);
        MySQLGrant columns = tableGrant("tenant1", "orders", List.of(), false);
        columns.addColumnPrivilege(update, "b");
        MySQLCatalog schema = catalog("tenant1");
        MySQLTableBase table = table("orders");
        Assertions.assertSame(whole, MySQLGrant.findDirectGrant(List.of(columns, whole), schema, table, null, null, update));
        Assertions.assertSame(columns, MySQLGrant.findDirectGrant(List.of(whole, columns), schema, table, null, "b", update));
    }

    @Test
    public void escapedSchemaWildcardsAndObjectQualifiersAreDirectGrants() {
        MySQLCatalog schema = catalog("tenant_1%");
        MySQLGrant direct = tableGrant(MySQLGrant.getSchemaGrantName(schema), "*", List.of(), false);
        Assertions.assertTrue(direct.matchesDirectly(schema));
        Assertions.assertFalse(direct.matches(catalog("tenantX1%")));
        Assertions.assertTrue(tableGrant("tenant_1%", "orders", List.of(), false).matchesDirectly(schema));
        Assertions.assertTrue(tableGrant("tenant\\_%", "*", List.of(), false).isSchemaPattern());
        Assertions.assertTrue(tableGrant("*", "*", List.of(), false).matchesDirectly(null));
    }

    @Test
    public void partialRevokesMatchesSchemaLiterally() {
        // partial_revokes=ON: _ and % in a schema grant are plain characters, tenant_1 does not cover tenantX1
        MySQLGrant grant = new MySQLGrant(
            userWithPartialRevokes(1), new ArrayList<>(), "tenant_1", "*", false, false, MySQLGrant.ObjectType.TABLE);
        Assertions.assertTrue(grant.matches(catalog("tenant_1")));
        Assertions.assertTrue(grant.matches(catalog("TENANT_1")));
        Assertions.assertFalse(grant.matches(catalog("tenantX1")));
        Assertions.assertNull(grant.getWildcardSchemaPattern(catalog("tenant_1")));

        MySQLGrant percent = new MySQLGrant(
            userWithPartialRevokes(1), new ArrayList<>(), "tenant%", "*", false, false, MySQLGrant.ObjectType.TABLE);
        Assertions.assertFalse(percent.matches(catalog("tenant_1")));
        Assertions.assertTrue(percent.matchesDirectly(catalog("tenant%")));
    }

    @Test
    public void partialRevokesMatchesSchemaCaseSensitivelyWhenServerIs() {
        MySQLGrant grant = new MySQLGrant(
            userWithPartialRevokes(0), new ArrayList<>(), "Tenant_1", "*", false, false, MySQLGrant.ObjectType.TABLE);
        Assertions.assertTrue(grant.matches(catalog("Tenant_1")));
        Assertions.assertFalse(grant.matches(catalog("tenant_1")));
        Assertions.assertFalse(grant.matches(catalog("TenantX1")));
    }

    @Test
    public void allCatalogsGrantMatchesOnlyGlobalLevel() {
        MySQLGrant grant = tableGrant("*", "*", List.of(), false);
        Assertions.assertTrue(grant.matches((MySQLCatalog) null));
        Assertions.assertFalse(grant.matches(catalog("mydb")));
        Assertions.assertFalse(tableGrant("mydb", "*", List.of(), false).matches((MySQLCatalog) null));
    }

    @Test
    public void schemaGrantNameEscapesWildcardsUnlessPartialRevokes() {
        Assertions.assertEquals("tenant\\_1", MySQLGrant.getSchemaGrantName(catalog("tenant_1")));
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        Mockito.when(dataSource.isPartialRevokes()).thenReturn(true);
        MySQLCatalog literal = catalog("tenant_1");
        Mockito.when(literal.getDataSource()).thenReturn(dataSource);
        Assertions.assertEquals("tenant_1", MySQLGrant.getSchemaGrantName(literal));
    }

    @Test
    public void pendingEscapedSchemaRowIsAddressedByItsStoredName() {
        // A new local row for tenant_1 is stored as tenant\_1: a later REVOKE on it targets the same
        // escaped name as the GRANT that created it, not the raw (wildcard) tenant_1
        MySQLGrant row = tableGrant(MySQLGrant.getSchemaGrantName(catalog("tenant_1")), "*", List.of(object("SELECT")), false);
        Assertions.assertTrue(row.matches(catalog("tenant_1")));
        Assertions.assertEquals("tenant\\_1", row.getWildcardSchemaPattern(catalog("tenant_1")));
        Assertions.assertEquals("`tenant\\_1`.*", row.getObjectSpec());
        // Without wildcard characters nothing changes
        MySQLGrant plain = tableGrant(MySQLGrant.getSchemaGrantName(catalog("mydb")), "*", List.of(), false);
        Assertions.assertNull(plain.getWildcardSchemaPattern(catalog("mydb")));
    }

    @Test
    public void objectGrantSchemaIsLiteral() {
        // Only db.* treats _ and % as wildcards: as a table/routine qualifier the schema name is literal
        MySQLGrant table = tableGrant("tenant_1", "t", List.of(object("SELECT")), false);
        Assertions.assertTrue(table.matches(catalog("tenant_1")));
        Assertions.assertFalse(table.matches(catalog("tenantX1")));
        MySQLGrant routine = procedureGrant("tenant_1", "p", MySQLGrant.ObjectType.PROCEDURE);
        Assertions.assertTrue(routine.matches(catalog("TENANT_1")));
        Assertions.assertFalse(routine.matches(catalog("tenantX1")));
        Assertions.assertFalse(procedureGrant("tenant%", "p", MySQLGrant.ObjectType.FUNCTION).matches(catalog("tenant_1")));
        // The schema-level grant keeps its wildcard semantics
        Assertions.assertTrue(tableGrant("tenant_1", "*", List.of(), false).matches(catalog("tenantX1")));
    }

    @Test
    public void storedColumnNameKeepsGrantSpelling() {
        MySQLPrivilege select = object("SELECT");
        MySQLGrant grant = tableGrant("mydb", "t", List.of(), false);
        grant.addColumnPrivilege(select, "mycolumn");
        // Metadata spells the column MyColumn: a REVOKE must use the stored mycolumn
        Assertions.assertEquals("mycolumn", grant.getStoredColumnName(select, "MyColumn"));
        Assertions.assertNull(grant.getStoredColumnName(select, "other"));
        Assertions.assertNull(grant.getStoredColumnName(object("INSERT"), "MyColumn"));
    }

    @Test
    public void resolvesTheGrantedRoutineEvenWhenNamesCollide() throws DBException {
        MySQLDataSource source = Mockito.mock(MySQLDataSource.class);
        MySQLCatalog catalog = catalog("sample");
        MySQLProcedure function = procedure("shared", DBSProcedureType.FUNCTION);
        MySQLProcedure procedure = procedure("shared", DBSProcedureType.PROCEDURE);
        Mockito.when(source.getCatalog("sample")).thenReturn(catalog);
        Mockito.when(catalog.getProcedures(monitor)).thenReturn(List.of(procedure, function));
        MySQLGrant grant = new MySQLGrant(
            new MySQLUser(source, null), List.of(object("EXECUTE")), "sample", "shared", false, false, MySQLGrant.ObjectType.FUNCTION);
        Assertions.assertSame(function, grant.getObject(monitor));
        Mockito.verify(catalog, Mockito.never()).getTableCache();
    }

    @Test
    public void columnOnlyGrantDisplaysItsColumns() {
        MySQLGrant grant = tableGrant("sample", "items", List.of(), false);
        MySQLPrivilege select = object("SELECT");
        grant.addColumnPrivilege(select, "Title");
        grant.addColumnPrivilege(select, "Code");
        Assertions.assertEquals("SELECT (Title, Code)", grant.getPrivilegeNames());
        Assertions.assertEquals(grant.getPrivilegeNames(), grant.getName());
    }
}
