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
import org.jkiss.dbeaver.ext.mssql.model.SQLServerDialectMssql;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDialect;
import org.jkiss.dbeaver.ext.oracle.model.OracleSQLDialect;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDialect;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataTypeProvider;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.programmaticals.SQLQueryRoutineStatementModel;
import org.jkiss.dbeaver.model.struct.DBSAlias;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.DBSObjectReference;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableColumn;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SQLQueryDbObjectReferencesTest extends DBeaverUnitTest {

    @Test
    void collectsResolvedObjectsFromCtesAndNestedQueries() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var orderId = metadata.column(orders, "ID");
        var items = metadata.table("ITEMS");
        SQLQueryModel model = metadata.recognize("""
            WITH cte AS (SELECT id FROM app.orders)
            SELECT id FROM cte WHERE EXISTS (SELECT 1 FROM app.items)
              AND EXISTS (SELECT 1 FROM app.orders) AND EXISTS (SELECT 1 FROM app.missing)
            """);

        List<String> unresolved = new ArrayList<>();
        var entityReferences = model.collectDbObjectReferences(Set.of(DBSEntity.class), unresolved::add);
        Assertions.assertEquals(List.of("app.missing"), unresolved);
        Assertions.assertEquals(2, entityReferences.length);
        Assertions.assertEquals(Set.of(orders, items), new HashSet<>(metadata.resolve(entityReferences)));
        Assertions.assertEquals(List.of(orderId), metadata.resolve(model.collectDbObjectReferences(Set.of(DBSTableColumn.class))));
        Assertions.assertEquals(List.of(metadata.schema), metadata.resolve(model.collectDbObjectReferences(Set.of(DBSSchema.class))));
        Assertions.assertEquals(Set.of(orders, items, orderId, metadata.schema),
            new HashSet<>(metadata.resolve(model.collectDbObjectReferences(Set.of(DBSObject.class)))));
        Assertions.assertEquals(0, model.collectDbObjectReferences(Set.of()).length);

        Set<String> tableNames = new HashSet<>();
        for (DBSObjectReference reference : entityReferences) {
            Assertions.assertSame(metadata.schema, reference.getContainer());
            Assertions.assertSame(RelationalObjectType.TYPE_TABLE, reference.getObjectType());
            tableNames.add(reference.getName());
        }
        Assertions.assertEquals(Set.of("ORDERS", "ITEMS"), tableNames);
    }

    @Test
    void collectsDmlCteSourcesAndPhysicalTargets() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var items = metadata.table("ITEMS");
        metadata.column(orders, "ID");
        metadata.column(items, "ID");

        for (String statement : List.of(
            "INSERT INTO app.orders (id) SELECT id FROM recent",
            "UPDATE app.orders SET id = recent.id FROM recent",
            "DELETE FROM app.orders WHERE EXISTS (SELECT 1 FROM recent)"
        )) {
            var model = metadata.recognize("WITH initial_rows AS (SELECT id FROM app.items), "
                + "recent AS (SELECT id FROM initial_rows) " + statement);
            List<String> unresolved = new ArrayList<>();
            var references = model.collectDbObjectReferences(Set.of(DBSTable.class), unresolved::add);
            Assertions.assertEquals(List.of(), unresolved, statement);
            Assertions.assertEquals(Set.of(orders, items), new HashSet<>(metadata.resolve(references)), statement);
        }
    }

    @Test
    void distinguishesCteAliasesFromUnresolvedTablesWithTheSameName() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        for (String sql : List.of(
            "WITH missing AS (SELECT * FROM missing) SELECT * FROM missing",
            "WITH missing AS (SELECT 1) UPDATE missing SET id=1",
            "WITH missing AS (SELECT 1) DELETE FROM missing",
            "WITH missing AS (SELECT 1) INSERT INTO missing (id) SELECT * FROM missing"
        )) {
            List<String> unresolved = new ArrayList<>();
            metadata.recognize(sql).collectDbObjectReferences(Set.of(DBSTable.class), unresolved::add);
            Assertions.assertEquals(List.of("missing"), unresolved, sql);
        }
    }

    @Test
    void forwardCteReferencesDependOnTheDialectAndRecursiveKeyword() {
        String query = "a AS (SELECT * FROM b), b AS (SELECT * FROM seed) SELECT * FROM a";
        var postgres = new PostgreDialect();
        Assertions.assertEquals(List.of("seed"), unresolvedTables(postgres, "WITH RECURSIVE " + query));
        Assertions.assertEquals(List.of("b", "seed"), unresolvedTables(postgres, "WITH " + query));
        Assertions.assertEquals(List.of("b", "seed"), unresolvedTables(new MySQLDialect(), "WITH RECURSIVE " + query));
    }

    @NotNull
    private static List<String> unresolvedTables(@NotNull SQLDialect dialect, @NotNull String sql) {
        var syntax = new SQLSyntaxManager();
        syntax.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        var context = new SQLQueryRecognitionContext(new VoidProgressMonitor(), null, false, false, syntax, dialect);
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        List<String> unresolved = new ArrayList<>();
        model.collectDbObjectReferences(Set.of(DBSTable.class), unresolved::add);
        return unresolved;
    }

    @Test
    void resolvesImplicitRecursiveCtesInSqlServerAndOracle() {
        for (SQLDialect dialect : List.of(new SQLServerDialectMssql(), new OracleSQLDialect())) {
            var unresolved = unresolvedTables(dialect, """
                WITH numbers(n) AS (SELECT id FROM seed UNION ALL SELECT n + 1 FROM numbers WHERE n < 3)
                SELECT * FROM numbers
                """);
            Assertions.assertEquals(List.of("seed"), unresolved, dialect.getDialectName());
        }
    }

    @Test
    void matchesCteNamesUsingSqlServerCaseSensitivity() {
        var dialect = new SQLServerDialectMssql();
        String query = "WITH Recent AS (SELECT * FROM seed) SELECT * FROM recent";
        dialect.setSupportsUnquotedMixedCase(false);
        Assertions.assertEquals(List.of("seed"), unresolvedTables(dialect, query));
        Assertions.assertEquals(List.of("seed"), unresolvedTables(dialect, "WITH [Recent] AS (SELECT * FROM seed) SELECT * FROM recent"));
        dialect.setSupportsUnquotedMixedCase(true);
        Assertions.assertEquals(List.of("seed", "recent"), unresolvedTables(dialect, query));
    }

    @Test
    void distinguishesQuotedCteNamesAndRecursiveReferences() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var model = metadata.recognize("""
            WITH RECURSIVE "Recent" (id) AS (SELECT 1 UNION ALL SELECT id FROM "Recent")
            SELECT * FROM "Recent" JOIN "recent" ON 1=1
            """);
        List<String> unresolved = new ArrayList<>();
        model.collectDbObjectReferences(Set.of(DBSTable.class), unresolved::add);
        Assertions.assertEquals(List.of("\"recent\""), unresolved);
    }

    @Test
    void collectsResolvedDmlTargetsAndDdlReferences() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var items = metadata.table("ITEMS");
        metadata.column(orders, "ID");
        metadata.column(items, "ID");

        for (String sql : List.of(
            "INSERT INTO app.orders (id) SELECT id FROM app.items",
            "UPDATE app.orders SET id = (SELECT id FROM app.items)",
            "DELETE FROM app.orders WHERE EXISTS (SELECT 1 FROM app.items)",
            "ALTER TABLE app.orders ADD CONSTRAINT fk FOREIGN KEY (id) REFERENCES app.items (id)"
        )) {
            var references = metadata.recognize(sql).collectDbObjectReferences(Set.of(DBSTable.class));
            Assertions.assertEquals(Set.of(orders, items), new HashSet<>(metadata.resolve(references)), sql);
            Assertions.assertEquals(2, references.length, sql);
        }

        for (String sql : List.of(
            "CREATE TABLE new_orders (id integer REFERENCES app.items (id))",
            "DROP TABLE app.items"
        )) {
            var references = metadata.recognize(sql).collectDbObjectReferences(Set.of(DBSTable.class));
            Assertions.assertEquals(List.of(items), metadata.resolve(references), sql);
        }
    }

    @Test
    void collectsResolvedCastType() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var type = Mockito.mock(DBSDataType.class);
        Mockito.when(type.getName()).thenReturn("CUSTOM_TYPE");
        Mockito.when(type.getDataKind()).thenReturn(DBPDataKind.STRING);
        Mockito.when(type.getDataSource()).thenReturn(metadata.source);
        Mockito.when(type.getParentObject()).thenReturn(metadata.schema);
        Mockito.when(metadata.schema.getChild(metadata.monitor, "CUSTOM_TYPE")).thenReturn(type);

        var references = metadata.recognize("SELECT 1::app.custom_type").collectDbObjectReferences(Set.of(DBSDataType.class));
        Assertions.assertEquals(List.of(type), metadata.resolve(references));
    }

    @Test
    void collectsResolvedCastTypeFromLaterValuesRow() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var dateType = Mockito.mock(DBSDataType.class);
        Mockito.when(dateType.getName()).thenReturn("DATE");
        Mockito.when(dateType.getDataKind()).thenReturn(DBPDataKind.DATETIME);
        Mockito.when(dateType.getDataSource()).thenReturn(metadata.source);

        var provider = (DBPDataTypeProvider) metadata.source;
        Mockito.when(provider.resolveDataType(metadata.monitor, "DATE")).thenReturn(dateType);

        var model = metadata.recognize("VALUES (1, NULL), (2, CAST('2026-01-01' AS DATE))");
        Mockito.clearInvocations(provider);

        var references = model.collectDbObjectReferences(Set.of(DBSDataType.class));

        Assertions.assertEquals(List.of(dateType), metadata.resolve(references));
        Mockito.verify(provider, Mockito.never()).resolveDataType(Mockito.any(), Mockito.anyString());
    }

    @Test
    void collectsResolvedTypeFromUnnamedRoutineArgument() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var dateType = Mockito.mock(DBSDataType.class);
        Mockito.when(dateType.getName()).thenReturn("DATE");
        Mockito.when(dateType.getDataKind()).thenReturn(DBPDataKind.DATETIME);
        Mockito.when(dateType.getDataSource()).thenReturn(metadata.source);

        var provider = (DBPDataTypeProvider) metadata.source;
        Mockito.when(provider.resolveDataType(metadata.monitor, "DATE")).thenReturn(dateType);

        var model = metadata.recognize("CREATE FUNCTION f(DATE) RETURNS INTEGER AS BEGIN SELECT 1; END");
        var routine = Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertEquals(1, routine.getArguments().size());
        var argument = routine.getArguments().getFirst();
        Assertions.assertNull(argument.declaration());
        Assertions.assertNotNull(argument.resolvedType());
        Assertions.assertSame(dateType, argument.resolvedType().getTypedDbObject());
        Mockito.clearInvocations(provider);

        var references = model.collectDbObjectReferences(Set.of(DBSDataType.class));

        Assertions.assertEquals(List.of(dateType), metadata.resolve(references));
        Mockito.verify(provider, Mockito.never()).resolveDataType(Mockito.any(), Mockito.anyString());
    }

    @Test
    void excludesDummyMetadata() {
        var dialect = BasicSQLDialect.INSTANCE;
        var monitor = new VoidProgressMonitor();
        var syntax = new SQLSyntaxManager();
        syntax.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        var context = new SQLQueryRecognitionContext(monitor, null, false, false, syntax, dialect);

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, "SELECT id FROM orders");
        Assertions.assertNotNull(model);
        Assertions.assertEquals(0, model.collectDbObjectReferences(Set.of(DBSObject.class)).length);
        List<String> unresolved = new ArrayList<>();
        model.collectDbObjectReferences(Set.of(DBSTable.class), unresolved::add);
        Assertions.assertEquals(List.of("orders"), unresolved);
    }

    @Test
    void collectsBothSynonymAndResolvedTargetWithoutResolvingAgain() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var synonym = Mockito.mock(DBSAlias.class);
        Mockito.when(synonym.getName()).thenReturn("SALES");
        Mockito.when(synonym.getParentObject()).thenReturn(metadata.schema);
        Mockito.when(synonym.getDataSource()).thenReturn(metadata.source);
        Mockito.when(synonym.getTargetObject(metadata.monitor)).thenReturn(orders);
        Mockito.when(metadata.schema.getChild(metadata.monitor, "SALES")).thenReturn(synonym);

        SQLQueryModel model = metadata.recognize("SELECT * FROM app.sales");
        Mockito.clearInvocations(synonym, metadata.schema);

        var references = model.collectDbObjectReferences(Set.of(DBSAlias.class, DBSTable.class));
        Assertions.assertEquals(2, references.length);
        Assertions.assertEquals(Set.of(synonym, orders), new HashSet<>(metadata.resolve(references)));
        Mockito.verify(synonym, Mockito.never()).getTargetObject(Mockito.any());
        Mockito.verify(metadata.schema, Mockito.never()).getChild(Mockito.any(), Mockito.anyString());
    }

    private static final class ObjectReferenceMetadata {
        private final VoidProgressMonitor monitor = new VoidProgressMonitor();
        private final BasicSQLDialect dialect = BasicSQLDialect.INSTANCE;
        private final DBPDataSource source = Mockito.mock(
            DBPDataSource.class,
            Mockito.withSettings().extraInterfaces(DBSObjectContainer.class, DBPDataTypeProvider.class)
        );
        private final DBSSchema schema = Mockito.mock(DBSSchema.class);
        private final DBCExecutionContext executionContext = Mockito.mock(DBCExecutionContext.class);
        private final SQLSyntaxManager syntax = new SQLSyntaxManager();

        private ObjectReferenceMetadata() throws DBException {
            var preferences = DBWorkbench.getPlatform().getPreferenceStore();
            var container = Mockito.mock(DBPDataSourceContainer.class);
            Mockito.when(container.getPreferenceStore()).thenReturn(preferences);
            Mockito.when(container.isExtraMetadataReadEnabled()).thenReturn(true);
            Mockito.when(source.getContainer()).thenReturn(container);
            Mockito.when(source.getSQLDialect()).thenReturn(this.dialect);
            Mockito.when(source.getDataSource()).thenReturn(source);
            Mockito.when(this.schema.getName()).thenReturn("APP");
            Mockito.when(this.schema.getDataSource()).thenReturn(this.source);
            Mockito.when(this.schema.getParentObject()).thenReturn(this.source);
            Mockito.when(((DBSObjectContainer) this.source).getChild(this.monitor, "APP")).thenReturn(this.schema);
            Mockito.when(this.executionContext.getDataSource()).thenReturn(this.source);
            this.syntax.init(this.dialect, preferences);
        }

        @NotNull
        private DBSTable table(@NotNull String name) throws DBException {
            var table = Mockito.mock(DBSTable.class);
            Mockito.when(table.getName()).thenReturn(name);
            Mockito.when(table.getDataSource()).thenReturn(this.source);
            Mockito.when(table.getParentObject()).thenReturn(this.schema);
            Mockito.when(this.schema.getChild(this.monitor, name)).thenReturn(table);
            return table;
        }

        @NotNull
        private DBSTableColumn column(@NotNull DBSTable table, @NotNull String name) throws DBException {
            var column = Mockito.mock(DBSTableColumn.class);
            Mockito.when(column.getName()).thenReturn(name);
            Mockito.when(column.getDataSource()).thenReturn(this.source);
            Mockito.when(column.getParentObject()).thenReturn(table);
            Mockito.when(column.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
            Mockito.doReturn(List.of(column)).when(table).getAttributes(this.monitor);
            return column;
        }

        @NotNull
        private SQLQueryModel recognize(@NotNull String sql) {
            var context = new SQLQueryRecognitionContext(this.monitor, this.executionContext, true, false, this.syntax, this.dialect);
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model);
            return model;
        }

        @NotNull
        private List<DBSObject> resolve(@NotNull DBSObjectReference[] references) throws DBException {
            List<DBSObject> objects = new ArrayList<>(references.length);
            for (DBSObjectReference reference : references) {
                objects.add(reference.resolveObject(this.monitor));
            }
            return objects;
        }
    }
}
