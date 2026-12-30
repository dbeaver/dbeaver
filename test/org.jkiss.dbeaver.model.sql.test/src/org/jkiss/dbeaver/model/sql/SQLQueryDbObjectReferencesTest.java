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
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataTypeProvider;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolByDbObjectDefinition;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueCollationExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueMemberCallExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.programmaticals.SQLQueryRoutineStatementModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQuerySelectionResultColumnSpec;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.SQLQueryAuxiliaryStatementModel;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.SQLQueryAuxiliaryStatementModel.*;
import org.jkiss.dbeaver.model.struct.DBSAlias;
import org.jkiss.dbeaver.model.struct.DBSCollationProvider;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityMethod;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.DBSObjectReference;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.model.struct.rdb.DBSSequence;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableColumn;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Types;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SQLQueryDbObjectReferencesTest extends DBeaverUnitTest {

    @Test
    void resolvesClickHouseInSetNamesAsTableReferences() throws Exception {
        var metadata = new ObjectReferenceMetadata(new BasicSQLDialect() {
            private final SQLDialectFeatures features = new AbstractSQLDialectFeatures() {
                @NotNull
                @Override
                public Set<VendorExpressionSyntax> getVendorExpressionSyntax() {
                    return Set.of(VendorExpressionSyntax.BARE_IN_TABLE);
                }
            };

            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return this.features;
            }
        });
        var allowed = metadata.table("ALLOWED");
        var excluded = metadata.table("EXCLUDED");
        var model = metadata.recognize("SELECT 1 IN app.allowed, 1 GLOBAL NOT IN app.excluded");
        var references = model.collectDbObjectReferences(Set.of(DBSTable.class));
        Assertions.assertEquals(Set.of(allowed, excluded), Set.copyOf(metadata.resolve(references)));
    }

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

        var entityReferences = model.collectDbObjectReferences(Set.of(DBSEntity.class));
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
            "CREATE TABLE app.copy AS SELECT * FROM app.items",
            "CREATE VIEW app.report AS SELECT * FROM app.items",
            "ALTER VIEW app.report AS SELECT * FROM app.items",
            "DROP TABLE app.items"
        )) {
            var references = metadata.recognize(sql).collectDbObjectReferences(Set.of(DBSTable.class));
            Assertions.assertEquals(List.of(items), metadata.resolve(references), sql);
        }
    }

    @Test
    void modelsShowTargetsAndFilterSubqueries() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var items = metadata.table("ITEMS");
        metadata.column(orders, "FIELD");
        var model = metadata.recognize("SHOW FULL COLUMNS FROM app.orders WHERE field = 'id' AND EXISTS (SELECT 1 FROM app.items)");
        var show = Assertions.assertInstanceOf(SQLQueryAuxiliaryStatementModel.class, model.getQueryModel());
        Assertions.assertEquals(Kind.SHOW_COLUMNS, show.getKind());
        Assertions.assertSame(orders, show.getObjectReferences().getFirst().getObject());
        Assertions.assertNotNull(show.getFilter());
        Assertions.assertEquals(0, model.collectDbObjectReferences(Set.of(DBSTableColumn.class)).length);
        Assertions.assertEquals(Set.of(orders, items), Set.copyOf(metadata.resolve(model.collectDbObjectReferences(Set.of(DBSTable.class)))));
        Assertions.assertEquals(Kind.SHOW_CREATE_TABLE, auxiliary(metadata, "SHOW CREATE TABLE app.orders").getKind());
        var grants = auxiliary(metadata, "SHOW GRANTS FOR reader");
        Assertions.assertEquals(Kind.SHOW_GRANTS, grants.getKind());
        Assertions.assertEquals("reader", grants.getGrantsPrincipal().getTextContent());
        Assertions.assertTrue(grants.getObjectReferences().isEmpty());
        var databaseList = auxiliary(metadata, "SHOW DATABASES LIKE 'app%'");
        Assertions.assertEquals(Kind.SHOW_DATABASES, databaseList.getKind());
        Assertions.assertNotNull(databaseList.getFilter());
        var schemaList = auxiliary(metadata, "SHOW SCHEMAS WHERE EXISTS (SELECT 1 FROM app.items)");
        Assertions.assertEquals(Kind.SHOW_SCHEMAS, schemaList.getKind());
        Assertions.assertNotNull(schemaList.getFilter());
        var tables = auxiliary(metadata, "SHOW TABLES FROM app");
        Assertions.assertSame(metadata.schema, tables.getObjectReferences().getFirst().getObject());

        var view = metadata.view("REPORT");
        var definition = auxiliary(metadata, "SHOW CREATE VIEW app.report");
        Assertions.assertEquals(Kind.SHOW_CREATE_VIEW, definition.getKind());
        Assertions.assertSame(view, definition.getObjectReferences().getFirst().getObject());
        var columns = auxiliary(metadata, "SHOW COLUMNS FROM app.report");
        Assertions.assertSame(view, columns.getObjectReferences().getFirst().getObject());
    }

    @Test
    void retainsQualifiedMetadataTargetsAtTheTrailingDot() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        metadata.table("ORDERS");
        for (String sql : List.of("SHOW COLUMNS FROM app.", "EXPORT app. INTO LOCAL CSV FILE 'out.csv'",
            "GRANT SELECT ON app. TO reader")) {
            var model = metadata.recognize(sql);
            int caret = sql.indexOf("app.") + "app.".length();
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.DbObjectFromDbObject.class, model.findLexicalContext(caret).symbolsOrigin(), sql);
            Assertions.assertEquals(0, model.collectDbObjectReferences(Set.of(DBSTable.class)).length, sql);
        }
    }

    @Test
    void modelsPrivilegeTargetsSeparatelyFromRolesAndOptions() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        metadata.table("ITEMS");
        var grant = auxiliary(metadata, "GRANT SELECT, UPDATE(id) ON TABLE app.orders, app.items TO reader, editor WITH GRANT OPTION");
        Assertions.assertEquals(Kind.GRANT, grant.getKind());
        var privileges = Assertions.assertInstanceOf(ObjectPrivileges.class, grant.getAccess().subject());
        Assertions.assertEquals(List.of(new Privilege(PrivilegeKind.SELECT, List.of()), new Privilege(PrivilegeKind.UPDATE, List.of("id"))),
            privileges.privileges());
        Assertions.assertEquals(List.of(new Grantee("reader", false), new Grantee("editor", false)), grant.getAccess().grantees());
        Assertions.assertInstanceOf(GrantOption.class, grant.getAccess().option());
        Assertions.assertEquals(2, grant.getObjectReferences().size());
        Assertions.assertSame(orders, grant.getObjectReferences().getFirst().getObject());

        var revoke = auxiliary(metadata, "REVOKE reporting FROM reader");
        Assertions.assertEquals(Kind.REVOKE, revoke.getKind());
        Assertions.assertEquals(new RoleMembership(List.of("reporting")), revoke.getAccess().subject());
        Assertions.assertTrue(revoke.getObjectReferences().isEmpty());

        var wildcard = auxiliary(metadata, "GRANT ALL PRIVILEGES ON TABLE app.*, app.orders TO reader");
        var wildcardPrivileges = Assertions.assertInstanceOf(ObjectPrivileges.class, wildcard.getAccess().subject());
        var namespace = Assertions.assertInstanceOf(NamespaceWildcard.class, wildcardPrivileges.targets().getFirst());
        Assertions.assertEquals("app", namespace.writtenNamespace());
        Assertions.assertSame(wildcard.getObjectReferences().getFirst(), namespace.reference());
        Assertions.assertSame(RelationalObjectType.TYPE_CATALOG, wildcard.getObjectReferences().getFirst().getObjectType());
        Assertions.assertSame(metadata.schema, wildcard.getObjectReferences().getFirst().getObject());
        Assertions.assertSame(orders, wildcard.getObjectReferences().getLast().getObject());
        var global = auxiliary(metadata, "GRANT ALL ON *.* TO reader");
        var globalPrivileges = Assertions.assertInstanceOf(ObjectPrivileges.class, global.getAccess().subject());
        Assertions.assertEquals(List.of(new GlobalWildcard()), globalPrivileges.targets());
        Assertions.assertTrue(global.getObjectReferences().isEmpty());

        var view = metadata.view("REPORT");
        var viewGrant = auxiliary(metadata, "GRANT SELECT ON VIEW app.report TO reader");
        Assertions.assertSame(view, viewGrant.getObjectReferences().getFirst().getObject());
        var routine = auxiliary(metadata, "GRANT EXECUTE ON app.refresh_orders TO reader");
        Assertions.assertSame(RelationalObjectType.TYPE_PROCEDURE, routine.getObjectReferences().getFirst().getObjectType());
        var explicit = auxiliary(metadata, "GRANT EXECUTE ON TABLE app.orders TO reader");
        Assertions.assertSame(orders, explicit.getObjectReferences().getFirst().getObject());
    }

    @Test
    void retainsUnresolvedPrivilegeTargetInTheStatementModel() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var model = metadata.recognize("REVOKE SELECT ON app.orders, app.missing FROM reader");
        var revoke = Assertions.assertInstanceOf(SQLQueryAuxiliaryStatementModel.class, model.getQueryModel());
        Assertions.assertEquals(AccessAction.REVOKE, revoke.getAccess().action());
        Assertions.assertEquals(List.of(new Grantee("reader", false)), revoke.getAccess().grantees());
        var subject = Assertions.assertInstanceOf(ObjectPrivileges.class, revoke.getAccess().subject());
        var resolved = Assertions.assertInstanceOf(NamedTarget.class, subject.targets().getFirst());
        var unresolved = Assertions.assertInstanceOf(NamedTarget.class, subject.targets().getLast());
        var targets = revoke.getObjectReferences();
        Assertions.assertEquals(2, targets.size());
        Assertions.assertSame(targets.getFirst(), resolved.reference());
        Assertions.assertSame(orders, resolved.reference().getObject());
        Assertions.assertEquals("app.missing", unresolved.writtenName());
        Assertions.assertSame(targets.getLast(), unresolved.reference());
        Assertions.assertNull(unresolved.reference().getObject());
        Assertions.assertEquals(List.of(orders), metadata.resolve(model.collectDbObjectReferences(Set.of(DBSTable.class))));
    }

    @Test
    void modelsAccessScopesAndOptionsWithoutParserNodes() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var defaults = auxiliary(metadata, "ALTER DEFAULT PRIVILEGES FOR USER owner IN SCHEMA app REVOKE SELECT ON TABLES FROM reader");
        Assertions.assertEquals(Kind.ALTER_DEFAULT_PRIVILEGES, defaults.getKind());
        Assertions.assertEquals(AccessAction.REVOKE, defaults.getAccess().action());
        Assertions.assertEquals(new DefaultPrivilegesScope(DefaultPrincipalKind.USER, List.of("owner"), List.of("app")),
            defaults.getAccess().defaults());
        Assertions.assertEquals(List.of(new DefaultTarget(ObjectCategory.TABLES)),
            Assertions.assertInstanceOf(ObjectPrivileges.class, defaults.getAccess().subject()).targets());

        var role = auxiliary(metadata, "GRANT reporting TO GROUP reader WITH INHERIT FALSE GRANTED BY owner");
        Assertions.assertEquals(List.of(new Grantee("reader", true)), role.getAccess().grantees());
        Assertions.assertEquals(new RoleOption(RoleOptionKind.INHERIT, RoleOptionValue.FALSE), role.getAccess().option());
        Assertions.assertEquals("owner", role.getAccess().grantor());

        var all = auxiliary(metadata, "REVOKE GRANT OPTION FOR SELECT ON ALL TABLES IN SCHEMA app FROM reader CASCADE");
        Assertions.assertInstanceOf(GrantOption.class, all.getAccess().option());
        Assertions.assertEquals(RevokeBehavior.CASCADE, all.getAccess().revokeBehavior());
        var schemas = Assertions.assertInstanceOf(ObjectPrivileges.class, all.getAccess().subject());
        var schema = Assertions.assertInstanceOf(AllInSchemaTarget.class, schemas.targets().getFirst());
        Assertions.assertEquals(ObjectCategory.TABLES, schema.category());
        Assertions.assertSame(metadata.schema, schema.reference().getObject());

        var routine = auxiliary(metadata, "GRANT EXECUTE ON FUNCTION app.refresh_orders(IN arg integer) TO reader");
        var routines = Assertions.assertInstanceOf(ObjectPrivileges.class, routine.getAccess().subject());
        var function = Assertions.assertInstanceOf(NamedTarget.class, routines.targets().getFirst());
        Assertions.assertEquals("app.refresh_orders", function.writtenName());
        Assertions.assertEquals(AccessObjectKind.FUNCTION, function.explicitKind());
        Assertions.assertEquals(List.of(new RoutineArgument(RoutineArgumentMode.IN, "arg", "integer")), function.signature().arguments());

        var large = auxiliary(metadata, "GRANT SELECT ON LARGE OBJECT 10, 20 TO reader");
        var objects = Assertions.assertInstanceOf(ObjectPrivileges.class, large.getAccess().subject());
        Assertions.assertEquals(List.of(new LargeObjectTarget("10"), new LargeObjectTarget("20")), objects.targets());
        Assertions.assertTrue(large.getObjectReferences().isEmpty());
    }

    @Test
    void modelsSessionAuthorizationAndNonQueryDdlReferences() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var orders = metadata.table("ORDERS");
        var items = metadata.table("ITEMS");
        for (String value : List.of("reader", "'reader'")) {
            var authorization = auxiliary(metadata, "SET SESSION AUTHORIZATION " + value);
            Assertions.assertEquals(Kind.SET_SESSION_AUTHORIZATION, authorization.getKind());
            Assertions.assertEquals(value, authorization.getAuthorizationValue().getTextContent());
            Assertions.assertTrue(authorization.getObjectReferences().isEmpty());
        }
        var index = auxiliary(metadata, "CREATE INDEX app.idx ON app.orders(id)");
        Assertions.assertEquals(Kind.CREATE_INDEX, index.getKind());
        Assertions.assertSame(orders, index.getObjectReferences().getFirst().getObject());
        var synonym = auxiliary(metadata, "CREATE SYNONYM app.orders_alias FOR app.orders");
        Assertions.assertEquals(Kind.CREATE_SYNONYM, synonym.getKind());
        Assertions.assertSame(orders, synonym.getObjectReferences().getFirst().getObject());
        var truncate = auxiliary(metadata, "TRUNCATE TABLE app.orders, app.items");
        Assertions.assertEquals(Kind.TRUNCATE, truncate.getKind());
        Assertions.assertEquals(List.of(orders, items), truncate.getObjectReferences().stream().map(ref -> ref.getObject()).toList());
    }

    @NotNull
    private static SQLQueryAuxiliaryStatementModel auxiliary(@NotNull ObjectReferenceMetadata metadata, @NotNull String sql) {
        return Assertions.assertInstanceOf(SQLQueryAuxiliaryStatementModel.class, metadata.recognize(sql).getQueryModel(), sql);
    }

    @Test
    void resolvesNextValueForAsASequenceEvenWhenAColumnHasTheSameName() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var sequence = Mockito.mock(DBSSequence.class);
        Mockito.when(sequence.getName()).thenReturn("ORDER_ID");
        Mockito.when(sequence.getDataSource()).thenReturn(metadata.source);
        Mockito.when(sequence.getParentObject()).thenReturn(metadata.schema);
        Mockito.when(metadata.schema.getChild(metadata.monitor, "ORDER_ID")).thenReturn(sequence);
        var table = metadata.table("ORDERS");
        metadata.column(table, "ORDER_ID");

        String sql = "SELECT NEXT VALUE FOR app.order_id FROM app.orders app";
        var model = metadata.recognize(sql);
        var value = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("NEXT")));
        Assertions.assertEquals(SQLQueryExprType.NUMERIC, value.getValueType());
        var references = model.collectDbObjectReferences(Set.of(DBSSequence.class));
        Assertions.assertEquals(List.of(sequence), metadata.resolve(references));
        Assertions.assertEquals(0, model.collectDbObjectReferences(Set.of(DBSTableColumn.class)).length);
    }

    @Test
    void resolvesXmlAndLargeObjectTypesThroughTheirBaseNames() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var provider = (DBPDataTypeProvider) metadata.source;
        var xml = Mockito.mock(DBSDataType.class);
        Mockito.when(xml.getName()).thenReturn("XML");
        Mockito.when(xml.getDataKind()).thenReturn(DBPDataKind.CONTENT);
        Mockito.when(xml.getDataSource()).thenReturn(metadata.source);
        Mockito.when(provider.resolveDataType(metadata.monitor, "XML")).thenReturn(xml);
        var lob = Mockito.mock(DBSDataType.class);
        Mockito.when(lob.getName()).thenReturn("CHARACTER LARGE OBJECT");
        Mockito.when(lob.getDataKind()).thenReturn(DBPDataKind.CONTENT);
        Mockito.when(lob.getDataSource()).thenReturn(metadata.source);
        Mockito.when(provider.resolveDataType(metadata.monitor, "CHARACTER LARGE OBJECT")).thenReturn(lob);

        var model = metadata.recognize("SELECT CAST(NULL AS XML(DOCUMENT app.catalog)), CAST(NULL AS CHARACTER LARGE OBJECT(2M))");
        var references = model.collectDbObjectReferences(Set.of(DBSDataType.class));
        Assertions.assertEquals(Set.of(xml, lob), new HashSet<>(metadata.resolve(references)));
    }

    @Test
    void collectsResolvedCastType() throws Exception {
        var metadata = new ObjectReferenceMetadata(new BasicSQLDialect() {
            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    public boolean supportsArbitraryTypedLiteralPrefixes() {
                        return true;
                    }
                };
            }
        });
        var type = Mockito.mock(DBSDataType.class);
        Mockito.when(type.getName()).thenReturn("CUSTOM_TYPE");
        Mockito.when(type.getDataKind()).thenReturn(DBPDataKind.STRING);
        Mockito.when(type.getDataSource()).thenReturn(metadata.source);
        Mockito.when(type.getParentObject()).thenReturn(metadata.schema);
        Mockito.when(metadata.schema.getChild(metadata.monitor, "CUSTOM_TYPE")).thenReturn(type);

        var references = metadata.recognize("SELECT 1::app.custom_type").collectDbObjectReferences(Set.of(DBSDataType.class));
        Assertions.assertEquals(List.of(type), metadata.resolve(references));

        references = metadata.recognize("SELECT app.custom_type 'value'").collectDbObjectReferences(Set.of(DBSDataType.class));
        Assertions.assertEquals(List.of(type), metadata.resolve(references));

        references = metadata.recognize("SELECT SUBSTRING(ROW(CAST('text' AS app.custom_type)).1 FROM 1)")
            .collectDbObjectReferences(Set.of(DBSDataType.class));
        Assertions.assertEquals(List.of(type), metadata.resolve(references));
    }

    @Test
    void resolvesAnUnambiguousReceiverMethodAgainstItsType() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var type = Mockito.mock(DBSDataType.class);
        var resultType = Mockito.mock(DBSDataType.class);
        var method = Mockito.mock(DBSEntityMethod.class);
        Mockito.when(type.getName()).thenReturn("CUSTOM_TYPE");
        Mockito.when(type.getDataKind()).thenReturn(DBPDataKind.STRUCT);
        Mockito.when(type.getDataSource()).thenReturn(metadata.source);
        Mockito.when(type.getParentObject()).thenReturn(metadata.schema);
        Mockito.when(metadata.schema.getChild(metadata.monitor, "CUSTOM_TYPE")).thenReturn(type);
        Mockito.when(resultType.getDataKind()).thenReturn(DBPDataKind.STRING);
        Mockito.when(method.getName()).thenReturn("RENDER");
        Mockito.when(method.getResultType()).thenReturn(resultType);
        Mockito.doReturn(List.of(method)).when(type).getMethods(metadata.monitor);

        String sql = "SELECT (CAST(1 AS app.custom_type)).render()";
        var model = metadata.recognize(sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var resultColumn = Assertions.assertInstanceOf(SQLQuerySelectionResultColumnSpec.class, projection.getResult().getSublists().getFirst());
        var expression = Assertions.assertInstanceOf(SQLQueryValueMemberCallExpression.class,
            resultColumn.getValueExpression());
        Assertions.assertEquals(DBPDataKind.STRING, expression.getValueType().getDataKind());
        var definition = Assertions.assertInstanceOf(SQLQuerySymbolByDbObjectDefinition.class, expression.getMember().getDefinition());
        Assertions.assertSame(method, definition.getDbObject());
    }

    @Test
    void compositeFieldOrdinalUsesMetadataOrderInsteadOfNameLookupOrder() throws DBException {
        var metadata = new ObjectReferenceMetadata();
        var monitor = metadata.monitor;
        var composite = Mockito.mock(DBSDataType.class, Mockito.withSettings().extraInterfaces(DBSEntity.class));
        Mockito.when(composite.getDataKind()).thenReturn(DBPDataKind.STRUCT);
        Mockito.when(composite.getDataSource()).thenReturn(metadata.source);
        var first = Mockito.mock(DBSTableColumn.class);
        Mockito.when(first.getName()).thenReturn("z");
        Mockito.when(first.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        var last = Mockito.mock(DBSTableColumn.class);
        Mockito.when(last.getName()).thenReturn("a");
        Mockito.when(last.getDataKind()).thenReturn(DBPDataKind.STRING);
        Mockito.doReturn(List.of(first, last)).when((DBSEntity) composite).getAttributes(monitor);

        var type = SQLQueryExprType.forTypedObject(monitor, composite, SQLQuerySymbolClass.TYPE);
        Assertions.assertEquals(DBPDataKind.NUMERIC, type.getPositionalMemberType(monitor, 0).getDataKind());
        Assertions.assertEquals(DBPDataKind.STRING, type.getOrdinalMemberType(monitor, -1).getDataKind());
        Assertions.assertNull(type.getOrdinalMemberType(monitor, 0));
        String firstName = SQLUtils.identifierToCanonicalForm(BasicSQLDialect.INSTANCE, "z", false, true);
        Assertions.assertEquals(DBPDataKind.NUMERIC, type.findNamedMemberType(monitor, firstName).getDataKind());
    }

    @Test
    void checksCollationNamesUsingTheActiveCatalogProvider() throws Exception {
        var metadata = new ObjectReferenceMetadata();
        var catalog = Mockito.mock(DBSCatalog.class, Mockito.withSettings().extraInterfaces(DBSCollationProvider.class));
        var defaults = Mockito.mock(DBCExecutionContextDefaults.class);
        Mockito.doReturn(catalog).when(defaults).getDefaultCatalog();
        Mockito.doReturn(defaults).when(metadata.executionContext).getContextDefaults();
        Mockito.when(((DBSCollationProvider) catalog).isCollationSupported(metadata.monitor, "Latin1_General_CI_AS")).thenReturn(true);

        String sql = "SELECT items.label COLLATE Latin1_General_CI_AS FROM (SELECT 'text' AS label) items";
        var model = metadata.recognize(sql);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var resultColumn = Assertions.assertInstanceOf(SQLQuerySelectionResultColumnSpec.class, projection.getResult().getSublists().getFirst());
        var expression = Assertions.assertInstanceOf(SQLQueryValueCollationExpression.class,
            resultColumn.getValueExpression());
        Assertions.assertEquals("Latin1_General_CI_AS", expression.getCollationName().getTextContent());
        Assertions.assertEquals(DBPDataKind.STRING, expression.getValueType().getDataKind());
        var operand = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, expression.getOperand());
        Assertions.assertNotNull(operand.getColumnIfTrivialExpression());
        Assertions.assertSame(operand.getValueType(), expression.getValueType());
        Mockito.verify((DBSCollationProvider) catalog).isCollationSupported(metadata.monitor, "Latin1_General_CI_AS");
    }

    @Test
    void postgreSqlShiftUsesResolvedTypesRatherThanCastSpellings() throws DBException {
        var metadata = new ObjectReferenceMetadata(new BasicSQLDialect() {
            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    public boolean supportsPostgreSQLSymbolicOperators() {
                        return true;
                    }
                };
            }
        });
        var provider = (DBPDataTypeProvider) metadata.source;
        var integral = Mockito.mock(DBSDataType.class);
        Mockito.when(integral.getName()).thenReturn("CUSTOM_INTEGRAL");
        Mockito.when(integral.getTypeID()).thenReturn(Types.INTEGER);
        Mockito.when(integral.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(integral.getDataSource()).thenReturn(metadata.source);
        Mockito.when(provider.resolveDataType(metadata.monitor, "CUSTOM_INTEGRAL")).thenReturn(integral);
        var decimal = Mockito.mock(DBSDataType.class);
        Mockito.when(decimal.getName()).thenReturn("BIGINT");
        Mockito.when(decimal.getTypeID()).thenReturn(Types.DECIMAL);
        Mockito.when(decimal.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(decimal.getDataSource()).thenReturn(metadata.source);
        Mockito.when(provider.resolveDataType(metadata.monitor, "BIGINT")).thenReturn(decimal);

        var model = metadata.recognize("SELECT CAST(4 AS CUSTOM_INTEGRAL) >> 1, CAST(4 AS BIGINT) >> 1");
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var columns = projection.getResult().getSublists();
        var accepted = Assertions.assertInstanceOf(SQLQuerySelectionResultColumnSpec.class, columns.get(0));
        var ambiguous = Assertions.assertInstanceOf(SQLQuerySelectionResultColumnSpec.class, columns.get(1));
        Assertions.assertEquals(DBPDataKind.NUMERIC, accepted.getValueExpression().getValueType().getDataKind());
        Assertions.assertEquals(DBPDataKind.UNKNOWN, ambiguous.getValueExpression().getValueType().getDataKind());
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
        private final BasicSQLDialect dialect;
        private final DBPDataSource source = Mockito.mock(
            DBPDataSource.class,
            Mockito.withSettings().extraInterfaces(DBSObjectContainer.class, DBPDataTypeProvider.class)
        );
        private final DBSSchema schema = Mockito.mock(DBSSchema.class);
        private final DBCExecutionContext executionContext = Mockito.mock(DBCExecutionContext.class);
        private final SQLSyntaxManager syntax = new SQLSyntaxManager();

        private ObjectReferenceMetadata() throws DBException {
            this(BasicSQLDialect.INSTANCE);
        }

        private ObjectReferenceMetadata(@NotNull BasicSQLDialect dialect) throws DBException {
            this.dialect = dialect;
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
        private DBSView view(@NotNull String name) throws DBException {
            var view = Mockito.mock(DBSView.class);
            Mockito.when(view.getName()).thenReturn(name);
            Mockito.when(view.getDataSource()).thenReturn(this.source);
            Mockito.when(view.getParentObject()).thenReturn(this.schema);
            Mockito.when(this.schema.getChild(this.monitor, name)).thenReturn(view);
            return view;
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
