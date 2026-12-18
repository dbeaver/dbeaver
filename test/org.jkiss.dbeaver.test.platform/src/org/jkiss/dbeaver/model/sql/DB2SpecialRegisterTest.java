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
import org.jkiss.dbeaver.ext.db2.DB2SQLDialect;
import org.jkiss.dbeaver.ext.db2.editors.DB2ObjectType;
import org.jkiss.dbeaver.ext.db2.manager.DB2VariableManager;
import org.jkiss.dbeaver.ext.db2.model.DB2DataSource;
import org.jkiss.dbeaver.ext.db2.model.DB2DataType;
import org.jkiss.dbeaver.ext.db2.model.DB2ExecutionContext;
import org.jkiss.dbeaver.ext.db2.model.DB2Schema;
import org.jkiss.dbeaver.ext.db2.model.DB2Variable;
import org.jkiss.dbeaver.ext.db2.model.module.DB2Module;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.data.DBDPseudoAttribute;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolByDbObjectDefinition;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultPseudoColumn;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFunctionExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueKnownValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueReferenceExpression;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.DBSTypeDescriptor;
import org.jkiss.dbeaver.model.struct.DBSTypedObjectEx2;
import org.jkiss.dbeaver.model.struct.cache.SimpleObjectCache;
import org.jkiss.dbeaver.model.struct.rdb.DBSSequence;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class DB2SpecialRegisterTest extends DBeaverUnitTest {
    @Test
    void sharesTheGlobalDefinitionWithAndWithoutDatabaseMetadata() throws DBException {
        String sql = "SELECT CURRENT_TIMESTAMP, CURRENT_TIMESTAMP(3)";
        SQLDialect dialect = db2Dialect();
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        SQLQueryRecognitionContext dummyContext = new SQLQueryRecognitionContext(
            new VoidProgressMonitor(), null, false, false, syntaxManager, dialect);

        for (SQLQueryRecognitionContext context : List.of(recognitionContext(), dummyContext)) {
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
            Assertions.assertNotNull(model);
            Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
            List<SQLQueryResultPseudoColumn> definitions = model.getAllSymbols().stream()
                .filter(symbol -> symbol.getRawName().equals("CURRENT_TIMESTAMP"))
                .map(symbol -> Assertions.assertInstanceOf(SQLQueryResultPseudoColumn.class, symbol.getDefinition()))
                .toList();
            Assertions.assertEquals(2, definitions.size());
            Assertions.assertSame(definitions.getFirst(), definitions.getLast());
            SQLQueryValueKnownValueExpression expression = Assertions.assertInstanceOf(SQLQueryValueKnownValueExpression.class,
                model.findNodeContaining(sql.lastIndexOf("CURRENT_TIMESTAMP") + 1));
            Assertions.assertEquals(DBPDataKind.DATETIME, expression.getValueType().getDataKind());
        }
    }

    @Test
    void providesDescriptionsForAllRegisterSpellings() throws DBException {
        SQLDialectFeatures features = db2Dialect().getDialectFeatures();
        for (SQLDialectFeatures.GlobalVariableInfo variable : features.getGlobalVariables()) {
            String text = variable.description();
            Assertions.assertNotNull(text, variable.name());
            Assertions.assertFalse(text.isBlank() || text.startsWith("NLS missing message:"), variable.name());
        }
        Map<String, String> descriptions = Arrays.stream(features.getGlobalVariables())
            .collect(Collectors.toMap(SQLDialectFeatures.GlobalVariableInfo::name, SQLDialectFeatures.GlobalVariableInfo::description));
        Assertions.assertNotNull(descriptions.get("CURRENT TIMESTAMP"));
        Assertions.assertEquals(descriptions.get("CURRENT TIMESTAMP"), descriptions.get("CURRENT_TIMESTAMP"));
        Assertions.assertNotNull(descriptions.get("CLIENT ACCTNG"));
        Assertions.assertEquals(descriptions.get("CLIENT ACCTNG"), descriptions.get("CURRENT CLIENT_ACCTNG"));
    }

    @Test
    void recognizesBareSpecialRegistersAsGlobalPseudocolumns() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT CURRENT_DATE, CURRENT_TIME, CURRENT_TIMESTAMP, CURRENT_TIMEZONE,
                   CURRENT_PATH, CURRENT_SCHEMA, CURRENT_SERVER, LOCALTIMESTAMP, SYSDATE
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        Map<String, DBPDataKind> expected = Map.of(
            "CURRENT_DATE", DBPDataKind.DATETIME,
            "CURRENT_TIME", DBPDataKind.DATETIME,
            "CURRENT_TIMESTAMP", DBPDataKind.DATETIME,
            "CURRENT_TIMEZONE", DBPDataKind.NUMERIC,
            "CURRENT_PATH", DBPDataKind.STRING,
            "CURRENT_SCHEMA", DBPDataKind.STRING,
            "CURRENT_SERVER", DBPDataKind.STRING,
            "LOCALTIMESTAMP", DBPDataKind.DATETIME,
            "SYSDATE", DBPDataKind.DATETIME
        );
        List<SQLQuerySymbolEntry> definitions = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn)
            .toList();
        Assertions.assertEquals(expected.size(), definitions.size());
        for (SQLQuerySymbolEntry symbol : definitions) {
            SQLQueryResultPseudoColumn definition = (SQLQueryResultPseudoColumn) symbol.getDefinition();
            Assertions.assertEquals(DBDPseudoAttribute.PropagationPolicy.GLOBAL_VARIABLE, definition.propagationPolicy);
            Assertions.assertEquals(expected.get(definition.symbol.getName()), definition.type.getDataKind());
        }
    }

    @Test
    void recognizesBareRegistersAfterDriverInitializationWithoutCapturingIdentifiers() throws DBException, SQLException {
        DB2SQLDialect dialect = new DB2SQLDialect();
        JDBCDatabaseMetaData metadata = Mockito.mock(JDBCDatabaseMetaData.class);
        Mockito.when(metadata.getIdentifierQuoteString()).thenReturn("\"");
        Mockito.when(metadata.storesUpperCaseIdentifiers()).thenReturn(true);
        dialect.initDriverSettings(null, null, metadata);
        Assertions.assertEquals("\"CURRENT_SERVER\"", SQLUtils.identifierToCanonicalForm(dialect, "current_server", false, false));

        SQLQueryRecognitionContext context = recognitionContext(dialect);
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            WITH dummy ("CURRENT_SERVER", COL) AS (SELECT 'column', 1)
            SELECT current_server, CuRrEnT_TiMeZoNe, "CURRENT_SERVER", CURRENT_SERVER.COL
            FROM dummy AS CURRENT_SERVER
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        Map<String, DBPDataKind> globals = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn)
            .collect(Collectors.toMap(SQLQuerySymbolEntry::getRawName,
                symbol -> ((SQLQueryResultPseudoColumn) symbol.getDefinition()).type.getDataKind()));
        Assertions.assertEquals(Map.of("current_server", DBPDataKind.STRING, "CuRrEnT_TiMeZoNe", DBPDataKind.NUMERIC), globals);
    }

    @Test
    void recognizesCatalogVariablesBySchemaAndExactName() throws DBException, SQLException {
        DB2SQLDialect dialect = new DB2SQLDialect();
        JDBCDatabaseMetaData metadata = Mockito.mock(JDBCDatabaseMetaData.class);
        Mockito.when(metadata.getIdentifierQuoteString()).thenReturn("\"");
        Mockito.when(metadata.storesUpperCaseIdentifiers()).thenReturn(true);
        Mockito.when(metadata.storesMixedCaseQuotedIdentifiers()).thenReturn(true);
        dialect.initDriverSettings(null, null, metadata);

        DB2DataSource dataSource = Mockito.mock(DB2DataSource.class);
        Mockito.when(dataSource.getDataSource()).thenReturn(dataSource);
        Mockito.when(dataSource.isAtLeastV9_5()).thenReturn(true);
        Mockito.when(dataSource.isAtLeastV9_7()).thenReturn(true);
        Mockito.when(dataSource.getName()).thenReturn("TEST_DB");
        DBPDataSourceContainer container = catalogTestContainer();
        Mockito.when(dataSource.getContainer()).thenReturn(container);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        DB2Schema sysibm = new DB2Schema(dataSource, "SYSIBM");
        DB2Schema app = new DB2Schema(dataSource, "APP");
        DB2Schema types = Mockito.spy(new DB2Schema(dataSource, "TYPES"));
        SimpleObjectCache<DB2DataSource, DB2Schema> schemaCache = new SimpleObjectCache<>();
        schemaCache.setCache(List.of(sysibm, app, types));
        Mockito.when(dataSource.getSchemaCache()).thenReturn(schemaCache);
        Mockito.when(dataSource.getChild(Mockito.any(), Mockito.eq("SYSIBM"))).thenReturn(sysibm);
        Mockito.when(dataSource.getChild(Mockito.any(), Mockito.eq("APP"))).thenReturn(app);
        DB2DataType varchar = Mockito.mock(DB2DataType.class);
        Mockito.when(varchar.getName()).thenReturn("VARCHAR");
        Mockito.when(varchar.getTypeName()).thenReturn("VARCHAR");
        Mockito.when(varchar.getDataKind()).thenReturn(DBPDataKind.STRING);
        SimpleObjectCache<DB2DataSource, DB2DataType> dataTypeCache = new SimpleObjectCache<>();
        dataTypeCache.setCache(List.of(varchar));
        Mockito.when(dataSource.getDataTypeCache()).thenReturn(dataTypeCache);
        DB2DataType codeType = Mockito.mock(DB2DataType.class);
        Mockito.when(codeType.getName()).thenReturn("CODE");
        Mockito.when(codeType.getTypeName()).thenReturn("CODE");
        Mockito.when(codeType.getDataKind()).thenReturn(DBPDataKind.NUMERIC);
        types.getUdtCache().setCache(List.of(codeType));

        DB2Variable ipAddress = catalogVariable(sysibm, "CLIENT_IPADDR", "SYSIBM", "VARCHAR");
        DB2Variable activeVariable = catalogVariable(app, "CLIENT_IPADDR", "SYSIBM", "VARCHAR");
        DB2Variable quotedVariable = catalogVariable(app, "MixedCase", "SYSIBM", "VARCHAR");
        DB2Variable typedVariable = catalogVariable(app, "CODE_VAR", "TYPES", "CODE");
        DB2Variable unknownVariable = catalogVariable(app, "UNKNOWN_VAR", "TYPES", "UNKNOWN_TYPE");

        ResultSet moduleRow = Mockito.mock(ResultSet.class);
        Mockito.when(moduleRow.getString("MODULENAME")).thenReturn("Settings");
        DB2Module module = new DB2Module(app, moduleRow);
        DB2Variable moduleVariable = new DB2Variable(module, catalogVariableRow("MixedCase", "TYPES", "CODE"));
        app.getModuleCache().setCache(List.of(module));
        module.getVariableCache().setCache(List.of(moduleVariable));

        // Synthetic composite for the shared analyzer; Db2 does not expose row fields through DB2DataType.
        DB2Variable compositeVariable = Mockito.mock(DB2Variable.class, Mockito.withSettings().extraInterfaces(DBSTypedObjectEx2.class));
        Mockito.when(compositeVariable.getName()).thenReturn("RECORD_VAR");
        Mockito.when(compositeVariable.getSchema()).thenReturn(app);
        Mockito.when(compositeVariable.getParentObject()).thenReturn(app);
        Mockito.when(compositeVariable.getDataSource()).thenReturn(dataSource);
        DBSTypeDescriptor composite = Mockito.mock(DBSTypeDescriptor.class);
        Mockito.when(composite.getKind()).thenReturn(DBSTypeDescriptor.Kind.COMPOSITE);
        Mockito.when(composite.getTypeName()).thenReturn("RECORD_TYPE");
        DBSTypeDescriptor member = Mockito.mock(DBSTypeDescriptor.class);
        Mockito.when(member.getKind()).thenReturn(DBSTypeDescriptor.Kind.SIMPLE);
        Mockito.when(member.getTypeName()).thenReturn("VARCHAR");
        Mockito.when(member.getDataKind()).thenReturn(DBPDataKind.STRING);
        Mockito.when(composite.findCompositeMember(Mockito.any(), Mockito.eq("FIELD_NAME"))).thenReturn(member);
        Mockito.when(((DBSTypedObjectEx2) compositeVariable).getTypeDescriptor(Mockito.any())).thenReturn(composite);
        sysibm.getVariableCache().setCache(List.of(ipAddress));
        app.getVariableCache().setCache(List.of(activeVariable, quotedVariable, typedVariable, unknownVariable, compositeVariable));

        VoidProgressMonitor monitor = new VoidProgressMonitor() {
            @Override
            public boolean isForceCacheUsage() {
                return true;
            }
        };
        Assertions.assertEquals(
            List.of(activeVariable, quotedVariable, typedVariable, unknownVariable, compositeVariable, module), app.getChildren(monitor));
        Assertions.assertEquals(List.of(moduleVariable), module.getChildren(monitor));
        Assertions.assertNull(app.getVariable(monitor, "MIXEDCASE"));
        Assertions.assertSame(varchar, ipAddress.getDataType());
        Assertions.assertSame(codeType, typedVariable.getDataType());
        Assertions.assertNull(unknownVariable.getDataType());

        DB2ExecutionContext execution = Mockito.mock(DB2ExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(dataSource);
        Mockito.when(execution.getContextDefaults()).thenReturn(execution);
        Mockito.when(execution.getDefaultSchema()).thenReturn(app);
        Map<String, DB2Variable> expected = Map.of(
            "SYSIBM.CLIENT_IPADDR", ipAddress,
            "client_ipaddr", activeVariable,
            "APP.\"MixedCase\"", quotedVariable,
            "APP.\"Settings\".\"MixedCase\"", moduleVariable,
            "APP.CODE_VAR", typedVariable,
            "APP.UNKNOWN_VAR", unknownVariable
        );
        for (Map.Entry<String, DB2Variable> entry : expected.entrySet()) {
            SQLQueryRecognitionContext context = recognitionContext(dialect, execution);
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, "SELECT " + entry.getKey());
            Assertions.assertNotNull(model);
            Assertions.assertTrue(context.getProblems().isEmpty(), () -> entry.getKey() + ": " + context.getProblems());
            SQLQueryValueReferenceExpression expression = Assertions.assertInstanceOf(
                SQLQueryValueReferenceExpression.class, model.findNodeContaining("SELECT ".length() + 1));
            DB2DataType dataType = entry.getValue().getDataType();
            Assertions.assertEquals(
                dataType == null ? DBPDataKind.UNKNOWN : dataType.getDataKind(), expression.getValueType().getDataKind());
            SQLQuerySymbolByDbObjectDefinition definition = Assertions.assertInstanceOf(
                SQLQuerySymbolByDbObjectDefinition.class, expression.getColumnName().getDefinition());
            Assertions.assertSame(entry.getValue(), definition.getDbObject());
            if (dataType != null) {
                SQLQuerySymbolByDbObjectDefinition declarator = Assertions.assertInstanceOf(
                    SQLQuerySymbolByDbObjectDefinition.class, expression.getValueType().getDeclaratorDefinition());
                Assertions.assertSame(dataType, declarator.getDbObject());
            }
        }

        SQLQueryRecognitionContext context = recognitionContext(dialect, execution);
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, "SELECT APP.RECORD_VAR.FIELD_NAME");
        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        SQLQueryValueReferenceExpression expression = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining("SELECT ".length() + 1));
        Assertions.assertEquals(DBPDataKind.STRING, expression.getValueType().getDataKind());

        model = SQLQueryModelRecognizer.recognizeQuery(recognitionContext(dialect, execution), "SELECT APP.RECORD_VAR.");
        Assertions.assertNotNull(model);
        expression = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining("SELECT ".length() + 1));
        Assertions.assertNotNull(expression.getName().endingPeriodNode);
        Assertions.assertInstanceOf(SQLQuerySymbolOrigin.MemberOfType.class, expression.getName().endingPeriodNode.getOrigin());

        model = SQLQueryModelRecognizer.recognizeQuery(
            recognitionContext(dialect, execution), "SELECT APP.RECORD_VAR.FIELD_NAME.");
        Assertions.assertNotNull(model);
        expression = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining("SELECT ".length() + 1));
        Assertions.assertNotNull(expression.getName().endingPeriodNode);
        SQLQuerySymbolOrigin.MemberOfType memberOrigin = Assertions.assertInstanceOf(
            SQLQuerySymbolOrigin.MemberOfType.class, expression.getName().endingPeriodNode.getOrigin());
        Assertions.assertEquals(DBPDataKind.STRING, memberOrigin.getType().getDataKind());

        Mockito.when(dataSource.getSchema(Mockito.any(), Mockito.eq("TYPES"))).thenReturn(types);
        DB2DataType lateType = Mockito.mock(DB2DataType.class);
        Mockito.when(lateType.getName()).thenReturn("UNKNOWN_TYPE");
        Mockito.doReturn(lateType).when(types).getUDT(Mockito.any(), Mockito.eq("UNKNOWN_TYPE"));

        VoidProgressMonitor metadataMonitor = new VoidProgressMonitor();
        Assertions.assertSame(unknownVariable, app.getVariable(metadataMonitor, "UNKNOWN_VAR"));
        Assertions.assertNull(unknownVariable.getDataType());
        Mockito.when(container.isExtraMetadataReadEnabled()).thenReturn(true);
        Assertions.assertSame(unknownVariable, app.getVariable(monitor, "UNKNOWN_VAR"));
        Assertions.assertNull(unknownVariable.getDataType());
        Assertions.assertSame(unknownVariable, app.getVariable(metadataMonitor, "UNKNOWN_VAR"));
        Assertions.assertSame(lateType, unknownVariable.getDataType());
        Assertions.assertSame(unknownVariable, app.getVariable(metadataMonitor, "UNKNOWN_VAR"));
        Mockito.verify(types).getUDT(Mockito.any(), Mockito.eq("UNKNOWN_TYPE"));

        Assertions.assertSame(activeVariable, DB2ObjectType.VARIABLE.findObject(monitor, app, "CLIENT_IPADDR"));
        Assertions.assertSame(ipAddress, DB2ObjectType.VARIABLE.findObject(monitor, sysibm, "CLIENT_IPADDR"));
        DB2VariableManager manager = new DB2VariableManager();
        Assertions.assertSame(app, quotedVariable.getParentObject());
        Assertions.assertNull(quotedVariable.getModule());
        Assertions.assertSame(module, moduleVariable.getModule());
        Assertions.assertSame(app, moduleVariable.getSchema());
        Assertions.assertSame(module.getVariableCache(), manager.getObjectsCache(moduleVariable));
        Assertions.assertSame(app.getVariableCache(), manager.getObjectsCache(quotedVariable));
        Assertions.assertEquals("DROP VARIABLE APP.\"MixedCase\" RESTRICT", manager.buildDropStatement(quotedVariable));
        Assertions.assertEquals("ALTER MODULE APP.\"Settings\" DROP VARIABLE \"MixedCase\"", manager.buildDropStatement(moduleVariable));
        app.refreshObject(monitor);
        Assertions.assertNull(app.getVariable(monitor, "CLIENT_IPADDR"));
        Assertions.assertSame(ipAddress, sysibm.getVariable(monitor, "CLIENT_IPADDR"));
    }

    @Test
    void assignsTypedColumnOriginToTrailingDot() throws DBException {
        String sql = "WITH dummy (col) AS (SELECT 1) SELECT col. FROM dummy";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(recognitionContext(), sql);
        Assertions.assertNotNull(model);
        SQLQueryValueReferenceExpression expression = Assertions.assertInstanceOf(
            SQLQueryValueReferenceExpression.class, model.findNodeContaining(sql.indexOf("col.") + 1));
        Assertions.assertNotNull(expression.getName().endingPeriodNode);
        SQLQuerySymbolOrigin.MemberOfType memberOrigin = Assertions.assertInstanceOf(
            SQLQuerySymbolOrigin.MemberOfType.class, expression.getName().endingPeriodNode.getOrigin());
        Assertions.assertEquals(DBPDataKind.NUMERIC, memberOrigin.getType().getDataKind());
    }

    @Test
    void stillRequiresAPseudoattributeForSequences() throws DBException {
        SQLDialect dialect = db2Dialect();
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBSObjectContainer.class));
        DBPDataSourceContainer container = catalogTestContainer();
        Mockito.when(dataSource.getContainer()).thenReturn(container);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        DBSSequence sequence = Mockito.mock(DBSSequence.class);
        Mockito.when(((DBSObjectContainer) dataSource).getChild(Mockito.any(), Mockito.eq("TEST_SEQ"))).thenReturn(sequence);
        DBCExecutionContext execution = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(dataSource);

        SQLQueryRecognitionContext context = recognitionContext(dialect, execution);
        Assertions.assertNotNull(SQLQueryModelRecognizer.recognizeQuery(context, "SELECT TEST_SEQ"));
        Assertions.assertEquals(
            List.of("Incomplete sequence reference, pseudoattribute required"),
            context.getProblems().stream().map(problem -> problem.getMessage()).toList()
        );
    }

    @NotNull
    private static DBPDataSourceContainer catalogTestContainer() {
        DBPPreferenceStore preferences = DBWorkbench.getPlatform().getPreferenceStore();
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(container.getPreferenceStore()).thenReturn(preferences);
        return container;
    }

    @NotNull
    private static DB2Variable catalogVariable(
        @NotNull DB2Schema schema,
        @NotNull String name,
        @NotNull String typeSchema,
        @NotNull String typeName
    ) throws SQLException
    {
        return new DB2Variable(schema, catalogVariableRow(name, typeSchema, typeName));
    }

    @NotNull
    private static ResultSet catalogVariableRow(@NotNull String name, @NotNull String typeSchema, @NotNull String typeName) throws SQLException
    {
        ResultSet row = Mockito.mock(ResultSet.class);
        Mockito.when(row.getString("VARNAME")).thenReturn(name);
        Mockito.when(row.getString("TYPESCHEMA")).thenReturn(typeSchema);
        Mockito.when(row.getString("TYPENAME")).thenReturn(typeName);
        return row;
    }

    @Test
    void recognizesMultiwordRegistersAndKeepsPrecisionAndAliasesOutsideTheName() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT DATE(current /* comment */ timestamp(3)) AS ts,
                   CURRENT TIMESTAMP AS default_precision,
                   CURRENT_TIMESTAMP(12) AS max_precision,
                   LOCALTIMESTAMP(0) AS min_precision,
                   CURRENT LOCK TIMEOUT + 1 AS timeout,
                   CURRENT MAINTAINED TABLE TYPES FOR OPTIMIZATION AS table_types,
                   CLIENT ACCTNG AS accounting,
                   CURRENT TEMPORAL SYSTEM_TIME AS temporal
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        List<SQLQuerySymbolEntry> registers = model.getAllSymbols().stream()
            .filter(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn)
            .toList();
        Assertions.assertEquals(8, registers.size());
        Assertions.assertTrue(registers.stream().anyMatch(symbol ->
            symbol.getName().equals("CURRENT TIMESTAMP") && symbol.getRawName().equals("current /* comment */ timestamp")));
        Assertions.assertTrue(registers.stream().anyMatch(symbol ->
            symbol.getName().equals("CLIENT ACCTNG") && symbol.getRawName().equals("CLIENT ACCTNG")));
    }

    @Test
    void recognizesReservedWordsInsideRegisterWithoutConsumingGroupBy() throws DBException {
        String register = "CURRENT DEFAULT TRANSFORM GROUP";
        String sql = "SELECT " + register + ", 1 FROM SYSIBM.SYSDUMMY1 GROUP BY IBMREQD";
        SQLDialect dialect = db2Dialect();
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        SQLQueryRecognitionContext context = new SQLQueryRecognitionContext(
            new VoidProgressMonitor(), null, false, false, syntaxManager, dialect);

        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);
        Assertions.assertNotNull(model);
        Assertions.assertTrue(context.getProblems().isEmpty(), () -> context.getProblems().toString());
        SQLQueryValueKnownValueExpression expression = Assertions.assertInstanceOf(
            SQLQueryValueKnownValueExpression.class, model.findNodeContaining(sql.indexOf(register) + 1));
        Assertions.assertEquals(DBPDataKind.STRING, expression.getValueType().getDataKind());
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol ->
            symbol.getName().equals(register) && symbol.getRawName().equals(register)));
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol -> symbol.getName().equals("IBMREQD")));
    }

    @Test
    void requiresAnIntegerWhenTimestampPrecisionParenthesesArePresent() throws DBException {
        for (String register : List.of("CURRENT TIMESTAMP", "CURRENT_TIMESTAMP", "LOCALTIMESTAMP")) {
            SQLQueryRecognitionContext context = recognitionContext();
            SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(
                context, "SELECT " + register + "(), " + register + ", " + register + "(3)");

            Assertions.assertNotNull(model, register);
            Assertions.assertEquals(
                List.of("Precision must be an unsigned integer literal"),
                context.getProblems().stream().map(problem -> problem.getMessage()).toList(),
                register
            );
            Assertions.assertEquals(3L, model.getAllSymbols().stream()
                .filter(symbol -> symbol.getRawName().equals(register))
                .filter(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn)
                .count(), register);
        }
    }

    @Test
    void rejectsNonLiteralAndOutOfRangePrecision() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, """
            SELECT DATE(CURRENT TIMESTAMP(1 + 2)), CURRENT_TIMESTAMP(13), LOCALTIMESTAMP(col)
            """);

        Assertions.assertNotNull(model);
        Assertions.assertEquals(3, context.getProblems().size(), () -> context.getProblems().toString());
    }

    @Test
    void reportsUnsupportedPrecisionAndRecoversFollowingExpressions() throws DBException {
        SQLQueryRecognitionContext context = recognitionContext();
        String sql = "SELECT CURRENT DATE(3), CURRENT_TIMESTAMP, DATE('2026-01-01')";
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(context, sql);

        Assertions.assertNotNull(model);
        Assertions.assertEquals(
            List.of("This special register does not accept a precision suffix"),
            context.getProblems().stream().map(problem -> problem.getMessage()).toList()
        );
        Assertions.assertTrue(model.getAllSymbols().stream().anyMatch(symbol ->
            symbol.getName().equals("CURRENT_TIMESTAMP") && symbol.getDefinition() instanceof SQLQueryResultPseudoColumn));
        Assertions.assertInstanceOf(SQLQueryValueFunctionExpression.class, model.findNodeContaining(sql.lastIndexOf("DATE(")));
    }

    @Test
    void doesNotMatchMisspelledOrQuotedWords() throws DBException {
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(recognitionContext(), """
            SELECT DATE(CURRENT TIMESTAMPx), DATE("CURRENT" TIMESTAMP)
            """);

        Assertions.assertNotNull(model);
        Assertions.assertTrue(model.getAllSymbols().stream()
            .noneMatch(symbol -> symbol.getDefinition() instanceof SQLQueryResultPseudoColumn));
    }

    @NotNull
    private static SQLQueryRecognitionContext recognitionContext() throws DBException {
        return recognitionContext(db2Dialect());
    }

    @NotNull
    private static SQLQueryRecognitionContext recognitionContext(@NotNull SQLDialect dialect) {
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class, Mockito.withSettings().extraInterfaces(DBSObjectContainer.class));
        Mockito.when(dataSource.getContainer()).thenReturn(Mockito.mock(DBPDataSourceContainer.class));
        Mockito.when(dataSource.getSQLDialect()).thenReturn(dialect);
        DBCExecutionContext execution = Mockito.mock(DBCExecutionContext.class);
        Mockito.when(execution.getDataSource()).thenReturn(dataSource);
        return recognitionContext(dialect, execution);
    }

    @NotNull
    private static SQLQueryRecognitionContext recognitionContext(@NotNull SQLDialect dialect, @NotNull DBCExecutionContext execution) {
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, DBWorkbench.getPlatform().getPreferenceStore());
        return new SQLQueryRecognitionContext(new VoidProgressMonitor(), execution, true, false, syntaxManager, dialect);
    }

    @NotNull
    private static SQLDialect db2Dialect() throws DBException {
        SQLDialectMetadata metadata = DBWorkbench.getPlatform().getSQLDialectRegistry().getDialect("db2_luw");
        Assertions.assertNotNull(metadata, "Db2 LUW dialect must be registered");
        return metadata.createInstance();
    }
}
