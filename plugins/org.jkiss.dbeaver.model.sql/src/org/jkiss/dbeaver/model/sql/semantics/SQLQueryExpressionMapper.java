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
        STMKnownRuleNames.selectStatementSingleRow,
        STMKnownRuleNames.fromClause,
        STMKnownRuleNames.nonjoinedTableReference,
        STMKnownRuleNames.tableReference,
        STMKnownRuleNames.fromClauseTerm,
        STMKnownRuleNames.joinedTable,
        STMKnownRuleNames.derivedTable,
        STMKnownRuleNames.tableSubquery,
        STMKnownRuleNames.crossJoinTerm,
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
            if (findImmediateChild(node, resultQuery.getSyntaxNode()) != node.findLastNonErrorChild()) {
                resultQuery = makeEmptyRowsModel(node.findLastNonErrorChild());
            }

            STMTreeNode withNode = node.findFirstChildOfName(STMKnownRuleNames.withClause);
            if (withNode != null) {
                List<SQLQueryRowsCteSubqueryModel> cteSubqueries = new ArrayList<>();
                STMTreeNode cteListNode = withNode.findLastChildOfName(STMKnownRuleNames.cteList);
                if (cteListNode != null) {
                    SubsourcesMap subsources = new SubsourcesMap(subqueries, cteListNode);

                    for (STMTreeNode cteSubqueryNode : cteListNode.findChildrenOfName(STMKnownRuleNames.with_list_element)) {
                        STMTreeNode subqueryNameNode = cteSubqueryNode.findFirstChildOfName(STMKnownRuleNames.queryName);
                        SQLQuerySymbolEntry subqueryName = subqueryNameNode == null ? null : recognizer.collectIdentifier(subqueryNameNode, null);

                        STMTreeNode columnListNode = cteSubqueryNode.findFirstChildOfName(STMKnownRuleNames.columnNameList);
                        List<SQLQuerySymbolEntry> columnList = columnListNode == null
                            ? Collections.emptyList()
                            : recognizer.collectColumnNameList(columnListNode);

                        SQLQueryRowsSourceModel subquerySource = subsources.getOrEmpty(cteSubqueryNode);
                        SQLQueryLexicalScope subqueryTailScope = null;

                        STMTreeNode subqueryNode = cteSubqueryNode.findLastChildOfName(STMKnownRuleNames.subquery);
                        if (subqueryNode != null) {
                            STMTreeNode subqueryTrailingNode = subqueryNode.findLastChildOfName(STMKnownRuleNames.RIGHT_PAREN_TERM);
                            if (subqueryTrailingNode != null) {
                                subqueryTailScope = new SQLQueryLexicalScope();
                                subqueryTailScope.setInterval(
                                    Interval.of(subquerySource.getInterval().b + 1, subqueryTrailingNode.getRealInterval().a - 1)
                                );
                            }
                        }
                        cteSubqueries.add(new SQLQueryRowsCteSubqueryModel(
                            cteSubqueryNode,
                            subqueryName,
                            columnList,
                            subquerySource,
                            subqueryTailScope
                        ));
                    }
                }
                return new SQLQueryRowsCteModel(node, cteSubqueries, resultQuery);
            } else {
                return new SQLQueryRowsCteModel(node, Collections.emptyList(), resultQuery);
            }
        }
    }

    @NotNull
    private static final Map<String, TreeMapperCallback<SQLQueryRowsSourceModel, SQLQueryModelRecognizer>> translations =
        Map.<String, TreeMapperCallback<SQLQueryRowsSourceModel, SQLQueryModelRecognizer>>ofEntries(
        Map.entry(STMKnownRuleNames.directSqlDataStatement, SQLQueryExpressionMapper::translateQueryWithCtes),
        Map.entry(STMKnownRuleNames.directSubqueryExpression, SQLQueryExpressionMapper::translateQueryWithCtes),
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
            } else {
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                List<STMTreeNode> childNodes = n.findNonErrorChildren();
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(childNodes.get(0));
                for (STMTreeNode childNode : childNodes.subList(1, childNodes.size())) {
                    List<SQLQuerySymbolEntry> corresponding = r.collectColumnNameList(childNode);
                    SQLQueryRowsSourceModel nextSource = subsources.getOrEmpty(childNode);
                    Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                    SQLQueryRowsSetCorrespondingOperationKind opKind = switch (childNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_exceptTerm -> SQLQueryRowsSetCorrespondingOperationKind.EXCEPT;
                        case SQLStandardParser.RULE_unionTerm -> SQLQueryRowsSetCorrespondingOperationKind.UNION;
                        default ->
                            throw new UnsupportedOperationException("Unexpected child node kind at queryExpression: " + childNode.getNodeName());
                    };
                    source = new SQLQueryRowsSetCorrespondingOperationModel(range, childNode, source, nextSource, corresponding, opKind);
                }
                return source;
            }
        }),
        Map.entry(STMKnownRuleNames.nonJoinQueryTerm, (n, cc, r) -> {
            if (cc.isEmpty()) {
                return makeEmptyRowsModel(n);
            } else {
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                List<STMTreeNode> childNodes = n.findNonErrorChildren();
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(childNodes.get(0));
                for (STMTreeNode childNode : childNodes.subList(1, childNodes.size())) {
                    List<SQLQuerySymbolEntry> corresponding = r.collectColumnNameList(childNode);
                    SQLQueryRowsSourceModel nextSource = subsources.getOrEmpty(childNode);
                    Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                    SQLQueryRowsSetCorrespondingOperationKind opKind = switch (childNode.getNodeKindId()) {
                        case SQLStandardParser.RULE_intersectTerm ->
                            SQLQueryRowsSetCorrespondingOperationKind.INTERSECT;
                        default ->
                            throw new UnsupportedOperationException("Unexpected child node kind at nonJoinQueryTerm: " + childNode.getNodeName());
                    };
                    source = new SQLQueryRowsSetCorrespondingOperationModel(range, childNode, source, nextSource, corresponding, opKind);
                }
                return source;
            }
        }),
        Map.entry(STMKnownRuleNames.joinedTable, (n, cc, r) -> {
            // joinedTable: (nonjoinedTableReference|(LeftParen joinedTable RightParen)) (naturalJoinTerm|crossJoinTerm)+;
            if (cc.isEmpty()) {
                return makeEmptyRowsModel(n);
            } else {
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                List<STMTreeNode> childNodes = n.findNonErrorChildren();
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(childNodes.get(0));
                for (STMTreeNode childNode : childNodes.subList(1, childNodes.size())) {
                    if (!(childNode instanceof STMTreeTermNode)) {
                        final SQLQueryRowsSourceModel currSource = source;
                        final SQLQueryRowsSourceModel nextSource = subsources.getOrNull(childNode);
                        STMTreeNode lastTermChild = nextSource != null ? null : STMUtils.expandTerms(childNode).getLast();
                        SQLQueryLexicalScope rightTableScope = lastTermChild == null ? null : new SQLQueryLexicalScope();
                        if (lastTermChild != null) {
                            rightTableScope.setInterval(Interval.of(lastTermChild.getRealInterval().b + 1, Integer.MAX_VALUE));
                        }
                        // TODO see second case of the first source if parens are correctly ignored here
                        Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                        boolean isLateral = childNode.findFirstChildOfName(STMKnownRuleNames.LATERAL_TERM) != null;
                        source = switch (childNode.getNodeKindId()) {
                            case SQLStandardParser.RULE_naturalJoinTerm -> {
                                Optional<STMTreeNode> joinSpecificationNode = Optional.ofNullable(childNode.findFirstChildOfName(STMKnownRuleNames.joinSpecification));
                                Optional<STMTreeNode> joinConditionNode = joinSpecificationNode.map(cn -> cn.findFirstChildOfName(STMKnownRuleNames.joinCondition));
                                try (SQLQueryModelRecognizer.LexicalScopeHolder condScope = r.openScope()) {
                                    if (joinSpecificationNode.isPresent()) {
                                        if (joinConditionNode.isPresent()) {
                                            joinSpecificationNode.map(cn -> cn.findFirstNonErrorChild())
                                                .map(cn -> cn.findFirstNonErrorChild()) // condition scope starts after the ON keyword when present
                                                .filter(cn -> cn instanceof STMTreeTermNode) // after the whitespace following the inclusive end position
                                                .ifPresent(kw -> condScope.lexicalScope.setInterval(Interval.of(kw.getRealInterval().b + 2, Integer.MAX_VALUE)));
                                            yield joinConditionNode.map(cn -> cn.findFirstChildOfName(STMKnownRuleNames.searchCondition))
                                                .map(cn -> r.collectValueExpression(cn, condScope.lexicalScope))
                                                .map(e -> new SQLQueryRowsNaturalJoinModel(
                                                    range, childNode, currSource, nextSource, rightTableScope, isLateral,
                                                    e, condScope.lexicalScope
                                                ))
                                                .orElseGet(() -> new SQLQueryRowsNaturalJoinModel(
                                                    range, childNode, currSource, nextSource, rightTableScope, isLateral,
                                                    (SQLQueryValueExpression) null, condScope.lexicalScope
                                                ));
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
                            case SQLStandardParser.RULE_crossJoinTerm ->
                                new SQLQueryRowsCrossJoinModel(range, childNode, currSource, nextSource, rightTableScope, isLateral);
                            default -> throw new UnsupportedOperationException(
                                "Unexpected child node kind at queryExpression: " + childNode.getNodeName());
                        };
                    }
                }
                return source;
            }
        }),
        Map.entry(STMKnownRuleNames.fromClause, (n, cc, r) -> {
            if (cc.isEmpty()) {
                return makeEmptyRowsModel(n);
            } else {
                STMTreeNode firstTermChild = n.findFirstNonErrorChild() instanceof STMTreeTermNode t ? t : null; // FROM term
                SQLQueryLexicalScope rightTableScope = firstTermChild != null ? new SQLQueryLexicalScope() : null;
                if (firstTermChild != null) {
                    rightTableScope.setInterval(Interval.of(firstTermChild.getRealInterval().b + 1, Integer.MAX_VALUE));
                }
                SubsourcesMap subsources = new SubsourcesMap(cc, n);
                STMTreeNode firstChild = n.findFirstChildOfName(STMKnownRuleNames.tableReference);
                List<STMTreeNode> restChilds = n.findChildrenOfName(STMKnownRuleNames.fromClauseTerm);
                SQLQueryRowsSourceModel source = subsources.getOrEmpty(firstChild);
                for (STMTreeNode childNode : restChilds) {
                    SQLQueryRowsSourceModel nextSource = subsources.getOrEmpty(childNode);
                    if (nextSource != null) {
                        Interval range = Interval.of(n.getRealInterval().a, childNode.getRealInterval().b);
                        boolean isLateral = childNode.findFirstChildOfName(STMKnownRuleNames.LATERAL_TERM) != null;
                        source = new SQLQueryRowsCrossJoinModel(range, childNode, source, nextSource, rightTableScope, isLateral);
                    } else {
                        // certain tableReference subtree was not recognized correctly, consider error message
                    }
                }
                return source;
            }
        }),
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

            STMTreeNode correlationSpecNode = n.findLastChildOfName(STMKnownRuleNames.correlationSpecification);
            if (correlationSpecNode != null) {
                STMTreeNode correlationNameNode = correlationSpecNode.findFirstChildOfName(STMKnownRuleNames.correlationName);
                SQLQuerySymbolEntry correlationName = correlationNameNode == null ? null : r.collectIdentifier(correlationNameNode, null);
                if (correlationName != null) {
                    List<SQLQuerySymbolEntry> correlationColumNames = r.collectColumnNameList(correlationSpecNode);
                    source = new SQLQueryRowsCorrelatedSourceModel(n, source, correlationName, correlationColumNames);
                    SQLQueryLexicalScope aliasesScope = new SQLQueryLexicalScope(correlationColumNames.size() + 1);
                    // TODO use r.openScope() instead?
                    aliasesScope.registerItem(correlationName);
                    correlationColumNames.forEach(aliasesScope::registerItem);
                    source.registerLexicalScope(aliasesScope);
                }
            }
            return source;
        }),
        Map.entry(STMKnownRuleNames.explicitTable, (n, cc, r) -> r.collectTableReference(n, false)),
        Map.entry(STMKnownRuleNames.tableValueConstructor, (n, cc, r) -> {
            List<STMTreeNode> rowNodes = n.findChildrenOfName(STMKnownRuleNames.rowValueConstructor);
            boolean hasErrors = false;
            List<SQLQueryValueFlattenedExpression> rows = new LinkedList<>();

            for (STMTreeNode rowNode : rowNodes) {
                STMTreeNode valueNode = rowNode.findFirstChildOfName(STMKnownRuleNames.rowValueConstructorElement);
                if (valueNode != null) {
                    hasErrors |= rowNode.hasErrorChildren() || valueNode.hasErrorChildren();
                    STMTreeNode actualValueNode = valueNode.findFirstNonErrorChild();
                    List<SQLQueryValueExpression> values = actualValueNode == null
                        ? Collections.emptyList()
                        : List.of(r.collectValueExpression(actualValueNode, null));
                    rows.addLast(new SQLQueryValueFlattenedExpression(rowNode, values));
                } else {
                    STMTreeNode rowValuesNode = rowNode.findFirstChildOfName(STMKnownRuleNames.rowValueConstructorList);
                    if (rowValuesNode != null) {
                        List<SQLQueryValueExpression> values = rowValuesNode.findChildrenOfName(
                            STMKnownRuleNames.rowValueConstructorElement).stream()
                                .map(en -> {
                                    STMTreeNode vn = en.findFirstNonErrorChild();
                                    return vn != null
                                        ? r.collectValueExpression(vn, null)
                                        : new SQLQueryValueFlattenedExpression(en, Collections.emptyList());
                                }).toList();
                        hasErrors |= rowNode.hasErrorChildren() || rowValuesNode.hasErrorChildren();
                        rows.addLast(new SQLQueryValueFlattenedExpression(rowNode, values));
                    } else if (cc.isEmpty()) {
                        rows.addLast(new SQLQueryValueFlattenedExpression(rowNode, Collections.emptyList()));
                    } else {
                        // TODO subquery as table-value rows source
                    }
                }
            }
            return new SQLQueryRowsTableValueModel(n, rows, hasErrors);
        })
    );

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
