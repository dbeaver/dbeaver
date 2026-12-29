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
    private boolean clickHouseSelectModifiersSupported;
    private boolean oracleBlockStatementsSupported;
    private boolean unparenthesizedSelectSourceSupported;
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
        return identifierTextAt(1, words);
    }

    private boolean identifierTextAt(int offset, String... words) {
        Token token = _input.LT(offset);
        if (token.getType() == Identifier) {
            for (String word : words) {
                if (word.equalsIgnoreCase(token.getText())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean alterActionBoundaryAt(int offset) {
        int token = _input.LA(offset);
        return token == Comma || token == Semicolon || token == Token.EOF;
    }

    private boolean informixConstraintDefinitionAhead() {
        if (_input.LA(1) != CONSTRAINT) {
            return false;
        }
        return switch (_input.LA(2)) {
            case PRIMARY, FOREIGN -> _input.LA(3) == KEY && _input.LA(4) == LeftParen;
            case UNIQUE, CHECK -> _input.LA(3) == LeftParen;
            default -> false;
        };
    }

    private boolean replicationOptionNameAhead(String... names) {
        Token token = _input.LT(1);
        String text = token.getText();
        if (token.getType() == Quotted || token.getType() == DelimitedIdentifier) {
            text = text.substring(1, text.length() - 1);
        }
        for (String name : names) {
            if (name.equalsIgnoreCase(text)) {
                return true;
            }
        }
        return false;
    }

    private boolean exasolCompactCsvRangeAhead() {
        // The shared lexer reads 1..3 as two decimal tokens, or 1.. 3 as 1., '.', and 3.
        Token start = _input.LT(1);
        Token separator = _input.LT(2);
        return start.getType() == DecimalLiteral && start.getText().endsWith(".")
            && start.getStopIndex() + 1 == separator.getStartIndex();
    }

    private boolean mysqlIndexHintAt(int offset) {
        int kind = _input.LA(offset + 1);
        if (kind != INDEX && kind != KEY) {
            return false;
        }
        int following = _input.LA(offset + 2);
        if (following != LeftParen) {
            if (following != FOR) {
                return false;
            }
            int scope = _input.LA(offset + 3);
            if (scope != JOIN && ((scope != ORDER && scope != GROUP) || _input.LA(offset + 4) != BY)) {
                return false;
            }
        }
        int action = _input.LA(offset);
        return action == USE || action == IGNORE || identifierTextAt(offset, "FORCE", "SHOW");
    }

    private boolean joinModifierAhead() {
        return (identifierTextAhead("ASOF") && switch (_input.LA(2)) {
            case JOIN, INNER, LEFT, RIGHT, FULL, OUTER -> true;
            default -> false;
        }) || (_input.LA(2) == JOIN && (_input.LA(1) == LOOP || _input.LA(1) == MERGE
            || identifierTextAhead("HASH", "REMOTE"))) || clickHouseGlobalJoinAhead() || clickHouseArrayJoinAhead();
    }

    private boolean clickHouseGlobalJoinAhead() {
        return clickHouseSelectModifiersSupported && _input.LA(1) == GLOBAL && switch (_input.LA(2)) {
            case JOIN, ANY, ALL, NATURAL, INNER, LEFT, RIGHT, FULL, OUTER -> true;
            default -> false;
        };
    }

    private boolean clickHouseArrayJoinAhead() {
        int offset = _input.LA(1) == LEFT || _input.LA(1) == INNER ? 2 : 1;
        return clickHouseSelectModifiersSupported && _input.LA(offset) == ARRAY && _input.LA(offset + 1) == JOIN;
    }

    private boolean streamingJoinWindowAhead() {
        return _input.LA(1) == WITHIN && (_input.LA(2) == UnsignedInteger
            || (_input.LA(2) == LeftParen && _input.LA(3) == UnsignedInteger));
    }

    private boolean singularValuesSourceAhead() {
        return _input.LA(1) == VALUE && switch (_input.LA(2)) {
            case UnsignedInteger, DecimalLiteral, NULL, TRUE, FALSE -> true;
            default -> false;
        };
    }

    private boolean queryPipelineAhead() {
        int depth = 0;
        // A pipe inside a subquery belongs to that subquery, not this seed.
        for (int i = 1; ; i++) {
            switch (_input.LA(i)) {
                case Token.EOF, Semicolon: return false;
                case LeftParen, LeftBracket, LeftBrace: depth++; break;
                case RightParen, RightBracket, RightBrace:
                    if (--depth < 0) return false;
                    break;
                case PipeArrow:
                    if (depth == 0) return true;
                    break;
                default: break;
            }
        }
    }

    private boolean bareServerSettingListAhead() {
        if (_input.LA(1) != SET) {
            return false;
        }
        int depth = 0;
        for (int i = 2; ; i++) {
            switch (_input.LA(i)) {
                case Token.EOF, Semicolon:
                    return false;
                case LeftParen, LeftBracket, LeftBrace:
                    depth++;
                    break;
                case RightParen, RightBracket, RightBrace:
                    if (depth-- == 0) {
                        return false;
                    }
                    break;
                case Comma:
                    if (depth == 0 && !setAssignmentAfterComma(i)) {
                        int next = _input.LA(i + 1);
                        return next != Token.EOF && next != Semicolon;
                    }
                    break;
                default:
                    break;
            }
        }
    }

    private boolean setAssignmentAfterComma(int offset) {
        if (_input.LA(offset + 2) != EqualsOperator) {
            return false;
        }
        // After a comma, a dotted comparison is a value, not another setting name.
        Token token = _input.LT(offset + 1);
        String text = token.getText();
        return switch (token.getType()) {
            case Identifier, DelimitedIdentifier, Quotted -> true;
            default -> text != null && !text.isEmpty() && Character.isLetter(text.codePointAt(0));
        };
    }

    private boolean pipeJoinHasSource(PipeJoinOperationContext join) {
        if (join.clickHouseArrayJoinTerm() != null) {
            return true;
        }
        TableReferenceContext source = join.naturalJoinTerm() != null ? join.naturalJoinTerm().tableReference()
            : join.crossJoinTerm() != null ? join.crossJoinTerm().tableReference()
            : join.applyJoinTerm() != null ? join.applyJoinTerm().tableReference() : null;
        return source != null && (source.nonjoinedTableReference() != null || source.joinedTable() != null);
    }

    private boolean tablePivotClauseAhead() {
        int opening;
        if (identifierTextAhead("PIVOT")) {
            opening = identifierTextAt(2, "XML") ? 3 : 2;
        } else if (identifierTextAhead("UNPIVOT")) {
            opening = (identifierTextAt(2, "INCLUDE") || _input.LA(2) == EXCLUDE) && _input.LA(3) == NULLS ? 4 : 2;
        } else {
            return false;
        }
        if (_input.LA(opening) != LeftParen) {
            return false;
        }
        // A parenthesized alias column list can start the same way. Look for FOR outside calls and tuples.
        int depth = 0;
        for (int offset = opening + 1; ; offset++) {
            switch (_input.LA(offset)) {
                case Token.EOF, Semicolon, PipeArrow -> {
                    return false;
                }
                case LeftParen -> depth++;
                case RightParen -> {
                    if (depth-- == 0) {
                        return false;
                    }
                }
                case FOR -> {
                    if (depth == 0 && offset > opening + 1 && _input.LA(offset + 1) != Comma && _input.LA(offset + 1) != RightParen) {
                        return true;
                    }
                }
                default -> { }
            }
        }
    }

    private boolean updateModifierTargetAhead() {
        // A modifier needs another target. A name suffix or clause boundary belongs to the current table name.
        return switch (_input.LA(2)) {
            case Token.EOF, Period, Comma, RightParen, Semicolon, AS, FROM, SET, PARTITION, WITH, WHERE, ORDER, LIMIT,
                CROSS, JOIN, INNER, OUTER, NATURAL, UNION, STRAIGHT_JOIN -> false;
            case LEFT, RIGHT, FULL -> _input.LA(3) != JOIN && _input.LA(3) != OUTER;
            case FOR -> !forPortionAt(2);
            default -> !mysqlIndexHintAt(2);
        };
    }

    private boolean insertConflictAhead() {
        if (_input.LA(1) != ON) {
            return false;
        }
        if (identifierTextAt(2, "DUPLICATE")) {
            return _input.LA(3) == KEY && _input.LA(4) == UPDATE;
        }
        if (!identifierTextAt(2, "CONFLICT")) {
            return false;
        }
        if (_input.LA(3) == ON || _input.LA(3) == DO) {
            return true;
        }
        // A join may contain ON conflict(x); only treat this shape as INSERT syntax if the
        // inference list (and optional predicate) leads to an action at the same nesting level.
        if (_input.LA(3) != LeftParen) {
            return false;
        }
        int depth = 1;
        for (int i = 4; ; i++) {
            int token = _input.LA(i);
            if (token == Token.EOF || token == Semicolon) {
                return false;
            }
            if (token == LeftParen) {
                depth++;
            } else if (token == RightParen && --depth == 0) {
                if (_input.LA(i + 1) != WHERE) {
                    return _input.LA(i + 1) == DO;
                }
                for (int j = i + 2; ; j++) {
                    token = _input.LA(j);
                    if (token == Token.EOF || token == Semicolon || token == RightParen && depth == 0) {
                        return false;
                    }
                    if (depth == 0 && token == DO) {
                        return true;
                    }
                    if (token == LeftParen) {
                        depth++;
                    } else if (token == RightParen) {
                        depth--;
                    }
                }
            }
        }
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
            case SQLStandardLexer.Identifier, OPTIMIZE, SQLStandardLexer.STRUCT, SQLStandardLexer.MAP,
                 SQLStandardLexer.BIT, SQLStandardLexer.DATETIME, SQLStandardLexer.DOUBLE,
                 SQLStandardLexer.PRECISION, SQLStandardLexer.VARYING, SQLStandardLexer.BINARY,
                 SQLStandardLexer.CHAR, SQLStandardLexer.NCHAR, SQLStandardLexer.NATIONAL,
                 SQLStandardLexer.LARGE, SQLStandardLexer.OBJECT, SQLStandardLexer.CONNECT_BY_ROOT,
                 SQLStandardLexer.CONTENT, SQLStandardLexer.DOCUMENT, SQLStandardLexer.NAME, SQLStandardLexer.XMLPARSE,
                 SQLStandardLexer.XMLELEMENT, SQLStandardLexer.MAX, SQLStandardLexer.MIN,
                 XOR, RLIKE, MEMBER, MATCH_ANY, MATCH_ALL, MATCH_PHRASE, MATCH_PHRASE_PREFIX, MATCH_PHRASE_EDGE,
                  MATCH_REGEXP, INCLUDES, EXCLUDES,
                  DISTRIBUTE, SORT, HOPPING, SIZE, ADVANCE, EMIT, CHANGES, MERGE, MATCHED, OUTPUT, UPSERT, BULK,
                  MINUS, SAVEPOINT, RELEASE, LOCK, RESET, USE, OPTION, PREFERRING -> true;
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
                case Comma, PipeArrow:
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
        this.clickHouseSelectModifiersSupported = parameters.supportsClickHouseSelectModifiers();
        this.oracleBlockStatementsSupported = parameters.supportsOracleBlockStatements();
        this.unparenthesizedSelectSourceSupported = parameters.supportsUnparenthesizedSelectSource();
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

    private int bindParameterTokenCount(int tokenType) {
        return switch (tokenType) {
            case Colon, CustomNamedParameterPrefix -> isNamedParametersEnabled ? 2 : 0;
            case QuestionMark, CustomAnonymousParameterMark -> isAnonymousParametersEnabled ? 1 : 0;
            default -> 0;
        };
    }

    private boolean isExecuteOutputOperand(Token start) {
        int tokenCount = start.getType() == BatchVariableName ? 1 : bindParameterTokenCount(start.getType());
        return tokenCount != 0 && start == _input.LT(-tokenCount);
    }

    private boolean executeOutputModeAhead() {
        return _input.LA(1) == OUTPUT || identifierTextAhead("OUT");
    }

    private boolean isFirebirdProceduralSyntax() {
        return this.proceduralSyntaxFamily == org.jkiss.dbeaver.model.sql.SQLDialectFeatures.ProceduralSyntaxFamily.FIREBIRD_PSQL;
    }

    private boolean validCorrelationNameFollows() {
        int nextToken = this.getInputStream().LA(1);
        return nextToken == SQLStandardLexer.AS ||
            (!this.nonCorrelationNameTokens.contains(nextToken) && !qualifyClauseAhead()
                && !windowClauseAhead() && !emitClauseAhead() && !fetchClauseAhead() && !dmlResultClauseAhead()
                && !forPortionAhead() && !minusSetOperationAhead() && !queryTailKeywordAhead());
    };

    private boolean selectHeaderItemFollows(int offset) {
        return switch (_input.LA(offset)) {
            case Token.EOF, Comma, Period, RightParen, Semicolon, PipeArrow, FROM, INTO, WHERE, GROUP, HAVING, ORDER, LIMIT, OFFSET,
                FETCH, UNION, INTERSECT, EXCEPT, QUALIFY, WINDOW, WITH, FOR, EqualsOperator -> false;
            case AS -> (_input.LA(offset + 1) == STRUCT || _input.LA(offset + 1) == VALUE) && selectHeaderItemFollows(offset + 2);
            default -> true;
        };
    }

    private boolean selectPrefixBoundAhead() {
        return switch (_input.LA(2)) {
            case UnsignedInteger, QuestionMark -> true;
            // In SELECT FIRST item FROM t, FIRST can be a column with an implicit alias.
            case Identifier -> selectHeaderItemFollows(3);
            default -> false;
        };
    }

    private boolean selectMySqlModifierAhead() {
        if (!selectHeaderItemFollows(2)) {
            return false;
        }
        return switch (_input.LA(2)) {
            // These words can also be the first column of an ordinary projection.
            case PlusSign, MinusSign, Solidus, Percent, Colon, TypeCast, LeftBracket, ConcatenationOperator,
                LessThanOperator, LessThanOrEqualsOperator, GreaterThanOperator, GreaterThanOrEqualsOperator,
                NotEqualsOperator, IS, NOT, IN, LIKE, BETWEEN, AND, OR -> false;
            case Asterisk -> !selectHeaderItemFollows(3);
            case LeftParen -> _input.LT(1).getStopIndex() + 1 < _input.LT(2).getStartIndex();
            default -> true;
        };
    }

    private boolean selectFileIntoAhead() {
        return _input.LA(1) == INTO && identifierTextAt(2, "OUTFILE", "DUMPFILE") && _input.LA(3) == StringLiteralContent;
    }

    private boolean procedureAnalyseAhead() {
        return _input.LA(1) == PROCEDURE && identifierTextAt(2, "ANALYSE") && _input.LA(3) == LeftParen;
    }

    private boolean oracleHierarchyClauseAhead() {
        return (identifierTextAhead("START") && _input.LA(2) == WITH)
            || (identifierTextAhead("CONNECT") && _input.LA(2) == BY);
    }

    private boolean queryTailKeywordAhead() {
        return queryTailKeywordAt(1);
    }

    private boolean queryTailKeywordAt(int offset) {
        return switch (_input.LA(offset)) {
            case OPTION -> _input.LA(offset + 1) == LeftParen;
            case FOR -> queryLockModeAt(offset + 1) || queryOutputFormatAt(offset + 1);
            case WITH -> queryIsolationLevelAt(offset + 1);
            case OPTIMIZE -> _input.LA(offset + 1) == FOR && _input.LA(offset + 2) == UnsignedInteger;
            default -> clickHouseSettingsAt(offset);
        };
    }

    private boolean clickHouseFinalAhead() {
        // An explicit AS alias is handled before this check; keep implicit aliases with column lists too.
        return this.clickHouseSelectModifiersSupported && identifierTextAhead("FINAL")
            && _input.LA(2) != LeftParen && _input.LA(2) != Period;
    }

    private boolean clickHousePrewhereAhead() {
        if (!this.clickHouseSelectModifiersSupported || !identifierTextAhead("PREWHERE")) {
            return false;
        }
        // A bare PREWHERE can still be an implicit alias. Require the start of a condition.
        return switch (_input.LA(2)) {
            case Token.EOF, Comma, Period, RightParen, Semicolon, PipeArrow, EqualsOperator, FROM, INTO, WHERE, GROUP, HAVING,
                QUALIFY, WINDOW, ORDER, LIMIT, OFFSET, FETCH, JOIN, CROSS, NATURAL, INNER, OUTER,
                ON, USING, UNION, INTERSECT, EXCEPT -> false;
            case LEFT, RIGHT, FULL -> _input.LA(3) != JOIN && _input.LA(3) != OUTER;
            default -> !queryTailKeywordAt(2);
        };
    }

    private boolean clickHouseSettingsAt(int offset) {
        // SETTINGS by itself can still be an identifier or implicit alias.
        return identifierTextAt(offset, "SETTINGS")
            && _input.LA(offset + 2) == EqualsOperator;
    }

    private boolean clickHouseInterpolateAhead() {
        return clickHouseSelectModifiersSupported && identifierTextAhead("INTERPOLATE");
    }

    private boolean clickHouseSelectBoundaryAhead() {
        return clickHouseFinalAhead() || clickHousePrewhereAhead() || clickHouseSettingsAt(1);
    }

    private boolean queryLockModeAt(int offset) {
        return switch (_input.LA(offset)) {
            case UPDATE -> true;
            case NO -> _input.LA(offset + 1) == KEY && _input.LA(offset + 2) == UPDATE;
            case KEY -> identifierTextAt(offset + 1, "SHARE");
            case READ, FETCH -> _input.LA(offset + 1) == ONLY;
            default -> identifierTextAt(offset, "SHARE");
        };
    }

    private boolean queryOutputFormatAt(int offset) {
        return identifierTextAt(offset, "BROWSE", "XML", "JSON");
    }

    private boolean queryFormatBeforeSetOrClose() {
        if (_input.LA(1) != FOR || !queryOutputFormatAt(2)) {
            return false;
        }
        // Look only past format options. The format rule still validates the options themselves.
        for (int i = 3; ; i++) {
            switch (_input.LA(i)) {
                case UNION, INTERSECT, EXCEPT, MINUS, RightParen:
                    return true;
                case Identifier, Comma, BINARY, TYPE, ABSENT:
                    break;
                case LeftParen:
                    if (_input.LA(i + 1) != StringLiteralContent || _input.LA(i + 2) != RightParen) {
                        return false;
                    }
                    i += 2;
                    break;
                default:
                    return false;
            }
        }
    }

    private boolean queryIsolationLevelAt(int offset) {
        return identifierTextAt(offset, "UR", "RS", "RR", "CS");
    }

    private boolean tableTemporalBeforeAliasAhead() {
        // These keywords can also introduce ordinary aliases, including alias column lists.
        return switch (_input.LA(1)) {
            case AT -> snowflakeTemporalArgumentAhead()
                && (_input.LA(3) == TIMESTAMP || _input.LA(3) == OFFSET || identifierTextAt(3, "STATEMENT", "STREAM"));
            case BEFORE -> snowflakeTemporalArgumentAhead() && identifierTextAt(3, "STATEMENT");
            case CHANGES -> snowflakeTemporalArgumentAhead() && identifierTextAt(3, "INFORMATION");
            default -> identifierTextAhead("VERSION", "SYSTEM_VERSION") && _input.LA(2) == AS && _input.LA(3) == OF;
        };
    }

    private boolean snowflakeTemporalArgumentAhead() {
        return _input.LA(2) == LeftParen && _input.LA(4) == NamedArgumentArrow;
    }

    private boolean tableSystemTimeAsOfAhead() {
        return _input.LA(1) == FOR && identifierTextAt(2, "SYSTEM_TIME")
            && _input.LA(3) == AS && _input.LA(4) == OF;
    }

    private boolean tableSampleClauseAhead() {
        if (_input.LA(1) == USING) {
            return identifierTextAt(2, "SAMPLE") && identifierTextAt(3, "SYSTEM", "BERNOULLI");
        }
        if (identifierTextAhead("TABLESAMPLE")) {
            return identifierTextAt(2, "SYSTEM", "BERNOULLI");
        }
        if (!identifierTextAhead("SAMPLE")) {
            return false;
        }
        int offset = _input.LA(2) == BLOCK ? 3 : 2;
        if (_input.LA(offset) == LeftParen) {
            offset++;
        }
        return switch (_input.LA(offset)) {
            case UnsignedInteger, DecimalLiteral, DecimalTrailingLiteral, ApproximateNumericLiteral -> true;
            default -> false;
        };
    }

    private boolean preferringClauseAhead() {
        if (_input.LA(1) != PREFERRING) {
            return false;
        }
        // A bare PREFERRING can still be an implicit alias before another clause.
        return switch (_input.LA(2)) {
            case Token.EOF, Comma, Period, RightParen, Semicolon, PipeArrow, FROM, INTO, WHERE, GROUP, HAVING, ORDER, LIMIT,
                OFFSET, FETCH, QUALIFY, WINDOW, UNION, INTERSECT, EXCEPT, JOIN, CROSS, NATURAL, OUTER, INNER,
                STRAIGHT_JOIN, ON, USING, SET, RETURNING, RETURN, OUTPUT -> false;
            case LEFT, RIGHT, FULL -> _input.LA(3) != JOIN && _input.LA(3) != OUTER;
            case EMIT -> !emitModeAt(3);
            case FOR -> !forPortionAt(2) && !queryTailKeywordAt(2);
            case MINUS -> !minusSetOperationAt(2);
            case OPTION, WITH, OPTIMIZE -> !queryTailKeywordAt(2);
            default -> true;
        };
    }

    private boolean preferringAfterTableAhead() {
        if (!preferringClauseAhead()) {
            return false;
        }
        if (_input.LA(2) != LeftParen) {
            return true;
        }
        // Preserve the implicit table alias in `FROM t preferring(a, b)`.
        int offset = 3;
        while (true) {
            int token = _input.LA(offset);
            if (!isPlainIdentifierToken(token) && token != DelimitedIdentifier && token != Quotted && token != BatchVariableName) {
                return true;
            }
            if (_input.LA(offset + 1) != Comma) {
                int following = offset + 2;
                return _input.LA(offset + 1) != RightParen || identifierTextAt(following, "PLUS")
                    || _input.LA(following) == PRIOR && _input.LA(following + 1) == TO
                    || _input.LA(following) == PARTITION && _input.LA(following + 1) == BY;
            }
            offset += 2;
        }
    }

    private boolean queryHintSpaceValueAhead() {
        return switch (_input.LA(1)) {
            case UnsignedInteger, DecimalLiteral, DecimalTrailingLiteral, ApproximateNumericLiteral, StringLiteralContent -> true;
            default -> false;
        };
    }

    private boolean forPortionAhead() {
        return forPortionAt(1);
    }

    private boolean forPortionAt(int offset) {
        return _input.LA(offset) == FOR && identifierTextAt(offset + 1, "PORTION") && _input.LA(offset + 2) == OF;
    }

    private boolean minusSetOperationAhead() {
        return minusSetOperationAt(1);
    }

    private boolean minusSetOperationAt(int offset) {
        if (_input.LA(offset) != MINUS) {
            return false;
        }
        int operand = offset + 1;
        while (_input.LA(operand) == LeftParen) {
            operand++;
        }
        return switch (_input.LA(operand)) {
            case SELECT, VALUES, TABLE -> true;
            case ALL, DISTINCT, CORRESPONDING, BY -> operand == offset + 1;
            default -> operand == offset + 1 && identifierTextAt(operand, "STRICT") && _input.LA(operand + 1) == CORRESPONDING;
        };
    }

    private boolean selectStarExceptAhead() {
        if (_input.LA(1) != EXCEPT || _input.LA(2) != LeftParen) {
            return false;
        }
        // A parenthesized query after EXCEPT is a set operand, even with extra parentheses.
        int operand = 3;
        while (_input.LA(operand) == LeftParen) {
            operand++;
        }
        return switch (_input.LA(operand)) {
            case SELECT, VALUES, TABLE, WITH -> false;
            default -> true;
        };
    }

    private boolean windowClauseAhead() {
        TokenStream tokens = this.getInputStream();
        return tokens.LA(1) == SQLStandardLexer.WINDOW && (tokens.LA(3) == SQLStandardLexer.AS
            || isPlainIdentifierToken(tokens.LA(2)) || tokens.LA(2) == SQLStandardLexer.DelimitedIdentifier
            || tokens.LA(2) == SQLStandardLexer.Quotted);
    }

    private boolean emitClauseAhead() {
        return _input.LA(1) == EMIT && emitModeAt(2);
    }

    private boolean emitModeAt(int offset) {
        // EMIT alone can still be an implicit alias.
        return _input.LA(offset) == CHANGES || identifierTextAt(offset, "FINAL");
    }

    private boolean fetchClauseAhead() {
        return _input.LA(1) == FETCH && (_input.LA(2) == FIRST || _input.LA(2) == NEXT);
    }

    private boolean dmlResultClauseAhead() {
        int token = _input.LA(1);
        if (token != RETURNING && token != RETURN && token != OUTPUT) {
            return false;
        }
        // These words can still be implicit aliases before a clause boundary.
        return switch (_input.LA(2)) {
            case Token.EOF, Comma, RightParen, Semicolon, PipeArrow, FROM, INTO, WHERE, GROUP, HAVING, QUALIFY, WINDOW,
                ORDER, LIMIT, OFFSET, FETCH, ON, USING, UNION, INTERSECT, EXCEPT, SET -> false;
            default -> true;
        };
    }

    private boolean qualifyClauseAhead() {
        TokenStream tokens = this.getInputStream();
        if (tokens.LA(1) != SQLStandardLexer.QUALIFY) {
            return false;
        }
        return switch (tokens.LA(2)) {
            // These tokens can follow an implicit alias, but cannot start the QUALIFY condition.
            case Token.EOF, PipeArrow, SQLStandardLexer.Semicolon, SQLStandardLexer.RightParen, SQLStandardLexer.Comma,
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
    sqlTransactionStatement|sqlSessionStatement|sqlUtilityStatement|sqlAccessControlStatement|topLevelTsqlIf;
// Keep the explainable subset separate from session, transaction and access-control statements. The wrapper
// preserves EXPLAIN as a statement while retaining the explained SQL for semantic analysis.
explainableSqlQueryBody: directSqlDataStatement|callStatement|sqlSchemaStatement|cursorDeclaration|
    selectStatementSingleRow|explicitTable|tableValueConstructor;
variableStatement: {!isProceduralDeclarationAhead()}? variableDeclarationStatement|variableAssignmentStatement;
variableDeclarationStatement: DECLARE (OR REPLACE)? VARIABLE? variableDeclaration (Comma variableDeclaration)*;
variableDeclaration: variableName (AS dataType? | dataType)? variableInitializer?;
variableAssignmentStatement: SET (VAR|VARIABLE)? variableAssignment (Comma variableAssignment)*;
variableAssignment: variableName EqualsOperator valueExpression;
variableName: variableExpression|identifier;
variableInitializer: (EqualsOperator|DEFAULT) valueExpression;

directSqlDataStatement: withClause? (deleteStatement|selectStatement|insertStatement|updateStatement|mergeStatement);
selectStatement: queryExpression procedureAnalyseClause?
    (selectFileIntoClause clickHouseSettingsClause? | selectTempIntoClause | {trailingSelectIntoAllowed()}? selectIntoClause)?;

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
// Query tail introducers remain legal names, but do not start property recovery.
bareIdentifier: Identifier|nonReserved|FOR|OPTION|PREFERRING;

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
columnAttribute: defaultClause|onUpdateClause|columnConstraintDefinition|columnIdentityDefinition|columnSerialDefault;
columnIdentityDefinition: columnIdentityIntroducer columnIdentityGeneration AS columnIdentityKeyword columnIdentityOptions?;
columnIdentityIntroducer: GENERATED | {identifierTextAhead("SERIAL")}? Identifier;
columnIdentityGeneration: {identifierTextAhead("ALWAYS")}? Identifier | BY DEFAULT;
columnIdentityKeyword: {identifierTextAhead("IDENTITY")}? Identifier;
columnIdentityOptions: LeftParen sequenceOption+ RightParen;
columnSerialDefault: {identifierTextAhead("SERIAL")}? Identifier DEFAULT VALUE;

// column values
defaultClause: DEFAULT defaultOnNull? valueExpression;
defaultOnNull: ON NULL;
onUpdateClause: ON UPDATE valueExpression;

// column constraints
columnConstraintDefinition: (constraintNameDefinition)? columnConstraint (constraintAttributes)? oracleConstraintState?;
constraintNameDefinition: CONSTRAINT constraintName;
constraintName: qualifiedName;
columnConstraint: columnConstraintNullable|columnConstraintNotNull|columnConstraintUnique|columnConstraintPrimaryKey|
    referencesSpecification|checkConstraintDefinition;
columnConstraintNullable: NULL;
columnConstraintNotNull: NOT NULL;
columnConstraintUnique: UNIQUE uniqueConstraintNulls? createIndexClustering?;
columnConstraintPrimaryKey: PRIMARY KEY createIndexClustering?;
checkConstraintDefinition: CHECK LeftParen searchCondition? RightParen;

// references
referencesSpecification: REFERENCES referencedTableAndColumns (MATCH matchType)? referentialTriggeredAction?;
referencedTableAndColumns: tableName (LeftParen referenceColumnList RightParen)?;
tableName: qualifiedName;
referenceColumnList: columnNameList;
columnNameList: (columnName|anyUnexpected??) (Comma (columnName|anyUnexpected??))* Comma*;
matchType: FULL | PARTIAL | {identifierTextAhead("SIMPLE")}? Identifier;
referentialTriggeredAction: updateRule deleteRule? | deleteRule updateRule?;
updateRule: ON UPDATE referentialAction;
referentialAction: CASCADE|RESTRICT|SET NULL|SET DEFAULT|NO ACTION;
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
with_list_element:
      queryName (LeftParen columnNameList RightParen)? AS (cteMaterialization | anyWordsWithProperty)?
          (subquery | cteDmlSubquery) cteSearchClause? cteCycleClause?
    | cteFunctionDeclaration;
cteMaterialization: NOT? MATERIALIZED;
cteDmlSubquery: LeftParen withClause? (insertStatement | updateStatement | deleteStatement) RightParen;
cteSearchClause:
    {identifierTextAhead("SEARCH")}? Identifier {identifierTextAhead("BREADTH", "DEPTH")}? Identifier
    FIRST BY columnNameList SET columnName;
cteCycleClause:
    {identifierTextAhead("CYCLE")}? Identifier columnNameList SET columnName
    (TO valueExpression DEFAULT valueExpression)? USING columnName;
cteFunctionDeclaration: FUNCTION qualifiedName LeftParen (cteFunctionParameter (Comma cteFunctionParameter)*)? RightParen
    RETURNS dataType RETURN valueExpression;
cteFunctionParameter: identifier dataType;
queryName: identifier;

// select, subquery
scalarSubquery: subquery;
subquery: LeftParen directSubqueryExpression RightParen;
directSubqueryExpression: withClause? queryExpression;
unionTerm: UNION (ALL|DISTINCT)? correspondingSpec? queryTerm;
exceptTerm: (EXCEPT | {minusSetOperationAhead()}? MINUS) (ALL|DISTINCT)? correspondingSpec? queryTerm;
nonJoinQueryExpression: nonJoinQueryTerm|queryExpression;
nonJoinQueryTerm: queryPrimary intersectTerm*;
intersectTerm: INTERSECT (ALL|DISTINCT)? correspondingSpec? queryPrimary;
nonJoinQueryPrimary: (simpleTable|LeftParen nonJoinQueryExpression RightParen);
simpleTable: (querySpecification|tableValueConstructor|explicitTable|duckDbPivotQuery);
duckDbPivotQuery: pivotKeyword nonjoinedTableReference (
      duckDbPivotOnClause duckDbPivotUsingClause? duckDbPivotGroupByClause?
    | duckDbPivotUsingClause duckDbPivotGroupByClause?
    | duckDbPivotGroupByClause
);
duckDbPivotOnClause: ON valueExpression (Comma valueExpression)*;
duckDbPivotUsingClause: USING pivotAggregateList;
duckDbPivotGroupByClause: GROUP BY valueExpression (Comma valueExpression)*;
querySpecification: SELECT selectStraightJoinClause?
    selectSkipClause? selectFirstClause?
    (topExpression ((setQuantifier | selectMySqlModifier) selectValueShape? | selectValueShape)
    | (setQuantifier | selectMySqlModifier)? selectValueShape? topExpression?)
    selectList (selectFileIntoClause tableExpression | tableExpression?)
    ({queryFormatBeforeSetOrClose()}? queryFormatClause)?;
selectStraightJoinClause: STRAIGHT_JOIN;
selectSkipClause: {identifierTextAhead("SKIP") && selectPrefixBoundAhead()}? Identifier selectPrefixBound;
selectFirstClause: {selectPrefixBoundAhead()}? (FIRST | LIMIT) selectPrefixBound;
selectPrefixBound: UnsignedInteger | Identifier | QuestionMark;
selectMySqlModifier: {identifierTextAhead("SQL_CALC_FOUND_ROWS", "SQL_CACHE", "SQL_NO_CACHE") && selectMySqlModifierAhead()}? Identifier;
selectValueShape: AS (STRUCT | VALUE);
setQuantifier: distinctOnClause | distinctRowClause | ALL | UNIQUE;
distinctRowClause: {identifierTextAhead("DISTINCTROW") && selectMySqlModifierAhead()}? Identifier;
distinctOnClause: DISTINCT (ON (LeftParen (distinctOnExpression (Comma distinctOnExpression)*)? RightParen?)?)?;
distinctOnExpression: valueExpression | searchCondition;
selectList: selectSublist (Comma selectSublist)*; // (Comma selectSublist)* contains any quantifier for error recovery;
selectSublist: (Asterisk selectStarModifiers? | qualifiedSelectStar selectStarModifiers | derivedColumn)? anyUnexpected??;
qualifiedSelectStar: qualifiedName tupleRefSuffix;
selectStarModifiers: selectStarExclusion selectStarReplace? | selectStarReplace;
selectStarExclusion: ({selectStarExceptAhead()}? EXCEPT | EXCLUDE) LeftParen
    (identifier | selectStarQualifiedExclusion) (Comma (identifier | selectStarQualifiedExclusion))* RightParen;
selectStarQualifiedExclusion: identifier (Period identifier)+;
selectStarReplace: REPLACE LeftParen selectStarReplacement (Comma selectStarReplacement)* RightParen;
selectStarReplacement: valueExpression AS identifier;
derivedColumn: valueExpression (asClause)?;
asClause: {!qualifyClauseAhead() && !windowClauseAhead() && !fetchClauseAhead() && !dmlResultClauseAhead()
    && !preferringClauseAhead()}?
    (AS ((columnName | projectionQuotedAlias) projectionAliasColumns? | projectionAliasColumns)
    | {!minusSetOperationAhead() && !queryTailKeywordAhead() && !emitClauseAhead() && !clickHousePrewhereAhead()
        && !oracleHierarchyClauseAhead() && !clickHouseArrayJoinAhead()}? (columnName | projectionQuotedAlias) projectionAliasColumns?);
projectionQuotedAlias: StringLiteralContent;
projectionAliasColumns: LeftParen projectionAliasColumn (Comma projectionAliasColumn)* RightParen;
projectionAliasColumn: columnName (dataType typeModifier*)?;
tableExpression:
    ((fromClause streamingWindowClause? clickHousePrewhereClause? whereClause?
      | clickHousePrewhereClause whereClause? | whereClause) oracleHierarchyClause? selectPreferringClause?
    | oracleHierarchyClause selectPreferringClause? | selectPreferringClause)
        (groupByClause havingClause? | havingClause groupByClause?)?
        (qualifyClause windowClause? | windowClause qualifyClause?)?
    | qualifyClause windowClause? | windowClause qualifyClause?;
oracleHierarchyClause: oracleStartWithClause oracleConnectByClause | oracleConnectByClause oracleStartWithClause?;
oracleStartWithClause: {identifierTextAhead("START")}? Identifier WITH valueExpression;
oracleConnectByClause: {identifierTextAhead("CONNECT")}? Identifier BY oracleConnectNoCycle? valueExpression;
oracleConnectNoCycle: {identifierTextAhead("NOCYCLE")}? Identifier;
streamingWindowClause: WINDOW (
      HOPPING LeftParen SIZE streamingWindowDuration Comma ADVANCE BY streamingWindowDuration
    | SESSION LeftParen streamingWindowDuration
    | {identifierTextAhead("TUMBLING")}? Identifier LeftParen SIZE streamingWindowDuration
) (Comma streamingWindowGracePeriod)? RightParen;
streamingWindowGracePeriod: {identifierTextAhead("GRACE")}? Identifier {identifierTextAhead("PERIOD")}? Identifier
    streamingWindowDuration;
streamingWindowDuration: unsignedNumericLiteral (DAY|HOUR|MINUTE|SECOND|{identifierTextAhead(
    "MILLISECOND", "MILLISECONDS", "SECONDS", "MINUTES", "HOURS", "DAYS"
)}? Identifier);
emitChangesClause: EMIT (CHANGES | emitFinalMode);
emitFinalMode: {identifierTextAhead("FINAL")}? Identifier;
queryPrimary: (nonJoinQueryPrimary|joinedTable);
queryTerm: (nonJoinQueryTerm|joinedTable);
queryExpression: fromFirstQuery | (queryPipeline|joinedTable|nonJoinQueryTerm) (unionTerm|exceptTerm)* queryResultTail?;

// Only the complete query gets a tail. A parenthesized operand can contain its own query and tail.
queryResultTail:
    (
        (queryLockClause+ orderByClause? | orderByClause)
            queryFormatClause? queryOptionClause?
            emitChangesClause? limitByClause? queryLockClause* queryRowLimiting?
        | (queryFormatClause queryOptionClause? | queryOptionClause) queryRowLimiting?
        | emitChangesClause limitByClause? queryRowLimiting?
        | limitByClause queryRowLimiting?
        | queryRowLimiting
    ) (
        queryIsolationClause queryLockClause* clickHouseSettingsClause? queryOptimizeClause?
        | queryLockClause+ clickHouseSettingsClause? queryOptimizeClause? queryIsolationClause?
        | clickHouseSettingsClause queryOptimizeClause? queryIsolationClause?
        | queryOptimizeClause queryIsolationClause?
    )?
    | queryIsolationClause (queryLockClause+ orderByClause?)? clickHouseSettingsClause? queryOptimizeClause?
    | clickHouseSettingsClause queryOptimizeClause? queryIsolationClause?
    | queryOptimizeClause queryIsolationClause?;
clickHouseSettingsClause: {clickHouseSettingsAt(1)}? Identifier clickHouseSettingAssignment (Comma clickHouseSettingAssignment)*;
clickHouseSettingAssignment: identifier EqualsOperator (DEFAULT | valueExpression)?;
queryLockClause: {queryLockModeAt(2)}? FOR queryLockMode (OF qualifiedName (Comma qualifiedName)*)?
    ({identifierTextAhead("WAIT")}? Identifier UnsignedInteger)?
    ({identifierTextAhead("NOWAIT")}? Identifier | {identifierTextAhead("SKIP")}? Identifier
        {identifierTextAhead("LOCKED")}? Identifier)?;
queryLockMode: UPDATE | queryShareKeyword | NO KEY UPDATE | KEY queryShareKeyword | READ ONLY | FETCH ONLY;
queryShareKeyword: {identifierTextAhead("SHARE")}? Identifier;
queryIsolationClause: {queryIsolationLevelAt(2)}? WITH Identifier;
queryOptimizeClause: OPTIMIZE FOR UnsignedInteger ROWS;
queryOptionClause: OPTION LeftParen queryOptionHint (Comma queryOptionHint)* RightParen;
queryOptionHint: queryOptionHintWord+
    (EqualsOperator valueExpression
    | LeftParen queryOptionHintParameter (Comma queryOptionHintParameter)* RightParen
    | Dollar UnsignedInteger
    | {queryHintSpaceValueAhead()}? valueExpression)?;
queryOptionHintWord: JOIN | ORDER | UNION | EXCEPT | INTERSECT | TABLE | UNKNOWN | LOOP | anyWord;
queryOptionHintParameter: BatchVariableName UNKNOWN | Dollar UnsignedInteger | valueExpression;
queryFormatClause: {queryOutputFormatAt(2)}? FOR
    ({identifierTextAhead("BROWSE")}? Identifier | queryXmlFormat | queryJsonFormat);
queryXmlFormat: {identifierTextAhead("XML")}? Identifier
    (queryXmlRawOrAuto (Comma (queryXmlCommonOption | queryXmlDataOption | queryXmlSchemaOption | queryXmlElementsOption))*
    | {identifierTextAhead("EXPLICIT")}? Identifier (Comma (queryXmlCommonOption | queryXmlDataOption))*
    | {identifierTextAhead("PATH")}? Identifier queryFormatName? (Comma (queryXmlCommonOption | queryXmlElementsOption))*);
queryXmlRawOrAuto: {identifierTextAhead("RAW")}? Identifier queryFormatName? | {identifierTextAhead("AUTO")}? Identifier;
queryXmlCommonOption: BINARY {identifierTextAhead("BASE64")}? Identifier | TYPE | queryFormatRoot;
queryXmlDataOption: {identifierTextAhead("XMLDATA")}? Identifier;
queryXmlSchemaOption: {identifierTextAhead("XMLSCHEMA")}? Identifier queryFormatName?;
queryXmlElementsOption: {identifierTextAhead("ELEMENTS")}? Identifier ({identifierTextAhead("XSINIL")}? Identifier | ABSENT)?;
queryJsonFormat: {identifierTextAhead("JSON")}? Identifier {identifierTextAhead("AUTO", "PATH")}? Identifier
    (Comma (queryFormatRoot | {identifierTextAhead("INCLUDE_NULL_VALUES", "WITHOUT_ARRAY_WRAPPER")}? Identifier))*;
queryFormatRoot: {identifierTextAhead("ROOT")}? Identifier queryFormatName?;
queryFormatName: LeftParen StringLiteralContent RightParen;
queryRowLimiting:
    limitClause offsetClause? fetchClause?
    | offsetClause (limitClause | fetchClause)?
    | fetchClause;
offsetClause: OFFSET valueExpression (ROW | ROWS)?;

fromFirstQuery: fromClause;
queryPipeline: {queryPipelineAhead()}? (fromFirstQuery | querySpecification | tableValueConstructor | pipeParenthesizedSeed)
    (pipeWhereStage | pipeSelectStage | pipeOrderStage | pipeLimitStage | pipeAliasStage
    | pipeExtendStage | pipeWindowStage | pipeRenameStage | pipeSetStage | pipeDropStage | pipeAggregateStage
    | pipeJoinStage | pipeSetOperationStage | pipeCallStage | pipeSampleStage | pipePivotStage | pipeUnpivotStage)+;
pipeParenthesizedSeed: subquery correlationSpecification?;
pipeWhereStage: PipeArrow WHERE valueExpression;
pipeSelectStage: PipeArrow SELECT (DISTINCT | ALL)? pipeSelectList;
pipeOrderStage: PipeArrow orderByClause;
pipeLimitStage: PipeArrow pipeLimitClause;
pipeLimitClause: LIMIT valueExpression (OFFSET valueExpression)?;
pipeAliasStage: PipeArrow AS correlationName (LeftParen derivedColumnList RightParen)?;
pipeExtendStage: {identifierTextAt(2, "EXTEND")}? PipeArrow Identifier pipeSelectList;
pipeWindowStage: PipeArrow WINDOW pipeSelectList;
pipeRenameStage: PipeArrow RENAME pipeSelectList;
pipeSetStage: PipeArrow SET pipeSetAssignment (Comma pipeSetAssignment)*;
// UPDATE's setClause and columnNameList allow incomplete input for editor recovery.
pipeSetAssignment: pipeColumnName EqualsOperator valueExpression
    | LeftParen pipeColumnList RightParen EqualsOperator pipeSetTupleValue;
pipeSetTupleValue: subquery | LeftParen valueExpression (Comma valueExpression)* RightParen;
pipeDropStage: PipeArrow DROP pipeColumnList;
pipeColumnList: pipeColumnName (Comma pipeColumnName)*;
pipeColumnName: columnName (Period columnName)*;
pipeAggregateStage: {identifierTextAt(2, "AGGREGATE")}? PipeArrow Identifier pipeAggregateList pipeAggregateGroupBy?;
pipeAggregateGroupBy: GROUP (AND ORDER)? BY pipeAggregateList;
pipeAggregateList: pipeAggregateItem (Comma pipeAggregateItem)*;
pipeAggregateItem: pipeSelectItem (orderingSpecification nullOrdering?)?;
pipeJoinStage: PipeArrow join=pipeJoinOperation {pipeJoinHasSource($join.ctx)}?;
pipeJoinOperation: naturalJoinTerm | crossJoinTerm | applyJoinTerm | clickHouseArrayJoinTerm;
pipeSetOperationStage: PipeArrow (UNION | INTERSECT | EXCEPT) (ALL | DISTINCT)? correspondingSpec?
    pipeParenthesizedSeed (Comma pipeParenthesizedSeed)*;
pipeCallStage: PipeArrow CALL (jsonTableSource | xmlTableSource | rowsFromTableFunction | functionCallExpression)
    tableFunctionOrdinality? correlationSpecification?;
pipeSampleStage: {identifierTextAt(2, "TABLESAMPLE")}? PipeArrow Identifier
    {identifierTextAhead("SYSTEM")}? Identifier LeftParen unsignedNumericLiteral PERCENT RightParen;
pipePivotStage: PipeArrow pivotClause;
pipeUnpivotStage: PipeArrow unpivotClause;
// Ordinary selectList also accepts empty items and recovery tokens for the editor.
pipeSelectList: pipeSelectItem (Comma pipeSelectItem)*;
pipeSelectItem: Asterisk selectStarModifiers? | qualifiedSelectStar selectStarModifiers? | derivedColumn;
fetchClause: FETCH (FIRST | NEXT) fetchCount?? PERCENT?
    ((ROW | ROWS) (ONLY | {!queryIsolationLevelAt(2)}? WITH TIES?)?)?;
fetchCount: valueExpression;

// from
fromClause: FROM LATERAL? tableReference (lateralViewClause | Comma fromClauseTerm)*;
fromClauseTerm: LATERAL? outerCommaJoin? tableReference;
outerCommaJoin: OUTER;
lateralViewClause: LATERAL VIEW OUTER? functionCallCore lateralViewAlias? AS lateralViewColumns;
lateralViewAlias: correlationName;
lateralViewColumns: columnName (Comma columnName)*;
nonjoinedTableReference:
    (parenthesizedJoinedTable (correlationSpecification tableSampleClause? tablePivotClause? | tablePivotClause)
    | ((onlyTableReference | (jsonTableSource | xmlTableSource | functionCallExpression | rowsFromTableFunction) tableFunctionOrdinality?
             | derivedTable | unparenthesizedSelectSource | parenthesizedFromGroup | fromValuesConstructor | exasolImportFromItem
             | fileTableSource | multipartTableSource | LeftParen nonjoinedTableReference RightParen)
            correlationSpecification?
      | tableName (PARTITION anyProperty)? tableTemporalBeforeAlias?
            ({!tableTemporalBeforeAliasAhead() && !tableSystemTimeAsOfAhead()}? correlationSpecification)?
            bigQuerySystemTimeAsOf?)
        (clickHouseFinalClause tableSampleClause? | tableSampleClause clickHouseFinalClause?)? tablePivotClause?
    ) tableReferenceHints??;
tablePivotClause: {tablePivotClauseAhead()}? (pivotXmlClause | pivotClause | unpivotClause);
pivotClause: pivotKeyword LeftParen pivotAggregateList pivotForClause IN LeftParen pivotInList RightParen RightParen pivotResultAlias?;
pivotXmlClause: pivotKeyword {identifierTextAhead("XML")}? Identifier LeftParen
    pivotAggregateList pivotForClause IN LeftParen (pivotXmlAny | directSubqueryExpression | pivotInList) RightParen RightParen;
pivotXmlAny: ANY;
unpivotClause: {identifierTextAhead("UNPIVOT")}? Identifier unpivotNullMode? LeftParen
    pivotColumnList pivotForClause IN LeftParen pivotInList RightParen RightParen pivotResultAlias?;
unpivotNullMode: ({identifierTextAhead("INCLUDE")}? Identifier | EXCLUDE) NULLS;
pivotKeyword: {identifierTextAhead("PIVOT")}? Identifier;
pivotAggregateList: pivotAggregateItem (Comma pivotAggregateItem)*;
pivotAggregateItem: functionCallCore pivotItemAlias?;
pivotForClause: FOR pivotColumnList;
pivotColumnList: qualifiedName | LeftParen qualifiedName (Comma qualifiedName)* RightParen;
pivotInList: pivotInItem (Comma pivotInItem)*;
pivotInItem: (pivotValueTuple | valueExpression) pivotItemAlias?;
pivotValueTuple: LeftParen valueExpression (Comma valueExpression)+ RightParen;
pivotItemAlias: {_input.LA(1) != FOR}? AS? (identifier | StringLiteralContent);
pivotResultAlias: correlationSpecification;
rowsFromTableFunction: ROWS FROM LeftParen functionCallCore (Comma functionCallCore)* RightParen;
tableFunctionOrdinality: WITH (OFFSET | {identifierTextAhead("ORDINALITY")}? Identifier);
tableColumnOrdinality: FOR {identifierTextAhead("ORDINALITY")}? Identifier;

// Keep these names contextual: a differently shaped call can still use the ordinary function grammar.
jsonTableSource: {identifierTextAhead("JSON_TABLE")}? Identifier LeftParen
    valueExpression jsonTableFormat? (Comma jsonTableNamedPath)? jsonTablePassingClause?
    jsonTableOnError? jsonTableParsingType? jsonTableOnEmpty? jsonTableColumns jsonTablePlan? jsonTableOnError? RightParen;
jsonTableNamedPath: valueExpression (AS identifier)?;
jsonTableFormat: FORMAT {identifierTextAhead("JSON")}? Identifier;
jsonTablePassingClause: PASSING jsonTablePassingArgument (Comma jsonTablePassingArgument)*;
jsonTablePassingArgument: valueExpression AS identifier;
jsonTableOnError: jsonTableResponse ON ERROR;
jsonTableOnEmpty: jsonTableResponse ON EMPTY;
jsonTableResponse: ERROR | EMPTY | TRUE | FALSE | NULL;
jsonTableParsingType: TYPE LeftParen {identifierTextAhead("LAX", "STRICT")}? Identifier RightParen;
jsonTableColumns: {identifierTextAhead("COLUMNS")}? Identifier LeftParen
    (jsonTableColumnDefinition (Comma jsonTableColumnDefinition)*)? RightParen;
jsonTableColumnDefinition:
      jsonTableNestedColumn
    | {!identifierTextAhead("NESTED")}? columnName (tableColumnOrdinality | jsonTableValueColumnOptions);
jsonTableNestedColumn: {identifierTextAhead("NESTED")}? Identifier
    ({identifierTextAhead("PATH")}? Identifier)? jsonTableNamedPath jsonTableColumns;
jsonTableValueColumnOptions: jsonTableColumnDataType? jsonTableColumnFormat? jsonTableScalars? EXISTS?
    jsonTableWrapper? tableColumnPath? jsonTableWrapper? jsonTableQuotes?
    jsonTableColumnOnEmpty? jsonTableColumnOnError? jsonTableColumnOnEmpty?;
// These option introducers can also be identifiers, but may not stand in for the omitted type.
jsonTableColumnDataType: {!identifierTextAhead("ALLOW", "DISALLOW", "OMIT", "PATH")
    && _input.LA(1) != FORMAT && _input.LA(1) != WITHOUT && _input.LA(1) != KEEP
    && _input.LA(1) != ERROR && _input.LA(1) != EMPTY && _input.LA(1) != TYPE && _input.LA(1) != FOR}? dataType;
jsonTableColumnFormat: jsonTableFormat jsonTableEncoding?;
jsonTableEncoding: {identifierTextAhead("ENCODING")}? Identifier {identifierTextAhead("UTF8", "UTF16", "UTF32")}? Identifier;
jsonTableScalars: {identifierTextAhead("ALLOW", "DISALLOW")}? Identifier {identifierTextAhead("SCALARS")}? Identifier;
jsonTableWrapper: (WITHOUT | WITH ({identifierTextAhead("CONDITIONAL", "UNCONDITIONAL")}? Identifier)?)
    ARRAY? {identifierTextAhead("WRAPPER")}? Identifier;
jsonTableQuotes: (KEEP | {identifierTextAhead("OMIT")}? Identifier) {identifierTextAhead("QUOTES")}? Identifier
    (ON {identifierTextAhead("SCALAR")}? Identifier {identifierTextAhead("STRING")}? Identifier)?;
jsonTableColumnOnEmpty: (jsonTableColumnResponse | DEFAULT valueExpression) ON EMPTY;
jsonTableColumnOnError: jsonTableColumnResponse ON ERROR;
jsonTableColumnResponse: ERROR | NULL | TRUE | FALSE | EMPTY (ARRAY | OBJECT)?;
jsonTablePlan: PLAN DEFAULT? LeftParen jsonTablePlanExpression RightParen;
jsonTablePlanExpression: jsonTablePlanTerm ((Comma | INNER | OUTER | CROSS | UNION) jsonTablePlanTerm)*;
jsonTablePlanTerm: LeftParen jsonTablePlanExpression RightParen | valueExpression;

xmlTableSource: {identifierTextAhead("XMLTABLE")}? Identifier LeftParen
    valueExpression xmlTablePassingClause? xmlTableColumns? RightParen;
xmlTablePassingClause: PASSING xmlTablePassingArgument (Comma xmlTablePassingArgument)*;
xmlTablePassingArgument: valueExpression (AS identifier)?;
xmlTableColumns: {identifierTextAhead("COLUMNS")}? Identifier xmlTableColumnDefinition (Comma xmlTableColumnDefinition)*;
xmlTableColumnDefinition: columnName (tableColumnOrdinality | dataType tableColumnPath? xmlTableColumnDefault?);
tableColumnPath: {identifierTextAhead("PATH")}? Identifier valueExpression;
xmlTableColumnDefault: DEFAULT valueExpression;

clickHouseFinalClause: {clickHouseFinalAhead()}? Identifier;
tableTemporalBeforeAlias: {tableTemporalBeforeAliasAhead()}?
    (snowflakeTimeTravelStart | snowflakeTimeTravelChanges | databricksVersionAsOf);
snowflakeTimeTravelStart: snowflakeTimeTravelAt | snowflakeTimeTravelBefore;
snowflakeTimeTravelAt: AT LeftParen
    (snowflakeTemporalSelector | {identifierTextAhead("STREAM")}? Identifier NamedArgumentArrow StringLiteralContent) RightParen;
snowflakeTimeTravelBefore: BEFORE LeftParen snowflakeStatementSelector RightParen;
snowflakeTimeTravelChanges: CHANGES LeftParen {identifierTextAhead("INFORMATION")}? Identifier NamedArgumentArrow
    (DEFAULT | {identifierTextAhead("APPEND_ONLY")}? Identifier) RightParen snowflakeTimeTravelStart snowflakeTimeTravelEnd?;
snowflakeTimeTravelEnd: {snowflakeTemporalArgumentAhead()}? END LeftParen snowflakeTemporalSelector RightParen;
snowflakeTemporalSelector:
      (TIMESTAMP | OFFSET) NamedArgumentArrow (valueExpression | snowflakeTemporalVariable)
    | snowflakeStatementSelector;
snowflakeStatementSelector: {identifierTextAhead("STATEMENT")}? Identifier NamedArgumentArrow
    (StringLiteralContent | Identifier | DelimitedIdentifier | Quotted | snowflakeTemporalVariable);
snowflakeTemporalVariable: {_input.LT(1).getStopIndex() + 1 == _input.LT(2).getStartIndex()}? Dollar bareIdentifier;
databricksVersionAsOf: Identifier AS OF (UnsignedInteger | StringLiteralContent);
bigQuerySystemTimeAsOf: {tableSystemTimeAsOfAhead()}? FOR Identifier AS OF valueExpression;
tableSampleClause: {tableSampleClauseAhead()}? tableSampleKind
    (LeftParen unsignedNumericLiteral tableSampleUnit? RightParen tableSampleRepeatable? tableSampleSeed?
    | unsignedNumericLiteral tableSampleOffset?);
tableSampleKind:
      {identifierTextAhead("SAMPLE")}? Identifier BLOCK?
    | {identifierTextAhead("TABLESAMPLE")}? Identifier tableSampleMethod
    | USING {identifierTextAhead("SAMPLE")}? Identifier tableSampleMethod;
tableSampleMethod: {identifierTextAhead("SYSTEM", "BERNOULLI")}? Identifier;
tableSampleUnit: Percent | PERCENT | ROWS;
tableSampleRepeatable: REPEATABLE LeftParen unsignedNumericLiteral RightParen;
tableSampleSeed: {identifierTextAhead("SEED")}? Identifier LeftParen unsignedNumericLiteral RightParen;
tableSampleOffset: OFFSET unsignedNumericLiteral;
fileTableSource: StringLiteralContent;
multipartTableSource: identifier (Period identifier)* multipartTableSeparator identifier ((Period | multipartTableSeparator) identifier)*;
multipartTableSeparator: DoublePeriod Period? | Colon;
unparenthesizedSelectSource: {unparenthesizedSelectSourceSupported}? querySpecification;
fromValuesConstructor: VALUES (fromValuesRow (Comma fromValuesRow)* | fromScalarValuesRow (Comma fromScalarValuesRow)*)
    | {singularValuesSourceAhead()}? VALUE fromScalarValuesRow (Comma fromScalarValuesRow)*;
fromValuesRow: LeftParen rowValueConstructorList RightParen;
fromScalarValuesRow: {_input.LA(1) != LeftParen}? valueExpression;
onlyTableReference: ONLY (tableName | LeftParen tableName RightParen);
// A SELECT after the opening parenthesis belongs to a derived table, not a joined-table recovery path.
parenthesizedJoinedTable: {_input.LA(2) != SELECT}? LeftParen joinedTable RightParen;
parenthesizedFromGroup: {_input.LA(2) != SELECT}? LeftParen groupedFromTerm (Comma groupedFromTerm)+ RightParen;
groupedFromTerm: LATERAL? (nonjoinedTableReference | joinedTable);
tableReference: (nonjoinedTableReference|joinedTable)|anyUnexpected??;
tableReferenceHints:
       mysqlIndexHint+
     | sqlServerTableHints
     | {!qualifyClauseAhead() && !windowClauseAhead()
        && !emitClauseAhead() && !fetchClauseAhead() && !dmlResultClauseAhead() && !insertConflictAhead() && !forPortionAhead()
          && !minusSetOperationAhead() && !queryTailKeywordAhead() && !tableSampleClauseAhead()
            && !clickHouseSelectBoundaryAhead() && !oracleHierarchyClauseAhead()
             && !joinModifierAhead() && !streamingJoinWindowAhead() && !tablePivotClauseAhead()}? (tableHintKeywords|recoveryPropertyName)
         ({!queryTailKeywordAhead() && !preferringClauseAhead() && !clickHouseSelectBoundaryAhead()}? (tableHintKeywords|anyWord))* anyProperty;
mysqlIndexHint: {mysqlIndexHintAt(1)}? (USE | IGNORE | Identifier) (INDEX | KEY)
    mysqlIndexHintScope? LeftParen mysqlIndexHintName (Comma mysqlIndexHintName)* RightParen;
mysqlIndexHintScope: FOR (JOIN | ORDER BY | GROUP BY);
mysqlIndexHintName: identifier | PRIMARY;
sqlServerTableHints: WITH LeftParen sqlServerTableHint (Comma sqlServerTableHint)* RightParen;
sqlServerTableHint: INDEX LeftParen identifier (Comma identifier)* RightParen
    | {identifierTextAhead("NOLOCK")}? Identifier;
joinedTable: (nonjoinedTableReference | {_input.LA(2) != SELECT}? LeftParen joinedTable RightParen)
    (naturalJoinTerm|crossJoinTerm|applyJoinTerm|clickHouseArrayJoinTerm)+;
correlationSpecification: {validCorrelationNameFollows() && !mysqlIndexHintAt(1) && !preferringAfterTableAhead()
    && !tableSampleClauseAhead() && !clickHouseFinalAhead() && !clickHousePrewhereAhead() && !oracleHierarchyClauseAhead()
    && (_input.LA(1) == AS || (!joinModifierAhead() && !streamingJoinWindowAhead() && !tablePivotClauseAhead()))}?
    (AS? correlationName (typedCorrelationColumns | LeftParen derivedColumnList RightParen)?
    | AS (typedCorrelationColumns | LeftParen derivedColumnList RightParen));
derivedColumnList: columnNameList;
typedCorrelationColumns: LeftParen (columnName Comma)* typedCorrelationColumn
    (Comma (typedCorrelationColumn | columnName))* RightParen;
typedCorrelationColumn: columnName dataType typeModifier*;
derivedTable: tableSubquery;
tableSubquery: subquery;

//joins
crossJoinTerm: CROSS JOIN LATERAL? tableReference;
applyJoinTerm: (CROSS | OUTER) {identifierTextAhead("APPLY")}? Identifier tableReference;
naturalJoinTerm: (asOfJoinModifier? clickHouseGlobalJoin? clickHouseJoinStrictness? NATURAL? joinType?
    (sqlServerJoinHint JOIN | JOIN dorisJoinHint?) joinFetchModifier? LATERAL?
    | STRAIGHT_JOIN) tableReference
    (streamingJoinWindow {_input.LA(1) == ON}? joinSpecification | joinSpecification clickHouseFinalClause? | anyUnexpected??)?;
asOfJoinModifier: {identifierTextAhead("ASOF")}? Identifier;
clickHouseGlobalJoin: {clickHouseGlobalJoinAhead()}? GLOBAL;
clickHouseJoinStrictness: {clickHouseSelectModifiersSupported}? (ANY | ALL);
clickHouseArrayJoinTerm: {clickHouseArrayJoinAhead()}? (LEFT | INNER)? ARRAY JOIN derivedColumn (Comma derivedColumn)*;
// A simple name following FETCH could instead be an alias of a table named FETCH.
joinFetchModifier: {_input.LA(3) == Period || _input.LA(2) == LeftParen}? FETCH;
sqlServerJoinHint: LOOP | MERGE | {identifierTextAhead("HASH", "REMOTE")}? Identifier;
dorisJoinHint: LeftBracket {identifierTextAhead("SHUFFLE", "BROADCAST")}? Identifier RightBracket;
streamingJoinWindow: WITHIN
    (LeftParen streamingWindowDuration (Comma streamingWindowDuration)? RightParen | streamingWindowDuration)
    streamingWindowGracePeriod?;
joinType: (INNER|semiJoinType|outerJoinType (OUTER | clickHouseJoinStrictness)?|OUTER|UNION);
semiJoinType: LEFT {identifierTextAhead("SEMI")}? Identifier;
outerJoinType: (LEFT|RIGHT|FULL);
joinSpecification: (joinCondition additionalJoinCondition* | namedColumnsJoin);
joinCondition: {!insertConflictAhead()}? ON searchCondition?;
additionalJoinCondition: joinCondition;
namedColumnsJoin: USING LeftParen joinColumnList RightParen;
joinColumnList: columnNameList;

// conditions
clickHousePrewhereClause: {clickHousePrewhereAhead()}? Identifier searchCondition;
whereClause: WHERE searchCondition?;
selectPreferringClause: preferringClause preferencePartitionBy?;
preferringClause: {preferringClauseAhead()}? PREFERRING preferenceTerm;
preferenceTerm: preferencePlus;
preferencePlus: preferencePriorTo ({identifierTextAhead("PLUS")}? Identifier preferencePriorTo)*;
preferencePriorTo: preferencePrimary (PRIOR TO preferencePrimary)*;
preferencePrimary: preferenceDirected | preferenceInverse | preferenceGroup | preferenceCondition;
preferenceDirected: {identifierTextAhead("HIGH", "LOW")}? Identifier valueExpression;
preferenceInverse: {identifierTextAhead("INVERSE")}? Identifier LeftParen preferenceTerm RightParen;
preferenceGroup: LeftParen preferenceTerm RightParen;
preferenceCondition: valueExpression;
preferencePartitionBy: PARTITION BY (LeftParen preferencePartitionKeys RightParen | preferencePartitionKeys);
preferencePartitionKeys: valueExpression (Comma valueExpression)*;
groupByClause: GROUP BY (groupByAll | DISTINCT? groupingElementList groupByRollupSuffix?)?;
groupByRollupSuffix: WITH ROLLUP;
groupByAll: ALL;
groupingElementList: groupingElement (Comma groupingElement)*;
groupingElement: groupingSets | rollup | cube | groupingSet | groupingColumnReference;
groupingSets: GROUPING SETS LeftParen groupingElementList RightParen;
rollup: ROLLUP LeftParen groupingElementList RightParen;
cube: CUBE LeftParen groupingElementList RightParen;
groupingSet: LeftParen RightParen;
groupingColumnReference: (columnIndex | valueExpression) groupingSortDirection?;
groupingSortDirection: ASC | DESC;
havingClause: HAVING searchCondition?;
qualifyClause: QUALIFY searchCondition;
tableValueConstructor: VALUES (rowValueConstructor (Comma rowValueConstructor)*);
explicitTable: TABLE tableName?;
correspondingSpec:
      ({identifierTextAhead("STRICT")}? Identifier)? CORRESPONDING (ALL | DISTINCT)?
        (BY (ALL | DISTINCT)? LeftParen correspondingColumnList RightParen)?
    | BY NAME ({identifierTextAhead("MATCHING")}? Identifier LeftParen correspondingColumnList RightParen)?;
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
tableConstraintDefinition[boolean allowInformixSyntax]:
      {$allowInformixSyntax && informixConstraintDefinitionAhead()}? CONSTRAINT tableConstraint constraintNameDefinition?
    | constraintNameDefinition? tableConstraint
        (constraintCheckTime tableConstraintDeferrability? | tableConstraintDeferrability constraintCheckTime?)?
        (oracleConstraintState | tableConstraintNotValid)?;
tableConstraintDeferrability: NOT? DEFERRABLE;
tableConstraintNotValid: NOT {identifierTextAhead("VALID")}? Identifier;
oracleConstraintState: oracleConstraintEnablement oracleConstraintValidation? | oracleConstraintValidation;
oracleConstraintEnablement: {identifierTextAhead("ENABLE", "DISABLE")}? Identifier;
oracleConstraintValidation: {identifierTextAhead("VALIDATE", "NOVALIDATE")}? Identifier;
tableConstraint: (uniqueConstraintDefinition|referentialConstraintDefinition|checkConstraintDefinition|exclusionConstraintDefinition
    |mysqlInlineIndexDefinition);
exclusionConstraintDefinition: EXCLUDE createIndexMethod?
    (LeftParen exclusionConstraintElement (Comma exclusionConstraintElement)* RightParen uniqueConstraintIndexOptions?
        exclusionConstraintPredicate?
    | uniqueConstraintIndexOptions? exclusionConstraintPredicate);
exclusionConstraintElement: createIndexKey WITH exclusionConstraintOperator;
exclusionConstraintOperator: EqualsOperator | NotEqualsOperator | LessThanOperator | GreaterThanOperator
    | LessThanOrEqualsOperator | GreaterThanOrEqualsOperator | DoubleAmpersand | PostgreSQLContainmentOperator
    | {_input.LT(1).getStopIndex() + 1 == _input.LT(2).getStartIndex()}? (At GreaterThanOperator | LessThanOperator At);
exclusionConstraintPredicate: WHERE LeftParen valueExpression RightParen;
uniqueConstraintDefinition: (UNIQUE uniqueConstraintNulls? | PRIMARY KEY) createIndexClustering? LeftParen uniqueColumnList RightParen
    uniqueConstraintIndexOptions?;
mysqlInlineIndexDefinition: mysqlInlineIndexKind identifier? createIndexMethod?
    LeftParen mysqlInlineIndexKey (Comma mysqlInlineIndexKey)* RightParen createIndexMethod? mysqlInlineIndexOption*;
mysqlInlineIndexKind: (UNIQUE | {identifierTextAhead("FULLTEXT", "SPATIAL")}? Identifier)? (KEY | INDEX);
mysqlInlineIndexKey: (columnName mysqlIndexPrefixLength? | LeftParen valueExpression RightParen) orderingSpecification?;
mysqlIndexPrefixLength: LeftParen UnsignedInteger RightParen;
mysqlInlineIndexOption: {identifierTextAhead("COMMENT")}? Identifier StringLiteralContent
    | {identifierTextAhead("KEY_BLOCK_SIZE")}? Identifier EqualsOperator? UnsignedInteger;
uniqueConstraintNulls: NULLS NOT? DISTINCT;
uniqueConstraintIndexOptions:
      createIndexIncludeClause createIndexStorageClause? constraintIndexTablespace?
    | createIndexStorageClause constraintIndexTablespace?
    | constraintIndexTablespace;
constraintIndexTablespace: USING INDEX createIndexTablespaceClause;
uniqueColumnList: (uniqueConstraintKey | anyUnexpected??) (Comma (uniqueConstraintKey | anyUnexpected??))* Comma*;
uniqueConstraintKey: columnName orderingSpecification?;
referentialConstraintDefinition: FOREIGN KEY foreignKeyIndexName? LeftParen referencingColumns RightParen referencesSpecification;
foreignKeyIndexName: identifier;
referencingColumns: referenceColumnList;

// order by
orderByClause: ORDER ({identifierTextAhead("SIBLINGS")}? Identifier)? BY sortSpecificationList clickHouseInterpolateClause?;
limitClause: LIMIT (ALL | valueExpression) (OFFSET valueExpression)? (Comma valueExpression)?;
limitByClause: {this.limitBySupported}? LIMIT valueExpression ((OFFSET|Comma) valueExpression)? BY limitByKeys;
limitByKeys: valueExpression (Comma valueExpression)*;
sortSpecificationList: sortSpecification (Comma sortSpecification)*
    ({!fetchClauseAhead() && !emitClauseAhead() && !dmlResultClauseAhead() && !minusSetOperationAhead()
        && !queryTailKeywordAhead() && !preferringClauseAhead() && !clickHouseInterpolateAhead()}?
        recoveryPropertyName (anyWordsWithProperty | anyProperty)?)??;
sortSpecification: sortKey sortLiteralCollation? orderingSpecification? nullOrdering? clickHouseWithFill? sortRollupSuffix?;
sortLiteralCollation: COLLATE StringLiteralContent;
sortRollupSuffix: WITH ROLLUP;
clickHouseWithFill: {identifierTextAt(2, "FILL")}? WITH Identifier
    clickHouseFillFrom? clickHouseFillTo? clickHouseFillStep? clickHouseFillStaleness?;
clickHouseFillFrom: FROM valueExpression;
clickHouseFillTo: TO valueExpression;
clickHouseFillStep: {identifierTextAhead("STEP")}? Identifier valueExpression;
clickHouseFillStaleness: {identifierTextAhead("STALENESS")}? Identifier valueExpression;
clickHouseInterpolateClause: {clickHouseInterpolateAhead()}? Identifier
    (LeftParen (clickHouseInterpolateItem (Comma clickHouseInterpolateItem)*)? RightParen)?;
clickHouseInterpolateItem: columnReference (AS valueExpression)?;
sortKey: columnIndex | valueExpression;
columnIndex: UnsignedInteger;
orderingSpecification: (ASC|DESC);
nullOrdering: NULLS (FIRST|LAST);

// schema definition
sqlSchemaStatement: schemaDefinition|
    createCatalogDatabaseStatement|alterContainerStatement|dropCatalogDatabaseStatement|
    createTypeStatement|alterTypeStatement|createDomainStatement|alterDomainStatement|extensionDdlStatement|replicationDdlStatement|
    mysqlEventStatement|
    createNamedObjectStatement|createTriggerStatement|createTableStatement|createViewStatement|createIndexStatement|createPolicyStatement|
    createGroupStatement|createUserStatement|alterRoleStatement|alterTableStatement|alterTriggerStatement|alterViewStatement|
    dropSchemaStatement|dropTableStatement|dropViewStatement|dropProcedureStatement|dropTriggerStatement|dropIndexStatement|dropCharacterSetStatement|
    alterNamedObjectStatement|dropNamedObjectStatement|renameNamedObjectStatement;
schemaDefinition: CREATE (OR REPLACE)? SCHEMA (IF NOT EXISTS)? schemaNameClause schemaCharacterSetSpecification?
    mysqlDatabaseOption* schemaPathClause? schemaElement*;
schemaNameClause: AUTHORIZATION schemaAuthorizationIdentifier
    | schemaName mysqlDatabaseOption* AUTHORIZATION schemaAuthorizationIdentifier
    | schemaName;
schemaAuthorizationIdentifier: authorizationIdentifier;
authorizationIdentifier: identifier;
schemaCharacterSetSpecification: DEFAULT CHARACTER SET characterSetSpecification;
schemaPathClause: {identifierTextAhead("PATH")}? Identifier identifier (Comma identifier)*;
mysqlDatabaseOption: DEFAULT? mysqlDatabaseOptionKind EqualsOperator? (identifier | characterStringLiteral);
mysqlDatabaseOptionKind: CHARACTER SET | COLLATE | {identifierTextAhead("ENCRYPTION")}? Identifier;
schemaElement: createTableStatement|createViewStatement;

// Check the terminator before sqlQuery's trailing-word recovery can accept an extra token.
sqlAccessControlStatement: (accessGrantStatement[false] | accessRevokeStatement[false] | alterDefaultPrivilegesStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
// ON selects the object-privilege branch. Without ON, the subject is a list of roles.
accessGrantStatement[boolean defaults]: {identifierTextAhead("GRANT")}? Identifier
    (accessObjectPrivileges[$defaults] TO accessGranteeList accessGrantOption?
    | accessRoleList TO accessGranteeList accessRoleGrantOption?)
    ({!$defaults}? accessGrantor)?;
accessRevokeStatement[boolean defaults]: {identifierTextAhead("REVOKE")}? Identifier
    (accessRevokeGrantOption? accessObjectPrivileges[$defaults] FROM accessGranteeList
    | accessRevokeRoleOption? accessRoleList FROM accessGranteeList)
    ({!$defaults}? accessGrantor)? accessRevokeBehavior?;

accessObjectPrivileges[boolean defaults]: accessPrivilegeList ON
    ({$defaults}? accessDefaultTarget | {!$defaults}? accessPrivilegeTarget);
accessPrivilegeList: accessPrivilege (Comma accessPrivilege)*;
accessPrivilege: accessPrivilegeKind accessPrivilegeColumns?;
accessPrivilegeKind:
      ALL accessPrivilegesKeyword?
    | ALTER ({identifierTextAhead("SYSTEM")}? Identifier)?
    | SELECT | INSERT | UPDATE | DELETE | TRUNCATE | REFERENCES | TRIGGER | CREATE | TEMPORARY | TEMP | EXECUTE | SET | DROP
    | {identifierTextAhead("MAINTAIN", "USAGE", "CONNECT")}? Identifier;
accessPrivilegesKeyword: {identifierTextAhead("PRIVILEGES")}? Identifier;
accessPrivilegeColumns: LeftParen accessName (Comma accessName)* RightParen;

accessPrivilegeTarget: accessAllInSchemaTarget | accessRoutineTarget | accessLargeObjectTarget | accessNamedTarget;
accessAllInSchemaTarget: ALL accessAllInSchemaKind IN SCHEMA accessObjectName (Comma accessObjectName)*;
accessAllInSchemaKind: {identifierTextAhead("TABLES", "SEQUENCES", "FUNCTIONS", "PROCEDURES", "ROUTINES")}? Identifier;
accessRoutineTarget: accessRoutineKind accessRoutineReference (Comma accessRoutineReference)*;
accessRoutineKind: FUNCTION | PROCEDURE | {identifierTextAhead("ROUTINE")}? Identifier;
accessLargeObjectTarget: LARGE OBJECT UnsignedInteger (Comma UnsignedInteger)*;
accessNamedTarget: accessNamedTargetKind? accessObjectName (Comma accessObjectName)*;
accessNamedTargetKind:
      TABLE | SEQUENCE | DATABASE | LANGUAGE | SCHEMA | TYPE
    | FOREIGN ({identifierTextAhead("DATA")}? Identifier {identifierTextAhead("WRAPPER")}? Identifier
        | {identifierTextAhead("SERVER")}? Identifier)
    | {identifierTextAhead("DOMAIN", "PARAMETER", "TABLESPACE")}? Identifier;
accessObjectName: accessName ((Period | DoublePeriod Period? | Colon) (accessName | FROM | SELECT))*;
accessName: identifier | FUNCTION | PROCEDURE | SET | TEMP;

accessRoutineReference: accessName (Period (accessName | FROM | SELECT))* accessRoutineSignature?;
accessRoutineSignature: LeftParen (accessRoutineArgument (Comma accessRoutineArgument)*)? RightParen;
accessRoutineArgument: accessRoutineArgumentMode? (accessRoutineArgumentType | accessRoutineArgumentName accessRoutineArgumentType);
accessRoutineArgumentMode: IN | {identifierTextAhead("OUT", "INOUT", "VARIADIC")}? Identifier;
accessRoutineArgumentName: {_input.LA(1) != IN && !identifierTextAhead("OUT", "INOUT", "VARIADIC")}? identifier;
accessRoutineArgumentType: {_input.LA(1) != IN && !identifierTextAhead("OUT", "INOUT", "VARIADIC")}? routineReferenceDataType;
routineReferenceDataType: (
        (TIME | TIMESTAMP) typedLiteralPrecision? (timeZoneQualifier TIME ZONE)?
        | INTERVAL intervalQualifier
        | largeObjectTypeName largeObjectLength?
        | (DOUBLE PRECISION | (NATIONAL? (CHARACTER | CHAR | NCHAR) | BIT | BINARY) VARYING? | qualifiedTypedLiteralName)
            accessRoutineTypeParameters?
    ) accessRoutineArrayDimension* (CHARACTER SET qualifiedTypedLiteralName)?;
accessRoutineTypeParameters: LeftParen accessRoutineTypeParameter (Comma accessRoutineTypeParameter)* RightParen;
accessRoutineTypeParameter: UnsignedInteger (CHAR | {identifierTextAhead("BYTE")}? Identifier)? | StringLiteralContent | identifier;
accessRoutineArrayDimension: LeftBracket UnsignedInteger? RightBracket;

accessRoleList: accessName (Comma accessName)*;
accessGranteeList: accessGrantee (Comma accessGrantee)*;
accessGrantee: GROUP? accessName;
accessGrantOption: WITH {identifierTextAhead("GRANT")}? Identifier OPTION;
accessRoleGrantOption: WITH accessRoleOptionKind (OPTION | TRUE | FALSE);
accessRevokeGrantOption: {identifierTextAhead("GRANT")}? Identifier OPTION FOR;
accessRevokeRoleOption: accessRoleOptionKind OPTION FOR;
accessRoleOptionKind: SET | {identifierTextAhead("ADMIN", "INHERIT")}? Identifier;
accessGrantor: {identifierTextAhead("GRANTED")}? Identifier BY accessName;
accessRevokeBehavior: CASCADE | RESTRICT;

// Like JSqlParser, the default action also accepts a role list without ON.
alterDefaultPrivilegesStatement: ALTER DEFAULT accessPrivilegesKeyword accessDefaultRoleClause? accessDefaultSchemaClause?
    (accessGrantStatement[true] | accessRevokeStatement[true]);
accessDefaultRoleClause: FOR (ROLE | USER) accessRoleList;
accessDefaultSchemaClause: IN SCHEMA accessRoleList;
accessDefaultTarget: {identifierTextAhead("TABLES", "SEQUENCES", "FUNCTIONS", "ROUTINES", "TYPES", "SCHEMAS")}? Identifier
    | LARGE {identifierTextAhead("OBJECTS")}? Identifier;

createGroupStatement: CREATE GROUP identifier createRoleOptions?
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createUserStatement: CREATE USER (IF NOT EXISTS)? createUserSpec (Comma createUserSpec)*;
createUserSpec: mysqlAccountNamePart mysqlAccountHost? (mysqlUserAuthentication | createRoleOptions)*;
mysqlAccountNamePart: identifier | StringLiteralContent;
mysqlAccountHost: At mysqlAccountNamePart | BatchVariableName;
mysqlUserAuthentication: {identifierTextAhead("IDENTIFIED")}? Identifier
    (BY mysqlPasswordClause? | WITH identifier? (BY mysqlPasswordClause? | AS StringLiteralContent?)?)?;
mysqlPasswordClause: StringLiteralContent
    | {identifierTextAhead("RANDOM")}? Identifier {identifierTextAhead("PASSWORD")}? Identifier;
createRoleOptions: WITH? (roleAttribute | createRoleMembershipOption | createRoleSysidOption | roleCommentOption)+;
createRoleMembershipOption: (IN (ROLE | GROUP) | ROLE | USER | {identifierTextAhead("ADMIN")}? Identifier) accessRoleList;
createRoleSysidOption: {identifierTextAhead("SYSID")}? Identifier UnsignedInteger;
roleCommentOption: {identifierTextAhead("COMMENT")}? Identifier EqualsOperator StringLiteralContent;

roleAttribute: roleFlagOption | roleConnectionLimitOption | rolePasswordOption | roleValidUntilOption;
roleFlagOption: {identifierTextAhead("SUPERUSER", "NOSUPERUSER", "CREATEDB", "NOCREATEDB", "CREATEROLE", "NOCREATEROLE",
    "INHERIT", "NOINHERIT", "LOGIN", "NOLOGIN", "REPLICATION", "NOREPLICATION", "BYPASSRLS", "NOBYPASSRLS")}? Identifier;
roleConnectionLimitOption: {identifierTextAhead("CONNECTION")}? Identifier LIMIT sign? UnsignedInteger;
rolePasswordOption: ({identifierTextAhead("ENCRYPTED")}? Identifier)?
    {identifierTextAhead("PASSWORD")}? Identifier (StringLiteralContent | NULL);
roleValidUntilOption: {identifierTextAhead("VALID")}? Identifier UNTIL StringLiteralContent;

alterRoleStatement: ALTER (
      (ROLE | USER) (alterRoleTarget (alterRoleOptions | roleRenameAction | alterRoleConfiguration)
          | ALL alterRoleConfiguration)
    | GROUP identifier (roleRenameAction | roleGroupMembershipAction)
) {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
alterRoleTarget: roleSessionTarget | identifier;
roleSessionTarget: CURRENT_USER | SESSION_USER | {identifierTextAhead("CURRENT_ROLE")}? Identifier;
alterRoleOptions: WITH? roleAttribute+;
roleRenameAction: RENAME TO identifier;
roleGroupMembershipAction: (ADD | DROP) USER accessRoleList;
alterRoleConfiguration: roleDatabaseClause? (roleSetAction | roleResetAction);
roleDatabaseClause: IN DATABASE identifier;
roleSetAction: SET setScopedSettingTarget
    (FROM CURRENT | (TO | EqualsOperator) (DEFAULT | roleSettingValue (Comma roleSettingValue)*));
roleSettingValue: ON | sign? valueExpressionPrimary;
roleResetAction: RESET (ALL | setScopedSettingTarget);

createTypeStatement: CREATE TYPE typeDdlName (AS typeDefinition)?;
typeDefinition: enumTypeDefinition | compositeTypeDefinition | rangeTypeDefinition;
enumTypeDefinition: {identifierTextAhead("ENUM")}? Identifier LeftParen
    (StringLiteralContent (Comma StringLiteralContent)*)? RightParen;
compositeTypeDefinition: LeftParen (typeAttributeDefinition (Comma typeAttributeDefinition)*)? RightParen;
typeAttributeDefinition: identifier typeDdlDataType typeDdlCollation?;
// Options may appear in any order, but there must be a SUBTYPE.
rangeTypeDefinition: RANGE LeftParen (rangeTypeNamedOption Comma)* rangeTypeSubtypeOption
    (Comma (rangeTypeNamedOption | rangeTypeSubtypeOption))* RightParen;
rangeTypeSubtypeOption: {identifierTextAhead("SUBTYPE")}? Identifier EqualsOperator typeDdlDataType;
rangeTypeNamedOption: {identifierTextAhead("SUBTYPE_OPCLASS", "COLLATION", "CANONICAL", "SUBTYPE_DIFF", "MULTIRANGE_TYPE_NAME")}?
    Identifier EqualsOperator typeDdlName;

alterTypeStatement: ALTER TYPE typeDdlName alterTypeAction;
alterTypeAction: typeAddValueAction | typeRenameValueAction | typeRenameAttributeAction | typeAttributeChangeList
    | typeDdlRenameAction | typeDdlSetSchemaAction | typeDdlOwnerAction;
typeAddValueAction: ADD VALUE (IF NOT EXISTS)? StringLiteralContent typeEnumValuePosition?;
typeEnumValuePosition: (BEFORE | AFTER) StringLiteralContent;
typeRenameValueAction: RENAME VALUE StringLiteralContent TO StringLiteralContent;
typeRenameAttributeAction: RENAME typeAttributeKeyword identifier TO identifier dropBehaviour?;
typeAttributeChangeList: typeAttributeChange (Comma typeAttributeChange)*;
typeAttributeChange: (typeAddAttributeAction | typeDropAttributeAction | typeAlterAttributeAction) dropBehaviour?;
typeAddAttributeAction: ADD typeAttributeKeyword typeAttributeDefinition;
typeDropAttributeAction: DROP typeAttributeKeyword ifExistsSpec? identifier;
typeAlterAttributeAction: ALTER typeAttributeKeyword identifier (SET {identifierTextAhead("DATA")}? Identifier)?
    TYPE typeDdlDataType typeDdlCollation?;
typeAttributeKeyword: {identifierTextAhead("ATTRIBUTE")}? Identifier;

createDomainStatement: {identifierTextAt(2, "DOMAIN")}? CREATE domainKeyword typeDdlName AS? typeDdlDataType typeDdlCollation?
    domainDefaultClause? domainConstraintDefinition*;
domainKeyword: {identifierTextAhead("DOMAIN")}? Identifier;
domainDefaultClause: DEFAULT valueExpression;
domainConstraintDefinition: domainConstraintName? (columnConstraintNullable | columnConstraintNotNull | domainCheckConstraint);
domainConstraintName: CONSTRAINT identifier;
domainCheckConstraint: CHECK LeftParen valueExpression RightParen;

alterDomainStatement: {identifierTextAt(2, "DOMAIN")}? ALTER domainKeyword typeDdlName alterDomainAction;
alterDomainAction: domainSetDefaultAction | domainDropDefaultAction | domainSetNotNullAction | domainDropNotNullAction
    | domainAddConstraintAction | domainDropConstraintAction | domainRenameConstraintAction | domainValidateConstraintAction
    | typeDdlRenameAction | typeDdlSetSchemaAction | typeDdlOwnerAction;
domainSetDefaultAction: SET domainDefaultClause;
domainDropDefaultAction: DROP DEFAULT;
domainSetNotNullAction: SET columnConstraintNotNull;
domainDropNotNullAction: DROP columnConstraintNotNull;
domainAddConstraintAction: ADD domainConstraintName? (columnConstraintNotNull | domainCheckConstraint domainNotValidClause?);
domainNotValidClause: NOT {identifierTextAhead("VALID")}? Identifier;
domainDropConstraintAction: DROP CONSTRAINT ifExistsSpec? identifier dropBehaviour?;
domainRenameConstraintAction: RENAME CONSTRAINT identifier TO identifier;
domainValidateConstraintAction: {identifierTextAhead("VALIDATE")}? Identifier CONSTRAINT identifier;

typeDdlName: identifier (Period identifier)*;
typeDdlDataType: dataType typeModifier* typeDdlArrayDimension*;
typeDdlArrayDimension: LeftBracket UnsignedInteger? RightBracket;
typeDdlCollation: COLLATE typeDdlName;
typeDdlRenameAction: RENAME TO identifier;
typeDdlSetSchemaAction: SET SCHEMA identifier;
typeDdlOwnerAction: {identifierTextAhead("OWNER")}? Identifier TO identifier;

// Do not let sqlQuery's trailing-word recovery absorb unsupported extension clauses.
extensionDdlStatement: {identifierTextAt(2, "EXTENSION")}? (createExtensionStatement | alterExtensionStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createExtensionStatement: CREATE extensionKeyword (IF NOT EXISTS)? identifier extensionOptions?;
extensionKeyword: {identifierTextAhead("EXTENSION")}? Identifier;
extensionOptions: WITH extensionOption* | extensionOption+;
extensionOption: extensionSchemaClause | extensionVersionOption | CASCADE;
extensionSchemaClause: SCHEMA identifier;
extensionVersionOption: {identifierTextAhead("VERSION")}? Identifier extensionVersion;
extensionVersion: StringLiteralContent | identifier;

alterExtensionStatement: ALTER extensionKeyword identifier
    (extensionUpdateAction | extensionSetSchemaAction | extensionMemberAction);
extensionUpdateAction: UPDATE (TO extensionVersion)?;
extensionSetSchemaAction: SET extensionSchemaClause;
extensionMemberAction: (ADD | DROP) extensionMember;
extensionMember:
      extensionRoutineMember
    | extensionAggregateMember
    | extensionCastMember
    | extensionTransformMember
    | extensionOperatorMember
    | extensionOperatorClassOrFamilyMember
    | extensionNamedMember;
extensionRoutineMember: accessRoutineKind typeDdlName accessRoutineSignature?;
extensionAggregateMember: {identifierTextAhead("AGGREGATE")}? Identifier typeDdlName extensionAggregateSignature;
extensionAggregateSignature: LeftParen
    (Asterisk | extensionAggregateArguments? extensionAggregateOrderBy?) RightParen;
extensionAggregateArguments: accessRoutineArgument (Comma accessRoutineArgument)*;
extensionAggregateOrderBy: ORDER BY extensionAggregateArguments;
extensionCastMember: CAST LeftParen routineReferenceDataType AS routineReferenceDataType RightParen;
extensionTransformMember: {identifierTextAhead("TRANSFORM")}? Identifier FOR routineReferenceDataType LANGUAGE identifier;

extensionOperatorMember: extensionOperatorKeyword extensionOperatorName extensionOperatorSignature;
extensionOperatorKeyword: {identifierTextAhead("OPERATOR")}? Identifier;
extensionOperatorName: ({!identifierTextAhead("CLASS", "FAMILY")}? identifier Period)? extensionOperatorSymbol;
extensionOperatorSymbol:
      sign | Asterisk | Solidus | Percent | EqualsOperator | LessThanOperator | GreaterThanOperator
    | LessThanOrEqualsOperator | GreaterThanOrEqualsOperator | DoubleAmpersand | PostgreSQLContainmentOperator
    | Tilda | PostgreSQLRegexOperator | QuestionMark | PostgreSQLJsonExistenceOperator
    | {"||".equals(_input.LT(1).getText())}? ConcatenationOperator
    | {!"^=".equals(_input.LT(1).getText())}? NotEqualsOperator
    | LessThanOperator GreaterThanOperator | ExclamationMark EqualsOperator
    // The shared lexer can split these operators when PostgreSQL expression operators are disabled.
    | {_input.LT(1).getStopIndex() + 1 == _input.LT(2).getStartIndex()}?
        (LessThanOperator At | ExclamationMark Tilda | QuestionMark (VerticalBar | Ampersand));
extensionOperatorSignature: LeftParen extensionOperatorType Comma extensionOperatorType RightParen;
extensionOperatorType: {identifierTextAhead("NONE")}? Identifier
    | {!identifierTextAhead("NONE")}? routineReferenceDataType;
extensionOperatorClassOrFamilyMember: extensionOperatorKeyword {identifierTextAhead("CLASS", "FAMILY")}? Identifier
    typeDdlName extensionOperatorAccessMethod;
extensionOperatorAccessMethod: USING identifier;

extensionNamedMember: extensionNamedMemberKind typeDdlName;
extensionNamedMemberKind:
      TABLE | VIEW | MATERIALIZED VIEW | FOREIGN TABLE
    | FOREIGN {identifierTextAhead("DATA")}? Identifier {identifierTextAhead("WRAPPER")}? Identifier
    | SCHEMA | SEQUENCE | TYPE | {identifierTextAhead("COLLATION", "CONVERSION", "DOMAIN", "SERVER")}? Identifier
    | {identifierTextAhead("ACCESS")}? Identifier {identifierTextAhead("METHOD")}? Identifier
    | {identifierTextAhead("EVENT")}? Identifier TRIGGER
    | ({identifierTextAhead("PROCEDURAL")}? Identifier)? LANGUAGE
    | {identifierTextAhead("TEXT")}? Identifier {identifierTextAhead("SEARCH")}? Identifier
        {identifierTextAhead("CONFIGURATION", "DICTIONARY", "PARSER", "TEMPLATE")}? Identifier;

// Do not let sqlQuery's trailing-word recovery absorb unsupported replication clauses.
replicationDdlStatement:
    (createPublicationStatement | alterPublicationStatement | createSubscriptionStatement | alterSubscriptionStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createPublicationStatement: {identifierTextAt(2, "PUBLICATION")}? CREATE publicationKeyword identifier
    publicationForClause? publicationWithOptions?;
alterPublicationStatement: {identifierTextAt(2, "PUBLICATION")}? ALTER publicationKeyword identifier alterPublicationAction;
publicationKeyword: {identifierTextAhead("PUBLICATION")}? Identifier;
publicationForClause: FOR (publicationAllTables | publicationTargetList[false]);
publicationAllTables: ALL publicationTablesKeyword;
publicationTablesKeyword: {identifierTextAhead("TABLES")}? Identifier;

alterPublicationAction: replicationOwnerAction | replicationRenameAction | publicationSetOptionsAction
    | publicationAddOrSetTargetsAction | publicationDropTargetsAction;
publicationSetOptionsAction: SET publicationOptions;
publicationAddOrSetTargetsAction: (ADD | SET) publicationTargetList[false];
publicationDropTargetsAction: DROP publicationTargetList[true];

publicationTargetList[boolean drop]: publicationTarget[$drop] (Comma publicationTarget[$drop])*;
publicationTarget[boolean drop]: publicationTableTarget[$drop] | publicationSchemaTarget;
// TABLE and TABLES after a comma start a new target group, even after a schema list.
publicationTableTarget[boolean drop]: TABLE publicationTable[$drop]
    ({_input.LA(2) != TABLE && !identifierTextAt(2, "TABLES")}? Comma publicationTable[$drop])*;
publicationSchemaTarget: publicationTablesKeyword IN SCHEMA identifier
    ({_input.LA(2) != TABLE && !identifierTextAt(2, "TABLES")}? Comma identifier)*;
publicationTable[boolean drop]:
    (ONLY publicationTableName | {_input.LA(1) != ONLY}? publicationTableName Asterisk?)
    ({!$drop}? publicationColumnList)? ({!$drop}? publicationRowFilter)?;
publicationTableName: identifier (Period (identifier | FROM | SELECT))*;
publicationColumnList: LeftParen columnName (Comma columnName)* RightParen;
publicationRowFilter: WHERE LeftParen valueExpression RightParen;

publicationWithOptions: WITH publicationOptions;
publicationOptions: LeftParen publicationOption (Comma publicationOption)* RightParen;
publicationOption: publicationOptionName (EqualsOperator replicationOptionValue)?;
publicationOptionName: {replicationOptionNameAhead("PUBLISH", "PUBLISH_VIA_PARTITION_ROOT", "PUBLISH_GENERATED_COLUMNS")}? identifier;

createSubscriptionStatement: {identifierTextAt(2, "SUBSCRIPTION")}? CREATE subscriptionKeyword identifier
    subscriptionConnectionClause subscriptionPublicationClause subscriptionWithOptions?;
alterSubscriptionStatement: {identifierTextAt(2, "SUBSCRIPTION")}? ALTER subscriptionKeyword identifier alterSubscriptionAction;
subscriptionKeyword: {identifierTextAhead("SUBSCRIPTION")}? Identifier;
subscriptionConnectionClause: {identifierTextAhead("CONNECTION")}? Identifier StringLiteralContent;
subscriptionPublicationClause: publicationKeyword subscriptionPublicationList;
subscriptionPublicationList: identifier (Comma identifier)*;

alterSubscriptionAction: subscriptionConnectionClause | replicationOwnerAction | replicationRenameAction
    | subscriptionStatusAction | subscriptionSetOptionsAction | subscriptionPublicationAction
    | subscriptionRefreshAction | subscriptionSkipAction;
subscriptionStatusAction: {identifierTextAhead("ENABLE", "DISABLE")}? Identifier;
subscriptionSetOptionsAction: SET subscriptionOptions;
subscriptionPublicationAction: (SET | ADD | DROP) subscriptionPublicationClause subscriptionWithOptions?;
subscriptionRefreshAction: {identifierTextAhead("REFRESH")}? Identifier publicationKeyword subscriptionWithOptions?;
subscriptionSkipAction: {identifierTextAhead("SKIP")}? Identifier LeftParen subscriptionSkipOption RightParen;
subscriptionSkipOption: {replicationOptionNameAhead("LSN")}? identifier EqualsOperator replicationOptionValue;

subscriptionWithOptions: WITH subscriptionOptions;
subscriptionOptions: LeftParen subscriptionOption (Comma subscriptionOption)* RightParen;
subscriptionOption: subscriptionOptionName (EqualsOperator replicationOptionValue)?;
subscriptionOptionName: {replicationOptionNameAhead("CONNECT", "CREATE_SLOT", "ENABLED", "SLOT_NAME", "BINARY",
    "COPY_DATA", "STREAMING", "SYNCHRONOUS_COMMIT", "TWO_PHASE", "DISABLE_ON_ERROR", "PASSWORD_REQUIRED",
    "RUN_AS_OWNER", "ORIGIN", "FAILOVER", "REFRESH", "LSN")}? identifier;

replicationOwnerAction: {identifierTextAhead("OWNER")}? Identifier TO identifier;
replicationRenameAction: RENAME TO identifier;
// The comparator checks option names and SKIP's shape, but accepts primary expressions as values.
replicationOptionValue: ON | ALL | ANY | SOME
    | (NOT | ExclamationMark)? (sign | Tilda)? (valueExpressionPrimary | extractPrimary);

// Event keywords remain identifiers elsewhere. Check the terminator before sqlQuery's trailing-word recovery.
mysqlEventStatement: (createEventStatement | alterEventStatement | dropEventStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createEventStatement: {identifierTextAt(2, "EVENT") || _input.LA(2) == DEFINER}?
    CREATE mysqlEventDefiner? mysqlEventKeyword (IF NOT EXISTS)? mysqlEventName
    mysqlEventSchedule mysqlEventCompletionClause? mysqlEventStatusClause? mysqlEventCommentClause? mysqlEventActionClause;
alterEventStatement: {identifierTextAt(2, "EVENT") || _input.LA(2) == DEFINER}?
    ALTER mysqlEventDefiner? mysqlEventKeyword mysqlEventName
    mysqlEventSchedule? mysqlEventCompletionClause? mysqlEventRenameClause? mysqlEventStatusClause?
    mysqlEventCommentClause? mysqlEventActionClause?;
dropEventStatement: {identifierTextAt(2, "EVENT")}? DROP mysqlEventKeyword ifExistsSpec? mysqlEventName;
mysqlEventKeyword: {identifierTextAhead("EVENT")}? Identifier;
mysqlEventDefiner: mysqlDefiner;
mysqlEventName: identifier (Period identifier)?;

mysqlEventSchedule: {identifierTextAt(2, "SCHEDULE")}? ON Identifier
    (mysqlEventAtSchedule | mysqlEventEverySchedule mysqlEventStartsClause? mysqlEventEndsClause?);
mysqlEventAtSchedule: AT valueExpression;
mysqlEventEverySchedule: {identifierTextAhead("EVERY")}? Identifier
    (unsignedNumericLiteral | StringLiteralContent) mysqlEventIntervalUnit;
mysqlEventIntervalUnit: datetimeField
    | {identifierTextAhead("WEEK", "QUARTER", "YEAR_MONTH", "DAY_HOUR", "DAY_MINUTE", "DAY_SECOND",
        "HOUR_MINUTE", "HOUR_SECOND", "MINUTE_SECOND")}? Identifier;
mysqlEventStartsClause: {identifierTextAhead("STARTS")}? Identifier valueExpression;
mysqlEventEndsClause: {identifierTextAhead("ENDS")}? Identifier valueExpression;

mysqlEventCompletionClause: {identifierTextAt(2, "COMPLETION")}? ON Identifier NOT? PRESERVE;
mysqlEventRenameClause: RENAME TO mysqlEventName;
mysqlEventStatusClause: {identifierTextAhead("ENABLE")}? Identifier
    | {identifierTextAhead("DISABLE")}? Identifier (ON {identifierTextAhead("SLAVE", "REPLICA")}? Identifier)?;
mysqlEventCommentClause: {identifierTextAhead("COMMENT")}? Identifier StringLiteralContent;
mysqlEventActionClause: DO (directSqlDataStatement | truncateStatement | callStatement | variableAssignmentStatement | proceduralBlock);

createTableStatement: createTableHead (target=tableName? (
      {$target.ctx != null}? createTableExtraHead typedTableElementList? {_input.LA(1) != LeftParen}? createTableTail
    | {$target.ctx != null}? createTablePartitionOfClause (partitionTableColumnList | tableElementList[false])? tablePartitionBound createTableTail
    | tableElementList[true] (createTableAsQuery | createTableTail)
    | createTableAsQuery
    | createTableLikeClause createTableTail
))?;
createTableHead: CREATE (OR REPLACE)? (createTableUnlogged | (GLOBAL|LOCAL)? (TEMPORARY|TEMP)?) TABLE (IF NOT EXISTS)?;
createTableAsQuery: mysqlTableOptions? createTablePartitioning?
    createTableAccessMethod? createTableStorageOptions? createTableOnCommit? createTableTablespace?
    createTableRowMovement? AS directSubqueryExpression createTablePopulationClause?;
createTableAccessMethod: USING identifier;
createTableStorageOptions: WITH LeftParen createIndexOption (Comma createIndexOption)* RightParen;
createTableOnCommit: ON COMMIT (PRESERVE ROWS | DELETE ROWS | DROP);
createTableTablespace: {identifierTextAhead("TABLESPACE")}? Identifier identifier;
createTablePopulationClause: WITH NO? {identifierTextAhead("DATA")}? Identifier;
createTableUnlogged: {identifierTextAhead("UNLOGGED")}? Identifier;
createTableExtraHead: OF identifier createTableTypeNamePart*;
createTableTypeNamePart: Period identifier;
typedTableElementList: LeftParen typedTableElement (Comma typedTableElement)* RightParen;
typedTableElement: tableConstraintDefinition[false] | createTableLikeClause | typedTableColumnOverride;
typedTableColumnOverride: columnName (WITH {identifierTextAhead("OPTIONS")}? Identifier)? columnAttribute*;
createTablePartitionOfClause: PARTITION OF tableName;
partitionTableColumnList: LeftParen columnName (Comma columnName)* RightParen;
tablePartitionBound: DEFAULT | FOR VALUES (partitionListBound | partitionRangeBound | partitionHashBound);
partitionListBound: IN LeftParen valueExpression (Comma valueExpression)* RightParen;
partitionRangeBound: FROM partitionRangeTuple TO partitionRangeTuple;
partitionRangeTuple: LeftParen partitionRangeItem (Comma partitionRangeItem)* RightParen;
partitionRangeItem: partitionRangeMarker | valueExpression;
partitionRangeMarker: {identifierTextAhead("MINVALUE", "MAXVALUE")}? Identifier;
partitionHashBound: WITH LeftParen partitionModulus Comma partitionRemainder RightParen;
partitionModulus: {identifierTextAhead("MODULUS")}? Identifier valueExpression;
partitionRemainder: {identifierTextAhead("REMAINDER")}? Identifier valueExpression;
tableElementList[boolean trailingCommaAllowed]: LeftParen tableElement (Comma tableElement)*
    ({$trailingCommaAllowed && _input.LA(2) == RightParen}? tsqlTableTrailingComma)? RightParen;
tsqlTableTrailingComma: Comma;
tableElement: (tableConstraintDefinition[false]|columnDefinition|createTableLikeClause) anyUnexpected??;
createTableLikeClause: LIKE (LeftParen tableName RightParen | tableName createTableLikeColumns?) createTableLikeOption*;
createTableLikeColumns: LeftParen selectList RightParen;
createTableLikeOption: {identifierTextAhead("INCLUDING", "EXCLUDING")}? Identifier
    (ALL | CONSTRAINTS | GENERATED
    | {identifierTextAhead("COMMENTS", "COMPRESSION", "DEFAULTS", "IDENTITY", "INDEXES", "STATISTICS", "STORAGE")}? Identifier);
createTableTail: spannerTablePrimaryKey? mysqlTableOptions? createTablePartitioning?
    createTableRowMovement? spannerInterleaveClause? ddlStatementTail?;
createTableRowMovement: {identifierTextAhead("ENABLE", "DISABLE")}? Identifier ROW
    {identifierTextAhead("MOVEMENT")}? Identifier;
spannerTablePrimaryKey: PRIMARY KEY LeftParen spannerPrimaryKeyColumn (Comma spannerPrimaryKeyColumn)* RightParen;
spannerPrimaryKeyColumn: columnName orderingSpecification?;
spannerInterleaveClause: Comma {identifierTextAhead("INTERLEAVE")}? Identifier IN
    {identifierTextAhead("PARENT")}? Identifier tableName (ON DELETE (CASCADE | NO ACTION))?;

mysqlTableOptions: mysqlTableOption (Comma? mysqlTableOption)*;
// Keep engine calls such as ClickHouse's MergeTree() together in the existing tail fallback.
mysqlTableOption:
      {_input.LA(_input.LA(2) == EqualsOperator ? 4 : 3) != LeftParen}? mysqlStorageEngineOption
    | mysqlTableCharacterSetOption
    | mysqlTableCollationOption
    | mysqlStorageCommentOption
    | AUTO_INCREMENT EqualsOperator? UnsignedInteger;
mysqlStorageEngineOption: {identifierTextAhead("ENGINE")}? Identifier EqualsOperator? mysqlTableOptionName;
mysqlStorageCommentOption: {identifierTextAhead("COMMENT")}? Identifier EqualsOperator? StringLiteralContent;
mysqlTableCharacterSetOption: DEFAULT?
    (CHARACTER SET | CHAR SET | {identifierTextAhead("CHARSET")}? Identifier) EqualsOperator? mysqlTableOptionName;
mysqlTableCollationOption: DEFAULT? COLLATE EqualsOperator? mysqlTableOptionName;
mysqlTableOptionName: identifier | StringLiteralContent;

createTablePartitioning: PARTITION BY createTablePartitionMethod mysqlPartitionCount?
    mysqlSubpartitioning? mysqlPartitionDefinitions?;
createTablePartitionMethod:
      (RANGE | {identifierTextAhead("LIST")}? Identifier) (mysqlPartitionColumns | mysqlPartitionExpressions)
    | mysqlHashOrKeyPartitionMethod;
mysqlPartitionColumns: {identifierTextAhead("COLUMNS")}? Identifier partitionTableColumnList;
mysqlPartitionExpressions: LeftParen valueExpression (Comma valueExpression)* RightParen;
mysqlHashOrKeyPartitionMethod: ({identifierTextAhead("LINEAR")}? Identifier)?
    ({identifierTextAhead("HASH")}? Identifier mysqlPartitionExpressions
    | KEY mysqlPartitionKeyAlgorithm? LeftParen (columnName (Comma columnName)*)? RightParen);
mysqlPartitionKeyAlgorithm: {identifierTextAhead("ALGORITHM")}? Identifier EqualsOperator? UnsignedInteger;
mysqlPartitionCount: {identifierTextAhead("PARTITIONS")}? Identifier UnsignedInteger;
mysqlSubpartitioning: {identifierTextAhead("SUBPARTITION")}? Identifier BY mysqlHashOrKeyPartitionMethod mysqlSubpartitionCount?;
mysqlSubpartitionCount: {identifierTextAhead("SUBPARTITIONS")}? Identifier UnsignedInteger;

mysqlPartitionDefinitions: LeftParen mysqlPartitionDefinition (Comma mysqlPartitionDefinition)* RightParen;
mysqlPartitionDefinition: PARTITION identifier mysqlPartitionBound? mysqlPartitionOption* mysqlSubpartitionDefinitions?;
mysqlPartitionBound: VALUES (
      {identifierTextAhead("LESS") && identifierTextAt(2, "THAN")}? Identifier Identifier
          (mysqlPartitionMaxValue | mysqlPartitionValues)
    | IN mysqlPartitionValues
);
mysqlPartitionValues: LeftParen mysqlPartitionValue (Comma mysqlPartitionValue)* RightParen;
mysqlPartitionValue: mysqlPartitionMaxValue | valueExpression;
mysqlPartitionMaxValue: {identifierTextAhead("MAXVALUE")}? Identifier;
mysqlSubpartitionDefinitions: LeftParen mysqlSubpartitionDefinition (Comma mysqlSubpartitionDefinition)* RightParen;
mysqlSubpartitionDefinition: {identifierTextAhead("SUBPARTITION")}? Identifier identifier mysqlPartitionOption*;
mysqlPartitionOption:
      ({identifierTextAhead("STORAGE")}? Identifier)? mysqlStorageEngineOption
    | mysqlStorageCommentOption
    | mysqlPartitionDirectoryOption
    | {identifierTextAhead("MIN_ROWS", "MAX_ROWS")}? Identifier EqualsOperator? UnsignedInteger
    | {identifierTextAhead("TABLESPACE")}? Identifier EqualsOperator? identifier;
mysqlPartitionDirectoryOption: ({identifierTextAhead("DATA")}? Identifier | INDEX)
    {identifierTextAhead("DIRECTORY")}? Identifier EqualsOperator? StringLiteralContent;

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

createViewStatement: CREATE (OR REPLACE)? viewForceOption? viewSecureModifier? viewTemporaryModifier?
    RECURSIVE? materialized=MATERIALIZED? VIEW viewIfNotExists? tableName
    viewBackupOption? viewAutoRefreshOption? viewIfNotExists?
    (LeftParen viewColumnList RightParen)?
    viewComment?
    viewAccessMethod?
    ({$materialized != null}? viewStorageParameters | {$materialized == null}? viewOptions)?
    viewTablespace?
    AS directSubqueryExpression (
        WITH levelsClause? CHECK OPTION
        | viewReadOnlyClause
        | viewDataClause
    )?;
alterViewStatement: (ALTER|REPLACE) VIEW tableName (LeftParen viewColumnList RightParen)? AS directSubqueryExpression;
viewForceOption: NO? {identifierTextAhead("FORCE")}? Identifier;
viewSecureModifier: {identifierTextAhead("SECURE")}? Identifier;
viewTemporaryModifier: TEMP | TEMPORARY | {identifierTextAhead("VOLATILE")}? Identifier;
viewIfNotExists: IF NOT EXISTS;
viewBackupOption: {identifierTextAhead("BACKUP")}? Identifier viewYesNo;
viewAutoRefreshOption: {identifierTextAhead("AUTO")}? Identifier {identifierTextAhead("REFRESH")}? Identifier viewYesNo;
viewYesNo: NO | {identifierTextAhead("YES")}? Identifier;
viewColumnList: (columnName Comma)* viewColumnWithComment (Comma (viewColumnWithComment | columnName))* | columnNameList;
viewColumnWithComment: columnName {identifierTextAhead("COMMENT")}? Identifier StringLiteralContent;
viewComment: {identifierTextAhead("COMMENT")}? Identifier EqualsOperator? StringLiteralContent;
viewAccessMethod: USING identifier;
viewStorageParameters: WITH LeftParen createIndexOption (Comma createIndexOption)* RightParen;
viewOptions: WITH LeftParen viewOption (Comma viewOption)* RightParen;
viewOption: identifier (EqualsOperator valueExpressionPrimary)?;
viewTablespace: {identifierTextAhead("TABLESPACE")}? Identifier identifier;
levelsClause: (CASCADED|LOCAL);
viewReadOnlyClause: WITH READ ONLY;
viewDataClause: WITH NO? {identifierTextAhead("DATA")}? Identifier;
createPolicyStatement: CREATE {identifierTextAhead("POLICY")}? Identifier identifier ON tableName
    policyMode? policyCommand? policyRoles? policyUsingClause? policyWithCheckClause?;
policyMode: AS {identifierTextAhead("PERMISSIVE", "RESTRICTIVE")}? Identifier;
policyCommand: FOR (ALL | SELECT | INSERT | UPDATE | DELETE);
policyRoles: TO authorizationIdentifier (Comma authorizationIdentifier)*;
policyUsingClause: USING LeftParen valueExpression RightParen;
policyWithCheckClause: WITH CHECK LeftParen valueExpression RightParen;

// schema ddl
createIndexStatement: CREATE (OR REPLACE)? (mysqlStandaloneIndexKind | UNIQUE? (createIndexClustering | createIndexNullFilter)?)
    INDEX CONCURRENTLY? (IF NOT EXISTS)? qualifiedName?
    (createIndexMethod ON ONLY? tableName | ON ONLY? tableName createIndexMethod?) createIndexDefinition?
    indexAlgorithmOrLockOption* ddlStatementTail?;
createIndexClustering: {identifierTextAhead("CLUSTERED", "NONCLUSTERED")}? Identifier;
createIndexNullFilter: {identifierTextAhead("NULL_FILTERED")}? Identifier;
mysqlStandaloneIndexKind: {identifierTextAhead("FULLTEXT", "SPATIAL")}? Identifier;
indexAlgorithmOrLockOption: indexAlgorithmOption | indexLockOption;
indexAlgorithmOption: {identifierTextAhead("ALGORITHM")}? Identifier EqualsOperator? (DEFAULT | identifier);
indexLockOption: LOCK EqualsOperator? (DEFAULT | identifier);
createIndexMethod: USING identifier;
createIndexDefinition: LeftParen createIndexKey (Comma createIndexKey)* RightParen
    createIndexIncludeClause? createIndexNullsClause? createIndexStorageClause? createIndexTablespaceClause? createIndexPredicate?;
// A name with arguments can be a prefix key or a function, depending on the database.
createIndexKey: (LeftParen valueExpression RightParen | functionCallExpression | columnName)
    createIndexKeyCollation? createIndexKeyOperatorClass? orderingSpecification? nullOrdering?;
createIndexKeyCollation: COLLATE qualifiedName;
createIndexKeyOperatorClass: {_input.LA(1) != ASC && _input.LA(1) != DESC && _input.LA(1) != NULLS}?
    qualifiedName (LeftParen createIndexOption (Comma createIndexOption)* RightParen)?;
createIndexIncludeClause: {identifierTextAhead("INCLUDE")}? Identifier LeftParen columnName (Comma columnName)* RightParen;
createIndexNullsClause: NULLS NOT? DISTINCT;
createIndexStorageClause: WITH LeftParen createIndexOption (Comma createIndexOption)* RightParen;
createIndexOption: identifier EqualsOperator? (DEFAULT | ON | {identifierTextAhead("OFF")}? Identifier | valueExpression);
createIndexTablespaceClause: {identifierTextAhead("TABLESPACE")}? Identifier identifier;
createIndexPredicate: WHERE searchCondition?;
// Keep CREATE ROLE in the named-object rule so existing object recognition still sees its kind and name.
createNamedObjectStatement:
      {_input.LA(1) == CREATE && (_input.LA(2) == ROLE || (_input.LA(2) == OR && _input.LA(3) == REPLACE && _input.LA(4) == ROLE))}?
        CREATE (OR REPLACE)? kind=createObjectKind (IF NOT EXISTS)? qualifiedName
        (createRoleOptions | legacyCreateRoleClause)? {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?
    | (CREATE (OR (REPLACE|ALTER))?|RECREATE) routineCreateModifier* publicSynonymModifier?
      {_input.LA(1) != ROLE}? kind=createObjectKind (IF NOT EXISTS)? qualifiedName (
        {$kind.ctx.SEQUENCE() != null}? sequenceCreateOptions
        | {$kind.ctx.SYNONYM() != null}? synonymTarget
        | routineDefinition
        | ddlStatementTail
      )?;
createObjectKind: FUNCTION|PROCEDURE|PROC|TABLE FUNCTION|SEQUENCE|SYNONYM|ROLE;
legacyCreateRoleClause:
      AUTHORIZATION identifier
    | NOT {identifierTextAhead("IDENTIFIED")}? Identifier
    | {identifierTextAhead("IDENTIFIED")}? Identifier (
          BY (identifier | StringLiteralContent)
          | USING qualifiedName
          | {identifierTextAhead("EXTERNALLY", "GLOBALLY")}? Identifier);
alterNamedObjectStatement: ALTER kind=alterObjectKind ifExistsSpec? qualifiedName routineSignature? setTableSchemaAction?
    ({$kind.ctx.SEQUENCE() != null}? sequenceOptions | routineDefinition | ddlStatementTail)?;
alterObjectKind: VIEW|MATERIALIZED VIEW|INDEX|FUNCTION|PROCEDURE|PROC|SEQUENCE|SYNONYM;
publicSynonymModifier: {identifierTextAhead("PUBLIC") && _input.LA(2) == SYNONYM}? Identifier;
synonymTarget: FOR qualifiedName synonymDatabaseLink?;
synonymDatabaseLink: (BatchVariableName | At identifier) (Period identifier)*;
sequenceCreateOptions: AS identifier sequenceOptions? | sequenceOptions;
sequenceOptions: sequenceOption+ sequenceOwnership? | sequenceOwnership;
sequenceOption:
      {identifierTextAhead("INCREMENT")}? Identifier BY? sequenceOptionValue
    | {identifierTextAhead("START")}? Identifier WITH? sequenceOptionValue
    | {identifierTextAhead("RESTART")}? Identifier (WITH sequenceOptionValue)?
    | {identifierTextAhead("MINVALUE", "MAXVALUE", "CACHE")}? Identifier sequenceOptionValue
    | NO {identifierTextAhead("MINVALUE", "MAXVALUE", "CYCLE")}? Identifier
    | ORDER | KEEP | SESSION | GLOBAL
    | {identifierTextAhead("NOMINVALUE", "NOMAXVALUE", "CYCLE", "NOCYCLE", "NOCACHE", "NOORDER", "NOKEEP")}? Identifier;
sequenceOptionValue: sign? UnsignedInteger;
sequenceOwnership: {identifierTextAhead("OWNED")}? Identifier BY (sequenceOwnedByNone | qualifiedName);
sequenceOwnedByNone: {identifierTextAhead("NONE")}? Identifier;
dropIndexStatement: DROP INDEX CONCURRENTLY? ifExistsSpec? qualifiedName (ON tableName)?
    indexAlgorithmOrLockOption* ddlStatementTail?;
dropNamedObjectStatement: DROP dropObjectKind ifExistsSpec? qualifiedName routineSignature? (Comma qualifiedName routineSignature?)* ddlStatementTail?;
dropObjectKind: FUNCTION|PROC|SEQUENCE|SYNONYM|ROLE|MATERIALIZED VIEW|identifier;
renameNamedObjectStatement: RENAME renameObjectKind? ifExistsSpec? qualifiedName renameObjectWait? TO qualifiedName
    (Comma qualifiedName TO qualifiedName)* ddlStatementTail?;
renameObjectKind: TABLE|VIEW|INDEX|SCHEMA|DATABASE|CATALOG|FUNCTION|PROCEDURE|SEQUENCE|SYNONYM
    | {_input.LA(2) != TO && !(identifierTextAt(2, "WAIT") && _input.LA(3) == UnsignedInteger)
        && !(identifierTextAt(2, "NOWAIT") && _input.LA(3) == TO)}? identifier;
renameObjectWait: {identifierTextAhead("NOWAIT")}? Identifier | {identifierTextAhead("WAIT")}? Identifier UnsignedInteger;
routineSignature: LeftParen (routineArgument (Comma routineArgument?)* )? RightParen?;
ddlStatementTail: (~Semicolon)+;

createCatalogDatabaseStatement: CREATE (OR REPLACE)? kind=containerKind (IF NOT EXISTS)? qualifiedName
    ({$kind.ctx.DATABASE() != null}? mysqlDatabaseOption)* containerStatementTail?;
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
// Do not treat a structured ALTER as a table modifier when its clauses are malformed.
alterTableStatement: {_input.LA(2) != TYPE && _input.LA(2) != ROLE && _input.LA(2) != USER && _input.LA(2) != GROUP
    && !identifierTextAt(2, "DOMAIN", "EXTENSION", "PUBLICATION", "SUBSCRIPTION", "EVENT")}?
    ALTER anyWord* TABLE (IF EXISTS)? ONLY? (tableName (alterTableAction (Comma alterTableAction)*)?)?;
alterTableAction: alterTableIndexVisibilityAction|alterTableConstraintEnforcementAction
    |addSqlServerDefaultConstraint
    |alterAddPartitionAction|addColumnDefinition|alterColumnDefinition|changeColumnDefinition|modifyColumnDefinition|cockroachAlterPrimaryKey
    |renameTableConstraintAction|renameTableIndexAction|renameColumnDefinition|renameTableAction
    |dropTableIndexAction|dropTableKeyAction|alterDropPartitionAction
    |dropColumnDefinition|addTableConstraintDefinition|dropTableConstraintDefinition|setTableSchemaAction
    |alterAttachPartitionAction|alterDetachPartitionAction|alterRowLevelSecurityAction|validateTableConstraintAction
    |alterTableCharacterSetAction|alterTableCollationAction|indexAlgorithmOrLockOption|alterTableStorageOption
    |alterTableKeysAction|alterTableForceAction|alterTableTablespaceAction
    |alterPartitionMaintenanceAction|alterCoalescePartitionAction|alterReorganizePartitionAction
    |alterExchangePartitionAction|alterPartitionByAction|alterRemovePartitioningAction
    |anyWordsWithProperty;
alterTableCharacterSetAction:
      CONVERT TO alterTableCharacterSetKeyword characterSetName alterTableCollation?
    | DEFAULT? alterTableCharacterSetKeyword EqualsOperator? (DEFAULT | characterSetName) alterTableCollation?;
alterTableCharacterSetKeyword: (CHARACTER|CHAR) SET | {identifierTextAhead("CHARSET")}? Identifier;
alterTableCollationAction: DEFAULT? alterTableCollation;
alterTableCollation: COLLATE EqualsOperator? identifier;
alterTableStorageOption:
      {_input.LA(_input.LA(2) == EqualsOperator ? 4 : 3) != LeftParen}? mysqlStorageEngineOption
    | mysqlStorageCommentOption
    | {identifierTextAhead("ROW_FORMAT")}? Identifier EqualsOperator? (DEFAULT | identifier)
    | ({identifierTextAhead("KEY_BLOCK_SIZE")}? Identifier | AUTO_INCREMENT) EqualsOperator? alterTableIntegerOptionValue
    | {identifierTextAhead("ENCRYPTION")}? Identifier EqualsOperator? characterStringLiteral;
alterTableIntegerOptionValue: UnsignedInteger;
alterTableKeysAction: alterEnableDisable {identifierTextAhead("KEYS")}? Identifier;
alterTableForceAction: {identifierTextAhead("FORCE") && alterActionBoundaryAt(2)}? Identifier;
alterTableIndexVisibilityAction: ALTER INDEX identifier alterVisibilityMode;
alterVisibilityMode: {identifierTextAhead("VISIBLE", "INVISIBLE")}? Identifier;
alterTableConstraintEnforcementAction: ALTER (CONSTRAINT|CHECK) constraintName alterConstraintEnforcementMode;
alterConstraintEnforcementMode: NOT? {identifierTextAhead("ENFORCED")}? Identifier;
// In DROP KEY CASCADE, KEY can be an implicit column name and CASCADE is its drop behavior.
dropTableIndexAction: {_input.LA(3) != CASCADE && _input.LA(3) != RESTRICT}? DROP (INDEX|KEY) identifier;
dropTableKeyAction: DROP (
    PRIMARY KEY dropBehaviour?
    | UNIQUE alterTableKeyColumnList dropBehaviour?
    | FOREIGN KEY (constraintName | alterTableKeyColumnList) dropBehaviour?
);
alterTableKeyColumnList: LeftParen columnName (Comma columnName)* RightParen;
alterTableTablespaceAction: {identifierTextAhead("DISCARD", "IMPORT")}? Identifier
    (PARTITION (alterAllPartitions | alterPartitionNameList))? {identifierTextAhead("TABLESPACE")}? Identifier;
alterAddPartitionAction: ADD PARTITION mysqlPartitionDefinitions;
alterDropPartitionAction: DROP PARTITION alterTrailingPartitionNames;
alterPartitionMaintenanceAction: alterPartitionMaintenanceOperation PARTITION (alterAllPartitions | alterTrailingPartitionNames);
alterPartitionMaintenanceOperation: TRUNCATE | CHECK | OPTIMIZE | {identifierTextAhead("ANALYZE", "REBUILD", "REPAIR")}? Identifier;
alterCoalescePartitionAction: COALESCE PARTITION alterPartitionCount;
alterPartitionCount: UnsignedInteger;
alterReorganizePartitionAction: {identifierTextAhead("REORGANIZE")}? Identifier PARTITION alterPartitionNameList
    INTO mysqlPartitionDefinitions;
alterExchangePartitionAction: {identifierTextAhead("EXCHANGE")}? Identifier PARTITION alterPartitionName
    WITH TABLE tableName alterExchangePartitionValidation?;
alterExchangePartitionValidation: (WITH|WITHOUT) {identifierTextAhead("VALIDATION")}? Identifier;
alterPartitionByAction: createTablePartitioning;
alterRemovePartitioningAction: {identifierTextAhead("REMOVE")}? Identifier {identifierTextAhead("PARTITIONING")}? Identifier;
alterAllPartitions: ALL;
alterPartitionName: actualIdentifier;
alterPartitionNameList: alterPartitionName (Comma alterPartitionName)*;
// Prefer partition names at a comma, except for complete actions such as the single-word FORCE.
alterTrailingPartitionNames: alterPartitionName
    ({alterActionBoundaryAt(3) && !identifierTextAt(2, "FORCE")}? Comma alterPartitionName)*;
validateTableConstraintAction: {identifierTextAhead("VALIDATE")}? Identifier CONSTRAINT constraintName;
cockroachAlterPrimaryKey: ALTER PRIMARY KEY USING {identifierTextAhead("COLUMNS")}? Identifier
    LeftParen cockroachPrimaryKeyColumn (Comma cockroachPrimaryKeyColumn)* RightParen
    cockroachPrimaryKeyHash? createIndexStorageClause?;
cockroachPrimaryKeyColumn: columnName orderingSpecification?;
cockroachPrimaryKeyHash: USING {identifierTextAhead("HASH")}? Identifier cockroachPrimaryKeyBuckets?;
cockroachPrimaryKeyBuckets: WITH {identifierTextAhead("BUCKET_COUNT")}? Identifier EqualsOperator valueExpression;
alterAttachPartitionAction: {identifierTextAhead("ATTACH")}? Identifier PARTITION tableName tablePartitionBound;
alterDetachPartitionAction: {identifierTextAhead("DETACH")}? Identifier PARTITION tableName alterDetachPartitionMode?;
alterDetachPartitionMode: CONCURRENTLY | {identifierTextAhead("FINALIZE")}? Identifier;
alterRowLevelSecurityAction: alterRowLevelSecurityMode ROW LEVEL {identifierTextAhead("SECURITY")}? Identifier;
alterRowLevelSecurityMode:
      {identifierTextAhead("ENABLE", "DISABLE", "FORCE")}? Identifier
    | NO {identifierTextAhead("FORCE")}? Identifier;
setTableSchemaAction: SET SCHEMA schemaName;
addColumnDefinition: ADD COLUMN? alterColumnExistence? columnDefinition;
renameColumnDefinition: RENAME (COLUMN)? columnName TO identifier;
renameTableConstraintAction: RENAME CONSTRAINT constraintName TO identifier;
renameTableIndexAction: RENAME (INDEX|KEY) identifier TO identifier;
renameTableAction: RENAME (TO|AS)? qualifiedName;
alterColumnDefinition: ALTER COLUMN? alterColumnExistence? columnName alterColumnAction;
alterColumnExistence: IF NOT? EXISTS;
changeColumnDefinition: {identifierTextAhead("CHANGE")}? Identifier COLUMN? alterColumnExistence?
    columnName alterTypedColumnSpec;
modifyColumnDefinition: {identifierTextAhead("MODIFY")}? Identifier COLUMN? alterColumnExistence?
    (modifyColumnSpec | LeftParen modifyColumnSpec (Comma modifyColumnSpec)* RightParen);
modifyColumnSpec: alterTypedColumnSpec | columnName columnAttribute+;
alterTypedColumnSpec: columnName dataType typeModifier* columnAttribute* alterColumnPosition?;
alterColumnPosition: FIRST | AFTER columnName;
alterColumnAction: setColumnDefaultClause|dropColumnDefaultClause|setColumnTypeClause|setColumnNotNullClause|dropColumnNotNullClause
    | setColumnVisibilityClause | alterColumnIdentityAction+;
setColumnVisibilityClause: SET alterVisibilityMode;
alterColumnIdentityAction: addColumnIdentity | setColumnIdentityGeneration | setColumnIdentityOption
    | restartColumnIdentity | dropColumnIdentity;
addColumnIdentity: ADD columnIdentityDefinition;
setColumnIdentityGeneration: SET GENERATED columnIdentityGeneration;
setColumnIdentityOption: SET sequenceOption;
restartColumnIdentity: {identifierTextAhead("RESTART")}? Identifier (WITH sequenceOptionValue)?;
dropColumnIdentity: DROP columnIdentityKeyword ifExistsSpec?;
setColumnDefaultClause: SET defaultClause;
dropColumnDefaultClause: DROP DEFAULT;
setColumnTypeClause: (SET {identifierTextAhead("DATA")}? Identifier)? TYPE castTarget alterColumnUsingClause?;
alterColumnUsingClause: USING valueExpression;
setColumnNotNullClause: SET columnConstraintNotNull;
dropColumnNotNullClause: DROP columnConstraintNotNull;
dropColumnDefinition: DROP (COLUMN? ifExistsSpec? columnName dropBehaviour? | oracleDropColumnList oracleDropColumnCascade?);
oracleDropColumnList: LeftParen columnName (Comma columnName)* RightParen;
oracleDropColumnCascade: CASCADE CONSTRAINTS?;
addTableConstraintDefinition: ADD tableConstraintDefinition[true];
// This table-level DEFAULT takes an expression directly, without the column modifier ON NULL.
addSqlServerDefaultConstraint: ADD constraintNameDefinition? {_input.LA(2) != ON}? defaultClause FOR columnName
    sqlServerDefaultWithValues?;
sqlServerDefaultWithValues: WITH VALUES;
dropTableConstraintDefinition: DROP CONSTRAINT ifExistsSpec? constraintName dropBehaviour?;
dropTableStatement: DROP TEMPORARY? TABLE ifExistsSpec? (tableName (Comma tableName)*)? dropBehaviour?;
dropViewStatement: DROP VIEW ifExistsSpec?  (tableName (Comma tableName)*)? dropBehaviour?;
dropProcedureStatement: DROP PROCEDURE ifExistsSpec? qualifiedName ddlStatementTail?;
dropCharacterSetStatement: DROP CHARACTER SET characterSetName;
ifExistsSpec: IF EXISTS ;

// data statements
selectStatementSingleRow: SELECT
    (topExpression (setQuantifier selectValueShape? | selectValueShape) | setQuantifier? selectValueShape? topExpression?)
    selectList selectIntoClause tableExpression? queryResultTail?;
selectIntoClause: {!selectFileIntoAhead()}? INTO selectTargetList;
selectTargetList: selectTargetItem (Comma selectTargetItem)* Comma*;
selectTargetItem: parameterSpecification|tableName|anyUnexpected??;
selectFileIntoClause: INTO (selectOutfileTarget | selectDumpfileTarget);
selectOutfileTarget: {identifierTextAhead("OUTFILE")}? Identifier StringLiteralContent
    selectFileCharacterSet? selectFileFields? selectFileLines?;
selectDumpfileTarget: {identifierTextAhead("DUMPFILE")}? Identifier StringLiteralContent;
selectFileCharacterSet: CHARACTER SET (BINARY | identifier);
selectFileFields: {identifierTextAhead("FIELDS", "COLUMNS")}? Identifier (
      selectFieldsTerminated selectFieldsEnclosed? selectFieldsEscaped?
    | selectFieldsEnclosed selectFieldsEscaped?
    | selectFieldsEscaped
)?;
selectFieldsTerminated: {identifierTextAhead("TERMINATED")}? Identifier BY StringLiteralContent;
selectFieldsEnclosed: ({identifierTextAhead("OPTIONALLY")}? Identifier)?
    {identifierTextAhead("ENCLOSED")}? Identifier BY StringLiteralContent;
selectFieldsEscaped: {identifierTextAhead("ESCAPED")}? Identifier BY StringLiteralContent;
selectFileLines: {identifierTextAhead("LINES")}? Identifier selectLinesStarting? selectLinesTerminated?;
selectLinesStarting: {identifierTextAhead("STARTING")}? Identifier BY StringLiteralContent;
selectLinesTerminated: {identifierTextAhead("TERMINATED")}? Identifier BY StringLiteralContent;
selectTempIntoClause: INTO TEMP tableName selectTempNoLogClause?;
selectTempNoLogClause: WITH NO {identifierTextAhead("LOG")}? Identifier;
procedureAnalyseClause: {procedureAnalyseAhead()}? PROCEDURE Identifier
    LeftParen (UnsignedInteger (Comma UnsignedInteger)?)? RightParen;
deleteStatement: DELETE deletePriority? deleteQuick? IGNORE?
    (
        FROM (joinedTable deleteUsingClause? | deleteTarget? forPortionClause? dmlOutputClause? deleteUsingClause?
            | deleteNamedTargets deleteUsingClause)
        | deleteNamedTargets dmlOutputClause? fromClause
        | deleteTarget forPortionClause?
    )
    whereClause? preferringClause? orderByClause? limitClause? queryOptionClause? dmlReturningClause?;
deletePriority: {identifierTextAhead("LOW_PRIORITY")}? Identifier;
deleteQuick: {identifierTextAhead("QUICK")}? Identifier;
deleteNamedTargets: deleteNamedTarget (Comma deleteNamedTarget)*;
deleteNamedTarget: qualifiedName (Period Asterisk)?;
deleteTarget: tableName ({validCorrelationNameFollows() && !preferringClauseAhead()}? AS? correlationName)?;
deleteUsingClause: USING tableReference (Comma fromClauseTerm)*;
forPortionClause: FOR {identifierTextAhead("PORTION")}? Identifier OF identifier FROM valueExpression TO valueExpression;
insertStatement:
      INSERT oracleMultiInsert
    | INSERT insertBulk
    | (INSERT (OR REPLACE)? insertPriority? IGNORE? | UPSERT | REPLACE)
        (insertDestination? tableName insertPartition? insertTargetAlias? insertColumnsAndSource? insertConflictClause? dmlReturningClause?
        | insertDestination);
oracleMultiInsert: (ALL (oracleInsertInto+ | oracleInsertWhen+ oracleInsertElse?)
    | FIRST oracleInsertWhen+ oracleInsertElse?) directSubqueryExpression;
oracleInsertWhen: WHEN searchCondition THEN oracleInsertInto+;
oracleInsertElse: ELSE oracleInsertInto+;
oracleInsertInto: INTO tableName (LeftParen insertColumnList RightParen)? oracleInsertValues?;
oracleInsertValues: VALUES LeftParen rowValueConstructorList RightParen;
insertBulk: BULK tableName LeftParen insertBulkColumn (Comma insertBulkColumn)* RightParen insertBulkOptions?;
insertBulkColumn: columnName dataType (COLLATE qualifiedName)?;
insertBulkOptions: WITH LeftParen insertBulkOption (Comma insertBulkOption)* RightParen;
insertBulkOption:
      ORDER LeftParen insertBulkOrderColumn (Comma insertBulkOrderColumn)* RightParen
    | {identifierTextAhead("ROWS_PER_BATCH")}? Identifier EqualsOperator UnsignedInteger
    | {identifierTextAhead("CHECK_CONSTRAINTS", "FIRE_TRIGGERS", "KEEP_NULLS", "TABLOCK", "ALLOW_ENCRYPTED_VALUE_MODIFICATIONS")}? Identifier;
insertBulkOrderColumn: columnName orderingSpecification?;
insertPriority: {identifierTextAhead("LOW_PRIORITY", "DELAYED", "HIGH_PRIORITY")}? Identifier;
insertDestination: INTO TABLE? | {identifierTextAhead("OVERWRITE")}? Identifier TABLE;
insertPartition: PARTITION LeftParen insertPartitionItem (Comma insertPartitionItem)* RightParen;
insertPartitionItem: columnName (EqualsOperator valueExpression)?;
insertTargetAlias: AS correlationName
    | {validCorrelationNameFollows() && !identifierTextAhead("OVERRIDING") && _input.LA(1) != VALUE}? correlationName;
insertRowAlias: {validCorrelationNameFollows()}? AS? correlationName (LeftParen columnNameList RightParen)?;
insertColumnsAndSource:
      insertOverrideClause? (q=directSubqueryExpression ({$q.start.getType() == VALUES}? insertRowAlias)?
        | DEFAULT VALUES | insertSingularValues insertRowAlias? | insertSetSource insertRowAlias?
        | dmlOutputClause (q=directSubqueryExpression ({$q.start.getType() == VALUES}? insertRowAlias)? | DEFAULT VALUES)?)
    | LeftParen (insertColumnList | Asterisk)? (RightParen insertOverrideClause? dmlOutputClause?
        (q=directSubqueryExpression ({$q.start.getType() == VALUES}? insertRowAlias)?
        | DEFAULT VALUES | insertSingularValues insertRowAlias? | insertSetSource insertRowAlias?)?)?;
insertSingularValues: VALUE rowValueConstructor (Comma rowValueConstructor)*;
insertSetSource: SET setClauseList;
insertOverrideClause: {identifierTextAhead("OVERRIDING")}? Identifier
    ({identifierTextAhead("SYSTEM")}? Identifier | USER) VALUE;
insertConflictClause:
      ON {identifierTextAhead("CONFLICT")}? Identifier insertConflictTarget? DO
        ( {identifierTextAhead("NOTHING")}? Identifier | UPDATE SET setClauseList whereClause? )
    | ON {identifierTextAhead("DUPLICATE")}? Identifier KEY UPDATE
        ( {identifierTextAhead("NOTHING")}? Identifier | setClauseList whereClause? );
insertConflictTarget:
      LeftParen insertConflictIndexElement (Comma insertConflictIndexElement)* RightParen whereClause?
    | ON CONSTRAINT constraintName;
insertConflictIndexElement: (LeftParen valueExpression RightParen | functionCallExpression | columnName)
    (COLLATE qualifiedName)? qualifiedName?;
insertColumnList: columnNameList;
topExpression: TOP anyValue PERCENT? (WITH TIES)?;

// UPDATE
updateStatement: UPDATE updatePriority? updateIgnore? anyWordsWithProperty?? tableReference? (Comma updateTargetTerm)*
    forPortionClause? updateFromBeforeSet?
    (SET setClauseList? dmlOutputClause? fromClause?
        whereClause? preferringClause? orderByClause? limitClause? queryOptionClause?
        ({!dmlResultClauseAhead() && !queryTailKeywordAhead() && !preferringClauseAhead()}? anyWordsWithProperty)?? dmlReturningClause?)?;
updatePriority: {identifierTextAhead("LOW_PRIORITY") && updateModifierTargetAhead()}? Identifier;
updateIgnore: {updateModifierTargetAhead()}? IGNORE;
updateTargetTerm: tableReference;
updateFromBeforeSet: fromClause;
setClauseList: setClause (Comma setClause)*;
setClause: ((setTarget | setTargetList) (EqualsOperator updateSource?)?)|anyUnexpected??;
// Keep columnName for bare-target completion predictions alongside qualified value references.
setTarget: valueReference|columnName|variableExpression;
setTargetList: LeftParen (setTarget (Comma setTarget?)*)? RightParen?;
updateSource: (LeftParen updateValue (Comma updateValue)+ RightParen?) | updateValue;
updateValue: valueExpression|DEFAULT;

mergeStatement: MERGE INTO mergeTarget? (mergeUsing (mergeOn mergeWhenClause* dmlReturningClause? dmlOutputClause? queryOptionClause?)?)?;
mergeTarget: tableName correlationSpecification?;
mergeUsing: USING tableReference;
mergeOn: ON valueExpression?;
mergeWhenClause:
    WHEN MATCHED mergeBranchPredicate? THEN (mergeUpdate | mergeDelete | mergeDoNothing)?
    | WHEN NOT MATCHED mergeMatchSide? mergeBranchPredicate? THEN (mergeInsert | mergeUpdate | mergeDelete | mergeDoNothing)?;
mergeMatchSide: BY {identifierTextAhead("SOURCE", "TARGET")}? Identifier;
mergeBranchPredicate: AND valueExpression?;
mergeUpdate: UPDATE SET setClauseList mergeActionWhere? mergeDeleteWhere?;
mergeDelete: DELETE;
mergeDeleteWhere: DELETE mergeActionWhere;
mergeInsert: INSERT (LeftParen insertColumnList RightParen)? (tableValueConstructor | DEFAULT VALUES)? mergeActionWhere?;
mergeActionWhere: WHERE valueExpression?;
mergeDoNothing: DO {identifierTextAhead("NOTHING")}? Identifier;

dmlReturningClause: (RETURNING|RETURN) returningAliases? dmlResultItem (Comma dmlResultItem)* returningInto?;
returningAliases: WITH LeftParen returningAlias (Comma returningAlias)* RightParen;
returningAlias: (OLD|NEW) AS identifier;
returningInto: INTO returningTarget (Comma returningTarget)*;
returningTarget: variableExpression | parameterSpecification | qualifiedName;
dmlOutputClause: OUTPUT dmlOutputItem (Comma dmlOutputItem)* outputInto?;
outputInto: INTO tableName (LeftParen columnNameList RightParen)?;
dmlOutputItem: Dollar ACTION asClause? | dmlResultItem;
dmlResultItem: Asterisk | valueExpression asClause?;

// transactions
sqlTransactionStatement: (setTransactionStatement|setConstraintsModeStatement|commitStatement|rollbackStatement|
    savepointStatement|releaseSavepointStatement|lockTableStatement);
setTransactionStatement: SET TRANSACTION transactionMode (Comma transactionMode)*;
transactionMode: (isolationLevel|transactionAccessMode);
isolationLevel: ISOLATION LEVEL levelOfIsolation;
levelOfIsolation: (READ UNCOMMITTED|READ COMMITTED|REPEATABLE READ|SERIALIZABLE);
transactionAccessMode: (READ ONLY|READ WRITE);
setConstraintsModeStatement: SET CONSTRAINTS constraintNameList (DEFERRED|IMMEDIATE);
constraintNameList: (ALL|constraintName (Comma constraintName)*);
commitStatement: COMMIT (WORK)?;
rollbackStatement: ROLLBACK WORK? (rollbackToSavepoint | rollbackForce)?;
rollbackToSavepoint: TO SAVEPOINT? identifier;
rollbackForce: {identifierTextAhead("FORCE")}? Identifier StringLiteralContent;
savepointStatement: SAVEPOINT identifier;
releaseSavepointStatement: RELEASE SAVEPOINT identifier;
lockTableStatement: LOCK TABLE tableName (Comma tableName)* IN tableLockMode MODE tableLockWait?;
tableLockMode:
      ROW (tableLockShare | tableLockExclusive)
    | tableLockShare (ROW tableLockExclusive | UPDATE tableLockExclusive?)?
    | tableLockExclusive
    | {identifierTextAhead("ACCESS")}? Identifier (tableLockShare | tableLockExclusive);
tableLockShare: {identifierTextAhead("SHARE")}? Identifier;
tableLockExclusive: {identifierTextAhead("EXCLUSIVE")}? Identifier;
tableLockWait: {identifierTextAhead("NOWAIT")}? Identifier | {identifierTextAhead("WAIT")}? Identifier UnsignedInteger;

// session
sqlSessionStatement: (setCatalogStatement|setSchemaStatement|setNamesStatement|setSessionAuthorizationIdentifierStatement|
    setLocalTimeZoneStatement|setScopedTimeZoneStatement|setScopedSettingStatement|setIdentityInsertStatement|
    setTsqlToggleStatement|resetStatement|useStatement|alterSessionStatement|alterSystemStatement|branchSessionStatement|
    setBareSettingStatement|setBareListSettingStatement);
branchSessionStatement: (SESSION | {identifierTextAhead("BRANCH")}? Identifier)
    branchSessionAction branchSessionName? branchSessionOptions?;
branchSessionAction: DROP | {identifierTextAhead("START", "APPLY", "SHOW", "DESCRIBE")}? Identifier;
branchSessionName: branchSessionNamePart (Period branchSessionNamePart)?;
branchSessionNamePart: setIdentifier | StringLiteralContent | UnsignedInteger;
branchSessionOptions: WITH branchSessionOption (Comma branchSessionOption)*;
branchSessionOption: (setIdentifier | KEEP) EqualsOperator
    (setIdentifier | StringLiteralContent | UnsignedInteger | TRUE | FALSE | ON | NO);
alterSessionStatement: ALTER SESSION (
      SET alterParameterAssignment
    | {identifierTextAhead("ADVISE")}? Identifier (COMMIT | ROLLBACK | {identifierTextAhead("NOTHING")}? Identifier)
    | CLOSE DATABASE {identifierTextAhead("LINK")}? Identifier qualifiedName
    | alterEnableDisable (
          COMMIT IN PROCEDURE
        | {identifierTextAhead("GUARD")}? Identifier
        | alterParallelMode
    )
    | {identifierTextAhead("FORCE")}? Identifier alterParallelMode
        ({identifierTextAhead("PARALLEL")}? Identifier UnsignedInteger)?
    | alterResumableMode
);
alterEnableDisable: {identifierTextAhead("ENABLE", "DISABLE")}? Identifier;
alterParallelMode: {identifierTextAhead("PARALLEL")}? Identifier
    (QUERY | {identifierTextAhead("DML", "DDL")}? Identifier);
alterResumableMode:
      {identifierTextAhead("ENABLE")}? Identifier {identifierTextAhead("RESUMABLE")}? Identifier
          ({identifierTextAhead("TIMEOUT")}? Identifier UnsignedInteger)? (NAME characterStringLiteral)?
    | {identifierTextAhead("DISABLE")}? Identifier {identifierTextAhead("RESUMABLE")}? Identifier;
alterSystemStatement: ALTER {identifierTextAhead("SYSTEM")}? Identifier (
      SET alterParameterAssignment alterSystemParameterOption*
    | RESET (ALL | setScopedSettingTarget) alterSystemParameterOption*
    | alterEnableDisable (
          {identifierTextAhead("RESTRICTED")}? Identifier SESSION
        | {identifierTextAhead("DISTRIBUTED")}? Identifier {identifierTextAhead("RECOVERY")}? Identifier
    )
    | {identifierTextAhead("CHECKPOINT")}? Identifier (GLOBAL | LOCAL)?
    | {identifierTextAhead("ARCHIVE")}? Identifier {identifierTextAhead("LOG")}? Identifier
        (ALL | {identifierTextAhead("CURRENT", "NEXT")}? Identifier | (SEQUENCE | GROUP) UnsignedInteger)?
    | {identifierTextAhead("DUMP")}? Identifier {identifierTextAhead("ACTIVE")}? Identifier SESSION
        {identifierTextAhead("HISTORY")}? Identifier
    | {identifierTextAhead("FLUSH")}? Identifier {identifierTextAhead("BUFFER_CACHE", "SHARED_POOL", "FLASH_CACHE")}? Identifier
    | {identifierTextAhead("DISCONNECT", "KILL")}? Identifier SESSION characterStringLiteral
        (IMMEDIATE | {identifierTextAhead("POST_TRANSACTION")}? Identifier)?
    | {identifierTextAhead("SWITCH")}? Identifier {identifierTextAhead("LOGFILE")}? Identifier
    | {identifierTextAhead("QUIESCE")}? Identifier {identifierTextAhead("RESTRICTED")}? Identifier
    | {identifierTextAhead("SUSPEND", "RESUME", "UNQUIESCE", "SHUTDOWN", "REGISTER")}? Identifier
);
alterParameterAssignment: setScopedSettingTarget (TO | EqualsOperator)
    (DEFAULT | setScopedSettingValue (Comma setScopedSettingValue)*);
alterSystemParameterOption:
      {identifierTextAhead("SCOPE")}? Identifier EqualsOperator
          (BOTH | {identifierTextAhead("MEMORY", "SPFILE")}? Identifier)
    | {identifierTextAhead("SID", "COMMENT")}? Identifier EqualsOperator characterStringLiteral
    | DEFERRED;
setCatalogStatement: SET CATALOG (identifier|valueSpecification);
valueSpecification: (literal|generalValueSpecification|USER|CURRENT_USER|SESSION_USER|SYSTEM_USER);
setSchemaStatement: SET SCHEMA (identifier|valueSpecification);
setNamesStatement: SET NAMES (identifier|valueSpecification);
setSessionAuthorizationIdentifierStatement: SET SESSION AUTHORIZATION (valueSpecification | identifier);
setLocalTimeZoneStatement: SET TIME ZONE setTimeZoneValue;
setTimeZoneValue: (intervalValueExpression|LOCAL);
// A scope alone can be a client variable name. A server setting requires a separate target.
setScopedSettingStatement: {_input.LA(3) != AUTHORIZATION && !(_input.LA(3) == TIME && _input.LA(4) == ZONE)}?
    SET setSessionScope
    setScopedSettingTarget (TO | EqualsOperator)?
    (DEFAULT | setScopedSettingValue (Comma setScopedSettingValue)*);
setSessionScope: LOCAL | SESSION;
// With TO or no operator, this cannot be a bare client assignment using equals.
setBareSettingStatement: SET setScopedSettingTarget TO? (DEFAULT | setScopedSettingValue (Comma setScopedSettingValue)*);
// A comma followed by another value (not a new assignment) distinguishes this from a list of client assignments.
setBareListSettingStatement: {bareServerSettingListAhead()}? SET setBareEqualsAssignment
    (Comma setBareSubsequentEqualsAssignment)*;
setBareEqualsAssignment: setScopedSettingTarget EqualsOperator (DEFAULT | setBareSettingValueList);
setBareSubsequentEqualsAssignment: setIdentifier EqualsOperator (DEFAULT | setBareSettingValueList);
setBareSettingValueList: setScopedSettingValue ({!setAssignmentAfterComma(1)}? setBareListValue)*;
setBareListValue: Comma setScopedSettingValue;
setScopedSettingTarget: setIdentifier (Period setIdentifier)*;
setScopedSettingValue: ON | valueExpression;
setScopedTimeZoneStatement: SET setSessionScope TIME ZONE (setTimeZoneValue | DEFAULT);

setIdentityInsertStatement: {identifierTextAt(2, "IDENTITY_INSERT")}?
    SET Identifier setIdentityInsertTarget setTsqlToggleMode;
setIdentityInsertTarget:
    (database=setIdentifier (Period schema=setIdentifier? Period | DoublePeriod) | schema=setIdentifier Period)?
    table=setIdentifier;
setIdentifier: bareIdentifier | DelimitedIdentifier | Quotted;

setTsqlToggleStatement: {isTsqlProceduralSyntax()}? SET setTsqlToggleOption (Comma setTsqlToggleOption)* setTsqlToggleMode;
// SQL Server's option names as recognized by JSqlParser 5.4 SetStatement.OnOffOption.
setTsqlToggleOption: {identifierTextAhead(
    "QUOTED_IDENTIFIER", "CONCAT_NULL_YIELDS_NULL", "CURSOR_CLOSE_ON_COMMIT", "ARITHABORT", "ARITHIGNORE", "FMTONLY",
    "NOCOUNT", "NOEXEC", "NUMERIC_ROUNDABORT", "PARSEONLY", "ANSI_DEFAULTS", "ANSI_NULL_DFLT_OFF", "ANSI_NULL_DFLT_ON",
    "ANSI_NULLS", "ANSI_PADDING", "ANSI_WARNINGS", "FORCEPLAN", "SHOWPLAN_ALL", "SHOWPLAN_TEXT", "SHOWPLAN_XML",
    "IMPLICIT_TRANSACTIONS", "REMOTE_PROC_TRANSACTIONS", "XACT_ABORT"
)}? Identifier;
// The mode ends the command; the root's trailing-word recovery must not accept a second mode.
setTsqlToggleMode: (ON | {identifierTextAhead("OFF")}? Identifier)
    {_input.LA(1) == Semicolon || _input.LA(1) == Token.EOF}?;

resetStatement: RESET (TIME ZONE | ALL | qualifiedName);
useStatement: USE SCHEMA? qualifiedName;

// utility statements
sqlUtilityStatement: truncateStatement | commentOnStatement | refreshMaterializedViewStatement | analyzeStatement
    | describeStatement | purgeStatement | showStatement | summarizeStatement | exasolImportStatement | exasolExportStatement;
truncateStatement: TRUNCATE TABLE? truncateTarget (Comma truncateTarget)* truncateIdentityMode? (CASCADE | RESTRICT)?;
truncateTarget: ONLY? tableName Asterisk?;
truncateIdentityMode: {identifierTextAhead("RESTART", "CONTINUE")}? Identifier {identifierTextAhead("IDENTITY")}? Identifier;
commentOnStatement: {identifierTextAhead("COMMENT")}? Identifier ON commentOnTarget IS (StringLiteralContent | NULL);
commentOnTarget: (TABLE | VIEW) tableName | COLUMN qualifiedName;
refreshMaterializedViewStatement: {identifierTextAhead("REFRESH")}? Identifier MATERIALIZED VIEW
    (CONCURRENTLY tableName (WITH refreshDataKeyword)? | tableName (WITH NO? refreshDataKeyword)?);
refreshDataKeyword: {identifierTextAhead("DATA")}? Identifier;
analyzeStatement: {identifierTextAhead("ANALYZE")}? Identifier analyzeModifier? TABLE? tableName (Comma tableName)* analyzeHistogramClause?;
analyzeModifier: LOCAL | {identifierTextAhead("NO_WRITE_TO_BINLOG")}? Identifier;
analyzeHistogramClause: (UPDATE | DROP) {identifierTextAhead("HISTOGRAM")}? Identifier ON
    qualifiedName (Comma qualifiedName)* analyzeHistogramBuckets?;
analyzeHistogramBuckets: WITH UnsignedInteger {identifierTextAhead("BUCKETS")}? Identifier;
describeStatement: (DESC | {identifierTextAhead("DESCRIBE")}? Identifier) tableName;
purgeStatement: {identifierTextAhead("PURGE")}? Identifier purgeTarget;
purgeTarget:
      TABLE tableName
    | INDEX qualifiedName
    | {identifierTextAhead("RECYCLEBIN", "DBA_RECYCLEBIN")}? Identifier
    | {identifierTextAhead("TABLESPACE")}? Identifier qualifiedName (USER authorizationIdentifier)?;
showStatement: {identifierTextAhead("SHOW")}? Identifier (showTables | showColumns | showIndex | showSetting);
showTables: showExtended? FULL? {identifierTextAhead("TABLES")}? Identifier showDatabase? showTableFilter?;
showExtended: {identifierTextAhead("EXTENDED")}? Identifier;
showDatabase: (FROM | IN) identifier;
showTableFilter: LIKE pattern | WHERE valueExpression;
showColumns: {identifierTextAhead("COLUMNS")}? Identifier FROM identifier;
showIndex: INDEX FROM identifier;
showSetting: {_input.LA(1) != INDEX && !identifierTextAhead("COLUMNS", "TABLES", "EXTENDED")}? (ALL | qualifiedName);
summarizeStatement: {identifierTextAhead("SUMMARIZE")}? Identifier (directSubqueryExpression | tableName);

// Exasol data transfer: these spellings remain ordinary identifiers outside the transfer rules.
exasolImportStatement: exasolImportKeyword
    (INTO (exasolTransferTableName exasolTransferColumnList? | exasolImportInlineTarget))?
    exasolImportSource;
exasolImportFromItem: {_input.LA(1) == LeftParen && identifierTextAt(2, "IMPORT")}?
    LeftParen exasolImportKeyword (INTO exasolImportInlineTarget)? exasolImportSource RightParen;
exasolImportKeyword: {identifierTextAhead("IMPORT")}? Identifier;
exasolImportInlineTarget: LeftParen exasolImportColumn (Comma exasolImportColumn)* RightParen;
exasolImportColumn: columnName dataType typeModifier* columnAttribute* | exasolImportLikeClause;
exasolImportLikeClause: LIKE exasolTransferTableName
    (LeftParen exasolImportLikeColumn (Comma exasolImportLikeColumn)* RightParen)? createTableLikeOption*;
exasolImportLikeColumn: exasolTransferColumnReference (AS? columnName)?
    | Asterisk | qualifiedSelectStar | derivedColumn;
exasolExportStatement: {identifierTextAhead("EXPORT")}? Identifier
    (exasolTransferTableName exasolTransferColumnList? | subquery) exasolExportDestination;
exasolTransferTableName: exasolTransferQualifiedName;
exasolTransferColumnReference: exasolTransferQualifiedName;
exasolTransferQualifiedName: identifier (Period identifier)*;
exasolTransferColumnList: LeftParen exasolTransferColumnReference (Comma exasolTransferColumnReference)* RightParen;

exasolImportSource: FROM (exasolDbmsImportSource | exasolFileImportSource | exasolTransferScript) exasolTransferErrors?;
exasolExportDestination: INTO (exasolDbmsExportDestination | exasolFileExportDestination | exasolTransferScript) exasolTransferErrors?;
exasolDbmsImportSource: exasolTransferDbmsType exasolTransferConnection
    (exasolTransferRemoteTable | exasolTransferSqlStatement+);
exasolDbmsExportDestination: exasolTransferDbmsType exasolTransferConnection
    (exasolTransferRemoteTable exasolDbmsDestinationOption* | exasolTransferSqlStatement);
exasolTransferDbmsType:
      {identifierTextAhead("EXA", "ORA")}? Identifier
    | {identifierTextAhead("JDBC")}? Identifier ({identifierTextAhead("DRIVER")}? Identifier EqualsOperator StringLiteralContent)?;
exasolTransferRemoteTable: TABLE exasolTransferTableName exasolTransferColumnList?;
exasolTransferSqlStatement: {identifierTextAhead("STATEMENT")}? Identifier StringLiteralContent;
exasolDbmsDestinationOption: REPLACE | TRUNCATE | {identifierTextAhead("CREATED")}? Identifier BY StringLiteralContent;

exasolTransferConnection: AT exasolTransferConnectionAddress exasolTransferCredentials? exasolCertificateVerification?;
exasolTransferCloudConnection: {identifierTextAt(2, "CLOUD")}? AT Identifier exasolTransferCloudStorage
    exasolTransferConnectionAddress exasolTransferCredentials?;
exasolTransferCloudStorage:
      {identifierTextAhead("NONE")}? Identifier
    | {identifierTextAhead("AZURE")}? Identifier {identifierTextAhead("BLOBSTORAGE")}? Identifier;
exasolTransferConnectionAddress: identifier | StringLiteralContent;
exasolTransferCredentials: USER StringLiteralContent {identifierTextAhead("IDENTIFIED")}? Identifier BY StringLiteralContent;
exasolCertificateVerification:
      (IGNORE | {identifierTextAhead("VERIFY")}? Identifier) {identifierTextAhead("CERTIFICATE")}? Identifier exasolTransferPublicKey?
    | exasolTransferPublicKey;
exasolTransferPublicKey: {identifierTextAhead("PUBLIC")}? Identifier KEY StringLiteralContent;

exasolFileImportSource: exasolTransferFileLocation
    (LeftParen (exasolCsvImportColumn (Comma exasolCsvImportColumn)* | exasolFbvImportColumn (Comma? exasolFbvImportColumn)*) RightParen)?
    exasolFileImportOption* exasolCertificateVerification?;
exasolFileExportDestination: exasolTransferFileLocation
    (LeftParen (exasolCsvExportColumn (Comma exasolCsvExportColumn)* | exasolFbvColumn (Comma? exasolFbvColumn)*) RightParen)?
    exasolFileExportOption* exasolCertificateVerification?;
exasolTransferFileLocation:
      exasolLocalTransfer exasolTransferFileType exasolTransferFile+
    | exasolTransferFileType exasolConnectionFileGroup+;
exasolTransferFileType: exasolCsvFileType | {identifierTextAhead("FBV")}? Identifier;
exasolCsvFileType: {identifierTextAhead("CSV")}? Identifier;
exasolLocalTransfer: LOCAL ({identifierTextAhead("SECURE")}? Identifier)?;
exasolConnectionFileGroup: (exasolTransferCloudConnection | exasolTransferConnection) exasolTransferFile+;
exasolTransferFile: {identifierTextAhead("FILE")}? Identifier StringLiteralContent;
exasolCsvImportColumn: exasolCsvColumnRange | UnsignedInteger exasolTransferFormat?;
exasolCsvExportColumn: exasolCsvColumnRange | UnsignedInteger exasolTransferFormat? exasolTransferDelimit?;
exasolCsvColumnRange:
      UnsignedInteger DoublePeriod UnsignedInteger
    | {exasolCompactCsvRangeAhead()}? DecimalLiteral (DecimalTrailingLiteral | Period UnsignedInteger);
exasolFbvImportColumn: exasolFbvColumn | {identifierTextAhead("START")}? Identifier EqualsOperator UnsignedInteger;
exasolFbvColumn:
      SIZE EqualsOperator UnsignedInteger
    | exasolTransferFormat
    | {identifierTextAhead("PADDING")}? Identifier EqualsOperator StringLiteralContent
    | {identifierTextAhead("ALIGN")}? Identifier EqualsOperator (LEFT | RIGHT);
exasolTransferFormat: FORMAT EqualsOperator StringLiteralContent;
exasolTransferDelimit: {identifierTextAhead("DELIMIT")}? Identifier EqualsOperator
    {identifierTextAhead("ALWAYS", "NEVER", "AUTO")}? Identifier;
exasolFileImportOption:
      (TRIM | {identifierTextAhead("LTRIM", "RTRIM")}? Identifier)
    | {identifierTextAhead("SKIP")}? Identifier EqualsOperator UnsignedInteger
    | ROW SIZE EqualsOperator UnsignedInteger
    | exasolFileCommonOption;
exasolFileExportOption:
      REPLACE | TRUNCATE | WITH COLUMN NAMES | BOOLEAN EqualsOperator StringLiteralContent
    | exasolTransferDelimit | exasolFileCommonOption;
exasolFileCommonOption:
      (NULL | {identifierTextAhead("ENCODING")}? Identifier) EqualsOperator StringLiteralContent
    | ROW SEPARATOR EqualsOperator StringLiteralContent
    | COLUMN (SEPARATOR | {identifierTextAhead("DELIMITER")}? Identifier) EqualsOperator StringLiteralContent;

exasolTransferScript: {identifierTextAhead("SCRIPT")}? Identifier exasolTransferTableName exasolTransferConnection?
    (WITH exasolTransferScriptProperty+)?;
exasolTransferScriptProperty: identifier EqualsOperator StringLiteralContent;
exasolTransferErrors:
      {identifierTextAhead("ERRORS")}? Identifier INTO exasolTransferErrorDestination
      (LeftParen valueExpression RightParen)? (REPLACE | TRUNCATE)? exasolTransferRejectLimit?
    | exasolTransferRejectLimit;
exasolTransferErrorDestination:
      (exasolLocalTransfer exasolCsvFileType | exasolCsvFileType (exasolTransferCloudConnection | exasolTransferConnection))
      exasolTransferFile
    | exasolTransferTableName;
exasolTransferRejectLimit: {identifierTextAhead("REJECT")}? Identifier LIMIT
    (UnsignedInteger | {identifierTextAhead("UNLIMITED")}? Identifier) ({identifierTextAhead("ERRORS")}? Identifier)?;

callStatement:
      CALL ((qualifiedName | callOmittedSchemaName) callStatementParams? | {_input.LA(1) == LeftParen}? callStatementParams)?
    | (EXEC | EXECUTE) (FUNCTION | PROCEDURE)? (qualifiedName | callOmittedSchemaName)?
        ({_input.LA(1) == LeftParen}? callStatementParams | executeArgumentList)?;
// The omitted schema is part of the name; a colon instead starts a bind argument.
callOmittedSchemaName: identifier (Period identifier)* DoublePeriod identifier (Period identifier)*;
callStatementParams:
      LeftParen (rowValueConstructorElement (Comma rowValueConstructorElement)*)? RightParen?
    | {_input.LA(1) != LeftParen}? executeArgumentList;
executeArgumentList: executeArgument (Comma executeArgument)*;
// Check the full operand after any named assignment and keep an invalid or repeated suffix out of tail recovery.
executeArgument: (BatchVariableName EqualsOperator)? operand=rowValueConstructorElement
    ({isExecuteOutputOperand($operand.start)}? executeOutputMode)? {!executeOutputModeAhead()}?;
executeOutputMode: OUTPUT | {identifierTextAhead("OUT")}? Identifier;

// unknown keyword, data type or function name
anyWord: actualIdentifier;
anyValue: rowValueConstructorElement;
anyWordWithAnyValue: anyWord anyValue;
anyProperty: LeftParen (anyValue (Comma anyValue)*) RightParen;
anyWordsWithProperty: ({!queryTailKeywordAhead()}? anyWord)+ anyProperty?;
// Keep tail introducers out of the first token of speculative property recovery.
recoveryPropertyName: Identifier|nonReserved|DelimitedIdentifier|Quotted|BatchVariableName;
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
anyUnexpected: ((~(LeftParen|RightParen|Period|Semicolon|Comma|PipeArrow|
  THEN|WHEN|END|ELSE|ELSEIF|ELSIF|GROUP|HAVING|QUALIFY|WINDOW|UNION|EXCEPT|MINUS|WITH|INTERSECT|ORDER|ON|USING|WHERE|INTO|FROM|LIMIT|OFFSET|FETCH
   |RETURNING|RETURN|OUTPUT|OPTION|PREFERRING|FOR|OPTIMIZE|EMIT|PROCEDURE|LATERAL|GLOBAL|Identifier
))|({!clickHouseSelectBoundaryAhead()}? Identifier)|({!queryTailKeywordAhead()}? (FOR|OPTIMIZE))
   |({!emitClauseAhead()}? EMIT)|({!procedureAnalyseAhead()}? PROCEDURE)
   |({_input.LA(2) != VIEW}? LATERAL)
   |({!clickHouseGlobalJoinAhead()}? GLOBAL)
  |(identifier Period)|(LeftParen anyUnexpected* RightParen))+;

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
    CATCH | CLOSE | CURSOR | DEALLOCATE | DEFINER | EACH | ELSIF | FETCH | FIRST | HANDLER |
    INSTEAD | LANGUAGE | LAST | NEXT | OPEN | PROC | RECREATE | RELATIVE |
    NEW | OLD | REFERENCING | RETURN | RETURNS | ROW | SIGNAL | TRIGGER | TRY | EXPLAIN | QUALIFY | WINDOW | QUERY | PLAN |
    CURRENT | DENSE_RANK | EXCLUDE | FOLLOWING | GROUPS | KEEP | NULLS | OTHERS | PRECEDING | UNBOUNDED
    | ERROR | IGNORE | OVERFLOW | RESPECT | TRUNCATE | AGAINST | ASYMMETRIC | BOOLEAN | EXPANSION
    | ISNULL | MODE | SIMILAR | SYMMETRIC | CONNECT_BY_ROOT
    | XOR | RLIKE | MEMBER | MATCH_ANY | MATCH_ALL | MATCH_PHRASE | MATCH_PHRASE_PREFIX | MATCH_PHRASE_EDGE | MATCH_REGEXP
    | INCLUDES | EXCLUDES | MERGE | MATCHED | OUTPUT | UPSERT | BULK | MINUS | SAVEPOINT | RELEASE | LOCK | RESET | USE | OPTIMIZE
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
     this.getInputStream().LA(1) != SQLStandardLexer.TRIGGER &&
     this.getInputStream().LA(1) != SQLStandardLexer.ROLE &&
     this.getInputStream().LA(1) != SQLStandardLexer.USER &&
     !(identifierTextAhead("PUBLIC") && _input.LA(2) == SYNONYM) &&
      !identifierTextAhead("EXTENSION", "PUBLICATION", "SUBSCRIPTION")}? anyWord;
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

createTriggerStatement:
      CREATE CONSTRAINT TRIGGER qualifiedName AFTER triggerEventList
        // Keep ON in the existing header node so trigger recognition still sees the target table.
        {_input.LA(1) == ON}? triggerHeaderPart triggerConstraintFromClause? constraintAttributes?
        triggerConstraintRowOrientation triggerWhenClause?
        {_input.LA(1) == EXECUTE && (_input.LA(2) == FUNCTION || _input.LA(2) == PROCEDURE)}? triggerBody
    | (CREATE (OR (REPLACE|ALTER))?|RECREATE)
        (mysqlTriggerDefiner | {_input.LA(1) != DEFINER || _input.LA(2) != EqualsOperator}? routineCreateModifier)*
        TRIGGER (IF NOT EXISTS)? qualifiedName triggerHeaderPart* triggerBody?;
alterTriggerStatement: ALTER TRIGGER ifExistsSpec? qualifiedName triggerHeaderPart* (triggerBody|ddlStatementTail)?;
dropTriggerStatement: DROP TRIGGER ifExistsSpec? qualifiedName (ON tableName)? (Comma qualifiedName (ON tableName)?)* dropBehaviour?;
triggerHeaderPart: (BEFORE|AFTER|INSTEAD OF) triggerEventList?
    | ON tableName
    | FOR (EACH ROW mysqlTriggerOrder? | ROW | EACH? triggerStatementOrientation
        | {_input.LA(2) == Period || (_input.LA(1) != ROW && !identifierTextAhead("STATEMENT"))}? tableName)
    | REFERENCING triggerTransition+ | triggerWhenClause | anyWord | routineSignature;
triggerEventList: triggerEvent (OR triggerEvent)*;
triggerEvent: INSERT|UPDATE (OF columnNameList)?|DELETE|TRUNCATE|TRIGGER|anyWord;
triggerTransition: (NEW|OLD) (ROW|TABLE)? AS? identifier;
triggerConstraintFromClause: FROM tableName;
triggerConstraintRowOrientation: FOR EACH? ROW;
triggerStatementOrientation: {identifierTextAhead("STATEMENT")}? Identifier;
triggerWhenClause: WHEN LeftParen valueExpression RightParen;

mysqlTriggerDefiner: mysqlDefiner;
mysqlDefiner: DEFINER EqualsOperator (CURRENT_USER LeftParen RightParen | triggerDefinerAccountPart triggerDefinerHost?);
triggerDefinerAccountPart: qualifiedName | StringLiteralContent;
// The lexer already combines @ and a bare host name into a single token.
triggerDefinerHost: At triggerDefinerAccountPart | BatchVariableName;
mysqlTriggerOrder: {identifierTextAhead("FOLLOWS", "PRECEDES")}? Identifier qualifiedName;
triggerBody: (AS|IS)? (dollarQuotedBody|characterStringLiteral|firebirdBlock|proceduralTryCatch|proceduralBlock
    |callStatement|triggerSetStatement|routineBodyTokens);
triggerSetStatement: SET triggerRowAssignment (Comma triggerRowAssignment)*;
triggerRowAssignment: NEW Period identifier EqualsOperator valueExpression;

anonymousBlockStatement: DO (
      anonymousBlockLanguage (dollarQuotedBody | characterStringLiteral | proceduralBlock)?
    | (dollarQuotedBody | characterStringLiteral | proceduralBlock) anonymousBlockLanguage?
)?
    | EXECUTE BLOCK routineSignature? (RETURNS routineSignature)? (AS|IS)? (firebirdBlock|proceduralBlock)?
    | proceduralBlock;
anonymousBlockLanguage: LANGUAGE anyWord;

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
    |callStatement|variableAssignmentStatement|oracleBlockStatement|proceduralStatementTokens;
oracleBlockStatement: oracleBlockAssignment | oracleBlockNullStatement
    | {oracleBlockStatementsSupported}? oracleBlockImplicitCall;
oracleBlockAssignment: (qualifiedName | namedParameter) Colon EqualsOperator valueExpression;
oracleBlockNullStatement: NULL;
oracleBlockImplicitCall: {_input.LA(1) != RETURN && !identifierTextAhead("RAISE", "GOTO", "EXIT", "CONTINUE")}?
    qualifiedName (LeftParen (rowValueConstructorElement (Comma rowValueConstructorElement)*)? RightParen)?
    {_input.LA(1) == Semicolon}?;
localRoutineDeclaration: (FUNCTION|PROCEDURE|PROC) qualifiedName routineDefinition;
topLevelTsqlIf: {isTsqlProceduralSyntax()}? proceduralIf;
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
proceduralExceptionSection: EXCEPTION (
      {oracleBlockStatementsSupported}? oracleExceptionHandler+
    | {!oracleBlockStatementsSupported}? (WHEN proceduralCondition THEN proceduralStatements)+
);
oracleExceptionHandler: WHEN oracleExceptionName (OR oracleExceptionName)* THEN proceduralStatements;
oracleExceptionName: OTHERS | qualifiedName;
proceduralCondition: (~(THEN|DO|LOOP|Semicolon|BEGIN|DECLARE|END|ELSE|ELSEIF|ELSIF|EXCEPTION))+;
// Structured statement starts must not also enter the unknown-statement fallback.
proceduralStatementTokens: ~(Semicolon|Period|BEGIN|DECLARE|END|ELSE|ELSEIF|ELSIF|THEN|WHEN|IF|CASE|LOOP|WHILE|FOR|REPEAT|UNTIL|EXCEPTION|
    SELECT|WITH|INSERT|UPDATE|DELETE|MERGE|CALL|EXEC|EXECUTE|OPEN|FETCH|CLOSE|DEALLOCATE|FUNCTION|PROCEDURE|PROC)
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
localRelationDeclaration: DECLARE cursorName AS? TABLE tableElementList[false]?
    | DECLARE (GLOBAL|LOCAL)? (TEMPORARY|TEMP) TABLE (IF NOT EXISTS)? tableName? tableElementList[false]?;
localVariableDeclaration: DECLARE? VARIABLE? (
    localTypedVariable (Comma localTypedVariable)*
    | identifier (Comma identifier)+ localVariableType? (DEFAULT valueExpression)?
    | identifier (DEFAULT valueExpression)?
);
// Native conditions have no permissive anyUnexpected tail: otherwise BEGIN/SELECT can become part of the condition.
nativeProceduralCondition: valueExpression;
firebirdBlock: {isFirebirdProceduralSyntax()}?
    ({this.getInputStream().LA(1) == SQLStandardLexer.DECLARE}? localVariableDeclaration Semicolon)* proceduralBlock;
localTypedVariable: identifier (AS localVariableType? | localVariableType)
    ((Colon? EqualsOperator|DEFAULT) valueExpression)?;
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
routineReturnClause: (RETURNS|RETURN) (
    routineTableReturnDefinition | TABLE routineResultList
    | routineInlineTableReturn | routineResultList | dataType
)?;
routineTableReturnDefinition: BatchVariableName TABLE tableElementList[false];
routineInlineTableReturn: TABLE;
routineResultList: LeftParen (routineResultField (Comma routineResultField?)* )? RightParen?;
routineResultField: {namedRoutineArgumentAhead()}? identifier dataType typeModifier* | dataType typeModifier*;
routineTrailing: routineBody routineDefinitionExtension*;
// A declaration section cannot consume the BEGIN block it is supposed to precede.
proceduralDeclaration: oracleRestrictedVariableDeclaration|localVariableDeclaration|cursorDeclaration|localRelationDeclaration|localRoutineDeclaration;
oracleRestrictedVariableDeclaration: identifier
    (oracleConstantKeyword localVariableType columnConstraintNotNull? | localVariableType columnConstraintNotNull)
    (Colon EqualsOperator | DEFAULT) valueExpression;
oracleConstantKeyword: {identifierTextAhead("CONSTANT")}? Identifier;
explainStatement: EXPLAIN (explainOption* explainableSqlQueryBody | explainOption* explainTarget);
explainOption: QUERY PLAN                        // SQLite
    | PLAN FOR?                                 // Oracle, DB2, HANA, ClickHouse
    | FOR (SCHEMA|DATABASE) identifier          // MySQL
    | FOR                                       // Oracle, DB2, HANA, H2
    | SET anyWord EqualsOperator explainOptionValue // Oracle, DB2
    | INTO (qualifiedName|variableExpression)  // Oracle, MySQL
    | USING anyWord                             // Snowflake
    | explainOptionList
    | explainOptionItem;
explainOptionItem: explainNamedOption | anyWord (EqualsOperator? explainOptionValue)?;
explainOptionList: LeftParen (explainOptionItem (Comma explainOptionItem?)* | Comma)? RightParen;
explainNamedOption:
      {identifierTextAhead("VERBOSE") && identifierTextAt(2, "JSON")}? Identifier explainFormatName
    | {identifierTextAhead("ANALYZE", "VERBOSE", "COSTS", "BUFFERS", "TIMING", "SUMMARY", "SETTINGS", "WAL",
          "GENERIC_PLAN", "MEMORY")}? Identifier explainBooleanValue?
    | FORMAT EqualsOperator? explainFormatName?
    | {identifierTextAhead("SERIALIZE")}? Identifier (BINARY | {identifierTextAhead("NONE", "TEXT")}? Identifier)?;
explainFormatName: {identifierTextAhead("TEXT", "XML", "JSON", "YAML")}? Identifier;
explainBooleanValue:
      TRUE | FALSE | ON | {identifierTextAhead("OFF")}? Identifier
    | UnsignedInteger;
explainOptionValue: anyWord|literal|TRUE|FALSE|ON;
explainTarget: qualifiedName (identifier|StringLiteralContent|Asterisk)? // EXPLAIN table [column or wildcard]
    | FOR anyWord UnsignedInteger;              // MySQL/MariaDB/TiDB FOR CONNECTION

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

dialectKnownValueNameStart: Identifier|nonReserved|FOR|FUNCTION|OPTION|PREFERRING|TABLE|WITH;

// Keep unsupported suffixes and malformed arguments in the special-value node for semantic diagnostics.
dialectKnownValuePrecision: LeftParen (UnsignedInteger | anyValue (Comma anyValue)*)? RightParen;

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
