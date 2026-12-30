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
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionContext;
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
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryCallModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryDeleteModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryDmlResultModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryDmlWithModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryInsertModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryMergeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryMultiInsertModel;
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
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueVariableExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTargetReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTypeCastExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.programmaticals.*;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCorrelatedSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsCteSubqueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsLocalTableModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsPipeWhereModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionDistinctModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsResultTailModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSetCorrespondingOperationKind;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSetCorrespondingOperationModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSetOperationModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQuerySelectionResultColumnSpec;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.*;
import org.jkiss.dbeaver.model.stm.LSMInspections;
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
    void recognizesSourcesInInsertAndCreateTableWithoutColumnLists() {
        var context = createContext(new VoidProgressMonitor());
        var insert = SQLQueryModelRecognizer.recognizeQuery(context, "INSERT INTO t SELECT 1");
        Assertions.assertNotNull(insert);
        var insertModel = Assertions.assertInstanceOf(SQLQueryInsertModel.class, insert.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, insertModel.getValuesRows());
        Assertions.assertNull(insertModel.getColumnNames());

        String ctas = "CREATE TABLE t AS SELECT src.x FROM (SELECT 1 AS x) src";
        var create = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), ctas);
        Assertions.assertNotNull(create);
        Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, create.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, create.findNodeContaining(ctas.indexOf("SELECT")));
    }

    @Test
    void bindsEachCreateTableLikeProjectionToItsOwnTemplate() {
        String sql = "CREATE TABLE stock_copy (LIKE stock (qty) INCLUDING DEFAULTS, LIKE inventory (item_id), extra int)";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, model.getQueryModel());
        for (var entry : Map.of("stock", "qty", "inventory", "item_id").entrySet()) {
            String columnName = entry.getValue();
            int position = sql.indexOf(columnName);
            var table = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class,
                model.findNodeContaining(sql.indexOf("LIKE " + entry.getKey()) + "LIKE ".length()));
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(position));
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, columnName);
            Assertions.assertSame(column, table.getRowsDataContext()
                .resolveColumn(context.getMonitor(), column.symbol.getName()));
        }
        var standalone = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE TABLE stock_copy LIKE stock");
        Assertions.assertNotNull(standalone);
        Assertions.assertTrue(standalone.getAllSymbols().stream().anyMatch(symbol ->
            "stock".equals(symbol.getRawName()) && symbol.getSymbolClass() == SQLQuerySymbolClass.TABLE));
    }

    @Test
    void bindsAlterTableUsingOnlyWithinTheConversionExpression() {
        String sql = "ALTER TABLE stock ALTER COLUMN qty TYPE numeric(12, 4) USING fallback, ALTER qty SET NOT NULL";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var alter = Assertions.assertInstanceOf(SQLQueryTableAlterModel.class, model.getQueryModel());
        Assertions.assertEquals(2, alter.getAlterActions().size());
        Assertions.assertNotNull(alter.getTargetTable());
        int position = sql.indexOf("fallback");
        var expression = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(position));
        var column = expression.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        var tableData = alter.getTargetTable().getRowsDataContext();
        Assertions.assertSame(column, tableData.resolveColumn(context.getMonitor(), column.symbol.getName()));
        var usingOrigin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
            model.findLexicalContext(position).symbolsOrigin());
        Assertions.assertSame(tableData, usingOrigin.getRowsDataContext());
        Assertions.assertNotSame(usingOrigin, model.findLexicalContext(sql.indexOf("numeric")).symbolsOrigin());
        Assertions.assertNotSame(usingOrigin, model.findLexicalContext(sql.lastIndexOf("ALTER")).symbolsOrigin());
    }

    @Test
    void recognizesClausesInSelectWithoutFrom() {
        var model = SQLQueryModelRecognizer.recognizeQuery(
            createContext(new VoidProgressMonitor()), "SELECT 1 AS x WHERE TRUE ORDER BY x LIMIT ALL");
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        Assertions.assertNotNull(projection.getWhereClause());
        Assertions.assertNotNull(projection.getOrderByClause());
        Assertions.assertNotNull(projection.getRowLimitClause());
    }

    @Test
    void bindsClickHousePrewhereAgainstInputRowsAndKeepsSettingsOpaque() {
        var dialect = new BasicSQLDialect() {
            @Override
            @NotNull
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    public boolean supportsClickHouseSelectModifiers() {
                        return true;
                    }
                };
            }
        };
        String sql = "SELECT 99 AS projected FROM (SELECT 1 AS input_key) src "
            + "PREWHERE src.input_key > 0 WHERE projected > 0 SETTINGS max_threads = setting_value";
        var monitor = new VoidProgressMonitor();
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(monitor, dialect), sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        Assertions.assertNotNull(projection.getPrewhereClause());
        Assertions.assertNotNull(projection.getWhereClause());
        Assertions.assertNotSame(projection.getPrewhereClause(), projection.getWhereClause());

        int prewherePosition = sql.indexOf("src.input_key") + "src.i".length();
        var inputRef = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(prewherePosition));
        var inputColumn = inputRef.getColumnIfTrivialExpression();
        Assertions.assertNotNull(inputColumn);
        var inputOrigin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
            model.findLexicalContext(sql.indexOf("> 0")).symbolsOrigin());
        Assertions.assertSame(inputColumn, inputOrigin.getRowsDataContext().resolveColumn(monitor, inputColumn.symbol.getName()));
        Assertions.assertTrue(inputOrigin.getRowsDataContext().getColumnsList().stream()
            .noneMatch(column -> column.symbol.getName().equalsIgnoreCase("projected")));

        int wherePosition = sql.lastIndexOf("projected") + 1;
        var whereRef = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(wherePosition));
        Assertions.assertSame(projection.getRowsDataContext().getColumnsList().getFirst(), whereRef.getColumnIfTrivialExpression());

        int settingsStart = sql.indexOf("SETTINGS");
        int valuePosition = sql.indexOf("setting_value") + 1;
        Assertions.assertNull(model.findLexicalContext(valuePosition).symbolsOrigin());
        Assertions.assertTrue(model.getAllSymbols().stream().noneMatch(entry -> entry.getInterval().a >= settingsStart));
        var item = new SQLScriptItemAtOffset(0, new SQLDocumentScriptItemSyntaxContext(0, sql, model, sql.length()));
        var completion = SQLQueryCompletionContext.prepareCompletionContext(item, valuePosition, null, dialect);
        Assertions.assertSame(LSMInspections.SyntaxInspectionResult.EMPTY, completion.getInspectionResult());
    }

    @Test
    void bindsValuesOnlyLateralAndAliasedJoinSources() {
        for (String sql : List.of(
            "SELECT v.id FROM VALUES (1), (2) AS v(id)",
            "SELECT v.id FROM VALUES 1, 2, 3 AS v(id)",
            "SELECT v.id FROM (SELECT 1) AS v(id INT)",
            "SELECT t.id FROM ONLY (inventory.stock) AS t",
            "SELECT d.id FROM LATERAL (SELECT 1 AS id) AS d",
            "SELECT j.id FROM ((SELECT 1 AS id) l CROSS JOIN (SELECT 2 AS other_id) r) AS j",
            "SELECT j.id FROM ((SELECT 1 AS spare) l, (SELECT 2 AS id) r) AS j"
        )) {
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf(".id") + 1), sql);
            Assertions.assertNotNull(reference.getColumnIfTrivialExpression(), sql);
        }
    }

    @Test
    void bindsWildcardModifiersWithinTheExpandedSourceOnly() {
        String sql = """
            SELECT s.* EXCLUDE (secret) REPLACE (s.qty > 0 AS qty), u.qty AS other_qty
            FROM (SELECT 2 AS qty, 8 AS secret, 4 AS extra) AS s CROSS JOIN (SELECT 9 AS qty) u
            """;
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var columns = projection.getRowsDataContext().getColumnsList();
        Assertions.assertEquals(List.of("qty", "extra", "other_qty"),
            columns.stream().map(column -> column.symbol.getName().toLowerCase(Locale.ROOT)).toList());
        Assertions.assertEquals(SQLQueryExprType.BOOLEAN, columns.getFirst().type);
        Assertions.assertNotEquals(SQLQueryExprType.BOOLEAN, columns.getLast().type);
        var input = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.indexOf("s.qty") + "s.".length()));
        Assertions.assertNotNull(input.getColumnIfTrivialExpression());
        Assertions.assertNotEquals(SQLQueryExprType.BOOLEAN, input.getColumnIfTrivialExpression().type);
    }

    @Test
    void bindsQualifiedWildcardExclusionsWithinTheExpandedSourceOnly() {
        String sql = """
            SELECT s.* EXCLUDE (s.secret, u.qty), * EXCEPT (u.secret)
            FROM (SELECT 2 AS qty, 8 AS secret) AS s CROSS JOIN (SELECT 9 AS qty, 4 AS secret) AS u
            """;
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var columns = projection.getRowsDataContext().getColumnsList();
        Assertions.assertEquals(List.of("qty", "qty", "secret", "qty"),
            columns.stream().map(column -> column.symbol.getName().toLowerCase(Locale.ROOT)).toList());
        var survivingSecret = Assertions.assertInstanceOf(SQLQuerySymbolEntry.class, columns.get(2).symbol.getDefinition());
        Assertions.assertEquals(sql.indexOf("AS secret") + "AS ".length(), survivingSecret.getInterval().a);

        int targetOffset = sql.indexOf("u.secret") + "u.".length();
        var target = model.getAllSymbols().stream().filter(entry -> entry.getInterval().a == targetOffset).findFirst().orElseThrow();
        var definition = Assertions.assertInstanceOf(SQLQuerySymbolEntry.class, target.getDefinition());
        Assertions.assertEquals(sql.lastIndexOf("secret"), definition.getInterval().a);

        int outsideOffset = sql.indexOf("u.qty") + "u.".length();
        var outside = model.getAllSymbols().stream().filter(entry -> entry.getInterval().a == outsideOffset).findFirst().orElseThrow();
        Assertions.assertNull(outside.getDefinition());
    }

    @Test
    void modelsBareAndParenthesizedCallArguments() {
        for (String sql : List.of("CALL recount_lane 37, lower('X')", "CALL recount_lane(37, lower('X'))")) {
            var statement = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(statement, sql);
            var call = Assertions.assertInstanceOf(SQLQueryCallModel.class, statement.getQueryModel());
            Assertions.assertEquals(List.of("37", "lower('X')"),
                call.getExpressions().stream().map(expression -> expression.getSyntaxNode().getText()).toList(), sql);
        }
    }

    @Test
    void serverSetDoesNotCreateClientVariableBindings() {
        var dialect = new BasicSQLDialect() {
            @Override
            @NotNull
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    @NotNull
                    public ProceduralSyntaxFamily getProceduralSyntaxFamily() {
                        return ProceduralSyntaxFamily.TSQL;
                    }
                };
            }
        };
        for (String sql : List.of(
            "SET NOCOUNT, ANSI_NULLS ON",
            "SET IDENTITY_INSERT archive.dbo.stock OFF",
            "SET LOCAL search_path TO inventory, public"
        )) {
            Assertions.assertNull(SQLQueryModelRecognizer.recognizeVariableStatement(
                createContext(new VoidProgressMonitor(), dialect), sql, SQLQueryVariablesSubset.EMPTY), sql);
        }
        for (String sql : List.of("SET NOCOUNT = 1", "SET IDENTITY_INSERT = 2", "SET LOCAL = 3", "SET VAR report_name = 'stock'")) {
            var assignment = SQLQueryModelRecognizer.recognizeVariableStatement(
                createContext(new VoidProgressMonitor(), dialect), sql, SQLQueryVariablesSubset.EMPTY);
            Assertions.assertNotNull(assignment, sql);
            Assertions.assertInstanceOf(SQLQueryVariableStatementModel.class, assignment.getQueryModel(), sql);
        }
    }

    @Test
    void startsProjectionCompletionAfterTheSelectHeader() {
        String sql = "SELECT TOP (5) DISTINCT id FROM (SELECT 1 AS id) t";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        Assertions.assertNull(model.findLexicalContext(sql.indexOf('5')).symbolsOrigin());
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
            model.findLexicalContext(sql.indexOf("id")).symbolsOrigin());
    }

    @Test
    void keepsPrefixBoundsAndMySqlModifiersOutOfProjectionCompletion() {
        for (String header : List.of("SELECT SKIP 2 FIRST 3", "SELECT STRAIGHT_JOIN SQL_CACHE")) {
            String sql = header + " t.id FROM (SELECT 1 AS id) t";
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
            Assertions.assertNull(model.findLexicalContext(header.length() - 1).symbolsOrigin(), sql);
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
                model.findLexicalContext(sql.indexOf("t.id")).symbolsOrigin(), sql);
            Assertions.assertNotNull(assertColumnBinding(model, sql, "t.id"), sql);
        }
    }

    @Test
    void keepsOptimizerHintsOutOfRowCompletionAndBindings() {
        for (String statement : List.of(
            "SELECT id FROM stock ORDER BY id",
            "UPDATE stock SET qty = 1 WHERE id = 2",
            "DELETE FROM stock WHERE id = 2"
        )) {
            String sql = statement + " OPTION (TABLE HINT (stock, INDEX(ix_qty)))";
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            Assertions.assertNotNull(model.getQueryModel(), sql);
            Assertions.assertNull(model.findLexicalContext(sql.indexOf("ix_qty") + 1).symbolsOrigin(), sql);
            Assertions.assertTrue(model.getAllSymbols().stream().noneMatch(entry -> entry.getRawName().equals("ix_qty")), sql);
        }
    }

    @Test
    void bindsPreferenceOperandsAgainstTheInputRows() {
        for (String sql : List.of(
            "UPDATE stock SET qty = 1 FROM (SELECT 4 AS score) s WHERE stock.id = 1 PREFERRING HIGH s.score",
            "DELETE FROM stock USING (SELECT 4 AS score) s WHERE stock.id = 1 PREFERRING HIGH s.score",
            "SELECT 1 AS score FROM (SELECT 4 AS score) s PREFERRING LOW s.score PARTITION BY s.score"
        )) {
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var operand = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                model.findNodeContaining(sql.indexOf("s.score") + "s.".length()), sql);
            var column = operand.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, sql);
            var definition = Assertions.assertInstanceOf(SQLQuerySymbolEntry.class, column.symbol.getDefinition(), sql);
            Assertions.assertEquals("score", definition.getRawName(), sql);
        }
    }

    @Test
    void bindsSourceQueriesInViewStatements() {
        String query = " AS WITH q (source_id) AS (SELECT 1) SELECT q.source_id FROM q";
        for (String sql : List.of(
            "CREATE VIEW app.v AS SELECT q.source_id FROM (SELECT 1 AS source_id) q",
            "ALTER VIEW app.v" + query,
            "REPLACE VIEW app.v (view_id)" + query,
            "CREATE MATERIALIZED VIEW app.v" + query + " WITH NO DATA"
        )) {
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                model.findNodeContaining(sql.indexOf("q.source_id") + 2), sql);
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, sql);
            var definition = Assertions.assertInstanceOf(SQLQuerySymbolEntry.class, column.symbol.getDefinition(), sql);
            Assertions.assertEquals("source_id", definition.getRawName(), sql);
        }
    }

    @Test
    void resolvesMergeOnAndBranchPredicatesAgainstBothRelations() {
        var context = createContext(new VoidProgressMonitor());
        String sql = "MERGE INTO stock t USING (SELECT 1 AS source_id) s ON t.id = s.source_id "
            + "WHEN MATCHED AND s.source_id > 0 THEN DELETE";
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryMergeModel.class, model.getQueryModel());
        for (int position : List.of(sql.indexOf("s.source_id"), sql.lastIndexOf("s.source_id"))) {
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(position + 2));
            Assertions.assertNotNull(reference.getColumnIfTrivialExpression());
        }
    }

    @Test
    void bindsInsertConflictTargetsAndExcludedWithoutLeakingIntoReturning() {
        String sql = "INSERT INTO stock AS existing (sku, qty) VALUES (1, 2) "
            + "ON CONFLICT (sku) WHERE sku > 0 DO UPDATE SET qty = excluded.qty WHERE existing.qty > 0 "
            + "RETURNING existing.sku";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var insert = Assertions.assertInstanceOf(SQLQueryInsertModel.class, model.getQueryModel());
        var target = insert.getTableModel();
        Assertions.assertNotNull(target);
        for (String name : List.of("(sku) WHERE", "excluded.qty", "existing.qty", "existing.sku")) {
            int position = sql.indexOf(name) + (name.startsWith("(") ? 1 : name.lastIndexOf('.') + 1);
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(position), name);
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, name);
            Assertions.assertSame(target, column.source, name);
        }
        var returning = insert.getReturning();
        Assertions.assertNotNull(returning);
        var excluded = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.indexOf("excluded.qty") + "excluded.".length()));
        var resultOrigin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
            model.findLexicalContext(sql.indexOf("RETURNING") + "RETURNING".length()).symbolsOrigin());
        Assertions.assertNull(resultOrigin.getRowsDataContext().getRowsSources().findReferencedSource(excluded.getName()));
    }

    @Test
    void modelsSingularInsertValueSourceAndSetAssignment() {
        String duplicate = "INSERT INTO stock (sku, qty) VALUE (1, 2) AS incoming (new_sku, new_qty) "
            + "ON DUPLICATE KEY UPDATE qty = incoming.new_qty";
        var values = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), duplicate);
        Assertions.assertNotNull(values);
        var insert = Assertions.assertInstanceOf(SQLQueryInsertModel.class, values.getQueryModel());
        Assertions.assertNotNull(insert.getValuesRows());
        Assertions.assertEquals(2, insert.getValuesRows().getRowsDataContext().getColumnsList().size());
        var incoming = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            values.findNodeContaining(duplicate.indexOf("incoming.new_qty") + "incoming.".length()));
        var incomingColumn = incoming.getColumnIfTrivialExpression();
        Assertions.assertNotNull(incomingColumn);
        Assertions.assertNotSame(insert.getTableModel(), incomingColumn.source);
        var alias = Assertions.assertInstanceOf(SQLQuerySymbolEntry.class, incomingColumn.symbol.getDefinition());
        Assertions.assertEquals("new_qty", alias.getRawName());

        String sql = "INSERT INTO stock SET sku = 1";
        var set = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(set);
        var target = Assertions.assertInstanceOf(SQLQueryInsertModel.class, set.getQueryModel()).getTableModel();
        var reference = Assertions.assertInstanceOf(SQLQueryValueTargetReferenceExpression.class, set.findNodeContaining(sql.indexOf("sku")));
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        Assertions.assertSame(target, column.source);
    }

    @Test
    void bindsOracleMultiInsertValuesAndPredicatesToSourceProjection() {
        String sql = "INSERT FIRST WHEN src_amount > 3 THEN INTO alerts (amount) VALUES (src_amount) "
            + "ELSE INTO records (region) VALUES (src_region) SELECT 4 AS src_amount, 1 AS src_region";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryMultiInsertModel.class, model.getQueryModel());
        for (String fragment : List.of("src_amount > 3", "src_amount)", "src_region)")) {
            var value = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                model.findNodeContaining(sql.indexOf(fragment)), fragment);
            var column = value.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, fragment);
            Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, column.source);
        }
        for (String columnName : List.of("amount", "region")) {
            var entry = model.getAllSymbols().stream().filter(symbol -> columnName.equals(symbol.getRawName())).findFirst().orElseThrow();
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.ColumnNameFromRowsData.class, entry.getOrigin());
        }
    }

    @Test
    void bindsBulkDeclarationsAndOrderingToDestination() {
        var dialect = new BasicSQLDialect() {
            @Override
            @NotNull
            public SQLDialectFeatures getDialectFeatures() {
                return new AbstractSQLDialectFeatures() {
                    @Override
                    @NotNull
                    public ProceduralSyntaxFamily getProceduralSyntaxFamily() {
                        return ProceduralSyntaxFamily.TSQL;
                    }
                };
            }
        };
        String sql = "INSERT BULK shipment_load (sort_id int, label varchar(24)) WITH (ORDER (sort_id DESC))";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor(), dialect), sql);
        Assertions.assertNotNull(model);
        var insert = Assertions.assertInstanceOf(SQLQueryInsertModel.class, model.getQueryModel());
        var target = insert.getTableModel();
        Assertions.assertNotNull(target);
        Assertions.assertEquals(2, insert.getColumnNames().size());
        var order = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.lastIndexOf("sort_id")));
        var column = order.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        Assertions.assertSame(target, column.source);
    }

    @Test
    void bindsDmlProjectionsAndSqlServerDeleteAlias() {
        String sql = "DELETE t OUTPUT deleted.id AS removed_id FROM stock t JOIN dep d ON d.id = t.id WHERE d.id = 1";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var delete = Assertions.assertInstanceOf(SQLQueryDeleteModel.class, model.getQueryModel());
        var target = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, delete.getRowsSource());
        var reference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("deleted.id") + 8));
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        Assertions.assertSame(target, column.source);
        var result = delete.getResultClauses().getFirst().getRowsDataContext().getColumnsList();
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals("removed_id", result.getFirst().symbol.getName().toLowerCase(Locale.ROOT));
    }

    @Test
    void bindsExasolExportQuerySourceIncludingItsCte() {
        String sql = """
            EXPORT (WITH extracted AS (SELECT 1 AS source_id) SELECT extracted.source_id FROM extracted)
                INTO EXA AT reporting_link TABLE reporting.remote_target (destination_id)
            """;
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRowsCteModel.class, model.getQueryModel());
        var reference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("extracted.source_id") + "extracted.".length()));
        var column = reference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        var source = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, column.source);
        Assertions.assertInstanceOf(SQLQueryRowsCteSubqueryModel.class, source.getReferencedSource());
        Assertions.assertTrue(model.getAllSymbols().stream().noneMatch(
            symbol -> List.of("reporting_link", "reporting", "remote_target", "destination_id").contains(symbol.getRawName())));
    }

    @Test
    void bindsExasolExportTableSourceColumns() {
        String sql = """
            EXPORT inventory.stock (inventory.stock.source_qty, source_id)
                INTO EXA AT reporting_link TABLE reporting.remote_target (destination_id)
            """;
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var source = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, projection.getFromSource());
        var tableEntry = Assertions.assertInstanceOf(
            SQLQuerySymbolEntry.class, model.findLexicalContext(sql.indexOf("stock") + 1).lexicalItem());
        var tableDefinition = Assertions.assertInstanceOf(SQLQuerySymbolByDbObjectDefinition.class, tableEntry.getDefinition());
        Assertions.assertSame(source.getTable(), tableDefinition.getDbObject());

        var columns = projection.getRowsDataContext().getColumnsList();
        Assertions.assertEquals(List.of("source_qty", "source_id"),
            columns.stream().map(c -> c.symbol.getName().toLowerCase(Locale.ROOT)).toList());
        for (var outputColumn : columns) {
            int position = sql.indexOf(outputColumn.symbol.getName().toLowerCase(Locale.ROOT));
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(position));
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column);
            Assertions.assertSame(source, column.source);
            Assertions.assertSame(column.realAttr, outputColumn.realAttr);
            var definition = Assertions.assertInstanceOf(
                SQLQuerySymbolByDbObjectDefinition.class, reference.getColumnName().getDefinition());
            Assertions.assertSame(column.realAttr, definition.getDbObject());
        }
        Assertions.assertEquals(2, source.getRowsDataContext().getColumnsList().size());
        Assertions.assertTrue(model.getAllSymbols().stream().noneMatch(
            symbol -> List.of("reporting_link", "reporting", "remote_target", "destination_id").contains(symbol.getRawName())));
        Assertions.assertNull(model.findLexicalContext(sql.indexOf("destination_id") + 1).symbolsOrigin());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void bindsExasolExportTableSourceWithoutColumnList() {
        String sql = "EXPORT inventory.stock INTO LOCAL CSV FILE 'stock.csv'";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var source = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, model.getQueryModel());
        Assertions.assertNotNull(source.getTable());
        Assertions.assertEquals("stock", source.getName().parts.getLast().getRawName());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void exposesTheCteOutputOfABareFromQuery() {
        String sql = "WITH base_rows AS (SELECT 1 AS ID), copied AS (FROM base_rows) FROM copied";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model, sql);
        var ctes = Assertions.assertInstanceOf(SQLQueryRowsCteModel.class, model.getQueryModel(), sql);
        var result = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, ctes.getAllQueries().getLast(), sql);
        Assertions.assertInstanceOf(SQLQueryRowsCteSubqueryModel.class, result.getReferencedSource(), sql);
        Assertions.assertEquals(List.of("ID"), result.getRowsDataContext().getColumnsList().stream().map(c -> c.symbol.getName()).toList());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void bindsFromPipelineStagesToPrecedingRows() {
        String sql = "FROM (SELECT 2 AS ID, 3 AS OMITTED) src |> WHERE src.ID > 0 "
            + "|> SELECT src.ID AS KEPT |> WHERE KEPT > 0";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var lastFilter = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, model.getQueryModel());
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, lastFilter.getSource());
        var firstFilter = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, projection.getFromSource());
        var seed = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, firstFilter.getSource());
        Assertions.assertSame(seed.getRowsDataContext(), firstFilter.getRowsDataContext());
        Assertions.assertSame(projection.getRowsDataContext(), lastFilter.getRowsDataContext());

        var seedColumn = seed.getRowsDataContext().getColumnsList().getFirst();
        for (int position : List.of(sql.indexOf("src.ID"), sql.lastIndexOf("src.ID"))) {
            var reference = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(position + "src.".length()));
            Assertions.assertSame(seedColumn, reference.getColumnIfTrivialExpression());
        }
        var outputColumns = lastFilter.getRowsDataContext().getColumnsList();
        Assertions.assertEquals(List.of("KEPT"), outputColumns.stream().map(c -> c.symbol.getName()).toList());
        var aliasReference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("KEPT")));
        Assertions.assertSame(outputColumns.getFirst(), aliasReference.getColumnIfTrivialExpression());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void hidesDroppedColumnsAfterSelectPipelineProjection() {
        String sql = "SELECT 1 AS ID, 2 AS OMITTED |> WHERE ID > 0 |> SELECT ID AS KEPT "
            + "|> WHERE KEPT > OMITTED ORDER BY KEPT FETCH FIRST 1 ROW ONLY";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var tail = Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, model.getQueryModel());
        var lastFilter = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, tail.getResultQuery());
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, lastFilter.getSource());
        var firstFilter = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, projection.getFromSource());
        var seed = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, firstFilter.getSource());
        var seedReference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("ID >")));
        Assertions.assertSame(seed.getRowsDataContext().getColumnsList().getFirst(), seedReference.getColumnIfTrivialExpression());

        var droppedReference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("OMITTED")));
        Assertions.assertNull(droppedReference.getColumnIfTrivialExpression());
        var orderReference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("KEPT")));
        Assertions.assertSame(projection.getRowsDataContext().getColumnsList().getFirst(), orderReference.getColumnIfTrivialExpression());
        Assertions.assertNull(seed.getRowLimitClause());
        Assertions.assertNull(projection.getRowLimitClause());
    }

    @Test
    void bindsPipelineSortToRowsButNotThePipelineLimit() {
        String sql = "FROM (SELECT 2 AS ID) src |> ORDER BY src.ID |> LIMIT ID OFFSET 0 |> WHERE src.ID > 0";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var result = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, model.getQueryModel());
        var limit = Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, result.getSource());
        var order = Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, limit.getResultQuery());
        Assertions.assertSame(order.getRowsDataContext(), limit.getRowsDataContext());
        Assertions.assertSame(limit.getRowsDataContext(), result.getRowsDataContext());
        var column = order.getRowsDataContext().getColumnsList().getFirst();
        for (int position : List.of(sql.indexOf("src.ID"), sql.lastIndexOf("src.ID"))) {
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(position + 4));
            Assertions.assertSame(column, reference.getColumnIfTrivialExpression());
        }
        var limitReference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("ID OFFSET")));
        Assertions.assertNull(limitReference.getColumnIfTrivialExpression());
    }

    @Test
    void bindsParenthesizedPipelineSeedAndAliasStage() {
        String sql = "(SELECT 1 AS ID UNION ALL SELECT 2) original |> WHERE original.ID > 0 "
            + "|> AS renamed (KEPT) |> SELECT renamed.KEPT";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var renamed = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, projection.getFromSource());
        var firstFilter = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, renamed.getSource());
        var original = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, firstFilter.getSource());
        var input = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("original.ID") + 9));
        Assertions.assertSame(original.getRowsDataContext().getColumnsList().getFirst(), input.getColumnIfTrivialExpression());
        var output = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("renamed.KEPT") + 8));
        Assertions.assertSame(renamed.getRowsDataContext().getColumnsList().getFirst(), output.getColumnIfTrivialExpression());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());

        String oldAlias = sql.replace("SELECT renamed.KEPT", "SELECT original.ID");
        var oldAliasModel = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), oldAlias);
        Assertions.assertNotNull(oldAliasModel);
        var hidden = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, oldAliasModel.findNodeContaining(oldAlias.lastIndexOf("original.ID") + 9));
        Assertions.assertNull(hidden.getColumnIfTrivialExpression());
    }

    @Test
    void doesNotAssumeInputColumnsAfterAnUnmodeledPipeTransform() {
        String sql = "SELECT 1 AS ID |> WHERE ID > 0 |> DROP ID |> WHERE ID > 1";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var result = Assertions.assertInstanceOf(SQLQueryRowsPipeWhereModel.class, model.getQueryModel());
        Assertions.assertTrue(result.getSource().getRowsSources().hasUnresolvedSource());
        var before = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("ID >")));
        var after = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("ID >")));
        Assertions.assertNotNull(before.getColumnIfTrivialExpression());
        Assertions.assertNull(after.getColumnIfTrivialExpression());
    }

    @Test
    void bindsOrderByToASingleQuotedProjectionAlias() {
        String sql = "SELECT 1 AS 'TOTAL' ORDER BY \"TOTAL\"";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        var reference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("TOTAL")));
        Assertions.assertSame(projection.getRowsDataContext().getColumnsList().getFirst(), reference.getColumnIfTrivialExpression());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void bindsRepeatedJoinPredicatesAgainstBothInputs() {
        for (String window : List.of("", "WITHIN 1 HOUR ")) {
            String sql = "SELECT a.ID FROM (SELECT 1 AS ID, 2 AS REV) a JOIN (SELECT 1 AS ID, 2 AS REV) b "
                + window + "ON a.ID = b.ID ON a.REV = b.REV";
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model);
            for (String column : List.of("a.ID", "b.ID", "a.REV", "b.REV")) {
                var reference = Assertions.assertInstanceOf(
                    SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf(column) + 2));
                Assertions.assertNotNull(reference.getColumnIfTrivialExpression(), column);
            }
            Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
        }
    }

    @Test
    void exposesOnlyTheLeftRowsAfterASemiJoin() {
        String sql = "SELECT * FROM (SELECT 1 AS ID) a LEFT SEMI JOIN (SELECT 1 AS OTHER_ID) b ON a.ID = b.OTHER_ID";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var projection = Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel());
        Assertions.assertEquals(List.of("ID"), projection.getRowsDataContext().getColumnsList().stream().map(c -> c.symbol.getName()).toList());
        var right = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("OTHER_ID")));
        Assertions.assertNotNull(right.getColumnIfTrivialExpression());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void projectsReturningRowsFromWritableCtes() {
        for (String dml : List.of(
            "INSERT INTO stock VALUES (1)",
            "UPDATE stock SET id = 1",
            "DELETE FROM stock"
        )) {
            String sql = "WITH changed AS (" + dml + " RETURNING 1 AS change_id) SELECT changed.change_id FROM changed";
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var reference = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("changed.change_id") + 8), sql);
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, sql);
            var table = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, column.source, sql);
            Assertions.assertInstanceOf(SQLQueryRowsCteSubqueryModel.class, table.getReferencedSource(), sql);
            Assertions.assertNotNull(column.symbol.getDefinition(), sql);
        }
    }

    @Test
    void resolvesOldAndNewDmlResultRowsWithExplicitAliases() {
        String sql = "UPDATE stock SET id = 2 RETURNING WITH (OLD AS before_row, NEW AS after_row) before_row.id, after_row.id";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var update = Assertions.assertInstanceOf(SQLQueryDmlResultModel.Provider.class, model.getQueryModel());
        var result = update.getReturning();
        Assertions.assertNotNull(result);
        Assertions.assertEquals(2, result.getRowsDataContext().getColumnsList().size());
        for (String name : List.of("before_row.id", "after_row.id")) {
            var reference = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf(name) + name.length() - 1));
            Assertions.assertNotNull(reference.getColumnIfTrivialExpression(), name);
        }
    }

    @Test
    void recognizesDmlResultDestinationsAndMergeActionColumn() {
        String sql = "MERGE INTO stock USING (SELECT 1 AS source_id) s ON stock.id = s.source_id "
            + "WHEN MATCHED THEN UPDATE SET id = 1 OUTPUT $action AS disposition, inserted.id INTO audit_log (operation, saved_id)";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var merge = Assertions.assertInstanceOf(SQLQueryMergeModel.class, model.getQueryModel());
        var columns = merge.getResultClauses().getFirst().getRowsDataContext().getColumnsList();
        Assertions.assertEquals(2, columns.size());
        Assertions.assertEquals(SQLQueryExprType.STRING, columns.getFirst().type);
        var destination = Assertions.assertInstanceOf(
            SQLQueryRowsTableDataModel.class, model.findNodeContaining(sql.indexOf("audit_log")));
        Assertions.assertTrue(destination.isResolved());
        var savedId = model.getAllSymbols().stream().filter(entry -> entry.getRawName().equals("saved_id")).findFirst().orElseThrow();
        var origin = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.ColumnNameFromRowsData.class, savedId.getOrigin());
        Assertions.assertSame(destination.getRowsDataContext(), origin.getRowsDataContext());

        String returning = "UPDATE stock SET id = 1 RETURN id INTO :saved";
        var returningModel = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), returning);
        Assertions.assertNotNull(returningModel);
        var variable = Assertions.assertInstanceOf(SQLQueryValueVariableExpression.class,
            returningModel.findNodeContaining(returning.indexOf(":saved") + 1));
        Assertions.assertEquals(SQLQueryValueVariableExpression.VariableExpressionKind.CLIENT_PARAMETER, variable.getKind());
    }

    @Test
    void checksSqlServerOutputIntoExplicitColumnCount() {
        String prefix = "MERGE INTO stock USING (SELECT 1 AS source_id) s ON stock.id = s.source_id "
            + "WHEN MATCHED THEN UPDATE SET id = 1 OUTPUT $action AS disposition, inserted.id INTO audit_log (";
        var destinationColumns = List.of("operation", "saved_id", "extra_id");
        for (int count = 1; count <= destinationColumns.size(); count++) {
            String sql = prefix + String.join(", ", destinationColumns.subList(0, count)) + ")";
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            Assertions.assertInstanceOf(SQLQueryMergeModel.class, model.getQueryModel(), sql);
            var problems = context.getProblems().stream()
                .filter(p -> p.getMessage().startsWith("OUTPUT INTO column count mismatch:")).toList();
            if (count == 2) {
                Assertions.assertTrue(problems.isEmpty(), sql);
            } else {
                Assertions.assertEquals(1, problems.size(), sql);
                var problem = problems.getFirst();
                Assertions.assertEquals("OUTPUT INTO column count mismatch: projection has 2, destination list has " + count,
                    problem.getMessage(), sql);
                Assertions.assertEquals(prefix.length(), problem.getInterval().a, sql);
            }
        }
    }

    @Test
    void checksSqlServerOutputIntoWildcardWithDeclaredColumns() {
        String sql = "CREATE PROCEDURE p AS BEGIN CREATE TABLE #stock (id int, qty int); "
            + "INSERT INTO #stock (id, qty) OUTPUT inserted.* INTO audit_log (saved_id) VALUES (1, 2); END";
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRoutineStatementModel.class, model.getQueryModel());
        Assertions.assertTrue(context.getProblems().stream().anyMatch(p ->
            p.getMessage().equals("OUTPUT INTO column count mismatch: projection has 2, destination list has 1")),
            context.getProblems().toString());
    }

    @Test
    void skipsDmlResultColumnCountForImplicitListsUnknownWildcardsAndReturning() {
        for (String sql : List.of(
            "INSERT INTO stock (id) OUTPUT inserted.id, 0 INTO audit_log VALUES (1)",
            "INSERT INTO stock (id) OUTPUT *, 0 INTO audit_log (saved_id) VALUES (1)",
            "INSERT INTO stock (id) OUTPUT inserted.*, 0 INTO audit_log (saved_id) VALUES (1)",
            "UPDATE stock SET id = 2 RETURNING id, 0 INTO saved_record"
        )) {
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            var statement = Assertions.assertInstanceOf(SQLQueryDmlResultModel.Provider.class, model.getQueryModel(), sql);
            Assertions.assertEquals(1, statement.getResultClauses().size(), sql);
            Assertions.assertTrue(context.getProblems().stream()
                .noneMatch(p -> p.getMessage().startsWith("OUTPUT INTO column count mismatch:")), sql);
        }
    }

    @Test
    void exposesSearchAndCycleColumnsFromCte() {
        String sql = "WITH RECURSIVE tree (id) AS (SELECT 1) "
            + "SEARCH BREADTH FIRST BY id SET seq CYCLE id SET seen TO 'Y' DEFAULT 'N' USING path "
            + "SELECT tree.seq, tree.seen, tree.path FROM tree";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        for (String name : List.of("seq", "seen", "path")) {
            String referenceText = "tree." + name;
            var reference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                model.findNodeContaining(sql.indexOf(referenceText) + referenceText.length() - 1));
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, name);
            var definition = Assertions.assertInstanceOf(SQLQuerySymbolEntry.class, column.symbol.getDefinition());
            Assertions.assertEquals(name, definition.getRawName());
            if ("seen".equals(name)) {
                Assertions.assertEquals(SQLQueryExprType.STRING, column.type);
            }
        }
    }

    @Test
    void bindsRecursiveAndForwardCteReferencesInAnInsert() {
        String sql = """
            WITH RECURSIVE tree (node_id) AS (
              SELECT 1 UNION ALL SELECT tree.node_id + 1
              FROM tree CROSS JOIN bounds WHERE tree.node_id < bounds.max_id
            ), bounds AS (SELECT 3 AS max_id)
            INSERT INTO stock SELECT tree.node_id FROM tree
            """;
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var with = Assertions.assertInstanceOf(SQLQueryDmlWithModel.class, model.getQueryModel());
        Assertions.assertInstanceOf(SQLQueryInsertModel.class, with.getStatement());

        var recursiveSource = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class,
            model.findNodeContaining(sql.indexOf("FROM tree") + "FROM ".length()));
        var insertSource = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class,
            model.findNodeContaining(sql.lastIndexOf("FROM tree") + "FROM ".length()));
        var tree = Assertions.assertInstanceOf(SQLQueryRowsCteSubqueryModel.class, recursiveSource.getReferencedSource());
        Assertions.assertSame(tree, insertSource.getReferencedSource());
        var recursiveColumn = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.indexOf("tree.node_id") + "tree.".length())).getColumnIfTrivialExpression();
        var insertedColumn = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.lastIndexOf("tree.node_id") + "tree.".length())).getColumnIfTrivialExpression();
        Assertions.assertNotNull(recursiveColumn);
        Assertions.assertNotNull(insertedColumn);
        Assertions.assertSame(recursiveColumn.symbol, insertedColumn.symbol);

        var boundsSource = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class,
            model.findNodeContaining(sql.indexOf("JOIN bounds") + "JOIN ".length()));
        Assertions.assertInstanceOf(SQLQueryRowsCteSubqueryModel.class, boundsSource.getReferencedSource());
        var boundsReference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.indexOf("bounds.max_id") + "bounds.".length()));
        Assertions.assertNotNull(boundsReference.getColumnIfTrivialExpression());
    }

    @Test
    void bindsPrefixCtesInDmlStatements() {
        String prefix = "WITH seed AS (SELECT 1 AS original_id), incoming (new_id) AS (SELECT original_id FROM seed) ";
        for (String statement : List.of(
            "INSERT INTO stock SELECT incoming.new_id FROM incoming",
            "UPDATE stock SET id = incoming.new_id FROM incoming",
            "DELETE FROM stock USING incoming WHERE id = incoming.new_id",
            "MERGE INTO stock USING incoming ON id = incoming.new_id WHEN MATCHED THEN DELETE"
        )) {
            String sql = prefix + statement;
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            Assertions.assertInstanceOf(SQLQueryDmlWithModel.class, model.getQueryModel(), sql);
            var reference = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("incoming.new_id") + 9), sql);
            var column = reference.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, sql);
            var source = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, column.source, sql);
            var cte = Assertions.assertInstanceOf(SQLQueryRowsCteSubqueryModel.class, source.getReferencedSource(), sql);
            Assertions.assertEquals("incoming", cte.subqueryName.getRawName());
        }
    }

    @Test
    void resolvesMergeActionsInTheMatchingBranchScope() {
        String sql = "MERGE INTO stock t USING (SELECT 1 AS source_id) s ON t.id = s.source_id "
            + "WHEN MATCHED THEN UPDATE SET t.id = s.source_id WHERE s.source_id > 0 DELETE WHERE s.source_id > 2 "
            + "WHEN NOT MATCHED BY TARGET THEN INSERT (id) VALUES (s.source_id) WHERE s.source_id > 3 "
            + "WHEN NOT MATCHED BY SOURCE AND s.source_id > 4 THEN DELETE";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryMergeModel.class, model.getQueryModel());
        int unavailable = sql.lastIndexOf("s.source_id");
        var firstReference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("s.source_id") + 2));
        var sourceColumn = firstReference.getColumnIfTrivialExpression();
        Assertions.assertNotNull(sourceColumn);
        for (int position = sql.indexOf("s.source_id"); position >= 0; position = sql.indexOf("s.source_id", position + 1)) {
            var reference = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining(position + 2), "reference at " + position);
            var column = reference.getColumnIfTrivialExpression();
            if (position == unavailable) {
                // Dummy metadata may still resolve the prefix as a synthetic target column.
                Assertions.assertTrue(column == null || column.source != sourceColumn.source, "BY SOURCE must not see the source row");
            } else {
                Assertions.assertNotNull(column, "reference at " + position);
                Assertions.assertSame(sourceColumn.source, column.source, "reference at " + position);
            }
        }
    }

    @Test
    void resolvesDeleteUsingInTheWhereClause() {
        var context = createContext(new VoidProgressMonitor());
        String sql = "DELETE FROM stock s USING (SELECT 1 AS warehouse_id) w WHERE s.warehouse_id = w.warehouse_id";
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var delete = Assertions.assertInstanceOf(SQLQueryDeleteModel.class, model.getQueryModel());
        Assertions.assertNotNull(delete.getRowsSource());
        Assertions.assertNotNull(delete.getUsingRows());
        var reference = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("warehouse_id")));
        Assertions.assertNotNull(reference.getColumnIfTrivialExpression());
    }

    @Test
    void bindsDeleteTargetsToJoinedFromAndUsingSources() {
        for (String prefix : List.of("DELETE a.*, p FROM ", "DELETE FROM a, p USING ")) {
            String sql = prefix + "allocations a JOIN pending p ON a.id = p.id WHERE p.id > 0";
            var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
            Assertions.assertNotNull(model, sql);
            var delete = Assertions.assertInstanceOf(SQLQueryDeleteModel.class, model.getQueryModel(), sql);
            var targets = delete.getResolvedTargets();
            Assertions.assertEquals(2, targets.size(), sql);
            Assertions.assertSame(targets.getFirst(), delete.getRowsSource(), sql);
            var ref = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                model.findNodeContaining(sql.lastIndexOf("p.id") + 2), sql);
            var column = ref.getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, sql);
            Assertions.assertSame(targets.getLast(), column.source, sql);
        }

        String sql = "DELETE FROM allocations a JOIN pending p ON a.id = p.id WHERE a.id > 0";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var delete = Assertions.assertInstanceOf(SQLQueryDeleteModel.class, model.getQueryModel());
        var target = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, delete.getRowsSource());
        var ref = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.lastIndexOf("a.id") + 2));
        Assertions.assertNotNull(ref.getColumnIfTrivialExpression());
        Assertions.assertSame(target, ref.getColumnIfTrivialExpression().source);
    }

    @Test
    void isolatesDmlPortionBoundsAndDeleteLimitFromTargetRows() {
        for (String sql : List.of(
            "DELETE FROM stock FOR PORTION OF app_time FROM 1 TO 2 WHERE id = 1 ORDER BY id LIMIT 3",
            "UPDATE stock FOR PORTION OF app_time FROM 1 TO 2 SET id = 2 WHERE id = 1"
        )) {
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            var bounds = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
                model.findLexicalContext(sql.indexOf("FROM 1 TO") + "FROM ".length()).symbolsOrigin(), sql);
            Assertions.assertTrue(bounds.getRowsDataContext().getColumnsList().isEmpty(), sql);
            if (sql.contains("LIMIT")) {
                var order = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
                    model.findNodeContaining(sql.indexOf("ORDER BY id") + "ORDER BY ".length()), sql);
                Assertions.assertNotNull(order.getColumnIfTrivialExpression(), sql);
                var limit = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
                    model.findLexicalContext(sql.lastIndexOf('3')).symbolsOrigin(), sql);
                Assertions.assertTrue(limit.getRowsDataContext().getColumnsList().isEmpty(), sql);
            }
        }
    }

    @Test
    void bindsTeradataPreSetSourcesAndKeepsTheUpdateTargetScope() {
        String sql = "UPDATE stock FROM pending p SET id = p.new_id WHERE p.new_id > 0";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
        var right = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("p.new_id")));
        var filter = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.lastIndexOf("p.new_id")));
        var column = right.getColumnIfTrivialExpression();
        Assertions.assertNotNull(column);
        Assertions.assertSame(column, filter.getColumnIfTrivialExpression());

        String incomplete = "UPDATE stock FROM pending p, warehouses w SET ";
        var atTarget = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), incomplete);
        Assertions.assertNotNull(atTarget);
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class, atTarget.findLexicalContext(incomplete.length()).symbolsOrigin());
        incomplete += "id = ";
        var atValue = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), incomplete);
        Assertions.assertNotNull(atValue);
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class, atValue.findLexicalContext(incomplete.length()).symbolsOrigin());
    }

    @Test
    void bindsTeradataUpdateTargetToUniquePreSetFromAlias() {
        String prefix = "UPDATE s FROM stock AS s, (SELECT 1 AS new_id) AS p SET ";
        String sql = prefix + "id = p.new_id WHERE p.new_id > s.id";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
        var from = Assertions.assertInstanceOf(SQLQueryRowsSetOperationModel.class, update.getSourceRows());
        var target = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, from.getLeft());
        var readOnly = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, from.getRight());
        var targetReference = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, update.getTargetRows());
        Assertions.assertSame(target.getAlias(), targetReference.getName().parts.getFirst().getDefinition());
        Assertions.assertFalse(targetReference.isResolved());

        var assignment = update.getSetClauseList().getFirst();
        var writtenColumn = assignment.targets.getFirst().getColumnIfTrivialExpression();
        Assertions.assertNotNull(writtenColumn);
        Assertions.assertSame(target, writtenColumn.source);
        var readColumn = assignment.sources.getFirst().getColumnIfTrivialExpression();
        Assertions.assertNotNull(readColumn);
        Assertions.assertSame(readOnly, readColumn.source);
        var whereReference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.lastIndexOf("p.new_id") + 2));
        Assertions.assertSame(readColumn, whereReference.getColumnIfTrivialExpression());
        var whereTargetReference = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.lastIndexOf("s.id") + 2));
        Assertions.assertSame(writtenColumn, whereTargetReference.getColumnIfTrivialExpression());

        var targetScope = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class,
            assignment.getTargetScope().getSymbolsOrigin());
        Assertions.assertSame(target.getRowsDataContext(), targetScope.getRowsDataContext());
        var setSource = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.RowsDataRef.class,
            assignment.getSourceScope().getSymbolsOrigin());
        Assertions.assertSame(from.getRowsDataContext(), setSource.getRowsDataContext());
        var incomplete = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), prefix);
        Assertions.assertNotNull(incomplete);
        var setTarget = Assertions.assertInstanceOf(SQLQuerySymbolOrigin.UpdateTarget.class,
            incomplete.findLexicalContext(prefix.length()).symbolsOrigin());
        Assertions.assertEquals(Set.of("s"), setTarget.getRowsDataContext().getRowsSources().getKnownSources(false).getAliasesInUse());
    }

    @Test
    void keepsStandaloneUpdateTargetWhenFromAliasIsAmbiguousOrAfterSet() {
        for (boolean beforeSet : List.of(true, false)) {
            String sql = beforeSet ? "UPDATE s FROM stock AS s, pending AS s SET id = 1" : "UPDATE s SET id = 1 FROM stock AS s";
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            var update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel(), sql);
            Assertions.assertNotNull(update.getSourceRows(), sql);
            var target = Assertions.assertInstanceOf(SQLQueryRowsTableDataModel.class, update.getTargetRows(), sql);
            var column = update.getSetClauseList().getFirst().targets.getFirst().getColumnIfTrivialExpression();
            Assertions.assertNotNull(column, sql);
            Assertions.assertSame(target, column.source, sql);
        }
    }

    @Test
    void bindsAssignmentsAcrossCommaSeparatedUpdateTargets() {
        String sql = "UPDATE stock s, pending p SET s.id = p.id, p.ready = 1 WHERE s.id = p.id";
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var update = Assertions.assertInstanceOf(SQLQueryUpdateModel.class, model.getQueryModel());
        var clauses = update.getSetClauseList();
        Assertions.assertNotNull(clauses);
        Assertions.assertEquals(2, clauses.size());
        var firstTarget = clauses.getFirst().targets.getFirst().getColumnIfTrivialExpression();
        var firstValue = clauses.getFirst().sources.getFirst().getColumnIfTrivialExpression();
        var secondTarget = clauses.getLast().targets.getFirst().getColumnIfTrivialExpression();
        Assertions.assertNotNull(firstTarget);
        Assertions.assertNotNull(firstValue);
        Assertions.assertNotNull(secondTarget);
        Assertions.assertNotSame(firstTarget.source, secondTarget.source);
        Assertions.assertSame(firstValue.source, secondTarget.source);
    }

    @Test
    void resolvesSetOrderAgainstResultColumnsNotTheLastProjection() {
        var context = createContext(new VoidProgressMonitor());
        String sql = "SELECT 1 AS left_key UNION SELECT 2 AS right_key ORDER BY left_key OFFSET 1 ROW";
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, model.getQueryModel());
        int orderKey = sql.lastIndexOf("left_key");
        var origin = Assertions.assertInstanceOf(
            SQLQuerySymbolOrigin.RowsDataRef.class, model.findLexicalContext(orderKey).symbolsOrigin());
        Assertions.assertNotNull(origin.getRowsDataContext().resolveColumn(context.getMonitor(), "LEFT_KEY"));
        Assertions.assertNull(origin.getRowsDataContext().resolveColumn(context.getMonitor(), "RIGHT_KEY"));
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void queryControlClausesDoNotInheritProjectionOrJoinScopes() {
        String select = "SELECT t.id FROM (SELECT 1 AS id) t JOIN (SELECT 1 AS id) u ON t.id = u.id ";
        for (String suffix : List.of("FOR UPDATE OF unbound.target WAIT 2 NOWAIT", "WITH RR", "OPTIMIZE FOR 5 ROWS")) {
            String sql = select + suffix;
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            Assertions.assertInstanceOf(SQLQueryRowsProjectionModel.class, model.getQueryModel(), sql);
            Assertions.assertNotNull(model.findLexicalContext(select.indexOf("t.id =") + 2).symbolsOrigin(), sql);
            for (int position = select.length(); position <= sql.length() + 1; position++) {
                var lexicalContext = model.findLexicalContext(position);
                Assertions.assertNull(lexicalContext.lexicalItem(), sql);
                Assertions.assertNull(lexicalContext.symbolsOrigin(), sql);
            }
            Assertions.assertTrue(model.getAllSymbols().stream().noneMatch(symbol -> symbol.getInterval().a >= select.length()), sql);
            Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
        }
    }

    @Test
    void queryLockDoesNotHideTheFollowingOrderScope() {
        String projection = "SELECT t.id FROM (SELECT 1 AS id) t JOIN (SELECT 1 AS id) u ON t.id = u.id FOR SHARE ORDER BY ";
        for (String sql : List.of(
            projection + "t.id WITH UR",
            "SELECT 0 AS result_id UNION " + projection + "result_id WITH UR"
        )) {
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            int orderColumn = sql.indexOf("ORDER BY ") + "ORDER BY ".length();
            if (sql.contains("UNION")) {
                Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, model.getQueryModel(), sql);
                var origin = Assertions.assertInstanceOf(
                    SQLQuerySymbolOrigin.RowsDataRef.class, model.findLexicalContext(orderColumn).symbolsOrigin(), sql);
                Assertions.assertNotNull(origin.getRowsDataContext().resolveColumn(context.getMonitor(), "RESULT_ID"), sql);
                Assertions.assertNull(origin.getRowsDataContext().resolveColumn(context.getMonitor(), "ID"), sql);
            } else {
                var reference = Assertions.assertInstanceOf(
                    SQLQueryValueReferenceExpression.class, model.findNodeContaining(orderColumn + 2), sql);
                Assertions.assertNotNull(reference.getColumnIfTrivialExpression(), sql);
            }
            Assertions.assertNull(model.findLexicalContext(sql.indexOf("SHARE") + 1).symbolsOrigin(), sql);
            Assertions.assertNull(model.findLexicalContext(sql.lastIndexOf("WITH UR") + 1).symbolsOrigin(), sql);
            Assertions.assertNull(model.findLexicalContext(sql.length() + 1).symbolsOrigin(), sql);
            Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
        }
    }

    @Test
    void recognizesMinusWithTheSamePositionalResultAsExcept() {
        for (var kind : List.of(SQLQueryRowsSetCorrespondingOperationKind.EXCEPT, SQLQueryRowsSetCorrespondingOperationKind.MINUS)) {
            var context = createContext(new VoidProgressMonitor());
            String sql = "SELECT 4 - 1 AS LEFT_KEY " + kind + " SELECT 2 AS RIGHT_KEY ORDER BY LEFT_KEY";
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            var tail = Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, model.getQueryModel(), sql);
            var set = Assertions.assertInstanceOf(SQLQueryRowsSetCorrespondingOperationModel.class, tail.getResultQuery(), sql);
            Assertions.assertEquals(kind, set.getKind(), sql);
            Assertions.assertSame(set.getLeft().getRowsDataContext(), set.getRowsDataContext(), sql);
            Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
        }
    }

    @Test
    void correspondingProjectsCommonColumnsInLeftOperandOrder() {
        var context = createContext(new VoidProgressMonitor());
        String sql = "SELECT 1 AS ITEM_ID, 'a' AS LABEL, 9 AS LEFT_ONLY INTERSECT CORRESPONDING "
            + "SELECT 'b' AS LABEL, 4 AS RIGHT_ONLY, 2 AS ITEM_ID";
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var set = Assertions.assertInstanceOf(SQLQueryRowsSetCorrespondingOperationModel.class, model.getQueryModel());
        Assertions.assertEquals(SQLQueryRowsSetCorrespondingOperationKind.INTERSECT, set.getKind());
        var columns = set.getRowsDataContext().getColumnsList();
        Assertions.assertEquals(List.of("ITEM_ID", "LABEL"), columns.stream().map(c -> c.symbol.getName()).toList());
        Assertions.assertEquals(List.of(DBPDataKind.NUMERIC, DBPDataKind.STRING),
            columns.stream().map(c -> c.type.getDataKind()).toList());
    }

    @Test
    void byNameMakesRightOnlyColumnsVisibleToSetOrderBy() {
        var context = createContext(new VoidProgressMonitor());
        String sql = "SELECT 1 AS ITEM_ID, 'a' AS LABEL UNION ALL BY NAME "
            + "SELECT 'b' AS LABEL, 2 AS ITEM_ID, 3 AS RIGHT_ONLY ORDER BY RIGHT_ONLY";
        var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        var tail = Assertions.assertInstanceOf(SQLQueryRowsResultTailModel.class, model.getQueryModel());
        var columns = tail.getRowsDataContext().getColumnsList();
        Assertions.assertEquals(List.of("ITEM_ID", "LABEL", "RIGHT_ONLY"), columns.stream().map(c -> c.symbol.getName()).toList());
        Assertions.assertEquals(List.of(DBPDataKind.NUMERIC, DBPDataKind.STRING, DBPDataKind.NUMERIC),
            columns.stream().map(c -> c.type.getDataKind()).toList());
        var order = Assertions.assertInstanceOf(SQLQueryValueReferenceExpression.class,
            model.findNodeContaining(sql.lastIndexOf("RIGHT_ONLY")));
        Assertions.assertSame(columns.getLast(), order.getColumnIfTrivialExpression());
        Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
    }

    @Test
    void explicitSetMatchingListsBindAndControlResultOrder() {
        for (String clause : List.of("CORRESPONDING BY ALL", "strict CORRESPONDING DISTINCT BY", "BY NAME MATCHING")) {
            var context = createContext(new VoidProgressMonitor());
            String sql = "SELECT 1 AS ITEM_ID, 'a' AS LABEL, 2 AS EXTRA UNION " + clause
                + " (LABEL, ITEM_ID) SELECT 3 AS EXTRA, 4 AS ITEM_ID, 'b' AS LABEL";
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            var set = Assertions.assertInstanceOf(SQLQueryRowsSetCorrespondingOperationModel.class, model.getQueryModel(), sql);
            var columns = set.getRowsDataContext().getColumnsList();
            Assertions.assertEquals(List.of("LABEL", "ITEM_ID"), columns.stream().map(c -> c.symbol.getName()).toList(), sql);
            Assertions.assertEquals(List.of(0, 1), columns.stream().map(c -> c.index).toList(), sql);
            int labelOffset = sql.indexOf("(LABEL") + 1;
            var label = model.getAllSymbols().stream().filter(entry -> entry.getInterval().a == labelOffset).findFirst().orElseThrow();
            Assertions.assertNotNull(label.getDefinition(), sql);
            Assertions.assertSame(columns.getFirst().symbol.getDefinition(), label.getDefinition(), sql);
            Assertions.assertInstanceOf(SQLQuerySymbolOrigin.ColumnNameFromRowsData.class, label.getOrigin(), sql);
            Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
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
    void bindsApplyRightSourcesLaterally() {
        for (String mode : List.of("CROSS", "OUTER")) {
            String sql = "SELECT a.value_id FROM (SELECT 1 AS id) s " + mode + " APPLY (SELECT s.id AS value_id) a";
            var context = createContext(new VoidProgressMonitor());
            var model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model, sql);
            var input = assertColumnBinding(model, sql, "s.id AS");
            var inputSource = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, input.source, sql);
            Assertions.assertEquals("s", inputSource.getAlias().getRawName(), sql);
            var output = assertColumnBinding(model, sql, "a.value_id");
            var outputSource = Assertions.assertInstanceOf(SQLQueryRowsCorrelatedSourceModel.class, output.source, sql);
            Assertions.assertEquals("a", outputSource.getAlias().getRawName(), sql);
            Assertions.assertTrue(context.getProblems().isEmpty(), context.getProblems().toString());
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
    void collectsCountNameWithAnInCallFilter() {
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "SELECT COUNT(* WHERE id > 0) FROM stock");
        Assertions.assertNotNull(model);
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getRawName().equals("COUNT")));
    }

    @Test
    void collectsNamesOfSpecializedCastTypes() {
        var context = createContext(new VoidProgressMonitor());
        var model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT CAST(NULL AS XML(DOCUMENT dbo.catalog)),
                   CAST(NULL AS VARCHAR2(10 CHAR)),
                   CAST(NULL AS BLOB(2M))
            """);
        Assertions.assertNotNull(model);
        for (String name : List.of("XML", "VARCHAR2", "BLOB")) {
            Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getRawName().equals(name)), name);
        }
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
    void bindsCreateTableConstraintColumnsWithKeyDirectionsAndAnIndexName() {
        String sql = """
            CREATE TABLE readings (sample_no INT, station_code INT,
                PRIMARY KEY (station_code DESC, sample_no ASC),
                CONSTRAINT station_fk FOREIGN KEY station_idx (station_code) REFERENCES stations (code))
            """;
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()), sql);
        Assertions.assertNotNull(model);
        var table = Assertions.assertInstanceOf(SQLQueryTableCreateModel.class, model.getQueryModel());
        Assertions.assertEquals(2, table.getConstraints().size());
        var foreignKey = table.getConstraints().getLast();
        Assertions.assertNotNull(foreignKey.getConstraintName());
        Assertions.assertEquals("station_fk", foreignKey.getConstraintName().parts.getFirst().getRawName());
        Assertions.assertNotNull(foreignKey.getReferencedTable());
        Assertions.assertEquals("stations", foreignKey.getReferencedTable().getName().parts.getFirst().getRawName());

        var columns = table.getColumns();
        for (String span : List.of("station_code DESC", "sample_no ASC", "station_code) REFERENCES")) {
            var entry = model.getAllSymbols().stream().filter(symbol -> symbol.getInterval().a == sql.indexOf(span))
                .findFirst().orElseThrow();
            var declaration = span.startsWith("sample_no") ? columns.getFirst() : columns.getLast();
            var definition = declaration.getColumnName().getDefinition();
            Assertions.assertNotNull(definition, span);
            Assertions.assertSame(definition, entry.getDefinition(), span);
        }
        Assertions.assertTrue(model.getAllSymbols().stream().noneMatch(entry -> entry.getRawName().equals("station_idx")));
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
        "WITH RECURSIVE hierarchy (id) AS (" +
            "SELECT id FROM test_table UNION ALL " +
            "SELECT child.id FROM test_table child JOIN hierarchy parent ON child.parent_id = parent.id" +
            ") SELECT id FROM hierarchy";

    private static final String STMT_LARGE_RECURSIVE_CTE =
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
    public void largeRecursiveCteRecognizesAndDoesNotReturnPartialModelOnCancellation() {
        String sql = STMT_LARGE_RECURSIVE_CTE;
        var monitor = new CountingProgressMonitor(Integer.MAX_VALUE);
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(monitor), sql);
        Assertions.assertNotNull(model, sql);
        Assertions.assertInstanceOf(SQLQueryRowsSourceModel.class, model.getQueryModel(), sql);

        // The small recursive fixture checks every checkpoint; keep early, middle, and late coverage here.
        int checks = monitor.getCheckCount();
        Assertions.assertTrue(checks >= 3, sql);
        assertCancelledAtCheckpoint(sql, 0);
        assertCancelledAtCheckpoint(sql, checks / 2);
        assertCancelledAtCheckpoint(sql, checks - 1);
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
    public void createViewCancellationDoesNotReturnPartialModel() {
        assertCancellationAtEveryCheckpoint(STMT_CREATE_VIEW);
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
    void modelsConstraintTriggerTargetAndExecution() {
        var model = SQLQueryModelRecognizer.recognizeQuery(createContext(new VoidProgressMonitor()),
            "CREATE CONSTRAINT TRIGGER enforce_stock AFTER INSERT ON inventory.stock "
                + "FOR EACH ROW EXECUTE FUNCTION inventory.check_stock()");
        Assertions.assertNotNull(model);
        var trigger = Assertions.assertInstanceOf(SQLQueryTriggerCreateModel.class, model.getQueryModel());
        Assertions.assertNotNull(trigger.getTable());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getRawName().equals("check_stock")));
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
            assertCancelledAtCheckpoint(sql, cancellationPoint);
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

    private static void assertCancelledAtCheckpoint(@NotNull String sql, int cancellationPoint) {
        Assertions.assertNull(
            SQLQueryModelRecognizer.recognizeQuery(createContext(new CountingProgressMonitor(cancellationPoint)), sql),
            sql + " returned a model when cancelled at checkpoint " + cancellationPoint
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
