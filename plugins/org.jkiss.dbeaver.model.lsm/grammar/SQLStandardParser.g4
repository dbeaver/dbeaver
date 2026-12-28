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
parser grammar SQLStandardParser;

options {
    tokenVocab=SQLStandardLexer;
    superClass=org.jkiss.dbeaver.model.stm.STMParserOverrides;
    contextSuperClass=org.jkiss.dbeaver.model.stm.STMTreeRuleNode;
}

@header {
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
    package org.jkiss.dbeaver.model.lsm.sql.impl.syntax;

    import java.util.*;

    import org.jkiss.dbeaver.model.lsm.*;
    import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
    import org.jkiss.dbeaver.model.sql.SQLDialectFeatures.VendorExpressionSyntax;
}

@parser::members {
    private final Set<Integer> nonCorrelationNameTokens = Set.of(
        SQLStandardLexer.CROSS,
        SQLStandardLexer.JOIN,
        SQLStandardLexer.INNER,
        SQLStandardLexer.OUTER,
        SQLStandardLexer.UNION,
        SQLStandardLexer.LEFT,
        SQLStandardLexer.RIGHT,
        SQLStandardLexer.FULL,
        SQLStandardLexer.NATURAL,
        SQLStandardLexer.STRAIGHT_JOIN
    );

    private boolean isAnonymousParametersEnabled;
    private Map<String, Set<Integer>> lambdaCallArgumentPositions = Map.of();

    private boolean lambdaCallArgumentAhead() {
        if (this.lambdaCallArgumentPositions.isEmpty() || _input.LA(2) != JsonArrow && _input.LA(1) != LeftParen) {
            return false;
        }
        // Walk back to the enclosing call, counting only argument separators at its level.
        // This is token-based so it also works during ANTLR prediction before the call context exists.
        int depth = 0;
        int position = 1;
        for (int offset = 1; ; offset++) {
            Token previous = _input.LT(-offset);
            if (previous == null) {
                return false;
            }
            switch (previous.getType()) {
                case RightParen, RightBracket, RightBrace -> depth++;
                case LeftParen -> {
                    if (depth-- == 0) {
                        Token name = _input.LT(-offset - 1);
                        return name != null && this.lambdaCallArgumentPositions
                            .getOrDefault(name.getText().toUpperCase(Locale.ROOT), Set.of()).contains(position);
                    }
                }
                case LeftBracket, LeftBrace -> {
                    if (depth-- == 0) {
                        return false;
                    }
                }
                case Comma -> {
                    if (depth == 0) {
                        position++;
                    }
                }
                default -> { }
            }
        }
    }
    private boolean isNamedParametersEnabled;
    private boolean doubleAmpersandForLogicalAnd;
    private boolean matchAgainstSupported;
    private boolean limitBySupported;
    private boolean postgreSQLSymbolicOperatorsSupported;
    private Set<VendorExpressionSyntax> vendorExpressionSyntax = Set.of();

    private boolean supports(VendorExpressionSyntax syntax) {
        return this.vendorExpressionSyntax.contains(syntax);
    }

    private boolean legacyOuterJoinOperatorAhead() {
        // Leave the component tokens available to parsers for assignments and ordinary arithmetic.
        int first = _input.LA(1);
        int second = _input.LA(2);
        return supports(VendorExpressionSyntax.LEGACY_TSQL_OUTER_JOIN)
            && (first == Asterisk && second == EqualsOperator || first == EqualsOperator && second == Asterisk)
            && _input.LT(1).getStopIndex() + 1 == _input.LT(2).getStartIndex();
    }
    private Set<String> typeModifierKeywords = Collections.emptySet();
    private Set<String> typedLiteralPrefixes = Collections.emptySet();
    private boolean supportsArbitraryTypedLiteralPrefixes;
    private boolean googleSqlConstructors;
    private boolean duckDbConstructors;

    private boolean constructorCallAhead() {
        int token = _input.LA(1);
        return _input.LA(2) == LeftParen && (token == ROW || googleSqlConstructors && token == STRUCT);
    }

    private boolean identifierTextAhead(String... words) {
        Token token = _input.LT(1);
        if (token.getType() == Identifier) {
            for (String word : words) {
                if (word.equalsIgnoreCase(token.getText())) {
                    return true;
                }
            }
        }
        return false;
    }

    private Set<String> signatureModifierKeywords = Collections.emptySet();
    private Set<String> knownTypeNames = Collections.emptySet();
    private int maxKnownTypeWords = 1;
    private SQLDialectFeatures.KnownValues knownValues;

    private record KnownValueMatch(SQLDialectFeatures.GlobalVariableInfo value, int endTokenIndex) {}

    // Prediction can look ahead repeatedly or from another position; never store an unkeyed last match.
    private final Map<Integer, Optional<KnownValueMatch>> knownValueMatches = new HashMap<>();

    private KnownValueMatch dialectKnownValueMatch() {
        if (this.knownValues == null || this.knownValues.isEmpty()) {
            return null;
        }
        return this.knownValueMatches.computeIfAbsent(this.getInputStream().index(), position -> {
            SQLDialectFeatures.KnownValues.Match match = this.knownValues.findLongest(i -> {
                Token token = this.getInputStream().LT(i + 1);
                int type = token.getType();
                return isPlainIdentifierToken(type) || type >= SQLStandardLexer.ACTION && type <= SQLStandardLexer.TIES
                    ? token.getText() : null;
            });
            if (match == null) {
                return Optional.empty();
            }
            Token next = this.getInputStream().LT(match.wordCount() + 1);
            // A qualified reference is not a special value. Leave bare one-word names on the normal lookup path.
            if (next.getType() == SQLStandardLexer.Period || match.wordCount() == 1
                && (match.value().precision() == null || next.getType() != SQLStandardLexer.LeftParen)) {
                return Optional.empty();
            }
            return Optional.of(new KnownValueMatch(match.value(), next.getTokenIndex()));
        }).orElse(null);
    }

    private boolean dialectKnownValueAhead() {
        return this.dialectKnownValueMatch() != null;
    }
    private org.jkiss.dbeaver.model.sql.SQLDialectFeatures.TrailingSelectIntoSupport trailingSelectIntoSupport =
        org.jkiss.dbeaver.model.sql.SQLDialectFeatures.TrailingSelectIntoSupport.NONE;
    private boolean trailingSelectIntoAllowed() {
        for (RuleContext current = this.getContext(); current != null; current = current.getParent()) {
            if (current.getRuleIndex() == RULE_proceduralStatement) {
                return this.trailingSelectIntoSupport != org.jkiss.dbeaver.model.sql.SQLDialectFeatures.TrailingSelectIntoSupport.NONE;
            }
        }
        // MySQL also permits session-variable targets outside stored programs.
        return this.trailingSelectIntoSupport == org.jkiss.dbeaver.model.sql.SQLDialectFeatures.TrailingSelectIntoSupport.ANY &&
            this.getInputStream().LA(2) == SQLStandardLexer.BatchVariableName;
    }
    private boolean isUnquotedWord(int offset) {
        Token token = this.getInputStream().LT(offset);
        return token.getType() != Token.EOF && token.getType() != SQLStandardLexer.DelimitedIdentifier &&
            token.getType() != SQLStandardLexer.Quotted && token.getType() != SQLStandardLexer.Period &&
            token.getType() != SQLStandardLexer.Comma && token.getType() != SQLStandardLexer.LeftParen &&
            token.getType() != SQLStandardLexer.RightParen && token.getType() != SQLStandardLexer.Semicolon &&
            token.getType() != SQLStandardLexer.EqualsOperator;
    }
    private boolean typeModifierAt(int offset) {
        return isUnquotedWord(offset) && this.typeModifierKeywords.contains(
            this.getInputStream().LT(offset).getText().toUpperCase(Locale.ROOT));
    }
    private static boolean isPlainIdentifierToken(int type) {
        return switch (type) {
            case SQLStandardLexer.Identifier, SQLStandardLexer.STRUCT, SQLStandardLexer.MAP,
                 SQLStandardLexer.BIT, SQLStandardLexer.DATETIME, SQLStandardLexer.DOUBLE,
                 SQLStandardLexer.PRECISION, SQLStandardLexer.VARYING, SQLStandardLexer.BINARY,
                 SQLStandardLexer.CHAR, SQLStandardLexer.NCHAR, SQLStandardLexer.NATIONAL,
                 SQLStandardLexer.LARGE, SQLStandardLexer.OBJECT, SQLStandardLexer.CONNECT_BY_ROOT,
                 SQLStandardLexer.CONTENT, SQLStandardLexer.DOCUMENT, SQLStandardLexer.NAME, SQLStandardLexer.XMLPARSE,
                 SQLStandardLexer.XMLELEMENT, SQLStandardLexer.MAX, SQLStandardLexer.MIN,
                 XOR, RLIKE, MEMBER, MATCH_ANY, MATCH_ALL, MATCH_PHRASE, MATCH_PHRASE_PREFIX, MATCH_PHRASE_EDGE,
                  MATCH_REGEXP, INCLUDES, EXCLUDES,
                  DISTRIBUTE, SORT, HOPPING, SIZE, ADVANCE, EMIT, CHANGES -> true;
            default -> false;
        };
    }

    private boolean allowedTypedLiteralPrefixAhead() {
        return !this.typedLiteralPrefixes.isEmpty() && isUnquotedWord(1)
            && this.typedLiteralPrefixes.contains(this.getInputStream().LT(1).getText().toUpperCase(Locale.ROOT));
    }

    private int conditionalColonIndex(int offset) {
        int depth = 0;
        int nested = 0;
        boolean operandExpected = true;
        for (int i = offset; ; i++) {
            Token token = _input.LT(i);
            switch (token.getType()) {
                case Token.EOF, Semicolon: return -1;
                case LeftParen, LeftBracket, LeftBrace: depth++; break;
                case RightParen, RightBracket, RightBrace:
                    if (--depth < 0) return -1;
                    break;
                case Comma:
                    if (depth == 0) return -1;
                    break;
                case QuestionMark:
                    if (depth == 0 && !operandExpected) nested++;
                    break;
                case Colon:
                    if (depth == 0 && !operandExpected && nested-- == 0) return token.getTokenIndex();
                    break;
                default: break;
            }
            operandExpected = switch (token.getType()) {
                case QuestionMark -> !operandExpected;
                case XOR, REGEXP, RLIKE, DIV, MATCH, MATCH_ANY, MATCH_ALL, MATCH_PHRASE,
                     MATCH_PHRASE_PREFIX, MATCH_PHRASE_EDGE, MATCH_REGEXP -> !operandExpected;
                // Infix NOT REGEXP/RLIKE still has a left operand when we reach the regex operator.
                case NOT -> operandExpected || (_input.LA(i + 1) != REGEXP && _input.LA(i + 1) != RLIKE);
                case Colon, Period, LeftParen, LeftBracket, LeftBrace, Comma, PlusSign, MinusSign, Asterisk, Solidus,
                     Percent, Caret, VerticalBar, Ampersand, ShiftLeft, ShiftRight, Hashtag, ConcatenationOperator,
                     EqualsOperator, NotEqualsOperator, LessThanOperator, GreaterThanOperator, LessThanOrEqualsOperator,
                     GreaterThanOrEqualsOperator, SpaceshipOperator, AND, OR, DoubleAmpersand, ExclamationMark, Tilda,
                     JsonArrow, JsonTextArrow, JsonPathArrow, JsonTextPathArrow,
                     PostgreSQLContainmentOperator, PostgreSQLRegexOperator, PostgreSQLDistanceOperator,
                     PostgreSQLJsonExistenceOperator, PostgreSQLTextSearchOperator -> true;
                default -> false;
            };
        }
    }

    private boolean colonAttributeAhead() {
        int index = _input.LT(1).getTokenIndex();
        for (RuleContext node = _ctx; node != null; node = node.getParent()) {
            if (node instanceof ConditionalThenExpressionContext branch && branch.colonIndex == index) {
                return false;
            }
            if (node instanceof MapValueKeyContext key && key.colonIndex == index) {
                return false;
            }
        }
        return true;
    }
    private boolean signatureModifierAt(int offset) {
        return isUnquotedWord(offset) && this.signatureModifierKeywords.contains(
            this.getInputStream().LT(offset).getText().toUpperCase(Locale.ROOT));
    }
    private boolean namedRoutineArgumentAhead() {
        int offset = 1;
        while (signatureModifierAt(offset)) {
            offset++;
        }
        TokenStream tokens = this.getInputStream();
        if (tokens.LA(offset) == Token.EOF || tokens.LA(offset + 1) == Token.EOF ||
            tokens.LA(offset + 1) == SQLStandardLexer.Comma || tokens.LA(offset + 1) == SQLStandardLexer.RightParen ||
            tokens.LA(offset + 1) == SQLStandardLexer.LeftParen || tokens.LA(offset + 1) == SQLStandardLexer.Period) {
            return false;
        }
        // A known multiword type takes precedence over interpreting its second word as a parameter type.
        if (isUnquotedWord(offset)) {
            StringBuilder phrase = new StringBuilder();
            for (int i = offset; isUnquotedWord(i) && i < offset + this.maxKnownTypeWords; i++) {
                if (i > offset) {
                    phrase.append(' ');
                }
                phrase.append(tokens.LT(i).getText().toUpperCase(Locale.ROOT));
                if (i > offset && this.knownTypeNames.contains(phrase.toString())) {
                    return false;
                }
            }
            if (this.knownTypeNames.contains(tokens.LT(offset).getText().toUpperCase(Locale.ROOT)) &&
                typeModifierAt(offset + 1)) {
                return false;
            }
        }
        if (signatureModifierAt(offset + 1)) {
            int typeOffset = offset + 1;
            do {
                typeOffset++;
            } while (signatureModifierAt(typeOffset));
            // A mode after the name is only meaningful when an actual type can follow it.
            return isUnquotedWord(typeOffset) || tokens.LA(typeOffset) == SQLStandardLexer.DelimitedIdentifier ||
                tokens.LA(typeOffset) == SQLStandardLexer.Quotted;
        }
        return true;
    }
    private boolean modifierAhead(boolean signature) {
        return signature ? signatureModifierAt(1) : typeModifierAt(1);
    }
    private boolean nullTreatmentAhead() {
        // The permissive word separator must not consume IGNORE/RESPECT and NULLS as separate arguments.
        TokenStream tokens = this.getInputStream();
        return (tokens.LA(1) == SQLStandardLexer.IGNORE || tokens.LA(1) == SQLStandardLexer.RESPECT) &&
            tokens.LA(2) == SQLStandardLexer.NULLS;
    }
    private boolean returnClauseAhead() {
        int token = this.getInputStream().LA(1);
        return token == SQLStandardLexer.RETURN || token == SQLStandardLexer.RETURNS;
    }
    private org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProceduralSyntaxFamily proceduralSyntaxFamily =
        org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC;

    public SQLStandardParser(TokenStream input, LSMAnalyzerParameters parameters) {
        this(input);
        this.isAnonymousParametersEnabled = parameters.isAnonymousSqlParametersEnabled();
        this.lambdaCallArgumentPositions = parameters.lambdaCallArgumentPositions();
        this.isNamedParametersEnabled = parameters.isSqlParametersEnabled();
        this.doubleAmpersandForLogicalAnd = parameters.usesDoubleAmpersandForLogicalAnd();
        this.matchAgainstSupported = parameters.supportsMatchAgainst();
        this.limitBySupported = parameters.supportsLimitBy();
        this.postgreSQLSymbolicOperatorsSupported = parameters.supportsPostgreSQLSymbolicOperators();
        this.vendorExpressionSyntax = parameters.vendorExpressionSyntax();
        this.proceduralSyntaxFamily = parameters.proceduralSyntaxFamily();
        this.trailingSelectIntoSupport = parameters.trailingSelectIntoSupport();
        this.typeModifierKeywords = parameters.typeModifierKeywords();
        this.typedLiteralPrefixes = parameters.typedLiteralPrefixes();
        this.supportsArbitraryTypedLiteralPrefixes = parameters.supportsArbitraryTypedLiteralPrefixes();
        this.googleSqlConstructors = parameters.collectionConstructorSyntax() == SQLDialectFeatures.CollectionConstructorSyntax.GOOGLESQL;
        this.duckDbConstructors = parameters.collectionConstructorSyntax() == SQLDialectFeatures.CollectionConstructorSyntax.DUCKDB;
        this.signatureModifierKeywords = parameters.signatureModifierKeywords();
        this.knownTypeNames = parameters.knownTypeNames();
        this.maxKnownTypeWords = this.knownTypeNames.stream().mapToInt(name -> name.split(" ").length).max().orElse(1);
        this.knownValues = parameters.knownValues();
    }

    private boolean isGenericProceduralSyntax() {
        return this.proceduralSyntaxFamily == org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProceduralSyntaxFamily.GENERIC;
    }

    private boolean isTsqlProceduralSyntax() {
        return this.proceduralSyntaxFamily == org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProceduralSyntaxFamily.TSQL;
    }

    private boolean isFirebirdProceduralSyntax() {
        return this.proceduralSyntaxFamily == org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL;
    }

    private boolean validCorrelationNameFollows() {
        int nextToken = this.getInputStream().LA(1);
        return nextToken == SQLStandardLexer.AS ||
            (!this.nonCorrelationNameTokens.contains(nextToken) && !qualifyClauseAhead() && !windowClauseAhead() && !emitChangesAhead());
    };

    private boolean windowClauseAhead() {
        TokenStream tokens = this.getInputStream();
        return tokens.LA(1) == SQLStandardLexer.WINDOW && (tokens.LA(3) == SQLStandardLexer.AS
            || isPlainIdentifierToken(tokens.LA(2)) || tokens.LA(2) == SQLStandardLexer.DelimitedIdentifier
            || tokens.LA(2) == SQLStandardLexer.Quotted);
    }

    private boolean emitChangesAhead() {
        // EMIT alone can be an implicit alias, but EMIT CHANGES starts a query clause.
        return _input.LA(1) == EMIT && _input.LA(2) == CHANGES;
    }

    private boolean qualifyClauseAhead() {
        TokenStream tokens = this.getInputStream();
        if (tokens.LA(1) != SQLStandardLexer.QUALIFY) {
            return false;
        }
        return switch (tokens.LA(2)) {
            // These tokens can follow an implicit alias, but cannot start the QUALIFY condition.
            case Token.EOF, SQLStandardLexer.Semicolon, SQLStandardLexer.RightParen, SQLStandardLexer.Comma,
                SQLStandardLexer.FROM, SQLStandardLexer.INTO, SQLStandardLexer.WHERE, SQLStandardLexer.GROUP,
                SQLStandardLexer.HAVING, SQLStandardLexer.ORDER,
                SQLStandardLexer.LIMIT, SQLStandardLexer.UNION, SQLStandardLexer.EXCEPT, SQLStandardLexer.INTERSECT,
                SQLStandardLexer.JOIN, SQLStandardLexer.CROSS, SQLStandardLexer.INNER, SQLStandardLexer.OUTER,
                SQLStandardLexer.LEFT, SQLStandardLexer.RIGHT, SQLStandardLexer.FULL, SQLStandardLexer.NATURAL,
                SQLStandardLexer.STRAIGHT_JOIN, SQLStandardLexer.ON, SQLStandardLexer.USING -> false;
            default -> true;
        };
    }

    // The opening delimiter is kept by the parser, so nested SQL retains its original source positions.
    private boolean atDollarQuoteDelimiter(String opening) {
        TokenStream tokens = this.getInputStream();
        if (tokens.LA(1) == SQLStandardLexer.DoubleDollar) {
            return opening.equals("$$");
        }
        if (tokens.LA(1) == SQLStandardLexer.Dollar) {
            StringBuilder delimiter = new StringBuilder("$");
            int i = 2;
            if (tokens.LA(i) != SQLStandardLexer.Dollar && tokens.LA(i) != Token.EOF) {
                delimiter.append(tokens.LT(i++).getText());
            }
            if (tokens.LA(i) == SQLStandardLexer.Dollar) {
                return opening.equals(delimiter.append('$').toString());
            }
        }
        return false;
    }

    // DECLARE begins both script-variable statements and SQL/PSM cursor or table declarations.
    private boolean isProceduralDeclarationAhead() {
        TokenStream tokens = this.getInputStream();
        if (tokens.LA(1) != SQLStandardLexer.DECLARE) {
            return false;
        }
        if (tokens.LA(2) == SQLStandardLexer.GLOBAL || tokens.LA(2) == SQLStandardLexer.LOCAL) {
            return true;
        }
        for (int i = 2; i < 12; i++) {
            int next = tokens.LA(i);
            if (next == SQLStandardLexer.CURSOR || next == SQLStandardLexer.TABLE) {
                return true;
            }
            if (next == SQLStandardLexer.Semicolon || next == SQLStandardLexer.DEFAULT ||
                next == SQLStandardLexer.EqualsOperator || next == Token.EOF) {
                return false;
            }
        }
        return false;
    }
}

// root rule for script
sqlQueries: sqlQuery (Semicolon sqlQuery)* Semicolon? EOF; // EOF - don't stop early. must match all input
sqlQuery: (variableStatement+ sqlQueryBody?|sqlQueryBody) anyWord??;
sqlQueryBody: explainableSqlQueryBody|explainStatement|anonymousBlockStatement|localRelationDeclaration|cursorOperation|
    sqlTransactionStatement|sqlSessionStatement;
// Keep the explainable subset separate from session and transaction statements. The wrapper
// preserves EXPLAIN as a statement while retaining the explained SQL for semantic analysis.
explainableSqlQueryBody: directSqlDataStatement|callStatement|sqlSchemaStatement|cursorDeclaration|
    selectStatementSingleRow|explicitTable|tableValueConstructor;
variableStatement: {!isProceduralDeclarationAhead()}? variableDeclarationStatement|variableAssignmentStatement;
variableDeclarationStatement: DECLARE (OR REPLACE)? VARIABLE? variableDeclaration (Comma variableDeclaration)*;
variableDeclaration: variableName dataType? variableInitializer?;
variableAssignmentStatement: SET (VAR|VARIABLE)? variableAssignment (Comma variableAssignment)*;
variableAssignment: variableName EqualsOperator valueExpression;
variableName: variableExpression|identifier;
variableInitializer: (EqualsOperator|DEFAULT) valueExpression;

directSqlDataStatement: withClause? (deleteStatement|selectStatement|insertStatement|updateStatement);
selectStatement: queryExpression ({trailingSelectIntoAllowed()}? selectIntoClause)?;

// data type literals
sign: PlusSign|MinusSign;
literal: (signedNumericLiteral|generalLiteral);
unsignedNumericLiteral: UnsignedInteger|decimalValue|ApproximateNumericLiteral;
decimalValue: DecimalLiteral|DecimalTrailingLiteral;
signedNumericLiteral: sign? unsignedNumericLiteral;
characterStringLiteral: ((Introducer characterSetSpecification)? StringLiteralContent)|NationalCharacterStringLiteral|BitStringLiteral|HexStringLiteral;
generalLiteral: characterStringLiteral|datetimeLiteral|intervalLiteral|hexadecimalLiteral;
hexadecimalLiteral: HexadecimalLiteral;
datetimeLiteral: dateLiteral|timeLiteral|timestampLiteral|jdbcDatetimeEscape;
dateLiteral: DATE StringLiteralContent;
timeLiteral: TIME StringLiteralContent;
timestampLiteral: TIMESTAMP StringLiteralContent;
jdbcDatetimeEscape: LeftBrace {identifierTextAhead("d", "t", "ts")}? Identifier StringLiteralContent RightBrace;
// intervalLiteral: INTERVAL sign? StringLiteralContent intervalQualifier;
intervalLiteral: INTERVAL sign? valueExpressionPrimary intervalQualifier?;

// identifiers
characterSetSpecification: qualifiedName;
characterSetName: qualifiedName;
schemaName: qualifiedName;

qualifiedName: identifier (Period identifier)* Period??;
identifier: (Introducer characterSetSpecification)? actualIdentifier;
actualIdentifier: bareIdentifier|DelimitedIdentifier|Quotted|BatchVariableName;
bareIdentifier: Identifier|nonReserved;

// data types
dataType: (arrayType|datetimeType|intervalType
    | {googleSqlConstructors}? (googleSqlStructType|googleSqlArrayType|rangeLiteralType)
    | {identifierTextAhead("XML") && _input.LA(2) == LeftParen}? qualifiedName xmlTypeModifier
    | {identifierTextAhead("VARCHAR2") && _input.LA(2) == LeftParen}?
        qualifiedName oracleCharacterLength
    | {identifierTextAhead("BLOB", "CLOB", "NCLOB") && _input.LA(2) == LeftParen}?
        qualifiedName largeObjectLength (CHARACTER SET characterSetSpecification)?
    | largeObjectTypeName largeObjectLength? (CHARACTER SET characterSetSpecification)?
    | NATIONAL (CHARACTER|CHAR) VARYING? typeArguments? (CHARACTER SET characterSetSpecification)?
    | (qualifiedName|CHARACTER) typeModifier* typeArguments? (CHARACTER SET characterSetSpecification)?);
// A SQL Server XML type argument names a schema collection, optionally qualified by content kind.
xmlTypeModifier: LeftParen (CONTENT|DOCUMENT)? qualifiedName RightParen;
oracleCharacterLength: LeftParen UnsignedInteger (CHAR|{identifierTextAhead("BYTE")}? Identifier) RightParen;
largeObjectTypeName: (BINARY|NATIONAL? (CHARACTER|CHAR)|NCHAR) LARGE OBJECT;
largeObjectLength: LeftParen UnsignedInteger ({identifierTextAhead("K", "M", "G")}? Identifier)? RightParen;
typeArguments: LeftParen (typeArgument (Comma typeArgument?)*)? RightParen?;
typeArgument: identifier dataType | anyValue;
typeModifier: {modifierAhead(false)}? anyWord;
typeContinuation: typeModifier;

arrayType: ARRAY LeftParen dataType RightParen; // TODO parse it conditionally on the database engine?
datetimeType: DATE|TIME typeArguments? (timeZoneQualifier TIME ZONE)?|TIMESTAMP typeArguments? (timeZoneQualifier TIME ZONE)?;
timeZoneQualifier: WITH LOCAL?|WITHOUT;
intervalType: INTERVAL intervalQualifier;
intervalQualifier: (startField TO endField|singleDatetimeField);
startField: nonSecondDatetimeField (LeftParen intervalLeadingFieldPrecision RightParen)?;
nonSecondDatetimeField: (YEAR|MONTH|DAY|HOUR|MINUTE);
intervalLeadingFieldPrecision: UnsignedInteger;
endField: (nonSecondDatetimeField|SECOND (LeftParen intervalFractionalSecondsPrecision RightParen)?);
intervalFractionalSecondsPrecision: UnsignedInteger;
singleDatetimeField: (nonSecondDatetimeField (LeftParen intervalLeadingFieldPrecision RightParen)?|SECOND (LeftParen intervalLeadingFieldPrecision (Comma intervalFractionalSecondsPrecision)? RightParen)?);

// Unlike dataType, a literal prefix cannot have array dimensions, a dangling dot, or incomplete arguments.
typedLiteralDataType:
    {allowedTypedLiteralPrefixAhead()}? (rangeLiteralType|typedLiteralName)
    | {supportsArbitraryTypedLiteralPrefixes}? (
        (TIME|TIMESTAMP) typedLiteralPrecision? ((WITH|WITHOUT) TIME ZONE)?
        | CHARACTER VARYING? typedLiteralPrecision?
        | DOUBLE PRECISION
        | BIT VARYING typedLiteralPrecision?
        | qualifiedTypedLiteralName typedLiteralTypeModifiers?
    );
rangeLiteralType: RANGE LessThanOperator (DATE|DATETIME|TIMESTAMP) GreaterThanOperator;
typedLiteralName: identifier;
qualifiedTypedLiteralName: identifier (Period identifier)*;
typedLiteralPrecision: LeftParen UnsignedInteger RightParen;
typedLiteralTypeModifiers: LeftParen valueExpression (Comma valueExpression)* RightParen;

// column definition
columnDefinition: columnName dataType typeModifier* columnAttribute* anyWordWithAnyValue?;
columnName: identifier;
columnAttribute: defaultClause|onUpdateClause|columnConstraintDefinition;

// column values
defaultClause: DEFAULT valueExpression;
onUpdateClause: ON UPDATE valueExpression;

// column constraints
columnConstraintDefinition: (constraintNameDefinition)? columnConstraint (constraintAttributes)?;
constraintNameDefinition: CONSTRAINT constraintName;
constraintName: qualifiedName;
columnConstraint: columnConstraintNullable|columnConstraintNotNull|columnConstraintUnique|columnConstraintPrimaryKey|
    referencesSpecification|checkConstraintDefinition;
columnConstraintNullable: NULL;
columnConstraintNotNull: NOT NULL;
columnConstraintUnique: UNIQUE;
columnConstraintPrimaryKey: PRIMARY KEY;
checkConstraintDefinition: CHECK LeftParen searchCondition? RightParen;

// references
referencesSpecification: REFERENCES referencedTableAndColumns (MATCH matchType)? referentialTriggeredAction?;
referencedTableAndColumns: tableName (LeftParen referenceColumnList RightParen)?;
tableName: qualifiedName;
referenceColumnList: columnNameList;
columnNameList: (columnName|anyUnexpected??) (Comma (columnName|anyUnexpected??))* Comma*;
matchType: FULL|PARTIAL;
referentialTriggeredAction: updateRule deleteRule? | deleteRule updateRule?;
updateRule: ON UPDATE referentialAction;
referentialAction: CASCADE|SET NULL|SET DEFAULT|NO ACTION;
deleteRule: ON DELETE referentialAction;

// search conditions
searchCondition: valueExpression anyUnexpected??;
booleanXorTerm: booleanTerm (XOR booleanTerm)*;
booleanTerm: booleanFactor ((AND|{doubleAmpersandForLogicalAnd}? DoubleAmpersand) booleanFactor)*;
booleanFactor: NOT* booleanTest;
booleanTest: booleanPrimary;
booleanPrimary: rowValuePredicate;

rowValuePredicate: characterValueExpression
    (isPredicate|comparisonPredicate|betweenPredicate|inPredicate|likePredicate|matchPredicate|overlapsPredicate
    |memberOfPredicate|multipicklistPredicate)?
    (IS NOT? truthValue)?;
isPredicate: IS (NOT? (distinctPredicate|nullPredicate) | NOTNULL) | ISNULL | NOTNULL;
distinctPredicate: DISTINCT FROM characterValueExpression?;
comparisonPredicate: compOp comparisonOperand? | regexCompOp comparisonOperand;
comparisonOperand: quantifiedComparisonPredicate|characterValueExpression|defaultSpecification;
regexCompOp: NOT? (REGEXP|RLIKE);
betweenPredicate: NOT? BETWEEN ((SYMMETRIC|ASYMMETRIC)? characterValueExpression (AND characterValueExpression?)?)?;
inPredicate: NOT? IN inPredicateValue?
    | GLOBAL NOT? IN inPredicateValue?;
nullPredicate: NULL;
quantifiedComparisonPredicate: quantifier (tableSubquery|LeftParen valueExpression RightParen)?;
matchPredicate: MATCH ((UNIQUE matchType? | matchType) tableSubquery? | characterValueExpression)?
    | (MATCH_ANY|MATCH_ALL|MATCH_PHRASE|MATCH_PHRASE_PREFIX|MATCH_PHRASE_EDGE|MATCH_REGEXP) characterValueExpression;
memberOfPredicate: MEMBER OF LeftParen valueExpression RightParen;
multipicklistPredicate: (INCLUDES|EXCLUDES) LeftParen valueExpression (Comma valueExpression)* RightParen;
overlapsPredicate: OVERLAPS characterValueExpression?;

compOp: {!legacyOuterJoinOperatorAhead()}? EqualsOperator
    |NotEqualsOperator|LessThanOperator|GreaterThanOperator|LessThanOrEqualsOperator
    |GreaterThanOrEqualsOperator|Tilda|PostgreSQLContainmentOperator|PostgreSQLRegexOperator
    |{!postgreSQLSymbolicOperatorsSupported}? SpaceshipOperator
    |{legacyOuterJoinOperatorAhead()}? (Asterisk EqualsOperator|EqualsOperator Asterisk)
    |{!doubleAmpersandForLogicalAnd}? DoubleAmpersand;
quantifier: (ALL|SOME|ANY);
truthValue: (TRUE|FALSE|UNKNOWN);
existsPredicate: EXISTS tableSubquery;
likePredicate: {supports(VendorExpressionSyntax.LIKE_BINARY_MODIFIER)}? NOT? LIKE BINARY pattern (ESCAPE escapeCharacter)?
    | NOT? (LIKE|ILIKE|SIMILAR TO) pattern? (ESCAPE escapeCharacter)?;
pattern: characterValueExpression;
escapeCharacter: characterValueExpression;
inPredicateValue: tableSubquery | emptyInList | LeftParen valueExpression (Comma valueExpression)* RightParen | inPredicateTable;
emptyInList: LeftParen RightParen;
inPredicateTable: {supports(VendorExpressionSyntax.BARE_IN_TABLE) && !windowClauseAhead() && !qualifyClauseAhead()}? tableName;

rowValueConstructor: LeftParen rowValueConstructorList anyUnexpected?? RightParen|rowSubquery|rowValueConstructorElement;
rowValueConstructorElement: (valueExpression|defaultSpecification);
nullSpecification: NULL;
defaultSpecification: DEFAULT;
rowValueConstructorList: rowValueConstructorElement (Comma rowValueConstructorElement)*;
rowSubquery: subquery;
// User keywords use the nonReserved identifier path in expressions.
generalValueSpecification: parameterSpecification|dynamicParameterSpecification
    | {_input.LA(2) != Period}? VALUE;
parameterSpecification: parameterName (indicatorParameter)?;
parameterName: Colon identifier;
indicatorParameter: (INDICATOR)? parameterName;
dynamicParameterSpecification: QuestionMark;
columnReference: qualifiedName tupleRefSuffix?;
tupleRefSuffix: Period Asterisk;
valueReference: columnReference (valueRefIndexingStep+ (valueRefMemberStep valueRefIndexingStep*)*)?;
// The first expression is shared by a grouped value and a tuple.
valueRefNestedExpr: LeftParen (valueExpression|defaultSpecification) parenthesizedRowTail? anyUnexpected?? RightParen;
parenthesizedRowTail: (Comma rowValueConstructorElement)+;
valueRefIndexingStep: LeftBracket (valueRefIndexingStepSlice|valueRefIndexingStepDirect) RightBracket;
valueRefIndexingStepDirect: valueExpression;
valueRefIndexingStepSlice: valueExpression? Colon valueExpression?;
valueRefMemberStep: Period identifier?;
correlationName: identifier;

withClause: WITH RECURSIVE? cteList;
cteList: with_list_element (Comma with_list_element)*;
with_list_element: queryName (LeftParen columnNameList RightParen)? AS anyWordsWithProperty? subquery;
queryName: identifier;

// select, subquery
scalarSubquery: subquery;
subquery: LeftParen directSubqueryExpression RightParen;
directSubqueryExpression: withClause? queryExpression;
unionTerm: UNION (ALL)? (correspondingSpec)? queryTerm;
exceptTerm: EXCEPT (ALL)? (correspondingSpec)? queryTerm;
nonJoinQueryExpression: nonJoinQueryTerm|queryExpression;
nonJoinQueryTerm: queryPrimary intersectTerm*;
intersectTerm: (INTERSECT (ALL)? (correspondingSpec)? queryPrimary);
nonJoinQueryPrimary: (simpleTable|LeftParen nonJoinQueryExpression RightParen);
simpleTable: (querySpecification|tableValueConstructor|explicitTable);
// Try FETCH before a plain select list, where the nonreserved FETCH token could become an alias.
querySpecification: SELECT setQuantifier? topExpression? (selectList fetchClause | selectList tableExpression?);
setQuantifier: distinctOnClause | ALL | UNIQUE;
distinctOnClause: DISTINCT (ON (LeftParen (distinctOnExpression (Comma distinctOnExpression)*)? RightParen?)?)?;
distinctOnExpression: valueExpression | searchCondition;
selectList: selectSublist (Comma selectSublist)*; // (Comma selectSublist)* contains any quantifier for error recovery;
selectSublist: (Asterisk|derivedColumn)? anyUnexpected??;
derivedColumn: valueExpression (asClause)?;
asClause: {!qualifyClauseAhead() && !windowClauseAhead()}? AS? columnName;
tableExpression: (fromClause streamingWindowClause? whereClause? groupByClause? havingClause? (qualifyClause windowClause?|windowClause qualifyClause?)?
                 |qualifyClause windowClause?|windowClause qualifyClause?) orderByClause? emitChangesClause? limitByClause? (limitClause | fetchClause)?;
streamingWindowClause: WINDOW HOPPING LeftParen SIZE streamingWindowDuration Comma ADVANCE BY streamingWindowDuration RightParen;
streamingWindowDuration: unsignedNumericLiteral (DAY|HOUR|MINUTE|SECOND|{identifierTextAhead(
    "MILLISECOND", "MILLISECONDS", "SECONDS", "MINUTES", "HOURS", "DAYS"
)}? Identifier);
emitChangesClause: EMIT CHANGES;
queryPrimary: (nonJoinQueryPrimary|joinedTable);
queryTerm: (nonJoinQueryTerm|joinedTable);
queryExpression: (joinedTable|nonJoinQueryTerm) (unionTerm|exceptTerm)*;
fetchClause: FETCH (FIRST | NEXT) fetchCount?? ((ROW | ROWS) (ONLY | WITH TIES?)?)?;
fetchCount: valueExpressionPrimary | signedNumericLiteral;

// from
fromClause: FROM tableReference (Comma fromClauseTerm)*;
fromClauseTerm:  LATERAL? tableReference;
nonjoinedTableReference: (functionCallExpression|(tableName (PARTITION anyProperty)?)|derivedTable) correlationSpecification? tableReferenceHints??;
tableReference: (nonjoinedTableReference|joinedTable)|anyUnexpected??;
tableReferenceHints: {!qualifyClauseAhead() && !windowClauseAhead()}? (tableHintKeywords|anyWord)+ anyProperty; // dialect-specific options, should be described and moved to dialects in future
joinedTable: (nonjoinedTableReference|(LeftParen joinedTable RightParen)) (naturalJoinTerm|crossJoinTerm)+;
correlationSpecification: { validCorrelationNameFollows() }? (AS)? correlationName (LeftParen derivedColumnList RightParen)?;
derivedColumnList: columnNameList;
derivedTable: tableSubquery;
tableSubquery: subquery;

//joins
crossJoinTerm: CROSS JOIN LATERAL? tableReference;
naturalJoinTerm: ((NATURAL? joinType? JOIN LATERAL?)|(STRAIGHT_JOIN)) tableReference (joinSpecification|anyUnexpected??)?;
joinType: (INNER|outerJoinType (OUTER)?|UNION);
outerJoinType: (LEFT|RIGHT|FULL);
joinSpecification: (joinCondition|namedColumnsJoin);
joinCondition: ON searchCondition?;
namedColumnsJoin: USING LeftParen joinColumnList RightParen;
joinColumnList: columnNameList;

// conditions
whereClause: WHERE searchCondition?;
groupByClause: GROUP BY (groupByAll | DISTINCT? groupingElementList)?;
groupByAll: ALL;
groupingElementList: groupingElement (Comma groupingElement)*;
groupingElement: groupingSets | rollup | cube | groupingSet | groupingColumnReference;
groupingSets: GROUPING SETS LeftParen groupingElementList RightParen;
rollup: ROLLUP LeftParen groupingElementList RightParen;
cube: CUBE LeftParen groupingElementList RightParen;
groupingSet: LeftParen RightParen;
groupingColumnReference: columnIndex | valueExpression;
havingClause: HAVING searchCondition?;
qualifyClause: QUALIFY searchCondition;
tableValueConstructor: VALUES (rowValueConstructor (Comma rowValueConstructor)*);
explicitTable: TABLE tableName?;
correspondingSpec: CORRESPONDING (BY LeftParen correspondingColumnList RightParen)?;
correspondingColumnList: columnNameList;
caseExpression: (caseAbbreviation|searchedCase|simpleCase);
caseAbbreviation: (NULLIF LeftParen valueExpression Comma valueExpression RightParen|COALESCE LeftParen valueExpression (Comma valueExpression)+ RightParen);
simpleCase: CASE valueExpression simpleWhenClause+ (elseClause)? END;
simpleWhenClause: WHEN valueExpression? THEN result?;
result: valueExpression;
elseClause: ELSE result?;
searchedCase: CASE (searchedWhenClause)* (elseClause)? END;
searchedWhenClause: WHEN searchCondition? THEN result?;
castSpecification: castKeyword LeftParen castOperand AS castTarget mysqlCastArraySuffix? castFormatClause? RightParen;
castKeyword: CAST|TRY_CAST|SAFE_CAST|INTERPRET;
castOperand: valueExpression;
castTarget: (castRowType|dataType) typeModifier* castArrayDimension*;
castRowType: ROW LeftParen castRowField (Comma castRowField)* RightParen;
castRowField: identifier dataType typeModifier*;
castArrayDimension: LeftBracket RightBracket;
mysqlCastArraySuffix: ARRAY;
castFormatClause: FORMAT characterStringLiteral;

windowClause: WINDOW (windowDefinition (Comma windowDefinition?)*)?;
windowDefinition: identifier (AS (LeftParen windowSpecification RightParen?)?)?;
overClause: OVER (identifier|LeftParen windowSpecification RightParen);
windowSpecification: identifier? ((PARTITION|DISTRIBUTE) BY valueExpression (Comma valueExpression)*)?
    (aggregateOrderByClause | SORT BY aggregateSortSpecification (Comma aggregateSortSpecification)*)? windowFrame?;
windowFrame: (ROWS|RANGE|GROUPS) (BETWEEN windowFrameBound AND windowFrameBound|windowFrameBound)? windowFrameExclusion?;
windowFrameBound: CURRENT ROW|(UNBOUNDED|characterValueExpression) (PRECEDING|FOLLOWING);
windowFrameExclusion: EXCLUDE (CURRENT ROW|GROUP|TIES|NO OTHERS);

// functions and operators
valueExpression: booleanXorTerm (OR booleanXorTerm)* conditionalTail?;
conditionalTail: {conditionalColonIndex(2) >= 0}? QuestionMark conditionalThenExpression Colon valueExpression;
conditionalThenExpression locals[int colonIndex]
    @init { $colonIndex = conditionalColonIndex(1); }
    : valueExpression;

// Keep the signed and EXTRACT branches distinct before entering the operator tails.
characterValueExpression: scalarValueExpression (distanceOperation|postgreSQLPredicateOperation)*;
scalarValueExpression: extractExpressionBased | valueExpressionPrimaryBased
                     | extractExpressionSignedBased | valueExpressionPrimarySignedBased;
distanceOperation: (PostgreSQLDistanceOperator|{postgreSQLSymbolicOperatorsSupported}? SpaceshipOperator) scalarValueExpression?;
postgreSQLPredicateOperation: (PostgreSQLJsonExistenceOperator|PostgreSQLTextSearchOperator|PostgreSQLRangeGeometryOperator) scalarValueExpression
    // At operand start a question mark is a bind; after a scalar it may instead start a conditional tail.
    | {postgreSQLSymbolicOperatorsSupported && _input.LA(1) == QuestionMark && conditionalColonIndex(2) < 0}?
        QuestionMark scalarValueExpression;
valueExpressionPrimarySignedBased: unaryScalarOperator+ valueExpressionPrimary scalarOperationTail?;
valueExpressionPrimaryBased: valueExpressionPrimary scalarOperationTail?;
extractExpressionSignedBased: unaryScalarOperator+ extractPrimary scalarOperationTail?;
extractExpressionBased: extractPrimary scalarOperationTail?;

// The initial primary has already been consumed. Right operands still use the
// appropriate precedence level, without restarting the expression decision.
scalarOperationTail:
    (multiplicativeOperation* intervalOperation2 | multiplicativeOperation+ (intervalOperation | (additiveOperation | bitwiseOperation)*)
    | intervalOperation | (additiveOperation | bitwiseOperation)+)
    concatenationOperation*
    | concatenationOperation+;
numericValueExpression: term (additiveOperation | bitwiseOperation)*;
additiveOperation: sign term;
bitwiseOperation: (VerticalBar|Ampersand|ShiftLeft|ShiftRight|Hashtag) term;
concatenationOperation: ConcatenationOperator numericValueExpression;
term: factor multiplicativeOperation*;
multiplicativeOperation: (Asterisk|Solidus|Percent|DIV|Caret) factor;
factor: unaryScalarOperator* (extractPrimary|valueExpressionPrimary);
unaryScalarOperator: sign|Tilda|ExclamationMark|{supports(VendorExpressionSyntax.ORACLE_OPERATORS)}? PRIOR;
extractPrimary: extractExpression valueExpressionSuffix*;

// Keep a contiguous dotted column name together until a non-member suffix starts.
valueExpressionPrimary:
    valueExpressionAtom valueExpressionSuffix*
    | columnReference (oracleOuterJoinMarker|valueExpressionNonMemberSuffix valueExpressionSuffix*)?;
oracleOuterJoinMarker: {supports(VendorExpressionSyntax.ORACLE_OUTER_JOIN)}? LeftParen PlusSign RightParen;
valueExpressionSuffix: valueExpressionNonMemberSuffix|valueRefMethodStep|valueRefMemberStep;
valueExpressionNonMemberSuffix: valueRefIndexingStep|valueExpressionCastSpec|valueExpressionAttributeSpec
    |jsonNavigationStep|valueExpressionCollation|valueExpressionTimeZone|tupleElementStep;
valueExpressionAttributeSpec: {colonAttributeAhead()}? Colon (identifier|colonExpressionOperand);
colonExpressionOperand: LeftParen valueExpression? RightParen;
tupleElementStep: DecimalTrailingLiteral|NegativeTupleOrdinal;
valueExpressionCastSpec: TypeCast castTarget;
jsonNavigationStep: (JsonArrow|JsonTextArrow|JsonPathArrow|JsonTextPathArrow) jsonPathOperand?;
jsonPathOperand: characterStringLiteral|unsignedNumericLiteral|columnReference|valueRefNestedExpr|variableExpression;
valueExpressionCollation: COLLATE qualifiedName?;
valueExpressionTimeZone: AT TIME ZONE jsonPathOperand?;
valueRefMethodStep: Period identifier LeftParen (functionCallOperand (Comma functionCallOperand?)*)? RightParen?;

valueExpressionAtom: unsignedNumericLiteral|generalLiteral
    |scalarSubquery|existsPredicate|caseExpression|intervalExpressionBased|valueRefNestedExpr
    |castSpecification|nullSpecification|truthValue|variableExpression|generalValueSpecification
    |sequenceNextValue|connectByRootExpression
    |dialectKnownValue
    |explicitRowConstructor|structValueConstructor|mapValueConstructor|arrayValueConstructor
    |typedLiteral|matchAgainstExpression|specialFunctionCall|jdbcFunctionEscape|{!constructorCallAhead()}? functionCallExpression;
sequenceNextValue: NEXT VALUE FOR qualifiedName;
connectByRootExpression: CONNECT_BY_ROOT factor;
typedLiteral: typedLiteralDataType StringLiteralContent;

matchAgainstExpression: {matchAgainstSupported}? MATCH LeftParen columnReference (Comma columnReference)* RightParen
    AGAINST LeftParen characterValueExpression matchAgainstMode? RightParen;
matchAgainstMode: IN BOOLEAN MODE | IN NATURAL LANGUAGE MODE (WITH QUERY EXPANSION)? | WITH QUERY EXPANSION;

arrayValueConstructor: ARRAY arrayElementList
    | {googleSqlConstructors}? googleSqlArrayType arrayElementList
    | {googleSqlConstructors || duckDbConstructors}? arrayElementList;
// Recover after a comma while keeping ARRAY[lower:upper] on the subscript path.
arrayElementList: LeftBracket (
    RightBracket
    | (valueExpression|arrayElementList) (RightBracket | (Comma (valueExpression|arrayElementList)?)+ RightBracket?)
);

variableExpression: BatchVariableName|ClientVariableName|namedParameter|anonymouseParameter;
namedParameter: {isNamedParametersEnabled}? (Colon|CustomNamedParameterPrefix) bareIdentifier;
anonymouseParameter: {isAnonymousParametersEnabled}? (QuestionMark|CustomAnonymousParameterMark);

intervalExpressionBased: LeftParen term (PlusSign term)* MinusSign characterValueExpression RightParen intervalQualifier;
intervalOperation: intervalQualifier (multiplicativeOperation+ (sign intervalTerm)* | (sign intervalTerm)+);
intervalOperation2: Asterisk signedNumericLiteral intervalQualifier
    (multiplicativeOperation+ (sign intervalTerm)* | (sign intervalTerm)+);
intervalValueExpression: intervalTerm (sign intervalTerm)*;
intervalTerm: intervalFactor ((Asterisk|Solidus|Percent) intervalFactor)*;
intervalFactor: factor intervalQualifier?;
extractSource: valueExpression;

extractExpression: EXTRACT LeftParen extractField FROM extractSource RightParen;
extractField: datetimeField|timeZoneField|Identifier|DelimitedIdentifier|Quotted|StringLiteralContent|typeNameKeyword|callModeKeyword;
datetimeField: (nonSecondDatetimeField|SECOND);
timeZoneField: (TIMEZONE_HOUR|TIMEZONE_MINUTE);

// constraints
constraintAttributes: (constraintCheckTime ((NOT)? DEFERRABLE)?|(NOT)? DEFERRABLE (constraintCheckTime)?);
constraintCheckTime: (INITIALLY DEFERRED|INITIALLY IMMEDIATE);
tableConstraintDefinition: (constraintNameDefinition)? tableConstraint (constraintCheckTime)?;
tableConstraint: (uniqueConstraintDefinition|referentialConstraintDefinition|checkConstraintDefinition);
uniqueConstraintDefinition: (UNIQUE|PRIMARY KEY) LeftParen uniqueColumnList RightParen;
uniqueColumnList: columnNameList;
referentialConstraintDefinition: FOREIGN KEY LeftParen referencingColumns RightParen referencesSpecification;
referencingColumns: referenceColumnList;

// order by
orderByClause: ORDER BY sortSpecificationList;
limitClause: LIMIT valueExpression (OFFSET valueExpression)? (Comma valueExpression)?;
limitByClause: {this.limitBySupported}? LIMIT valueExpression ((OFFSET|Comma) valueExpression)? BY limitByKeys;
limitByKeys: valueExpression (Comma valueExpression)*;
sortSpecificationList: sortSpecification (Comma sortSpecification)* anyWordsWithProperty??;
sortSpecification: sortKey orderingSpecification? nullOrdering?;
sortKey: columnIndex | valueExpression;
columnIndex: UnsignedInteger;
orderingSpecification: (ASC|DESC);
nullOrdering: NULLS (FIRST|LAST);

// schema definition
sqlSchemaStatement: schemaDefinition|
    createCatalogDatabaseStatement|alterContainerStatement|dropCatalogDatabaseStatement|
    createNamedObjectStatement|createTriggerStatement|createTableStatement|createViewStatement|createIndexStatement|alterTableStatement|alterTriggerStatement|
    dropSchemaStatement|dropTableStatement|dropViewStatement|dropProcedureStatement|dropTriggerStatement|dropIndexStatement|dropCharacterSetStatement|
    alterNamedObjectStatement|dropNamedObjectStatement|renameNamedObjectStatement;
schemaDefinition: CREATE (OR REPLACE)? SCHEMA (IF NOT EXISTS)? schemaNameClause schemaCharacterSetSpecification? schemaElement*;
schemaNameClause: AUTHORIZATION schemaAuthorizationIdentifier|schemaName AUTHORIZATION schemaAuthorizationIdentifier|schemaName;
schemaAuthorizationIdentifier: authorizationIdentifier;
authorizationIdentifier: identifier;
schemaCharacterSetSpecification: DEFAULT CHARACTER SET characterSetSpecification;
schemaElement: createTableStatement|createViewStatement;

createTableStatement: createTableHead (tableName? createTableExtraHead tableElementList createTableTail)?;
createTableHead: CREATE (OR REPLACE)? (GLOBAL|LOCAL)? (TEMPORARY|TEMP)? TABLE (IF NOT EXISTS)? ;// here orReplace is MariaDB-specific only
createTableExtraHead: (OF identifier)?;
tableElementList: LeftParen tableElement (Comma tableElement)* RightParen;
tableElement: (columnDefinition|tableConstraintDefinition) anyUnexpected??;
createTableTail: ddlStatementTail?;
//                 createTableTailForValues? createTableTailOther*
//                 createTableTailPartition? createTableTailOther*
//                 createTableTailOnCommit? createTableTailOther*;
//createTableTailPartition: PARTITION BY (RANGE|LIST|HASH|anyUnexpected) LeftParen createTableTailPartitionColumnSpec (Comma createTableTailPartitionColumnSpec)* RightParen;
//createTableTailPartitionColumnSpec: (columnName|valueExpression) anyWordsWithProperty?;
//createTableTailOnCommit: ON COMMIT (DELETE|PRESERVE) ROWS;
//createTableTailForValues: FOR VALUES createTablePartitionValuesSpec|DEFAULT;
//createTablePartitionValuesSpec: IN LeftParen queryExpression (Comma queryExpression)* RightParen |
//                     FROM LeftParen (queryExpression | MINVALUE | MAXVALUE) (Comma queryExpression | MINVALUE | MAXVALUE)* RightParen
//                       TO LeftParen (queryExpression | MINVALUE | MAXVALUE) (Comma queryExpression | MINVALUE | MAXVALUE)* RightParen |
//                     WITH LeftParen MODULUS signedNumericLiteral Comma REMAINDER signedNumericLiteral RightParen;
//createTableTailOther: ((~(LeftParen|RightParen|Period|Semicolon|Comma|
//        PARTITION|ON|FOR
//    ))|(LeftParen anyUnexpected* RightParen))+;

createViewStatement: CREATE (OR REPLACE)? MATERIALIZED? VIEW tableName (LeftParen viewColumnList RightParen)? AS queryExpression (WITH (levelsClause)? CHECK OPTION)?;
viewColumnList: columnNameList;
levelsClause: (CASCADED|LOCAL);

// schema ddl
createIndexStatement: CREATE (OR REPLACE)? UNIQUE? INDEX (IF NOT EXISTS)? qualifiedName ON tableName ddlStatementTail?;
createNamedObjectStatement: (CREATE (OR (REPLACE|ALTER))?|RECREATE) routineCreateModifier* createObjectKind (IF NOT EXISTS)? qualifiedName
    (routineDefinition|ddlStatementTail)?;
createObjectKind: FUNCTION|PROCEDURE|PROC|TABLE FUNCTION|SEQUENCE|SYNONYM|ROLE;
alterNamedObjectStatement: ALTER alterObjectKind ifExistsSpec? qualifiedName routineSignature? setTableSchemaAction?
    (routineDefinition|ddlStatementTail)?;
alterObjectKind: VIEW|MATERIALIZED VIEW|INDEX|FUNCTION|PROCEDURE|PROC|SEQUENCE|SYNONYM;
dropIndexStatement: DROP INDEX CONCURRENTLY? ifExistsSpec? qualifiedName (ON tableName)? ddlStatementTail?;
dropNamedObjectStatement: DROP dropObjectKind ifExistsSpec? qualifiedName routineSignature? (Comma qualifiedName routineSignature?)* ddlStatementTail?;
dropObjectKind: FUNCTION|PROC|SEQUENCE|SYNONYM|ROLE|MATERIALIZED VIEW|identifier;
renameNamedObjectStatement: RENAME renameObjectKind qualifiedName TO qualifiedName (Comma qualifiedName TO qualifiedName)* ddlStatementTail?;
renameObjectKind: TABLE|VIEW|INDEX|SCHEMA|DATABASE|CATALOG|FUNCTION|PROCEDURE|SEQUENCE|SYNONYM|identifier;
routineSignature: LeftParen (routineArgument (Comma routineArgument?)* )? RightParen?;
ddlStatementTail: (~Semicolon)+;

createCatalogDatabaseStatement: CREATE (OR REPLACE)? containerKind (IF NOT EXISTS)? qualifiedName containerStatementTail?;
alterContainerStatement: ALTER alterContainerKind ifExistsSpec? qualifiedName alterContainerAction;
alterContainerAction: renameContainerAction|nonRenameContainerTail;
renameContainerAction: RENAME TO qualifiedName containerStatementTail?;
nonRenameContainerTail: ~(RENAME|Semicolon) (~Semicolon)*;
dropCatalogDatabaseStatement: DROP containerKind ifExistsSpec? qualifiedName containerStatementTail?;
containerKind: DATABASE|CATALOG;
alterContainerKind: SCHEMA|DATABASE|CATALOG;
containerStatementTail: (~Semicolon)+;
dropSchemaStatement: DROP SCHEMA ifExistsSpec? schemaName dropBehaviour?;
dropBehaviour: (CASCADE|RESTRICT);
alterTableStatement: ALTER anyWord* TABLE (IF EXISTS)? ONLY? (tableName (alterTableAction (Comma alterTableAction)*)?)?;
alterTableAction: addColumnDefinition|alterColumnDefinition|renameColumnDefinition|dropColumnDefinition|addTableConstraintDefinition|dropTableConstraintDefinition|setTableSchemaAction|anyWordsWithProperty;
setTableSchemaAction: SET SCHEMA schemaName;
addColumnDefinition: ADD (COLUMN)? columnDefinition;
renameColumnDefinition: RENAME (COLUMN)? columnName TO identifier;
alterColumnDefinition: ALTER (COLUMN)? columnName alterColumnAction;
alterColumnAction: (setColumnDefaultClause|dropColumnDefaultClause);
setColumnDefaultClause: SET defaultClause;
dropColumnDefaultClause: DROP DEFAULT;
dropColumnDefinition: DROP (COLUMN)? columnName dropBehaviour;
addTableConstraintDefinition: ADD tableConstraintDefinition;
dropTableConstraintDefinition: DROP CONSTRAINT constraintName dropBehaviour;
dropTableStatement: DROP TABLE ifExistsSpec? (tableName (Comma tableName)*)? dropBehaviour?;
dropViewStatement: DROP VIEW ifExistsSpec?  (tableName (Comma tableName)*)? dropBehaviour?;
dropProcedureStatement: DROP PROCEDURE ifExistsSpec? qualifiedName ddlStatementTail?;
dropCharacterSetStatement: DROP CHARACTER SET characterSetName;
ifExistsSpec: IF EXISTS ;

// data statements
selectStatementSingleRow: SELECT (setQuantifier)? (topExpression)? selectList selectIntoClause tableExpression?;
selectIntoClause: INTO selectTargetList;
selectTargetList: selectTargetItem (Comma selectTargetItem)* Comma*;
selectTargetItem: parameterSpecification|tableName|anyUnexpected??;
deleteStatement: DELETE FROM tableName? ((AS)? correlationName)? whereClause?;
insertStatement: INSERT INTO (tableName insertColumnsAndSource?)?;
insertColumnsAndSource: LeftParen (insertColumnList | Asterisk)? (RightParen (queryExpression | DEFAULT VALUES)?)?;
insertColumnList: columnNameList;
topExpression: TOP anyValue PERCENT? (WITH TIES)?;

// UPDATE
updateStatement: UPDATE anyWordsWithProperty?? tableReference? (SET setClauseList? fromClause? whereClause? orderByClause? limitClause? anyWordsWithProperty??)?;
setClauseList: setClause (Comma setClause)*;
setClause: ((setTarget | setTargetList) (EqualsOperator updateSource?)?)|anyUnexpected??;
// Keep columnName for bare-target completion predictions alongside qualified value references.
setTarget: valueReference|columnName|variableExpression;
setTargetList: LeftParen (setTarget (Comma setTarget?)*)? RightParen?;
updateSource: (LeftParen updateValue (Comma updateValue)+ RightParen?) | updateValue;
updateValue: valueExpression|DEFAULT;

// transactions
sqlTransactionStatement: (setTransactionStatement|setConstraintsModeStatement|commitStatement|rollbackStatement);
setTransactionStatement: SET TRANSACTION transactionMode (Comma transactionMode)*;
transactionMode: (isolationLevel|transactionAccessMode);
isolationLevel: ISOLATION LEVEL levelOfIsolation;
levelOfIsolation: (READ UNCOMMITTED|READ COMMITTED|REPEATABLE READ|SERIALIZABLE);
transactionAccessMode: (READ ONLY|READ WRITE);
setConstraintsModeStatement: SET CONSTRAINTS constraintNameList (DEFERRED|IMMEDIATE);
constraintNameList: (ALL|constraintName (Comma constraintName)*);
commitStatement: COMMIT (WORK)?;
rollbackStatement: ROLLBACK (WORK)?;

// session
sqlSessionStatement: (setCatalogStatement|setSchemaStatement|setNamesStatement|setSessionAuthorizationIdentifierStatement|setLocalTimeZoneStatement);
setCatalogStatement: SET CATALOG (identifier|valueSpecification);
valueSpecification: (literal|generalValueSpecification|USER|CURRENT_USER|SESSION_USER|SYSTEM_USER);
setSchemaStatement: SET SCHEMA (identifier|valueSpecification);
setNamesStatement: SET NAMES (identifier|valueSpecification);
setSessionAuthorizationIdentifierStatement: SET SESSION AUTHORIZATION valueSpecification;
setLocalTimeZoneStatement: SET TIME ZONE setTimeZoneValue;
setTimeZoneValue: (intervalValueExpression|LOCAL);

callStatement: (CALL|(EXEC|EXECUTE) (FUNCTION|PROCEDURE)?) qualifiedName? callStatementParams?;
callStatementParams: LeftParen (rowValueConstructorElement (Comma rowValueConstructorElement)*)? RightParen?;

// unknown keyword, data type or function name
anyWord: actualIdentifier;
anyValue: rowValueConstructorElement;
anyWordWithAnyValue: anyWord anyValue;
anyProperty: LeftParen (anyValue (Comma anyValue)*) RightParen;
anyWordsWithProperty: anyWord+ anyProperty?;
functionCallExpression: core=functionCallCore
    ({$core.ctx.functionCallTargetName() != null && "NTH_VALUE".equalsIgnoreCase($core.ctx.functionCallTargetName().getText())}?
        nthValueFromClause nullTreatment? overClause | overClause)?;
nthValueFromClause: FROM (FIRST|LAST);
functionCallCore:
    ({_input.LA(1) == COUNT && _input.LA(2) == LeftParen}?
        functionCallTargetName LeftParen Asterisk inCallFilterClause
    | approximateCallPrefix? functionCallTargetName LeftParen
        (Asterisk|functionSetQuantifier? functionCallOperand ((Comma|{!nullTreatmentAhead()}? anyWord) functionCallOperand)*
            (nullTreatment aggregateOrderByClause?|aggregateOrderByClause nullTreatment?)?
            aggregateHavingClause? separatorClause? limitClause? listaggOverflowClause?)?)
    RightParen chainedCallArguments*
    ({nullTreatmentAhead() || this.getInputStream().LA(2) == SQLStandardLexer.OVER}? nullTreatment)?
    keepClause? withinDistinctClause? (withinGroupClause filterClause? | filterClause withinGroupClause?)?;
functionCallTargetName: qualifiedName|IF;
functionSetQuantifier: DISTINCT|ALL|UNIQUE;
functionCallOperand: namedCallArgument|{lambdaCallArgumentAhead()}? lambdaCallArgument|rowValueConstructorElement|directSubqueryExpression;
namedCallArgument: identifier (NamedArgumentArrow|Colon EqualsOperator) valueExpression?;

// Prefer a lambda only in a dialect-declared argument position. In these positions an unqualified
// name followed by -> introduces a parameter, including when its body could also be a JSON path.
lambdaCallArgument returns [int bodyEnd]
@after { $bodyEnd = _input.LT(1).getStartIndex(); }
    : (identifier|LeftParen identifier (Comma identifier)* RightParen) JsonArrow valueExpression?;
approximateCallPrefix: APPROXIMATE;
chainedCallArguments: LeftParen functionCallOperand (Comma functionCallOperand?)* RightParen?;
jdbcFunctionEscape: LeftBrace FN (specialFunctionCall|functionCallExpression) RightBrace;

// Keep unfinished modifiers in the call so syntax inspection can propose the next keyword.
nullTreatment: (IGNORE|RESPECT) NULLS?;
listaggOverflowClause: ON OVERFLOW (ERROR|TRUNCATE characterStringLiteral? ((WITH|WITHOUT) COUNT?)?)?;
aggregateOrderByClause: ORDER BY aggregateSortSpecification (Comma aggregateSortSpecification)*;
aggregateSortSpecification: valueExpression orderingSpecification? nullOrdering?;
aggregateHavingClause: HAVING (MIN|MAX) valueExpression?;
separatorClause: SEPARATOR valueExpression;
withinDistinctClause: WITHIN DISTINCT LeftParen valueExpression (Comma valueExpression)* RightParen;
withinGroupClause: WITHIN GROUP LeftParen aggregateOrderByClause RightParen;
keepClause: KEEP LeftParen DENSE_RANK (FIRST|LAST) aggregateOrderByClause RightParen;
filterClause: FILTER LeftParen WHERE? searchCondition RightParen;
inCallFilterClause: WHERE searchCondition;

// Calls with keyword-delimited operands or structured options.
specialFunctionCall: (specialStringCall|sqlXmlCall|jsonQueryCall|jsonConstructorCall) overClause?;
specialStringCall:
    SUBSTRING LeftParen specialCallSource FROM specialCallStart (FOR specialCallLength)? RightParen?
    | TRIM LeftParen ((BOTH|LEADING|TRAILING) specialCallTrimCharacter? | specialCallTrimCharacter)? FROM specialCallSource RightParen?
    | OVERLAY LeftParen specialCallSource PLACING specialCallReplacement FROM specialCallStart (FOR specialCallLength)? RightParen?
    | CONVERT LeftParen specialCallSource USING qualifiedName? RightParen?;
specialCallSource: valueExpression?;
specialCallStart: valueExpression?;
specialCallLength: valueExpression?;
specialCallReplacement: valueExpression?;
specialCallTrimCharacter: valueExpression;

sqlXmlCall:
    XMLFOREST LeftParen xmlForestItem (Comma xmlForestItem?)* RightParen?
    | XMLSERIALIZE LeftParen (DOCUMENT|CONTENT) specialCallSource AS castTarget? RightParen?
    | XMLPARSE LeftParen (DOCUMENT|CONTENT) specialCallSource RightParen?
    | XMLELEMENT LeftParen NAME xmlElementName (Comma xmlElementContent)* RightParen?;
xmlForestItem: valueExpression (AS identifier?)?;
xmlElementName: identifier;
xmlElementContent: valueExpression?;

jsonQueryCall: (JSON_VALUE|JSON_QUERY|JSON_EXISTS) LeftParen jsonDocument Comma jsonPath
    (PASSING jsonPassingArgument (Comma jsonPassingArgument)*)? jsonReturningClause? jsonBehaviorClause* RightParen?;
jsonDocument: valueExpression;
jsonPath: valueExpression?;
jsonPassingArgument: valueExpression AS identifier?;
jsonReturningClause: RETURNING castTarget?;
jsonBehaviorClause: (NULL|ERROR|DEFAULT specialCallSource) ON (EMPTY|ERROR);
jsonConstructorCall:
    (JSON_OBJECT|JSON_OBJECTAGG) LeftParen (jsonKeyValue (Comma jsonKeyValue?)*)? jsonConstructorOptions RightParen?
    | (JSON_ARRAY|JSON_ARRAYAGG) LeftParen (functionCallOperand (Comma functionCallOperand?)*)? aggregateOrderByClause?
      jsonConstructorOptions RightParen?;
jsonKeyValue: valueExpression VALUE valueExpression? | mapValueKey Colon valueExpression?;
jsonConstructorOptions: ((NULL|ABSENT) ON NULL)? jsonReturningClause?;

/*
All the logical boundary terms between query construct levels should be explicitly mentioned here for the anyUnexpected to NOT cross them
MATCH path = (a:RuleEnd)-[r:BeginAlternative|EndAlternativeBranch|EnterRule|ExitRule|Skip|Default*]->(b)-[t:Term]->(c),rrr2 = (f:RuleContainer)-[:RuleContains]->(a)
WHERE f.payload in ['naturalJoinTerm','searchCondition','selectSublist','tableReference'] return distinct t.payload
*/
anyUnexpected: ((~(LeftParen|RightParen|Period|Semicolon|Comma|
 THEN|GROUP|HAVING|QUALIFY|WINDOW|UNION|EXCEPT|WITH|INTERSECT|ORDER|ON|USING|WHERE|INTO|FROM
))|(identifier Period)|(LeftParen anyUnexpected* RightParen))+;

tableHintKeywords: WITH | UPDATE | IN | KEY | JOIN | ORDER BY | GROUP BY;

nonReserved: expressionKeyword | typeNameKeyword | callModeKeyword | COMMITTED | REPEATABLE | SERIALIZABLE | TYPE | UNCOMMITTED |
    DISTRIBUTE | SORT | HOPPING | SIZE | ADVANCE | EMIT | CHANGES |
    CURRENT_USER | SESSION_USER | SYSTEM_USER | USER | VALUE | RIGHT | LEFT |
    DATE | DATABASE | YEAR | MONTH | DAY | HOUR | MINUTE | SECOND | ZONE |
    ACTION | ADD | AUTHORIZATION | BY | CASCADE | CASCADED | CATALOG | COALESCE | COMMIT | CONCURRENTLY | CUBE |
    CONSTRAINTS | CORRESPONDING | COUNT | DEFERRABLE | DEFERRED | IMMEDIATE |
    EXTRACT | FULL | GLOBAL | GROUPING | LOCAL | INDICATOR | INITIALLY | INTERVAL | ISOLATION | KEY | LEVEL |
    NAMES | NO | NULLIF| ONLY | OVERLAPS| PARTIAL | PRESERVE | READ | RESTRICT | ROLLBACK | ROLLUP | SCHEMA |
    SESSION | SETS | TEMPORARY | TIME | TIMESTAMP | TIMEZONE_HOUR | TIMEZONE_MINUTE | TRANSACTION |
    VIEW | WORK | WRITE | WITHOUT | ARRAY | DECLARE | REPLACE | TOP | PERCENT | TIES | IN | VAR | VARIABLE |
    INDEX | MATERIALIZED | ROLE | SEQUENCE | SYNONYM | AFTER | BEFORE | ATOMIC | BLOCK |
    CATCH | CLOSE | CURSOR | DEALLOCATE | DEFINER | EACH | ELSIF | FETCH | FIRST | FOR | HANDLER |
    INSTEAD | LANGUAGE | LAST | NEXT | OPEN | PROC | RECREATE | RELATIVE |
    NEW | OLD | REFERENCING | RETURN | RETURNS | ROW | SIGNAL | TRIGGER | TRY | EXPLAIN | QUALIFY | WINDOW | QUERY | PLAN |
    CURRENT | DENSE_RANK | EXCLUDE | FOLLOWING | GROUPS | KEEP | NULLS | OTHERS | PRECEDING | UNBOUNDED
    | ERROR | IGNORE | OVERFLOW | RESPECT | TRUNCATE | AGAINST | ASYMMETRIC | BOOLEAN | EXPANSION
    | ISNULL | MODE | SIMILAR | SYMMETRIC | CONNECT_BY_ROOT
    | XOR | RLIKE | MEMBER | MATCH_ANY | MATCH_ALL | MATCH_PHRASE | MATCH_PHRASE_PREFIX | MATCH_PHRASE_EDGE | MATCH_REGEXP
    | INCLUDES | EXCLUDES
    | {!supports(VendorExpressionSyntax.ORACLE_OPERATORS)}? PRIOR
;

typeNameKeyword: BIT | DATETIME | DOUBLE | PRECISION | VARYING | STRUCT | MAP
    | BINARY | CHAR | NCHAR | NATIONAL | LARGE | OBJECT;
callModeKeyword: CONTENT | DOCUMENT | NAME | MAX | MIN;

expressionKeyword: DIV | COLLATE | AT | TRY_CAST | SAFE_CAST | INTERPRET | FORMAT
    | SUBSTRING | TRIM | OVERLAY | CONVERT | PLACING | BOTH | LEADING | TRAILING
    | XMLFOREST | XMLSERIALIZE | XMLPARSE | XMLELEMENT | JSON_VALUE | JSON_QUERY | JSON_EXISTS | JSON_OBJECT | JSON_ARRAY
    | JSON_OBJECTAGG | JSON_ARRAYAGG | PASSING | ABSENT | FN | RETURNING | EMPTY | APPROXIMATE;

// Keep the procedural rules below in their existing relative order.
routineArgument: {namedRoutineArgumentAhead()}? signatureModifier* identifier signatureModifier* dataType typeModifier* signatureModifier* routineParameterDefault?
    | signatureModifier* dataType typeModifier*;
// Routine options can precede or follow the body; return declarations belong only to the preamble.
routineCreateModifier: DEFINER EqualsOperator qualifiedName|TEMP|TEMPORARY|
    {this.getInputStream().LA(1) != SQLStandardLexer.PROCEDURE &&
     this.getInputStream().LA(1) != SQLStandardLexer.PROC &&
     this.getInputStream().LA(1) != SQLStandardLexer.FUNCTION &&
     this.getInputStream().LA(1) != SQLStandardLexer.TRIGGER}? anyWord;
routineDefinition: routineSignature routinePreamble? routineTrailing?
    | routinePreamble routineTrailing?
    | routineTrailing;
routineDefinitionExtension: LANGUAGE (anyWord|StringLiteralContent)?|routineHeaderWord;
routineHeaderWord: {!returnClauseAhead() && this.getInputStream().LA(1) != SQLStandardLexer.LANGUAGE}? anyWord|StringLiteralContent;
routineBody: (AS|IS) routineBodyContent? | routineBodyContent;
routineBodyContent: dollarQuotedBody|characterStringLiteral|routineDeclarationsAndBlock|firebirdBlock|proceduralTryCatch|proceduralBlock
    |LeftParen directSqlDataStatement RightParen?|RETURN routineBodyTokens?|routineBodyTokens;
routineDeclarationsAndBlock: {this.getInputStream().LA(1) != SQLStandardLexer.DECLARE &&
    this.getInputStream().LA(1) != SQLStandardLexer.BEGIN}? (proceduralDeclaration Semicolon)+ proceduralBlock;
routineBodyTokens: (~(Semicolon|LANGUAGE|BEGIN|DECLARE|DoubleDollar|Dollar))+;

createTriggerStatement: (CREATE (OR (REPLACE|ALTER))?|RECREATE) routineCreateModifier* TRIGGER (IF NOT EXISTS)? qualifiedName
    triggerHeaderPart* triggerBody?;
alterTriggerStatement: ALTER TRIGGER ifExistsSpec? qualifiedName triggerHeaderPart* (triggerBody|ddlStatementTail)?;
dropTriggerStatement: DROP TRIGGER ifExistsSpec? qualifiedName (ON tableName)? (Comma qualifiedName (ON tableName)?)* dropBehaviour?;
triggerHeaderPart: (BEFORE|AFTER|INSTEAD OF) triggerEventList?
    | ON tableName | FOR (EACH ROW|tableName) | REFERENCING triggerTransition+ | anyWord | routineSignature;
triggerEventList: triggerEvent (OR triggerEvent)*;
triggerEvent: INSERT|UPDATE (OF columnNameList)?|DELETE|TRIGGER|anyWord;
triggerTransition: (NEW|OLD) (ROW|TABLE)? AS? identifier;
triggerBody: (AS|IS)? (dollarQuotedBody|characterStringLiteral|firebirdBlock|proceduralTryCatch|proceduralBlock|callStatement|routineBodyTokens);

anonymousBlockStatement: DO (LANGUAGE anyWord)? (dollarQuotedBody|characterStringLiteral|proceduralBlock)? (LANGUAGE anyWord)?
    | EXECUTE BLOCK routineSignature? (RETURNS routineSignature)? (AS|IS)? (firebirdBlock|proceduralBlock)?
    | proceduralBlock;

// The matching quote is checked before consuming each body item, including malformed or unfinished SQL.
dollarQuoteDelimiter: DoubleDollar|Dollar (~Dollar)? Dollar;
dollarQuotedBody: opening=dollarQuoteDelimiter dollarBodyContents[$opening.text]
    ({this.atDollarQuoteDelimiter($opening.text)}? dollarQuoteDelimiter)?;
dollarBodyContents[String opening]: ({!this.atDollarQuoteDelimiter($opening)}? dollarBodyElement)*;
// Branch and block delimiters belong to their enclosing IF/block, not loose body text.
dollarBodyElement: proceduralTryCatch|proceduralBlock|proceduralIf|proceduralCase|proceduralLoop|proceduralRepeat|cursorOperation|localRelationDeclaration|variableAssignmentStatement
    |createTableStatement|directSqlDataStatement
    | ~(BEGIN|DECLARE|IF|CASE|WHILE|LOOP|FOR|REPEAT|UNTIL|ELSE|ELSEIF|ELSIF|END);

// EOF retains incomplete editor input without allowing an inner block to end before arbitrary body tokens.
proceduralBlock: (DECLARE proceduralDeclarations)? BEGIN (NOT? ATOMIC)? proceduralStatements proceduralExceptionSection?
    (END identifier? | EOF);
proceduralDeclarations: (proceduralDeclaration Semicolon)*;
proceduralStatements: (proceduralStatement Semicolon?)*;
proceduralStatement: proceduralTryCatch|proceduralBlock|proceduralIf|proceduralCase|proceduralLoop|proceduralRepeat|localRoutineDeclaration
    |cursorDeclaration|cursorOperation|localRelationDeclaration|{this.getInputStream().LA(1) == SQLStandardLexer.DECLARE}? localVariableDeclaration
    |createTableStatement|dropTableStatement|selectStatementSingleRow|directSqlDataStatement
    |callStatement|variableAssignmentStatement|proceduralStatementTokens;
localRoutineDeclaration: (FUNCTION|PROCEDURE|PROC) qualifiedName routineDefinition;
proceduralIf: {isGenericProceduralSyntax()}? IF proceduralCondition? (THEN proceduralStatements ((ELSIF|ELSEIF) proceduralCondition THEN proceduralStatements)*
    (ELSE proceduralStatements)? (END IF | EOF) | EOF)
    | {isTsqlProceduralSyntax()}? IF nativeProceduralCondition proceduralStatement Semicolon? (ELSE proceduralStatement)?
    | {isFirebirdProceduralSyntax()}? IF nativeProceduralCondition THEN proceduralStatement Semicolon? (ELSE proceduralStatement)?;
proceduralCase: CASE proceduralCaseCondition? (WHEN proceduralCondition THEN proceduralStatements)+
    (ELSE proceduralStatements)? END CASE?;
proceduralCaseCondition: (~(WHEN|THEN|Semicolon))+;
proceduralLoop: {isGenericProceduralSyntax()}? LOOP proceduralStatements END LOOP
    | {isGenericProceduralSyntax()}? (WHILE|FOR) proceduralCondition? (DO|LOOP) proceduralStatements END (LOOP|WHILE|FOR)
    | {isTsqlProceduralSyntax()}? WHILE nativeProceduralCondition proceduralStatement
    | {isFirebirdProceduralSyntax()}? WHILE nativeProceduralCondition DO proceduralStatement;
proceduralExceptionSection: EXCEPTION (WHEN proceduralCondition THEN proceduralStatements)+;
proceduralCondition: (~(THEN|DO|LOOP|Semicolon|BEGIN|DECLARE|END|ELSE|ELSEIF|ELSIF|EXCEPTION))+;
// Structured statement starts must not also enter the unknown-statement fallback.
proceduralStatementTokens: ~(Semicolon|Period|BEGIN|DECLARE|END|ELSE|ELSEIF|ELSIF|THEN|WHEN|IF|CASE|LOOP|WHILE|FOR|REPEAT|UNTIL|EXCEPTION|
    SELECT|WITH|INSERT|UPDATE|DELETE|CALL|EXEC|EXECUTE|OPEN|FETCH|CLOSE|DEALLOCATE|FUNCTION|PROCEDURE|PROC)
    (~(Semicolon|BEGIN|END|ELSE|ELSEIF|ELSIF|THEN|WHEN|IF|CASE|LOOP|WHILE|FOR|REPEAT|UNTIL|EXCEPTION))*;

// The cursor's query and any declared table shape remain visible as distinct syntax nodes.
cursorDeclaration: DECLARE? cursorName (anyWord* CURSOR|CURSOR) routineSignature? (FOR|IS) directSqlDataStatement?
    | DECLARE cursorName anyWord* CURSOR;
cursorOperation: OPEN cursorName (FOR (directSqlDataStatement|routineBodyTokens))?
    | FETCH cursorFetchDirection? (FROM|IN)? cursorName? (INTO (cursorName (Comma cursorName)*)?)?
    | CLOSE cursorName?
    | DEALLOCATE cursorName?;
cursorName: identifier;
cursorFetchDirection: NEXT|PRIOR|FIRST|LAST|RELATIVE signedNumericLiteral?;
localRelationDeclaration: DECLARE cursorName TABLE tableElementList?
    | DECLARE (GLOBAL|LOCAL)? (TEMPORARY|TEMP) TABLE (IF NOT EXISTS)? tableName? tableElementList?;
localVariableDeclaration: DECLARE? VARIABLE? (
    localTypedVariable (Comma localTypedVariable)*
    | identifier (Comma identifier)+ localVariableType? (DEFAULT valueExpression)?
    | identifier (DEFAULT valueExpression)?
);
// Native conditions have no permissive anyUnexpected tail: otherwise BEGIN/SELECT can become part of the condition.
nativeProceduralCondition: valueExpression;
firebirdBlock: {isFirebirdProceduralSyntax()}?
    ({this.getInputStream().LA(1) == SQLStandardLexer.DECLARE}? localVariableDeclaration Semicolon)* proceduralBlock;
// Occupy the former Firebird declaration slot to preserve the ids of subsequent generated rules.
localTypedVariable: identifier localVariableType ((EqualsOperator|DEFAULT) valueExpression)?;
// UNTIL ends the body, rather than being consumed by a permissive unknown statement.
proceduralRepeat: {isGenericProceduralSyntax()}? REPEAT proceduralStatements UNTIL proceduralRepeatCondition? (END REPEAT)?;
proceduralRepeatCondition: (~(END|Semicolon))+;
// T-SQL's END TRY / BEGIN CATCH delimit separate arms, not successive BEGIN/END blocks.
proceduralTryCatch: {isTsqlProceduralSyntax()}? BEGIN TRY proceduralStatements END TRY BEGIN CATCH proceduralStatements END CATCH;
localVariableType: dataType typeModifier*;
signatureModifier: {modifierAhead(true)}? anyWord;
routineParameterDefault: (DEFAULT|EqualsOperator|Colon EqualsOperator) valueExpression?;
routinePreamble: routineDefinitionExtension* routineReturnClause routineDefinitionExtension*
    | routineDefinitionExtension+;
routineReturnClause: (RETURNS|RETURN) (TABLE routineResultList|routineResultList|dataType)?;
routineResultList: LeftParen (routineResultField (Comma routineResultField?)* )? RightParen?;
routineResultField: {namedRoutineArgumentAhead()}? identifier dataType typeModifier* | dataType typeModifier*;
routineTrailing: routineBody routineDefinitionExtension*;
// A declaration section cannot consume the BEGIN block it is supposed to precede.
proceduralDeclaration: localVariableDeclaration|cursorDeclaration|localRelationDeclaration|localRoutineDeclaration;
explainStatement: EXPLAIN explainOption* (explainableSqlQueryBody|explainTarget);
explainOption: QUERY PLAN                        // SQLite
    | PLAN                                      // Oracle, DB2, HANA, ClickHouse
    | FOR (SCHEMA|DATABASE) identifier          // MySQL
    | FOR                                       // Oracle, DB2, HANA, H2
    | SET anyWord EqualsOperator explainOptionValue // Oracle, DB2
    | INTO (qualifiedName|variableExpression)  // Oracle, MySQL
    | USING anyWord                             // Snowflake
    | LeftParen explainOptionItem (Comma explainOptionItem)* RightParen // PostgreSQL, Trino, CockroachDB
    | explainOptionItem;                        // MySQL, MariaDB, Hive, Spark, ClickHouse, etc.
explainOptionItem: anyWord (EqualsOperator? explainOptionValue)?;

dialectKnownValue locals[
    SQLDialectFeatures.GlobalVariableInfo value
] @init {
    KnownValueMatch match = dialectKnownValueMatch();
} : {dialectKnownValueAhead()}? { $value = match.value(); } dialectKnownValueName[match.endTokenIndex()] dialectKnownValuePrecision?;

// Keep clause keywords out of the start set and bound continuation tokens to the trie match.
dialectKnownValueName[int endTokenIndex]:
    dialectKnownValueNameStart
    (
        {_input.index() < $endTokenIndex}? (dialectKnownValueNameStart|DEFAULT|GROUP)
    )* {_input.index() == $endTokenIndex}?;

dialectKnownValueNameStart: Identifier|nonReserved|FUNCTION|OPTION|TABLE|WITH;

// Keep unsupported suffixes and malformed arguments in the special-value node for semantic diagnostics.
dialectKnownValuePrecision: LeftParen (UnsignedInteger | anyValue (Comma anyValue)*)? RightParen;

explainOptionValue: anyWord|literal|TRUE|FALSE|ON;
explainTarget: qualifiedName (identifier|StringLiteralContent|Asterisk)? // EXPLAIN table [column or wildcard]
    | FOR anyWord UnsignedInteger;              // MySQL/MariaDB/TiDB FOR CONNECTION

explicitRowConstructor: ROW LeftParen rowValueConstructorList? RightParen;

structValueConstructor:
    {googleSqlConstructors}? (
        STRUCT LeftParen (structValueField (Comma structValueField)*)? RightParen
        | googleSqlStructType LeftParen (valueExpression (Comma valueExpression)*)? RightParen
    )
    | {duckDbConstructors}? LeftBrace duckDbStructField (Comma duckDbStructField)* Comma? RightBrace;
structValueField: valueExpression (AS identifier)?;
duckDbStructField: (identifier|StringLiteralContent) Colon valueExpression;

mapValueConstructor: {duckDbConstructors}? MAP LeftBrace (mapValueEntry (Comma mapValueEntry)* Comma?)? RightBrace;
mapValueEntry: mapValueKey Colon valueExpression;
mapValueKey locals[int colonIndex]
    @init { $colonIndex = conditionalColonIndex(1); }
    : valueExpression;

googleSqlStructType: STRUCT LessThanOperator (
    (googleSqlStructField (Comma googleSqlStructField)*)? GreaterThanOperator
    | (googleSqlStructField Comma)* googleSqlPairedStructField
);
googleSqlStructField: identifier? googleSqlType;
googleSqlArrayType: ARRAY LessThanOperator (googleSqlType GreaterThanOperator | googleSqlPairedType);
// In type syntax a shift token closes both the final child and its enclosing type.
// Consume the entire token in the final child; in expressions it remains a shift operator.
googleSqlPairedStructField: identifier? googleSqlPairedType;
googleSqlPairedType: googleSqlPairedStructType | googleSqlPairedArrayType | googleSqlPairedRangeType;
googleSqlPairedStructType: STRUCT LessThanOperator (googleSqlStructField (Comma googleSqlStructField)*)? ShiftRight;
googleSqlPairedArrayType: ARRAY LessThanOperator googleSqlType ShiftRight;
googleSqlPairedRangeType: RANGE LessThanOperator (DATE|DATETIME|TIMESTAMP) ShiftRight;
// Type parameters here are lengths and precisions, not arbitrary SQL expressions.
googleSqlType: googleSqlStructType | googleSqlArrayType | rangeLiteralType
    | qualifiedTypedLiteralName googleSqlTypeParameters?;
googleSqlTypeParameters: LeftParen UnsignedInteger (Comma UnsignedInteger)? RightParen;
