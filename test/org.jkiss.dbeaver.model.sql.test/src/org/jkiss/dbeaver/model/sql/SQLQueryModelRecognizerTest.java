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
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProjectionAliasVisibilityScope;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.parser.SQLIdentifierDetector;
import org.jkiss.dbeaver.model.sql.semantics.*;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionDummyContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionRealContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryExprType;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryLocalVariableInfo;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryRowsSourceContext;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryNodeModelVisitor;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryVariableClause;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryVariableStatementModel;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryColumnConstraintKind;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryColumnConstraintSpec;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryTableAlterModel;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryTableCreateModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryUpdateModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueAggregateCallExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueArrayConstructorExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueConstantExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFunctionExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueMemberExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueOperatorExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueRecordConstructorExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTargetReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTypeCastExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.programmaticals.*;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsLocalTableModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionDistinctModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQuerySelectionResultColumnSpec;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.*;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMTreeTermErrorNode;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.DBSTypeDescriptor;
import org.jkiss.dbeaver.model.struct.DBSTypedObjectEx2;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Proxy;
import java.util.*;

public class SQLQueryModelRecognizerTest extends DBeaverUnitTest {

    @Test
    void capturedTypeLookupOrderAndDistinctBaseFallback() throws Exception {
        var monitor = new VoidProgressMonitor();
        var connection = Mockito.mock(SQLQueryConnectionContext.class);
        var context = Mockito.mock(SQLQueryRowsSourceContext.class);
        Mockito.when(context.getConnectionInfo()).thenReturn(connection);
        var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
        Mockito.when(statistics.useRealMetadata()).thenReturn(true);
        Mockito.when(statistics.getMonitor()).thenReturn(monitor);
        var reference = typeReference("numeric(10,2)", null, true, "UNSIGNED");
        var metadata = Mockito.mock(DBSDataType.class);
        Mockito.when(metadata.getFullTypeName()).thenReturn("numeric");
        Mockito.when(metadata.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(connection.resolveDataType(monitor, "numeric(10,2) UNSIGNED")).thenThrow(new DBException("unsupported"));
        Mockito.when(connection.resolveDataType(monitor, "numeric")).thenReturn(metadata);
        var resolved = SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference);
        Assertions.assertSame(metadata, resolved.getTypedDbObject());
        Assertions.assertEquals(List.of("UNSIGNED"), resolved.getModifiers());
        Assertions.assertEquals("numeric(10,2) UNSIGNED", resolved.getDisplayName());
        var order = Mockito.inOrder(connection);
        order.verify(connection).isDummy();
        order.verify(connection).resolveDataType(monitor, "numeric(10,2) UNSIGNED");
        order.verify(connection).resolveDataType(monitor, "numeric(10,2)");
        order.verify(connection).resolveDataType(monitor, "numeric");
        order.verifyNoMoreInteractions();

        Mockito.clearInvocations(connection);
        SQLQuerySemanticUtils.resolveTypeReference(context, statistics,
            typeReference("numeric", null, false));
        Mockito.verify(connection).resolveDataType(monitor, "numeric");
        Mockito.verify(connection).isDummy();
        Mockito.verifyNoMoreInteractions(connection);
    }

    @Test
    void capturedQuotedPartsAndStructuralTypeSpellings() throws Exception {
        var reference = recognizedType("\"app.with.dot\".\"My Type\"(10)");
        Assertions.assertEquals(List.of("\"app.with.dot\"", "\"My Type\""), reference.nameParts());
        Assertions.assertEquals("\"app.with.dot\".\"My Type\"", reference.baseSpelling());
        Assertions.assertThrows(UnsupportedOperationException.class, () -> reference.nameParts().clear());
        Assertions.assertEquals("TIMESTAMP WITH TIME ZONE",
            recognizedType("TIMESTAMP(6) WITH TIME ZONE").baseSpelling());
        Assertions.assertEquals("CHARACTER VARYING",
            recognizedType("CHARACTER VARYING(12)").baseSpelling());
        var national = recognizedType("NATIONAL CHARACTER VARYING(12)");
        Assertions.assertEquals(List.of("NATIONAL CHARACTER VARYING"), national.nameParts());
        Assertions.assertEquals("NATIONAL CHARACTER VARYING(12)", national.fullSpelling());
    }

    @Test
    void innerTypeModifiersRetainPositionAndStructuralName() throws Exception {
        for (String spelling : List.of("CHARACTER VARYING(20)", "LONG RAW", "DOUBLE PRECISION")) {
            var reference = recognizedType(spelling);
            Assertions.assertEquals(spelling, reference.fullSpelling());
            Assertions.assertEquals(spelling.substring(0, spelling.indexOf(' '))
                + (spelling.contains("(") ? spelling.substring(spelling.indexOf('(')) : ""), reference.spelling());
            Assertions.assertEquals(List.of(spelling.substring(spelling.indexOf(' ') + 1).split("\\(")[0]), reference.modifiers());
            Assertions.assertEquals(List.of(spelling.split("\\(")[0]), reference.nameParts(),
                "base=" + reference.baseSpelling() + ", syntax=" + reference.syntax().getTextContent());
            var context = Mockito.mock(SQLQueryRowsSourceContext.class);
            var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
            Assertions.assertEquals(spelling,
                SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference).getDisplayName());
        }
        var quoted = recognizedType("\"LONG\" RAW");
        Assertions.assertEquals(List.of("\"LONG\""), quoted.nameParts(),
            "base=" + quoted.baseSpelling() + ", qualified=" + (quoted.qualifiedName() == null ? null : quoted.qualifiedName().stringParts));
        Assertions.assertEquals(List.of("APP", "LONG"), recognizedType("app.long RAW").nameParts());
    }

    @Test
    void providerTriesCompleteInnerModifierSignatureBeforeBase() throws Exception {
        var monitor = new VoidProgressMonitor();
        var connection = Mockito.mock(SQLQueryConnectionContext.class);
        var context = Mockito.mock(SQLQueryRowsSourceContext.class);
        Mockito.when(context.getConnectionInfo()).thenReturn(connection);
        var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
        Mockito.when(statistics.useRealMetadata()).thenReturn(true);
        Mockito.when(statistics.getMonitor()).thenReturn(monitor);
        var reference = recognizedType("CHARACTER VARYING(20)");
        var metadata = Mockito.mock(DBSDataType.class);
        Mockito.when(metadata.getFullTypeName()).thenReturn("CHARACTER VARYING");
        Mockito.when(metadata.getDataKind()).thenReturn(DBPDataKind.STRING);
        Mockito.when(connection.resolveDataType(monitor, "CHARACTER VARYING")).thenReturn(metadata);
        var resolved = SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference);
        Assertions.assertSame(metadata, resolved.getTypedDbObject());
        Assertions.assertEquals("CHARACTER VARYING(20)", resolved.getDisplayName());
        var order = Mockito.inOrder(connection);
        order.verify(connection).isDummy();
        order.verify(connection).resolveDataType(monitor, "CHARACTER VARYING(20)");
        order.verify(connection).resolveDataType(monitor, "CHARACTER(20)");
        order.verify(connection).resolveDataType(monitor, "CHARACTER VARYING");
        Assertions.assertEquals(List.of("CHARACTER VARYING"), reference.nameParts());

        Mockito.clearInvocations(connection);
        Mockito.when(connection.resolveDataType(monitor, "CHARACTER VARYING(20)")).thenReturn(metadata);
        SQLQuerySemanticUtils.resolveTypeReference(context, statistics, recognizedType("CHARACTER VARYING(20)"));
        Mockito.verify(connection).resolveDataType(monitor, "CHARACTER VARYING(20)");
        Mockito.verify(connection, Mockito.never()).resolveDataType(monitor, "CHARACTER VARYING");
    }

    @Test
    void dummyAndMetadataDisabledTypeReferencesNeverLookup() throws Exception {
        var connection = Mockito.mock(SQLQueryConnectionContext.class);
        var context = Mockito.mock(SQLQueryRowsSourceContext.class);
        Mockito.when(context.getConnectionInfo()).thenReturn(connection);
        var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
        var reference = typeReference("numeric(10,2)", null, true, "UNSIGNED", "ZEROFILL");
        Assertions.assertEquals("numeric(10,2) UNSIGNED ZEROFILL",
            SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference).getDisplayName());
        Mockito.verifyNoInteractions(connection);
        Mockito.when(statistics.useRealMetadata()).thenReturn(true);
        Mockito.when(connection.isDummy()).thenReturn(true);
        Assertions.assertEquals(reference.modifiers(), SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference).getModifiers());
        Mockito.verify(connection).isDummy();
        Mockito.verifyNoMoreInteractions(connection);
    }

    @Test
    void structuralLookupUsesOnlyCompleteCapturedNames() throws Exception {
        var monitor = new VoidProgressMonitor();
        var connection = Mockito.mock(SQLQueryConnectionContext.class);
        var context = Mockito.mock(SQLQueryRowsSourceContext.class);
        Mockito.when(context.getConnectionInfo()).thenReturn(connection);
        var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
        Mockito.when(statistics.useRealMetadata()).thenReturn(true);
        Mockito.when(statistics.getMonitor()).thenReturn(monitor);
        var reference = typeReference("\"app.with.dot\".\"My Type\"(10)", "\"app.with.dot\".\"My Type\"", true);
        SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference);
        var order = Mockito.inOrder(connection);
        order.verify(connection).isDummy();
        order.verify(connection).resolveDataType(monitor, reference.spelling());
        order.verify(connection).resolveDataType(monitor, reference.baseSpelling());
        var lookups = Mockito.mockingDetails(connection).getInvocations().stream()
            .filter(invocation -> invocation.getMethod().getName().equals("findRealObjectsImpl")).toList();
        Assertions.assertEquals(1, lookups.size());
        Assertions.assertEquals(List.of("\"app.with.dot\"", "\"My Type\""), lookups.getFirst().getArgument(1));

        Mockito.clearInvocations(connection);
        String signature = "Tuple(amount UInt64, label String)";
        var fallback = SQLQuerySemanticUtils.resolveTypeReference(context, statistics, syntaxNode("unknown", signature), signature);
        Assertions.assertEquals(signature, fallback.getDisplayName());
        Mockito.verify(connection).isDummy();
        Mockito.verify(connection).resolveDataType(monitor, signature);
        Mockito.verifyNoMoreInteractions(connection);

        Assertions.assertTrue(recognizedType("app.").nameParts().isEmpty());
        Assertions.assertTrue(recognizedType("numeric(10,").nameParts().isEmpty());
    }

    @Test
    void emptyTypeModifiersPreserveTypeIdentity() {
        SQLQueryExprType base = SQLQueryExprType.NUMERIC;
        Assertions.assertSame(base, SQLQueryExprType.withModifiers(base, List.of()));
        SQLQueryExprType modified = SQLQueryExprType.withModifiers(base, List.of("UNSIGNED"));
        Assertions.assertSame(modified, SQLQueryExprType.withModifiers(modified, List.of()));
    }

    @Test
    void typeModifiersPreserveOrderAndDuplicates() {
        SQLQueryExprType base = SQLQueryExprType.NUMERIC;
        var modifiers = new ArrayList<>(List.of("UNSIGNED", "ZEROFILL", "UNSIGNED"));
        var modified = SQLQueryExprType.withModifiers(base, modifiers);
        modifiers.clear();

        Assertions.assertEquals(List.of("UNSIGNED", "ZEROFILL", "UNSIGNED"), modified.getModifiers());
        Assertions.assertEquals("NUMERIC UNSIGNED ZEROFILL UNSIGNED", modified.getDisplayName());
        Assertions.assertThrows(UnsupportedOperationException.class, () -> modified.getModifiers().add("OTHER"));
        Assertions.assertSame(modified, SQLQueryExprType.withModifiers(modified, modified.getModifiers()));

        var identical = SQLQueryExprType.withModifiers(base, List.of("UNSIGNED", "ZEROFILL", "UNSIGNED"));
        Assertions.assertEquals(modified.getModifiers(), SQLQueryExprType.tryCombineIfMatches(modified, identical).getModifiers());
        var reordered = SQLQueryExprType.withModifiers(base, List.of("UNSIGNED", "UNSIGNED", "ZEROFILL"));
        Assertions.assertSame(base, SQLQueryExprType.tryCombineIfMatches(modified, reordered));
        var deduplicated = SQLQueryExprType.withModifiers(base, List.of("UNSIGNED", "ZEROFILL"));
        Assertions.assertSame(base, SQLQueryExprType.tryCombineIfMatches(modified, deduplicated));
    }

    @Test
    void modifiedTypesDelegateMetadataAndMemberLookups() throws Exception {
        var monitor = new VoidProgressMonitor();
        var typedObject = Mockito.mock(DBSDataType.class);
        Mockito.when(typedObject.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(typedObject.getFullTypeName()).thenReturn("decimal");
        var base = SQLQueryExprType.forTypedObject(monitor, typedObject, SQLQuerySymbolClass.OBJECT);
        var modified = SQLQueryExprType.withModifiers(base, List.of("UNSIGNED"));
        Assertions.assertSame(typedObject, modified.getTypedDbObject());
        Assertions.assertSame(base.getDeclaratorDefinition(), modified.getDeclaratorDefinition());
        Assertions.assertEquals(DBPDataKind.NUMERIC, modified.getDataKind());
        Assertions.assertEquals("decimal UNSIGNED", modified.getDisplayName());

        var array = SQLQueryExprType.forSynthesizedArray("amounts", base.getDeclaratorDefinition(), base);
        var modifiedArray = SQLQueryExprType.withModifiers(array, List.of("UNSIGNED"));
        Assertions.assertSame(base, modifiedArray.findIndexedItemType(monitor, 1, null));

        var composite = SQLQueryExprType.forSynthesizedComposite(
            "record_type", Mockito.mock(DBPDataSource.class), base.getDeclaratorDefinition(), Map.of("amount", base));
        var modifiedComposite = SQLQueryExprType.withModifiers(composite, List.of("UNSIGNED"));
        Assertions.assertSame(base, modifiedComposite.findNamedMemberType(monitor, "amount"));
        Assertions.assertEquals(composite.getNamedMembers(monitor), modifiedComposite.getNamedMembers(monitor));
    }

    @Test
    void fullSignatureProviderResolvesNamedTupleMembers() throws Exception {
        var monitor = new VoidProgressMonitor();
        var dialect = BasicSQLDialect.INSTANCE;
        var source = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBPDataTypeProvider.class, DBSObjectContainer.class));
        var provider = (DBPDataTypeProvider) source;
        var container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(source.getContainer()).thenReturn(container);
        Mockito.when(container.isExtraMetadataReadEnabled()).thenReturn(true);
        Mockito.when(((DBSObjectContainer) source).getDataSource()).thenReturn(source);
        Mockito.when(source.getSQLDialect()).thenReturn(dialect);
        var execution = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(source);
        var context = new SQLQueryRowsSourceContext(new SQLQueryConnectionRealContext(
            dialect, SQLQueryVariablesSubset.EMPTY, new SQLIdentifierDetector(dialect), execution,
            false, Map.of(), rows -> List.of()));
        var statistics = realMetadataContext(monitor, execution, dialect);

        String signature = "Tuple(amount UInt64, label String)";
        var amount = Mockito.mock(DBSTypeDescriptor.class);
        Mockito.when(amount.getKind()).thenReturn(DBSTypeDescriptor.Kind.SIMPLE);
        Mockito.when(amount.getTypeName()).thenReturn("UInt64");
        var tupleDescriptor = Mockito.mock(DBSTypeDescriptor.class);
        Mockito.when(tupleDescriptor.getKind()).thenReturn(DBSTypeDescriptor.Kind.COMPOSITE);
        Mockito.when(tupleDescriptor.getTypeName()).thenReturn(signature);
        Mockito.when(tupleDescriptor.findCompositeMember(monitor, "amount")).thenReturn(amount);
        var tuple = Mockito.mock(DBSDataType.class, Mockito.withSettings().extraInterfaces(DBSTypedObjectEx2.class));
        Mockito.when(tuple.getDataKind()).thenReturn(DBPDataKind.STRUCT);
        Mockito.when(tuple.getFullTypeName()).thenReturn(signature);
        Mockito.when(((DBSTypedObjectEx2) tuple).getTypeDescriptor(monitor)).thenReturn(tupleDescriptor);
        Mockito.when(provider.resolveDataType(monitor, signature)).thenReturn(tuple);

        SQLQueryExprType resolved = SQLQuerySemanticUtils.resolveTypeReference(
            context, statistics, typeReference(signature, "Tuple", true));
        Assertions.assertSame(tuple, resolved.getTypedDbObject());
        Assertions.assertEquals(DBPDataKind.STRUCT, resolved.getDataKind());
        Assertions.assertEquals("UInt64", resolved.findNamedMemberType(monitor, "amount").getDisplayName());
        Mockito.verify(provider).resolveDataType(monitor, signature);

        String qualifiedSignature = "app." + signature;
        Mockito.when(provider.resolveDataType(monitor, qualifiedSignature)).thenReturn(tuple);
        SQLQueryExprType qualified = SQLQuerySemanticUtils.resolveTypeReference(
            context, statistics, typeReference(qualifiedSignature, "app.Tuple", true));
        Assertions.assertSame(tuple, qualified.getTypedDbObject());
        Assertions.assertEquals("UInt64", qualified.findNamedMemberType(monitor, "amount").getDisplayName());

        String quotedSignature = "\"app\".\"Tuple\"(amount UInt64, label String)";
        Mockito.when(provider.resolveDataType(monitor, quotedSignature)).thenReturn(tuple);
        SQLQueryExprType quoted = SQLQuerySemanticUtils.resolveTypeReference(
            context, statistics, typeReference(quotedSignature, "\"app\".\"Tuple\"", true));
        Assertions.assertSame(tuple, quoted.getTypedDbObject());
        Assertions.assertEquals("UInt64", quoted.findNamedMemberType(monitor, "amount").getDisplayName());

        var bareTuple = Mockito.mock(DBSDataType.class);
        Mockito.when(bareTuple.getFullTypeName()).thenReturn("Tuple");
        Mockito.when(bareTuple.getDataKind()).thenReturn(DBPDataKind.STRUCT);
        Mockito.when(provider.resolveDataType(monitor, signature)).thenReturn(bareTuple);
        SQLQueryExprType fallback = SQLQuerySemanticUtils.resolveTypeReference(
            context, statistics, typeReference(signature, "Tuple", true));
        Assertions.assertSame(bareTuple, fallback.getTypedDbObject());
        Assertions.assertEquals("Tuple", fallback.getDisplayName());
        Assertions.assertNull(fallback.findNamedMemberType(monitor, "amount"));
        Mockito.when(provider.resolveDataType(monitor, qualifiedSignature)).thenReturn(bareTuple);
        SQLQueryExprType qualifiedFallback = SQLQuerySemanticUtils.resolveTypeReference(
            context, statistics, typeReference(qualifiedSignature, "app.Tuple", true));
        Assertions.assertSame(bareTuple, qualifiedFallback.getTypedDbObject());
        Assertions.assertEquals("Tuple", qualifiedFallback.getDisplayName());
    }

    @Test
    void precisionFallsBackToBaseNameMetadata() throws Exception {
        var monitor = new VoidProgressMonitor();
        var dialect = BasicSQLDialect.INSTANCE;
        var source = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBPDataTypeProvider.class, DBSObjectContainer.class));
        var provider = (DBPDataTypeProvider) source;
        var container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(source.getContainer()).thenReturn(container);
        Mockito.when(container.isExtraMetadataReadEnabled()).thenReturn(true);
        Mockito.when(((DBSObjectContainer) source).getDataSource()).thenReturn(source);
        Mockito.when(source.getSQLDialect()).thenReturn(dialect);
        var numeric = Mockito.mock(DBSDataType.class);
        Mockito.when(numeric.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(numeric.getFullTypeName()).thenReturn("numeric");
        var schema = Mockito.mock(DBSSchema.class);
        Mockito.when(schema.getChild(monitor, "NUMERIC")).thenReturn(numeric);
        var defaults = Mockito.mock(DBCExecutionContextDefaults.class);
        Mockito.when(defaults.getDefaultSchema()).thenReturn(schema);
        var execution = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(source);
        Mockito.when(execution.getContextDefaults()).thenReturn(defaults);
        var context = new SQLQueryRowsSourceContext(new SQLQueryConnectionRealContext(
            dialect, SQLQueryVariablesSubset.EMPTY, new SQLIdentifierDetector(dialect), execution,
            false, Map.of(), rows -> List.of()));

        SQLQueryExprType resolved = SQLQuerySemanticUtils.resolveTypeReference(
            context, realMetadataContext(monitor, execution, dialect), typeReference("numeric(10,2)", null, true));
        Assertions.assertSame(numeric, resolved.getTypedDbObject());
        Assertions.assertEquals(DBPDataKind.NUMERIC, resolved.getDataKind());
        Mockito.verify(provider).resolveDataType(monitor, "numeric(10,2)");
        Mockito.verify(provider).resolveDataType(monitor, "numeric");
        Mockito.verify(schema).getChild(monitor, "NUMERIC");
    }

    @Test
    void providerFullNameWithModifiersDoesNotRepeatSuffix() throws Exception {
        var monitor = new VoidProgressMonitor();
        var dialect = Mockito.spy(BasicSQLDialect.INSTANCE);
        SQLDialectFeatures features = new AbstractSQLDialectFeatures() {
            @Override
            public Set<String> getTypeModifierKeywords() {
                return Set.of("UNSIGNED", "ZEROFILL");
            }
        };
        Mockito.doReturn(features).when(dialect).getDialectFeatures();
        var source = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBPDataTypeProvider.class));
        var provider = (DBPDataTypeProvider) source;
        var execution = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(source);
        var context = new SQLQueryRowsSourceContext(new SQLQueryConnectionRealContext(
            dialect, SQLQueryVariablesSubset.EMPTY, new SQLIdentifierDetector(dialect), execution,
            false, Map.of(), rows -> List.of()));
        var metadata = Mockito.mock(DBSDataType.class);
        Mockito.when(metadata.getFullTypeName()).thenReturn("int UNSIGNED ZEROFILL");
        Mockito.when(metadata.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(provider.resolveDataType(monitor, "int UNSIGNED ZEROFILL")).thenReturn(metadata);

        SQLQueryExprType resolved = SQLQuerySemanticUtils.resolveTypeReference(
            context, realMetadataContext(monitor, execution, dialect),
            typeReference("int", null, false, "UNSIGNED", "ZEROFILL"));
        Assertions.assertSame(metadata, resolved.getTypedDbObject());
        Assertions.assertEquals(List.of("UNSIGNED", "ZEROFILL"), resolved.getModifiers());
        Assertions.assertEquals("int UNSIGNED ZEROFILL", resolved.getDisplayName());
        Mockito.verify(provider).resolveDataType(monitor, "int UNSIGNED ZEROFILL");

        var unsigned = Mockito.mock(DBSDataType.class);
        Mockito.when(unsigned.getFullTypeName()).thenReturn("int UNSIGNED");
        Mockito.when(unsigned.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(provider.resolveDataType(monitor, "int UNSIGNED")).thenReturn(unsigned);
        SQLQueryExprType singleModifier = SQLQuerySemanticUtils.resolveTypeReference(
            context, realMetadataContext(monitor, execution, dialect), typeReference("int", null, false, "UNSIGNED"));
        Assertions.assertSame(unsigned, singleModifier.getTypedDbObject());
        Assertions.assertEquals(List.of("UNSIGNED"), singleModifier.getModifiers());
        Assertions.assertEquals("int UNSIGNED", singleModifier.getDisplayName());
    }

    private static SQLQueryRecognitionContext realMetadataContext(
        @NotNull VoidProgressMonitor monitor, @NotNull DBCExecutionContext execution, @NotNull SQLDialect dialect
    ) {
        SQLSyntaxManager syntax = new SQLSyntaxManager();
        syntax.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        return new SQLQueryRecognitionContext(monitor, execution, true, false, syntax, dialect);
    }

    private static SQLQueryModelRecognizer.TypeReference typeReference(
        @NotNull String spelling, String qualifiedName, boolean hasArguments, String... modifiers
    ) {
        List<STMTreeNode> typeChildren = new ArrayList<>();
        String name = qualifiedName != null ? qualifiedName : hasArguments ? spelling.substring(0, spelling.indexOf('(')) : spelling;
        List<STMTreeNode> identifiers = new ArrayList<>();
        for (String part : SQLUtils.splitFullIdentifier(name, ".", BasicSQLDialect.INSTANCE.getIdentifierQuoteStrings(), true)) {
            if (!identifiers.isEmpty()) {
                identifiers.add(syntaxNode("Period", "."));
            }
            identifiers.add(syntaxNode(STMKnownRuleNames.identifier, part));
        }
        typeChildren.add(syntaxNode(STMKnownRuleNames.qualifiedName, name, identifiers));
        if (hasArguments) {
            typeChildren.add(syntaxNode(STMKnownRuleNames.typeArguments, spelling.substring(spelling.indexOf('('))));
        }
        STMTreeNode dataType = syntaxNode(STMKnownRuleNames.dataType, spelling, typeChildren);
        List<STMTreeNode> children = new ArrayList<>();
        children.add(dataType);
        for (String modifier : modifiers) {
            children.add(syntaxNode(STMKnownRuleNames.typeModifier, modifier));
        }
        return new SQLQueryModelRecognizer.TypeReference(spelling, name,
            Arrays.stream(SQLUtils.splitFullIdentifier(name, ".", BasicSQLDialect.INSTANCE.getIdentifierQuoteStrings(), true))
                .map(part -> SQLUtils.identifierToCanonicalForm(BasicSQLDialect.INSTANCE, part, false, false)).toList(),
            List.of(modifiers), syntaxNode("typeReference", spelling, children), null);
    }

    private static SQLQueryModelRecognizer.TypeReference recognizedType(String spelling) throws Exception {
        String sql = "SELECT CAST(1 AS " + spelling + ")";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var cast = model.findNodeContaining(sql.indexOf("CAST") + 1);
        var field = org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTypeCastExpression.class
            .getDeclaredField("typeReference");
        field.setAccessible(true);
        return (SQLQueryModelRecognizer.TypeReference) field.get(cast);
    }

    @Test
    void recognizedTypeBindsProviderMetadataWithoutParentAndSurvivesDescriptorFailure() throws Exception {
        var monitor = new VoidProgressMonitor();
        var connection = Mockito.mock(SQLQueryConnectionContext.class);
        var context = Mockito.mock(SQLQueryRowsSourceContext.class);
        Mockito.when(context.getConnectionInfo()).thenReturn(connection);
        var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
        Mockito.when(statistics.useRealMetadata()).thenReturn(true);
        Mockito.when(statistics.getMonitor()).thenReturn(monitor);
        var metadata = Mockito.mock(DBSDataType.class, Mockito.withSettings().extraInterfaces(DBSTypedObjectEx2.class));
        Mockito.when(metadata.getFullTypeName()).thenReturn("amount");
        Mockito.when(metadata.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        Mockito.when(connection.resolveDataType(monitor, "app.amount")).thenReturn(metadata);
        var reference = recognizedType("app.amount");
        var terminal = reference.qualifiedName().parts.getLast();
        Assertions.assertSame(metadata, SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference).getTypedDbObject());
        var definition = terminal.getDefinition();
        Assertions.assertNotNull(definition);
        Assertions.assertEquals(SQLQuerySymbolClass.TYPE, terminal.getSymbolClass());
        Assertions.assertEquals(SQLQuerySymbolClass.TYPE, definition.getSymbolClass());
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.DbObjectRef.class, terminal.getOrigin());
        SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference);
        Assertions.assertSame(definition, terminal.getDefinition());

        Mockito.when(metadata.getComponentType(monitor)).thenThrow(new DBException("descriptor unavailable"));
        var failed = recognizedType("app.amount");
        Assertions.assertEquals("app.amount", SQLQuerySemanticUtils.resolveTypeReference(context, statistics, failed).getDisplayName());
        Assertions.assertNotNull(failed.qualifiedName().parts.getLast().getDefinition());
    }

    @Test
    void unresolvedTypeBindsOnlySchemaPrefix() throws Exception {
        var monitor = new VoidProgressMonitor();
        var schema = Mockito.mock(DBSSchema.class);
        var connection = Mockito.mock(SQLQueryConnectionContext.class, invocation ->
            invocation.getMethod().getName().equals("findRealObjectsImpl") && invocation.getArgument(1).equals(List.of("APP"))
                ? List.of(schema) : Mockito.RETURNS_DEFAULTS.answer(invocation));
        var context = Mockito.mock(SQLQueryRowsSourceContext.class);
        Mockito.when(context.getConnectionInfo()).thenReturn(connection);
        var statistics = Mockito.mock(SQLQueryRecognitionContext.class);
        Mockito.when(statistics.useRealMetadata()).thenReturn(true);
        Mockito.when(statistics.getMonitor()).thenReturn(monitor);
        for (String spelling : List.of("app.missing", "app.")) {
            var reference = recognizedType(spelling);
            var result = SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference);
            Assertions.assertEquals(spelling, result.getDisplayName());
            Assertions.assertNull(result.getTypedDbObject());
            var prefix = reference.qualifiedName().parts.getFirst();
            Assertions.assertNotNull(prefix.getDefinition());
            Assertions.assertEquals(SQLQuerySymbolClass.SCHEMA, prefix.getSymbolClass());
            var definition = prefix.getDefinition();
            SQLQuerySemanticUtils.resolveTypeReference(context, statistics, reference);
            Assertions.assertSame(definition, prefix.getDefinition());
            if (reference.qualifiedName().parts.getLast() != null) {
                Assertions.assertNull(reference.qualifiedName().parts.getLast().getDefinition());
                Assertions.assertEquals(SQLQuerySymbolClass.TYPE, reference.qualifiedName().parts.getLast().getSymbolClass());
                var origin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.DbObjectFromDbObject.class,
                    reference.qualifiedName().parts.getLast().getOrigin());
                Assertions.assertEquals(SQLQuerySymbolOrigin.DbObjectFilterMode.TYPE, origin.getFilterMode());
            }
        }
    }

    @Test
    void sharedDeclarationRegistersTypeNameOnlyOnce() throws Exception {
        String sql = "BEGIN DECLARE a, b app.amount; END";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertEquals(1, model.getAllSymbols().stream().filter(s -> s.getName().equals("APP")).count());
        Assertions.assertEquals(1, model.getAllSymbols().stream().filter(s -> s.getName().equals("AMOUNT")).count());
        var declaration = Assertions.assertInstanceOf(SQLQueryVariableDeclarationStatement.class,
            model.findNodeContaining(sql.indexOf("DECLARE") + 1));
        Assertions.assertEquals(2, declaration.getDeclarations().size());
        var field = SQLQueryVariableDeclarationStatement.Declaration.class.getDeclaredField("typeReference");
        field.setAccessible(true);
        Assertions.assertSame(field.get(declaration.getDeclarations().getFirst()), field.get(declaration.getDeclarations().getLast()));
    }

    private static STMTreeNode syntaxNode(@NotNull String name, @NotNull String text) {
        return syntaxNode(name, text, List.of());
    }

    private static STMTreeNode syntaxNode(@NotNull String name, @NotNull String text, @NotNull List<STMTreeNode> children) {
        STMTreeNode node = Mockito.mock(STMTreeNode.class, Mockito.CALLS_REAL_METHODS);
        Mockito.when(node.getNodeName()).thenReturn(name);
        Mockito.when(node.getTextContent()).thenReturn(text);
        Mockito.when(node.getChildCount()).thenReturn(children.size());
        for (int i = 0; i < children.size(); i++) {
            Mockito.doReturn(children.get(i)).when(node).getChildNode(i);
        }
        return node;
    }

    private static final String STMT_SELECT =
        "SELECT t.id, t.amount FROM test_table t JOIN parent_table p ON p.id = t.parent_id " +
            "WHERE t.amount > 0 GROUP BY t.id, t.amount HAVING COUNT(*) > 0 ORDER BY t.id";

    @Test
    void recognizesDistinctAggregatesWithCaseArgumentsAndFilters() {
        String sql = """
            SELECT STRING_AGG(DISTINCT CASE WHEN t.item_id IS NOT NULL THEN t.item_name END, ',')
                       FILTER (WHERE t.is_listed) AS names,
                   COUNT(DISTINCT t.item_id) AS item_count
            FROM items t
            """;
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);

        var aggregate = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class,
            model.findNodeContaining(sql.indexOf("STRING_AGG") + 1));
        Assertions.assertEquals(List.of("WHEN t.item_id IS NOT NULL THEN t.item_name", "','"),
            aggregate.getOperands().stream().map(SQLQueryValueExpression::getExprContent).toList());
        Assertions.assertEquals(List.of("FILTER (WHERE t.is_listed)"),
            aggregate.getModifiers().stream().map(SQLQueryValueExpression::getExprContent).toList());
        Assertions.assertFalse(aggregate.isStar());

        var count = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class,
            model.findNodeContaining(sql.indexOf("COUNT") + 1));
        Assertions.assertEquals(List.of("t.item_id"),
            count.getOperands().stream().map(SQLQueryValueExpression::getExprContent).toList());
    }

    @Test
    void distinguishesKnownAggregateSignaturesFromOrdinaryFunctionCalls() {
        String sql = "SELECT SUM(t.amount), f(t.amount), app.sum(t.amount), MIN(t.amount, t.discount) FROM items t";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);

        var sum = Assertions.assertInstanceOf(SQLQueryValueAggregateCallExpression.class,
            model.findNodeContaining(sql.indexOf("SUM(") + 1));
        Assertions.assertEquals(List.of("t.amount"),
            sum.getOperands().stream().map(SQLQueryValueExpression::getExprContent).toList());

        Map<String, List<String>> scalarCalls = Map.of(
            "f(", List.of("t.amount"),
            "app.sum(", List.of("t.amount"),
            "MIN(", List.of("t.amount", "t.discount")
        );
        scalarCalls.forEach((start, operands) -> {
            var call = Assertions.assertInstanceOf(SQLQueryValueFunctionExpression.class,
                model.findNodeContaining(sql.indexOf(start)), start);
            Assertions.assertEquals(SQLQueryValueFunctionExpression.class, call.getClass(), start);
            Assertions.assertEquals(operands, call.getOperands().stream().map(SQLQueryValueExpression::getExprContent).toList(), start);
        });
    }

    @Test
    public void recognizesExplainedSelectAndItsTableReference() {
        for (String sql : List.of(
            "EXPLAIN QUERY PLAN SELECT * FROM Album",
            "EXPLAIN SELECT * FROM Album",
            "EXPLAIN (ANALYZE, FORMAT JSON) SELECT * FROM Album",
            "EXPLAIN PLAN SET STATEMENT_ID = 'album' INTO plan_table FOR SELECT * FROM Album",
            "EXPLAIN FORMAT=JSON SELECT * FROM Album",
            "EXPLAIN USING TEXT SELECT * FROM Album",
            "EXPLAIN PLAN json=1 SELECT * FROM Album"
        )) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            STMTreeNode explain = model.getSyntaxNode().findFirstChildOfName(STMKnownRuleNames.sqlQueryBody)
                .findFirstNonErrorChild();
            Assertions.assertEquals(STMKnownRuleNames.explainStatement, explain.getNodeName());
            STMTreeNode explainedBody = explain.findFirstChildOfName(STMKnownRuleNames.explainableSqlQueryBody);
            Assertions.assertNotNull(explainedBody);
            Assertions.assertEquals(STMKnownRuleNames.directSqlDataStatement, explainedBody.findFirstNonErrorChild().getNodeName());
            Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, model.getQueryModel());
            Assertions.assertTrue(model.getAllSymbols().stream()
                .anyMatch(symbol -> symbol.getRawName().equals("Album")));
            Assertions.assertNotSame(model, model.findNodeContaining(sql.indexOf("Album") + 1));
        }
    }

    @Test
    public void recognizesSelectThroughExplainableBodyWithoutExplain() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "SELECT * FROM Album");
        Assertions.assertNotNull(model);
        STMTreeNode body = model.getSyntaxNode().findFirstChildOfName(STMKnownRuleNames.sqlQueryBody);
        Assertions.assertNotNull(body);
        Assertions.assertEquals(STMKnownRuleNames.explainableSqlQueryBody, body.findFirstNonErrorChild().getNodeName());
        Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, model.getQueryModel());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getRawName().equals("Album")));
    }

    @Test
    public void distinctModelCoversTheFullClause() {
        for (String clause : List.of("DISTINCT", "DISTINCT ON", "DISTINCT ON (", "DISTINCT ON (1)")) {
            String sql = "SELECT " + clause + (clause.equals("DISTINCT") || clause.endsWith(")") ? " 1 AS id" : "");
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
            var distinct = projection.getDistinctOnClause();
            Assertions.assertNotNull(distinct, sql);
            Assertions.assertEquals(clause, distinct.getSyntaxNode().getTextContent(), sql);
            Assertions.assertSame(distinct, model.findNodeContaining(sql.indexOf("DISTINCT")), sql);
            Assertions.assertEquals(clause.endsWith(")") ? 1 : 0, distinct.getKeyExpressions().size(), sql);
        }
    }

    @Test
    public void resolvesDistinctOnKeysInTheirOwnScope() {
        String sql = "SELECT DISTINCT ON (  output_key, t.source_key > 0) 1 AS output_key FROM (SELECT 2 AS source_key) t";
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        SQLQueryRowsSourceModel projection = Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, model.getQueryModel());
        Assertions.assertEquals(1, projection.getRowsDataContext().getColumnsList().size());

        for (String name : List.of("output_key", "source_key")) {
            int position = sql.indexOf(name) + 1;
            SQLQueryValueReferenceExpression key = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(position));
            Assertions.assertNotNull(key.getName().parts.getLast().getDefinition(), name);
        }

        int distinctOnStart = sql.indexOf('(') + 1;
        var distinct = Assertions.assertInstanceOf(SQLQueryRowsProjectionDistinctModel.class, model.findNodeContaining(distinctOnStart));
        Assertions.assertSame(distinct, Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, projection).getDistinctOnClause());
        Assertions.assertEquals(2, distinct.getKeyExpressions().size());
        var distinctOnScope = Assertions.assertInstanceOf(
            SQLQuerySymbolOrigin.RowsDataRef.class, model.findLexicalContext(distinctOnStart).symbolsOrigin());
        var selectListScope = Assertions.assertInstanceOf(
            SQLQuerySymbolOrigin.RowsDataRef.class, model.findLexicalContext(sql.indexOf("1 AS")).symbolsOrigin());
        Assertions.assertNotSame(distinctOnScope, selectListScope);
        Assertions.assertNotNull(distinctOnScope.getRowsDataContext().resolveColumn(context.getMonitor(), "OUTPUT_KEY"));
        Assertions.assertNull(selectListScope.getRowsDataContext().resolveColumn(context.getMonitor(), "OUTPUT_KEY"));
    }

    @Test
    public void distinctOnPrefersOutputAliasOnlyForBareColumnReference() {
        String sql = "SELECT DISTINCT ON (item_key, t.item_key, item_key > 0) 1 AS item_key FROM (SELECT 2 AS item_key) t";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor(), dialectWithAliasVisibility(ProjectionAliasVisibilityScope.DISTINCT_ON)), sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var outputSymbol = projection.getRowsDataContext().getColumnsList().getFirst().symbol;
        var inputSymbol = projection.getFromSource().getRowsDataContext().getColumnsList().getFirst().symbol;
        Assertions.assertNotSame(outputSymbol, inputSymbol);

        for (String key : List.of("item_key,", "t.item_key", "item_key > 0")) {
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                model.findNodeContaining(sql.indexOf(key) + 2), key);
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, key);
            Assertions.assertSame(key.equals("item_key,") ? outputSymbol : inputSymbol, column.symbol, key);
        }
    }

    @Test
    public void orderByAliasVisibilityDoesNotImplyDistinctOnVisibility() {
        String sql = "SELECT DISTINCT ON (item_key) 1 AS item_key FROM (SELECT 2 AS item_key) t";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor(), dialectWithAliasVisibility(ProjectionAliasVisibilityScope.ORDER_BY)), sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.indexOf("item_key") + 2));
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        Assertions.assertSame(projection.getFromSource().getRowsDataContext().getColumnsList().getFirst().symbol, column.symbol);
    }

    @Test
    public void fetchEndsCompletionScopeWithAndWithoutFrom() {
        for (String select : List.of(
            "SELECT 1",
            "SELECT t.source_key FROM (SELECT 2 AS source_key) t ORDER BY t.source_key",
            "SELECT t.source_key FROM (SELECT 2 AS source_key) t JOIN (SELECT 3 AS other_key) u ON t.source_key = u.other_key"
        )) {
            String sql = select + " FETCH FIRST 1 ROW ONLY";
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, model.getQueryModel());
            Assertions.assertEquals(
                STMKnownRuleNames.fetchClause, model.findNodeContaining(sql.indexOf("FIRST")).getSyntaxNode().getNodeName(), sql);
            Assertions.assertNull(model.findLexicalContext(sql.indexOf("FIRST")).symbolsOrigin(), sql);
            Assertions.assertNull(model.findLexicalContext(sql.length() + 1).symbolsOrigin(), sql);
        }
    }

    @Test
    public void rowLimitsDoNotInheritPrecedingScopes() {
        String select = "SELECT t.source_key AS alias_key FROM (SELECT 2 AS source_key) t "
            + "JOIN (SELECT 2 AS other_key) u ON t.source_key = u.other_key ";
        for (String suffix : List.of("LIMIT (1 + 2) OFFSET 3", "FETCH FIRST (1 + 2) ROWS ONLY")) {
            String sql = select + suffix;
            SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model);
            Assertions.assertNotNull(model.findLexicalContext(select.indexOf("t.source_key =") + 2).symbolsOrigin(), sql);
            var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
            var rowLimit = projection.getRowLimitClause();
            Assertions.assertNotNull(rowLimit, sql);
            Assertions.assertEquals(
                suffix.startsWith("LIMIT") ? STMKnownRuleNames.limitClause : STMKnownRuleNames.fetchClause,
                rowLimit.getSyntaxNode().getNodeName(), sql);
            Assertions.assertSame(rowLimit, model.findNodeContaining(select.length()), sql);
            Assertions.assertNull(model.findLexicalContext(select.length()).symbolsOrigin(), sql);
            Assertions.assertNull(model.findLexicalContext(select.length() + 1).symbolsOrigin());
            SQLQuerySymbolOrigin.RowsDataRef sharedOrigin = null;
            for (String expression : suffix.startsWith("LIMIT") ? List.of("1 + 2", "OFFSET", "3") : List.of("1 + 2")) {
                var origin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
                    model.findLexicalContext(sql.lastIndexOf(expression)).symbolsOrigin(), sql);
                if (sharedOrigin != null) {
                    Assertions.assertSame(sharedOrigin, origin, sql);
                }
                sharedOrigin = origin;
                Assertions.assertNull(origin.getRowsDataContext().resolveColumn(context.getMonitor(), "SOURCE_KEY"));
                Assertions.assertNull(origin.getRowsDataContext().resolveColumn(context.getMonitor(), "ALIAS_KEY"));
            }
            Assertions.assertNull(model.findLexicalContext(sql.length() + 1).symbolsOrigin(), sql);
        }
    }

    @Test
    public void incompleteFetchEndsCompletionScope() {
        for (String suffix : List.of("FIRST", "FIRST 5", "FIRST 5 ROWS", "FIRST 5 ROWS WITH")) {
            String sql = "SELECT 1 AS id FETCH " + suffix;
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            Assertions.assertEquals(
                STMKnownRuleNames.fetchClause, model.findNodeContaining(sql.indexOf("FIRST")).getSyntaxNode().getNodeName(), sql);
            Assertions.assertNull(model.findLexicalContext(sql.length() + 1).symbolsOrigin(), sql);
        }
    }

    @Test
    public void recognizesExtractAsFunctionWithDatePartConstant() {
        for (String field : List.of("year", "'year'")) {
            String sql = "SELECT EXTRACT(" + field + " FROM t.created) AS yr "
                + "FROM (SELECT DATE '2000-01-01' AS created) t";
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var function = Assertions.assertInstanceOf(
                SQLQueryValueFunctionExpression.class, model.findNodeContaining(sql.indexOf("EXTRACT") + 1), sql);
            Assertions.assertNotNull(function.getProcName(), sql);
            Assertions.assertEquals("EXTRACT", function.getProcName().parts.getFirst().getRawName(), sql);
            Assertions.assertEquals(2, function.getOperands().size(), sql);
            var datePart = Assertions.assertInstanceOf(SQLQueryValueConstantExpression.class, function.getOperands().getFirst(), sql);
            Assertions.assertEquals(SQLQueryExprType.STRING, datePart.getValueType(), sql);
            var column = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("t.created") + 3), sql);
            Assertions.assertNotNull(column.getColumnIfTrivialExpression(), sql);
        }
    }

    @Test
    public void resolvesColumnsAfterPostgreSqlClausesInCte() {
        String sql = """
            WITH a AS (
                SELECT DISTINCT ON (t.id) EXTRACT('year' FROM t.created) AS yr
                FROM (SELECT 1 AS id, DATE '2000-01-01' AS created) t
                ORDER BY t.id FETCH FIRST 5 ROWS WITH TIES
            ), b AS (SELECT a.yr FROM a)
            SELECT b.yr FROM b
            """;
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        for (String reference : List.of("t.created", "a.yr", "b.yr")) {
            int position = sql.indexOf(reference) + reference.indexOf('.') + 1;
            SQLQueryValueReferenceExpression column = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(position), reference);
            Assertions.assertNotNull(column.getName().parts.getLast().getDefinition(), reference);
        }
    }

    @Test
    void recognizesPostgreSqlArrayComparisonInCommaLateral() throws DBException {
        String sql = """
            WITH sample_rows AS (SELECT 1 AS row_id, 'alpha' AS tag)
            SELECT computed.flag, computed.row_count
            FROM sample_rows AS base
            JOIN sample_rows AS tagged ON tagged.row_id = base.row_id
            LEFT JOIN sample_rows AS extra ON extra.row_id = base.row_id,
            LATERAL (
                SELECT CASE WHEN tagged.tag::text = ANY (ARRAY['alpha'::text, 'beta'::text])
                            THEN 1 ELSE 0 END AS flag,
                       (SELECT count(*) FROM sample_rows AS inner_row WHERE inner_row.row_id = tagged.row_id) AS row_count
            ) AS computed
            LEFT JOIN sample_rows AS tail ON tail.row_id = computed.flag
            WHERE tail.row_id = 1 AND computed.row_count > 0
            """;
        var dialect = DBWorkbench.getPlatform().getSQLDialectRegistry().getDialect("postgresql");
        Assertions.assertNotNull(dialect);
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor(), dialect.createInstance()), sql);
        Assertions.assertNotNull(model);
        var cte = Assertions.assertInstanceOf(SQLQueryRowsCteModel.class, model.getQueryModel());
        var outer = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, cte.getAllQueries().getLast());

        var flag = assertColumnBinding(model, sql, "computed.flag,");
        var lateralSource = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, flag.source);
        Assertions.assertEquals("computed", lateralSource.getAlias().getRawName());
        var lateral = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, lateralSource.getSource());
        var projection = Assertions.assertInstanceOf(
            SQLQuerySelectionResultColumnSpec.class, lateral.getResult().getSublists().getFirst());
        var expression = projection.getValueExpression();
        Assertions.assertNotNull(expression);
        Assertions.assertTrue(expression.getExprContent().startsWith("CASE WHEN tagged.tag::text = ANY (ARRAY["));
        assertNoSyntaxRecovery(expression.getSyntaxNode());

        var array = Assertions.assertInstanceOf(
            SQLQueryValueArrayConstructorExpression.class, model.findNodeContaining(sql.indexOf("ARRAY[") + 1));
        Assertions.assertEquals("ARRAY['alpha'::text, 'beta'::text]", array.getExprContent());
        Assertions.assertEquals(List.of("'alpha'::text", "'beta'::text"),
            array.getOperands().stream().map(SQLQueryValueExpression::getExprContent).toList());
        array.getOperands().forEach(operand -> Assertions.assertInstanceOf(SQLQueryValueTypeCastExpression.class, operand));

        var castInput = assertColumnBinding(model, sql, "tagged.tag::text");
        var tagged = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, castInput.source);
        Assertions.assertEquals("tagged", tagged.getAlias().getRawName());
        var correlatedId = assertColumnBinding(model, sql, "tagged.row_id)");
        Assertions.assertSame(tagged, correlatedId.source);
        Assertions.assertSame(assertColumnBinding(model, sql, "tagged.row_id =").symbol, correlatedId.symbol);
        Assertions.assertSame(flag.symbol, assertColumnBinding(model, sql, "computed.flag\n").symbol);

        var where = outer.getWhereClause();
        Assertions.assertNotNull(where);
        Assertions.assertEquals("tail.row_id = 1 AND computed.row_count > 0", where.getExprContent());
        var joinedId = assertColumnBinding(model, sql, "tail.row_id = computed");
        var filteredId = assertColumnBinding(model, sql, "tail.row_id = 1");
        Assertions.assertSame(joinedId.symbol, filteredId.symbol);
        Assertions.assertSame(joinedId.source, filteredId.source);
        var rowCount = assertColumnBinding(model, sql, "computed.row_count\n");
        Assertions.assertSame(lateralSource, rowCount.source);
        Assertions.assertSame(rowCount.symbol, assertColumnBinding(model, sql, "computed.row_count > 0").symbol);
    }

    private static void assertNoSyntaxRecovery(@NotNull STMTreeNode node) {
        Assertions.assertFalse(node instanceof STMTreeTermErrorNode,
            () -> "Unexpected parser recovery at " + node.getRealInterval());
        node.getChildren().forEach(SQLQueryModelRecognizerTest::assertNoSyntaxRecovery);
    }

    @NotNull
    private static SQLQueryResultColumn assertColumnBinding(
        @NotNull SQLQueryModel model, @NotNull String sql, @NotNull String anchor
    ) {
        int start = sql.indexOf(anchor);
        Assertions.assertTrue(start >= 0, anchor);
        int position = start + anchor.indexOf('.') + 1;
        var reference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(position), anchor);
        var name = reference.getColumnName();
        Assertions.assertNotNull(name, anchor);
        Assertions.assertEquals(position, name.getInterval().a, anchor);
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column, anchor);
        Assertions.assertNotNull(name.getDefinition(), anchor);
        Assertions.assertSame(column.symbol.getDefinition(), name.getDefinition(), anchor);
        Assertions.assertTrue(
            name.getSymbolClass() == SQLQuerySymbolClass.COLUMN || name.getSymbolClass() == SQLQuerySymbolClass.COLUMN_DERIVED,
            anchor
        );
        return column;
    }

    @Test
    void recognizesConstructorOperandsAndOrderedFieldTypesWithoutMetadata() throws DBException {
        var monitor = new VoidProgressMonitor();
        SQLDialect dialect = constructorDialect(SQLDialectFeatures.CollectionConstructorSyntax.GOOGLESQL);
        String sql = """
            SELECT ROW(1, 'a'), STRUCT(1 AS "MixedCase", 'a'), STRUCT<"TypedCase" INT64, STRING>(1, 'a'),
                   ARRAY<INT64>[1], [1, 2], (STRUCT(1 AS "MixedCase"))."MixedCase"
            """;
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(monitor, dialect), sql);
        Assertions.assertNotNull(model);
        var row = Assertions.assertInstanceOf(SQLQueryValueRecordConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("ROW") + 1));
        Assertions.assertEquals(SQLQueryValueRecordConstructorExpression.Kind.ROW, row.getKind());
        Assertions.assertEquals(SQLQueryExprType.NUMERIC, row.getValueType().getPositionalMemberType(monitor, 0));
        Assertions.assertEquals(SQLQueryExprType.STRING, row.getValueType().getPositionalMemberType(monitor, 1));
        Assertions.assertTrue(row.getValueType().getNamedMembers(monitor).isEmpty());

        var struct = Assertions.assertInstanceOf(SQLQueryValueRecordConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("STRUCT(") + 1));
        Assertions.assertEquals("\"MixedCase\"", struct.getLabel(0).getRawName());
        Assertions.assertEquals(SQLQuerySymbolClass.COMPOSITE_FIELD, struct.getLabel(0).getSymbol().getSymbolClass());
        Assertions.assertEquals(struct.getLabel(0).getName(), struct.getValueType().getNamedMembers(monitor).getFirst().name());
        Assertions.assertEquals(SQLQueryExprType.NUMERIC, struct.getValueType().findNamedMemberType(monitor, struct.getLabel(0).getName()));

        var typedStruct = Assertions.assertInstanceOf(SQLQueryValueRecordConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("STRUCT<") + 1));
        Assertions.assertEquals(2, typedStruct.getOperands().size());
        Assertions.assertEquals("\"TypedCase\"", typedStruct.getLabel(0).getRawName());
        Assertions.assertEquals(SQLQuerySymbolClass.COMPOSITE_FIELD, typedStruct.getLabel(0).getSymbolClass());
        Assertions.assertNull(typedStruct.getLabel(1));
        Assertions.assertEquals("INT64", typedStruct.getValueType().getPositionalMemberType(monitor, 0).getDisplayName());
        Assertions.assertEquals("STRING", typedStruct.getValueType().getPositionalMemberType(monitor, 1).getDisplayName());
        Assertions.assertEquals(1, typedStruct.getValueType().getNamedMembers(monitor).size());
        Assertions.assertEquals(typedStruct.getLabel(0).getName(), typedStruct.getValueType().getNamedMembers(monitor).getFirst().name());

        var typedArray = Assertions.assertInstanceOf(SQLQueryValueArrayConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("ARRAY<") + 1));
        Assertions.assertEquals("INT64", typedArray.getValueType().findIndexedItemType(monitor, 1, null).getDisplayName());
        var array = Assertions.assertInstanceOf(SQLQueryValueArrayConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("[1, 2]")));
        Assertions.assertEquals(SQLQueryExprType.NUMERIC, array.getValueType().findIndexedItemType(monitor, 1, null));
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var lastColumn = Assertions.assertInstanceOf(SQLQuerySelectionResultColumnSpec.class, projection.getResult().getSublists().getLast());
        var member = Assertions.assertInstanceOf(SQLQueryValueMemberExpression.class, lastColumn.getValueExpression());
        Assertions.assertEquals(SQLQueryExprType.NUMERIC, member.getValueType());
        Assertions.assertEquals(5, model.getAllSymbols().stream()
            .filter(s -> Set.of("ROW", "STRUCT", "ARRAY").contains(s.getRawName()))
            .filter(s -> s.getSymbolClass() == SQLQuerySymbolClass.RESERVED).count());
    }

    @Test
    void recognizesNestedGoogleSqlTypeSpellingsAndLabels() throws DBException {
        var monitor = new VoidProgressMonitor();
        SQLDialect dialect = constructorDialect(SQLDialectFeatures.CollectionConstructorSyntax.GOOGLESQL);
        String sql = "SELECT ARRAY<STRUCT<x INT64>>[], STRUCT<a ARRAY<INT64>>(ARRAY<INT64>[1])";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(monitor, dialect), sql);
        Assertions.assertNotNull(model);
        var array = Assertions.assertInstanceOf(SQLQueryValueArrayConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("ARRAY<")));
        var element = array.getValueType().findIndexedItemType(monitor, 1, null);
        Assertions.assertEquals("STRUCT<x INT64>", element.getDisplayName());
        Assertions.assertEquals("INT64", element.getPositionalMemberType(monitor, 0).getDisplayName());
        var struct = Assertions.assertInstanceOf(SQLQueryValueRecordConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("STRUCT<a")));
        Assertions.assertEquals("a", struct.getLabel(0).getRawName());
        Assertions.assertEquals("ARRAY<INT64>", struct.getValueType().getPositionalMemberType(monitor, 0).getDisplayName());
    }

    @Test
    void recognizesMySqlArrayCastSpellingAndElementType() throws DBException {
        var monitor = new VoidProgressMonitor();
        String sql = "SELECT CAST(1 AS UNSIGNED ARRAY)";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(monitor, BasicSQLDialect.INSTANCE), sql);
        Assertions.assertNotNull(model);
        var cast = Assertions.assertInstanceOf(SQLQueryValueTypeCastExpression.class,
            model.findNodeContaining(sql.indexOf("CAST") + 1));
        Assertions.assertEquals("UNSIGNED ARRAY", cast.getTypeRefString());
        Assertions.assertEquals("UNSIGNED ARRAY", cast.getValueType().getDisplayName());
        Assertions.assertEquals("UNSIGNED", cast.getValueType().findIndexedItemType(monitor, 1, null).getDisplayName());
    }

    @Test
    void resolvesConnectByRootOperandAndJdbcDatetimeConstants() {
        String sql = """
            WITH items AS (SELECT 1 AS id)
            SELECT CONNECT_BY_ROOT t.id, {d '2026-01-02'}, {t '12:30:01'}, {ts '2026-01-02 12:30:01'} FROM items t
            """;
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        assertColumnBinding(model, sql, "t.id");
        var root = Assertions.assertInstanceOf(SQLQueryValueOperatorExpression.class,
            model.findNodeContaining(sql.indexOf("CONNECT_BY_ROOT")));
        Assertions.assertEquals(SQLQueryExprType.NUMERIC, root.getValueType());
        for (String escape : List.of("{d", "{t ", "{ts")) {
            var constant = Assertions.assertInstanceOf(SQLQueryValueConstantExpression.class, model.findNodeContaining(sql.indexOf(escape)));
            Assertions.assertEquals(SQLQueryExprType.DATETIME, constant.getValueType());
        }
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void recognizesDuckDbConstructorKeysAndValuesInSourceOrder() throws DBException {
        var monitor = new VoidProgressMonitor();
        SQLDialect dialect = constructorDialect(SQLDialectFeatures.CollectionConstructorSyntax.DUCKDB);
        String sql = "SELECT {'\"first\"': 1, field: 'a'}, MAP{1: 'one', 2: 'two'}";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(monitor, dialect), sql);
        Assertions.assertNotNull(model);
        var struct = Assertions.assertInstanceOf(SQLQueryValueRecordConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("{")));
        Assertions.assertEquals(List.of("\"first\"", struct.getLabel(1).getName()),
            struct.getValueType().getNamedMembers(monitor).stream().map(SQLQueryExprType.SQLQueryExprTypeMemberInfo::name).toList());
        var map = Assertions.assertInstanceOf(SQLQueryValueRecordConstructorExpression.class,
            model.findNodeContaining(sql.indexOf("MAP") + 1));
        Assertions.assertEquals(SQLQueryValueRecordConstructorExpression.Kind.MAP, map.getKind());
        Assertions.assertEquals(List.of("1", "'one'", "2", "'two'"),
            map.getOperands().stream().map(SQLQueryValueExpression::getExprContent).toList());
    }

    @NotNull
    private static SQLDialect constructorDialect(@NotNull SQLDialectFeatures.CollectionConstructorSyntax syntax) {
        return new BasicSQLDialect() {
            private final SQLDialectFeatures features = new AbstractSQLDialectFeatures() {
                @NotNull
                @Override
                public CollectionConstructorSyntax getCollectionConstructorSyntax() {
                    return syntax;
                }
            };

            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return this.features;
            }
        };
    }

    @Test
    public void recognizesExplainedDmlAndDdl() {
        SQLQueryModel update = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "EXPLAIN QUERY PLAN UPDATE Album SET title = 'new'");
        Assertions.assertNotNull(update);
        Assertions.assertInstanceOf(SQLQueryUpdateModel.class, update.getQueryModel());

        SQLQueryModel create = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "EXPLAIN PLAN FOR CREATE TABLE Album (id integer)");
        Assertions.assertNotNull(create);
        Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, create.getQueryModel());
    }

    @Test
    public void recognizesAutomaticTimestampColumnAttributes() {
        String sql = """
            CREATE TABLE audit_log (
                updated_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                precise_at datetime(6) ON UPDATE CURRENT_TIMESTAMP(6) DEFAULT NOW(6),
                touched_at timestamp ON UPDATE NOW(),
                id int NOT NULL DEFAULT 0,
                PRIMARY KEY (id)
            ) ENGINE=InnoDB
            """;
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var table = Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, model.getQueryModel());
        var columns = table.getColumns();
        Assertions.assertEquals(List.of("updated_at", "precise_at", "touched_at", "id"),
            columns.stream().map(column -> column.getColumnName().getRawName()).toList());
        Assertions.assertEquals(1, table.getConstraints().size());

        var updated = columns.get(0);
        Assertions.assertEquals(List.of(SQLQueryColumnConstraintKind.NOT_NULL),
            updated.getConstraints().stream().map(SQLQueryColumnConstraintSpec::getKind).toList());
        Assertions.assertNotNull(updated.getDefaultValueExpression());
        Assertions.assertNotNull(updated.getUpdateValueExpression());
        Assertions.assertEquals("CURRENT_TIMESTAMP", updated.getUpdateValueExpression().getExprContent());
        Assertions.assertTrue(updated.getSyntaxNode().getTextContent().endsWith("COMMENT '更新时间'"));

        var precise = columns.get(1);
        Assertions.assertNotNull(precise.getDefaultValueExpression());
        Assertions.assertNotNull(precise.getUpdateValueExpression());
        Assertions.assertEquals("NOW(6)", precise.getDefaultValueExpression().getExprContent());
        Assertions.assertEquals("CURRENT_TIMESTAMP(6)", precise.getUpdateValueExpression().getExprContent());
        Assertions.assertNull(columns.get(2).getDefaultValueExpression());
        Assertions.assertNotNull(columns.get(2).getUpdateValueExpression());
        Assertions.assertNotNull(columns.get(3).getDefaultValueExpression());
        Assertions.assertNull(columns.get(3).getUpdateValueExpression());
    }

    @Test
    public void recognizesNullableTimestampAttributesInEitherOrder() {
        for (String attributes : List.of(
            "NULL DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP",
            "ON UPDATE CURRENT_TIMESTAMP DEFAULT NULL NULL"
        )) {
            String sql = """
                CREATE TABLE audit_log (
                    id INT NOT NULL PRIMARY KEY,
                    precise_at DATETIME(6) ON UPDATE CURRENT_TIMESTAMP(6) DEFAULT CURRENT_TIMESTAMP(6),
                    updated_at DATETIME %s COMMENT 'Updated',
                    trailing_value INT NOT NULL DEFAULT 7 UNIQUE,
                    parent_id INT NULL,
                    CONSTRAINT fk_parent FOREIGN KEY (parent_id)
                        REFERENCES audit_log (id) ON UPDATE SET NULL
                ) ENGINE=InnoDB
                """.formatted(attributes);
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, attributes);
            var table = Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, model.getQueryModel(), attributes);
            var columns = table.getColumns();
            Assertions.assertEquals(List.of("id", "precise_at", "updated_at", "trailing_value", "parent_id"),
                columns.stream().map(column -> column.getColumnName().getRawName()).toList(), attributes);

            var updated = columns.get(2);
            Assertions.assertNotNull(updated.getDefaultValueExpression(), attributes);
            Assertions.assertNotNull(updated.getUpdateValueExpression(), attributes);
            Assertions.assertEquals("NULL", updated.getDefaultValueExpression().getExprContent(), attributes);
            Assertions.assertEquals("CURRENT_TIMESTAMP", updated.getUpdateValueExpression().getExprContent(), attributes);
            Assertions.assertEquals(List.of(SQLQueryColumnConstraintKind.NULLABLE),
                updated.getConstraints().stream().map(SQLQueryColumnConstraintSpec::getKind).toList(), attributes);
            Assertions.assertTrue(updated.getSyntaxNode().getTextContent().endsWith("COMMENT 'Updated'"), attributes);
            Assertions.assertEquals(List.of(SQLQueryColumnConstraintKind.NOT_NULL, SQLQueryColumnConstraintKind.UNIQUE),
                columns.get(3).getConstraints().stream().map(SQLQueryColumnConstraintSpec::getKind).toList(), attributes);
            Assertions.assertEquals(1, table.getConstraints().size(), attributes);
            Assertions.assertTrue(table.getConstraints().getFirst().getSyntaxNode()
                .getTextContent().endsWith("ON UPDATE SET NULL"), attributes);
        }
    }

    @Test
    public void recognizesNamedNullableColumnConstraint() {
        String sql = "CREATE TABLE t (value_col INT CONSTRAINT nullable_value NULL, id INT)";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var table = Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, model.getQueryModel());
        Assertions.assertEquals(2, table.getColumns().size());
        var constraints = table.getColumns().getFirst().getConstraints();
        Assertions.assertEquals(1, constraints.size());
        var nullable = constraints.getFirst();
        Assertions.assertEquals(SQLQueryColumnConstraintKind.NULLABLE, nullable.getKind());
        Assertions.assertNotNull(nullable.getConstraintName());
        Assertions.assertEquals("nullable_value", nullable.getConstraintName().parts.getFirst().getRawName());
    }

    @Test
    public void keepsForeignKeyUpdateActionSeparateFromColumnAttributes() {
        String sql = "CREATE TABLE child_table (parent_id int REFERENCES parent_table (id) ON UPDATE CASCADE, id int)";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var table = Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, model.getQueryModel());
        Assertions.assertEquals(2, table.getColumns().size());
        var column = table.getColumns().getFirst();
        Assertions.assertNull(column.getUpdateValueExpression());
        Assertions.assertEquals(List.of(SQLQueryColumnConstraintKind.REFERENCES),
            column.getConstraints().stream().map(SQLQueryColumnConstraintSpec::getKind).toList());
        Assertions.assertTrue(column.getConstraints().getFirst().getSyntaxNode().getTextContent().endsWith("ON UPDATE CASCADE"));
    }

    @Test
    public void recognizesQualifiedUpdateTargets() {
        String sql = "UPDATE app.foo a \rSET a.BAT=789   \r\nWHERE a.ROWID='rowid_value'";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        SQLQueryUpdateModel update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
        Assertions.assertEquals(1, update.getSetClauseList().size());
        Assertions.assertEquals(1, update.getSetClauseList().getFirst().sources.size());
        SQLQueryValueReferenceExpression target = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            update.getSetClauseList().getFirst().targets.getFirst());
        Assertions.assertEquals(List.of("a", "BAT"), target.getName().parts.stream()
            .map(SQLQuerySymbolEntry::getRawName).toList());
        Assertions.assertNotNull(update.getWhereClause());
    }

    @Test
    public void recognizesUpdateTargetLists() {
        String sql = "UPDATE tab SET (id, t.value) = (1, 2)";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        SQLQueryUpdateModel update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
        Assertions.assertEquals(2, update.getSetClauseList().getFirst().targets.size());
        Assertions.assertInstanceOf(SQLQueryValueTargetReferenceExpression.class,
            update.getSetClauseList().getFirst().targets.getFirst());
        SQLQueryValueReferenceExpression qualified = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            update.getSetClauseList().getFirst().targets.get(1));
        Assertions.assertEquals(List.of("t", "value"), qualified.getName().parts.stream()
            .map(SQLQuerySymbolEntry::getRawName).toList());
        Assertions.assertEquals(2, update.getSetClauseList().getFirst().sources.size());
    }

    @Test
    public void updateAssignmentGapsHaveSeparateTargetAndSourceOrigins() {
        for (String sql : List.of("UPDATE tab SET ", "UPDATE tab SET a = 1, ", "UPDATE tab SET a=1,")) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class,
                model.findLexicalContext(sql.length()).symbolsOrigin(), sql);
        }
        String withFrom = "UPDATE tab SET a = 1,  FROM other_table";
        SQLQueryModel fromModel = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), withFrom);
        Assertions.assertNotNull(fromModel);
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class,
            fromModel.findLexicalContext(withFrom.indexOf("FROM") - 2).symbolsOrigin());
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class,
            fromModel.findLexicalContext(withFrom.indexOf("FROM") - 1).symbolsOrigin());
        Assertions.assertFalse(fromModel.findLexicalContext(withFrom.indexOf("FROM")).symbolsOrigin()
            instanceof SQLQuerySymbolOrigin.UpdateTarget);
        String withNextTarget = "UPDATE tab SET a=1,  b=2";
        SQLQueryModel nextModel = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), withNextTarget);
        Assertions.assertNotNull(nextModel);
        Assertions.assertNull(nextModel.findLexicalContext(withNextTarget.indexOf("b=2") - 1).symbolsOrigin());
        for (String sql : List.of("UPDATE tab SET a = ", "UPDATE tab SET a=", "UPDATE tab SET a = 1, b = ")) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            SQLQuerySymbolOrigin origin = model.findLexicalContext(sql.length()).symbolsOrigin();
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class, origin, sql);
            Assertions.assertFalse(origin instanceof SQLQuerySymbolOrigin.UpdateTarget, sql);
        }
    }

    @Test
    public void updateAssignmentsShareTargetAndSourceOrigins() {
        String sql = "UPDATE tab SET a=1, b=2 WHERE ";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        SQLQueryUpdateModel update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
        Assertions.assertEquals(2, update.getSetClauseList().size());
        var first = update.getSetClauseList().getFirst();
        var second = update.getSetClauseList().getLast();
        Assertions.assertSame(first.getTargetScope().getSymbolsOrigin(), second.getTargetScope().getSymbolsOrigin());
        Assertions.assertSame(first.getSourceScope().getSymbolsOrigin(), second.getSourceScope().getSymbolsOrigin());
        Assertions.assertSame(first.getSourceScope().getSymbolsOrigin(), model.findLexicalContext(sql.length()).symbolsOrigin());
    }

    @Test
    public void updateClausesKeepTheirOriginThroughTheFollowingComma() {
        String sourceSql = "UPDATE tab SET a=   , b=2";
        SQLQueryModel sourceModel = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), sourceSql);
        Assertions.assertNotNull(sourceModel);
        SQLQuerySymbolOrigin sourceOrigin = sourceModel.findLexicalContext(sourceSql.indexOf(", b")).symbolsOrigin();
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class, sourceOrigin);
        Assertions.assertFalse(sourceOrigin instanceof SQLQuerySymbolOrigin.UpdateTarget);

        for (String sql : List.of("UPDATE tab SET a=1, b  , c=3", "UPDATE tab SET a=1,  , c=3")) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            SQLQueryUpdateModel update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
            Assertions.assertNull(update.getSetClauseList().get(1).getSourceScope());
            int secondComma = sql.lastIndexOf(',');
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class,
                model.findLexicalContext(secondComma).symbolsOrigin(), sql);
            Assertions.assertFalse(model.findLexicalContext(secondComma + 1).symbolsOrigin()
                instanceof SQLQuerySymbolOrigin.RowsDataRef, sql);
        }
    }

    @Test
    public void recognizesDeclarationFollowedByExplainedQueryWithoutSeparator() {
        String sql = "DECLARE @id INT = 1\nEXPLAIN SELECT * FROM Album WHERE id = @id";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        SQLQueryVariableStatementModel variables = Assertions.assertInstanceOf(
            SQLQueryVariableStatementModel.class, model.getQueryModel());
        Assertions.assertEquals(1, variables.getVariableClauses().size());
        Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, variables.getBody());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getRawName().equals("Album")));
    }

    private static final String STMT_RECURSIVE_CTE =
        "WITH RECURSIVE hierarchy (id, parent_id, depth, total_amount) AS (" +
            "  SELECT id, parent_id, 0, amount FROM test_table WHERE parent_id IS NULL " +
            "  UNION ALL " +
            "  SELECT child.id, child.parent_id, parent.depth + 1, parent.total_amount + child.amount " +
            "  FROM test_table child JOIN hierarchy parent ON child.parent_id = parent.id " +
            "  WHERE parent.depth < 10" +
            "), filtered AS (" +
            "  SELECT id, parent_id, depth, total_amount FROM hierarchy WHERE total_amount > 100" +
            ") " +
            "SELECT f.id, f.depth, f.total_amount FROM filtered f " +
            "JOIN parent_table p ON p.id = f.parent_id WHERE f.depth > 0 ORDER BY f.depth, f.id";

    private static final String STMT_INSERT = "INSERT INTO test_table (id, amount) VALUES (1, 10), (2, 20)";

    private static final String STMT_UPDATE =
        "UPDATE test_table SET amount = amount + 1 WHERE id IN (SELECT id FROM parent_table)";

    private static final String STMT_DELETE = "DELETE FROM test_table WHERE id = 1";

    private static final String STMT_CREATE_TABLE =
        "CREATE TABLE test_table (id INTEGER PRIMARY KEY, parent_id INTEGER, " +
            "CONSTRAINT fk_parent FOREIGN KEY (parent_id) REFERENCES parent_table (id), CHECK (id > 0))";

    private static final String STMT_ALTER_TABLE = "ALTER TABLE test_table ADD COLUMN amount INTEGER DEFAULT 0";

    private static final String STMT_DROP_TABLE = "DROP TABLE IF EXISTS test_table";

    private static final String STMT_CALL = "CALL test_proc(1, 'value')";

    private static final String STMT_CREATE_VIEW = "CREATE VIEW test_view AS SELECT id FROM test_table";

    private static final String STMT_CREATE_SCHEMA = "CREATE SCHEMA test_schema";

    private static final String STMT_DROP_SCHEMA = "DROP SCHEMA test_schema CASCADE";

    private static final String STMT_DECLARE_AND_SELECT = """
        DECLARE @start_date DATE = DATEADD(MONTH, -1, CURRENT_TIMESTAMP)
        DECLARE @end_date DATE = CURRENT_TIMESTAMP
        SELECT
        e.first_name AS FirstName
        , e.last_name AS LastName
        , e.hire_date AS HireDate
        FROM employee_table e
        WHERE e.hire_date BETWEEN @start_date AND @end_date
        """;

    @Test
    public void recognizesConsecutiveDeclarationsAndSelectAsOneQuery() {
        SQLQueryVariableStatementModel scope = recognizeVariableScope(STMT_DECLARE_AND_SELECT);

        Assertions.assertEquals(2, scope.getVariableClauses().size());
        Assertions.assertEquals(
            List.of("@start_date", "@end_date"),
            scope.getVariableClauses().stream().map(c -> c.getVariableName().getRawName()).toList()
        );
        Assertions.assertEquals(
            2, scope.getVariableClauses().stream()
                .map(SQLQueryVariableClause::getValueExpression).filter(value -> value != null).count()
        );
        Assertions.assertNotNull(scope.getBody());
        Assertions.assertNotNull(scope.getResultingVariables());
    }

    @Test
    public void recognizesStandaloneVariableStatements() {
        SQLQueryVariableStatementModel scope = recognizeVariableScope(
            "DECLARE @first INT = 1, @second VARCHAR(20) DEFAULT 'x'"
        );

        Assertions.assertNull(scope.getBody());
        Assertions.assertEquals(
            List.of("@first", "@second"),
            scope.getVariableClauses().stream().map(c -> c.getVariableName().getRawName()).toList()
        );
        Assertions.assertEquals(
            List.of(
                SQLQueryVariableInfo.OperationKind.DECLARATION,
                SQLQueryVariableInfo.OperationKind.DECLARATION
            ),
            scope.getVariableClauses().stream().map(SQLQueryVariableClause::getKind).toList()
        );
        Assertions.assertEquals(
            2, scope.getVariableClauses().stream()
                .map(SQLQueryVariableClause::getValueExpression).filter(value -> value != null).count()
        );

        SQLQueryVariableStatementModel assignment = recognizeVariableScope("SET @first = 2");
        Assertions.assertEquals(
            List.of(SQLQueryVariableInfo.OperationKind.ASSIGNMENT),
            assignment.getVariableClauses().stream().map(SQLQueryVariableClause::getKind).toList()
        );
    }

    @Test
    public void variableAssignmentsDoNotStealExistingSetStatements() {
        for (String sql : List.of("SET TRANSACTION READ ONLY", "SET SCHEMA test_schema")) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model);
            STMTreeNode queryNode = model.getSyntaxNode().findFirstNonErrorChild();
            Assertions.assertNotNull(queryNode);
            Assertions.assertEquals(STMKnownRuleNames.sqlQueryBody, queryNode.getNodeName());
        }
    }

    @Test
    public void variableStatementRecognitionSkipsOtherStatements() {
        for (String sql : List.of(
            "SET TRANSACTION READ ONLY",
            "SET SCHEMA test_schema",
            "UPDATE test_table SET amount = 1"
        )) {
            Assertions.assertNull(SQLQueryModelRecognizer.recognizeVariableStatement(
                createContext(new VoidProgressMonitor()), sql, SQLQueryVariablesSubset.EMPTY));
        }

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeVariableStatement(
            createContext(new VoidProgressMonitor()), "SET @value = 1", SQLQueryVariablesSubset.EMPTY);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryVariableStatementModel.class, model.getQueryModel());
    }

    @Test
    public void variableStatementRecognitionSkipsRegularQueryBody() {
        SQLQueryVariableStatementModel regularModel = recognizeVariableScope(STMT_DECLARE_AND_SELECT);
        SQLQueryModel trackingModel = SQLQueryModelRecognizer.recognizeVariableStatement(
            createContext(new VoidProgressMonitor()),
            STMT_DECLARE_AND_SELECT,
            SQLQueryVariablesSubset.EMPTY
        );
        Assertions.assertNotNull(trackingModel);
        SQLQueryVariableStatementModel trackingStatement = Assertions.assertInstanceOf(
            SQLQueryVariableStatementModel.class,
            trackingModel.getQueryModel()
        );

        Assertions.assertNotNull(regularModel.getBody());
        Assertions.assertNull(trackingStatement.getBody());
        SQLQueryVariablesSubset regularVariables = Objects.requireNonNull(regularModel.getResultingVariables());
        SQLQueryVariablesSubset trackingVariables = Objects.requireNonNull(trackingStatement.getResultingVariables());
        Assertions.assertEquals(
            regularVariables.getVariables().stream().map(SQLQueryVariableInfo::rawName).toList(),
            trackingVariables.getVariables().stream().map(SQLQueryVariableInfo::rawName).toList()
        );
        Assertions.assertEquals(
            regularVariables.getVariables().stream().map(variable -> variable.type().getDisplayName()).toList(),
            trackingVariables.getVariables().stream().map(variable -> variable.type().getDisplayName()).toList()
        );
    }

    @Test
    public void resolvesVisibleVariableReferences() {
        SQLQueryVariableInfo definition = new SQLQueryVariableInfo(
            "@value",
            "value",
            SQLQueryExprType.forExplicitTypeRef("INT"),
            SQLScriptVariableScope.BATCH,
            SQLQueryVariableInfo.OperationKind.DECLARATION,
            0
        );

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()),
            "SELECT @VALUE",
            SQLQueryVariablesSubset.makeSnapshot(
                SQLScriptVariableScope.BATCH,
                Map.of(definition.canonicalName(), definition)
            )
        );

        Assertions.assertNotNull(model);
        SQLQuerySymbolEntry variable = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getRawName().equals("@VALUE"))
            .findFirst()
            .orElseThrow();
        Assertions.assertSame(definition, variable.getDefinition());
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.ScriptVariableRef.class, variable.getOrigin());
    }

    @Test
    public void keepsClientVariableOriginsClientSpecific() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()),
            "SELECT ${value}, :parameter"
        );

        Assertions.assertNotNull(model);
        List<SQLQuerySymbolEntry> clientVariables = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getRawName().equals("${value}") || symbol.getRawName().equals(":parameter"))
            .toList();
        Assertions.assertEquals(2, clientVariables.size());
        Assertions.assertTrue(clientVariables.stream()
            .noneMatch(symbol -> symbol.getOrigin() instanceof SQLQuerySymbolOrigin.ScriptVariableRef));
    }

    @Test
    public void resolvesVisibleUnprefixedVariableReferences() {
        SQLQueryVariableInfo definition = new SQLQueryVariableInfo(
            "current_value",
            "current_value",
            SQLQueryExprType.forExplicitTypeRef("INT"),
            SQLScriptVariableScope.SESSION,
            SQLQueryVariableInfo.OperationKind.DECLARATION,
            0
        );
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context,
            "SELECT current_value",
            SQLQueryVariablesSubset.makeSnapshot(
                SQLScriptVariableScope.SESSION,
                Map.of(definition.canonicalName(), definition)
            )
        );

        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty());
        SQLQuerySymbolEntry variable = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getRawName().equals("current_value"))
            .findFirst()
            .orElseThrow();
        Assertions.assertSame(definition, variable.getDefinition());
        Assertions.assertFalse(variable.getOrigin() instanceof SQLQuerySymbolOrigin.ScriptVariableRef);
    }

    @Test
    public void recognizesUnprefixedSessionVariables() {
        SQLQueryVariableStatementModel scope = recognizeVariableScope(
            "DECLARE OR REPLACE VARIABLE current_value INT DEFAULT 1");

        Assertions.assertEquals(
            List.of("current_value"),
            scope.getVariableClauses().stream().map(c -> c.getVariableName().getRawName()).toList()
        );
        Assertions.assertEquals(1, scope.getVariableClauses().size());

        SQLQueryVariableStatementModel assignment = recognizeVariableScope("SET VARIABLE current_value = 2");
        Assertions.assertEquals(
            List.of("current_value"),
            assignment.getVariableClauses().stream().map(c -> c.getVariableName().getRawName()).toList()
        );
    }

    @Test
    public void recognizesDatabricksVarAssignment() {
        SQLQueryVariableStatementModel scope = recognizeVariableScope("SET VAR current_value = 2");

        Assertions.assertEquals(
            List.of("current_value"),
            scope.getVariableClauses().stream().map(c -> c.getVariableName().getRawName()).toList()
        );
    }

    @Test
    public void incompleteVariableDeclarationDoesNotFailRecognition() {
        Assertions.assertDoesNotThrow(() ->
            SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), "DECLARE \"")
        );
    }

    @Test
    public void selectCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_SELECT);
    }

    @Test
    public void recursiveCteCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_RECURSIVE_CTE);
    }

    @Test
    public void insertCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_INSERT);
    }

    @Test
    public void updateCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_UPDATE);
    }

    @Test
    public void deleteCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_DELETE);
    }

    @Test
    public void createTableCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_CREATE_TABLE);
    }

    @Test
    public void alterTableCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_ALTER_TABLE);
    }

    @Test
    public void dropTableCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_DROP_TABLE);
    }

    @Test
    public void callCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_CALL);
    }

    @Test
    public void unsupportedCreateViewCancellationDoesNotReturnPartialModel() {
        assertUnsupportedStatementCancellationAtEveryCheckpoint(STMT_CREATE_VIEW);
    }

    @Test
    public void unsupportedCreateSchemaCancellationDoesNotReturnPartialModel() {
        assertUnsupportedStatementCancellationAtEveryCheckpoint(STMT_CREATE_SCHEMA);
    }

    @Test
    public void unsupportedDropSchemaCancellationDoesNotReturnPartialModel() {
        assertUnsupportedStatementCancellationAtEveryCheckpoint(STMT_DROP_SCHEMA);
    }

    @Test
    public void resolvesSqlWithinProceduralBlock() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE PROCEDURE p AS BEGIN SELECT id FROM tab; END"
        );
        Assertions.assertNotNull(model);
        SQLQueryRoutineStatementModel routine = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, model.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryStatementSequence.class, routine.getBody());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(s -> s.getRawName().equals("tab")));
    }

    @Test
    public void declaredLocalTableSuppliesColumnsToNestedSql() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE PROCEDURE p AS BEGIN DECLARE @items TABLE (id int); SELECT id FROM @items; END"
        );
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertTrue(context.getProblems().stream().noneMatch(p -> p.getMessage().contains("@items")));
    }

    @Test
    public void functionParameterIsVisibleInItsSqlBody() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE FUNCTION f(x int) RETURNS int AS $body$ BEGIN SELECT x; END; $body$ LANGUAGE sql"
        );
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertTrue(model.getAllSymbols().stream().filter(s -> s.getRawName().equals("x"))
            .anyMatch(s -> s.getDefinition() != null));
    }

    @Test
    public void routineResolvesUnnamedArgumentsAndScalarReturn() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE FUNCTION f(int, named varchar, numeric) RETURNS integer AS BEGIN SELECT named; END");
        Assertions.assertNotNull(model);
        SQLQueryRoutineCreateModel routine = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, model.getQueryModel());
        Assertions.assertEquals(3, routine.getArguments().size());
        Assertions.assertNull(routine.getArguments().getFirst().declaration());
        Assertions.assertNotNull(routine.getArguments().get(1).declaration());
        Assertions.assertNull(routine.getArguments().getLast().declaration());
        Assertions.assertEquals(List.of("int", "varchar", "numeric"), routine.getArguments().stream()
            .map(argument -> argument.resolvedType().getDisplayName()).toList());
        Assertions.assertEquals("varchar", routine.getArguments().get(1).declaration()
            .getDeclarations().getFirst().getType().getDisplayName());
        Assertions.assertEquals(List.of("integer"), routine.getReturnTypes().stream()
            .map(SQLQueryExprType::getDisplayName).toList());
        SQLQueryRoutineReturn.Scalar scalar = Assertions.assertInstanceOf(
            SQLQueryRoutineReturn.Scalar.class, routine.getReturnSpec());
        Assertions.assertEquals("integer", scalar.resolvedType().getDisplayName());
        Assertions.assertTrue(routine.getReturnTableTypes().isEmpty());
    }

    @Test
    public void routineResolvesTableReturnTypesWithoutCreatingInputParameters() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE FUNCTION f(x int) RETURNS TABLE (output_value varchar, int) AS BEGIN SELECT x; END");
        Assertions.assertNotNull(model);
        SQLQueryRoutineCreateModel routine = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, model.getQueryModel());
        Assertions.assertEquals(1, routine.getArguments().size());
        Assertions.assertTrue(routine.getReturnTypes().isEmpty());
        Assertions.assertEquals(List.of("varchar", "int"), routine.getReturnTableTypes().stream()
            .map(SQLQueryExprType::getDisplayName).toList());
        SQLQueryRoutineReturn.TableColumns table = Assertions.assertInstanceOf(
            SQLQueryRoutineReturn.TableColumns.class, routine.getReturnSpec());
        Assertions.assertEquals(2, table.fields().size());
        Assertions.assertEquals("output_value", table.fields().getFirst().name().getRawName());
        Assertions.assertEquals("varchar", table.fields().getFirst().resolvedType().getDisplayName());
        Assertions.assertNull(table.fields().getFirst().name().getDefinition());
    }

    @Test
    public void routineResolvesNamedOutputListAndExposesOutputInBody() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE PROCEDURE p(input_value int) RETURNS (result varchar) AS BEGIN SELECT result; END");
        Assertions.assertNotNull(model);
        SQLQueryRoutineCreateModel routine = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, model.getQueryModel());
        Assertions.assertEquals(1, routine.getArguments().size());
        Assertions.assertEquals(List.of("varchar"), routine.getReturnTableTypes().stream()
            .map(SQLQueryExprType::getDisplayName).toList());
        SQLQueryRoutineReturn.OutputParameters output = Assertions.assertInstanceOf(
            SQLQueryRoutineReturn.OutputParameters.class, routine.getReturnSpec());
        Assertions.assertEquals("varchar", output.fields().getFirst().resolvedType().getDisplayName());
        Assertions.assertNotNull(output.fields().getFirst().name().getDefinition());
        Assertions.assertEquals(1, model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equalsIgnoreCase("varchar")).count());
        Assertions.assertTrue(model.getAllSymbols().stream().filter(s -> s.getRawName().equals("result"))
            .anyMatch(s -> s.getDefinition() != null));
    }

    @Test
    public void routineReturnDistinguishesAbsentAndIncompleteDeclarations() {
        SQLQueryModel absentModel = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE PROCEDURE p() AS BEGIN SELECT 1; END");
        Assertions.assertNotNull(absentModel);
        SQLQueryRoutineCreateModel absent = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class,
            absentModel.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryRoutineReturn.None.class, absent.getReturnSpec());

        SQLQueryModel incompleteModel = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE FUNCTION f() RETURNS");
        Assertions.assertNotNull(incompleteModel);
        SQLQueryRoutineCreateModel incomplete = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class,
            incompleteModel.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryRoutineReturn.Incomplete.class, incomplete.getReturnSpec());
    }

    @Test
    public void parenthesizedTableFunctionBodyRetainsNestedSqlAndParameterContext() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()),
            "CREATE TABLE FUNCTION dataset.qa_table_fn(x INT64) AS (SELECT x FROM rects3rects)"
        );
        Assertions.assertNotNull(model);
        SQLQueryRoutineCreateModel routine = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, model.getQueryModel());
        SQLQueryStatementSequence body = Assertions.assertInstanceOf(SQLQueryStatementSequence.class, routine.getBody());
        SQLQueryEmbeddedStatement nestedSql = Assertions.assertInstanceOf(
            SQLQueryEmbeddedStatement.class, body.getStatements().getFirst()
        );
        Assertions.assertNotNull(nestedSql.getSql());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(s -> s.getRawName().equals("rects3rects")));
        List<SQLQuerySymbolEntry> parameter = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("x"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(2, parameter.size());
        Assertions.assertSame(parameter.getFirst(), parameter.getLast().getDefinition());
    }

    @Test
    public void proceduralCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint("CREATE PROCEDURE p AS BEGIN DECLARE v int; SELECT v; END");
    }

    @Test
    public void triggerTransitionRowsAreVisibleInsideBody() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE TRIGGER tr AFTER UPDATE ON tab REFERENCING NEW AS n FOR EACH ROW " +
                "BEGIN SELECT n.id; END"
        );
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryTriggerCreateModel.class, model.getQueryModel());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(s -> s.getRawName().equals("n")));
    }

    @Test
    public void declaredCursorIsLinkedFromProceduralStatements() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE PROCEDURE p AS DECLARE c CURSOR FOR SELECT id FROM tab; " +
                "BEGIN OPEN c; FETCH NEXT FROM c INTO x; CLOSE c; END"
        );
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertTrue(model.getAllSymbols().stream().filter(s -> s.getRawName().equals("c"))
            .anyMatch(s -> s.getDefinition() != null));
    }

    @Test
    public void temporaryTableColumnsResolveWithinProcedure() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE PROCEDURE p AS BEGIN CREATE TEMP TABLE scratch (id int); " +
                "INSERT INTO scratch (id) VALUES (1); SELECT id FROM scratch; DROP TABLE scratch; END"
        );
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertTrue(context.getProblems().stream().noneMatch(p -> p.getMessage().contains("scratch")));
    }

    @Test
    public void prefixedTemporaryTableColumnsResolveWithinProcedure() {
        SQLQueryRecognitionContext context = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            context, "CREATE PROCEDURE p AS BEGIN CREATE TABLE #scratch (id int); SELECT id FROM #scratch; END"
        );
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertTrue(context.getProblems().stream().noneMatch(p -> p.getMessage().contains("#scratch")));
    }

    @Test
    public void droppingMultipleTemporaryRelationsPreservesOtherRelations() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "SELECT 1"
        );
        Assertions.assertNotNull(model);
        STMTreeNode node = model.getSyntaxNode();
        SQLQueryRowsSourceContext original = new SQLQueryRowsSourceContext(new SQLQueryConnectionDummyContext(
            BasicSQLDialect.INSTANCE, SQLQueryVariablesSubset.EMPTY, Set.of(), Set.of()
        ));
        Assertions.assertSame(original, original.withoutTemporaryRelations(List.of()));
        Assertions.assertSame(original, original.withoutTemporaryRelations(List.of("missing")));

        SQLQueryRowsSourceContext current = original;
        for (String name : List.of("first", "second", "remaining")) {
            SQLQuerySymbolEntry declaration = new SQLQuerySymbolEntry(node, name, name, null);
            SQLQueryRowsLocalTableModel rows = new SQLQueryRowsLocalTableModel(node, declaration, List.of());
            current = current.withTemporaryRelation(new SQLQueryLocalVariableInfo(
                declaration, SQLDialectFeatures.LocalVariableKind.ROWSET, SQLQueryExprType.UNKNOWN, rows, false, false));
        }
        SQLQueryRowsSourceContext afterDrop = current.withoutTemporaryRelations(List.of("first", "missing", "first", "second"));
        Assertions.assertSame(afterDrop, afterDrop.withoutTemporaryRelations(List.of("missing", "second")));
        for (String name : List.of("first", "second")) {
            Assertions.assertNull(afterDrop.findDynamicRowsSource(new SQLQuerySymbolEntry(node, name, name, null)));
        }
        Assertions.assertNotNull(afterDrop.findDynamicRowsSource(new SQLQuerySymbolEntry(node, "remaining", "remaining", null)));
        SQLQueryRowsSourceContext outer = current.withTemporaryRelationsFrom(afterDrop);
        Assertions.assertNull(outer.findDynamicRowsSource(new SQLQuerySymbolEntry(node, "first", "first", null)));
        Assertions.assertNull(outer.findDynamicRowsSource(new SQLQuerySymbolEntry(node, "second", "second", null)));
        Assertions.assertNotNull(outer.findDynamicRowsSource(new SQLQuerySymbolEntry(node, "remaining", "remaining", null)));
    }

    @Test
    public void dropTableUsesCollectedUnqualifiedNamesForTemporaryRelations() {
        String sql = "CREATE PROCEDURE p AS BEGIN CREATE TEMP TABLE first (id int); " +
            "CREATE TEMP TABLE second (id int); CREATE TEMP TABLE remaining (id int); " +
            "DROP TABLE first, second, missing, schema.remaining; " +
            "SELECT id FROM first; SELECT id FROM second; SELECT id FROM remaining; END";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        List<SQLQuerySymbolEntry> remaining = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("remaining"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(3, remaining.size());
        Assertions.assertSame(remaining.getFirst(), remaining.getLast().getDefinition());
        for (String name : List.of("first", "second")) {
            List<SQLQuerySymbolEntry> symbols = model.getAllSymbols().stream()
                .filter(s -> s.getRawName().equals(name))
                .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
            Assertions.assertEquals(3, symbols.size());
            Assertions.assertNotSame(symbols.getFirst(), symbols.getLast().getDefinition());
        }
    }

    @Test
    public void nestedBlockRetainsItsFinalTemporaryRelationSnapshot() {
        String sql = "CREATE PROCEDURE p AS BEGIN " +
            "CREATE TEMP TABLE removed (id int); CREATE TEMP TABLE replaced (id int); " +
            "CREATE TEMP TABLE retained (id int); " +
            "BEGIN DROP TABLE removed, replaced; CREATE TEMP TABLE replaced (id text); END; " +
            "SELECT id FROM removed; SELECT id FROM replaced; SELECT id FROM retained; END";
        SQLQueryRecognitionContext recognitionContext = createContext(new VoidProgressMonitor());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(recognitionContext, sql);
        Assertions.assertNotNull(model);
        Assertions.assertTrue(recognitionContext.getProblems().stream().noneMatch(p ->
            p.getMessage().contains("replaced") || p.getMessage().contains("retained")), recognitionContext.getProblems().toString());
        int trailingSelect = sql.lastIndexOf("SELECT id FROM replaced");
        Assertions.assertTrue(recognitionContext.getProblems().stream().noneMatch(p ->
            p.getInterval().a >= trailingSelect), recognitionContext.getProblems().toString());

        List<SQLQuerySymbolEntry> removed = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("removed"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(3, removed.size());
        Assertions.assertNotSame(removed.getFirst(), removed.getLast().getDefinition());

        List<SQLQuerySymbolEntry> replaced = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("replaced"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(4, replaced.size());
        Assertions.assertSame(replaced.get(2), replaced.getLast().getDefinition());

        List<SQLQuerySymbolEntry> retained = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("retained"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(2, retained.size());
        Assertions.assertSame(retained.getFirst(), retained.getLast().getDefinition());
    }

    @Test
    public void nestedBlockVariableShadowsOuterDeclarationOnlyInsideItsBlock() {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()),
            "CREATE PROCEDURE p AS DECLARE x int; BEGIN " +
                "DECLARE x text; BEGIN SELECT x; END; SELECT x; END"
        );
        Assertions.assertNotNull(model);
        List<SQLQuerySymbolEntry> names = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("x"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(4, names.size());
        Assertions.assertSame(names.get(1), names.get(2).getDefinition());
        Assertions.assertSame(names.get(0), names.get(3).getDefinition());
    }

    @Test
    public void programmaticalDefinitionsDistinguishBodyCapabilityFromBodyPresence() {
        SQLQueryModel incomplete = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "CREATE PROCEDURE p"
        );
        Assertions.assertNotNull(incomplete);
        SQLQueryProgrammaticalBodyStatementModel routine = Assertions.assertInstanceOf(
            SQLQueryProgrammaticalBodyStatementModel.class, incomplete.getQueryModel()
        );
        Assertions.assertNull(routine.getBody());
        Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, routine);

        SQLQueryModel drop = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "DROP PROCEDURE p"
        );
        Assertions.assertNotNull(drop);
        Assertions.assertInstanceOf(SQLQueryRoutineDropModel.class, drop.getQueryModel());

        SQLQueryModel alter = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "ALTER FUNCTION p"
        );
        Assertions.assertNotNull(alter);
        Assertions.assertInstanceOf(SQLQueryRoutineAlterModel.class, alter.getQueryModel());
    }

    @Test
    public void assignmentInsideRoutineHasStatementModelAndResolvesLocalName() {
        String sql = "CREATE PROCEDURE p AS BEGIN DECLARE x int; SET x = 1; SELECT x; END";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryAssignmentStatement.class, model.findNodeContaining(sql.indexOf("SET x") + 1));
        List<SQLQuerySymbolEntry> names = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("x"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(3, names.size());
        Assertions.assertSame(names.get(0), names.get(1).getDefinition());
        Assertions.assertSame(names.get(0), names.get(2).getDefinition());
    }

    @Test
    public void anonymousBlockAndBodyFreeTriggerHaveDistinctModelFamilies() {
        SQLQueryModel block = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "BEGIN SELECT 1; END"
        );
        Assertions.assertNotNull(block);
        SQLQueryAnonymousBlockModel anonymous = Assertions.assertInstanceOf(SQLQueryAnonymousBlockModel.class, block.getQueryModel());
        Assertions.assertNotNull(anonymous.getBody());

        SQLQueryModel drop = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "DROP TRIGGER t ON tab"
        );
        Assertions.assertNotNull(drop);
        Assertions.assertInstanceOf(SQLQueryTriggerDropModel.class, drop.getQueryModel());

        SQLQueryModel alter = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "ALTER TRIGGER t"
        );
        Assertions.assertNotNull(alter);
        Assertions.assertInstanceOf(SQLQueryTriggerAlterModel.class, alter.getQueryModel());

        SQLQueryModel cursor = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "OPEN c"
        );
        Assertions.assertNotNull(cursor);
        Assertions.assertInstanceOf(SQLQueryCursorOperationStatement.class, cursor.getQueryModel());
    }

    @Test
    public void branchesHaveIndependentLocalVariables() {
        String sql = "CREATE PROCEDURE p AS BEGIN IF 1 = 1 THEN DECLARE x int; SELECT x; " +
            "ELSE DECLARE x text; SELECT x; END IF; SELECT x; END";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        SQLQueryConditionalStatement branch = Assertions.assertInstanceOf(
            SQLQueryConditionalStatement.class, model.findNodeContaining(sql.indexOf("IF 1") + 1)
        );
        Assertions.assertEquals(2, branch.getBranches().size());
        List<SQLQuerySymbolEntry> names = model.getAllSymbols().stream()
            .filter(s -> s.getRawName().equals("x"))
            .sorted(Comparator.comparingInt(s -> s.getInterval().a)).toList();
        Assertions.assertEquals(5, names.size());
        Assertions.assertSame(names.get(0), names.get(1).getDefinition());
        Assertions.assertSame(names.get(2), names.get(3).getDefinition());
        Assertions.assertNotSame(names.get(0), names.get(4).getDefinition());
        Assertions.assertNotSame(names.get(2), names.get(4).getDefinition());
    }

    @Test
    public void databaseCompositeTypeResolvesForLocalVariableAndCast() throws Exception {
        VoidProgressMonitor monitor = new VoidProgressMonitor();
        BasicSQLDialect dialect = BasicSQLDialect.INSTANCE;
        DBSTypeDescriptor fieldType = Mockito.mock(DBSTypeDescriptor.class);
        Mockito.when(fieldType.getKind()).thenReturn(DBSTypeDescriptor.Kind.SIMPLE);
        Mockito.when(fieldType.getTypeName()).thenReturn("integer");
        DBSTypeDescriptor compositeType = Mockito.mock(DBSTypeDescriptor.class);
        Mockito.when(compositeType.getKind()).thenReturn(DBSTypeDescriptor.Kind.COMPOSITE);
        Mockito.when(compositeType.getTypeName()).thenReturn("app.custom_type");
        Mockito.when(compositeType.findCompositeMember(monitor, "field")).thenReturn(fieldType);
        Mockito.when(compositeType.findCompositeMember(monitor, "FIELD")).thenReturn(fieldType);
        DBSDataType dataType = Mockito.mock(DBSDataType.class, Mockito.withSettings().extraInterfaces(DBSTypedObjectEx2.class));
        Mockito.when(dataType.getDataKind()).thenReturn(DBPDataKind.STRUCT);
        Mockito.when(((DBSTypedObjectEx2) dataType).getTypeDescriptor(monitor)).thenReturn(compositeType);

        DBPDataSource source = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBSObjectContainer.class));
        DBPDataSourceContainer sourceContainer = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(source.getSQLDialect()).thenReturn(dialect);
        Mockito.when(source.getContainer()).thenReturn(sourceContainer);
        Mockito.when(sourceContainer.isExtraMetadataReadEnabled()).thenReturn(true);
        Mockito.when(sourceContainer.getPreferenceStore()).thenReturn(DBWorkbench.getPlatform().getPreferenceStore());
        Mockito.when(((DBSObjectContainer) source).getDataSource()).thenReturn(source);
        DBSCatalog catalog = Mockito.mock(DBSCatalog.class);
        DBSObjectContainer schema = Mockito.mock(DBSObjectContainer.class);
        Mockito.when(catalog.getChild(monitor, "APP")).thenReturn(schema);
        Mockito.when(schema.getChild(monitor, "CUSTOM_TYPE")).thenReturn(dataType);
        DBCExecutionContextDefaults<?, ?> defaults = Mockito.mock(DBCExecutionContextDefaults.class);
        Mockito.when(defaults.getDefaultCatalog()).thenReturn(catalog);
        DBCExecutionContext executionContext = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(executionContext.getDataSource()).thenReturn(source);
        Mockito.when(executionContext.getContextDefaults()).thenReturn(defaults);
        SQLSyntaxManager syntax = new SQLSyntaxManager();
        syntax.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());

        SQLQueryRecognitionContext declarationContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        String declarationSql = "BEGIN DECLARE v app.custom_type; SELECT v.field; END";
        SQLQueryModel declarationModel = SQLQueryModelRecognizer.recognizeQuery(declarationContext, declarationSql);
        Assertions.assertNotNull(declarationModel);
        SQLQueryLocalVariableInfo local = declarationModel.getAllSymbols().stream()
            .filter(symbol -> symbol.getRawName().equals("v") && symbol.getDefinition() instanceof SQLQueryLocalVariableInfo)
            .map(symbol -> (SQLQueryLocalVariableInfo) symbol.getDefinition())
            .findFirst().orElseThrow();
        SQLQueryVariableDeclarationStatement declaration = Assertions.assertInstanceOf(
            SQLQueryVariableDeclarationStatement.class, declarationModel.findNodeContaining(declarationSql.indexOf("DECLARE") + 1));
        Assertions.assertSame(local.type(), declaration.getDeclarations().getFirst().getType());
        Assertions.assertEquals(DBPDataKind.STRUCT, local.type().getDataKind());
        Assertions.assertEquals("integer", local.type().findNamedMemberType(monitor, "field").getDisplayName());
        Assertions.assertTrue(declarationContext.getProblems().isEmpty(), declarationContext.getProblems().toString());

        SQLQueryRecognitionContext castContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel castModel = SQLQueryModelRecognizer.recognizeQuery(castContext, "SELECT 1::app.custom_type AS result");
        Assertions.assertNotNull(castModel);
        SQLQueryRowsSourceModel result = Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, castModel.getQueryModel());
        SQLQueryExprType castType = result.getRowsDataContext().getColumnsList().getFirst().type;
        Assertions.assertEquals(DBPDataKind.STRUCT, castType.getDataKind());
        Assertions.assertEquals("integer", castType.findNamedMemberType(monitor, "field").getDisplayName());
        Assertions.assertTrue(castContext.getProblems().isEmpty(), castContext.getProblems().toString());

        SQLQueryRecognitionContext parameterContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel parameterModel = SQLQueryModelRecognizer.recognizeQuery(parameterContext,
            "CREATE FUNCTION f(x app.custom_type) RETURNS int AS $body$ BEGIN SELECT x.field; END; $body$ LANGUAGE sql");
        Assertions.assertNotNull(parameterModel);
        SQLQueryLocalVariableInfo parameter = parameterModel.getAllSymbols().stream()
            .filter(symbol -> symbol.getRawName().equals("x") && symbol.getDefinition() instanceof SQLQueryLocalVariableInfo)
            .map(symbol -> (SQLQueryLocalVariableInfo) symbol.getDefinition())
            .findFirst().orElseThrow();
        Assertions.assertEquals(DBPDataKind.STRUCT, parameter.type().getDataKind());
        Assertions.assertTrue(parameterContext.getProblems().isEmpty(), parameterContext.getProblems().toString());

        SQLQueryRecognitionContext routineContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel routineModel = SQLQueryModelRecognizer.recognizeQuery(routineContext,
            "CREATE FUNCTION f(app.custom_type, x app.custom_type) RETURNS app.custom_type " +
                "AS BEGIN SELECT x.field; END");
        Assertions.assertNotNull(routineModel);
        SQLQueryRoutineCreateModel routine = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, routineModel.getQueryModel());
        Assertions.assertEquals(2, routine.getArguments().size());
        Assertions.assertNull(routine.getArguments().getFirst().declaration());
        Assertions.assertNotNull(routine.getArguments().getLast().declaration());
        Assertions.assertEquals(DBPDataKind.STRUCT, routine.getArguments().getFirst().resolvedType().getDataKind());
        Assertions.assertEquals(DBPDataKind.STRUCT, routine.getReturnTypes().getFirst().getDataKind());
        Assertions.assertEquals(DBPDataKind.STRUCT, routine.getArguments().getLast().resolvedType().getDataKind());
        assertTypeNamesBound(routineModel, dataType, 3);

        SQLQueryRecognitionContext tableReturnContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel tableReturnModel = SQLQueryModelRecognizer.recognizeQuery(tableReturnContext,
            "CREATE FUNCTION f() RETURNS TABLE (out_value app.custom_type, app.custom_type) " +
                "AS BEGIN SELECT 1; END");
        Assertions.assertNotNull(tableReturnModel);
        SQLQueryRoutineCreateModel tableReturn = Assertions.assertInstanceOf(SQLQueryRoutineCreateModel.class, tableReturnModel.getQueryModel());
        Assertions.assertEquals(2, tableReturn.getReturnTableTypes().size());
        Assertions.assertTrue(tableReturn.getReturnTableTypes().stream().allMatch(t -> t.getDataKind() == DBPDataKind.STRUCT));
        assertTypeNamesBound(tableReturnModel, dataType, 2);

        SQLQueryRecognitionContext tableContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel tableModel = SQLQueryModelRecognizer.recognizeQuery(tableContext,
            "CREATE TABLE typed_table (value app.custom_type, derived int DEFAULT value.field)");
        Assertions.assertNotNull(tableModel);
        SQLQueryTableCreateModel table = Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, tableModel.getQueryModel());
        Assertions.assertEquals(DBPDataKind.STRUCT, table.getColumns().getFirst().getDeclaredColumnType().getDataKind());
        assertTypeNamesBound(tableModel, dataType, 1);
        Assertions.assertTrue(tableContext.getProblems().isEmpty(), tableContext.getProblems().toString());

        SQLQueryRecognitionContext localTableContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel localTableModel = SQLQueryModelRecognizer.recognizeQuery(localTableContext,
            "CREATE PROCEDURE p AS BEGIN CREATE TEMP TABLE scratch (v app.custom_type); SELECT v.field FROM scratch; END");
        Assertions.assertNotNull(localTableModel);
        SQLQueryLocalVariableInfo scratch = localTableModel.getAllSymbols().stream()
            .filter(entry -> entry.getRawName().equals("scratch") && entry.getDefinition() instanceof SQLQueryLocalVariableInfo)
            .map(entry -> (SQLQueryLocalVariableInfo) entry.getDefinition()).findFirst().orElseThrow();
        Assertions.assertEquals(DBPDataKind.STRUCT, scratch.rows().getRowsDataContext().getColumnsList().getFirst().type.getDataKind());
        assertTypeNamesBound(localTableModel, dataType, 1);

        SQLQueryRecognitionContext alterContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel alterModel = SQLQueryModelRecognizer.recognizeQuery(alterContext,
            "ALTER TABLE missing_table ADD COLUMN v app.custom_type");
        Assertions.assertNotNull(alterModel);
        SQLQueryTableAlterModel alter = Assertions.assertInstanceOf(SQLQueryTableAlterModel.class, alterModel.getQueryModel());
        Assertions.assertEquals(DBPDataKind.STRUCT,
            alter.getAlterActions().getFirst().getColumnSpec().getDeclaredColumnType().getDataKind());
        assertTypeNamesBound(alterModel, dataType, 1);

        SQLQueryRecognitionContext fallbackContext = new SQLQueryRecognitionContext(
            monitor, executionContext, true, false, syntax, dialect);
        SQLQueryModel fallbackModel = SQLQueryModelRecognizer.recognizeQuery(fallbackContext, "SELECT 1::missing_type AS result");
        Assertions.assertNotNull(fallbackModel);
        SQLQueryRowsSourceModel fallbackResult = Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, fallbackModel.getQueryModel());
        SQLQueryExprType fallback = fallbackResult.getRowsDataContext().getColumnsList().getFirst().type;
        Assertions.assertEquals(DBPDataKind.UNKNOWN, fallback.getDataKind());
        Assertions.assertEquals("missing_type", fallback.getDisplayName());
    }

    private static void assertTypeNamesBound(SQLQueryModel model, DBSDataType type, int expectedCount) {
        List<SQLQuerySymbolEntry> names = model.getAllSymbols().stream()
            .filter(entry -> entry.getRawName().equals("custom_type")).toList();
        Assertions.assertEquals(expectedCount, names.size());
        for (SQLQuerySymbolEntry name : names) {
            Assertions.assertEquals(SQLQuerySymbolClass.TYPE, name.getSymbolClass());
            SQLQuerySymbolByDbObjectDefinition definition = Assertions.assertInstanceOf(
                SQLQuerySymbolByDbObjectDefinition.class, name.getDefinition());
            Assertions.assertSame(type, definition.getDbObject());
        }
    }

    @Test
    public void regularAndTemporaryTableCreationHaveDifferentStatementModels() {
        String sql = "CREATE PROCEDURE p AS BEGIN CREATE TABLE permanent (id int); " +
            "CREATE TEMP TABLE scratch (id int); END";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        SQLQueryRoutineStatementModel routine = Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        SQLQueryStatementSequence body = Assertions.assertInstanceOf(SQLQueryStatementSequence.class, routine.getBody());
        SQLQueryStatementBlock block = Assertions.assertInstanceOf(SQLQueryStatementBlock.class, body.getStatements().getFirst());
        SQLQueryStatementSequence statements = Assertions.assertInstanceOf(
            SQLQueryStatementSequence.class, block.getSections().getFirst()
        );
        SQLQueryEmbeddedStatement create = Assertions.assertInstanceOf(
            SQLQueryEmbeddedStatement.class, statements.getStatements().getFirst()
        );
        Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, create.getSql());
        Assertions.assertInstanceOf(SQLQueryRelationDeclarationStatement.class, statements.getStatements().get(1));
    }

    @Test
    public void visitorDistinguishesProgrammaticalAndBodyStatementTypes() {
        String sql = "CREATE PROCEDURE p AS BEGIN DECLARE x int; SET x = 1; END";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);

        @SuppressWarnings("unchecked")
        SQLQueryNodeModelVisitor<String, String> visitor = (SQLQueryNodeModelVisitor<String, String>) Proxy.newProxyInstance(
            SQLQueryNodeModelVisitor.class.getClassLoader(), new Class<?>[] { SQLQueryNodeModelVisitor.class },
            (proxy, method, args) -> method.getName()
        );
        Assertions.assertEquals("visitRoutineCreate", model.getQueryModel().apply(visitor, ""));
        Assertions.assertEquals("visitAssignmentStatement", model.findNodeContaining(sql.indexOf("SET x") + 1).apply(visitor, ""));
    }

    private static void assertCancellationAtEveryCheckpoint(@NotNull String sql) {
        CountingProgressMonitor completedMonitor = new CountingProgressMonitor(Integer.MAX_VALUE);
        SQLQueryModel completedModel = SQLQueryModelRecognizer.recognizeQuery(createContext(completedMonitor), sql);
        Assertions.assertTrue(completedModel != null && completedModel.getQueryModel() != null, sql);

        int cancellationPoint = 0;
        while (cancellationPoint < completedMonitor.getCheckCount()) {
            Assertions.assertNull(
                SQLQueryModelRecognizer.recognizeQuery(createContext(new CountingProgressMonitor(cancellationPoint)), sql),
                sql + " returned a model when cancelled at checkpoint " + cancellationPoint + " but should have been cancelled"
            );
            cancellationPoint++;
        }

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new CountingProgressMonitor(cancellationPoint)),
            sql
        );
        Assertions.assertTrue(
            model != null && model.getQueryModel() != null,
            sql + " didn't return a model when cancelled at checkpoint " + cancellationPoint + " but should have"
        );
    }

    private static void assertUnsupportedStatementCancellationAtEveryCheckpoint(@NotNull String sql) {
        CountingProgressMonitor completedMonitor = new CountingProgressMonitor(Integer.MAX_VALUE);
        SQLQueryModel completedModel = SQLQueryModelRecognizer.recognizeQuery(createContext(completedMonitor), sql);
        Assertions.assertTrue(completedModel != null && completedModel.getQueryModel() == null, sql);

        int cancellationPoint = 0;
        while (cancellationPoint < completedMonitor.getCheckCount()) {
            Assertions.assertNull(
                SQLQueryModelRecognizer.recognizeQuery(createContext(new CountingProgressMonitor(cancellationPoint)), sql),
                sql + " returned a model when cancelled at checkpoint " + cancellationPoint + " but should have been cancelled"
            );
            cancellationPoint++;
        }

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new CountingProgressMonitor(cancellationPoint)),
            sql
        );
        Assertions.assertTrue(
            model != null && model.getQueryModel() == null,
            sql + " didn't return a fallback model at checkpoint " + cancellationPoint + " but should have"
        );
    }

    @NotNull
    private static SQLQueryVariableStatementModel recognizeVariableScope(@NotNull String sql) {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        return Assertions.assertInstanceOf(SQLQueryVariableStatementModel.class, model.getQueryModel());
    }

    @NotNull
    private static SQLDialect dialectWithAliasVisibility(@NotNull ProjectionAliasVisibilityScope scope) {
        SQLDialectFeatures features = new AbstractSQLDialectFeatures() {
            @NotNull
            @Override
            public EnumSet<ProjectionAliasVisibilityScope> getProjectionAliasVisibilityScope() {
                return EnumSet.of(scope);
            }
        };

        return new BasicSQLDialect() {
            @NotNull
            @Override
            public SQLDialectFeatures getDialectFeatures() {
                return features;
            }
        };
    }

    @NotNull
    private static SQLQueryRecognitionContext createContext(@NotNull VoidProgressMonitor monitor) {
        return createContext(monitor, BasicSQLDialect.INSTANCE);
    }

    @NotNull
    private static SQLQueryRecognitionContext createContext(@NotNull VoidProgressMonitor monitor, @NotNull SQLDialect dialect) {
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        return new SQLQueryRecognitionContext(monitor, null, false, false, syntaxManager, dialect);
    }

    private static class CountingProgressMonitor extends VoidProgressMonitor {
        private final int cancellationPoint;
        private int checkCount;

        private CountingProgressMonitor(int cancellationPoint) {
            this.cancellationPoint = cancellationPoint;
        }

        @Override
        public boolean isCanceled() {
            return this.checkCount++ >= this.cancellationPoint;
        }

        private int getCheckCount() {
            return this.checkCount;
        }
    }
}
