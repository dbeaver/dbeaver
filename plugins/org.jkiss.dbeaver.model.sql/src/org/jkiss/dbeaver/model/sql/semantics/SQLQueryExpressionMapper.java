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

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQueryRowsDmlModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQuerySelectIntoModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQuerySelectIntoResultModel;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueFlattenedExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.expressions.SQLQueryValueTupleReferenceExpression;
import org.jkiss.dbeaver.model.sql.semantics.model.select.*;
import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMTreeTermNode;
import org.jkiss.dbeaver.model.stm.STMUtils;

import java.util.*;

public class SQLQueryExpressionMapper extends SQLQueryTreeMapper<SQLQueryRowsSourceModel, SQLQueryModelRecognizer> {

    private static final Log log = Log.getLog(SQLQueryExpressionMapper.class);

    public SQLQueryExpressionMapper(@NotNull SQLQueryModelRecognizer recognizer) {
        super(SQLQueryRowsSourceModel.class, queryExpressionSubtreeNodeNames, translations, recognizer);
    }

    @NotNull
    private static final Set<String> queryExpressionSubtreeNodeNames = Set.of(
        STMKnownRuleNames.sqlQuery,
        STMKnownRuleNames.sqlQueryBody,
        STMKnownRuleNames.directSqlDataStatement,
        STMKnownRuleNames.directSubqueryExpression,
        STMKnownRuleNames.selectStatement,
        STMKnownRuleNames.withClause,
        STMKnownRuleNames.cteList,
        STMKnownRuleNames.with_list_element,
        STMKnownRuleNames.subquery,
        STMKnownRuleNames.unionTerm,
        STMKnownRuleNames.exceptTerm,
        STMKnownRuleNames.nonJoinQueryExpression,
        STMKnownRuleNames.nonJoinQueryTerm,
        STMKnownRuleNames.intersectTerm,
        STMKnownRuleNames.nonJoinQueryPrimary,
        STMKnownRuleNames.simpleTable,
        STMKnownRuleNames.querySpecification,
        STMKnownRuleNames.tableExpression,
        STMKnownRuleNames.queryPrimary,
        STMKnownRuleNames.queryTerm,
        STMKnownRuleNames.queryExpression,
        STMKnownRuleNames.queryPipeline,
        STMKnownRuleNames.pipeParenthesizedSeed,
        STMKnownRuleNames.selectStatementSingleRow,
        STMKnownRuleNames.fromFirstQuery,
        STMKnownRuleNames.fromClause,
        STMKnownRuleNames.deleteUsingClause,
        STMKnownRuleNames.nonjoinedTableReference,
        STMKnownRuleNames.tableReference,
        STMKnownRuleNames.fromClauseTerm,
        STMKnownRuleNames.joinedTable,
        STMKnownRuleNames.parenthesizedJoinedTable,
        STMKnownRuleNames.parenthesizedFromGroup,
        STMKnownRuleNames.unparenthesizedSelectSource,
        STMKnownRuleNames.groupedFromTerm,
        STMKnownRuleNames.derivedTable,
        STMKnownRuleNames.tableSubquery,
        STMKnownRuleNames.crossJoinTerm,
        STMKnownRuleNames.applyJoinTerm,
        STMKnownRuleNames.naturalJoinTerm,
        STMKnownRuleNames.explicitTable
    );

    @Nullable
    private static SQLQueryRowsSourceModel translateQueryWithCtes(
        @NotNull STMTreeNode node,
        @NotNull List<SQLQueryRowsSourceModel> children,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        if (children.isEmpty()) {
            return null;
        } else if (children.size() == 1) {
            return children.getFirst();
        } else {
            List<SQLQueryRowsSourceModel> subqueries = children.subList(0, children.size() - 1);
            SQLQueryRowsSourceModel resultQuery = children.getLast();
            STMTreeNode resultNode = node.findLastNonErrorChild();
            if (findImmediateChild(node, resultQuery.getSyntaxNode()) != resultNode) {
                resultQuery = makeEmptyRowsModel(resultNode == null ? node : resultNode);
            }

            STMTreeNode withNode = node.findFirstChildOfName(STMKnownRuleNames.withClause);
            if (withNode != null) {
                List<SQLQueryRowsCteSubqueryModel> cteSubqueries = new ArrayList<>();
                STMTreeNode cteListNode = withNode.findLastChildOfName(STMKnownRuleNames.cteList);
                if (cteListNode != null) {
                    SubsourcesMap subsources = new SubsourcesMap(subqueries, cteListNode);

                    for (STMTreeNode cteSubqueryNode : cteListNode.findChildrenOfName(STMKnownRuleNames.with_list_element)) {
                        cteSubqueries.add(SQLQueryRowsCteSubqueryModel.recognize(
                            recognizer, cteSubqueryNode, subsources.getOrEmpty(cteSubqueryNode)));
                    }
                }
                return new SQLQueryRowsCteModel(node, cteSubqueries, resultQuery);
            } else {
                return new SQLQueryRowsCteModel(node, Collections.emptyList(), resultQuery);
            }
        }
    }

    @NotNull
    private static SQLQueryRowsSourceModel translateTableReferenceList(
        @NotNull STMTreeNode node, @NotNull List<SQLQueryRowsSourceModel> children
    ) {
        if (children.isEmpty()) {
            return makeEmptyRowsModel(node);
        }
        SQLQueryLexicalScope followingSourceScope = null;
        if (node.findFirstNonErrorChild() instanceof STMTreeTermNode keyword) {
            followingSourceScope = new SQLQueryLexicalScope();
            followingSourceScope.setInterval(Interval.of(keyword.getRealInterval().b + 1, Integer.MAX_VALUE));
        }
        SubsourcesMap subsources = new SubsourcesMap(children, node);
        SQLQueryRowsSourceModel source = subsources.getOrEmpty(node.findFirstChildOfName(STMKnownRuleNames.tableReference));
        for (STMTreeNode item : node.findChildrenOfName(STMKnownRuleNames.fromClauseTerm)) {
            Interval range = Interval.of(node.getRealInterval().a, item.getRealInterval().b);
            boolean lateral = item.findFirstChildOfName(STMKnownRuleNames.LATERAL_TERM) != null;
            source = new SQLQueryRowsCrossJoinModel(range, item, source, subsources.getOrEmpty(item), followingSourceScope, lateral);
        }
        return source;
    }

    @NotNull
    private static SQLQueryRowsSourceModel translateFromGroup(
        @NotNull STMTreeNode node, @NotNull List<SQLQueryRowsSourceModel> children
    ) {
        List<STMTreeNode> terms = node.findChildrenOfName(STMKnownRuleNames.groupedFromTerm);
        if (terms.isEmpty() || children.isEmpty()) {
            return makeEmptyRowsModel(node);
        }
        SubsourcesMap subsources = new SubsourcesMap(children, node);
        SQLQueryRowsSourceModel source = subsources.getOrEmpty(terms.getFirst());
        for (STMTreeNode term : terms.subList(1, terms.size())) {
            boolean lateral = term.findFirstChildOfName(STMKnownRuleNames.LATERAL_TERM) != null;
            Interval range = Interval.of(node.getRealInterval().a, term.getRealInterval().b);
            source = new SQLQueryRowsCrossJoinModel(range, term, source, subsources.getOrEmpty(term), null, lateral);
        }
        return source;
    }

    @NotNull
    private static final Map<String, TreeMapperCallback<SQLQueryRowsSourceModel, SQLQueryModelRecognizer>> translations =
        Map.<String, TreeMapperCallback<SQLQueryRowsSourceModel, SQLQueryModelRecognizer>>ofEntries(
        Map.entry(STMKnownRuleNames.directSqlDataStatement, SQLQueryExpressionMapper::translateQueryWithCtes),
        Map.entry(STMKnownRuleNames.directSubqueryExpression, SQLQueryExpressionMapper::translateQueryWithCtes),
        Map.entry(STMKnownRuleNames.cteDmlSubquery, (n, cc, r) -> {
            var statement = r.recognizeDml(n);
            return statement == null ? makeEmptyRowsModel(n) : new SQLQueryRowsDmlModel(n, statement);
        }),
        Map.entry(STMKnownRuleNames.selectStatement, (n, cc, r) -> {
            if (cc.isEmpty()) {
                return makeEmptyRowsModel(n);
            }
            return n.findFirstChildOfName(STMKnownRuleNames.selectIntoClause) == null
                ? cc.getFirst() : SQLQuerySelectIntoResultModel.recognize(n, cc.getFirst(), r);
        }),
        Map.entry(STMKnownRuleNames.queryExpression, (n, cc, r) -> {
            if (cc.isEmpty()) {
                return makeEmptyRowsModel(n);
            } else if (cc.size() == 1 && cc.getFirst().getSyntaxNode() == n) {
                // A plain SELECT includes its own result tail in the projection model.
                return cc.getFirst();
            } else {
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                List<STMTreeNode> childNodes = n.findNonErrorChildren();
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(childNodes.get(0));
                for (STMTreeNode childNode : childNodes.subList(1, childNodes.size())) {
                    if (childNode.getNodeKindId() == SQLStandardParser.RULE_queryResultTail) {
                        return SQLQueryRowsResultTailModel.recognize(n, childNode, source, r);
                    }
                    SQLQueryRowsSourceModel nextSource = subsources.getOrEmpty(childNode);
                    Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                    SQLQueryRowsSetCorrespondingOperationKind opKind = switch (childNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_exceptTerm -> {
                            boolean isMinus = childNode.findFirstNonErrorChild() instanceof STMTreeTermNode op
                                && op.getSymbol().getType() == SQLStandardParser.MINUS;
                            yield isMinus ? SQLQueryRowsSetCorrespondingOperationKind.MINUS : SQLQueryRowsSetCorrespondingOperationKind.EXCEPT;
                        }
                        case SQLStandardParser.RULE_unionTerm -> SQLQueryRowsSetCorrespondingOperationKind.UNION;
                        default ->
                            throw new UnsupportedOperationException("Unexpected child node kind at queryExpression: " + childNode.getNodeName());
                    };
                    source = SQLQueryRowsSetCorrespondingOperationModel.recognize(range, childNode, source, nextSource, opKind, r);
                }
                return source;
            }
        }),
        Map.entry(STMKnownRuleNames.queryPipeline, (n, cc, r) -> {
            SQLQueryRowsSourceModel source = cc.isEmpty() ? makeEmptyRowsModel(n) : cc.getFirst();
            for (STMTreeNode child : n.findNonErrorChildren()) {
                source = switch (child.getNodeKindId()) {
                    case SQLStandardParser.RULE_pipeWhereStage -> SQLQueryRowsPipeWhereModel.recognize(child, source, r);
                    case SQLStandardParser.RULE_pipeSelectStage -> SQLQueryRowsProjectionModel.recognize(child, List.of(source), r);
                    case SQLStandardParser.RULE_pipeOrderStage, SQLStandardParser.RULE_pipeLimitStage, SQLStandardParser.RULE_pipeSampleStage ->
                        SQLQueryRowsResultTailModel.recognize(child, child, source, r);
                    case SQLStandardParser.RULE_pipeAliasStage ->
                        applyCorrelation(child, child, Interval.of(source.getInterval().a, child.getRealInterval().b), source, r);
                    case SQLStandardParser.RULE_pipeExtendStage, SQLStandardParser.RULE_pipeWindowStage,
                         SQLStandardParser.RULE_pipeRenameStage, SQLStandardParser.RULE_pipeSetStage,
                         SQLStandardParser.RULE_pipeDropStage, SQLStandardParser.RULE_pipeAggregateStage,
                         SQLStandardParser.RULE_pipeJoinStage, SQLStandardParser.RULE_pipeSetOperationStage,
                         SQLStandardParser.RULE_pipeCallStage, SQLStandardParser.RULE_pipePivotStage, SQLStandardParser.RULE_pipeUnpivotStage ->
                        new SQLQueryRowsUnmodeledTransform(child, source);
                    default -> source;
                };
            }
            return source;
        }),
        Map.entry(STMKnownRuleNames.pipeParenthesizedSeed, (n, cc, r) -> applyCorrelation(
            n, n.findFirstChildOfName(STMKnownRuleNames.correlationSpecification), n.getRealInterval(),
            cc.isEmpty() ? makeEmptyRowsModel(n) : cc.getFirst(), r
        )),
        Map.entry(STMKnownRuleNames.nonJoinQueryTerm, (n, cc, r) -> {
            if (cc.isEmpty()) {
                return makeEmptyRowsModel(n);
            } else if (cc.size() == 1 && n.findNonErrorChildren().size() == 1) {
                return cc.getFirst();
            } else {
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                List<STMTreeNode> childNodes = n.findNonErrorChildren();
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(childNodes.get(0));
                for (STMTreeNode childNode : childNodes.subList(1, childNodes.size())) {
                    SQLQueryRowsSourceModel nextSource = subsources.getOrEmpty(childNode);
                    Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                    SQLQueryRowsSetCorrespondingOperationKind opKind = switch (childNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_intersectTerm ->
                            SQLQueryRowsSetCorrespondingOperationKind.INTERSECT;
                        default ->
                            throw new UnsupportedOperationException("Unexpected child node kind at nonJoinQueryTerm: " + childNode.getNodeName());
                    };
                    source = SQLQueryRowsSetCorrespondingOperationModel.recognize(range, childNode, source, nextSource, opKind, r);
                }
                return source;
            }
        }),
         Map.entry(STMKnownRuleNames.joinedTable, (n, cc, r) -> {
            STMTreeNode firstSource = n.findFirstChildOfName(STMKnownRuleNames.nonjoinedTableReference);
            if (firstSource == null) {
                firstSource = n.findFirstChildOfName(STMKnownRuleNames.joinedTable);
            }
            if (cc.isEmpty() || firstSource == null) {
                 return makeEmptyRowsModel(n);
            } else {
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                List<STMTreeNode> childNodes = n.findNonErrorChildren();
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(firstSource);
                for (STMTreeNode childNode : childNodes.subList(childNodes.indexOf(firstSource) + 1, childNodes.size())) {
                    if (!(childNode instanceof STMTreeTermNode)) {
                        final SQLQueryRowsSourceModel currSource = source;
                        final SQLQueryRowsSourceModel nextSource = subsources.getOrNull(childNode);
                        STMTreeNode lastTermChild = nextSource != null ? null : STMUtils.expandTerms(childNode).getLast();
                        SQLQueryLexicalScope rightTableScope = lastTermChild == null ? null : new SQLQueryLexicalScope();
                        if (lastTermChild != null) {
                            rightTableScope.setInterval(Interval.of(lastTermChild.getRealInterval().b + 1, Integer.MAX_VALUE));
                        }
                        Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                         boolean isLateral = childNode.findFirstChildOfName(STMKnownRuleNames.LATERAL_TERM) != null
                             || childNode.getNodeKindId() == SQLStandardParser.RULE_applyJoinTerm;
                        source = switch (childNode.getNodeKindId()) {
                            case SQLStandardParser.RULE_naturalJoinTerm -> {
                                Optional<STMTreeNode> joinSpecificationNode =
                                    Optional.ofNullable(childNode.findFirstChildOfName(STMKnownRuleNames.joinSpecification));
                                Optional<STMTreeNode> onSpecificationNode = joinSpecificationNode
                                    .map(specification -> specification.findFirstChildOfName(STMKnownRuleNames.joinOnSpecification))
                                    .or(() -> Optional.ofNullable(childNode.findFirstChildOfName(STMKnownRuleNames.joinOnSpecification)));
                                Optional<STMTreeNode> joinConditionNode =
                                    onSpecificationNode.map(specification -> specification.findFirstChildOfName(STMKnownRuleNames.joinCondition));
                                try (SQLQueryModelRecognizer.LexicalScopeHolder condScope = r.openScope()) {
                                    if (joinSpecificationNode.isPresent() || onSpecificationNode.isPresent()) {
                                        if (joinConditionNode.isPresent()) {
                                             joinConditionNode.map(cn -> cn.findFirstNonErrorChild()) // condition scope starts after ON
                                                 .filter(cn -> cn instanceof STMTreeTermNode) // after the whitespace following the inclusive end position
                                                 .ifPresent(kw -> condScope.lexicalScope.setInterval(Interval.of(kw.getRealInterval().b + 2, Integer.MAX_VALUE)));
                                              STMTreeNode specification = onSpecificationNode.get();
                                             var conditions = new ArrayList<SQLQueryValueExpression>();
                                             joinConditionNode.map(cn -> cn.findFirstChildOfName(STMKnownRuleNames.searchCondition))
                                                 .ifPresent(cn -> conditions.add(r.collectValueExpression(cn, condScope.lexicalScope)));
                                             for (STMTreeNode extra : specification.findChildrenOfName(STMKnownRuleNames.additionalJoinCondition)) {
                                                 Optional.ofNullable(extra.findFirstChildOfName(STMKnownRuleNames.joinCondition))
                                                     .map(cn -> cn.findFirstChildOfName(STMKnownRuleNames.searchCondition))
                                                     .ifPresent(cn -> conditions.add(r.collectValueExpression(cn, condScope.lexicalScope)));
                                             }
                                             SQLQueryValueExpression condition = switch (conditions.size()) {
                                                 case 0 -> null;
                                                 case 1 -> conditions.getFirst();
                                                 default -> new SQLQueryValueFlattenedExpression(specification, conditions);
                                             };
                                             yield new SQLQueryRowsNaturalJoinModel(
                                                 range, childNode, currSource, nextSource, rightTableScope, isLateral,
                                                 condition, condScope.lexicalScope
                                             );
                                        } else {
                                            Optional<STMTreeNode> columnsSpecNode = joinSpecificationNode
                                                .map(cn -> cn.findFirstNonErrorChild());
                                            int condScopeEnd = columnsSpecNode
                                                .map(cn -> cn.findLastChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM))
                                                .map(cn -> cn.getRealInterval().a)
                                                .orElse(Integer.MAX_VALUE);
                                            columnsSpecNode
                                                .map(cn -> cn.findFirstChildOfName(STMKnownRuleNames.LEFT_PAREN_TERM))
                                                .ifPresent(cn -> condScope.lexicalScope.setInterval(Interval.of(cn.getRealInterval().b + 1, condScopeEnd)));
                                            yield new SQLQueryRowsNaturalJoinModel(
                                                range, childNode, currSource, nextSource, rightTableScope, isLateral,
                                                r.collectColumnNameList(childNode), condScope.lexicalScope
                                            );
                                        }
                                    } else {
                                        yield new SQLQueryRowsNaturalJoinModel(
                                            range,
                                            childNode,
                                            currSource,
                                            nextSource,
                                            rightTableScope,
                                            isLateral,
                                            (List<SQLQuerySymbolEntry>) null,
                                            condScope.lexicalScope
                                        );
                                    }
                                }
                            }
                              case SQLStandardParser.RULE_crossJoinTerm, SQLStandardParser.RULE_applyJoinTerm ->
                                 new SQLQueryRowsCrossJoinModel(range, childNode, currSource, nextSource, rightTableScope, isLateral);
                             case SQLStandardParser.RULE_clickHouseArrayJoinTerm -> new SQLQueryRowsUnmodeledTransform(childNode, currSource);
                            default -> throw new UnsupportedOperationException(
                                "Unexpected child node kind at queryExpression: " + childNode.getNodeName());
                        };
                    }
                }
                return source;
            }
         }),
        Map.entry(STMKnownRuleNames.fromFirstQuery, (n, cc, r) -> cc.isEmpty() ? makeEmptyRowsModel(n) : cc.getFirst()),
        Map.entry(STMKnownRuleNames.fromClause, (n, cc, r) -> translateTableReferenceList(n, cc)),
        Map.entry(STMKnownRuleNames.parenthesizedFromGroup, (n, cc, r) -> translateFromGroup(n, cc)),
        Map.entry(STMKnownRuleNames.deleteUsingClause, (n, cc, r) -> translateTableReferenceList(n, cc)),
        Map.entry(STMKnownRuleNames.querySpecification, (n, cc, r) -> {
            return SQLQueryRowsProjectionModel.recognize(n, cc, r);
        }),
        Map.entry(STMKnownRuleNames.selectStatementSingleRow, (n, cc, r) -> {
            return SQLQuerySelectIntoModel.recognize(n, cc, r);
        }),
        Map.entry(STMKnownRuleNames.nonjoinedTableReference, (n, cc, r) -> {
            // can they both be missing?
             STMTreeNode callNode = n.findFirstChildOfName(STMKnownRuleNames.functionCallExpression);
             STMTreeNode tableNode = n.findFirstChildOfName(STMKnownRuleNames.tableName);
            STMTreeNode onlyTableNode = n.findFirstChildOfName(STMKnownRuleNames.onlyTableReference);
            if (tableNode == null && onlyTableNode != null) {
                tableNode = onlyTableNode.findFirstChildOfName(STMKnownRuleNames.tableName);
            }
            SQLQueryRowsSourceModel source;
            if (!cc.isEmpty()) {
                source = cc.getFirst();
            } else if (tableNode != null) {
                source = r.collectTableReference(tableNode, false);
            } else if (callNode != null) {
                source = new SQLQueryRowsTableProcModel(r.collectFunctionCall(callNode, true));
            } else {
                source = makeEmptyRowsModel(n);
            }

            // TODO column reference at PARTITION clause

            source = applyCorrelation(n, n.findLastChildOfName(STMKnownRuleNames.correlationSpecification), n.getRealInterval(), source, r);
            STMTreeNode pivot = n.findFirstChildOfName(STMKnownRuleNames.tablePivotClause);
            return pivot == null ? source : new SQLQueryRowsUnmodeledTransform(pivot, source);
        }),
         Map.entry(STMKnownRuleNames.explicitTable, (n, cc, r) -> r.collectTableReference(n, false)),
         Map.entry(STMKnownRuleNames.tableValueConstructor, SQLQueryExpressionMapper::translateValues),
        Map.entry(STMKnownRuleNames.fromValuesConstructor, SQLQueryExpressionMapper::translateValues),
        Map.entry(STMKnownRuleNames.insertSingularValues, SQLQueryExpressionMapper::translateValues)
    );

    @NotNull
    private static SQLQueryRowsSourceModel applyCorrelation(
        @NotNull STMTreeNode syntax,
        @Nullable STMTreeNode spec,
        @NotNull Interval range,
        @NotNull SQLQueryRowsSourceModel source,
        @NotNull SQLQueryModelRecognizer recognizer
    ) {
        if (spec == null) {
            return source;
        }
        STMTreeNode name = spec.findFirstChildOfName(STMKnownRuleNames.correlationName);
        SQLQuerySymbolEntry alias = name == null ? null : recognizer.collectIdentifier(name, null);
        if (alias == null) {
            return source;
        }
        STMTreeNode typed = spec.findFirstChildOfName(STMKnownRuleNames.typedCorrelationColumns);
        STMTreeNode derived = spec.findFirstChildOfName(STMKnownRuleNames.derivedColumnList);
        List<SQLQuerySymbolEntry> columns;
        if (typed == null) {
            columns = derived == null ? List.of() : recognizer.collectColumnNameList(derived);
        } else {
            columns = typed.findNonErrorChildren().stream().map(child -> switch (child.getNodeKindId()) {
                case SQLStandardParser.RULE_columnName -> child;
                case SQLStandardParser.RULE_typedCorrelationColumn -> child.findFirstChildOfName(STMKnownRuleNames.columnName);
                default -> null;
            }).filter(Objects::nonNull).map(child -> recognizer.collectIdentifier(child, null)).filter(Objects::nonNull).toList();
        }
        SQLQueryRowsSourceModel result = new SQLQueryRowsCorrelatedSourceModel(range, syntax, source, alias, columns);
        SQLQueryLexicalScope scope = new SQLQueryLexicalScope(columns.size() + 1);
        scope.registerItem(alias);
        columns.forEach(scope::registerItem);
        result.registerLexicalScope(scope);
        return result;
    }

    @NotNull
    private static SQLQueryRowsSourceModel translateValues(
        @NotNull STMTreeNode node, @NotNull List<SQLQueryRowsSourceModel> children, @NotNull SQLQueryModelRecognizer recognizer
    ) {
        List<STMTreeNode> rowNodes = node.findChildrenOfName(node.getNodeKindId() == SQLStandardParser.RULE_fromValuesConstructor
            ? STMKnownRuleNames.fromValuesRow : STMKnownRuleNames.rowValueConstructor);
        boolean hasErrors = false;
        List<SQLQueryValueFlattenedExpression> rows = new ArrayList<>();

        for (STMTreeNode rowNode : node.findChildrenOfName(STMKnownRuleNames.fromScalarValuesRow)) {
            STMTreeNode value = rowNode.findFirstChildOfName(STMKnownRuleNames.valueExpression);
            hasErrors |= value == null || rowNode.hasErrorChildren();
            rows.add(new SQLQueryValueFlattenedExpression(rowNode,
                value == null ? List.of() : List.of(recognizer.collectValueExpression(value, null))));
        }
        for (STMTreeNode rowNode : rowNodes) {
            STMTreeNode valueNode = rowNode.findFirstChildOfName(STMKnownRuleNames.rowValueConstructorElement);
            if (valueNode != null) {
                hasErrors |= rowNode.hasErrorChildren() || valueNode.hasErrorChildren();
                STMTreeNode actualValueNode = valueNode.findFirstNonErrorChild();
                List<SQLQueryValueExpression> values = actualValueNode == null
                    ? List.of()
                    : List.of(recognizer.collectValueExpression(actualValueNode, null));
                rows.add(new SQLQueryValueFlattenedExpression(rowNode, values));
            } else {
                STMTreeNode rowValuesNode = rowNode.findFirstChildOfName(STMKnownRuleNames.rowValueConstructorList);
                if (rowValuesNode != null) {
                    List<SQLQueryValueExpression> values = rowValuesNode.findChildrenOfName(STMKnownRuleNames.rowValueConstructorElement).stream()
                        .map(element -> {
                            STMTreeNode value = element.findFirstNonErrorChild();
                            return value != null ? recognizer.collectValueExpression(value, null)
                                : new SQLQueryValueFlattenedExpression(element, List.of());
                        }).toList();
                    hasErrors |= rowNode.hasErrorChildren() || rowValuesNode.hasErrorChildren();
                    rows.add(new SQLQueryValueFlattenedExpression(rowNode, values));
                } else if (children.isEmpty()) {
                    rows.add(new SQLQueryValueFlattenedExpression(rowNode, List.of()));
                } else {
                    // TODO subquery as table-value rows source
                }
            }
        }
        return new SQLQueryRowsTableValueModel(node, rows, hasErrors);
    }

    private static class SubsourcesMap {
        private final Map<STMTreeNode, SQLQueryRowsSourceModel> subsourceByNode;

        public SubsourcesMap(@NotNull List<SQLQueryRowsSourceModel> subqueries, @NotNull STMTreeNode subroot) {
            this.subsourceByNode = new HashMap<>(subqueries.size());
            for (SQLQueryRowsSourceModel subquery : subqueries) {
                STMTreeNode subrootChild = findImmediateChild(subroot, subquery.getSyntaxNode());
                this.subsourceByNode.put(subrootChild, subquery);
            }
        }

        @Nullable
        public SQLQueryRowsSourceModel getOrNull(@NotNull STMTreeNode subrootsChild) {
            return this.subsourceByNode.get(subrootsChild);
        }

        @NotNull
        public SQLQueryRowsSourceModel getOrEmpty(STMTreeNode subrootsChild) {
            SQLQueryRowsSourceModel source = this.subsourceByNode.get(subrootsChild);
            if (source == null) {
                source = makeEmptyRowsModel(subrootsChild);
            }
            return source;
        }
    }

    private static STMTreeNode findImmediateChild(STMTreeNode subroot, STMTreeNode deeperChild) {
        STMTreeNode current = deeperChild;
        STMTreeNode parent = current.getParentNode();
        while (parent != subroot && parent != null) {
            current = parent;
            parent = current.getParentNode();
        }
        return current;
    }

    /**
     * Prepare fake table rows source used to represent invalid query fragments when the adequate semantic model item cannot be constructed
     */
    public static SQLQueryRowsSourceModel makeEmptyRowsModel(STMTreeNode n) {
        return new SQLQueryRowsTableValueModel(n, Collections.emptyList(), true);
    }
}
