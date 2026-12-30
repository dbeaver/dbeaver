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
package org.jkiss.dbeaver.model.sql.analyzer;

import org.jkiss.dbeaver.model.stm.STMKnownRuleNames;

import java.util.Set;

/**
 * Represents internal rules
 */
public class TableReferencesRules {

    public static final Set<String> expandRulesToTableRef = Set.of(
        STMKnownRuleNames.sqlQuery,
        STMKnownRuleNames.sqlQueryBody,
        STMKnownRuleNames.explainStatement,
        STMKnownRuleNames.explainableSqlQueryBody,
        STMKnownRuleNames.directSqlDataStatement,
        STMKnownRuleNames.insertStatement,
        STMKnownRuleNames.selectStatement,
        STMKnownRuleNames.updateStatement,
        STMKnownRuleNames.updateTargetTerm,
        STMKnownRuleNames.updateFromBeforeSet,
        STMKnownRuleNames.deleteStatement,
        STMKnownRuleNames.deleteTarget,
        STMKnownRuleNames.deleteUsingClause,
        STMKnownRuleNames.insertColumnsAndSource,
        STMKnownRuleNames.directSubqueryExpression,
        STMKnownRuleNames.queryExpression,
        STMKnownRuleNames.queryPipeline,
        STMKnownRuleNames.pipeParenthesizedSeed,
        STMKnownRuleNames.subquery,
        STMKnownRuleNames.nonJoinQueryTerm,
        STMKnownRuleNames.queryPrimary,
        STMKnownRuleNames.nonJoinQueryPrimary,
        STMKnownRuleNames.simpleTable,
        STMKnownRuleNames.joinedTable,
        STMKnownRuleNames.querySpecification,
        STMKnownRuleNames.naturalJoinTerm,
        STMKnownRuleNames.crossJoinTerm,
        STMKnownRuleNames.applyJoinTerm,
        STMKnownRuleNames.tableExpression,
        STMKnownRuleNames.fromFirstQuery,
        STMKnownRuleNames.fromClause,
        STMKnownRuleNames.fromClauseTerm,
        STMKnownRuleNames.parenthesizedFromGroup,
        STMKnownRuleNames.unparenthesizedSelectSource,
        STMKnownRuleNames.groupedFromTerm,
        STMKnownRuleNames.tableReference);

    public static final Set<String> extractRulesToTableRef = Set.of(
        STMKnownRuleNames.nonjoinedTableReference,
        STMKnownRuleNames.tableName
    );

    public static final Set<String> expandRulesToTableName = Set.of(
        STMKnownRuleNames.nonjoinedTableReference,
        STMKnownRuleNames.correlationSpecification,
        STMKnownRuleNames.onlyTableReference);

    public static final Set<String> extractRulesToTableName = Set.of(
        STMKnownRuleNames.tableName,
        STMKnownRuleNames.correlationName);

    private TableReferencesRules() {
        // private
    }
}
