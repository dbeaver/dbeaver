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

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.eclipse.jface.text.Document;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzer;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.dialect.LSMDialectRegistry;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.CreateTemporaryTable;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.DropTable;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.RefreshAllTables;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.RefreshTable;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.RenameTable;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.SessionOperation;
import org.jkiss.dbeaver.model.sql.SQLStatementAnalysis.UseDatabase;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.parser.SQLParserContext;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.model.stm.STMErrorListener;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMSource;
import org.jkiss.dbeaver.model.stm.STMTreeNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Recognizes database object operations from DDL syntax trees produced by the LSM parser.
 */
public final class SQLObjectOperationRecognizer {
    private static final SQLStatementAnalysis EMPTY = new SQLStatementAnalysis(List.of(), List.of());
    private static final Set<String> SESSION_KEYWORDS = Set.of(
        SQLConstants.KEYWORD_USE, SQLConstants.KEYWORD_CALL, SQLConstants.KEYWORD_EXEC,
        SQLConstants.KEYWORD_EXECUTE, SQLConstants.KEYWORD_SET
    );

    private SQLObjectOperationRecognizer() {
    }

    /**
     * Recognizes database object operations in a query, applying statement separation only when the query is not known
     * to represent one logical statement.
     */
    @NotNull
    public static List<SQLObjectOperation> recognizeAll(
        @Nullable DBPDataSource dataSource,
        @NotNull SQLDialect dialect,
        @NotNull SQLSyntaxManager syntaxManager,
        @NotNull SQLQuery query
    ) {
        return analyze(dataSource, dialect, syntaxManager, query, false).stream()
            .flatMap(statement -> statement.objectOperations().stream())
            .toList();
    }

    /**
     * Reports database object operations and session effects from the same statement trees, in script order.
     */
    @NotNull
    public static List<SQLStatementAnalysis> analyzeSessionStatements(
        @Nullable DBPDataSource dataSource,
        @NotNull SQLDialect dialect,
        @NotNull SQLSyntaxManager syntaxManager,
        @NotNull SQLQuery query
    ) {
        return analyze(dataSource, dialect, syntaxManager, query, true);
    }

    @NotNull
    private static List<SQLStatementAnalysis> analyze(
        @Nullable DBPDataSource dataSource,
        @NotNull SQLDialect dialect,
        @NotNull SQLSyntaxManager syntaxManager,
        @NotNull SQLQuery query,
        boolean includeSessionOperations
    ) {
        if (includeSessionOperations && query.representsOneStatement() && !mayHaveSessionOperations(query)) {
            return List.of();
        }
        LSMAnalyzer analyzer = LSMDialectRegistry.getInstance().getAnalyzerFactoryForDialect(dialect)
            .createAnalyzer(LSMAnalyzerParameters.forDialect(dialect, syntaxManager));
        if (query.representsOneStatement()) {
            return List.of(analyzeStatement(analyzer, query, includeSessionOperations));
        }

        var queryText = query.getText();
        SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);
        ruleManager.loadRules(dataSource, false);
        SQLParserContext parserContext = new SQLParserContext(dataSource, syntaxManager, ruleManager, new Document(queryText));
        parserContext.setPreferenceStore(syntaxManager.getPreferenceStore());

        List<SQLStatementAnalysis> statements = new ArrayList<>();
        for (SQLScriptElement element : SQLScriptParser.extractScriptQueries(
            parserContext, 0, queryText.length(), false, false, false
        )) {
            if (element instanceof SQLQuery statement) {
                statements.add(analyzeStatement(analyzer, statement, includeSessionOperations));
            }
        }
        return statements;
    }

    @NotNull
    private static SQLStatementAnalysis analyzeStatement(
        @NotNull LSMAnalyzer analyzer, @NotNull SQLQuery query, boolean includeSessionOperations
    ) {
        if (includeSessionOperations && !mayHaveSessionOperations(query)) {
            return EMPTY;
        }

        RecognitionErrorListener errorListener = new RecognitionErrorListener();
        STMTreeNode tree = analyzer.parseSqlQueryTree(STMSource.fromString(query.getText()), errorListener);
        if (tree != null && tree.getNodeName().equals(STMKnownRuleNames.sqlQueries) &&
            tree.findChildrenOfName(STMKnownRuleNames.sqlQuery).size() != 1) {
            return EMPTY;
        }
        STMTreeNode group = tree == null ? null : unwrapStatementGroup(tree);
        boolean schemaStatement = group != null && group.getNodeName().equals(STMKnownRuleNames.sqlSchemaStatement);
        STMTreeNode statement = schemaStatement || group != null && group.getNodeName().equals(STMKnownRuleNames.sqlSessionStatement) ?
            group.findFirstNonErrorChild() : group;
        boolean valid = statement != null && tree != null && !errorListener.hasErrors && !hasErrors(tree);
        List<SQLObjectOperation> operations = valid && schemaStatement ? recognizeStatement(statement) : List.of();
        List<SessionOperation> sessionOperations = includeSessionOperations && statement != null ?
            recognizeSessionOperations(statement, valid) : List.of();

        // Keep the existing JSqlParser fallback for DDL the grammar could not recognize.
        if (includeSessionOperations && operations.isEmpty() && query.mayBeDDLStatement() &&
            (schemaStatement || !valid && sessionOperations.isEmpty())) {
            SQLObjectOperation fallback = query.getObjectOperation();
            if (fallback != null) {
                operations = List.of(fallback);
                if (!valid) {
                    sessionOperations = List.of();
                }
            }
        }
        if (includeSessionOperations && sessionOperations.isEmpty()) {
            sessionOperations = tableChanges(operations);
            String keyword = query.getFirstKeyword();
            if (operations.isEmpty() && (SQLConstants.KEYWORD_CALL.equals(keyword) || SQLConstants.KEYWORD_EXECUTE.equals(keyword) ||
                SQLConstants.KEYWORD_EXEC.equals(keyword) || "DROP".equals(keyword))) {
                sessionOperations = List.of(RefreshAllTables.INSTANCE);
            }
        }
        return new SQLStatementAnalysis(operations, sessionOperations);
    }

    private static boolean mayHaveSessionOperations(@NotNull SQLQuery query) {
        return query.mayBeDDLStatement() || SESSION_KEYWORDS.contains(query.getFirstKeyword());
    }

    @NotNull
    private static List<SQLObjectOperation> recognizeStatement(@NotNull STMTreeNode statement) {
        if (statement.getNodeName().equals(STMKnownRuleNames.dropTableStatement)) {
            return createOperations(
                statement,
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.TABLE,
                STMKnownRuleNames.tableName
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropViewStatement)) {
            return createOperations(
                statement,
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.VIEW,
                STMKnownRuleNames.tableName
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.renameNamedObjectStatement)) {
            STMTreeNode kindNode = findDescendant(statement, STMKnownRuleNames.renameObjectKind);
            return kindNode == null ? List.of() : createOperations(
                statement,
                SQLObjectOperation.Operation.RENAME,
                getObjectKind(kindNode),
                STMKnownRuleNames.qualifiedName
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropNamedObjectStatement)) {
            STMTreeNode kindNode = findDescendant(statement, STMKnownRuleNames.dropObjectKind);
            return kindNode == null ? List.of() : createOperations(
                statement,
                SQLObjectOperation.Operation.DROP,
                getObjectKind(kindNode),
                STMKnownRuleNames.qualifiedName
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.alterNamedObjectStatement)) {
            STMTreeNode kindNode = findDescendant(statement, STMKnownRuleNames.alterObjectKind);
            return kindNode == null ? List.of() : createAlterOperations(
                statement,
                getObjectKind(kindNode),
                STMKnownRuleNames.qualifiedName
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.alterTableStatement)) {
            return createAlterOperations(
                statement,
                SQLObjectOperation.ObjectKind.TABLE,
                STMKnownRuleNames.tableName
            );
        }
        SQLObjectOperation operation = recognizeSingle(statement);
        return operation == null ? List.of() : List.of(operation);
    }

    @Nullable
    private static SQLObjectOperation recognizeSingle(@NotNull STMTreeNode statement) {
        if (statement.getNodeName().equals(STMKnownRuleNames.schemaDefinition)) {
            STMTreeNode name = findDescendant(statement, STMKnownRuleNames.schemaName);
            if (name == null) {
                return findDescendant(statement, STMKnownRuleNames.authorizationIdentifier) == null ? null :
                    new SQLObjectOperation(SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA, List.of());
            }
            return createOperation(SQLObjectOperation.Operation.CREATE, SQLObjectOperation.ObjectKind.SCHEMA, name);
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.createTableStatement)) {
            return createOperation(
                SQLObjectOperation.Operation.CREATE,
                SQLObjectOperation.ObjectKind.TABLE,
                findDescendant(statement, STMKnownRuleNames.tableName)
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.createViewStatement)) {
            return createOperation(
                SQLObjectOperation.Operation.CREATE,
                SQLObjectOperation.ObjectKind.VIEW,
                findDescendant(statement, STMKnownRuleNames.tableName)
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.createIndexStatement)) {
            return createIndexOperation(statement, SQLObjectOperation.Operation.CREATE);
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.createNamedObjectStatement)) {
            return createNamedOperation(
                statement,
                SQLObjectOperation.Operation.CREATE,
                STMKnownRuleNames.createObjectKind
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.createCatalogDatabaseStatement)) {
            return createContainerOperation(statement, SQLObjectOperation.Operation.CREATE);
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropSchemaStatement)) {
            return createOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.SCHEMA,
                findDescendant(statement, STMKnownRuleNames.schemaName)
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropCatalogDatabaseStatement)) {
            return createContainerOperation(statement, SQLObjectOperation.Operation.DROP);
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropTableStatement)) {
            return createOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.TABLE,
                findDescendant(statement, STMKnownRuleNames.tableName)
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropViewStatement)) {
            return createOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.VIEW,
                findDescendant(statement, STMKnownRuleNames.tableName)
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropProcedureStatement)) {
            return createOperation(
                SQLObjectOperation.Operation.DROP,
                SQLObjectOperation.ObjectKind.PROCEDURE,
                findDescendant(statement, STMKnownRuleNames.qualifiedName)
            );
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.dropIndexStatement)) {
            return createIndexOperation(statement, SQLObjectOperation.Operation.DROP);
        }
        if (statement.getNodeName().equals(STMKnownRuleNames.alterContainerStatement)) {
            SQLObjectOperation.Operation operation = findDescendant(statement, STMKnownRuleNames.renameContainerAction) == null ?
                SQLObjectOperation.Operation.ALTER : SQLObjectOperation.Operation.RENAME;
            return createContainerOperation(statement, operation);
        }
        return null;
    }

    @NotNull
    private static List<SQLObjectOperation> createAlterOperations(
        @NotNull STMTreeNode statement,
        @NotNull SQLObjectOperation.ObjectKind objectKind,
        @NotNull String nameNodeName
    ) {
        List<String> sourceName = getNameParts(findDescendant(statement, nameNodeName));
        if (sourceName.isEmpty()) {
            return List.of();
        }

        SQLObjectOperation source = new SQLObjectOperation(
            SQLObjectOperation.Operation.ALTER,
            objectKind,
            sourceName
        );
        List<String> renamedTable = getNameParts(findDescendant(statement, "renameTableAction"));
        if (renamedTable.size() > 1) {
            return List.of(source, new SQLObjectOperation(SQLObjectOperation.Operation.ALTER, objectKind, renamedTable));
        }
        STMTreeNode setSchemaAction = findDescendant(statement, STMKnownRuleNames.setTableSchemaAction);
        List<String> destinationSchema = getNameParts(setSchemaAction);
        if (destinationSchema.isEmpty()) {
            return List.of(source);
        }

        List<String> destinationName = new ArrayList<>();
        if (destinationSchema.size() == 1 && sourceName.size() > 2) {
            destinationName.addAll(sourceName.subList(0, sourceName.size() - 2));
        }
        destinationName.addAll(destinationSchema);
        destinationName.add(sourceName.getLast());
        return List.of(source, new SQLObjectOperation(
            SQLObjectOperation.Operation.ALTER,
            objectKind,
            destinationName
        ));
    }

    @Nullable
    private static SQLObjectOperation createIndexOperation(
        @NotNull STMTreeNode statement,
        @NotNull SQLObjectOperation.Operation operation
    ) {
        STMTreeNode indexNameNode = statement.findFirstChildOfName(STMKnownRuleNames.qualifiedName);
        STMTreeNode tableNameNode = statement.findFirstChildOfName(STMKnownRuleNames.tableName);
        List<String> indexName = getNameParts(indexNameNode);
        List<String> tableName = getNameParts(tableNameNode);
        if (indexName.size() == 1 && tableName.size() > 1) {
            List<String> qualifiedIndexName = new ArrayList<>(tableName.size());
            qualifiedIndexName.addAll(tableName.subList(0, tableName.size() - 1));
            qualifiedIndexName.add(indexName.getFirst());
            indexName = List.copyOf(qualifiedIndexName);
        }
        return indexName.isEmpty() ? null :
            new SQLObjectOperation(operation, SQLObjectOperation.ObjectKind.INDEX, indexName);
    }

    @Nullable
    private static SQLObjectOperation createNamedOperation(
        @NotNull STMTreeNode statement,
        @NotNull SQLObjectOperation.Operation operation,
        @NotNull String kindNodeName
    ) {
        STMTreeNode kindNode = findDescendant(statement, kindNodeName);
        STMTreeNode nameNode = findDescendant(statement, STMKnownRuleNames.qualifiedName);
        if (kindNode == null || nameNode == null) {
            return null;
        }
        return createOperation(operation, getObjectKind(kindNode), nameNode);
    }

    @NotNull
    private static List<SessionOperation> recognizeSessionOperations(@NotNull STMTreeNode statement, boolean valid) {
        switch (statement.getNodeName()) {
            case "callStatement", "setStatementWrapper":
                return List.of(RefreshAllTables.INSTANCE);
            case "anonymousBlockStatement":
                var block = statement.findFirstChildOfName("proceduralBlock");
                return block != null && hasKeyword(block, "NOT") ? List.of(RefreshAllTables.INSTANCE) : List.of();
            default:
                break;
        }
        if (!valid) {
            return hasKeyword(statement, "DROP") ? List.of(RefreshAllTables.INSTANCE) : List.of();
        }

        switch (statement.getNodeName()) {
            case "useDatabaseStatement":
                var database = statement.findFirstChildOfName(STMKnownRuleNames.identifier);
                return database == null ? List.of() : List.of(new UseDatabase(database.getTextContent()));
            case "createTableStatement":
                var head = statement.findFirstChildOfName(STMKnownRuleNames.createTableHead);
                var name = getNameParts(statement.findFirstChildOfName(STMKnownRuleNames.tableName));
                return head != null && hasKeyword(head, "TEMPORARY") && !name.isEmpty() ?
                    List.of(new CreateTemporaryTable(name, hasKeyword(head, "IF"), hasKeyword(head, "REPLACE"))) : List.of();
            case "alterTableStatement":
                var source = getNameParts(statement.findFirstChildOfName(STMKnownRuleNames.tableName));
                var rename = findDescendant(statement, "renameTableAction");
                var destination = getNameParts(rename);
                return source.isEmpty() ? List.of() : destination.isEmpty() ?
                    List.of(new RefreshTable(source)) : List.of(new RenameTable(source, destination, false));
            case "renameNamedObjectStatement":
                var kind = statement.findFirstChildOfName(STMKnownRuleNames.renameObjectKind);
                return kind != null && getObjectKind(kind) == SQLObjectOperation.ObjectKind.TABLE ? renameTables(statement) : List.of();
            case "truncateTableStatement", "createIndexStatement", "dropIndexStatement":
                var tableName = getNameParts(statement.findFirstChildOfName(STMKnownRuleNames.tableName));
                return tableName.isEmpty() ? List.of() : List.of(new RefreshTable(tableName));
            default:
                return List.of();
        }
    }

    @NotNull
    private static List<SessionOperation> renameTables(@NotNull STMTreeNode statement) {
        var names = statement.findChildrenOfName(STMKnownRuleNames.qualifiedName);
        var result = new ArrayList<SessionOperation>();
        for (int i = 1; i < names.size(); i += 2) {
            var source = getNameParts(names.get(i - 1));
            var destination = getNameParts(names.get(i));
            if (!source.isEmpty() && !destination.isEmpty()) {
                result.add(new RenameTable(source, destination, true));
            }
        }
        return result;
    }

    @NotNull
    private static List<SessionOperation> tableChanges(@NotNull List<SQLObjectOperation> operations) {
        var result = new ArrayList<SessionOperation>();
        for (var operation : operations) {
            if (operation.objectKind() == SQLObjectOperation.ObjectKind.TABLE) {
                switch (operation.operation()) {
                    case ALTER -> result.add(new RefreshTable(operation.qualifiedNameParts()));
                    case DROP -> result.add(new DropTable(operation.qualifiedNameParts()));
                    default -> {
                    }
                }
            }
        }
        return result;
    }

    private static boolean hasKeyword(@NotNull STMTreeNode statement, @NotNull String keyword) {
        return statement.findNonErrorChildren().stream()
            .anyMatch(child -> child.getChildCount() == 0 && keyword.equalsIgnoreCase(child.getText()));
    }

    @Nullable
    private static STMTreeNode unwrapStatementGroup(@NotNull STMTreeNode root) {
        STMTreeNode node = root;
        if (node.getNodeName().equals(STMKnownRuleNames.sqlQueries)) {
            node = node.findFirstNonErrorChild();
        }
        if (node != null && node.getNodeName().equals(STMKnownRuleNames.sqlQuery)) {
            node = node.findFirstChildOfName(STMKnownRuleNames.sqlQueryBody);
        }
        if (node != null && node.getNodeName().equals(STMKnownRuleNames.sqlQueryBody)) {
            node = node.findFirstNonErrorChild();
        }
        if (node != null && node.getNodeName().equals(STMKnownRuleNames.explainableSqlQueryBody)) {
            node = node.findFirstNonErrorChild();
        }
        return node;
    }

    @Nullable
    private static SQLObjectOperation createContainerOperation(
        @NotNull STMTreeNode statement,
        @NotNull SQLObjectOperation.Operation operation
    ) {
        STMTreeNode kindNode = findDescendant(statement, STMKnownRuleNames.containerKind);
        if (kindNode == null) {
            kindNode = findDescendant(statement, STMKnownRuleNames.alterContainerKind);
        }
        STMTreeNode nameNode = findDescendant(statement, STMKnownRuleNames.qualifiedName);
        if (kindNode == null || nameNode == null) {
            return null;
        }
        return createOperation(operation, getObjectKind(kindNode), nameNode);
    }

    @NotNull
    private static SQLObjectOperation.ObjectKind getObjectKind(@NotNull STMTreeNode kindNode) {
        String kindName = kindNode.getText().toUpperCase(Locale.ENGLISH);
        if (kindName.equals("MATERIALIZEDVIEW")) {
            return SQLObjectOperation.ObjectKind.VIEW;
        }
        try {
            return SQLObjectOperation.ObjectKind.valueOf(kindName);
        } catch (IllegalArgumentException e) {
            return SQLObjectOperation.ObjectKind.OTHER;
        }
    }

    @Nullable
    private static SQLObjectOperation createOperation(
        @NotNull SQLObjectOperation.Operation operation,
        @NotNull SQLObjectOperation.ObjectKind objectKind,
        @Nullable STMTreeNode nameNode
    ) {
        if (nameNode == null) {
            return null;
        }
        List<String> nameParts = getNameParts(nameNode);
        return nameParts.isEmpty() ? null : new SQLObjectOperation(operation, objectKind, nameParts);
    }

    @NotNull
    private static List<String> getNameParts(@Nullable STMTreeNode nameNode) {
        if (nameNode == null) {
            return List.of();
        }
        STMTreeNode qualifiedName = nameNode.getNodeName().equals(STMKnownRuleNames.qualifiedName) ? nameNode :
            findDescendant(nameNode, STMKnownRuleNames.qualifiedName);
        if (qualifiedName == null) {
            return List.of();
        }
        return qualifiedName.findChildrenOfName(STMKnownRuleNames.identifier).stream()
            .map(STMTreeNode::getTextContent)
            .toList();
    }

    @Nullable
    private static STMTreeNode findDescendant(@NotNull STMTreeNode node, @NotNull String nodeName) {
        if (node.getNodeName().equals(nodeName)) {
            return node;
        }
        for (STMTreeNode child : node.findNonErrorChildren()) {
            STMTreeNode result = findDescendant(child, nodeName);
            if (result != null) {
                return result;
            }
        }
        return null;
    }

    @NotNull
    private static List<SQLObjectOperation> createOperations(
        @NotNull STMTreeNode statement,
        @NotNull SQLObjectOperation.Operation operation,
        @NotNull SQLObjectOperation.ObjectKind objectKind,
        @NotNull String nameNodeName
    ) {
        return statement.findChildrenOfName(nameNodeName).stream()
            .map(name -> createOperation(operation, objectKind, name))
            .filter(Objects::nonNull)
            .toList();
    }

    private static boolean hasErrors(@NotNull STMTreeNode node) {
        if (node instanceof ErrorNode || node.hasErrorChildren()) {
            return true;
        }
        for (STMTreeNode child : node.getChildren()) {
            if (hasErrors(child)) {
                return true;
            }
        }
        return false;
    }

    private static final class RecognitionErrorListener extends BaseErrorListener implements STMErrorListener {
        private boolean hasErrors;

        @Override
        public void syntaxError(
            @NotNull Recognizer<?, ?> recognizer,
            @Nullable Object offendingSymbol,
            int line,
            int charPositionInLine,
            @NotNull String msg,
            @Nullable RecognitionException e
        ) {
            hasErrors = true;
        }
    }
}
