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
package org.jkiss.dbeaver.model.stm;

import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;

public class STMKnownRuleNames {
    // root rule for script
    public static final String sqlQueries = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sqlQueries]; // EOF - don't stop early. must match all input
    public static final String sqlQuery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sqlQuery];
    public static final String sqlQueryBody = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sqlQueryBody];
    public static final String explainableSqlQueryBody = SQLStandardParser.ruleNames[SQLStandardParser.RULE_explainableSqlQueryBody];
    public static final String variableStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableStatement];
    public static final String variableDeclarationStatement =
        SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableDeclarationStatement];
    public static final String variableDeclaration = SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableDeclaration];
    public static final String variableAssignmentStatement =
        SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableAssignmentStatement];
    public static final String variableAssignment = SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableAssignment];
    public static final String variableName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableName];
    public static final String variableInitializer = SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableInitializer];

    public static final String directSqlDataStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_directSqlDataStatement];
    public static final String explainStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_explainStatement];
    public static final String selectStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStatement];

    // data type literals
    public static final String literal = SQLStandardParser.ruleNames[SQLStandardParser.RULE_literal];
    public static final String unsignedNumericLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_unsignedNumericLiteral];
    public static final String signedNumericLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_signedNumericLiteral];
    public static final String characterStringLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_characterStringLiteral];
    public static final String generalLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_generalLiteral];
    public static final String datetimeLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_datetimeLiteral];
    public static final String dateLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dateLiteral];
    public static final String timeLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_timeLiteral];
    public static final String timestampLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_timestampLiteral];
    // intervalLiteral: INTERVAL (Sign)? StringLiteralContent intervalQualifier;
    public static final String intervalLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalLiteral];
    public static final String hexadecimalLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_hexadecimalLiteral];
    public static final String typedLiteral = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedLiteral];

    // identifiers
    public static final String characterSetSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_characterSetSpecification];
    public static final String characterSetName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_characterSetName];
    public static final String schemaName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_schemaName];
    public static final String qualifiedName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_qualifiedName];
    public static final String identifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_identifier];
    public static final String actualIdentifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_actualIdentifier];
    public static final String cursorName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_cursorName];

    // data types
    public static final String dataType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dataType];
    public static final String typeModifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typeModifier];
    public static final String signatureModifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_signatureModifier];
    public static final String routineParameterDefault = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineParameterDefault];
    public static final String typeArguments = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typeArguments];
    public static final String typedLiteralDataType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedLiteralDataType];
    public static final String typedLiteralName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedLiteralName];
    public static final String qualifiedTypedLiteralName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_qualifiedTypedLiteralName];
    public static final String typedLiteralPrecision = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedLiteralPrecision];
    public static final String typedLiteralTypeModifiers = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedLiteralTypeModifiers];
    public static final String typeContinuation = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typeContinuation];
    public static final String localVariableType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_localVariableType];
    public static final String googleSqlType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlType];
    public static final String googleSqlPairedType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlPairedType];
    public static final String googleSqlStructType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlStructType];
    public static final String googleSqlPairedStructType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlPairedStructType];
    public static final String googleSqlArrayType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlArrayType];
    public static final String googleSqlPairedArrayType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlPairedArrayType];
    public static final String googleSqlPairedRangeType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_googleSqlPairedRangeType];
    public static final String datetimeType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_datetimeType];
    public static final String intervalType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalType];
    public static final String intervalQualifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalQualifier];
    public static final String startField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_startField];
    public static final String nonSecondDatetimeField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nonSecondDatetimeField];
    public static final String intervalLeadingFieldPrecision = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalLeadingFieldPrecision];
    public static final String endField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_endField];
    public static final String intervalFractionalSecondsPrecision = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalFractionalSecondsPrecision];
    public static final String singleDatetimeField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_singleDatetimeField];

    // column definition
    public static final String columnDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnDefinition];
    public static final String columnName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnName];
    public static final String columnIndex = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnIndex];
    public static final String columnAttribute = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnAttribute];

    // column values
    public static final String defaultClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_defaultClause];
    public static final String onUpdateClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_onUpdateClause];

    // column constraints
    public static final String columnConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnConstraintDefinition];
    public static final String constraintNameDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintNameDefinition];
    public static final String constraintName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintName];
    public static final String columnConstraint = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnConstraint];
    public static final String checkConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_checkConstraintDefinition];
    public static final String columnConstraintNotNull = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnConstraintNotNull];
    public static final String columnConstraintNullable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnConstraintNullable];
    public static final String columnConstraintUnique = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnConstraintUnique];
    public static final String columnConstraintPrimaryKey = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnConstraintPrimaryKey];

    // references
    public static final String referencesSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referencesSpecification];
    public static final String referencedTableAndColumns = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referencedTableAndColumns];
    public static final String tableName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableName];
    public static final String referenceColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referenceColumnList];
    public static final String columnNameList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnNameList];
    public static final String matchType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_matchType];
    public static final String referentialTriggeredAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referentialTriggeredAction];
    public static final String updateRule = SQLStandardParser.ruleNames[SQLStandardParser.RULE_updateRule];
    public static final String referentialAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referentialAction];
    public static final String deleteRule = SQLStandardParser.ruleNames[SQLStandardParser.RULE_deleteRule];

    // search conditions
    public static final String searchCondition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_searchCondition]; // (.*?) - for error recovery
    public static final String booleanTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_booleanTerm];
    public static final String booleanXorTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_booleanXorTerm];
    public static final String booleanFactor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_booleanFactor];
    public static final String booleanTest = SQLStandardParser.ruleNames[SQLStandardParser.RULE_booleanTest];
    public static final String booleanPrimary = SQLStandardParser.ruleNames[SQLStandardParser.RULE_booleanPrimary];

    public static final String rowValuePredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rowValuePredicate];
    public static final String distinctPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_distinctPredicate];
    public static final String comparisonPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_comparisonPredicate];
    public static final String betweenPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_betweenPredicate];
    public static final String inPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_inPredicate];
    public static final String nullPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nullPredicate];
    public static final String quantifiedComparisonPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_quantifiedComparisonPredicate];
    public static final String matchPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_matchPredicate];
    public static final String overlapsPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_overlapsPredicate];

    public static final String compOp = SQLStandardParser.ruleNames[SQLStandardParser.RULE_compOp];
    public static final String regexCompOp = SQLStandardParser.ruleNames[SQLStandardParser.RULE_regexCompOp];
    public static final String quantifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_quantifier];
    public static final String truthValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_truthValue];
    public static final String existsPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_existsPredicate];
    public static final String likePredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_likePredicate];
    public static final String pattern = SQLStandardParser.ruleNames[SQLStandardParser.RULE_pattern];
    public static final String escapeCharacter = SQLStandardParser.ruleNames[SQLStandardParser.RULE_escapeCharacter];
    public static final String inPredicateValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_inPredicateValue];
    public static final String inPredicateTable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_inPredicateTable];

    public static final String rowValueConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rowValueConstructor];
    public static final String rowValueConstructorElement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rowValueConstructorElement];
    public static final String nullSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nullSpecification];
    public static final String defaultSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_defaultSpecification];
    public static final String rowValueConstructorList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rowValueConstructorList];
    public static final String rowSubquery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rowSubquery];
    public static final String generalValueSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_generalValueSpecification];
    public static final String parameterSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_parameterSpecification];
    public static final String parameterName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_parameterName];
    public static final String indicatorParameter = SQLStandardParser.ruleNames[SQLStandardParser.RULE_indicatorParameter];
    public static final String dynamicParameterSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dynamicParameterSpecification];
    public static final String columnReference = SQLStandardParser.ruleNames[SQLStandardParser.RULE_columnReference];
    public static final String tupleRefSuffix = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tupleRefSuffix];
    public static final String valueReference = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueReference];

    public static final String valueRefNestedExpr = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueRefNestedExpr];
    public static final String parenthesizedRowTail = SQLStandardParser.ruleNames[SQLStandardParser.RULE_parenthesizedRowTail];
    public static final String valueRefIndexingStep = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueRefIndexingStep];
    public static final String valueRefIndexingStepDirect = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueRefIndexingStepDirect];
    public static final String valueRefIndexingStepSlice = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueRefIndexingStepSlice];
    public static final String valueRefMemberStep = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueRefMemberStep];

    public static final String valueExpressionAttributeSpec = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueExpressionAttributeSpec];
    public static final String valueExpressionCastSpec = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueExpressionCastSpec];
    public static final String castTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castTarget];
    public static final String castKeyword = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castKeyword];
    public static final String castFormatClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castFormatClause];
    public static final String castArrayDimension = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castArrayDimension];
    public static final String mysqlCastArraySuffix = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mysqlCastArraySuffix];
    public static final String castRowType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castRowType];
    public static final String conditionalTail = SQLStandardParser.ruleNames[SQLStandardParser.RULE_conditionalTail];
    public static final String conditionalThenExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_conditionalThenExpression];
    public static final String specialFunctionCall = SQLStandardParser.ruleNames[SQLStandardParser.RULE_specialFunctionCall];
    public static final String jdbcFunctionEscape = SQLStandardParser.ruleNames[SQLStandardParser.RULE_jdbcFunctionEscape];
    public static final String sequenceNextValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sequenceNextValue];
    public static final String connectByRootExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_connectByRootExpression];
    public static final String matchAgainstExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_matchAgainstExpression];
    public static final String variableExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_variableExpression];

    public static final String correlationName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_correlationName];

    public static final String withClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_withClause];
    public static final String cteList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_cteList];
    public static final String with_list_element = SQLStandardParser.ruleNames[SQLStandardParser.RULE_with_list_element];
    public static final String queryName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryName];

    // select, subquery
    public static final String scalarSubquery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_scalarSubquery];
    public static final String subquery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_subquery];
    public static final String unionTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_unionTerm];
    public static final String exceptTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_exceptTerm];
    public static final String nonJoinQueryExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nonJoinQueryExpression];
    public static final String nonJoinQueryTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nonJoinQueryTerm];
    public static final String intersectTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intersectTerm];
    public static final String nonJoinQueryPrimary = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nonJoinQueryPrimary];
    public static final String simpleTable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_simpleTable];
    public static final String querySpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_querySpecification];
    public static final String setQuantifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setQuantifier];
    public static final String selectStraightJoinClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStraightJoinClause];
    public static final String selectSkipClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectSkipClause];
    public static final String selectFirstClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectFirstClause];
    public static final String selectMySqlModifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectMySqlModifier];
    public static final String topExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_topExpression];
    public static final String selectValueShape = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectValueShape];
    public static final String distinctOnClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_distinctOnClause];
    public static final String selectList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectList]; // (Comma selectSublist)* contains any quantifier for error recovery;
    public static final String selectSublist = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectSublist]; // (.*?) for whole rule to handle select fields autocompletion when from immediately after select
    public static final String selectStarModifiers = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStarModifiers];
    public static final String selectStarExclusion = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStarExclusion];
    public static final String selectStarQualifiedExclusion = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStarQualifiedExclusion];
    public static final String selectStarReplace = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStarReplace];
    public static final String selectStarReplacement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStarReplacement];
    public static final String derivedColumn = SQLStandardParser.ruleNames[SQLStandardParser.RULE_derivedColumn];
    public static final String asClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_asClause];
    public static final String projectionQuotedAlias = SQLStandardParser.ruleNames[SQLStandardParser.RULE_projectionQuotedAlias];
    public static final String tableExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableExpression];
    public static final String queryPrimary = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryPrimary];
    public static final String queryTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryTerm];
    public static final String queryExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryExpression];
    public static final String queryPipeline = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryPipeline];
    public static final String pipeParenthesizedSeed = SQLStandardParser.ruleNames[SQLStandardParser.RULE_pipeParenthesizedSeed];
    public static final String pipeSelectList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_pipeSelectList];
    public static final String pipeSelectItem = SQLStandardParser.ruleNames[SQLStandardParser.RULE_pipeSelectItem];
    public static final String queryResultTail = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryResultTail];
    public static final String queryOptionClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryOptionClause];
    public static final String clickHouseSettingsClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_clickHouseSettingsClause];
    public static final String queryFormatClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryFormatClause];
    public static final String queryRowLimiting = SQLStandardParser.ruleNames[SQLStandardParser.RULE_queryRowLimiting];
    public static final String deleteTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_deleteTarget];
    public static final String deleteUsingClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_deleteUsingClause];
    public static final String deleteNamedTargets = SQLStandardParser.ruleNames[SQLStandardParser.RULE_deleteNamedTargets];
    public static final String deleteNamedTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_deleteNamedTarget];
    public static final String forPortionClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_forPortionClause];
    public static final String updateTargetTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_updateTargetTerm];
    public static final String updateFromBeforeSet = SQLStandardParser.ruleNames[SQLStandardParser.RULE_updateFromBeforeSet];
    public static final String mergeTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeTarget];
    public static final String mergeUsing = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeUsing];
    public static final String mergeOn = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeOn];
    public static final String mergeWhenClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeWhenClause];
    public static final String mergeBranchPredicate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeBranchPredicate];
    public static final String mergeMatchSide = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeMatchSide];
    public static final String mergeUpdate = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeUpdate];
    public static final String mergeInsert = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeInsert];
    public static final String mergeActionWhere = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeActionWhere];
    public static final String mergeDeleteWhere = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mergeDeleteWhere];
    public static final String dmlReturningClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dmlReturningClause];
    public static final String cteDmlSubquery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_cteDmlSubquery];
    public static final String cteSearchClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_cteSearchClause];
    public static final String cteCycleClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_cteCycleClause];
    public static final String returningAliases = SQLStandardParser.ruleNames[SQLStandardParser.RULE_returningAliases];
    public static final String returningAlias = SQLStandardParser.ruleNames[SQLStandardParser.RULE_returningAlias];
    public static final String returningInto = SQLStandardParser.ruleNames[SQLStandardParser.RULE_returningInto];
    public static final String returningTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_returningTarget];
    public static final String dmlOutputClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dmlOutputClause];
    public static final String dmlOutputItem = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dmlOutputItem];
    public static final String dmlResultItem = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dmlResultItem];
    public static final String outputInto = SQLStandardParser.ruleNames[SQLStandardParser.RULE_outputInto];

    // from
    public static final String fromClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fromClause];
    public static final String fromFirstQuery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fromFirstQuery];
    public static final String fromClauseTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fromClauseTerm];
    public static final String nonjoinedTableReference = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nonjoinedTableReference];
    public static final String fromValuesConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fromValuesConstructor];
    public static final String fromValuesRow = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fromValuesRow];
    public static final String fromScalarValuesRow = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fromScalarValuesRow];
    public static final String onlyTableReference = SQLStandardParser.ruleNames[SQLStandardParser.RULE_onlyTableReference];
    public static final String parenthesizedJoinedTable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_parenthesizedJoinedTable];
    public static final String parenthesizedFromGroup = SQLStandardParser.ruleNames[SQLStandardParser.RULE_parenthesizedFromGroup];
    public static final String unparenthesizedSelectSource = SQLStandardParser.ruleNames[SQLStandardParser.RULE_unparenthesizedSelectSource];
    public static final String groupedFromTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupedFromTerm];
    public static final String tableReference = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableReference]; // '.*' to handle incomplete queries
    public static final String tableReferenceHints = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableReferenceHints]; // dialect-specific options, should be described and moved to dialects in future
    public static final String joinedTable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_joinedTable];
    public static final String correlationSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_correlationSpecification];
    public static final String tablePivotClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tablePivotClause];
    public static final String typedCorrelationColumns = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedCorrelationColumns];
    public static final String typedCorrelationColumn = SQLStandardParser.ruleNames[SQLStandardParser.RULE_typedCorrelationColumn];
    public static final String derivedColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_derivedColumnList];
    public static final String derivedTable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_derivedTable];
    public static final String tableSubquery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableSubquery];

    //joins
    public static final String crossJoinTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_crossJoinTerm];
    public static final String applyJoinTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_applyJoinTerm];
    public static final String naturalJoinTerm = SQLStandardParser.ruleNames[SQLStandardParser.RULE_naturalJoinTerm]; // (.*?) - for error recovery
    public static final String joinType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_joinType];
    public static final String semiJoinType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_semiJoinType];
    public static final String outerJoinType = SQLStandardParser.ruleNames[SQLStandardParser.RULE_outerJoinType];
    public static final String joinSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_joinSpecification];
    public static final String joinOnSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_joinOnSpecification];
    public static final String joinCondition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_joinCondition];
    public static final String additionalJoinCondition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_additionalJoinCondition];
    public static final String namedColumnsJoin = SQLStandardParser.ruleNames[SQLStandardParser.RULE_namedColumnsJoin];
    public static final String joinColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_joinColumnList];

    // conditions
    public static final String whereClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_whereClause];
    public static final String clickHousePrewhereClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_clickHousePrewhereClause];
    public static final String selectPreferringClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectPreferringClause];
    public static final String preferringClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_preferringClause];
    public static final String groupByClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupByClause];
    public static final String groupByAll = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupByAll];
    public static final String groupingElementList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupingElementList];
    public static final String groupingElement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupingElement];
    public static final String groupingSets = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupingSets];
    public static final String rollup = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rollup];
    public static final String cube = SQLStandardParser.ruleNames[SQLStandardParser.RULE_cube];
    public static final String groupingSet = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupingSet];
    public static final String groupingColumnReference = SQLStandardParser.ruleNames[SQLStandardParser.RULE_groupingColumnReference];
    public static final String havingClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_havingClause];
    public static final String qualifyClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_qualifyClause];
    public static final String tableValueConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableValueConstructor];
    public static final String explicitTable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_explicitTable];
    public static final String correspondingSpec = SQLStandardParser.ruleNames[SQLStandardParser.RULE_correspondingSpec];
    public static final String correspondingColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_correspondingColumnList];
    public static final String caseExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_caseExpression];
    public static final String caseAbbreviation = SQLStandardParser.ruleNames[SQLStandardParser.RULE_caseAbbreviation];
    public static final String simpleCase = SQLStandardParser.ruleNames[SQLStandardParser.RULE_simpleCase];
    public static final String simpleWhenClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_simpleWhenClause];
    public static final String result = SQLStandardParser.ruleNames[SQLStandardParser.RULE_result];
    public static final String elseClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_elseClause];
    public static final String searchedCase = SQLStandardParser.ruleNames[SQLStandardParser.RULE_searchedCase];
    public static final String searchedWhenClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_searchedWhenClause];
    public static final String castSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castSpecification];
    public static final String castOperand = SQLStandardParser.ruleNames[SQLStandardParser.RULE_castOperand];

    // functions and operators
    public static final String valueExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueExpression];
    public static final String valueExpressionAtom = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueExpressionAtom];
    public static final String arrayValueConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_arrayValueConstructor];
    public static final String explicitRowConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_explicitRowConstructor];
    public static final String structValueConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_structValueConstructor];
    public static final String mapValueConstructor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mapValueConstructor];
    public static final String mapValueKey = SQLStandardParser.ruleNames[SQLStandardParser.RULE_mapValueKey];
    public static final String arrayElementList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_arrayElementList];
    public static final String dialectKnownValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dialectKnownValue];
    public static final String valueExpressionPrimary = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueExpressionPrimary];
    public static final String characterValueExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_characterValueExpression];
    public static final String numericValueExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_numericValueExpression];
    public static final String sign = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sign];
    public static final String factor = SQLStandardParser.ruleNames[SQLStandardParser.RULE_factor];
    public static final String term = SQLStandardParser.ruleNames[SQLStandardParser.RULE_term];
    public static final String scalarOperationTail = SQLStandardParser.ruleNames[SQLStandardParser.RULE_scalarOperationTail];
    public static final String jsonPathOperand = SQLStandardParser.ruleNames[SQLStandardParser.RULE_jsonPathOperand];

    public static final String intervalExpressionBased = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalExpressionBased];
    public static final String intervalValueExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_intervalValueExpression];

    public static final String extractSource = SQLStandardParser.ruleNames[SQLStandardParser.RULE_extractSource];

    public static final String extractExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_extractExpression];
    public static final String extractPrimary = SQLStandardParser.ruleNames[SQLStandardParser.RULE_extractPrimary];
    public static final String extractField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_extractField];
    public static final String datetimeField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_datetimeField];
    public static final String timeZoneField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_timeZoneField];

    // constraints
    public static final String constraintAttributes = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintAttributes];
    public static final String constraintCheckTime = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintCheckTime];
    public static final String tableConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableConstraintDefinition];
    public static final String tableConstraint = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableConstraint];
    public static final String uniqueConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_uniqueConstraintDefinition];
    public static final String uniqueColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_uniqueColumnList];
    public static final String uniqueConstraintKey = SQLStandardParser.ruleNames[SQLStandardParser.RULE_uniqueConstraintKey];
    public static final String referentialConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referentialConstraintDefinition];
    public static final String referencingColumns = SQLStandardParser.ruleNames[SQLStandardParser.RULE_referencingColumns];

    // order by
    public static final String orderByClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_orderByClause];
    public static final String limitClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_limitClause];
    public static final String limitByClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_limitByClause];
    public static final String limitByKeys = SQLStandardParser.ruleNames[SQLStandardParser.RULE_limitByKeys];
    public static final String fetchClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_fetchClause];
    public static final String sortSpecificationList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sortSpecificationList];
    public static final String sortSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sortSpecification];
    public static final String sortKey = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sortKey];
    public static final String orderingSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_orderingSpecification];

    // schema definition
    public static final String sqlSchemaStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sqlSchemaStatement];
    public static final String schemaDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_schemaDefinition];
    public static final String schemaNameClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_schemaNameClause];
    public static final String schemaAuthorizationIdentifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_schemaAuthorizationIdentifier];
    public static final String authorizationIdentifier = SQLStandardParser.ruleNames[SQLStandardParser.RULE_authorizationIdentifier];
    public static final String schemaCharacterSetSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_schemaCharacterSetSpecification];
    public static final String schemaElement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_schemaElement];

    // table definition
    public static final String createTableStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createTableStatement];
    public static final String createTableHead = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createTableHead];
    public static final String createTableLikeClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createTableLikeClause];
    public static final String createTableLikeColumns = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createTableLikeColumns];
    public static final String createViewStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createViewStatement];
    public static final String alterViewStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterViewStatement];
    public static final String viewColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_viewColumnList];
    public static final String levelsClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_levelsClause];
    public static final String tableElementList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableElementList];
    public static final String tableElement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableElement];

    // schema ddl
    public static final String createIndexStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createIndexStatement];
    public static final String createNamedObjectStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createNamedObjectStatement];
    public static final String createObjectKind = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createObjectKind];
    public static final String alterNamedObjectStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterNamedObjectStatement];
    public static final String alterObjectKind = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterObjectKind];
    public static final String dropNamedObjectStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropNamedObjectStatement];
    public static final String dropObjectKind = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropObjectKind];
    public static final String dropIndexStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropIndexStatement];
    public static final String renameNamedObjectStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameNamedObjectStatement];
    public static final String renameObjectKind = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameObjectKind];
    public static final String createCatalogDatabaseStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createCatalogDatabaseStatement];
    public static final String alterContainerStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterContainerStatement];
    public static final String renameContainerAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameContainerAction];
    public static final String dropCatalogDatabaseStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropCatalogDatabaseStatement];
    public static final String containerKind = SQLStandardParser.ruleNames[SQLStandardParser.RULE_containerKind];
    public static final String alterContainerKind = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterContainerKind];
    public static final String dropSchemaStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropSchemaStatement];
    public static final String dropBehaviour = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropBehaviour];
    public static final String alterTableStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterTableStatement];
    public static final String alterTableAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterTableAction];
    public static final String setTableSchemaAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setTableSchemaAction];
    public static final String addColumnDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_addColumnDefinition];
    public static final String alterColumnDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterColumnDefinition];
    public static final String renameColumnDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameColumnDefinition];
    public static final String renameTableConstraintAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameTableConstraintAction];
    public static final String renameTableIndexAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameTableIndexAction];
    public static final String renameTableAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_renameTableAction];
    public static final String alterColumnAction = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterColumnAction];
    public static final String setColumnDefaultClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setColumnDefaultClause];
    public static final String dropColumnDefaultClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropColumnDefaultClause];
    public static final String setColumnTypeClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setColumnTypeClause];
    public static final String alterColumnUsingClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_alterColumnUsingClause];
    public static final String setColumnNotNullClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setColumnNotNullClause];
    public static final String dropColumnNotNullClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropColumnNotNullClause];
    public static final String dropColumnDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropColumnDefinition];
    public static final String addTableConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_addTableConstraintDefinition];
    public static final String dropTableConstraintDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropTableConstraintDefinition];
    public static final String dropTableStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropTableStatement];
    public static final String dropViewStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropViewStatement];
    public static final String dropProcedureStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropProcedureStatement];
    public static final String dropCharacterSetStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_dropCharacterSetStatement];
    public static final String ifExistsSpec = SQLStandardParser.ruleNames[SQLStandardParser.RULE_ifExistsSpec];

    // data statements
    public static final String selectStatementSingleRow = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectStatementSingleRow];
    public static final String selectIntoClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectIntoClause];
    public static final String selectTargetList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectTargetList];
    public static final String selectTargetItem = SQLStandardParser.ruleNames[SQLStandardParser.RULE_selectTargetItem];
    public static final String deleteStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_deleteStatement];
    public static final String insertStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertStatement];
    public static final String insertColumnsAndSource = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertColumnsAndSource];
    public static final String oracleMultiInsert = SQLStandardParser.ruleNames[SQLStandardParser.RULE_oracleMultiInsert];
    public static final String oracleInsertWhen = SQLStandardParser.ruleNames[SQLStandardParser.RULE_oracleInsertWhen];
    public static final String oracleInsertElse = SQLStandardParser.ruleNames[SQLStandardParser.RULE_oracleInsertElse];
    public static final String oracleInsertInto = SQLStandardParser.ruleNames[SQLStandardParser.RULE_oracleInsertInto];
    public static final String oracleInsertValues = SQLStandardParser.ruleNames[SQLStandardParser.RULE_oracleInsertValues];
    public static final String insertBulk = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertBulk];
    public static final String insertBulkColumn = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertBulkColumn];
    public static final String insertBulkOptions = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertBulkOptions];
    public static final String insertBulkOption = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertBulkOption];
    public static final String insertBulkOrderColumn = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertBulkOrderColumn];
    public static final String insertTargetAlias = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertTargetAlias];
    public static final String insertRowAlias = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertRowAlias];
    public static final String insertSingularValues = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertSingularValues];
    public static final String insertSetSource = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertSetSource];
    public static final String insertConflictClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertConflictClause];
    public static final String insertConflictTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertConflictTarget];
    public static final String insertConflictIndexElement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertConflictIndexElement];
    public static final String createTableAsQuery = SQLStandardParser.ruleNames[SQLStandardParser.RULE_createTableAsQuery];
    public static final String insertColumnList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_insertColumnList];
    public static final String updateStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_updateStatement];
    public static final String setClauseList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setClauseList];
    public static final String setClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setClause];
    public static final String setTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setTarget];
    public static final String setTargetList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setTargetList];
    public static final String updateSource = SQLStandardParser.ruleNames[SQLStandardParser.RULE_updateSource];
    public static final String updateValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_updateValue];

    // transactions
    public static final String sqlTransactionStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sqlTransactionStatement];
    public static final String setTransactionStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setTransactionStatement];
    public static final String transactionMode = SQLStandardParser.ruleNames[SQLStandardParser.RULE_transactionMode];
    public static final String isolationLevel = SQLStandardParser.ruleNames[SQLStandardParser.RULE_isolationLevel];
    public static final String levelOfIsolation = SQLStandardParser.ruleNames[SQLStandardParser.RULE_levelOfIsolation];
    public static final String transactionAccessMode = SQLStandardParser.ruleNames[SQLStandardParser.RULE_transactionAccessMode];
    public static final String setConstraintsModeStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setConstraintsModeStatement];
    public static final String constraintNameList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintNameList];
    public static final String commitStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_commitStatement];
    public static final String rollbackStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_rollbackStatement];
    public static final String callStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_callStatement];
    public static final String callStatementParams = SQLStandardParser.ruleNames[SQLStandardParser.RULE_callStatementParams];
    public static final String executeArgumentList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_executeArgumentList];

    // session
    public static final String sqlSessionStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_sqlSessionStatement];
    public static final String setCatalogStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setCatalogStatement];
    public static final String valueSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_valueSpecification];
    public static final String setSchemaStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setSchemaStatement];
    public static final String setNamesStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setNamesStatement];
    public static final String setSessionAuthorizationIdentifierStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setSessionAuthorizationIdentifierStatement];
    public static final String setLocalTimeZoneStatement = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setLocalTimeZoneStatement];
    public static final String setTimeZoneValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_setTimeZoneValue];

    // unknown keyword, data type or function name
    public static final String anyWord = SQLStandardParser.ruleNames[SQLStandardParser.RULE_anyWord];
    public static final String anyValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_anyValue];
    public static final String anyWordWithAnyValue = SQLStandardParser.ruleNames[SQLStandardParser.RULE_anyWordWithAnyValue];
    public static final String anyProperty = SQLStandardParser.ruleNames[SQLStandardParser.RULE_anyProperty];
    public static final String anyWordsWithProperty = SQLStandardParser.ruleNames[SQLStandardParser.RULE_anyWordsWithProperty];
    public static final String functionCallExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_functionCallExpression];
    public static final String nthValueFromClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nthValueFromClause];
    public static final String functionCallCore = SQLStandardParser.ruleNames[SQLStandardParser.RULE_functionCallCore];
    public static final String functionCallTargetName = SQLStandardParser.ruleNames[SQLStandardParser.RULE_functionCallTargetName];
    public static final String functionCallOperand = SQLStandardParser.ruleNames[SQLStandardParser.RULE_functionCallOperand];
    public static final String lambdaCallArgument = SQLStandardParser.ruleNames[SQLStandardParser.RULE_lambdaCallArgument];
    public static final String chainedCallArguments = SQLStandardParser.ruleNames[SQLStandardParser.RULE_chainedCallArguments];
    public static final String approximateCallPrefix = SQLStandardParser.ruleNames[SQLStandardParser.RULE_approximateCallPrefix];
    public static final String nullTreatment = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nullTreatment];
    public static final String aggregateOrderByClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_aggregateOrderByClause];
    public static final String aggregateHavingClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_aggregateHavingClause];
    public static final String aggregateSortSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_aggregateSortSpecification];
    public static final String separatorClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_separatorClause];
    public static final String withinDistinctClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_withinDistinctClause];
    public static final String withinGroupClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_withinGroupClause];
    public static final String keepClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_keepClause];
    public static final String filterClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_filterClause];
    public static final String inCallFilterClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_inCallFilterClause];
    public static final String overClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_overClause];
    public static final String windowClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_windowClause];
    public static final String streamingWindowClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_streamingWindowClause];
    public static final String streamingWindowDuration = SQLStandardParser.ruleNames[SQLStandardParser.RULE_streamingWindowDuration];
    public static final String emitChangesClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_emitChangesClause];
    public static final String windowDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_windowDefinition];
    public static final String windowSpecification = SQLStandardParser.ruleNames[SQLStandardParser.RULE_windowSpecification];
    public static final String directSubqueryExpression = SQLStandardParser.ruleNames[SQLStandardParser.RULE_directSubqueryExpression];

    public static final String tableHintKeywords = SQLStandardParser.ruleNames[SQLStandardParser.RULE_tableHintKeywords];

    public static final String nonReserved = SQLStandardParser.ruleNames[SQLStandardParser.RULE_nonReserved];

    // procedural declarations
    public static final String routineDefinition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineDefinition];
    public static final String routineSignature = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineSignature];
    public static final String routineArgument = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineArgument];
    public static final String routinePreamble = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routinePreamble];
    public static final String routineReturnClause = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineReturnClause];
    public static final String routineResultList = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineResultList];
    public static final String routineResultField = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineResultField];
    public static final String routineTrailing = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineTrailing];
    public static final String routineBody = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineBody];
    public static final String routineBodyContent = SQLStandardParser.ruleNames[SQLStandardParser.RULE_routineBodyContent];
    public static final String triggerHeaderPart = SQLStandardParser.ruleNames[SQLStandardParser.RULE_triggerHeaderPart];
    public static final String triggerTransition = SQLStandardParser.ruleNames[SQLStandardParser.RULE_triggerTransition];
    public static final String triggerBody = SQLStandardParser.ruleNames[SQLStandardParser.RULE_triggerBody];
    public static final String constraintTriggerTarget = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintTriggerTarget];
    public static final String constraintTriggerBody = SQLStandardParser.ruleNames[SQLStandardParser.RULE_constraintTriggerBody];
    public static final String localVariableDeclaration = SQLStandardParser.ruleNames[SQLStandardParser.RULE_localVariableDeclaration];
    public static final String localVariableDeclarationContents =
        SQLStandardParser.ruleNames[SQLStandardParser.RULE_localVariableDeclarationContents];
    public static final String localTypedVariable = SQLStandardParser.ruleNames[SQLStandardParser.RULE_localTypedVariable];

    public static final String ARRAY_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.ARRAY);
    public static final String EXTRACT_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.EXTRACT);
    public static final String RECURSIVE_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.RECURSIVE);
    public static final String SET_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.SET);
    public static final String DO_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.DO);
    public static final String SELECT_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.SELECT);
    public static final String FROM_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.FROM);
    public static final String INTO_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.INTO);
    public static final String NOT_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.NOT);
    public static final String ASTERISK_TERM = SQLStandardParser.VOCABULARY.getSymbolicName(SQLStandardParser.Asterisk);
    public static final String DOLLAR_TERM = SQLStandardParser.VOCABULARY.getSymbolicName(SQLStandardParser.Dollar);
    public static final String PERIOD_TERM = SQLStandardParser.VOCABULARY.getSymbolicName(SQLStandardParser.Period);
    public static final String LEFT_PAREN_TERM = SQLStandardParser.VOCABULARY.getSymbolicName(SQLStandardParser.LeftParen);
    public static final String RIGHT_PAREN_TERM = SQLStandardParser.VOCABULARY.getSymbolicName(SQLStandardParser.RightParen);
    public static final String LATERAL_TERM = SQLStandardParser.VOCABULARY.getSymbolicName(SQLStandardParser.LATERAL);
    public static final String FUNCTION_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.FUNCTION);
    public static final String PROCEDURE_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.PROCEDURE);
    public static final String PROC_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.PROC);
    public static final String RETURN_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.RETURN);
    public static final String RETURNS_TERM = SQLStandardLexer.VOCABULARY.getSymbolicName(SQLStandardLexer.RETURNS);
}
