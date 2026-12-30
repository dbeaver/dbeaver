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
package org.jkiss.dbeaver.model.sql.semantics;


import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.data.DBDPseudoAttribute;
import org.jkiss.dbeaver.model.data.DBDPseudoAttributeContainer;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzer;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.dialect.LSMDialectRegistry;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ArraySubquerySemantics;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.parser.SQLIdentifierDetector;
import org.jkiss.dbeaver.model.sql.semantics.context.*;
import org.jkiss.dbeaver.model.sql.semantics.model.*;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryTableAlterModel;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryTableCreateModel;
import org.jkiss.dbeaver.model.sql.semantics.model.ddl.SQLQueryTableDropModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryCallModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryDeleteModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryDmlWithModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryInsertModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryMergeModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryUpdateModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.*;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsProjectionModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsTableDataModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQuerySelectionResultModel;
import org.jkiss.dbeaver.model.sql.semantics.model.programmaticals.SQLQueryProgrammaticalStatementModel;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.SQLQueryAuxiliaryStatementModel;
import org.jkiss.dbeaver.model.sql.semantics.model.statements.SQLQueryStatementModel;
import org.jkiss.dbeaver.model.stm.*;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Responsible for semantics model preparation based on the parsing result
 */
public class SQLQueryModelRecognizer {

    private static final Log log = Log.getLog(SQLQueryModelRecognizer.class);

    private final Set<SQLQuerySymbolEntry> symbolEntries = new HashSet<>();
    private final TreeMap<Integer, SQLQueryLexicalScopeItem> lexicalItems = new TreeMap<>();
    
    private final SQLQueryRecognitionContext recognitionContext;

    private final DBCExecutionContext executionContext;
    
    private final Set<String> reservedWords;

    private final SQLDialect dialect;
    
    private final LinkedList<SQLQueryLexicalScope> currentLexicalScopes = new LinkedList<>();

    private SQLQueryModelRecognizer(@NotNull SQLQueryRecognitionContext recognitionContext) {
        this.recognitionContext = recognitionContext;

        this.executionContext = recognitionContext.getExecutionContext();
        this.dialect = recognitionContext.getDialect();
        this.reservedWords = new HashSet<>(this.dialect.getReservedWords());
    }

    /**
     * Provides the semantic model for the provided text
     */
    @Nullable
    private SQLQueryModel recognizeQuery(
        @NotNull String text,
        @NotNull SQLQueryVariablesSubset variables,
        boolean forVariablesTracking
    ) {
        STMSource querySource = STMSource.fromString(text);
        LSMAnalyzer analyzer = LSMDialectRegistry.getInstance().getAnalyzerFactoryForDialect(this.dialect)
            .createAnalyzer(LSMAnalyzerParameters.forDialect(this.dialect, this.recognitionContext.getSyntaxManager()));
        STMTreeRuleNode tree = analyzer.parseSqlQueryTree(querySource, new STMSkippingErrorListener());

        if (this.recognitionContext.getMonitor().isCanceled()) {
            return null;
        }

        if (tree == null) {
            return null;
        }
        boolean hasVariableStatements = !tree.findChildrenOfName(STMKnownRuleNames.variableStatement).isEmpty();
        if (forVariablesTracking && !hasVariableStatements) {
            return null;
        }
        if (tree.start == tree.stop && !LSMInspections.prepareOffquerySyntaxInspection().predictedTokenIds()
            .contains(tree.start.getType())) {
            return new SQLQueryModel(tree, null, Collections.emptySet(), Collections.emptyList());
        }
        SQLQueryConnectionContext connectionContext = this.prepareConnectionContext(tree, variables);
        SQLQueryRowsSourceContext rootRowsContext = new SQLQueryRowsSourceContext(connectionContext);
        STMTreeNode queryBodyNode = tree.findFirstChildOfName(STMKnownRuleNames.sqlQueryBody);
        if (queryBodyNode == null && !hasVariableStatements) {
            return new SQLQueryModel(tree, null, Collections.emptySet(), Collections.emptyList());
        }
        SQLQueryModelContent contents = hasVariableStatements
            ? SQLQueryVariableStatementModel.recognize(this, tree, forVariablesTracking)
            : this.recognizeQueryBody(queryBodyNode);

        if (this.recognitionContext.getMonitor().isCanceled()) {
            return null;
        }

        if (contents != null) {
            SQLQueryModel model = new SQLQueryModel(tree, contents, this.symbolEntries, this.lexicalItems.values().stream().toList());
            if (!model.tryResolveRelations(rootRowsContext, this.recognitionContext)) {
                return null;
            }

            for (SQLQuerySymbolEntry symbolEntry : this.symbolEntries) {
                if (symbolEntry.isNotClassified() && this.reservedWords.contains(symbolEntry.getRawName().toUpperCase())) {
                    // (keywords are uppercased in dialect)
                    // if non-reserved by parser keyword was not classified as identifier, then highlight it as reserved by dialect
                    symbolEntry.getSymbol().setSymbolClass(SQLQuerySymbolClass.RESERVED);
                }
            }

            return model;
        } else {
            // TODO log query model collection error
            Predicate<SQLQuerySymbolEntry> tryFallbackForStringLiteral = s -> {
                String rawString = s.getRawName();
                SQLQuerySymbolClass forcedClass;
                if (this.dialect.isQuotedString(rawString)) {
                    forcedClass = SQLQuerySymbolClass.STRING;
                } else {
                    forcedClass = tryFallbackSymbolForStringLiteral(this.dialect, s, false);
                }
                boolean forced = forcedClass != null;
                if (forced) {
                    s.getSymbol().setSymbolClass(forcedClass);
                }
                return forced;
            };

            if (this.classifySymbolsWithoutModel(connectionContext, tree, tryFallbackForStringLiteral, rootRowsContext)) {
                return new SQLQueryModel(tree, null, this.symbolEntries, this.lexicalItems.values().stream().toList());
            } else {
                return null;
            }
        }
    }

    @Nullable
    public SQLQueryModelContent recognizeQueryBody(@NotNull STMTreeNode queryBodyNode) {
        STMTreeNode queryNode = queryBodyNode.findFirstNonErrorChild();
        if (queryNode != null && queryNode.getNodeKindId() == SQLStandardParser.RULE_explainStatement) {
            queryNode = queryNode.findFirstChildOfName(STMKnownRuleNames.explainableSqlQueryBody);
        }
        if (queryNode != null && queryNode.getNodeKindId() == SQLStandardParser.RULE_explainableSqlQueryBody) {
            queryNode = queryNode.findFirstNonErrorChild();
        }
        if (queryNode == null) {
            return null;
        }
        return switch (queryNode.getNodeKindId()) {
            case SQLStandardParser.RULE_directSqlDataStatement -> {
                SQLQueryModelContent dml = this.recognizeDml(queryNode);
                yield dml == null ? this.collectQueryExpression(queryNode) : dml;
            }
            case SQLStandardParser.RULE_sqlSchemaStatement -> {
                STMTreeNode stmtBodyNode = queryNode.findFirstNonErrorChild();
                yield stmtBodyNode == null ? null : switch (stmtBodyNode.getNodeKindId()) {
                    case SQLStandardParser.RULE_createTableStatement -> SQLQueryTableCreateModel.recognize(this, stmtBodyNode);
                    case SQLStandardParser.RULE_createViewStatement, SQLStandardParser.RULE_alterViewStatement -> {
                        STMTreeNode sourceQuery = stmtBodyNode.findFirstChildOfName(STMKnownRuleNames.directSubqueryExpression);
                        yield sourceQuery == null ? null : this.collectQueryExpression(sourceQuery);
                    }
                    case SQLStandardParser.RULE_dropTableStatement -> SQLQueryTableDropModel.recognize(this, stmtBodyNode, false);
                    case SQLStandardParser.RULE_dropViewStatement -> SQLQueryTableDropModel.recognize(this, stmtBodyNode, true);
                    case SQLStandardParser.RULE_dropProcedureStatement, SQLStandardParser.RULE_dropTriggerStatement,
                        SQLStandardParser.RULE_dropNamedObjectStatement ->
                        SQLQueryProgrammaticalStatementModel.recognize(this, stmtBodyNode);
                    case SQLStandardParser.RULE_alterTableStatement -> SQLQueryTableAlterModel.recognize(this, stmtBodyNode);
                    case SQLStandardParser.RULE_createIndexStatement -> {
                        var index = (SQLStandardParser.CreateIndexStatementContext) stmtBodyNode;
                        yield SQLQueryAuxiliaryStatementModel.recognizeDdlReference(this, index,
                            SQLQueryAuxiliaryStatementModel.Kind.CREATE_INDEX, index.tableName(), RelationalObjectType.TYPE_TABLE);
                    }
                    case SQLStandardParser.RULE_createNamedObjectStatement -> {
                        var create = (SQLStandardParser.CreateNamedObjectStatementContext) stmtBodyNode;
                        if (create.createObjectKind() != null && create.createObjectKind().SYNONYM() != null) {
                            yield SQLQueryAuxiliaryStatementModel.recognizeDdlReference(this, create,
                                SQLQueryAuxiliaryStatementModel.Kind.CREATE_SYNONYM,
                                create.synonymTarget() == null || create.synonymTarget().synonymDatabaseLink() != null
                                    ? null : create.synonymTarget().qualifiedName(),
                                RelationalObjectType.TYPE_UNKNOWN);
                        }
                        yield SQLQueryProgrammaticalStatementModel.recognize(this, stmtBodyNode);
                    }
                    case SQLStandardParser.RULE_createTriggerStatement, SQLStandardParser.RULE_alterTriggerStatement,
                        SQLStandardParser.RULE_alterNamedObjectStatement ->
                        SQLQueryProgrammaticalStatementModel.recognize(this, stmtBodyNode);
                    default -> null;
                };
            }
            case SQLStandardParser.RULE_anonymousBlockStatement ->
                SQLQueryProgrammaticalStatementModel.recognize(this, queryNode);
            case SQLStandardParser.RULE_localRelationDeclaration, SQLStandardParser.RULE_cursorDeclaration,
                SQLStandardParser.RULE_cursorOperation -> SQLQueryStatementModel.recognize(this, queryNode);
            case SQLStandardParser.RULE_selectStatementSingleRow -> this.collectQueryExpression(queryNode);
            case SQLStandardParser.RULE_explicitTable, SQLStandardParser.RULE_tableValueConstructor ->
                this.collectQueryExpression(queryNode);
            case SQLStandardParser.RULE_callStatement -> SQLQueryCallModel.recognize(this, queryNode);
            case SQLStandardParser.RULE_sqlAccessControlStatement ->
                SQLQueryAuxiliaryStatementModel.recognizeAccess(this, (SQLStandardParser.SqlAccessControlStatementContext) queryNode);
            case SQLStandardParser.RULE_sqlSessionStatement ->
                queryNode.findFirstNonErrorChild() instanceof
                    SQLStandardParser.SetSessionAuthorizationIdentifierStatementContext authorization
                    ? SQLQueryAuxiliaryStatementModel.recognizeAuthorization(authorization) : null;
            case SQLStandardParser.RULE_sqlUtilityStatement -> switch (queryNode.findFirstNonErrorChild()) {
                case SQLStandardParser.ExasolExportStatementContext export -> this.recognizeExasolExportSource(export);
                case SQLStandardParser.ShowStatementContext show -> SQLQueryAuxiliaryStatementModel.recognizeShow(this, show);
                case SQLStandardParser.TruncateStatementContext truncate ->
                    SQLQueryAuxiliaryStatementModel.recognizeTruncate(this, truncate);
                case null, default -> null;
            };
            default -> null;
        };
    }

    @Nullable
    private SQLQueryRowsSourceModel recognizeExasolExportSource(@NotNull SQLStandardParser.ExasolExportStatementContext export) {
        var query = export.subquery();
        if (query != null && query.directSubqueryExpression() != null) {
            return this.collectQueryExpression(query.directSubqueryExpression());
        }

        var table = export.exasolTransferTableName();
        if (table == null) {
            return null;
        }
        var source = new SQLQueryRowsTableDataModel(table, this.collectQualifiedName(table), false);
        var columnList = export.exasolTransferColumnList();
        if (columnList == null) {
            return source;
        }

        var columnRefs = columnList.exasolTransferColumnReference();
        var result = new SQLQuerySelectionResultModel(columnList, columnRefs.size());
        try (var holder = this.openScope()) {
            holder.lexicalScope.setInterval(columnList.getRealInterval());
            for (var column : columnRefs) {
                var name = this.collectQualifiedName(column);
                result.addColumnSpec(column, new SQLQueryValueReferenceExpression(column, false, name));
            }
            return new SQLQueryRowsProjectionModel(
                export, holder.lexicalScope, source, null,
                SQLQueryRowsProjectionModel.FiltersData.empty(), SQLQueryRowsProjectionModel.FiltersData.empty(),
                result, null, null
            );
        }
    }

    /**
     *
     * Fallback when no model:
     *  1. collect and classify all name identifier (FROMs), classify them as [cat.][<sch.>...]<tab>
     *  2. classify all their entries as complex-name prefixes
     *  3. classify suffixes of these complex-names as columns
     *  4. classify tails of these complex-names as complex-type members
     */
    private boolean classifySymbolsWithoutModel(
        @NotNull SQLQueryConnectionContext connectionContext,
        @NotNull STMTreeRuleNode tree,
        @NotNull Predicate<SQLQuerySymbolEntry> tryFallbackForStringLiteral,
        @NotNull SQLQueryRowsSourceContext rootRowsContext
    ) {
        var objectNameOrigin = new SQLQuerySymbolOrigin.DbObjectRef(
            new SQLQueryRowsSourceContext(connectionContext), Set.of(RelationalObjectType.TYPE_UNKNOWN), true
        );
        Map<SQLQueryComplexName, SQLQueryComplexName> allTableNames = new HashMap<>();
        Set<String> allTableAliases = new HashSet<>();
        LinkedList<SQLQuerySymbolEntry> allMaybeColumns = new LinkedList<>();
        LinkedList<SQLQueryComplexName> allValueRefs = new LinkedList<>();

        this.traverseForIdentifiers(
            tree,
            allMaybeColumns::add,
            entityName -> {
                if (entityName.isNotClassified() || !tryFallbackForStringLiteral.test(entityName.parts.getLast())) {
                    if (!this.recognitionContext.useRealMetadata() || connectionContext.isDummy()) {
                        for (SQLQuerySymbolEntry part : entityName.parts) {
                            if (part != null) {
                                part.getSymbol().setSymbolClass(SQLQuerySymbolClass.TABLE);
                            }
                        }
                    } else {
                        SQLQuerySemanticUtils.performPartialResolution(
                            rootRowsContext,
                            this.recognitionContext,
                            entityName,
                            objectNameOrigin,
                            SQLQuerySymbolOrigin.DbObjectFilterMode.DEFAULT,
                            SQLQuerySymbolClass.OBJECT
                        );
                    }
                }
                allTableNames.put(entityName, entityName);
            },
            allValueRefs::addLast,
            aliasEntry -> {
                aliasEntry.getSymbol().setSymbolClass(SQLQuerySymbolClass.TABLE_ALIAS);
                allTableAliases.add(aliasEntry.getName().toLowerCase());
            },
            true
        );
        for (SQLQueryComplexName valueRef : allValueRefs) {
            if (this.recognitionContext.getMonitor().isCanceled()) {
                return false;
            }
            SQLQueryComplexName prefix = valueRef;
            while (prefix != null && !prefix.parts.isEmpty()) {
                SQLQueryComplexName table = allTableNames.get(prefix);
                if (table != null) {
                    for (int i = 0; i < prefix.parts.size(); i++) {
                        SQLQuerySymbolEntry a = prefix.parts.get(i);
                        SQLQuerySymbolEntry b = table.parts.get(i);
                        if (a != null && b != null) {
                            a.setDefinition(b.getDefinition());
                            a.setOrigin(b.getOrigin());
                            if (a.isNotClassified()) {
                                a.getSymbol().setSymbolClass(b.getSymbolClass());
                            }
                        }
                    }
                    break;
                }
                prefix = prefix.trimEnd();
            }
            List<SQLQuerySymbolEntry> tail;
            if (prefix == null && valueRef.parts.size() > 1 && valueRef.parts.getFirst() != null
                && allTableAliases.contains(valueRef.parts.getFirst().getName().toLowerCase())) {
                valueRef.parts.getFirst().getSymbol().setSymbolClass(SQLQuerySymbolClass.TABLE_ALIAS);
                tail = valueRef.parts.subList(1, valueRef.parts.size());
            } else {
                tail = valueRef.parts.subList(prefix == null ? 0 : prefix.parts.size(), valueRef.parts.size());
            }
            for (SQLQuerySymbolEntry column : tail) {
                if (column != null) {
                    column.getSymbol().setSymbolClass(SQLQuerySymbolClass.COLUMN);
                }
            }
        }
        for (SQLQuerySymbolEntry maybeColumn : allMaybeColumns) {
            if (this.recognitionContext.getMonitor().isCanceled()) {
                return false;
            }
            if (maybeColumn.isNotClassified() && !tryFallbackForStringLiteral.test(maybeColumn)) {
                maybeColumn.getSymbol().setSymbolClass(SQLQuerySymbolClass.COLUMN);
            }
        }
        return !this.recognitionContext.getMonitor().isCanceled();
    }

    private void traverseForIdentifiers(
        @NotNull STMTreeNode root,
        @NotNull Consumer<SQLQuerySymbolEntry> columnAction,
        @NotNull Consumer<SQLQueryComplexName> entityAction,
        @NotNull Consumer<SQLQueryComplexName> valueRefAction,
        @NotNull Consumer<SQLQuerySymbolEntry> entityAliasAction,
        boolean forceUnquotted
    ) {
        List<STMTreeNode> refs = STMUtils.expandSubtree(
            root,
            null,
            Set.of(
                STMKnownRuleNames.columnReference,
                STMKnownRuleNames.columnName,
                STMKnownRuleNames.tableName,
                STMKnownRuleNames.correlationName,
                STMKnownRuleNames.queryOptionClause,
                STMKnownRuleNames.clickHouseSettingsClause,
                SQLStandardParser.ruleNames[SQLStandardParser.RULE_exasolExportStatement]
            )
        );
        for (STMTreeNode ref : refs) {
            switch (ref.getNodeKindId()) {
                case SQLStandardParser.RULE_columnName -> {
                    SQLQuerySymbolEntry columnName = this.collectIdentifier(ref, forceUnquotted, null);
                    if (columnName != null) {
                        columnAction.accept(columnName);
                    }
                }
                case SQLStandardParser.RULE_columnReference -> {
                    SQLQueryValueExpression expr = this.collectColumnReferenceExpression(ref, false);
                    if (expr instanceof SQLQueryValueTupleReferenceExpression tupleRef) {
                        entityAction.accept(tupleRef.getTableName());
                    } else if (expr instanceof SQLQueryValueTargetReferenceExpression targetRef) {
                        columnAction.accept(targetRef.getColumnName());
                    } else if (expr instanceof SQLQueryValueReferenceExpression valueRef && valueRef.getName() != null) {
                        for (SQLQuerySymbolEntry c : valueRef.getName().parts) {
                            if (c != null) {
                                columnAction.accept(c);
                            }
                        }
                        valueRefAction.accept(valueRef.getName());
                    }
                }
                case SQLStandardParser.RULE_tableName -> {
                    SQLQueryComplexName tableName = this.collectTableName(ref, forceUnquotted);
                    if (tableName != null) {
                        entityAction.accept(tableName);
                    }
                }
                case SQLStandardParser.RULE_correlationName -> {
                    SQLQuerySymbolEntry entityAlias = this.collectIdentifier(ref, forceUnquotted, null);
                    if (entityAlias != null) {
                        entityAliasAction.accept(entityAlias);
                    }
                }
                case SQLStandardParser.RULE_queryOptionClause, SQLStandardParser.RULE_clickHouseSettingsClause -> {
                    // Optimizer hints and settings do not provide table or column names to the simulated row scope.
                }
                case SQLStandardParser.RULE_exasolExportStatement -> {
                    // Visit only the local source: the transfer name rules are also used by remote destinations.
                    var export = (SQLStandardParser.ExasolExportStatementContext) ref;
                    var query = export.subquery();
                    if (query != null) {
                        this.traverseForIdentifiers(
                            query, columnAction, entityAction, valueRefAction, entityAliasAction, forceUnquotted
                        );
                    }
                    var table = export.exasolTransferTableName();
                    if (table != null) {
                        var name = this.collectQualifiedName(table, forceUnquotted);
                        if (name != null) {
                            entityAction.accept(name);
                        }
                    }
                    var columns = export.exasolTransferColumnList();
                    if (columns != null) {
                        for (var column : columns.exasolTransferColumnReference()) {
                            var name = this.collectQualifiedName(column, forceUnquotted);
                            if (name != null && name.parts.getLast() != null) {
                                columnAction.accept(name.parts.getLast());
                            }
                        }
                    }
                }
                default -> throw new IllegalArgumentException("Unexpected value: " + ref.getNodeName());
            }
        }
    }

    @NotNull
    private SQLQueryConnectionContext prepareConnectionContext(
        @NotNull STMTreeNode root,
        @NotNull SQLQueryVariablesSubset variablesSubset
    ) {
        Map<String, SQLQueryResultPseudoColumn> globalPseudoColumns = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (SQLDialectFeatures.GlobalVariableInfo global : this.dialect.getDialectFeatures().getGlobalVariables()) {
            globalPseudoColumns.put(global.name(), new SQLQueryResultPseudoColumn(
                new SQLQuerySymbol(global.name()),
                null,
                null,
                SQLQueryExprType.forPredefined(global.type()),
                DBDPseudoAttribute.PropagationPolicy.GLOBAL_VARIABLE,
                global.description()
            ));
        }
        if (this.recognitionContext.useRealMetadata()
            && this.executionContext != null
            && this.executionContext.getDataSource() instanceof DBSObjectContainer
            && this.executionContext.getDataSource().getSQLDialect() instanceof BasicSQLDialect
        ) {
            Function<SQLQueryRowsSourceModel, List<SQLQueryResultPseudoColumn>> rowsetPseudoColumns;
            if (this.executionContext.getDataSource() instanceof DBDPseudoAttributeContainer pac) {
                try {
                    DBDPseudoAttribute[] pc = pac.getAllPseudoAttributes(this.recognitionContext.getMonitor());
                    List<DBDPseudoAttribute> rowsetsPc = Stream.of(pc).filter(a -> a.getPropagationPolicy().providedByRowset).toList();
                    rowsetPseudoColumns = rowsetsPc.isEmpty()
                        ? s -> Collections.emptyList()
                        : s -> SQLQuerySemanticUtils.prepareResultPseudoColumnsList(this.dialect, s, null, rowsetsPc.stream());
                } catch (DBException e) {
                    this.recognitionContext.appendError(root, "Failed to obtain global pseudo-columns information", e);
                    rowsetPseudoColumns = s -> Collections.emptyList();
                }
            } else {
                rowsetPseudoColumns = s -> Collections.emptyList();
            }
            return new SQLQueryConnectionRealContext(
                this.dialect,
                variablesSubset,
                new SQLIdentifierDetector(this.dialect),
                this.executionContext,
                this.recognitionContext.validateFunctions(),
                globalPseudoColumns,
                rowsetPseudoColumns
            );
        } else { // Don't have active connection, use dummy context
            Set<String> allColumnNames = new HashSet<>();
            Set<List<String>> allTableNames = new HashSet<>();
            this.traverseForIdentifiers(
                root,
                (columnName) -> allColumnNames.add(columnName.getName()),
                entityName -> allTableNames.add(entityName.stringParts),
                valueRef -> {
                },
                columnAlias -> {
                },
                true
            );
            symbolEntries.clear();
            return new SQLQueryConnectionDummyContext(this.dialect, variablesSubset, allColumnNames, allTableNames, globalPseudoColumns);
        }
    }

    @NotNull
    public SQLQueryRowsSourceModel collectQueryExpression(@NotNull STMTreeNode tree) {
        // expression mapper is a stateful thing, so it cannot be reused for multiple subtrees and should be local only
        // its configuration is already static internally and shared between all instances avoiding repeated initialization
        SQLQueryExpressionMapper queryExpressionMapper = new SQLQueryExpressionMapper(this);
        return queryExpressionMapper.translate(tree);
    }

    @NotNull
    private static final Set<String> columnNameListWrapperNames = Set.of(
        STMKnownRuleNames.correspondingSpec,
        STMKnownRuleNames.referencedTableAndColumns,
        STMKnownRuleNames.correlationSpecification,
        STMKnownRuleNames.nonjoinedTableReference,
        STMKnownRuleNames.namedColumnsJoin,
        STMKnownRuleNames.joinSpecification,
        STMKnownRuleNames.joinOnSpecification,
        STMKnownRuleNames.naturalJoinTerm,
        STMKnownRuleNames.unionTerm,
        STMKnownRuleNames.exceptTerm,
        STMKnownRuleNames.intersectTerm,
        STMKnownRuleNames.createViewStatement,
        STMKnownRuleNames.insertColumnsAndSource,

        STMKnownRuleNames.referenceColumnList,
        STMKnownRuleNames.referencingColumns,
        STMKnownRuleNames.derivedColumnList,
        STMKnownRuleNames.joinColumnList,
        STMKnownRuleNames.correspondingColumnList,
        STMKnownRuleNames.viewColumnList,
        STMKnownRuleNames.insertColumnList
    );

    @NotNull
    public List<SQLQuerySymbolEntry> collectColumnNameList(@NotNull STMTreeNode node) {
        STMTreeNode keyList = switch (node.getNodeKindId()) {
            case SQLStandardParser.RULE_uniqueColumnList -> node;
            case SQLStandardParser.RULE_uniqueConstraintDefinition -> node.findFirstChildOfName(STMKnownRuleNames.uniqueColumnList);
            default -> null;
        };
        if (keyList != null) {
            return keyList.findChildrenOfName(STMKnownRuleNames.uniqueConstraintKey).stream()
                .map(key -> key.findFirstChildOfName(STMKnownRuleNames.columnName))
                .filter(Objects::nonNull)
                .map(column -> this.collectIdentifier(column, null))
                .filter(Objects::nonNull)
                .toList();
        }
        if (!node.getNodeName().equals(STMKnownRuleNames.columnNameList)) {
            if (!columnNameListWrapperNames.contains(node.getNodeName())) {
                log.debug("columnNameList (or its wrapper) expected while facing with " + node.getNodeName());
                return Collections.emptyList();
            }
            
            List<STMTreeNode> actual = STMUtils.expandSubtree(node, columnNameListWrapperNames, Set.of(STMKnownRuleNames.columnNameList));
            switch (actual.size()) {
                case 0 -> {
                    return Collections.emptyList();
                }
                case 1 -> {
                    node = actual.get(0);
                }
                default -> {
                    log.debug("Ambiguous columnNameList collection at " + node.getNodeName());
                    return Collections.emptyList();
                }
            }
        }

        List<SQLQuerySymbolEntry> result = node.findChildrenOfName(STMKnownRuleNames.columnName).stream()
            .map(n -> this.collectIdentifier(n, null)).toList();
        return result;
    }

    private static final Set<String> identifierDirectWrapperNames = Set.of(
        STMKnownRuleNames.correlationName,
        STMKnownRuleNames.authorizationIdentifier,
        STMKnownRuleNames.columnName,
        STMKnownRuleNames.queryName
    );
    
    @Nullable
    public SQLQuerySymbolEntry collectIdentifier(@NotNull STMTreeNode node, @Nullable STMTreeNode periodNode) {
        return this.collectIdentifier(node, false, periodNode);
    }

    @Nullable
    public SQLQuerySymbolEntry collectProjectionAlias(@Nullable STMTreeNode asClause) {
        if (asClause == null) {
            return null;
        }
        STMTreeNode columnName = asClause.findFirstChildOfName(STMKnownRuleNames.columnName);
        if (columnName != null) {
            return this.collectIdentifier(columnName, null);
        }
        STMTreeNode quoted = asClause.findFirstChildOfName(STMKnownRuleNames.projectionQuotedAlias);
        STMTreeNode literal = quoted == null ? null : quoted.findFirstNonErrorChild();
        if (literal == null) {
            return null;
        }
        String raw = literal.getTextContent();
        if (raw.length() < 2) {
            return null;
        }
        String unquoted = raw.substring(1, raw.length() - 1).replace("''", "'");
        String name = SQLUtils.identifierToCanonicalForm(this.dialect, this.dialect.storesQuotedCase().transform(unquoted), false, true);
        return this.registerSymbolEntry(literal, name, raw, null);
    }

    @Nullable
    public SQLQuerySymbolEntry collectLocalVariableName(@NotNull STMTreeNode identifier) {
        STMTreeNode actual = identifier.findFirstChildOfName(STMKnownRuleNames.actualIdentifier);
        STMTreeNode term = actual == null ? null : actual.findFirstNonErrorChild();
        if (term != null && term.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.BatchVariableName) {
            // Keep declarations and variable expressions under the same name while retaining the @-prefixed spelling.
            String rawName = term.getTextContent();
            return this.registerSymbolEntry(term, rawName.substring(1), rawName, null);
        }
        return this.collectIdentifier(identifier, null);
    }
    
    @Nullable
    private SQLQuerySymbolEntry collectIdentifier(@NotNull STMTreeNode node, boolean forceUnquotted, @Nullable STMTreeNode periodNode) {
        STMTreeNode identifierNode = identifierDirectWrapperNames.contains(node.getNodeName())
            ? node.findFirstChildOfName(STMKnownRuleNames.identifier)
            : node;
        if (identifierNode == null) {
            return null;
        } else if (!identifierNode.getNodeName().equals(STMKnownRuleNames.identifier)) {
            log.debug("identifier expected while facing with " + identifierNode.getNodeName());
            return null;
        }

        STMTreeNode actualIdentifierNode = identifierNode.findLastChildOfName(STMKnownRuleNames.actualIdentifier);
        if (actualIdentifierNode == null) {
            return null;
        }

        STMTreeNode identifierTextNode = actualIdentifierNode.findFirstNonErrorChild();
        if (identifierTextNode == null) {
            return null;
        }

        SQLQueryMemberAccessEntry memberAccessEntry = periodNode == null ? null
            : this.registerScopeItem(new SQLQueryMemberAccessEntry(periodNode));

        String rawIdentifierString = identifierTextNode.getTextContent();
        if (identifierTextNode.getPayload() instanceof Token t && t.getType() == SQLStandardLexer.Quotted) {
            SQLQuerySymbolEntry entry = this.registerSymbolEntry(
                identifierTextNode,
                rawIdentifierString,
                rawIdentifierString,
                memberAccessEntry
            );
            // not canonicalizing the identifier because it is quoted,
            // but the QUOTED class will be assigned later after db entity resolution fail
            // entry.getSymbol().setSymbolClass(SQLQuerySymbolClass.QUOTED);
            return entry;
        } else {
            String actualIdentifierString = SQLUtils.identifierToCanonicalForm(dialect, rawIdentifierString, forceUnquotted, false);
            return this.registerSymbolEntry(identifierTextNode, actualIdentifierString, rawIdentifierString, memberAccessEntry);
        }
    }

    @NotNull
    private SQLQuerySymbolEntry registerSymbolEntry(
        @NotNull STMTreeNode syntaxNode,
        @NotNull String name,
        @NotNull String rawName,
        @Nullable SQLQueryMemberAccessEntry memberAccessEntry
    ) {
        SQLQuerySymbolEntry entry = new SQLQuerySymbolEntry(syntaxNode, name, rawName, memberAccessEntry);
        this.symbolEntries.add(entry);
        this.registerScopeItem(entry);
        return entry;
    }

    @NotNull
    public SQLQuerySymbolEntry collectUnstructuredName(@NotNull STMTreeNode syntaxNode) {
        String rawName = syntaxNode.getTextContent();
        return this.registerSymbolEntry(
            syntaxNode,
            SQLUtils.identifierToCanonicalForm(this.dialect, rawName, false, false),
            rawName,
            null
        );
    }

    private static final Set<String> tableNameContainers = Set.of(
        STMKnownRuleNames.selectTargetItem,
        STMKnownRuleNames.referencedTableAndColumns,
        STMKnownRuleNames.nonjoinedTableReference,
        STMKnownRuleNames.explicitTable,
        STMKnownRuleNames.createTableStatement,
        STMKnownRuleNames.createViewStatement,
        STMKnownRuleNames.alterTableStatement,
        STMKnownRuleNames.dropTableStatement,
        STMKnownRuleNames.dropViewStatement,
        STMKnownRuleNames.deleteStatement,
        STMKnownRuleNames.insertStatement,
        STMKnownRuleNames.updateStatement
    );

    private static final Set<String> actualTableNameContainers = Set.of(
        STMKnownRuleNames.tableName
    );

    @NotNull
    public SQLQueryRowsTableDataModel collectTableReference(@NotNull STMTreeNode node, boolean forDDL) {
        return new SQLQueryRowsTableDataModel(node, this.collectTableName(node), forDDL);
    }

    @Nullable
    public SQLQueryComplexName collectTableName(@NotNull STMTreeNode node) {
        return this.collectTableName(node, false);
    }

    @Nullable
    private SQLQueryComplexName collectTableName(@NotNull STMTreeNode node, boolean forceUnquotted) {
        List<STMTreeNode> actual = STMUtils.expandSubtree(node, tableNameContainers, actualTableNameContainers);
        if (actual.size() > 1) {
            log.debug("Ambiguous tableName collection at " + node.getNodeName());
        }
        if (actual.isEmpty()) {
            return null;
        } else {
            return this.collectQualifiedName(actual.getFirst(), forceUnquotted);
        }
    }

    private static final Set<String> qualifiedNameDirectWrapperNames = Set.of(
        STMKnownRuleNames.characterSetSpecification,
        STMKnownRuleNames.characterSetName,
        STMKnownRuleNames.schemaName,
        STMKnownRuleNames.tableName,
        STMKnownRuleNames.constraintName
    );

    @Nullable
    public SQLQueryComplexName collectQualifiedName(@NotNull STMTreeNode node) {
        return this.collectQualifiedName(node, false);
    }

    @Nullable
    private SQLQueryComplexName collectQualifiedName(@NotNull STMTreeNode node, boolean forceUnquotted) {
        if (node instanceof SQLStandardParser.AccessObjectNameContext || node instanceof SQLStandardParser.AccessRoutineReferenceContext) {
            return this.collectAccessObjectName(node);
        }
        STMTreeNode qualifiedNameNode = switch (node) {
            case SQLStandardParser.ExasolTransferTableNameContext table -> table.qualifiedName();
            case SQLStandardParser.ExasolTransferColumnReferenceContext column -> column.qualifiedName();
            default -> qualifiedNameDirectWrapperNames.contains(node.getNodeName())
                ? node.findFirstChildOfName(STMKnownRuleNames.qualifiedName) : node;
        };
        if (qualifiedNameNode == null) {
            return null;
        } else if (!qualifiedNameNode.getNodeName().equals(STMKnownRuleNames.qualifiedName)
            && !qualifiedNameNode.getNodeName().equals(STMKnownRuleNames.selectStarQualifiedExclusion)
            && !qualifiedNameNode.getNodeName().equals(STMKnownRuleNames.typedLiteralName)
            && !qualifiedNameNode.getNodeName().equals(STMKnownRuleNames.qualifiedTypedLiteralName)) {
            log.debug("qualifiedName expected while facing with " + node.getNodeName());
            return null;
        }

        List<SQLQuerySymbolEntry> nameParts;
        int invalidPartsCount;
        SQLQueryMemberAccessEntry endingMemberAccessEntry = null;

        if (qualifiedNameNode.getChildCount() == 1 && !qualifiedNameNode.hasErrorChildren()) {
            SQLQuerySymbolEntry entityName = this.collectIdentifier(qualifiedNameNode.getChildNode(0), forceUnquotted, null);
            if (entityName == null) {
                return null;
            } else {
                invalidPartsCount = 0;
                nameParts = Collections.singletonList(entityName);
            }
        } else {
            invalidPartsCount = 0;
            nameParts = new ArrayList<>(qualifiedNameNode.getChildCount());
            {
                boolean expectingName = true;
                STMTreeNode periodNode = null;
                for (int i = 0; i < qualifiedNameNode.getChildCount(); i++) {
                    STMTreeNode partNode = qualifiedNameNode.getChildNode(i);
                    if (expectingName) {
                        SQLQuerySymbolEntry namePart;
                        if (partNode.getNodeName().equals(STMKnownRuleNames.PERIOD_TERM)) {
                            namePart = null;
                            if (periodNode != null && endingMemberAccessEntry == null) {
                                endingMemberAccessEntry = new SQLQueryMemberAccessEntry(periodNode);
                            }
                            periodNode = null;
                        } else {
                            namePart = this.collectIdentifier(partNode, forceUnquotted, periodNode);
                            expectingName = false;
                            periodNode = null;
                        }
                        nameParts.add(namePart);
                        invalidPartsCount += namePart == null ? 1 : 0;
                    } else {
                        if (partNode.getNodeName().equals(STMKnownRuleNames.PERIOD_TERM)) {
                            expectingName = true;
                            periodNode = partNode;
                        } else {
                            nameParts.add(null);
                            invalidPartsCount++;
                            periodNode = null;
                        }
                    }
                }
                if (expectingName) { // qualified name ends with PERIOD_TERM, so it is incomplete
                    nameParts.add(null);
                    invalidPartsCount++;
                    if (endingMemberAccessEntry != null) {
                        this.registerScopeItem(endingMemberAccessEntry);
                    } else if (periodNode != null) {
                        this.registerScopeItem(endingMemberAccessEntry = new SQLQueryMemberAccessEntry(periodNode));
                    }
                }
            }
        }

        return new SQLQueryComplexName(node, nameParts, invalidPartsCount, endingMemberAccessEntry);
    }

    private static final Set<String> knownValueExpressionRootNames = Set.of(
        STMKnownRuleNames.lambdaCallArgument,
        STMKnownRuleNames.extractSource,
        STMKnownRuleNames.signedNumericLiteral,
        STMKnownRuleNames.valueExpressionPrimary,
        STMKnownRuleNames.valueExpression,
        STMKnownRuleNames.booleanXorTerm,
        STMKnownRuleNames.booleanTerm,
        STMKnownRuleNames.booleanFactor,
        STMKnownRuleNames.rowValuePredicate,
        STMKnownRuleNames.valueExpressionAtom,
        STMKnownRuleNames.characterValueExpression,
        STMKnownRuleNames.term,
        STMKnownRuleNames.extractExpression,
        STMKnownRuleNames.searchCondition,
        STMKnownRuleNames.havingClause,
        STMKnownRuleNames.qualifyClause,
        STMKnownRuleNames.whereClause,
        STMKnownRuleNames.clickHousePrewhereClause,
        STMKnownRuleNames.groupByClause,
        STMKnownRuleNames.groupingColumnReference,
        STMKnownRuleNames.orderByClause,
        STMKnownRuleNames.rowValueConstructor,
        STMKnownRuleNames.rowValueConstructorElement,
        STMKnownRuleNames.defaultClause,
        STMKnownRuleNames.checkConstraintDefinition,
        STMKnownRuleNames.aggregateOrderByClause,
        STMKnownRuleNames.aggregateHavingClause,
        STMKnownRuleNames.separatorClause,
        STMKnownRuleNames.withinDistinctClause,
        STMKnownRuleNames.withinGroupClause,
        STMKnownRuleNames.keepClause,
        STMKnownRuleNames.filterClause,
        STMKnownRuleNames.inCallFilterClause,
        STMKnownRuleNames.overClause,
        STMKnownRuleNames.windowSpecification,
        STMKnownRuleNames.streamingWindowDuration,
        STMKnownRuleNames.limitByKeys,
        STMKnownRuleNames.limitClause
    );

    private static final Set<String> knownRecognizableValueExpressionNames = Set.of(
        STMKnownRuleNames.lambdaCallArgument,
        STMKnownRuleNames.extractExpression,
        STMKnownRuleNames.dialectKnownValue,
        STMKnownRuleNames.castSpecification,
        STMKnownRuleNames.typedLiteral,
        STMKnownRuleNames.sequenceNextValue,
        STMKnownRuleNames.connectByRootExpression,
        STMKnownRuleNames.matchAgainstExpression,
        STMKnownRuleNames.specialFunctionCall,
        STMKnownRuleNames.jdbcFunctionEscape,
        STMKnownRuleNames.functionCallExpression,
        STMKnownRuleNames.arrayValueConstructor,
        STMKnownRuleNames.explicitRowConstructor,
        STMKnownRuleNames.structValueConstructor,
        STMKnownRuleNames.mapValueConstructor,
        STMKnownRuleNames.subquery,
        STMKnownRuleNames.inPredicateTable,
        STMKnownRuleNames.columnReference,
        STMKnownRuleNames.valueReference,
        STMKnownRuleNames.valueRefNestedExpr,
        STMKnownRuleNames.intervalExpressionBased,
        STMKnownRuleNames.extractPrimary,
        STMKnownRuleNames.variableExpression,
        STMKnownRuleNames.truthValue,
        STMKnownRuleNames.unsignedNumericLiteral,
        STMKnownRuleNames.signedNumericLiteral,
        STMKnownRuleNames.characterStringLiteral,
        STMKnownRuleNames.hexadecimalLiteral,
        STMKnownRuleNames.datetimeLiteral,
        STMKnownRuleNames.columnIndex
    );

    private static final Set<String> SINGLE_ARGUMENT_AGGREGATES = Set.of(
        "COUNT", "SUM", "AVG", "MIN", "MAX", "ARRAY_AGG"
    );

    private static final Set<String> STRING_AGGREGATES = Set.of("STRING_AGG", "LISTAGG", "GROUP_CONCAT");

    private static boolean isKnownAggregate(@Nullable SQLQueryComplexName name, int argumentCount, boolean star) {
        if (name == null || name.invalidPartsCount != 0 || name.parts.size() != 1) {
            return false;
        }
        String spelling = name.parts.getFirst().getRawName().toUpperCase(Locale.ROOT);
        // Raw spelling deliberately excludes quoted names; they can refer to user-defined routines.
        return SINGLE_ARGUMENT_AGGREGATES.contains(spelling) && (argumentCount == 1 || star && spelling.equals("COUNT"))
            || STRING_AGGREGATES.contains(spelling) && (argumentCount == 1 || argumentCount == 2);
    }

    @NotNull
    public SQLQueryValueExpression collectValueExpression(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        return this.collectValueExpression(node, scope, false);
    }

    @NotNull
    public SQLQueryValueExpression collectPreferringClause(@NotNull STMTreeNode node, @NotNull SQLQueryLexicalScope scope) {
        // The syntax tree retains preference operators; the model only binds their operands and the partition keys.
        List<SQLQueryValueExpression> operands = STMUtils.expandSubtree(node, null, Set.of(STMKnownRuleNames.valueExpression))
            .stream().map(operand -> this.collectValueExpression(operand, scope)).toList();
        return new SQLQueryValueFlattenedExpression(node, operands);
    }

    @NotNull
    public SQLQueryValueExpression collectTargetValueExpression(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        boolean updateTarget = STMKnownRuleNames.setTarget.equals(node.getNodeName());
        return this.collectValueExpression(node, scope, updateTarget);
    }

    @NotNull
    private SQLQueryValueExpression collectValueExpression(
        @NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope, boolean updateTarget
    ) {
        if (!knownValueExpressionRootNames.contains(node.getNodeName()) && !updateTarget) {
            log.debug("Search condition or value expression expected while facing with " + node.getNodeName());
            return new SQLQueryValueFlattenedExpression(node, Collections.emptyList());
        }

        if (knownRecognizableValueExpressionNames.contains(node.getNodeName())) {
            return collectKnownValueExpression(node, scope);
        } else {
            LexicalScopeHolder exprScopeHolder = scope != null ? null : this.openScope();
            SQLQueryLexicalScope expressionScope = exprScopeHolder == null ? scope : exprScopeHolder.lexicalScope;
            try {
                Stack<STMTreeNode> stack = new Stack<>();
                Stack<List<SQLQueryValueExpression>> childLists = new Stack<>();
                stack.add(node);
                childLists.push(new ArrayList<>(1));

                while (!stack.isEmpty()) {
                    STMTreeNode n = stack.pop();

                    if (n != null) {
                        STMTreeNode rn = n;
                        while (rn != null && rn.getChildCount() == 1 && !knownRecognizableValueExpressionNames.contains(rn.getNodeName())) {
                            rn = rn.findFirstNonErrorChild();
                        }
                        if (rn != null) {
                            SQLQueryValueExpression scalar = this.tryCollectScalarOperation(rn, expressionScope);
                            if (scalar != null) {
                                childLists.peek().add(scalar);
                            } else if (knownRecognizableValueExpressionNames.contains(rn.getNodeName())
                                || rn.getNodeName().equals(STMKnownRuleNames.valueExpressionPrimary)
                            ) {
                                childLists.peek().add(updateTarget && n == node
                                    ? this.collectUpdateTargetExpression(node, rn, expressionScope)
                                    : this.collectKnownValueExpression(rn, expressionScope));
                            } else {
                                stack.push(rn);
                                stack.push(null);
                                List<STMTreeNode> children = rn.findNonErrorChildren();
                                childLists.push(new ArrayList<>(children.size()));
                                for (int i = children.size() - 1; i >= 0; i--) {
                                    stack.push(children.get(i));
                                }
                            }
                        }
                    } else {
                        // TODO register unexpected pieces in the lexical scope
                        STMTreeNode content = stack.pop();
                        List<SQLQueryValueExpression> children = childLists.pop();
                        if (!children.isEmpty()) {
                            SQLQueryValueExpression e;
                            if (isBooleanOperator(content)) {
                                STMTreeNode comparison = content.getNodeKindId() == SQLStandardParser.RULE_rowValuePredicate
                                    ? content.findFirstChildOfName(STMKnownRuleNames.comparisonPredicate)
                                    : null;
                                STMTreeNode operator = comparison == null ? null : comparison.findFirstNonErrorChild();
                                e = new SQLQueryValueOperatorExpression(
                                    content.getRealInterval(), content, children, SQLQueryValueOperatorExpression.Kind.PREDICATE, operator
                                );
                            } else if (children.size() == 1 && (children.getFirst() instanceof SQLQueryValueFlattenedExpression
                                || content.getNodeKindId() == SQLStandardParser.RULE_comparisonPredicate
                                && content.findFirstChildOfName(STMKnownRuleNames.regexCompOp) != null)
                            ) {
                                // The enclosing row predicate owns the regex operator, not its right operand.
                                e = children.getFirst();
                            } else {
                                e = new SQLQueryValueFlattenedExpression(content, children);
                            }
                            childLists.peek().add(e);
                        }
                    }
                }

                List<SQLQueryValueExpression> roots = childLists.pop();
                SQLQueryValueExpression result = roots.isEmpty()
                    ? new SQLQueryValueFlattenedExpression(node, Collections.emptyList())
                    : roots.get(0);

                if (exprScopeHolder != null) {
                    result.registerLexicalScope(exprScopeHolder.lexicalScope);
                }
                return result;
            } finally {
                if (exprScopeHolder != null) {
                    exprScopeHolder.close();
                }
            }
        }
    }

    @NotNull
    private SQLQueryValueExpression collectUpdateTargetExpression(
        @NotNull STMTreeNode target, @NotNull STMTreeNode expression, @Nullable SQLQueryLexicalScope scope
    ) {
        if (expression.getNodeKindId() == SQLStandardParser.RULE_valueReference) {
            STMTreeNode columnRef = expression.findFirstChildOfName(STMKnownRuleNames.columnReference);
            STMTreeNode qualifiedName = columnRef == null ? null : columnRef.findFirstChildOfName(STMKnownRuleNames.qualifiedName);
            if (expression.getChildCount() == 1 && qualifiedName != null &&
                qualifiedName.getChildCount() == 1 && !qualifiedName.hasErrorChildren()) {
                // Bare assignment names resolve as target columns, except for dialect-supported variable targets.
                STMTreeNode identifier = qualifiedName.findFirstChildOfName(STMKnownRuleNames.identifier);
                SQLQuerySymbolEntry name = identifier == null ? null : this.collectLocalVariableName(identifier);
                return new SQLQueryValueTargetReferenceExpression(target, name);
            }
        } else if (expression.getNodeKindId() == SQLStandardParser.RULE_columnName) {
            STMTreeNode identifier = expression.findFirstChildOfName(STMKnownRuleNames.identifier);
            SQLQuerySymbolEntry name = identifier == null ? null : this.collectLocalVariableName(identifier);
            return new SQLQueryValueTargetReferenceExpression(target, name);
        } else if (expression.getNodeKindId() == SQLStandardParser.RULE_variableExpression) {
            STMTreeNode term = expression.findFirstNonErrorChild();
            if (term != null && term.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.BatchVariableName) {
                String rawName = term.getTextContent();
                SQLQuerySymbolEntry name = this.registerSymbolEntry(term, rawName.substring(1), rawName, null);
                return new SQLQueryValueTargetReferenceExpression(target, name);
            }
        }
        return this.collectKnownValueExpression(expression, scope);
    }

    @Nullable
    private SQLQueryComplexName collectAccessObjectName(@NotNull STMTreeNode node) {
        // Vendor separators and routine signatures are preserved by the grammar. Only an ordinary
        // dotted name is passed to generic metadata lookup.
        List<SQLQuerySymbolEntry> parts = new ArrayList<>();
        boolean expectsName = true;
        STMTreeNode period = null;
        for (STMTreeNode child : node.findNonErrorChildren()) {
            if (child instanceof SQLStandardParser.AccessRoutineSignatureContext) {
                break;
            }
            if (expectsName) {
                SQLQuerySymbolEntry entry = switch (child) {
                    case SQLStandardParser.AccessNameContext part -> part.identifier() != null
                        ? this.collectIdentifier(part.identifier(), period)
                        : part.findFirstNonErrorChild() instanceof STMTreeTermNode term ? this.collectUnstructuredName(term) : null;
                    case STMTreeTermNode term when term.getSymbol().getType() == SQLStandardLexer.FROM
                        || term.getSymbol().getType() == SQLStandardLexer.SELECT -> this.collectUnstructuredName(term);
                    default -> null;
                };
                if (entry == null) {
                    return null;
                }
                parts.add(entry);
                period = null;
            } else {
                if (!(child instanceof STMTreeTermNode term) || term.getSymbol().getType() != SQLStandardLexer.Period) {
                    return null;
                }
                period = term;
            }
            expectsName = !expectsName;
        }
        if (parts.isEmpty()) {
            return null;
        }
        SQLQueryMemberAccessEntry tail = null;
        if (expectsName) {
            parts.add(null);
            if (period != null) {
                tail = this.registerScopeItem(new SQLQueryMemberAccessEntry(period));
            }
        }
        return new SQLQueryComplexName(node, Collections.unmodifiableList(parts), expectsName ? 1 : 0, tail);
    }

    public record RowTypeField(@Nullable SQLQuerySymbolEntry name, @NotNull TypeReference type) {
    }

    @Nullable
    SQLQueryModelContent recognizeDml(@NotNull STMTreeNode statement) {
        for (STMTreeNode body : statement.findNonErrorChildren()) {
            SQLQueryModelContent dml = switch (body.getNodeKindId()) {
                case SQLStandardParser.RULE_deleteStatement -> SQLQueryDeleteModel.recognize(this, body);
                case SQLStandardParser.RULE_insertStatement -> SQLQueryInsertModel.recognize(this, body);
                case SQLStandardParser.RULE_updateStatement -> SQLQueryUpdateModel.recognize(this, body);
                case SQLStandardParser.RULE_mergeStatement -> SQLQueryMergeModel.recognize(this, body);
                default -> null;
            };
            if (dml != null) {
                STMTreeNode with = statement.findFirstChildOfName(STMKnownRuleNames.withClause);
                return with == null ? dml : SQLQueryDmlWithModel.recognize(this, statement, with, dml);
            }
        }
        return null;
    }

    /** Immutable recognition result; an empty nameParts list forbids structural object lookup. */
    public record TypeReference(
        @NotNull String spelling,
        @NotNull String baseSpelling,
        @NotNull List<String> nameParts,
        @NotNull List<String> modifiers,
        @NotNull STMTreeNode syntax,
        @Nullable SQLQueryComplexName qualifiedName,
        @NotNull String fullSpelling,
        int arrayDimensions,
        @NotNull List<RowTypeField> fields,
        @Nullable TypeReference elementType
    ) {
        public TypeReference(
            @NotNull String spelling, @NotNull String baseSpelling, @NotNull List<String> nameParts,
            @NotNull List<String> modifiers, @NotNull STMTreeNode syntax, @Nullable SQLQueryComplexName qualifiedName,
            @NotNull String fullSpelling, int arrayDimensions, @NotNull List<RowTypeField> fields
        ) {
            this(spelling, baseSpelling, nameParts, modifiers, syntax, qualifiedName, fullSpelling, arrayDimensions, fields, null);
        }

        public TypeReference(
            @NotNull String spelling, @NotNull String baseSpelling, @NotNull List<String> nameParts,
            @NotNull List<String> modifiers, @NotNull STMTreeNode syntax, @Nullable SQLQueryComplexName qualifiedName,
            @NotNull String fullSpelling
        ) {
            this(spelling, baseSpelling, nameParts, modifiers, syntax, qualifiedName, fullSpelling, 0, List.of());
        }

        public TypeReference(
            @NotNull String spelling, @NotNull String baseSpelling, @NotNull List<String> nameParts,
            @NotNull List<String> modifiers, @NotNull STMTreeNode syntax, @Nullable SQLQueryComplexName qualifiedName
        ) {
            this(spelling, baseSpelling, nameParts, modifiers, syntax, qualifiedName,
                modifiers.isEmpty() || spelling.toUpperCase(Locale.ROOT).endsWith(
                    (" " + String.join(" ", modifiers)).toUpperCase(Locale.ROOT))
                    ? spelling : spelling + " " + String.join(" ", modifiers));
        }
    }

    @NotNull
    public TypeReference collectTypeReference(@NotNull STMTreeNode node) {
        String targetRule = STMKnownRuleNames.castTarget;
        STMTreeNode target = node.getNodeName().equals(targetRule) ? node : node.findFirstChildOfName(targetRule);
        if (target != null) {
            TypeReference base = this.collectBaseTypeReference(target);
            int dimensions = target.findChildrenOfName(STMKnownRuleNames.castArrayDimension).size();
            TypeReference element = new TypeReference(base.spelling(), base.baseSpelling(), base.nameParts(), base.modifiers(), target,
                base.qualifiedName(), base.fullSpelling(), dimensions, base.fields(), base.elementType());
            STMTreeNode suffix = node.findFirstChildOfName(STMKnownRuleNames.mysqlCastArraySuffix);
            if (suffix == null) {
                return element;
            }
            String spelling = element.fullSpelling() + "[]".repeat(dimensions) + " " + suffix.getTextContent();
            return new TypeReference(spelling, STMKnownRuleNames.ARRAY_TERM, List.of(), List.of(), node, null, spelling,
                0, List.of(), element);
        }
        return this.collectBaseTypeReference(node);
    }

    @NotNull
    private TypeReference collectBaseTypeReference(@NotNull STMTreeNode node) {
        List<String> modifiers = this.collectTypeModifiers(node);
        STMTreeNode type = node.getNodeName().equals(STMKnownRuleNames.dataType)
            ? node : node.findFirstChildOfName(STMKnownRuleNames.dataType);
        if (type == null) {
            String googleSqlType = STMKnownRuleNames.googleSqlType;
            type = node.getNodeKindId() == SQLStandardParser.RULE_googleSqlType ? node : node.findFirstChildOfName(googleSqlType);
            if (type == null) {
                String pairedType = STMKnownRuleNames.googleSqlPairedType;
                type = node.getNodeKindId() == SQLStandardParser.RULE_googleSqlPairedType ? node : node.findFirstChildOfName(pairedType);
            }
        }
        STMTreeNode literalPrefix = node.findFirstChildOfName(STMKnownRuleNames.typedLiteralDataType);
        if (literalPrefix != null) {
            type = literalPrefix;
        }
        if (type == null) {
            STMTreeNode row = node.findFirstChildOfName(STMKnownRuleNames.castRowType);
            if (row != null) {
                return this.collectCompositeTypeReference(row, "ROW", SQLStandardParser.RULE_castRowField, modifiers);
            }
            return new TypeReference("UNKNOWN", "UNKNOWN", List.of(), modifiers, node, null);
        }
        STMTreeNode struct = type.findFirstChildOfName(STMKnownRuleNames.googleSqlStructType);
        if (struct == null) {
            struct = type.findFirstChildOfName(STMKnownRuleNames.googleSqlPairedStructType);
        }
        if (struct != null) {
            return this.collectCompositeTypeReference(struct, "STRUCT", SQLStandardParser.RULE_googleSqlStructField, modifiers);
        }
        STMTreeNode array = type.findFirstChildOfName(STMKnownRuleNames.googleSqlArrayType);
        if (array == null) {
            array = type.findFirstChildOfName(STMKnownRuleNames.googleSqlPairedArrayType);
        }
        if (array != null) {
            return this.collectGoogleSqlArrayType(array);
        }
        STMTreeNode pairedRange = type.findFirstChildOfName(STMKnownRuleNames.googleSqlPairedRangeType);
        if (pairedRange != null) {
            String spelling = googleSqlTypeSpelling(pairedRange);
            return new TypeReference(spelling, spelling, List.of(), modifiers, pairedRange, null);
        }
        STMTreeNode datetime = type.findFirstChildOfName(STMKnownRuleNames.datetimeType);
        STMTreeNode owner = datetime == null ? type : datetime;
        String base = owner.findNonErrorChildren().stream()
            .filter(child -> !child.getNodeName().equals(STMKnownRuleNames.typeArguments)
                && !child.getNodeName().equals(STMKnownRuleNames.typedLiteralPrecision)
                && !child.getNodeName().equals(STMKnownRuleNames.typedLiteralTypeModifiers)
                && child.getNodeKindId() != SQLStandardParser.RULE_xmlTypeModifier
                && child.getNodeKindId() != SQLStandardParser.RULE_oracleCharacterLength
                && child.getNodeKindId() != SQLStandardParser.RULE_largeObjectLength
                && child.getNodeKindId() != SQLStandardParser.RULE_googleSqlTypeParameters)
            .map(STMTreeNode::getTextContent).collect(Collectors.joining(" ")).trim();
        if (base.isEmpty()) {
            base = type.getTextContent();
        }
        List<String> parts = new ArrayList<>();
        STMTreeNode qualified = type.findFirstChildOfName(
            literalPrefix == null ? STMKnownRuleNames.qualifiedName : STMKnownRuleNames.typedLiteralName);
        if (qualified == null && literalPrefix != null) {
            qualified = type.findFirstChildOfName(STMKnownRuleNames.qualifiedTypedLiteralName);
        }
        STMTreeNode head = owner.findFirstNonErrorChild();
        SQLQueryComplexName qualifiedName;
        if (qualified != null) {
            qualifiedName = this.collectQualifiedName(qualified);
        } else if (head != null && head.getPayload() instanceof Token token && switch (token.getType()) {
            case SQLStandardLexer.XML, SQLStandardLexer.VARCHAR2, SQLStandardLexer.BLOB, SQLStandardLexer.CLOB, SQLStandardLexer.NCLOB -> true;
            default -> false;
        }) {
            qualified = head;
            qualifiedName = new SQLQueryComplexName(head, List.of(this.collectUnstructuredName(head)), 0, null);
        } else {
            qualifiedName = null;
        }
        if (qualifiedName != null) {
            // Structural type lookup needs a complete, dot-separated identifier path.
            if (qualifiedName.invalidPartsCount == 0 && !qualifiedName.parts.isEmpty()
                && isCompleteTypeSyntax(qualified)) {
                parts.addAll(qualifiedName.stringParts);
                // A modifier within dataType extends an unquoted single-word type, not a schema or quoted identifier.
                String continuation = type.findChildrenOfName(STMKnownRuleNames.typeModifier).stream()
                    .map(STMTreeNode::getTextContent).collect(Collectors.joining(" "));
                if (!continuation.isEmpty() && parts.size() == 1
                    && !dialect.isQuotedIdentifier(qualifiedName.parts.getFirst().getRawName())) {
                    parts.set(parts.size() - 1, qualified.getTextContent().toUpperCase(Locale.ROOT)
                        + " " + continuation.toUpperCase(Locale.ROOT));
                } else if (parts.size() == 1 && dialect.isQuotedIdentifier(qualifiedName.parts.getFirst().getRawName())) {
                    parts.set(0, qualified.getTextContent());
                }
            }
        } else if (head instanceof SQLStandardParser.LargeObjectTypeNameContext lob) {
            base = lob.findNonErrorChildren().stream().map(STMTreeNode::getTextContent).collect(Collectors.joining(" "));
            parts.add(base.toUpperCase(Locale.ROOT));
        } else if (literalPrefix != null || datetime != null || head != null
            && (head.getTextContent().equalsIgnoreCase("CHARACTER") || head.getTextContent().equalsIgnoreCase("NATIONAL"))) {
            parts.add(base.toUpperCase(Locale.ROOT));
        }
        if (!isCompleteTypeSyntax(type) || type.findFirstChildOfName(STMKnownRuleNames.characterSetSpecification) != null) {
            parts.clear();
        }
        String outer = node == type ? "" : node.findChildrenOfName(STMKnownRuleNames.typeModifier).stream()
            .map(STMTreeNode::getTextContent).collect(Collectors.joining(" "));
        String fullSpelling = type.getTextContent() + (outer.isEmpty() ? "" : " " + outer);
        String spelling = withoutInnerTypeModifiers(type);
        return new TypeReference(spelling, base, List.copyOf(parts), modifiers, node, qualifiedName, fullSpelling);
    }

    @NotNull
    private TypeReference collectCompositeTypeReference(
        @NotNull STMTreeNode node, @NotNull String base, int fieldRule, @NotNull List<String> modifiers
    ) {
        List<RowTypeField> fields = node.findNonErrorChildren().stream()
            .filter(field -> field.getNodeKindId() == fieldRule
                || field.getNodeKindId() == SQLStandardParser.RULE_googleSqlPairedStructField)
            .map(field -> new RowTypeField(this.collectConstructorLabel(field), this.collectTypeReference(field)))
            .toList();
        String spelling = googleSqlTypeSpelling(node);
        return new TypeReference(spelling, base, List.of(), modifiers, node, null, spelling, 0, fields);
    }

    @NotNull
    private TypeReference collectGoogleSqlArrayType(@NotNull STMTreeNode node) {
        String spelling = googleSqlTypeSpelling(node);
        STMTreeNode element = node.findFirstChildOfName(STMKnownRuleNames.googleSqlType);
        if (element == null) {
            element = node.findFirstChildOfName(STMKnownRuleNames.googleSqlPairedType);
        }
        return new TypeReference(spelling, STMKnownRuleNames.ARRAY_TERM, List.of(), List.of(), node, null, spelling, 0,
            List.of(), element == null ? null : this.collectTypeReference(element));
    }

    @NotNull
    private static String googleSqlTypeSpelling(@NotNull STMTreeNode node) {
        String spelling = node.getTextContent();
        // The second character of the shift token belongs to the enclosing type.
        return switch (node.getNodeKindId()) {
            case SQLStandardParser.RULE_googleSqlPairedStructType, SQLStandardParser.RULE_googleSqlPairedArrayType,
                 SQLStandardParser.RULE_googleSqlPairedRangeType -> spelling.endsWith(">>")
                ? spelling.substring(0, spelling.length() - 1) : spelling;
            default -> spelling;
        };
    }

    /** Remove only modifier syntax ranges; punctuation and argument text remain in their original order. */
    @NotNull
    private static String withoutInnerTypeModifiers(@NotNull STMTreeNode type) {
        List<STMTreeNode> innerModifiers = type.findChildrenOfName(STMKnownRuleNames.typeModifier);
        String text = type.getTextContent();
        if (innerModifiers.isEmpty()) {
            return text;
        }
        int start = type.getRealInterval().a;
        int position = 0;
        StringBuilder spelling = new StringBuilder(text.length());
        for (STMTreeNode modifier : innerModifiers) {
            int from = modifier.getRealInterval().a - start;
            int to = modifier.getRealInterval().b - start + 1;
            if (from < position || to > text.length()) {
                continue;
            }
            spelling.append(text, position, from);
            // The gap preceding a modifier belongs to that modifier, not to the preceding name or arguments.
            while (!spelling.isEmpty() && Character.isWhitespace(spelling.charAt(spelling.length() - 1))) {
                spelling.setLength(spelling.length() - 1);
            }
            position = to;
        }
        spelling.append(text, position, text.length());
        return spelling.toString();
    }

    private static boolean isCompleteTypeSyntax(@NotNull STMTreeNode node) {
        if (STMKnownRuleNames.typeArguments.equals(node.getNodeName()) &&
            node.findLastChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM) == null) {
            return false;
        }
        return !node.hasErrorChildren() && !node.getTextContent().isBlank()
            && node.getChildren().stream().allMatch(SQLQueryModelRecognizer::isCompleteTypeSyntax);
    }

    /** Collect dialect-supported type modifiers in source order, preserving duplicates. */
    @NotNull
    public List<String> collectTypeModifiers(@NotNull STMTreeNode node) {
        Set<String> accepted = this.dialect.getDialectFeatures().getTypeModifierKeywords().stream()
            .map(keyword -> keyword.toUpperCase(Locale.ROOT))
            .collect(Collectors.toSet());
        STMTreeNode type = node.getNodeName().equals(STMKnownRuleNames.dataType)
            ? node : node.findFirstChildOfName(STMKnownRuleNames.dataType);
        List<STMTreeNode> modifierNodes = new ArrayList<>();
        if (type != null) {
            modifierNodes.addAll(type.findChildrenOfName(STMKnownRuleNames.typeModifier));
        }
        if (node != type) {
            modifierNodes.addAll(node.findChildrenOfName(STMKnownRuleNames.typeModifier));
        }
        return modifierNodes.stream()
            .map(modifier -> modifier.getTextContent().trim().toUpperCase(Locale.ROOT))
            .filter(accepted::contains)
            .toList();
    }

    /** Collect dialect-supported parameter signature modifiers in source order. */
    @NotNull
    public List<String> collectSignatureModifiers(@NotNull STMTreeNode node) {
        return node.findChildrenOfName(STMKnownRuleNames.signatureModifier).stream()
            .map(modifier -> modifier.getTextContent().toUpperCase(Locale.ROOT))
            .filter(this.dialect.getDialectFeatures().getSignatureModifierKeywords()::contains)
            .toList();
    }

    @NotNull
    public SQLQueryValueExpression collectKnownValueExpression(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        SQLQueryValueExpression result = switch (node.getNodeKindId()) {
            case SQLStandardParser.RULE_dialectKnownValue -> this.collectDialectKnownValue(node);
            case SQLStandardParser.RULE_extractExpression -> this.collectExtractExpression(node, scope);
            case SQLStandardParser.RULE_lambdaCallArgument -> this.collectLambdaArgument(
                (SQLStandardParser.LambdaCallArgumentContext) node
            );
            case SQLStandardParser.RULE_functionCallExpression -> {
                SQLQueryValueFunctionExpression call = this.collectFunctionCall(node, false);
                STMTreeNode over = node.findFirstChildOfName(STMKnownRuleNames.overClause);
                if (over == null) {
                    yield call;
                }
                STMTreeNode nthValueFrom = node.findFirstChildOfName(STMKnownRuleNames.nthValueFromClause);
                SQLQueryValueWindowExpression.From from = null;
                if (nthValueFrom != null) {
                    if (hasDirectToken(nthValueFrom, SQLStandardLexer.FIRST)) {
                        from = SQLQueryValueWindowExpression.From.FIRST;
                    } else if (hasDirectToken(nthValueFrom, SQLStandardLexer.LAST)) {
                        from = SQLQueryValueWindowExpression.From.LAST;
                    }
                }
                List<SQLQueryValueExpression> modifiers = new ArrayList<>();
                STMTreeNode nullTreatment = node.findFirstChildOfName(STMKnownRuleNames.nullTreatment);
                if (nullTreatment != null && hasDirectToken(nullTreatment, SQLStandardLexer.NULLS)) {
                    if (hasDirectToken(nullTreatment, SQLStandardLexer.IGNORE)) {
                        modifiers.add(new SQLQueryValueNullTreatmentExpression(
                            nullTreatment, SQLQueryValueNullTreatmentExpression.Mode.IGNORE, true
                        ));
                    } else if (hasDirectToken(nullTreatment, SQLStandardLexer.RESPECT)) {
                        modifiers.add(new SQLQueryValueNullTreatmentExpression(
                            nullTreatment, SQLQueryValueNullTreatmentExpression.Mode.RESPECT, true
                        ));
                    }
                }
                modifiers.add(this.collectOverClause(over));
                yield new SQLQueryValueWindowExpression(node, call, modifiers, from);
            }
            case SQLStandardParser.RULE_subquery -> {
                STMTreeNode parent = node.getParentNode();
                boolean scalar = parent == null || switch (parent.getNodeKindId()) {
                    case SQLStandardParser.RULE_tableSubquery -> false;
                    case SQLStandardParser.RULE_scalarSubquery -> this.dialect.getDialectFeatures().usesScalarSubqueryForBareMatch()
                        || !isDirectBareMatchOperand(parent);
                    default -> true;
                };
                yield new SQLQueryValueSubqueryExpression(node, this.collectQueryExpression(node), scalar);
            }
            case SQLStandardParser.RULE_inPredicateTable -> {
                STMTreeNode table = node.findFirstChildOfName(STMKnownRuleNames.tableName);
                yield table == null ? null : new SQLQueryValueSubqueryExpression(node, this.collectTableReference(table, false), false);
            }
            case SQLStandardParser.RULE_columnReference -> this.collectColumnReferenceExpression(node, false);
            case SQLStandardParser.RULE_sequenceNextValue -> {
                STMTreeNode name = node.findFirstChildOfName(STMKnownRuleNames.qualifiedName);
                yield new SQLQueryValueReferenceExpression(node, false, name == null ? null : this.collectQualifiedName(name), true);
            }
            case SQLStandardParser.RULE_connectByRootExpression -> {
                STMTreeNode operand = node.findFirstChildOfName(STMKnownRuleNames.factor);
                yield operand == null ? null : new SQLQueryValueOperatorExpression(node.getRealInterval(), node,
                    List.of(this.collectExpressionOperand(operand, scope)), SQLQueryValueOperatorExpression.Kind.CONNECT_BY_ROOT,
                    node.findFirstNonErrorChild());
            }
            case SQLStandardParser.RULE_arrayValueConstructor -> {
                STMTreeNode type = node.findFirstChildOfName(STMKnownRuleNames.googleSqlArrayType);
                STMTreeNode keyword = (type == null ? node : type).findFirstChildOfName(STMKnownRuleNames.ARRAY_TERM);
                SQLQuerySymbolEntry entry = keyword == null ? null : this.collectConstructorKeyword(keyword);
                yield this.collectArrayConstructor(node, node.findFirstChildOfName(STMKnownRuleNames.arrayElementList), entry,
                    type == null ? null : this.collectGoogleSqlArrayType(type), scope);
            }
            case SQLStandardParser.RULE_explicitRowConstructor,
                 SQLStandardParser.RULE_structValueConstructor,
                 SQLStandardParser.RULE_mapValueConstructor -> this.collectRecordConstructor(node, scope);
            case SQLStandardParser.RULE_valueReference -> this.collectValueReferenceExpression(node, scope, false);
            case SQLStandardParser.RULE_valueRefNestedExpr -> this.collectParenthesizedValue(node, scope, false);
            case SQLStandardParser.RULE_intervalExpressionBased -> {
                List<SQLQueryValueExpression> operands = node.findNonErrorChildren().stream()
                    .filter(child -> child.getNodeKindId() == SQLStandardParser.RULE_term
                        || child.getNodeKindId() == SQLStandardParser.RULE_characterValueExpression)
                    .map(child -> this.collectValueExpression(child, scope))
                    .toList();
                yield new SQLQueryValueFlattenedExpression(node, operands);
            }
            case SQLStandardParser.RULE_extractPrimary -> {
                STMTreeNode head = node.findFirstNonErrorChild();
                yield head == null ? null : this.collectPostfixExpression(node, collectPrimaryParts(node),
                    allowRows -> this.collectValueExpression(head, scope), scope, false);
            }
            case SQLStandardParser.RULE_specialFunctionCall -> this.collectSpecialFunctionCall(node);
            case SQLStandardParser.RULE_matchAgainstExpression -> this.collectMatchAgainstExpression(node, scope);
            case SQLStandardParser.RULE_jdbcFunctionEscape -> {
                STMTreeNode call = node.findFirstChildOfName(STMKnownRuleNames.functionCallExpression);
                if (call == null) {
                    call = node.findFirstChildOfName(STMKnownRuleNames.specialFunctionCall);
                }
                yield call == null ? null : this.collectKnownValueExpression(call, scope);
            }
            case SQLStandardParser.RULE_valueExpressionPrimary -> {
                STMTreeNode columnRef = node.findFirstChildOfName(STMKnownRuleNames.columnReference);
                if (columnRef != null) {
                    yield this.collectPostfixExpression(node, collectPrimaryParts(node),
                        allowRows -> this.collectColumnReferenceExpression(columnRef, allowRows), scope, false);
                }
                STMTreeNode valueExprNode = node.findFirstChildOfName(STMKnownRuleNames.valueExpressionAtom);
                if (valueExprNode == null) {
                    yield null;
                } else {
                    List<STMTreeNode> children = collectPrimaryParts(node);
                    yield this.collectPostfixExpression(node, children, allowRows -> {
                        STMTreeNode atom = valueExprNode.findFirstNonErrorChild();
                        if (allowRows && atom != null && atom.getNodeKindId() == SQLStandardParser.RULE_valueRefNestedExpr) {
                            return this.collectParenthesizedValue(atom, scope, true);
                        }
                        return this.collectValueExpression(valueExprNode, scope);
                    }, scope, false);
                }
            }
            case SQLStandardParser.RULE_castSpecification -> {
                STMTreeNode operand = node.findFirstChildOfName(STMKnownRuleNames.castOperand);
                STMTreeNode value = operand == null ? null : operand.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                yield new SQLQueryValueTypeCastExpression(node,
                    value == null ? new SQLQueryValueFlattenedExpression(node, Collections.emptyList()) : this.collectValueExpression(value, scope),
                    this.collectTypeReference(node),
                    node.findFirstChildOfName(STMKnownRuleNames.castKeyword),
                    node.findFirstChildOfName(STMKnownRuleNames.castFormatClause));
            }
            case SQLStandardParser.RULE_typedLiteral -> {
                STMTreeNode value = node.findLastNonErrorChild();
                yield new SQLQueryValueConstantExpression(node, value == null ? "" : value.getTextContent(),
                    SQLQueryExprType.UNKNOWN, this.collectTypeReference(node));
            }
            case SQLStandardParser.RULE_variableExpression -> {
                STMTreeNode varExprNode = node.findFirstNonErrorChild();
                if (varExprNode instanceof STMTreeTermNode varExprTermNode) {
                    String rawName = varExprTermNode.getTextContent();
                    yield switch (rawName.charAt(0)) {
                        case '@' -> new SQLQueryValueVariableExpression(
                            node,
                            this.registerSymbolEntry(node, rawName.substring(1), rawName, null),
                            SQLQueryValueVariableExpression.VariableExpressionKind.BATCH_VARIABLE,
                            rawName
                        );
                        case '$' -> new SQLQueryValueVariableExpression(
                            node,
                            this.registerSymbolEntry(node, rawName.substring(2, rawName.length() - 1), rawName, null),
                            SQLQueryValueVariableExpression.VariableExpressionKind.CLIENT_VARIABLE,
                            rawName
                        );
                        default -> {
                            log.debug("Unsupported term variable expression: " + node.getTextContent());
                            yield null;
                        }
                    };
                } else if (varExprNode != null) {
                    yield switch (varExprNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_namedParameter ->  {
                            STMTreeNode identifierNode = varExprNode.findLastNonErrorChild();
                            String name = identifierNode == null ? SQLConstants.QUESTION : identifierNode.getTextContent();
                            yield new SQLQueryValueVariableExpression(
                                node,
                                this.registerSymbolEntry(node, name, varExprNode.getTextContent(), null),
                                SQLQueryValueVariableExpression.VariableExpressionKind.CLIENT_PARAMETER,
                                varExprNode.getTextContent()
                            );
                        }
                        case SQLStandardParser.RULE_anonymouseParameter -> {
                            STMTreeNode markNode = varExprNode.findLastNonErrorChild();
                            String mark = markNode == null ? SQLConstants.QUESTION : markNode.getTextContent();
                            this.registerSymbolEntry(node, mark, mark, null);
                            yield new SQLQueryValueVariableExpression(
                                node,
                                null,
                                SQLQueryValueVariableExpression.VariableExpressionKind.CLIENT_PARAMETER,
                                varExprNode.getTextContent()
                            );
                        }
                        default -> {
                            log.debug("Unsupported variable expression: " + node.getTextContent());
                            yield null;
                        }
                    };
                } else {
                    yield null;
                }
            }
            case SQLStandardParser.RULE_columnIndex -> this.makeValueConstantExpression(node, SQLQueryExprType.NUMERIC);
            case SQLStandardParser.RULE_truthValue -> this.makeValueConstantExpression(node, SQLQueryExprType.BOOLEAN);
            case SQLStandardParser.RULE_unsignedNumericLiteral -> this.makeValueConstantExpression(node, SQLQueryExprType.NUMERIC);
            case SQLStandardParser.RULE_signedNumericLiteral -> this.makeValueConstantExpression(node, SQLQueryExprType.NUMERIC);
            case SQLStandardParser.RULE_hexadecimalLiteral -> this.makeValueConstantExpression(node,
                SQLQueryExprType.forPredefined(this.dialect.getDialectFeatures().getHexadecimalLiteralDataKind()));
            case SQLStandardParser.RULE_characterStringLiteral -> this.makeValueConstantExpression(node,
                this.dialect.getDialectFeatures().supportsPostgreSQLSymbolicOperators()
                    && (hasDirectToken(node, SQLStandardLexer.BitStringLiteral) || hasDirectToken(node, SQLStandardLexer.HexStringLiteral))
                        ? SQLQueryExprType.forPredefined(DBPDataKind.BINARY) : SQLQueryExprType.STRING);
            case SQLStandardParser.RULE_datetimeLiteral -> this.makeValueConstantExpression(node, SQLQueryExprType.DATETIME);
            default -> throw new UnsupportedOperationException("Unknown expression kind " + node.getNodeName());
        };
        return result != null ? result : new SQLQueryValueFlattenedExpression(node, Collections.emptyList());
    }

    @Nullable
    public SQLQuerySymbolEntry collectTargetVariableName(@NotNull STMTreeNode varExprNode) {
        // this is a subset of RULE_variableExpression handling above
        STMTreeNode varExprSubnode = varExprNode.findFirstNonErrorChild();
        if (varExprSubnode instanceof STMTreeTermNode varExprTermNode) {
            String rawName = varExprTermNode.getTextContent();
            return switch (rawName.charAt(0)) {
                case '@' -> this.registerSymbolEntry(varExprNode, rawName.substring(1), rawName, null);
                case '$' -> this.registerSymbolEntry(varExprNode, rawName.substring(2, rawName.length() - 1), rawName, null);
                default -> {
                    log.debug("Unsupported term variable expression: " + varExprNode.getTextContent());
                    yield null;
                }
            };
        } else {
            return null;
        }
    }

    @NotNull
    private SQLQueryValueExpression makeValueConstantExpression(@NotNull STMTreeNode node, @NotNull SQLQueryExprType type) {
        return new SQLQueryValueConstantExpression(node, node.getTextContent(), type);
    }

    @Nullable
    private SQLQueryValueExpression collectDialectKnownValue(@NotNull STMTreeNode syntaxNode) {
        SQLStandardParser.DialectKnownValueContext node = (SQLStandardParser.DialectKnownValueContext) syntaxNode;
        if (node.value == null || node.dialectKnownValueName() == null) {
            return null;
        }
        SQLStandardParser.DialectKnownValueNameContext name = node.dialectKnownValueName();
        SQLQuerySymbolEntry symbol = this.registerSymbolEntry(name, node.value.name(), name.getTextContent(), null);
        return new SQLQueryValueKnownValueExpression(node, symbol);
    }

    @FunctionalInterface
    private interface LazyExpr {
        @Nullable
        SQLQueryValueExpression getExpression(boolean rowRefAllowed);

        @NotNull
        static LazyExpr of(@NotNull SQLQueryValueExpression expr) {
            return b -> expr;
        }
    }

    @Nullable
    private SQLQueryValueExpression collectParenthesizedValue(
        @NotNull STMTreeNode node,
        @Nullable SQLQueryLexicalScope scope,
        boolean rowRefAllowed
    ) {
        STMTreeNode expression = node.findFirstChildOfName(STMKnownRuleNames.valueExpression);
        if (expression == null) {
            expression = node.findFirstChildOfName(STMKnownRuleNames.defaultSpecification);
            if (expression == null) {
                return null;
            }
        }
        STMTreeNode tail = node.findFirstChildOfName(STMKnownRuleNames.parenthesizedRowTail);
        if (tail != null) {
            List<SQLQueryValueExpression> operands = new ArrayList<>();
            operands.add(this.collectValueExpression(expression, scope));
            for (STMTreeNode element : tail.findChildrenOfName(STMKnownRuleNames.rowValueConstructorElement)) {
                operands.add(this.collectValueExpression(element, scope));
            }
            return new SQLQueryValueFlattenedExpression(node, operands);
        }
        if (rowRefAllowed) {
            STMTreeNode term = expression;
            while (term != null) {
                switch (term.getNodeKindId()) {
                    case SQLStandardParser.RULE_columnReference:
                        return this.collectColumnReferenceExpression(term, true);
                    case SQLStandardParser.RULE_valueReference:
                        return this.collectValueReferenceExpression(term, scope, true);
                    case SQLStandardParser.RULE_valueRefNestedExpr:
                        if (term.findFirstChildOfName(STMKnownRuleNames.parenthesizedRowTail) != null) {
                            term = null;
                            continue;
                        }
                        term = term.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                        continue;
                    default:
                        break;
                }
                term = term.getChildCount() == 1 ? term.findFirstNonErrorChild() : null;
            }
        }
        return this.collectValueExpression(expression, scope);
    }

    @NotNull
    private SQLQueryValueRecordConstructorExpression collectRecordConstructor(
        @NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope
    ) {
        List<SQLQueryValueExpression> operands = new ArrayList<>();
        Map<Integer, SQLQuerySymbolEntry> labels = new HashMap<>();
        SQLQuerySymbolEntry keyword = this.collectRecordConstructorKeyword(node);
        TypeReference type = null;
        var kind = switch (node.getNodeKindId()) {
            case SQLStandardParser.RULE_explicitRowConstructor -> SQLQueryValueRecordConstructorExpression.Kind.ROW;
            case SQLStandardParser.RULE_structValueConstructor -> SQLQueryValueRecordConstructorExpression.Kind.STRUCT;
            case SQLStandardParser.RULE_mapValueConstructor -> SQLQueryValueRecordConstructorExpression.Kind.MAP;
            default -> throw new IllegalArgumentException(node.getNodeName());
        };
        for (STMTreeNode child : node.findNonErrorChildren()) {
            switch (child.getNodeKindId()) {
                case SQLStandardParser.RULE_rowValueConstructorList -> {
                    for (STMTreeNode element : child.findChildrenOfName(STMKnownRuleNames.rowValueConstructorElement)) {
                        operands.add(this.collectValueExpression(element, scope));
                    }
                }
                case SQLStandardParser.RULE_googleSqlStructType -> {
                    keyword = this.collectRecordConstructorKeyword(child);
                    type = this.collectCompositeTypeReference(child, kind.name(), SQLStandardParser.RULE_googleSqlStructField, List.of());
                }
                case SQLStandardParser.RULE_valueExpression -> operands.add(this.collectValueExpression(child, scope));
                case SQLStandardParser.RULE_structValueField, SQLStandardParser.RULE_duckDbStructField -> {
                    SQLQuerySymbolEntry label = this.collectConstructorLabel(child);
                    STMTreeNode value = child.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                    if (value != null) {
                        if (label != null) {
                            labels.put(operands.size(), label);
                        }
                        operands.add(this.collectValueExpression(value, scope));
                    }
                }
                case SQLStandardParser.RULE_mapValueEntry -> {
                    STMTreeNode key = child.findFirstChildOfName(STMKnownRuleNames.mapValueKey);
                    if (key != null) {
                        this.collectConstructorOperand(key, operands, scope);
                    }
                    this.collectConstructorOperand(child, operands, scope);
                }
                default -> { }
            }
        }
        return new SQLQueryValueRecordConstructorExpression(node, kind, keyword, operands, labels, type);
    }

    private void collectConstructorOperand(
        @NotNull STMTreeNode node, @NotNull List<SQLQueryValueExpression> operands, @Nullable SQLQueryLexicalScope scope
    ) {
        STMTreeNode value = node.findFirstChildOfName(STMKnownRuleNames.valueExpression);
        if (value != null) {
            operands.add(this.collectValueExpression(value, scope));
        }
    }

    @Nullable
    private SQLQuerySymbolEntry collectRecordConstructorKeyword(@NotNull STMTreeNode node) {
        STMTreeNode first = node.findFirstNonErrorChild();
        if (first != null && first.getPayload() instanceof Token token
            && (token.getType() == SQLStandardLexer.ROW || token.getType() == SQLStandardLexer.STRUCT
                || token.getType() == SQLStandardLexer.MAP)) {
            return this.collectConstructorKeyword(first);
        }
        return null;
    }

    @NotNull
    private SQLQuerySymbolEntry collectConstructorKeyword(@NotNull STMTreeNode keyword) {
        String text = keyword.getTextContent();
        return this.registerSymbolEntry(keyword, text.toUpperCase(Locale.ROOT), text, null);
    }

    @Nullable
    private SQLQuerySymbolEntry collectConstructorLabel(@NotNull STMTreeNode field) {
        STMTreeNode name = field.findFirstChildOfName(STMKnownRuleNames.identifier);
        SQLQuerySymbolEntry entry = name == null ? null : this.collectIdentifier(name, null);
        if (entry == null && field.getNodeKindId() == SQLStandardParser.RULE_duckDbStructField) {
            STMTreeNode term = field.findFirstNonErrorChild();
            if (term != null && term.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.StringLiteralContent) {
                String rawName = term.getTextContent();
                entry = this.registerSymbolEntry(term, rawName.substring(1, rawName.length() - 1).replace("''", "'"), rawName, null);
            }
        }
        return entry;
    }

    @NotNull
    private SQLQueryValueArrayConstructorExpression collectArrayConstructor(
        @NotNull STMTreeNode syntaxNode,
        @Nullable STMTreeNode list,
        @Nullable SQLQuerySymbolEntry arrayKeyword,
        @Nullable TypeReference declaredType,
        @Nullable SQLQueryLexicalScope scope
    ) {
        List<SQLQueryValueExpression> elements = new ArrayList<>();
        if (list != null) {
            for (STMTreeNode child : list.findNonErrorChildren()) {
                switch (child.getNodeKindId()) {
                    case SQLStandardParser.RULE_valueExpression -> {
                        STMTreeNode nullLiteral = findArrayNullLiteral(child);
                        elements.add(nullLiteral == null
                            ? this.collectValueExpression(child, scope)
                            : this.makeValueConstantExpression(nullLiteral, SQLQueryExprType.UNKNOWN));
                    }
                    case SQLStandardParser.RULE_arrayElementList ->
                        elements.add(this.collectArrayConstructor(child, child, arrayKeyword, null, scope));
                    default -> {
                    }
                }
            }
        }
        return new SQLQueryValueArrayConstructorExpression(syntaxNode, arrayKeyword, elements, declaredType);
    }

    @Nullable
    private static STMTreeNode findArrayNullLiteral(@NotNull STMTreeNode expression) {
        STMTreeNode node = expression;
        // Only unwrap syntax wrappers and plain parentheses; operators, casts and tuples are separate expressions.
        while (node != null && !node.hasErrorChildren()) {
            if (node.getNodeKindId() == SQLStandardParser.RULE_nullSpecification) {
                return node;
            }
            if (node.getNodeKindId() == SQLStandardParser.RULE_valueRefNestedExpr && node.getChildCount() == 3) {
                node = node.findFirstChildOfName(STMKnownRuleNames.valueExpression);
            } else {
                node = node.getChildCount() == 1 ? node.findFirstNonErrorChild() : null;
            }
        }
        return null;
    }

    private static boolean isBooleanOperator(@NotNull STMTreeNode node) {
        return switch (node.getNodeKindId()) {
            case SQLStandardParser.RULE_existsPredicate -> true;
            case SQLStandardParser.RULE_rowValuePredicate -> node.findNonErrorChildren().size() > 1;
            case SQLStandardParser.RULE_valueExpression -> hasDirectToken(node, SQLStandardLexer.OR);
            case SQLStandardParser.RULE_booleanXorTerm -> hasDirectToken(node, SQLStandardLexer.XOR);
            case SQLStandardParser.RULE_booleanTerm -> hasDirectToken(node, SQLStandardLexer.AND)
                || hasDirectToken(node, SQLStandardLexer.DoubleAmpersand);
            case SQLStandardParser.RULE_booleanFactor -> hasDirectToken(node, SQLStandardLexer.NOT);
            default -> false;
        };
    }

    @NotNull
    private SQLQueryValueExpression collectMatchAgainstExpression(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        List<SQLQueryValueExpression> operands = new ArrayList<>();
        for (STMTreeNode child : node.findNonErrorChildren()) {
            if (child.getNodeKindId() == SQLStandardParser.RULE_columnReference
                || child.getNodeKindId() == SQLStandardParser.RULE_characterValueExpression) {
                operands.add(this.collectExpressionOperand(child, scope));
            }
        }
        return new SQLQueryValueOperatorExpression(node.getRealInterval(), node, operands,
            SQLQueryValueOperatorExpression.Kind.FULL_TEXT_MATCH, node.findFirstNonErrorChild());
    }

    @Nullable
    private SQLQueryValueExpression tryCollectScalarOperation(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        int rule = node.getNodeKindId();
        if (rule == SQLStandardParser.RULE_characterValueExpression && node.getChildCount() > 1) {
            List<STMTreeNode> children = node.findNonErrorChildren();
            SQLQueryValueExpression value = this.collectExpressionOperand(children.getFirst(), scope);
            for (STMTreeNode operation : children.subList(1, children.size())) {
                List<STMTreeNode> parts = operation.findNonErrorChildren();
                if (parts.size() == 2) {
                    SQLQueryValueExpression right = this.collectExpressionOperand(parts.getLast(), scope);
                    var kind = operation.getNodeKindId() == SQLStandardParser.RULE_postgreSQLPredicateOperation
                        ? SQLQueryValueOperatorExpression.Kind.PREDICATE : SQLQueryValueOperatorExpression.Kind.DISTANCE;
                    value = new SQLQueryValueOperatorExpression(new Interval(value.getInterval().a, right.getInterval().b),
                        node, List.of(value, right), kind, parts.getFirst());
                }
            }
            return value;
        }
        if (rule == SQLStandardParser.RULE_valueExpression) {
            STMTreeNode tail = node.findFirstChildOfName(STMKnownRuleNames.conditionalTail);
            if (tail == null) {
                return null;
            }
            STMTreeNode yes = tail.findFirstChildOfName(STMKnownRuleNames.conditionalThenExpression);
            STMTreeNode no = tail.findFirstChildOfName(STMKnownRuleNames.valueExpression);
            List<SQLQueryValueExpression> conditions = node.findChildrenOfName(STMKnownRuleNames.booleanXorTerm)
                .stream().map(child -> this.collectExpressionOperand(child, scope)).toList();
            if (yes == null || no == null || conditions.isEmpty()) {
                return null;
            }
            SQLQueryValueExpression condition = conditions.size() == 1 ? conditions.getFirst() : new SQLQueryValueOperatorExpression(
                new Interval(conditions.getFirst().getInterval().a, conditions.getLast().getInterval().b), node, conditions,
                SQLQueryValueOperatorExpression.Kind.PREDICATE, null
            );
            return new SQLQueryValueOperatorExpression(node.getRealInterval(), node,
                List.of(condition, this.collectExpressionOperand(yes, scope), this.collectValueExpression(no, scope)),
                SQLQueryValueOperatorExpression.Kind.CONDITIONAL, tail.findFirstNonErrorChild());
        }
        switch (rule) {
            case SQLStandardParser.RULE_valueExpressionPrimaryBased, SQLStandardParser.RULE_valueExpressionPrimarySignedBased,
                 SQLStandardParser.RULE_extractExpressionBased, SQLStandardParser.RULE_extractExpressionSignedBased,
                 SQLStandardParser.RULE_numericValueExpression, SQLStandardParser.RULE_term, SQLStandardParser.RULE_factor -> { }
            default -> { return null; }
        }
        List<STMTreeNode> children = node.findNonErrorChildren();
        if (children.size() < 2) {
            return null;
        }
        STMTreeNode tail = node.findFirstChildOfName(STMKnownRuleNames.scalarOperationTail);
        if (tail != null && tail.findNonErrorChildren().stream().anyMatch(n ->
            n.getNodeKindId() == SQLStandardParser.RULE_intervalOperation || n.getNodeKindId() == SQLStandardParser.RULE_intervalOperation2)) {
            return null; // Preserve the interval path and its existing best-effort semantic traversal.
        }
        int i = 0;
        while (i < children.size() && children.get(i).getNodeKindId() == SQLStandardParser.RULE_unaryScalarOperator) {
            i++;
        }
        if (i == children.size()) {
            return null;
        }
        SQLQueryValueExpression value = this.collectExpressionOperand(children.get(i), scope);
        for (int j = i - 1; j >= 0; j--) {
            STMTreeNode op = children.get(j);
            STMTreeNode marker = op.findFirstNonErrorChild();
            var kind = marker != null && marker.getPayload() instanceof Token token ? switch (token.getType()) {
                case SQLStandardLexer.ExclamationMark -> SQLQueryValueOperatorExpression.Kind.PREDICATE;
                case SQLStandardLexer.PRIOR -> SQLQueryValueOperatorExpression.Kind.PRIOR;
                default -> SQLQueryValueOperatorExpression.Kind.NUMERIC;
            } : SQLQueryValueOperatorExpression.Kind.NUMERIC;
            value = new SQLQueryValueOperatorExpression(new Interval(op.getRealInterval().a, value.getInterval().b),
                node, List.of(value), kind, kind == SQLQueryValueOperatorExpression.Kind.PRIOR ? marker : op);
        }
        List<STMTreeNode> operations = tail == null ? children.subList(i + 1, children.size()) : tail.findNonErrorChildren();
        for (STMTreeNode step : operations) {
            switch (step.getNodeKindId()) {
                case SQLStandardParser.RULE_additiveOperation, SQLStandardParser.RULE_multiplicativeOperation,
                     SQLStandardParser.RULE_concatenationOperation, SQLStandardParser.RULE_bitwiseOperation -> {
                    List<STMTreeNode> parts = step.findNonErrorChildren();
                    if (parts.size() > 1) {
                        SQLQueryValueExpression right = this.collectExpressionOperand(parts.getLast(), scope);
                        STMTreeNode operator = parts.getFirst();
                        var kind = switch (step.getNodeKindId()) {
                            case SQLStandardParser.RULE_concatenationOperation -> SQLQueryValueOperatorExpression.Kind.CONCATENATION;
                            case SQLStandardParser.RULE_bitwiseOperation -> operator.getPayload() instanceof Token token
                                && (token.getType() == SQLStandardLexer.ShiftLeft || token.getType() == SQLStandardLexer.ShiftRight)
                                && this.dialect.getDialectFeatures().supportsPostgreSQLSymbolicOperators()
                                    ? SQLQueryValueOperatorExpression.Kind.POSTGRESQL_SHIFT : SQLQueryValueOperatorExpression.Kind.NUMERIC;
                            default -> SQLQueryValueOperatorExpression.Kind.NUMERIC;
                        };
                        value = new SQLQueryValueOperatorExpression(new Interval(value.getInterval().a, right.getInterval().b),
                            node, List.of(value, right), kind, operator);
                    }
                }
                default -> { }
            }
        }
        return value;
    }

    @NotNull
    public SQLQueryValueExpression collectExpressionOperand(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        STMTreeNode child = node;
        while (child.getChildCount() == 1 && child.findFirstNonErrorChild() != null
            && !knownRecognizableValueExpressionNames.contains(child.getNodeName())
            && child.getNodeKindId() != SQLStandardParser.RULE_valueExpressionPrimary) {
            child = child.findFirstNonErrorChild();
        }
        SQLQueryValueExpression scalar = this.tryCollectScalarOperation(child, scope);
        if (scalar != null) {
            return scalar;
        }
        return child.getNodeKindId() == SQLStandardParser.RULE_valueExpressionPrimary
            || knownRecognizableValueExpressionNames.contains(child.getNodeName())
            ? this.collectKnownValueExpression(child, scope) : this.collectValueExpression(child, scope);
    }

    @Nullable
    private SQLQueryValueExpression collectSpecialFunctionCall(@NotNull STMTreeNode node) {
        STMTreeNode form = node.findFirstNonErrorChild();
        if (form == null) {
            return null;
        }
        SQLQueryValueSpecialCallExpression call = switch (form.getNodeKindId()) {
            case SQLStandardParser.RULE_specialStringCall -> SQLQueryValueSpecialCallExpression.StringCall.recognize(form, this);
            case SQLStandardParser.RULE_sqlXmlCall -> SQLQueryValueSpecialCallExpression.XmlCall.recognize(form, this);
            case SQLStandardParser.RULE_jsonQueryCall -> SQLQueryValueSpecialCallExpression.JsonQueryCall.recognize(form, this);
            case SQLStandardParser.RULE_jsonConstructorCall -> SQLQueryValueSpecialCallExpression.JsonConstructorCall.recognize(form, this);
            default -> null;
        };
        STMTreeNode over = node.findFirstChildOfName(STMKnownRuleNames.overClause);
        return call == null || over == null ? call : new SQLQueryValueWindowExpression(node, call, List.of(this.collectOverClause(over)));
    }

    @NotNull
    private static List<STMTreeNode> collectPrimaryParts(@NotNull STMTreeNode node) {
        return node.findNonErrorChildren().stream()
            .map(child -> child.getNodeKindId() == SQLStandardParser.RULE_valueExpressionSuffix ? child.findFirstNonErrorChild() : child)
            .filter(Objects::nonNull)
            .map(child -> child.getNodeKindId() == SQLStandardParser.RULE_valueExpressionNonMemberSuffix
                ? child.findFirstNonErrorChild() : child)
            .filter(Objects::nonNull)
            .toList();
    }

    private static boolean hasDirectToken(@NotNull STMTreeNode node, int type) {
        return node.findNonErrorChildren().stream().anyMatch(child ->
            child.getPayload() instanceof Token token && token.getType() == type
        );
    }

    private static boolean isDirectBareMatchOperand(@NotNull STMTreeNode scalarSubquery) {
        // A grouped expression, operator or suffix introduces other children before the MATCH operand's root.
        for (STMTreeNode node = scalarSubquery.getParentNode(); node != null && node.getChildCount() == 1; node = node.getParentNode()) {
            if (node.getNodeKindId() == SQLStandardParser.RULE_characterValueExpression) {
                STMTreeNode predicate = node.getParentNode();
                return predicate != null && predicate.getNodeKindId() == SQLStandardParser.RULE_matchPredicate
                    && hasDirectToken(predicate, SQLStandardLexer.MATCH);
            }
        }
        return false;
    }

    @NotNull
    private SQLQueryValueExpression collectValueReferenceExpression(
        @NotNull STMTreeNode node,
        @Nullable SQLQueryLexicalScope scope,
        boolean rowRefAllowed
    ) {
        List<STMTreeNode> subnodes = node.findNonErrorChildren();
        LazyExpr expr;
        if (subnodes.size() > 0) {
            STMTreeNode head = subnodes.get(0);
            expr = switch (head.getNodeKindId()) {
                case SQLStandardParser.RULE_columnReference -> b -> this.collectColumnReferenceExpression(head, b);
                default -> {
                    log.debug("Value reference expression expected while facing with " + head.getNodeName());
                    yield null;
                }
            };
        } else {
            expr = null;
        }

        return this.collectPostfixExpression(node, subnodes, expr, scope, rowRefAllowed);
    }

    @NotNull
    private SQLQueryValueExpression collectPostfixExpression(
        @NotNull STMTreeNode node,
        @NotNull List<STMTreeNode> subnodes,
        @Nullable LazyExpr expr,
        @Nullable SQLQueryLexicalScope scope,
        boolean rowRefAllowed
    ) {
        if (expr != null && subnodes.size() > 1) {
            int rangeStart = node.getRealInterval().a;
            for (int i = 1; i < subnodes.size(); ) {
                STMTreeNode step = subnodes.get(i);
                Interval range = new Interval(rangeStart, step.getRealInterval().b);
                expr = switch (step.getNodeKindId()) {
                    case SQLStandardParser.RULE_oracleOuterJoinMarker -> {
                        i++;
                        yield expr;
                    }
                    case SQLStandardParser.RULE_valueRefIndexingStep -> {
                        List<SQLQueryValueIndexingExpression.IndexStep> steps = new ArrayList<>();
                        while (
                            i < subnodes.size() &&
                            (step = subnodes.get(i)).getNodeKindId() == SQLStandardParser.RULE_valueRefIndexingStep
                        ) {
                            steps.add(this.collectIndexStep(step, scope));
                            i++;
                        }
                        Interval indexingRange = new Interval(rangeStart, subnodes.get(i - 1).getRealInterval().b);
                        SQLQueryValueExpression owner = expr.getExpression(false);
                        yield owner == null ? expr : LazyExpr.of(new SQLQueryValueIndexingExpression(indexingRange, node, owner, steps));
                    }
                    case SQLStandardParser.RULE_valueRefMemberStep -> {
                        i++;
                        STMTreeNode periodNode = step.findLastChildOfName(STMKnownRuleNames.PERIOD_TERM);
                        STMTreeNode memberNameNode = step.findLastChildOfName(STMKnownRuleNames.identifier);
                        SQLQuerySymbolEntry memberName = memberNameNode == null ? null : this.collectIdentifier(memberNameNode, periodNode);
                        SQLQueryMemberAccessEntry memberAccessEntry = memberName != null ? memberName.getMemberAccess()
                            : this.registerScopeItem(new SQLQueryMemberAccessEntry(periodNode));
                        SQLQueryValueExpression owner = expr.getExpression(true);
                        yield owner == null ? expr : LazyExpr.of(new SQLQueryValueMemberExpression(
                            range,
                            node,
                            owner,
                            memberName,
                            memberAccessEntry
                        ));
                    }
                    case SQLStandardParser.RULE_valueExpressionCastSpec -> {
                        i++;
                        SQLQueryValueExpression owner = expr.getExpression(false);
                        yield owner == null ? expr : LazyExpr.of(new SQLQueryValueTypeCastExpression(node, owner, this.collectTypeReference(step)));
                    }
                    case SQLStandardParser.RULE_valueExpressionAttributeSpec, SQLStandardParser.RULE_jsonNavigationStep -> {
                        i++;
                        SQLQueryValueExpression owner = expr.getExpression(false);
                        yield owner == null ? expr : LazyExpr.of(SQLQueryValueJsonNavigationExpression.recognize(range, step, owner, this, scope));
                    }
                    case SQLStandardParser.RULE_tupleElementStep -> {
                        i++;
                        SQLQueryValueExpression owner = expr.getExpression(false);
                        yield owner == null ? expr : LazyExpr.of(new SQLQueryValueTupleElementExpression(range, node, step, owner));
                    }
                    case SQLStandardParser.RULE_valueExpressionCollation -> {
                        i++;
                        SQLQueryValueExpression owner = expr.getExpression(false);
                        yield owner == null ? expr : LazyExpr.of(new SQLQueryValueCollationExpression(range, step, owner));
                    }
                    case SQLStandardParser.RULE_valueExpressionTimeZone -> {
                        i++;
                        SQLQueryValueExpression owner = expr.getExpression(false);
                        if (owner == null) {
                            yield expr;
                        }
                        STMTreeNode zone = step.findFirstChildOfName(STMKnownRuleNames.jsonPathOperand);
                        List<SQLQueryValueExpression> operands = zone == null ? List.of(owner)
                            : List.of(owner, this.collectExpressionOperand(zone, scope));
                        yield LazyExpr.of(new SQLQueryValueOperatorExpression(range, step, operands,
                            SQLQueryValueOperatorExpression.Kind.TIME_ZONE,
                            step.findFirstNonErrorChild()));
                    }
                    case SQLStandardParser.RULE_valueRefMethodStep -> {
                        i++;
                        SQLQueryValueExpression owner = expr.getExpression(true);
                        if (owner == null) {
                            yield expr;
                        }
                        List<SQLQueryValueExpression> operands = new ArrayList<>();
                        operands.add(owner);
                        try (LexicalScopeHolder holder = this.openScope()) {
                            STMTreeNode open = step.findFirstChildOfName(STMKnownRuleNames.LEFT_PAREN_TERM);
                            STMTreeNode close = step.findFirstChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
                            if (open != null) {
                                holder.lexicalScope.setInterval(new Interval(open.getRealInterval().b + 1,
                                    close == null ? step.getRealInterval().b + 1 : close.getRealInterval().a));
                            }
                            for (STMTreeNode argument : step.findChildrenOfName(STMKnownRuleNames.functionCallOperand)) {
                                operands.add(this.collectCallOperand(argument, holder.lexicalScope));
                            }
                            STMTreeNode period = step.findFirstChildOfName(STMKnownRuleNames.PERIOD_TERM);
                            STMTreeNode identifier = step.findFirstChildOfName(STMKnownRuleNames.identifier);
                            SQLQuerySymbolEntry member = identifier == null ? null : this.collectIdentifier(identifier, period);
                            yield LazyExpr.of(new SQLQueryValueMemberCallExpression(range, step, operands, holder.lexicalScope, member));
                        }
                    }
                    default -> throw new UnsupportedOperationException(
                        "Value member expression expected while facing with " + step.getNodeName()
                    );
                };
            }
        }

        SQLQueryValueExpression result = expr == null ? null : expr.getExpression(rowRefAllowed);
        return result == null ? new SQLQueryValueFlattenedExpression(node, Collections.emptyList()) : result;
    }

    @NotNull
    private SQLQueryValueIndexingExpression.IndexStep collectIndexStep(
        @NotNull STMTreeNode step,
        @Nullable SQLQueryLexicalScope scope
    ) {
        STMTreeNode slice = step.findFirstChildOfName(STMKnownRuleNames.valueRefIndexingStepSlice);
        STMTreeNode operands = slice == null ? step.findFirstChildOfName(STMKnownRuleNames.valueRefIndexingStepDirect) : slice;
        SQLQueryValueExpression lower = null;
        SQLQueryValueExpression upper = null;
        if (operands != null) {
            boolean afterColon = false;
            for (STMTreeNode child : operands.findNonErrorChildren()) {
                if (child.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.Colon) {
                    afterColon = true;
                } else if (child.getNodeKindId() == SQLStandardParser.RULE_valueExpression) {
                    SQLQueryValueExpression expression = this.collectValueExpression(child, scope);
                    if (afterColon) {
                        upper = expression;
                    } else {
                        lower = expression;
                    }
                }
            }
        }
        return new SQLQueryValueIndexingExpression.IndexStep(slice != null, lower, upper);
    }

    @Nullable
    public SQLQueryValueTupleReferenceExpression collectQualifiedSelectStar(@NotNull STMTreeNode node) {
        return this.collectColumnReferenceExpression(node, false) instanceof SQLQueryValueTupleReferenceExpression tuple ? tuple : null;
    }

    @Nullable
    private SQLQueryValueExpression collectColumnReferenceExpression(@NotNull STMTreeNode head, boolean rowRefAllowed) {
        STMTreeNode nameNode = head.findFirstChildOfName(STMKnownRuleNames.qualifiedName);
        if (nameNode == null) {
            return null;
        }
        SQLQueryComplexName name = this.collectQualifiedName(nameNode);
        if (name == null) {
            return null;
        }
        STMTreeNode tupleRefNode = head.findLastChildOfName(STMKnownRuleNames.tupleRefSuffix);
        if (tupleRefNode == null) {
            return new SQLQueryValueReferenceExpression(head, rowRefAllowed, name);
        } else {
            STMTreeNode asteriskNode = tupleRefNode.findFirstChildOfName(STMKnownRuleNames.ASTERISK_TERM);
            SQLQueryTupleRefEntry tupleRefEntry = asteriskNode == null ? null : new SQLQueryTupleRefEntry(asteriskNode);
            STMTreeNode periodNode = tupleRefNode.findFirstChildOfName(STMKnownRuleNames.PERIOD_TERM);
            SQLQueryMemberAccessEntry memberAccessEntry = periodNode == null
                ? null
                : this.registerScopeItem(new SQLQueryMemberAccessEntry(periodNode));
            return new SQLQueryValueTupleReferenceExpression(head, name, memberAccessEntry, tupleRefEntry);
        }
    }

    @NotNull
    private SQLQueryValueFunctionExpression collectExtractExpression(@NotNull STMTreeNode node, @Nullable SQLQueryLexicalScope scope) {
        STMTreeNode nameNode = node.findFirstChildOfName(STMKnownRuleNames.EXTRACT_TERM);
        SQLQueryComplexName name = nameNode == null ? null : this.collectUnqualifiedFunctionName(nameNode);
        List<SQLQueryValueExpression> operands = new ArrayList<>(2);
        STMTreeNode field = node.findFirstChildOfName(STMKnownRuleNames.extractField);
        if (field != null) {
            operands.add(this.makeValueConstantExpression(field, SQLQueryExprType.STRING));
        }
        STMTreeNode source = node.findFirstChildOfName(STMKnownRuleNames.extractSource);
        if (source != null) {
            operands.add(this.collectValueExpression(source, scope));
        }
        return new SQLQueryValueFunctionExpression(node, name, operands, false, false);
    }

    @NotNull
    private SQLQueryComplexName collectUnqualifiedFunctionName(@NotNull STMTreeNode term) {
        String rawName = term.getTextContent();
        String canonicalName = SQLUtils.identifierToCanonicalForm(this.dialect, rawName, false, false);
        SQLQuerySymbolEntry nameEntry = this.registerSymbolEntry(term, canonicalName, rawName, null);
        return new SQLQueryComplexName(term, List.of(nameEntry), 0, null);
    }

    @NotNull
    public SQLQueryValueFunctionExpression collectFunctionCall(
        @NotNull STMTreeNode callNode,
        @Nullable SQLQueryLexicalScope scope,
        boolean forRows
    ) {
        return this.collectFunctionCall(callNode, forRows);
    }

    @NotNull
    public SQLQueryValueFunctionExpression collectFunctionCall(@NotNull STMTreeNode callNode, boolean forRows) {
        STMTreeNode core = callNode.findFirstChildOfName(STMKnownRuleNames.functionCallCore);
        if (core != null) {
            callNode = core;
        }
        // TODO handle callNode.hasErrorChildren()
        STMTreeNode nameNode = callNode.findFirstChildOfName(STMKnownRuleNames.functionCallTargetName);
        SQLQueryComplexName name;
        if (nameNode != null) {
            STMTreeNode actualNameNode = nameNode.findFirstChildOfName(STMKnownRuleNames.qualifiedName);
            if (actualNameNode != null) {
                name = this.collectQualifiedName(actualNameNode);
            } else {
                STMTreeNode term = nameNode.findFirstNonErrorChild();
                name = term == null ? null : this.collectUnqualifiedFunctionName(term);
            }
        } else {
            STMTreeNode head = callNode.findFirstNonErrorChild();
            name = head != null && head.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.COUNT
                ? this.collectUnqualifiedFunctionName(head) : null;
        }

        List<STMTreeNode> argNodes = callNode.findChildrenOfName(STMKnownRuleNames.functionCallOperand);
        List<SQLQueryValueExpression> argExprs = new ArrayList<>(argNodes.size());
        SQLQueryLexicalScope argumentScope;
        try (LexicalScopeHolder holder = this.openScope()) {
            argumentScope = holder.lexicalScope;
            for (STMTreeNode argNode : argNodes) {
                argExprs.add(this.collectCallOperand(argNode, argumentScope));
            }
        }

        List<SQLQueryValueExpression> modifiers = new ArrayList<>();
        var quantifier = SQLQueryValueAggregateCallExpression.Quantifier.NONE;
        boolean hasAggregateModifier = false;
        boolean postfix = false;
        for (STMTreeNode child : callNode.findNonErrorChildren()) {
            if (child.getPayload() instanceof Token token && token.getType() == SQLStandardLexer.RightParen) {
                postfix = true;
            }
            switch (child.getNodeKindId()) {
                case SQLStandardParser.RULE_functionSetQuantifier -> {
                    if (hasDirectToken(child, SQLStandardLexer.DISTINCT)) {
                        quantifier = SQLQueryValueAggregateCallExpression.Quantifier.DISTINCT;
                    } else if (hasDirectToken(child, SQLStandardLexer.ALL)) {
                        quantifier = SQLQueryValueAggregateCallExpression.Quantifier.ALL;
                    } else if (hasDirectToken(child, SQLStandardLexer.UNIQUE)) {
                        quantifier = SQLQueryValueAggregateCallExpression.Quantifier.UNIQUE;
                    }
                }
                case SQLStandardParser.RULE_nullTreatment -> {
                    if (hasDirectToken(child, SQLStandardLexer.NULLS)) {
                        if (hasDirectToken(child, SQLStandardLexer.IGNORE)) {
                            modifiers.add(new SQLQueryValueNullTreatmentExpression(
                                child, SQLQueryValueNullTreatmentExpression.Mode.IGNORE, postfix
                            ));
                        } else if (hasDirectToken(child, SQLStandardLexer.RESPECT)) {
                            modifiers.add(new SQLQueryValueNullTreatmentExpression(
                                child, SQLQueryValueNullTreatmentExpression.Mode.RESPECT, postfix
                            ));
                        }
                    }
                }
                case SQLStandardParser.RULE_aggregateOrderByClause, SQLStandardParser.RULE_separatorClause,
                    SQLStandardParser.RULE_withinDistinctClause, SQLStandardParser.RULE_withinGroupClause,
                    SQLStandardParser.RULE_keepClause, SQLStandardParser.RULE_filterClause, SQLStandardParser.RULE_inCallFilterClause,
                    SQLStandardParser.RULE_limitClause, SQLStandardParser.RULE_listaggOverflowClause,
                    SQLStandardParser.RULE_aggregateHavingClause -> {
                        if (!forRows) {
                            modifiers.add(this.collectCallModifier(child));
                            hasAggregateModifier = true;
                        }
                    }
                default -> { }
            }
        }
        boolean star = hasDirectToken(callNode, SQLStandardLexer.Asterisk);
        for (STMTreeNode group : callNode.findChildrenOfName(STMKnownRuleNames.chainedCallArguments)) {
            try (LexicalScopeHolder holder = this.openScope()) {
                STMTreeNode close = group.findFirstChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
                holder.lexicalScope.setInterval(new Interval(group.getRealInterval().a + 1,
                    close == null ? group.getRealInterval().b + 1 : close.getRealInterval().a));
                List<SQLQueryValueExpression> operands = group.findChildrenOfName(STMKnownRuleNames.functionCallOperand).stream()
                    .map(argument -> this.collectCallOperand(argument, holder.lexicalScope)).toList();
                modifiers.add(new SQLQueryValueFlattenedExpression(group, operands, holder.lexicalScope));
            }
        }
        STMTreeNode approximation = callNode.findFirstChildOfName(STMKnownRuleNames.approximateCallPrefix);
        if (approximation != null) {
            modifiers.addFirst(new SQLQueryValueFlattenedExpression(approximation, List.of()));
        }
        boolean arraySubqueryConstructor = argExprs.size() == 1 &&
            argExprs.getFirst() instanceof SQLQueryValueSubqueryExpression &&
            this.dialect.getDialectFeatures().getArraySubquerySemantics() != ArraySubquerySemantics.DEFAULT &&
            name != null && name.invalidPartsCount == 0 && name.parts.size() == 1 &&
            STMKnownRuleNames.ARRAY_TERM.equalsIgnoreCase(name.parts.getFirst().getRawName());
        STMTreeNode leftParen = callNode.findFirstChildOfName(STMKnownRuleNames.LEFT_PAREN_TERM);
        STMTreeNode rightParen = callNode.findFirstChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
        if (leftParen != null) {
            argumentScope.setInterval(new Interval(
                leftParen.getRealInterval().b + 1,
                rightParen == null ? callNode.getRealInterval().b + 1 : rightParen.getRealInterval().a
            ));
        }
        SQLQueryLexicalScope operandScope = leftParen == null ? null : argumentScope;
        return !forRows && (quantifier != SQLQueryValueAggregateCallExpression.Quantifier.NONE
            || star || hasAggregateModifier
            || isKnownAggregate(name, argExprs.size(), star))
            ? new SQLQueryValueAggregateCallExpression(callNode, name, argExprs, modifiers, quantifier, star, operandScope)
            : new SQLQueryValueFunctionExpression(callNode, name, argExprs, modifiers, forRows, arraySubqueryConstructor, operandScope);
    }

    @NotNull
    private SQLQueryValueExpression collectCallOperand(@NotNull STMTreeNode node, @NotNull SQLQueryLexicalScope scope) {
        STMTreeNode value = node.findFirstNonErrorChild();
        if (value == null) {
            return new SQLQueryValueFlattenedExpression(node, List.of());
        }
        return switch (value.getNodeKindId()) {
            case SQLStandardParser.RULE_directSubqueryExpression ->
                new SQLQueryValueSubqueryExpression(value, this.collectQueryExpression(value), false);
            case SQLStandardParser.RULE_namedCallArgument -> {
                STMTreeNode expression = value.findFirstChildOfName(STMKnownRuleNames.valueExpression);
                yield new SQLQueryValueFlattenedExpression(value,
                    expression == null ? List.of() : List.of(this.collectValueExpression(expression, scope)));
            }
            default -> this.collectValueExpression(value, scope);
        };
    }

    @NotNull
    private SQLQueryValueExpression collectLambdaArgument(@NotNull SQLStandardParser.LambdaCallArgumentContext node) {
        STMTreeNode arrow = node.findFirstChildOfName("JsonArrow");
        if (arrow == null) {
            return new SQLQueryValueFlattenedExpression(node, List.of());
        }
        List<SQLQuerySymbolEntry> parameters = node.findChildrenOfName(STMKnownRuleNames.identifier).stream()
            .map(identifier -> this.collectIdentifier(identifier, null)).toList();
        try (LexicalScopeHolder holder = this.openScope()) {
            SQLQueryLexicalScope scope = holder.lexicalScope;
            scope.setInterval(new Interval(arrow.getRealInterval().b + 1, Math.max(node.bodyEnd, node.getRealInterval().b + 1)));
            STMTreeNode body = node.findFirstChildOfName(STMKnownRuleNames.valueExpression);
            return new SQLQueryValueLambdaExpression(
                node, scope, parameters, body == null ? null : this.collectValueExpression(body, scope)
            );
        }
    }

    @NotNull
    public SQLQueryValueFlattenedExpression collectWindowClause(@NotNull STMTreeNode node, @NotNull SQLQueryLexicalScope scope) {
        List<SQLQueryValueExpression> definitions = new ArrayList<>();
        for (STMTreeNode definition : node.findChildrenOfName(STMKnownRuleNames.windowDefinition)) {
            definitions.add(this.collectWindowSpecification(definition, scope, true));
        }
        return new SQLQueryValueFlattenedExpression(node, definitions);
    }

    @NotNull
    private SQLQueryWindowSpecification collectOverClause(@NotNull STMTreeNode node) {
        try (LexicalScopeHolder holder = this.openScope()) {
            Interval range = node.getRealInterval();
            holder.lexicalScope.setInterval(new Interval(range.a, range.b + 1));
            return this.collectWindowSpecification(node, holder.lexicalScope, false);
        }
    }

    @NotNull
    private SQLQueryWindowSpecification collectWindowSpecification(
        @NotNull STMTreeNode node,
        @NotNull SQLQueryLexicalScope scope,
        boolean declaration
    ) {
        STMTreeNode name = node.findFirstChildOfName(STMKnownRuleNames.identifier);
        STMTreeNode specification = node.findFirstChildOfName(STMKnownRuleNames.windowSpecification);
        STMTreeNode base = specification == null ? null : specification.findFirstChildOfName(STMKnownRuleNames.identifier);
        List<SQLQueryValueExpression> operands = specification == null ? List.of()
            : List.of(this.collectValueExpression(specification, scope));
        return new SQLQueryWindowSpecification(
            node, declaration ? name : null, declaration ? null : name, base, operands, declaration ? null : scope
        );
    }

    @NotNull
    private SQLQueryValueExpression collectCallModifier(@NotNull STMTreeNode node) {
        try (LexicalScopeHolder holder = this.openScope()) {
            // Own the entire modifier interval, even before its first argument has been typed.
            SQLQueryLexicalScope scope = holder.lexicalScope;
            Interval range = node.getRealInterval();
            scope.setInterval(new Interval(range.a, range.b + 1));
            if (node.getNodeKindId() == SQLStandardParser.RULE_listaggOverflowClause) {
                return this.collectListaggOverflow(node, scope);
            }
            SQLQueryValueExpression value = this.collectValueExpression(node, scope);
            return new SQLQueryValueFlattenedExpression(node, List.of(value), scope);
        }
    }

    @NotNull
    private SQLQueryValueExpression collectListaggOverflow(@NotNull STMTreeNode node, @NotNull SQLQueryLexicalScope scope) {
        if (hasDirectToken(node, SQLStandardLexer.ERROR)) {
            return new SQLQueryValueListaggOverflowExpression(
                node, SQLQueryValueListaggOverflowExpression.Mode.ERROR, SQLQueryValueListaggOverflowExpression.CountMode.OMITTED, null, scope
            );
        }
        if (!hasDirectToken(node, SQLStandardLexer.TRUNCATE)) {
            return new SQLQueryValueFlattenedExpression(node, List.of(), scope);
        }
        var countMode = SQLQueryValueListaggOverflowExpression.CountMode.OMITTED;
        if (hasDirectToken(node, SQLStandardLexer.COUNT)) {
            if (hasDirectToken(node, SQLStandardLexer.WITH)) {
                countMode = SQLQueryValueListaggOverflowExpression.CountMode.WITH_COUNT;
            } else if (hasDirectToken(node, SQLStandardLexer.WITHOUT)) {
                countMode = SQLQueryValueListaggOverflowExpression.CountMode.WITHOUT_COUNT;
            }
        }
        STMTreeNode filler = node.findFirstChildOfName(STMKnownRuleNames.characterStringLiteral);
        return new SQLQueryValueListaggOverflowExpression(
            node, SQLQueryValueListaggOverflowExpression.Mode.TRUNCATE, countMode,
            filler == null ? null : this.makeValueConstantExpression(filler, SQLQueryExprType.STRING),
            scope
        );
    }

    /**
     * Set the query symbol class to the quoted identifier, depends on the quote type
     */
    @Nullable
    public static SQLQuerySymbolClass tryFallbackSymbolForStringLiteral(
        @NotNull SQLDialect dialect,
        @NotNull SQLQuerySymbolEntry symbolEntry,
        boolean isColumnResolved
    ) {
        SQLQuerySymbolClass forcedClass = null;
        boolean isQuotedIdentifier = dialect.isQuotedIdentifier(symbolEntry.getRawName());
        char quoteChar = symbolEntry.getRawName().charAt(0);
        if ((!isQuotedIdentifier && (quoteChar == '"' || quoteChar == '`' || quoteChar == '\''))
            || (isQuotedIdentifier && !isColumnResolved)) {
            forcedClass = switch (quoteChar) {
                case '\'' -> SQLQuerySymbolClass.STRING;
                case '"', '`' -> SQLQuerySymbolClass.QUOTED;
                default -> null;
            };
        }
        return forcedClass;
    }

    private SQLQueryLexicalScope beginScope() {
        SQLQueryLexicalScope scope = new SQLQueryLexicalScope();
        this.currentLexicalScopes.addLast(scope);
        return scope;
    }

    private void endScope(SQLQueryLexicalScope scope) {
        if (this.currentLexicalScopes.peekLast() != scope) {
            throw new IllegalStateException();
        }
        this.currentLexicalScopes.removeLast();
    }

    /**
     * Add new lexical item to the query context
     */
    public <T extends SQLQueryLexicalScopeItem> T registerScopeItem(T item) {
        SQLQueryLexicalScope scope = this.currentLexicalScopes.peekLast();
        if (scope != null) {
            scope.registerItem(item);
        }
        this.lexicalItems.put(item.getSyntaxNode().getRealInterval().a, item);
        return item;
    }
    
    public class LexicalScopeHolder implements AutoCloseable {

        @NotNull
        public final SQLQueryLexicalScope lexicalScope;
        
        public LexicalScopeHolder(@NotNull SQLQueryLexicalScope scope) {
            this.lexicalScope = scope;
        }

        @Override
        public void close() {
            SQLQueryModelRecognizer.this.endScope(this.lexicalScope);
        }
    }

    public LexicalScopeHolder openScope() {
        return new LexicalScopeHolder(this.beginScope());
    }

    @Nullable
    public static SQLQueryModel recognizeQuery(@NotNull SQLQueryRecognitionContext recognitionContext, @NotNull String queryText) {
        return recognizeQuery(recognitionContext, queryText, SQLQueryVariablesSubset.EMPTY);
    }

    @Nullable
    public static SQLQueryModel recognizeQuery(
        @NotNull SQLQueryRecognitionContext recognitionContext,
        @NotNull String queryText,
        @NotNull SQLQueryVariablesSubset variables
    ) {
        SQLQueryModelRecognizer recognizer = new SQLQueryModelRecognizer(recognitionContext);
        return recognizer.recognizeQuery(queryText, variables, false);
    }

    @Nullable
    public static SQLQueryModel recognizeVariableStatement(
        @NotNull SQLQueryRecognitionContext recognitionContext,
        @NotNull String queryText,
        @NotNull SQLQueryVariablesSubset variables
    ) {
        SQLQueryModelRecognizer recognizer = new SQLQueryModelRecognizer(recognitionContext);
        return recognizer.recognizeQuery(queryText, variables, true);
    }
}
