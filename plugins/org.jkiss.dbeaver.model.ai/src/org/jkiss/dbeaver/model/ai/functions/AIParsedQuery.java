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
package org.jkiss.dbeaver.model.ai.functions;

import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerFactory;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.dialect.LSMDialectRegistry;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser.*;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolEntry;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.stm.*;

import java.util.ArrayDeque;

/** Parse and classify a complete tool statement before attempting metadata resolution. */
record AIParsedQuery(
    @NotNull SQLSyntaxManager syntax,
    @NotNull STMTreeRuleNode tree,
    @NotNull SQLQueryCategory category
) {
    private static final Log log = Log.getLog(AIParsedQuery.class);

    @NotNull
    static AIParsedQuery parse(@NotNull DBPDataSource dataSource, @NotNull String sql) throws DBException {
        SQLDialect dialect = dataSource.getSQLDialect();
        ExecuteSQLFunction.rejectExecutableCommentMarkers(dialect, sql);
        LSMDialectRegistry registry = LSMDialectRegistry.getInstance();
        LSMAnalyzerFactory factory;
        try {
            factory = registry.getAnalyzerFactoryForDialect(dialect);
        } catch (IllegalStateException e) {
            log.warn("Cannot find an SQL analyzer for " + dialect.getDialectName(), e);
            throw cannotVerify(dialect);
        }
        var preferences = dataSource.getContainer().getPreferenceStore();
        SQLSyntaxManager syntax = new SQLSyntaxManager(preferences);
        syntax.init(dialect, preferences);
        var analyzer = factory.createAnalyzer(LSMAnalyzerParameters.forDialect(dialect, syntax));
        STMTreeRuleNode tree;
        try {
            tree = analyzer.parseSqlQueryTree(STMSource.fromString(sql), new StrictErrorListener());
        } catch (ParseCancellationException e) {
            throw cannotVerify(dialect);
        }
        if (tree == null || !isComplete(tree)) {
            throw cannotVerify(dialect);
        }
        STMTreeNode body = tree.findFirstChildOfName(STMKnownRuleNames.sqlQueryBody);
        STMTreeNode statement = body == null ? null : body.findFirstNonErrorChild();
        if (statement instanceof ExplainableSqlQueryBodyContext) {
            statement = statement.findFirstNonErrorChild();
        }
        SQLQueryCategory category = switch (statement) {
            case DirectSqlDataStatementContext data -> data.selectStatement() != null ? SQLQueryCategory.DQL : SQLQueryCategory.DML;
            case ExplicitTableContext table -> SQLQueryCategory.DQL;
            case TableValueConstructorContext values -> SQLQueryCategory.DQL;
            case SqlSessionStatementContext session when session.setSessionAuthorizationIdentifierStatement() != null ->
                SQLQueryCategory.DCL;
            case CallStatementContext call -> SQLQueryCategory.DML;
            case SqlSchemaStatementContext schema -> SQLQueryCategory.DDL;
            case null, default -> throw cannotVerify(dialect);
        };
        return new AIParsedQuery(syntax, tree, category);
    }

    @NotNull
    SQLQueryModel recognize(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        boolean useMetadata
    ) throws DBException {
        var recognition = new SQLQueryRecognitionContext(monitor, executionContext, useMetadata, false, syntax, syntax.getDialect());
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeParsedQuery(recognition, tree);
        if (monitor.isCanceled()) {
            throw new DBException("SQL verification canceled");
        }
        // Some DDL forms have complete syntax trees but no row model.
        if (model == null || model.getQueryModel() == null && category != SQLQueryCategory.DDL) {
            throw cannotVerify(syntax.getDialect());
        }
        // The editor can bind a physical table to a later, incomplete or differently cased alias.
        // Reject ambiguous bindings until the model can verify their visibility.
        for (var entry : model.getAllSymbols()) {
            if (entry.getOrigin() instanceof SQLQuerySymbolOrigin.RowsSourceRef origin
                && entry.getDefinition() instanceof SQLQuerySymbolEntry declaration) {
                var binding = origin.getRowsSourceContext().findDynamicRowsSource(entry);
                if (binding != null && (binding.source.getInterval().b >= entry.getInterval().a
                    || !declaration.getRawName().equals(entry.getRawName()))) {
                    throw cannotVerify(syntax.getDialect());
                }
            }
        }
        return model;
    }

    @NotNull
    static ExecuteSQLFunction.RejectedQueryException cannotVerify(@NotNull SQLDialect dialect) {
        return new ExecuteSQLFunction.RejectedQueryException(
            "The query cannot be parsed and therefore cannot be verified. Rewrite it for the " + dialect.getDialectName() + " dialect."
        );
    }

    private static boolean isComplete(@NotNull STMTreeRuleNode tree) throws DBException {
        // The editor grammar deliberately accepts unfinished clauses and opaque vendor syntax.
        int parentheses = 0;
        int brackets = 0;
        var pending = new ArrayDeque<STMTreeNode>();
        pending.push(tree);
        while (!pending.isEmpty()) {
            STMTreeNode node = pending.pop();
            if (node instanceof ErrorNode || node.hasErrorChildren() || isIncomplete(node)) {
                return false;
            }
            if (node instanceof TableNameContext table && table.qualifiedName().identifier().size() > 3) {
                throw new DBException("Cannot verify this qualified object name");
            }
            if (node instanceof STMTreeTermNode term) {
                switch (term.getSymbol().getType()) {
                    case SQLStandardLexer.LeftParen -> parentheses++;
                    case SQLStandardLexer.RightParen -> parentheses--;
                    case SQLStandardLexer.LeftBracket -> brackets++;
                    case SQLStandardLexer.RightBracket -> brackets--;
                    default -> {
                        // Only delimiters affect balance.
                    }
                }
            }
            pending.addAll(node.getChildren());
        }
        return parentheses == 0 && brackets == 0;
    }

    private static boolean isIncomplete(@NotNull STMTreeNode node) {
        if (node instanceof AnyUnexpectedContext || node instanceof AnyWordsWithPropertyContext
            || node instanceof TableReferenceHintsContext || node instanceof DdlStatementTailContext
            || node instanceof ContainerStatementTailContext || node instanceof NonRenameContainerTailContext
            || node instanceof RoutineDefinitionContext || node instanceof SchemaElementContext
            || node instanceof SelectIntoClauseContext || node instanceof CreateIndexStatementContext) {
            return true;
        }
        return switch (node) {
            case SqlQueryContext query -> query.anyWord() != null || !query.variableStatement().isEmpty();
            // The DML model does not cover a leading WITH clause.
            case DirectSqlDataStatementContext data -> data.withClause() != null && data.selectStatement() == null;
            case TableReferenceContext table -> table.getChildCount() == 0;
            case SelectSublistContext select -> select.getChildCount() == 0;
            case WhereClauseContext where -> where.getChildCount() < 2;
            case HavingClauseContext having -> having.getChildCount() < 2;
            case JoinConditionContext join -> join.getChildCount() < 2;
            case ComparisonPredicateContext comparison -> comparison.getChildCount() < 2;
            case InPredicateContext in -> in.inPredicateValue() == null;
            case LikePredicateContext like -> like.pattern() == null;
            case BetweenPredicateContext between -> between.characterValueExpression().size() != 2;
            case GroupByClauseContext group -> group.groupByAll() == null && group.groupingElementList() == null;
            case QualifiedNameContext name -> name.Period().size() >= name.identifier().size();
            case ColumnNameListContext list -> list.columnName().size() != list.Comma().size() + 1;
            case ValueRefMemberStepContext member -> member.identifier() == null;
            case ExplicitTableContext table -> table.tableName() == null;
            case CreateTableStatementContext create -> create.tableName() == null;
            case DropTableStatementContext drop -> drop.tableName().isEmpty();
            case DropViewStatementContext drop -> drop.tableName().isEmpty();
            case DeleteStatementContext delete -> delete.tableName() == null;
            case AlterTableStatementContext alter -> alter.alterTableAction().isEmpty() || !alter.anyWord().isEmpty();
            case AlterNamedObjectStatementContext alter -> alter.setTableSchemaAction() == null;
            case CreateNamedObjectStatementContext create -> create.createObjectKind().SEQUENCE() == null;
            case InsertStatementContext insert -> insert.insertColumnsAndSource() == null;
            case InsertColumnsAndSourceContext source -> source.queryExpression() == null && source.DEFAULT() == null;
            case UpdateStatementContext update -> update.tableReference() == null || update.setClauseList() == null;
            case SetClauseContext set -> set.updateSource() == null;
            case CallStatementContext call -> call.qualifiedName() == null;
            default -> false;
        };
    }

    private static final class StrictErrorListener extends STMSkippingErrorListener {
        @Override
        public void syntaxError(
            @NotNull Recognizer<?, ?> recognizer, @Nullable Object symbol, int line, int column,
            @NotNull String message, @Nullable RecognitionException error
        ) {
            throw new ParseCancellationException(message);
        }
    }
}
