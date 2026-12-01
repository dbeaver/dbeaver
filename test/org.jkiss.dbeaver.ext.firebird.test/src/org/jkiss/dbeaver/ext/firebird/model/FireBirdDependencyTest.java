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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericPackage;
import org.jkiss.dbeaver.ext.generic.model.GenericProcedure;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FireBirdDependencyTest extends DBeaverUnitTest {

    @Test
    public void dependentsQueryFiltersOnDependedOnSide() {
        String query = FireBirdDependency.getDependenciesQuery(FireBirdDependency.RELATION_TYPES, true);

        Assertions.assertTrue(query.startsWith("SELECT D.RDB$DEPENDENT_NAME AS OBJECT_NAME,D.RDB$DEPENDENT_TYPE AS OBJECT_TYPE"), query);
        Assertions.assertTrue(query.contains("WHERE D.RDB$DEPENDED_ON_NAME=? AND D.RDB$DEPENDED_ON_TYPE IN (0,1)"), query);
    }

    @Test
    public void dependenciesQueryFiltersOnDependentSide() {
        String query = FireBirdDependency.getDependenciesQuery(new int[] {FireBirdDependency.TYPE_TRIGGER}, false);

        Assertions.assertTrue(
            query.startsWith("SELECT D.RDB$DEPENDED_ON_NAME AS OBJECT_NAME,D.RDB$DEPENDED_ON_TYPE AS OBJECT_TYPE"), query);
        Assertions.assertTrue(query.contains("WHERE D.RDB$DEPENDENT_NAME=? AND D.RDB$DEPENDENT_TYPE IN (2)"), query);
    }

    @Test
    public void internalObjectsAreShownAsTheirOwnersAndColumnsAreCollected() throws Exception {
        // Rows as Firebird 5 returns them for the objects that use table T1
        List<Map<String, Object>> rows = List.of(
            row("CHECK_1", FireBirdDependency.TYPE_TRIGGER, "A", "T1", null, "CK_A"),
            row("CHECK_2", FireBirdDependency.TYPE_TRIGGER, "A", "T1", null, "CK_A"),
            row("RDB$2", FireBirdDependency.TYPE_COMPUTED_FIELD, "A", "T1", "B", null),
            row("IX_EXPR", FireBirdDependency.TYPE_INDEX_EXPRESSION, "A", "T1", null, null),
            row("TR1", FireBirdDependency.TYPE_TRIGGER, "A", "T1", null, null),
            row("TRDB", FireBirdDependency.TYPE_TRIGGER, null, null, null, null),
            row("V1", FireBirdDependency.TYPE_VIEW, "ID", null, null, null),
            row("V1", FireBirdDependency.TYPE_VIEW, "A", null, null, null),
            row("F1", FireBirdDependency.TYPE_FUNCTION, null, null, null, null)
        );
        DBSObject owner = Mockito.mock(DBSObject.class);
        Mockito.when(owner.getName()).thenReturn("T1");

        List<FireBirdDependency> dependencies = FireBirdDependency.readDependencies(
            mockSession(rows), owner, FireBirdDependency.RELATION_TYPES, true);

        Assertions.assertEquals(
            List.of(
                "CHECK_CONSTRAINT T1.CK_A [A]",
                "COMPUTED_COLUMN T1.B [A]",
                "INDEX T1.IX_EXPR [A]",
                "TABLE_TRIGGER T1.TR1 [A]",
                "DATABASE_TRIGGER TRDB []",
                "VIEW V1 [ID, A]",
                "FUNCTION F1 []"),
            dependencies.stream().map(dependency -> dependency.getKind().name() + " "
                + (dependency.getTableName() == null ? "" : dependency.getTableName() + ".")
                + dependency.getName() + " [" + dependency.getFieldNames() + "]").toList());
        Assertions.assertSame(owner, dependencies.getFirst().getParentObject());
    }

    @Test
    public void packageQueriesRespectTheServerVersionAndOwner() {
        int[] types = {FireBirdDependency.TYPE_FUNCTION};
        Assertions.assertFalse(FireBirdDependency.getDependenciesQuery(types, true, false, null).contains("D.RDB$PACKAGE_NAME"));
        Assertions.assertFalse(FireBirdDependency.getDependenciesQuery(types, false, false, null).contains("D.RDB$PACKAGE_NAME"));
        Assertions.assertTrue(FireBirdDependency.getDependenciesQuery(types, true, true, null)
            .contains("D.RDB$PACKAGE_NAME AS PACKAGE_NAME"));
        Assertions.assertTrue(FireBirdDependency.getDependenciesQuery(types, false, true, null)
            .contains("AND D.RDB$PACKAGE_NAME IS NULL"));
        Assertions.assertTrue(FireBirdDependency.getDependenciesQuery(types, false, true, "PKG1")
            .contains("AND D.RDB$PACKAGE_NAME=?"));
        // The package column describes the dependent routine, so it must not be attached to the target.
        Assertions.assertTrue(FireBirdDependency.getDependenciesQuery(types, false, true, "PKG1")
            .contains("CAST(NULL AS VARCHAR(63)) AS PACKAGE_NAME"));
    }

    @Test
    public void sameNamedRoutinesInDifferentPackagesRemainSeparate() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.isServerVersionAtLeast(3, 0)).thenReturn(true);
        DBSObject owner = Mockito.mock(DBSObject.class);
        Mockito.when(owner.getName()).thenReturn("T1");
        Mockito.when(owner.getDataSource()).thenReturn(dataSource);
        Map<String, Object> firstColumn = row("F", FireBirdDependency.TYPE_FUNCTION, "A", null, null, null);
        firstColumn.put("PACKAGE_NAME", "PKG1   ");
        Map<String, Object> secondColumn = row("F", FireBirdDependency.TYPE_FUNCTION, "B", null, null, null);
        secondColumn.put("PACKAGE_NAME", "PKG1   ");
        Map<String, Object> otherPackage = row("F", FireBirdDependency.TYPE_FUNCTION, "C", null, null, null);
        otherPackage.put("PACKAGE_NAME", "PKG2   ");

        List<FireBirdDependency> dependencies = FireBirdDependency.readDependencies(
            mockSession(List.of(firstColumn, secondColumn, otherPackage,
                row("F", FireBirdDependency.TYPE_FUNCTION, "D", null, null, null))),
            owner, FireBirdDependency.RELATION_TYPES, true);

        Assertions.assertEquals(List.of("PKG1.F", "PKG2.F", "F"), dependencies.stream().map(FireBirdDependency::getName).toList());
        Assertions.assertEquals(List.of("A, B", "C", "D"), dependencies.stream().map(FireBirdDependency::getFieldNames).toList());
        Assertions.assertEquals(3, dependencies.stream().map(FireBirdDependency::getUniqueName).distinct().count());
    }

    @Test
    public void routineDependencyBindsItsPackage() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        Mockito.when(dataSource.isServerVersionAtLeast(3, 0)).thenReturn(true);
        GenericPackage routinePackage = new GenericPackage(dataSource, "PKG1", false);
        GenericProcedure owner = new GenericProcedure(routinePackage, "F", null, DBSProcedureType.FUNCTION, null, true);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCSession session = mockSession(List.of(), statement);

        FireBirdDependency.readDependencies(session, owner, new int[] {FireBirdDependency.TYPE_FUNCTION}, false);

        Mockito.verify(statement).setString(1, "F");
        Mockito.verify(statement).setString(2, "PKG1");
    }

    @Test
    public void checkConstraintKeepsItsNameAndLinksToTheBackingTrigger() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdTable table = Mockito.mock(FireBirdTable.class);
        FireBirdTableTrigger trigger = new FireBirdTableTrigger(table, "CHECK_1", null, null, 0, true);
        Mockito.when(dataSource.getTable(monitor, "T1")).thenReturn(table);
        Mockito.doReturn(List.of(trigger)).when(table).getTriggers(monitor);
        DBSObject owner = Mockito.mock(DBSObject.class);
        Mockito.when(owner.getName()).thenReturn("T1");
        Mockito.when(owner.getDataSource()).thenReturn(dataSource);

        List<FireBirdDependency> dependencies = FireBirdDependency.readDependencies(
            mockSession(List.of(
                row("CHECK_1", FireBirdDependency.TYPE_TRIGGER, "A", "T1", null, "CK_A"),
                row("CHECK_2", FireBirdDependency.TYPE_TRIGGER, "B", "T1", null, "CK_A"))),
            owner, FireBirdDependency.RELATION_TYPES, true);

        Assertions.assertEquals(1, dependencies.size());
        FireBirdDependency dependency = dependencies.getFirst();
        Assertions.assertEquals(FireBirdDependency.Kind.CHECK_CONSTRAINT, dependency.getKind());
        Assertions.assertEquals("CK_A", dependency.getName());
        Assertions.assertEquals("A, B", dependency.getFieldNames());
        Assertions.assertSame(trigger, dependency.getTargetObject(monitor));
        Mockito.verify(table, Mockito.never()).getConstraints(monitor);
    }

    @Test
    public void resolvesExceptionDependencyTarget() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdException exception = new FireBirdException(dataSource, "CUSTOM_EXCEPTION", 1, "Message", null, null, false);
        Mockito.when(dataSource.getException(monitor, "CUSTOM_EXCEPTION")).thenReturn(exception);
        DBSObject owner = Mockito.mock(DBSObject.class);
        Mockito.when(owner.getName()).thenReturn("P1");
        Mockito.when(owner.getDataSource()).thenReturn(dataSource);

        List<FireBirdDependency> dependencies = FireBirdDependency.readDependencies(
            mockSession(List.of(row("CUSTOM_EXCEPTION", FireBirdDependency.TYPE_EXCEPTION, null, null, null, null))),
            owner, new int[] {FireBirdDependency.TYPE_PROCEDURE}, false);

        Assertions.assertEquals(FireBirdDependency.Kind.EXCEPTION, dependencies.getFirst().getKind());
        Assertions.assertSame(exception, dependencies.getFirst().getTargetObject(monitor));
    }

    @Test
    public void resolvesCollationDependencyTarget() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdCollation collation = new FireBirdCollation(dataSource, "CUSTOM_COLLATION", 1, 4, null, null, null, false);
        Mockito.when(dataSource.getCollations(monitor)).thenReturn(List.of(collation));
        DBSObject owner = Mockito.mock(DBSObject.class);
        Mockito.when(owner.getName()).thenReturn("V1");
        Mockito.when(owner.getDataSource()).thenReturn(dataSource);

        List<FireBirdDependency> dependencies = FireBirdDependency.readDependencies(
            mockSession(List.of(row("CUSTOM_COLLATION", FireBirdDependency.TYPE_COLLATION, null, null, null, null))),
            owner, FireBirdDependency.RELATION_TYPES, false);

        Assertions.assertEquals(FireBirdDependency.Kind.COLLATION, dependencies.getFirst().getKind());
        Assertions.assertSame(collation, dependencies.getFirst().getTargetObject(monitor));
    }

    @Test
    public void resolvesSameNamedProcedureAndFunctionByKind() throws DBException {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        GenericProcedure procedure = new GenericProcedure(dataSource, "SHARED", null, DBSProcedureType.PROCEDURE, null, true);
        GenericProcedure function = new GenericProcedure(dataSource, "SHARED", null, DBSProcedureType.FUNCTION, null, true);
        // With navigator splitting disabled, the production getter returns the combined list, functions first.
        Mockito.doReturn(List.of(function, procedure)).when(dataSource).getProceduresOnly(monitor);
        Mockito.doReturn(List.of(function)).when(dataSource).getFunctionsOnly(monitor);
        FireBirdDependency procedureLink = new FireBirdDependency(dataSource, "SHARED", FireBirdDependency.Kind.PROCEDURE, null);
        FireBirdDependency functionLink = new FireBirdDependency(dataSource, "SHARED", FireBirdDependency.Kind.FUNCTION, null);

        Assertions.assertSame(procedure, procedureLink.getTargetObject(monitor));
        Assertions.assertSame(function, functionLink.getTargetObject(monitor));
        Assertions.assertNotEquals(procedureLink.getUniqueName(), functionLink.getUniqueName());
    }

    @Test
    public void packagedRoutineDoesNotLinkToStandaloneRoutine() throws DBException {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        GenericProcedure function = new GenericProcedure(dataSource, "F", null, DBSProcedureType.FUNCTION, null, true);
        Mockito.doReturn(List.of(function)).when(dataSource).getFunctionsOnly(monitor);
        FireBirdDependency dependency = new FireBirdDependency(dataSource, "F", FireBirdDependency.Kind.FUNCTION, null, "PKG1");

        Assertions.assertNull(dependency.getTargetObject(monitor));
    }

    @Test
    public void relationRowsUseResolvedViewMetadataAndMergeBothRelationTypes() throws Exception {
        Map<String, Object> viewAsTable = row("V1", FireBirdDependency.TYPE_TABLE, "A", null, null, null);
        viewAsTable.put("IS_VIEW", true);
        Map<String, Object> view = row("V1", FireBirdDependency.TYPE_VIEW, "B", null, null, null);
        DBSObject owner = Mockito.mock(DBSObject.class);
        Mockito.when(owner.getName()).thenReturn("TR1");

        List<FireBirdDependency> dependencies = FireBirdDependency.readDependencies(
            mockSession(List.of(viewAsTable, view, row("T1", FireBirdDependency.TYPE_TABLE, null, null, null, null))),
            owner, new int[] {FireBirdDependency.TYPE_TRIGGER}, false);

        Assertions.assertEquals(2, dependencies.size());
        Assertions.assertEquals(FireBirdDependency.Kind.VIEW, dependencies.getFirst().getKind());
        Assertions.assertEquals("A, B", dependencies.getFirst().getFieldNames());
        Assertions.assertEquals(FireBirdDependency.Kind.TABLE, dependencies.getLast().getKind());
        String query = FireBirdDependency.getDependenciesQuery(new int[] {FireBirdDependency.TYPE_TRIGGER}, false);
        Assertions.assertTrue(query.contains("LEFT JOIN RDB$RELATIONS R"), query);
        Assertions.assertTrue(query.contains("R.RDB$VIEW_BLR IS NOT NULL"), query);
    }

    @Test
    public void resolvesFirebirdPackageRoutineByPackageAndKind() throws DBException {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdPackage firstPackage = Mockito.spy(new FireBirdPackage(
            dataSource, "PKG1", null, null, null, false, null, null, false));
        FireBirdPackage secondPackage = Mockito.spy(new FireBirdPackage(
            dataSource, "PKG2", null, null, null, false, null, null, false));
        FireBirdPackageRoutine procedure = new FireBirdPackageRoutine(firstPackage, "F", false, false, null);
        FireBirdPackageRoutine firstFunction = new FireBirdPackageRoutine(firstPackage, "F", true, false, null);
        FireBirdPackageRoutine secondFunction = new FireBirdPackageRoutine(secondPackage, "F", true, false, null);
        Mockito.doReturn(List.of(procedure, firstFunction)).when(firstPackage).getRoutines(monitor);
        Mockito.doReturn(List.of(secondFunction)).when(secondPackage).getRoutines(monitor);
        Mockito.doReturn(List.of(firstPackage, secondPackage)).when(dataSource).getFireBirdPackages(monitor);

        Assertions.assertSame(procedure, new FireBirdDependency(
            dataSource, "F", FireBirdDependency.Kind.PROCEDURE, null, "PKG1").getTargetObject(monitor));
        Assertions.assertSame(firstFunction, new FireBirdDependency(
            dataSource, "F", FireBirdDependency.Kind.FUNCTION, null, "PKG1").getTargetObject(monitor));
        Assertions.assertSame(secondFunction, new FireBirdDependency(
            dataSource, "F", FireBirdDependency.Kind.FUNCTION, null, "PKG2").getTargetObject(monitor));
    }

    @Test
    public void resolvesPackageAndPackageBodyToTheKnownPackage() throws DBException {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        DBRProgressMonitor monitor = Mockito.mock(DBRProgressMonitor.class);
        FireBirdPackage routinePackage = new FireBirdPackage(dataSource, "PKG1", null, null, null, false, null, null, false);
        Mockito.doReturn(List.of(routinePackage)).when(dataSource).getFireBirdPackages(monitor);

        Assertions.assertSame(routinePackage, new FireBirdDependency(
            dataSource, "PKG1", FireBirdDependency.Kind.PACKAGE, null).getTargetObject(monitor));
        Assertions.assertSame(routinePackage, new FireBirdDependency(
            dataSource, "PKG1", FireBirdDependency.Kind.PACKAGE_BODY, null).getTargetObject(monitor));
    }

    @Test
    public void firebirdPackageRoutineDependencyBindsItsPackage() throws Exception {
        FireBirdDataSource dataSource = Mockito.mock(FireBirdDataSource.class);
        Mockito.when(dataSource.isServerVersionAtLeast(3, 0)).thenReturn(true);
        FireBirdPackage routinePackage = new FireBirdPackage(dataSource, "PKG1", null, null, null, false, null, null, false);
        FireBirdPackageRoutine owner = new FireBirdPackageRoutine(routinePackage, "F", true, false, null);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);

        FireBirdDependency.readDependencies(mockSession(List.of(), statement), owner, new int[] {FireBirdDependency.TYPE_FUNCTION}, false);

        Mockito.verify(statement).setString(1, "F");
        Mockito.verify(statement).setString(2, "PKG1");
    }

    @Test
    public void packageQualificationDoesNotCreateIdentityCollisions() {
        DBSObject owner = Mockito.mock(DBSObject.class);
        FireBirdDependency packaged = new FireBirdDependency(owner, "F", FireBirdDependency.Kind.FUNCTION, null, "PKG1");
        FireBirdDependency standalone = new FireBirdDependency(owner, "PKG1.F", FireBirdDependency.Kind.FUNCTION, null);

        Assertions.assertNotEquals(packaged.getUniqueName(), standalone.getUniqueName());
    }

    @NotNull
    private static Map<String, Object> row(
        @NotNull String objectName,
        int objectType,
        @Nullable String fieldName,
        @Nullable String tableName,
        @Nullable String columnName,
        @Nullable String constraintName
    ) {
        // Firebird pads CHAR names with spaces
        Map<String, Object> row = new HashMap<>();
        row.put("OBJECT_NAME", objectName + "   ");
        row.put("OBJECT_TYPE", objectType);
        row.put("FIELD_NAME", fieldName == null ? null : fieldName + "   ");
        row.put("TABLE_NAME", tableName == null ? null : tableName + "   ");
        row.put("COLUMN_NAME", columnName == null ? null : columnName + "   ");
        row.put("CONSTRAINT_NAME", constraintName == null ? null : constraintName + "   ");
        return row;
    }

    @NotNull
    private static JDBCSession mockSession(@NotNull List<Map<String, Object>> rows) throws Exception {
        return mockSession(rows, Mockito.mock(JDBCPreparedStatement.class));
    }

    @NotNull
    private static JDBCSession mockSession(
        @NotNull List<Map<String, Object>> rows,
        @NotNull JDBCPreparedStatement statement
    ) throws Exception {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCResultSet resultSet = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(resultSet);
        int[] index = {-1};
        Mockito.when(resultSet.next()).thenAnswer(invocation -> ++index[0] < rows.size());
        Mockito.when(resultSet.getString(Mockito.anyString()))
            .thenAnswer(invocation -> (String) rows.get(index[0]).get(invocation.<String>getArgument(0)));
        Mockito.when(resultSet.getInt(Mockito.anyString()))
            .thenAnswer(invocation -> (Integer) rows.get(index[0]).get(invocation.<String>getArgument(0)));
        Mockito.when(resultSet.getBoolean(Mockito.anyString()))
            .thenAnswer(invocation -> Boolean.TRUE.equals(rows.get(index[0]).get(invocation.<String>getArgument(0))));
        return session;
    }
}
