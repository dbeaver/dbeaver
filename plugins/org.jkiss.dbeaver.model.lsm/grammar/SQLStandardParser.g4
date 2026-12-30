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

    private boolean tokenAt(int offset, int... types) {
        int token = _input.LA(offset);
        for (int type : types) {
            if (token == type) {
                return true;
            }
        }
        return false;
    }

    private boolean jdbcDatetimeKindAhead() {
        // These short JDBC markers are ordinary identifiers outside a JDBC escape.
        Token token = _input.LT(1);
        return token.getType() == Identifier && switch (token.getText().toLowerCase(Locale.ROOT)) {
            case "d", "t", "ts" -> true;
            default -> false;
        };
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
        return action == USE || action == IGNORE || tokenAt(offset, FORCE, SHOW);
    }

    private boolean joinModifierAhead() {
        return ((_input.LA(1) == ASOF) && switch (_input.LA(2)) {
            case JOIN, INNER, LEFT, RIGHT, FULL, OUTER -> true;
            default -> false;
        }) || (_input.LA(2) == JOIN && (_input.LA(1) == LOOP || _input.LA(1) == MERGE
            || tokenAt(1, HASH, REMOTE))) || clickHouseGlobalJoinAhead() || clickHouseArrayJoinAhead();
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
        if ((_input.LA(1) == PIVOT)) {
            opening = (_input.LA(2) == XML) ? 3 : 2;
        } else if ((_input.LA(1) == UNPIVOT)) {
            opening = ((_input.LA(2) == INCLUDE) || _input.LA(2) == EXCLUDE) && _input.LA(3) == NULLS ? 4 : 2;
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
        if (_input.LA(2) == DUPLICATE) {
            return _input.LA(3) == KEY && _input.LA(4) == UPDATE;
        }
        if (_input.LA(2) != CONFLICT) {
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
            default -> isContextualWordToken(type);
        };
    }

    public static boolean isContextualWordToken(int type) {
        return _ATN.nextTokens(_ATN.ruleToStartState[RULE_contextualWord]).contains(type);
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
        return _input.LA(1) == OUTPUT || (_input.LA(1) == OUT);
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
            default -> (_input.LA(2) == Identifier || isContextualWordToken(_input.LA(2))) && selectHeaderItemFollows(3);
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
        return _input.LA(1) == INTO && (_input.LA(2) == OUTFILE || _input.LA(2) == DUMPFILE)
            && _input.LA(3) == StringLiteralContent;
    }

    private boolean procedureAnalyseAhead() {
        return _input.LA(1) == PROCEDURE && _input.LA(2) == ANALYSE && _input.LA(3) == LeftParen;
    }

    private boolean oracleHierarchyClauseAhead() {
        return ((_input.LA(1) == START) && _input.LA(2) == WITH)
            || ((_input.LA(1) == CONNECT) && _input.LA(2) == BY);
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
        return this.clickHouseSelectModifiersSupported && (_input.LA(1) == FINAL)
            && _input.LA(2) != LeftParen && _input.LA(2) != Period;
    }

    private boolean clickHousePrewhereAhead() {
        if (!this.clickHouseSelectModifiersSupported || !(_input.LA(1) == PREWHERE)) {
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
        return (_input.LA(offset) == SETTINGS)
            && _input.LA(offset + 2) == EqualsOperator;
    }

    private boolean clickHouseInterpolateAhead() {
        return clickHouseSelectModifiersSupported && (_input.LA(1) == INTERPOLATE);
    }

    private boolean clickHouseSelectBoundaryAhead() {
        return clickHouseFinalAhead() || clickHousePrewhereAhead() || clickHouseSettingsAt(1);
    }

    private boolean queryLockModeAt(int offset) {
        return switch (_input.LA(offset)) {
            case UPDATE, SHARE -> true;
            case NO -> _input.LA(offset + 1) == KEY && _input.LA(offset + 2) == UPDATE;
            case KEY -> _input.LA(offset + 1) == SHARE;
            case READ, FETCH -> _input.LA(offset + 1) == ONLY;
            default -> false;
        };
    }

    private boolean queryOutputFormatAt(int offset) {
        return tokenAt(offset, BROWSE, XML, JSON);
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
                    if (!isContextualWordToken(_input.LA(i))) {
                        return false;
                    }
            }
        }
    }

    private boolean queryIsolationLevelAt(int offset) {
        return tokenAt(offset, UR, RS, RR, CS);
    }

    private boolean tableTemporalBeforeAliasAhead() {
        // These keywords can also introduce ordinary aliases, including alias column lists.
        return switch (_input.LA(1)) {
            case AT -> snowflakeTemporalArgumentAhead()
                && (_input.LA(3) == TIMESTAMP || _input.LA(3) == OFFSET || tokenAt(3, STATEMENT, STREAM));
            case BEFORE -> snowflakeTemporalArgumentAhead() && (_input.LA(3) == STATEMENT);
            case CHANGES -> snowflakeTemporalArgumentAhead() && (_input.LA(3) == INFORMATION);
            default -> tokenAt(1, VERSION, SYSTEM_VERSION) && _input.LA(2) == AS && _input.LA(3) == OF;
        };
    }

    private boolean snowflakeTemporalArgumentAhead() {
        return _input.LA(2) == LeftParen && _input.LA(4) == NamedArgumentArrow;
    }

    private boolean tableSystemTimeAsOfAhead() {
        return _input.LA(1) == FOR && (_input.LA(2) == SYSTEM_TIME)
            && _input.LA(3) == AS && _input.LA(4) == OF;
    }

    private boolean tableSampleClauseAhead() {
        if (_input.LA(1) == USING) {
            return (_input.LA(2) == SAMPLE) && tokenAt(3, SYSTEM, BERNOULLI);
        }
        if ((_input.LA(1) == TABLESAMPLE)) {
            return tokenAt(2, SYSTEM, BERNOULLI);
        }
        if (!(_input.LA(1) == SAMPLE)) {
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
                return _input.LA(offset + 1) != RightParen || (_input.LA(following) == PLUS)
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
        return _input.LA(offset) == FOR && (_input.LA(offset + 1) == PORTION) && _input.LA(offset + 2) == OF;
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
            default -> operand == offset + 1 && (_input.LA(operand) == STRICT) && _input.LA(operand + 1) == CORRESPONDING;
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
        return _input.LA(offset) == CHANGES || (_input.LA(offset) == FINAL);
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
jdbcDatetimeEscape: LeftBrace {jdbcDatetimeKindAhead()}? Identifier StringLiteralContent RightBrace;
// intervalLiteral: INTERVAL sign? StringLiteralContent intervalQualifier;
intervalLiteral: INTERVAL sign? valueExpressionPrimary intervalQualifier?;

// identifiers
characterSetSpecification: qualifiedName;
characterSetName: qualifiedName;
schemaName: qualifiedName;

// Keep a trailing dot in the name so resolution and completion can use the written prefix.
qualifiedName: identifier (Period identifier)* Period??;
identifier: (Introducer characterSetSpecification)? actualIdentifier;
actualIdentifier: bareIdentifier|DelimitedIdentifier|Quotted|BatchVariableName;
// Query tail introducers remain legal names, but do not start property recovery.
bareIdentifier: Identifier|nonReserved|FOR|OPTION|PREFERRING;

// data types
dataType: (arrayType|datetimeType|intervalType
    | {googleSqlConstructors}? (googleSqlStructType|googleSqlArrayType|rangeLiteralType)
    | XML xmlTypeModifier
    | VARCHAR2 oracleCharacterLength
    | (BLOB | CLOB | NCLOB) largeObjectLength (CHARACTER SET characterSetSpecification)?
    | largeObjectTypeName largeObjectLength? (CHARACTER SET characterSetSpecification)?
    | NATIONAL (CHARACTER|CHAR) VARYING? typeArguments? (CHARACTER SET characterSetSpecification)?
    | (qualifiedName|CHARACTER) typeModifier* typeArguments? (CHARACTER SET characterSetSpecification)?);
// A SQL Server XML type argument names a schema collection, optionally qualified by content kind.
xmlTypeModifier: LeftParen (CONTENT|DOCUMENT)? qualifiedName RightParen;
oracleCharacterLength: LeftParen UnsignedInteger (CHAR|BYTE) RightParen;
largeObjectTypeName: (BINARY|NATIONAL? (CHARACTER|CHAR)|NCHAR) LARGE OBJECT;
largeObjectLength: LeftParen UnsignedInteger (K_WORD | M_WORD | G_WORD)? RightParen;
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
// Unlike an object name under edit, a typed literal prefix must end in an identifier.
qualifiedTypedLiteralName: identifier (Period identifier)*;
typedLiteralPrecision: LeftParen UnsignedInteger RightParen;
typedLiteralTypeModifiers: LeftParen valueExpression (Comma valueExpression)* RightParen;

// column definition
columnDefinition: columnName dataType typeModifier* columnAttribute* anyWordWithAnyValue?;
columnName: identifier;
columnAttribute: defaultClause|onUpdateClause|columnConstraintDefinition|columnIdentityDefinition|columnSerialDefault;
columnIdentityDefinition: columnIdentityIntroducer columnIdentityGeneration AS columnIdentityKeyword columnIdentityOptions?;
columnIdentityIntroducer: GENERATED | SERIAL;
columnIdentityGeneration: ALWAYS | BY DEFAULT;
columnIdentityKeyword: IDENTITY;
columnIdentityOptions: LeftParen sequenceOption+ RightParen;
columnSerialDefault: SERIAL DEFAULT VALUE;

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
matchType: FULL | PARTIAL | SIMPLE;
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
    SEARCH (BREADTH | DEPTH)
    FIRST BY columnNameList SET columnName;
cteCycleClause:
    CYCLE columnNameList SET columnName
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
selectSkipClause: {selectPrefixBoundAhead()}? SKIP_WORD selectPrefixBound;
selectFirstClause: {selectPrefixBoundAhead()}? (FIRST | LIMIT) selectPrefixBound;
selectPrefixBound: UnsignedInteger | plainIdentifier | QuestionMark;
selectMySqlModifier: {selectMySqlModifierAhead()}? (SQL_CACHE | SQL_CALC_FOUND_ROWS | SQL_NO_CACHE);
selectValueShape: AS (STRUCT | VALUE);
setQuantifier: distinctOnClause | distinctRowClause | ALL | UNIQUE;
distinctRowClause: {selectMySqlModifierAhead()}? DISTINCTROW;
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
oracleStartWithClause: START WITH valueExpression;
oracleConnectByClause: CONNECT BY oracleConnectNoCycle? valueExpression;
oracleConnectNoCycle: NOCYCLE;
streamingWindowClause: WINDOW (
      HOPPING LeftParen SIZE streamingWindowDuration Comma ADVANCE BY streamingWindowDuration
    | SESSION LeftParen streamingWindowDuration
    | TUMBLING LeftParen SIZE streamingWindowDuration
) (Comma streamingWindowGracePeriod)? RightParen;
streamingWindowGracePeriod: GRACE PERIOD
    streamingWindowDuration;
streamingWindowDuration: unsignedNumericLiteral (DAY|HOUR|MINUTE|SECOND|(MILLISECOND | MILLISECONDS | SECONDS | MINUTES | HOURS | DAYS));
emitChangesClause: EMIT (CHANGES | emitFinalMode);
emitFinalMode: FINAL;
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
clickHouseSettingsClause: {clickHouseSettingsAt(1)}? SETTINGS clickHouseSettingAssignment (Comma clickHouseSettingAssignment)*;
clickHouseSettingAssignment: identifier EqualsOperator (DEFAULT | valueExpression)?;
queryLockClause: FOR queryLockMode (OF qualifiedName (Comma qualifiedName)*)?
    (WAIT UnsignedInteger)? (NOWAIT | SKIP_WORD LOCKED)?;
queryLockMode: UPDATE | queryShareKeyword | NO KEY UPDATE | KEY queryShareKeyword | READ ONLY | FETCH ONLY;
queryShareKeyword: SHARE;
queryIsolationClause: WITH (UR | RS | RR | CS);
queryOptimizeClause: OPTIMIZE FOR UnsignedInteger ROWS;
queryOptionClause: OPTION LeftParen queryOptionHint (Comma queryOptionHint)* RightParen;
queryOptionHint: queryOptionHintWord+
    (EqualsOperator valueExpression
    | LeftParen queryOptionHintParameter (Comma queryOptionHintParameter)* RightParen
    | Dollar UnsignedInteger
    | {queryHintSpaceValueAhead()}? valueExpression)?;
queryOptionHintWord: JOIN | ORDER | UNION | EXCEPT | INTERSECT | TABLE | UNKNOWN | LOOP | anyWord;
queryOptionHintParameter: BatchVariableName UNKNOWN | Dollar UnsignedInteger | valueExpression;
queryFormatClause: FOR (BROWSE | queryXmlFormat | queryJsonFormat);
queryXmlFormat: XML
    (queryXmlRawOrAuto (Comma (queryXmlCommonOption | queryXmlDataOption | queryXmlSchemaOption | queryXmlElementsOption))*
    | EXPLICIT (Comma (queryXmlCommonOption | queryXmlDataOption))*
    | PATH queryFormatName? (Comma (queryXmlCommonOption | queryXmlElementsOption))*);
queryXmlRawOrAuto: RAW queryFormatName? | AUTO;
queryXmlCommonOption: BINARY BASE64 | TYPE | queryFormatRoot;
queryXmlDataOption: XMLDATA;
queryXmlSchemaOption: XMLSCHEMA queryFormatName?;
queryXmlElementsOption: ELEMENTS (XSINIL | ABSENT)?;
queryJsonFormat: JSON (AUTO | PATH)
    (Comma (queryFormatRoot | (INCLUDE_NULL_VALUES | WITHOUT_ARRAY_WRAPPER)))*;
queryFormatRoot: ROOT queryFormatName?;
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
pipeExtendStage: PipeArrow EXTEND pipeSelectList;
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
pipeAggregateStage: PipeArrow AGGREGATE pipeAggregateList pipeAggregateGroupBy?;
pipeAggregateGroupBy: GROUP (AND ORDER)? BY pipeAggregateList;
pipeAggregateList: pipeAggregateItem (Comma pipeAggregateItem)*;
pipeAggregateItem: pipeSelectItem (orderingSpecification nullOrdering?)?;
pipeJoinStage: PipeArrow join=pipeJoinOperation {pipeJoinHasSource($join.ctx)}?;
pipeJoinOperation: naturalJoinTerm | crossJoinTerm | applyJoinTerm | clickHouseArrayJoinTerm;
pipeSetOperationStage: PipeArrow (UNION | INTERSECT | EXCEPT) (ALL | DISTINCT)? correspondingSpec?
    pipeParenthesizedSeed (Comma pipeParenthesizedSeed)*;
pipeCallStage: PipeArrow CALL (jsonTableSource | xmlTableSource | rowsFromTableFunction | functionCallExpression)
    tableFunctionOrdinality? correlationSpecification?;
pipeSampleStage: PipeArrow TABLESAMPLE
    SYSTEM LeftParen unsignedNumericLiteral PERCENT RightParen;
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
pivotXmlClause: pivotKeyword XML LeftParen
    pivotAggregateList pivotForClause IN LeftParen (pivotXmlAny | directSubqueryExpression | pivotInList) RightParen RightParen;
pivotXmlAny: ANY;
unpivotClause: UNPIVOT unpivotNullMode? LeftParen
    pivotColumnList pivotForClause IN LeftParen pivotInList RightParen RightParen pivotResultAlias?;
unpivotNullMode: (INCLUDE | EXCLUDE) NULLS;
pivotKeyword: PIVOT;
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
tableFunctionOrdinality: WITH (OFFSET | ORDINALITY);
tableColumnOrdinality: FOR ORDINALITY;

// Keep these names contextual: a differently shaped call can still use the ordinary function grammar.
jsonTableSource: JSON_TABLE LeftParen
    valueExpression jsonTableFormat? (Comma jsonTableNamedPath)? jsonTablePassingClause?
    jsonTableOnError? jsonTableParsingType? jsonTableOnEmpty? jsonTableColumns jsonTablePlan? jsonTableOnError? RightParen;
jsonTableNamedPath: valueExpression (AS identifier)?;
jsonTableFormat: FORMAT JSON;
jsonTablePassingClause: PASSING jsonTablePassingArgument (Comma jsonTablePassingArgument)*;
jsonTablePassingArgument: valueExpression AS identifier;
jsonTableOnError: jsonTableResponse ON ERROR;
jsonTableOnEmpty: jsonTableResponse ON EMPTY;
jsonTableResponse: ERROR | EMPTY | TRUE | FALSE | NULL;
jsonTableParsingType: TYPE LeftParen (LAX | STRICT) RightParen;
jsonTableColumns: COLUMNS LeftParen
    (jsonTableColumnDefinition (Comma jsonTableColumnDefinition)*)? RightParen;
jsonTableColumnDefinition:
      jsonTableNestedColumn
    | {!(_input.LA(1) == NESTED)}? columnName (tableColumnOrdinality | jsonTableValueColumnOptions);
jsonTableNestedColumn: NESTED
    (PATH)? jsonTableNamedPath jsonTableColumns;
jsonTableValueColumnOptions: jsonTableColumnDataType? jsonTableColumnFormat? jsonTableScalars? EXISTS?
    jsonTableWrapper? tableColumnPath? jsonTableWrapper? jsonTableQuotes?
    jsonTableColumnOnEmpty? jsonTableColumnOnError? jsonTableColumnOnEmpty?;
// These option introducers can also be identifiers, but may not stand in for the omitted type.
jsonTableColumnDataType: {!tokenAt(1, ALLOW, DISALLOW, OMIT, PATH)
    && _input.LA(1) != FORMAT && _input.LA(1) != WITHOUT && _input.LA(1) != KEEP
    && _input.LA(1) != ERROR && _input.LA(1) != EMPTY && _input.LA(1) != TYPE && _input.LA(1) != FOR}? dataType;
jsonTableColumnFormat: jsonTableFormat jsonTableEncoding?;
jsonTableEncoding: ENCODING (UTF8 | UTF16 | UTF32);
jsonTableScalars: (ALLOW | DISALLOW) SCALARS;
jsonTableWrapper: (WITHOUT | WITH ((CONDITIONAL | UNCONDITIONAL))?)
    ARRAY? WRAPPER;
jsonTableQuotes: (KEEP | OMIT) QUOTES
    (ON SCALAR STRING)?;
jsonTableColumnOnEmpty: (jsonTableColumnResponse | DEFAULT valueExpression) ON EMPTY;
jsonTableColumnOnError: jsonTableColumnResponse ON ERROR;
jsonTableColumnResponse: ERROR | NULL | TRUE | FALSE | EMPTY (ARRAY | OBJECT)?;
jsonTablePlan: PLAN DEFAULT? LeftParen jsonTablePlanExpression RightParen;
jsonTablePlanExpression: jsonTablePlanTerm ((Comma | INNER | OUTER | CROSS | UNION) jsonTablePlanTerm)*;
jsonTablePlanTerm: LeftParen jsonTablePlanExpression RightParen | valueExpression;

xmlTableSource: XMLTABLE LeftParen
    valueExpression xmlTablePassingClause? xmlTableColumns? RightParen;
xmlTablePassingClause: PASSING xmlTablePassingArgument (Comma xmlTablePassingArgument)*;
xmlTablePassingArgument: valueExpression (AS identifier)?;
xmlTableColumns: COLUMNS xmlTableColumnDefinition (Comma xmlTableColumnDefinition)*;
xmlTableColumnDefinition: columnName (tableColumnOrdinality | dataType tableColumnPath? xmlTableColumnDefault?);
tableColumnPath: PATH valueExpression;
xmlTableColumnDefault: DEFAULT valueExpression;

clickHouseFinalClause: {clickHouseFinalAhead()}? FINAL;
tableTemporalBeforeAlias: {tableTemporalBeforeAliasAhead()}?
    (snowflakeTimeTravelStart | snowflakeTimeTravelChanges | databricksVersionAsOf);
snowflakeTimeTravelStart: snowflakeTimeTravelAt | snowflakeTimeTravelBefore;
snowflakeTimeTravelAt: AT LeftParen
    (snowflakeTemporalSelector | STREAM NamedArgumentArrow StringLiteralContent) RightParen;
snowflakeTimeTravelBefore: BEFORE LeftParen snowflakeStatementSelector RightParen;
snowflakeTimeTravelChanges: CHANGES LeftParen INFORMATION NamedArgumentArrow
    (DEFAULT | APPEND_ONLY) RightParen snowflakeTimeTravelStart snowflakeTimeTravelEnd?;
snowflakeTimeTravelEnd: {snowflakeTemporalArgumentAhead()}? END LeftParen snowflakeTemporalSelector RightParen;
snowflakeTemporalSelector:
      (TIMESTAMP | OFFSET) NamedArgumentArrow (valueExpression | snowflakeTemporalVariable)
    | snowflakeStatementSelector;
snowflakeStatementSelector: STATEMENT NamedArgumentArrow
    (StringLiteralContent | plainIdentifier | DelimitedIdentifier | Quotted | snowflakeTemporalVariable);
snowflakeTemporalVariable: {_input.LT(1).getStopIndex() + 1 == _input.LT(2).getStartIndex()}? Dollar bareIdentifier;
databricksVersionAsOf: (VERSION | SYSTEM_VERSION) AS OF (UnsignedInteger | StringLiteralContent);
bigQuerySystemTimeAsOf: FOR SYSTEM_TIME AS OF valueExpression;
tableSampleClause: {tableSampleClauseAhead()}? tableSampleKind
    (LeftParen unsignedNumericLiteral tableSampleUnit? RightParen tableSampleRepeatable? tableSampleSeed?
    | unsignedNumericLiteral tableSampleOffset?);
tableSampleKind:
      SAMPLE BLOCK?
    | TABLESAMPLE tableSampleMethod
    | USING SAMPLE tableSampleMethod;
tableSampleMethod: (SYSTEM | BERNOULLI);
tableSampleUnit: Percent | PERCENT | ROWS;
tableSampleRepeatable: REPEATABLE LeftParen unsignedNumericLiteral RightParen;
tableSampleSeed: SEED LeftParen unsignedNumericLiteral RightParen;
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
mysqlIndexHint: {mysqlIndexHintAt(1)}? (USE | IGNORE | FORCE | SHOW) (INDEX | KEY)
    mysqlIndexHintScope? LeftParen mysqlIndexHintName (Comma mysqlIndexHintName)* RightParen;
mysqlIndexHintScope: FOR (JOIN | ORDER BY | GROUP BY);
mysqlIndexHintName: identifier | PRIMARY;
sqlServerTableHints: WITH LeftParen sqlServerTableHint (Comma sqlServerTableHint)* RightParen;
sqlServerTableHint: INDEX LeftParen identifier (Comma identifier)* RightParen
    | NOLOCK;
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
applyJoinTerm: (CROSS | OUTER) APPLY tableReference;
naturalJoinTerm: (asOfJoinModifier? clickHouseGlobalJoin? clickHouseJoinStrictness? NATURAL? joinType?
    (sqlServerJoinHint JOIN | JOIN dorisJoinHint?) joinFetchModifier? LATERAL?
    | STRAIGHT_JOIN) tableReference
    (streamingJoinWindow joinOnSpecification | joinSpecification clickHouseFinalClause? | anyUnexpected??)?;
asOfJoinModifier: ASOF;
clickHouseGlobalJoin: {clickHouseGlobalJoinAhead()}? GLOBAL;
clickHouseJoinStrictness: {clickHouseSelectModifiersSupported}? (ANY | ALL);
clickHouseArrayJoinTerm: {clickHouseArrayJoinAhead()}? (LEFT | INNER)? ARRAY JOIN derivedColumn (Comma derivedColumn)*;
// A simple name following FETCH could instead be an alias of a table named FETCH.
joinFetchModifier: {_input.LA(3) == Period || _input.LA(2) == LeftParen}? FETCH;
sqlServerJoinHint: LOOP | MERGE | (HASH | REMOTE);
dorisJoinHint: LeftBracket (SHUFFLE | BROADCAST) RightBracket;
streamingJoinWindow: WITHIN
    (LeftParen streamingWindowDuration (Comma streamingWindowDuration)? RightParen | streamingWindowDuration)
    streamingWindowGracePeriod?;
joinType: (INNER|semiJoinType|outerJoinType (OUTER | clickHouseJoinStrictness)?|OUTER|UNION);
semiJoinType: LEFT SEMI;
outerJoinType: (LEFT|RIGHT|FULL);
joinSpecification: joinOnSpecification | namedColumnsJoin;
joinCondition: {!insertConflictAhead()}? ON searchCondition?;
additionalJoinCondition: joinCondition;
namedColumnsJoin: USING LeftParen joinColumnList RightParen;
joinColumnList: columnNameList;

// conditions
clickHousePrewhereClause: {clickHousePrewhereAhead()}? PREWHERE searchCondition;
whereClause: WHERE searchCondition?;
selectPreferringClause: preferringClause preferencePartitionBy?;
preferringClause: {preferringClauseAhead()}? PREFERRING preferenceTerm;
preferenceTerm: preferencePlus;
preferencePlus: preferencePriorTo (PLUS preferencePriorTo)*;
preferencePriorTo: preferencePrimary (PRIOR TO preferencePrimary)*;
preferencePrimary: preferenceDirected | preferenceInverse | preferenceGroup | preferenceCondition;
preferenceDirected: (HIGH | LOW) valueExpression;
preferenceInverse: INVERSE LeftParen preferenceTerm RightParen;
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
      (STRICT)? CORRESPONDING (ALL | DISTINCT)?
        (BY (ALL | DISTINCT)? LeftParen correspondingColumnList RightParen)?
    | BY NAME (MATCHING LeftParen correspondingColumnList RightParen)?;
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
extractField: datetimeField|timeZoneField|plainIdentifier|DelimitedIdentifier|Quotted|StringLiteralContent|typeNameKeyword|callModeKeyword;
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
tableConstraintNotValid: NOT VALID;
oracleConstraintState: oracleConstraintEnablement oracleConstraintValidation? | oracleConstraintValidation;
oracleConstraintEnablement: (ENABLE | DISABLE);
oracleConstraintValidation: (VALIDATE | NOVALIDATE);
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
mysqlInlineIndexKind: (UNIQUE | (FULLTEXT | SPATIAL))? (KEY | INDEX);
mysqlInlineIndexKey: (columnName mysqlIndexPrefixLength? | LeftParen valueExpression RightParen) orderingSpecification?;
mysqlIndexPrefixLength: LeftParen UnsignedInteger RightParen;
mysqlInlineIndexOption: COMMENT StringLiteralContent
    | KEY_BLOCK_SIZE EqualsOperator? UnsignedInteger;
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
orderByClause: ORDER (SIBLINGS)? BY sortSpecificationList clickHouseInterpolateClause?;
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
clickHouseWithFill: WITH FILL
    clickHouseFillFrom? clickHouseFillTo? clickHouseFillStep? clickHouseFillStaleness?;
clickHouseFillFrom: FROM valueExpression;
clickHouseFillTo: TO valueExpression;
clickHouseFillStep: STEP valueExpression;
clickHouseFillStaleness: STALENESS valueExpression;
clickHouseInterpolateClause: {clickHouseInterpolateAhead()}? INTERPOLATE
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
schemaPathClause: PATH identifier (Comma identifier)*;
mysqlDatabaseOption: DEFAULT? mysqlDatabaseOptionKind EqualsOperator? (identifier | characterStringLiteral);
mysqlDatabaseOptionKind: CHARACTER SET | COLLATE | ENCRYPTION;
schemaElement: createTableStatement|createViewStatement;

// Check the terminator before sqlQuery's trailing-word recovery can accept an extra token.
sqlAccessControlStatement: (accessGrantStatement[false] | accessRevokeStatement[false] | alterDefaultPrivilegesStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
// ON selects the object-privilege branch. Without ON, the subject is a list of roles.
accessGrantStatement[boolean defaults]: GRANT
    (accessObjectPrivileges[$defaults] TO accessGranteeList accessGrantOption?
    | accessRoleList TO accessGranteeList accessRoleGrantOption?)
    ({!$defaults}? accessGrantor)?;
accessRevokeStatement[boolean defaults]: REVOKE
    (accessRevokeGrantOption? accessObjectPrivileges[$defaults] FROM accessGranteeList
    | accessRevokeRoleOption? accessRoleList FROM accessGranteeList)
    ({!$defaults}? accessGrantor)? accessRevokeBehavior?;

accessObjectPrivileges[boolean defaults]: accessPrivilegeList ON
    ({$defaults}? accessDefaultTarget | {!$defaults}? accessPrivilegeTarget);
accessPrivilegeList: accessPrivilege (Comma accessPrivilege)*;
accessPrivilege: accessPrivilegeKind accessPrivilegeColumns?;
accessPrivilegeKind:
      ALL accessPrivilegesKeyword?
    | ALTER (SYSTEM)?
    | SELECT | INSERT | UPDATE | DELETE | TRUNCATE | REFERENCES | TRIGGER | CREATE | TEMPORARY | TEMP | EXECUTE | SET | DROP
    | (MAINTAIN | USAGE | CONNECT);
accessPrivilegesKeyword: PRIVILEGES;
accessPrivilegeColumns: LeftParen accessName (Comma accessName)* RightParen;

accessPrivilegeTarget: accessAllInSchemaTarget | accessRoutineTarget | accessLargeObjectTarget | accessNamedTarget;
accessWildcardTarget: qualifiedName Period Asterisk | Asterisk Period Asterisk;
accessAllInSchemaTarget: ALL accessAllInSchemaKind IN SCHEMA accessObjectName (Comma accessObjectName)*;
accessAllInSchemaKind: (TABLES | SEQUENCES | FUNCTIONS | PROCEDURES | ROUTINES);
accessRoutineTarget: accessRoutineKind accessRoutineReference (Comma accessRoutineReference)*;
accessRoutineKind: FUNCTION | PROCEDURE | ROUTINE;
accessLargeObjectTarget: LARGE OBJECT UnsignedInteger (Comma UnsignedInteger)*;
accessNamedTarget: accessNamedTargetKind? accessNamedTargetItem (Comma accessNamedTargetItem)*;
accessNamedTargetItem: accessWildcardTarget | accessObjectName;
accessNamedTargetKind:
      TABLE | VIEW | SEQUENCE | DATABASE | LANGUAGE | SCHEMA | TYPE
    | FOREIGN (DATA WRAPPER
        | SERVER)
    | (DOMAIN | PARAMETER | TABLESPACE);
accessObjectName: accessName ((Period | DoublePeriod Period? | Colon) (accessName | FROM | SELECT))* Period??;
accessName: identifier | FUNCTION | PROCEDURE | SET | TEMP;

accessRoutineReference: accessName (Period (accessName | FROM | SELECT))* Period?? accessRoutineSignature?;
accessRoutineSignature: LeftParen (accessRoutineArgument (Comma accessRoutineArgument)*)? RightParen;
accessRoutineArgument: accessRoutineArgumentMode? (accessRoutineArgumentType | accessRoutineArgumentName accessRoutineArgumentType);
accessRoutineArgumentMode: IN | (OUT | INOUT | VARIADIC);
accessRoutineArgumentName: {_input.LA(1) != IN && !tokenAt(1, OUT, INOUT, VARIADIC)}? identifier;
accessRoutineArgumentType: {_input.LA(1) != IN && !tokenAt(1, OUT, INOUT, VARIADIC)}? routineReferenceDataType;
routineReferenceDataType: (
        (TIME | TIMESTAMP) typedLiteralPrecision? (timeZoneQualifier TIME ZONE)?
        | INTERVAL intervalQualifier
        | largeObjectTypeName largeObjectLength?
        | (DOUBLE PRECISION | (NATIONAL? (CHARACTER | CHAR | NCHAR) | BIT | BINARY) VARYING? | qualifiedName)
            accessRoutineTypeParameters?
    ) accessRoutineArrayDimension* (CHARACTER SET qualifiedName)?;
accessRoutineTypeParameters: LeftParen accessRoutineTypeParameter (Comma accessRoutineTypeParameter)* RightParen;
accessRoutineTypeParameter: UnsignedInteger (CHAR | BYTE)? | StringLiteralContent | identifier;
accessRoutineArrayDimension: LeftBracket UnsignedInteger? RightBracket;

accessRoleList: accessName (Comma accessName)*;
accessGranteeList: accessGrantee (Comma accessGrantee)*;
accessGrantee: GROUP? accessName;
accessGrantOption: WITH GRANT OPTION;
accessRoleGrantOption: WITH accessRoleOptionKind (OPTION | TRUE | FALSE);
accessRevokeGrantOption: GRANT OPTION FOR;
accessRevokeRoleOption: accessRoleOptionKind OPTION FOR;
accessRoleOptionKind: SET | (ADMIN | INHERIT);
accessGrantor: GRANTED BY accessName;
accessRevokeBehavior: CASCADE | RESTRICT;

// Like JSqlParser, the default action also accepts a role list without ON.
alterDefaultPrivilegesStatement: ALTER DEFAULT accessPrivilegesKeyword accessDefaultRoleClause? accessDefaultSchemaClause?
    (accessGrantStatement[true] | accessRevokeStatement[true]);
accessDefaultRoleClause: FOR (ROLE | USER) accessRoleList;
accessDefaultSchemaClause: IN SCHEMA accessRoleList;
accessDefaultTarget: (TABLES | SEQUENCES | FUNCTIONS | ROUTINES | TYPES | SCHEMAS)
    | LARGE OBJECTS;

createGroupStatement: CREATE GROUP identifier createRoleOptions?
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createUserStatement: CREATE USER (IF NOT EXISTS)? createUserSpec (Comma createUserSpec)*;
createUserSpec: mysqlAccountNamePart mysqlAccountHost? (mysqlUserAuthentication | createRoleOptions)*;
mysqlAccountNamePart: identifier | StringLiteralContent;
mysqlAccountHost: At mysqlAccountNamePart | BatchVariableName;
mysqlUserAuthentication: IDENTIFIED
    (BY mysqlPasswordClause? | WITH identifier? (BY mysqlPasswordClause? | AS StringLiteralContent?)?)?;
mysqlPasswordClause: StringLiteralContent
    | RANDOM PASSWORD;
createRoleOptions: WITH? (roleAttribute | createRoleMembershipOption | createRoleSysidOption | roleCommentOption)+;
createRoleMembershipOption: (IN (ROLE | GROUP) | ROLE | USER | ADMIN) accessRoleList;
createRoleSysidOption: SYSID UnsignedInteger;
roleCommentOption: COMMENT EqualsOperator StringLiteralContent;

roleAttribute: roleFlagOption | roleConnectionLimitOption | rolePasswordOption | roleValidUntilOption;
roleFlagOption: (SUPERUSER | NOSUPERUSER | CREATEDB | NOCREATEDB | CREATEROLE | NOCREATEROLE | INHERIT | NOINHERIT | LOGIN | NOLOGIN | REPLICATION | NOREPLICATION | BYPASSRLS | NOBYPASSRLS);
roleConnectionLimitOption: CONNECTION LIMIT sign? UnsignedInteger;
rolePasswordOption: (ENCRYPTED)?
    PASSWORD (StringLiteralContent | NULL);
roleValidUntilOption: VALID UNTIL StringLiteralContent;

alterRoleStatement: ALTER (
      (ROLE | USER) (alterRoleTarget (alterRoleOptions | roleRenameAction | alterRoleConfiguration)
          | ALL alterRoleConfiguration)
    | GROUP identifier (roleRenameAction | roleGroupMembershipAction)
) {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
alterRoleTarget: roleSessionTarget | identifier;
roleSessionTarget: CURRENT_USER | SESSION_USER | CURRENT_ROLE;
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
enumTypeDefinition: ENUM LeftParen
    (StringLiteralContent (Comma StringLiteralContent)*)? RightParen;
compositeTypeDefinition: LeftParen (typeAttributeDefinition (Comma typeAttributeDefinition)*)? RightParen;
typeAttributeDefinition: identifier typeDdlDataType typeDdlCollation?;
// Options may appear in any order, but there must be a SUBTYPE.
rangeTypeDefinition: RANGE LeftParen (rangeTypeNamedOption Comma)* rangeTypeSubtypeOption
    (Comma (rangeTypeNamedOption | rangeTypeSubtypeOption))* RightParen;
rangeTypeSubtypeOption: SUBTYPE EqualsOperator typeDdlDataType;
rangeTypeNamedOption: rangeTypeNamedOptionName EqualsOperator typeDdlName;
rangeTypeNamedOptionName: SUBTYPE_OPCLASS | COLLATION | CANONICAL | SUBTYPE_DIFF | MULTIRANGE_TYPE_NAME;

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
typeAlterAttributeAction: ALTER typeAttributeKeyword identifier (SET DATA)?
    TYPE typeDdlDataType typeDdlCollation?;
typeAttributeKeyword: ATTRIBUTE;

createDomainStatement: CREATE domainKeyword typeDdlName AS? typeDdlDataType typeDdlCollation?
    domainDefaultClause? domainConstraintDefinition*;
domainKeyword: DOMAIN;
domainDefaultClause: DEFAULT valueExpression;
domainConstraintDefinition: domainConstraintName? (columnConstraintNullable | columnConstraintNotNull | domainCheckConstraint);
domainConstraintName: CONSTRAINT identifier;
domainCheckConstraint: CHECK LeftParen valueExpression RightParen;

alterDomainStatement: ALTER domainKeyword typeDdlName alterDomainAction;
alterDomainAction: domainSetDefaultAction | domainDropDefaultAction | domainSetNotNullAction | domainDropNotNullAction
    | domainAddConstraintAction | domainDropConstraintAction | domainRenameConstraintAction | domainValidateConstraintAction
    | typeDdlRenameAction | typeDdlSetSchemaAction | typeDdlOwnerAction;
domainSetDefaultAction: SET domainDefaultClause;
domainDropDefaultAction: DROP DEFAULT;
domainSetNotNullAction: SET columnConstraintNotNull;
domainDropNotNullAction: DROP columnConstraintNotNull;
domainAddConstraintAction: ADD domainConstraintName? (columnConstraintNotNull | domainCheckConstraint domainNotValidClause?);
domainNotValidClause: NOT VALID;
domainDropConstraintAction: DROP CONSTRAINT ifExistsSpec? identifier dropBehaviour?;
domainRenameConstraintAction: RENAME CONSTRAINT identifier TO identifier;
domainValidateConstraintAction: VALIDATE CONSTRAINT identifier;

typeDdlName: qualifiedName;
typeDdlDataType: dataType typeModifier* typeDdlArrayDimension*;
typeDdlArrayDimension: LeftBracket UnsignedInteger? RightBracket;
typeDdlCollation: COLLATE typeDdlName;
typeDdlRenameAction: RENAME TO identifier;
typeDdlSetSchemaAction: SET SCHEMA identifier;
typeDdlOwnerAction: OWNER TO identifier;

// Do not let sqlQuery's trailing-word recovery absorb unsupported extension clauses.
extensionDdlStatement: (createExtensionStatement | alterExtensionStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createExtensionStatement: CREATE extensionKeyword (IF NOT EXISTS)? identifier extensionOptions?;
extensionKeyword: EXTENSION;
extensionOptions: WITH extensionOption* | extensionOption+;
extensionOption: extensionSchemaClause | extensionVersionOption | CASCADE;
extensionSchemaClause: SCHEMA identifier;
extensionVersionOption: VERSION extensionVersion;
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
extensionAggregateMember: AGGREGATE typeDdlName extensionAggregateSignature;
extensionAggregateSignature: LeftParen
    (Asterisk | extensionAggregateArguments? extensionAggregateOrderBy?) RightParen;
extensionAggregateArguments: accessRoutineArgument (Comma accessRoutineArgument)*;
extensionAggregateOrderBy: ORDER BY extensionAggregateArguments;
extensionCastMember: CAST LeftParen routineReferenceDataType AS routineReferenceDataType RightParen;
extensionTransformMember: TRANSFORM FOR routineReferenceDataType LANGUAGE identifier;

extensionOperatorMember: extensionOperatorKeyword extensionOperatorName extensionOperatorSignature;
extensionOperatorKeyword: OPERATOR;
extensionOperatorName: ({!tokenAt(1, CLASS, FAMILY)}? identifier Period)? extensionOperatorSymbol;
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
extensionOperatorType: NONE
    | {!(_input.LA(1) == NONE)}? routineReferenceDataType;
extensionOperatorClassOrFamilyMember: extensionOperatorKeyword (CLASS | FAMILY)
    typeDdlName extensionOperatorAccessMethod;
extensionOperatorAccessMethod: USING identifier;

extensionNamedMember: extensionNamedMemberKind typeDdlName;
extensionNamedMemberKind:
      TABLE | VIEW | MATERIALIZED VIEW | FOREIGN TABLE
    | FOREIGN DATA WRAPPER
    | SCHEMA | SEQUENCE | TYPE | (COLLATION | CONVERSION | DOMAIN | SERVER)
    | ACCESS METHOD
    | EVENT TRIGGER
    | (PROCEDURAL)? LANGUAGE
    | TEXT SEARCH
        (CONFIGURATION | DICTIONARY | PARSER | TEMPLATE);

// Do not let sqlQuery's trailing-word recovery absorb unsupported replication clauses.
replicationDdlStatement:
    (createPublicationStatement | alterPublicationStatement | createSubscriptionStatement | alterSubscriptionStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createPublicationStatement: CREATE publicationKeyword identifier
    publicationForClause? publicationWithOptions?;
alterPublicationStatement: ALTER publicationKeyword identifier alterPublicationAction;
publicationKeyword: PUBLICATION;
publicationForClause: FOR (publicationAllTables | publicationTargetList[false]);
publicationAllTables: ALL publicationTablesKeyword;
publicationTablesKeyword: TABLES;

alterPublicationAction: replicationOwnerAction | replicationRenameAction | publicationSetOptionsAction
    | publicationAddOrSetTargetsAction | publicationDropTargetsAction;
publicationSetOptionsAction: SET publicationOptions;
publicationAddOrSetTargetsAction: (ADD | SET) publicationTargetList[false];
publicationDropTargetsAction: DROP publicationTargetList[true];

publicationTargetList[boolean drop]: publicationTarget[$drop] (Comma publicationTarget[$drop])*;
publicationTarget[boolean drop]: publicationTableTarget[$drop] | publicationSchemaTarget;
// TABLE and TABLES after a comma start a new target group, even after a schema list.
publicationTableTarget[boolean drop]: TABLE publicationTable[$drop]
    ({_input.LA(2) != TABLE && !(_input.LA(2) == TABLES)}? Comma publicationTable[$drop])*;
publicationSchemaTarget: publicationTablesKeyword IN SCHEMA identifier
    ({_input.LA(2) != TABLE && !(_input.LA(2) == TABLES)}? Comma identifier)*;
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

createSubscriptionStatement: CREATE subscriptionKeyword identifier
    subscriptionConnectionClause subscriptionPublicationClause subscriptionWithOptions?;
alterSubscriptionStatement: ALTER subscriptionKeyword identifier alterSubscriptionAction;
subscriptionKeyword: SUBSCRIPTION;
subscriptionConnectionClause: CONNECTION StringLiteralContent;
subscriptionPublicationClause: publicationKeyword subscriptionPublicationList;
subscriptionPublicationList: identifier (Comma identifier)*;

alterSubscriptionAction: subscriptionConnectionClause | replicationOwnerAction | replicationRenameAction
    | subscriptionStatusAction | subscriptionSetOptionsAction | subscriptionPublicationAction
    | subscriptionRefreshAction | subscriptionSkipAction;
subscriptionStatusAction: (ENABLE | DISABLE);
subscriptionSetOptionsAction: SET subscriptionOptions;
subscriptionPublicationAction: (SET | ADD | DROP) subscriptionPublicationClause subscriptionWithOptions?;
subscriptionRefreshAction: REFRESH publicationKeyword subscriptionWithOptions?;
subscriptionSkipAction: SKIP_WORD LeftParen subscriptionSkipOption RightParen;
subscriptionSkipOption: {replicationOptionNameAhead("LSN")}? identifier EqualsOperator replicationOptionValue;

subscriptionWithOptions: WITH subscriptionOptions;
subscriptionOptions: LeftParen subscriptionOption (Comma subscriptionOption)* RightParen;
subscriptionOption: subscriptionOptionName (EqualsOperator replicationOptionValue)?;
subscriptionOptionName: {replicationOptionNameAhead("CONNECT", "CREATE_SLOT", "ENABLED", "SLOT_NAME", "BINARY",
    "COPY_DATA", "STREAMING", "SYNCHRONOUS_COMMIT", "TWO_PHASE", "DISABLE_ON_ERROR", "PASSWORD_REQUIRED",
    "RUN_AS_OWNER", "ORIGIN", "FAILOVER", "REFRESH", "LSN")}? identifier;

replicationOwnerAction: OWNER TO identifier;
replicationRenameAction: RENAME TO identifier;
// The comparator checks option names and SKIP's shape, but accepts primary expressions as values.
replicationOptionValue: ON | ALL | ANY | SOME
    | (NOT | ExclamationMark)? (sign | Tilda)? (valueExpressionPrimary | extractPrimary);

// Event keywords remain identifiers elsewhere. Check the terminator before sqlQuery's trailing-word recovery.
mysqlEventStatement: (createEventStatement | alterEventStatement | dropEventStatement)
    {_input.LA(1) == Token.EOF || _input.LA(1) == Semicolon}?;
createEventStatement: CREATE mysqlEventDefiner? mysqlEventKeyword (IF NOT EXISTS)? mysqlEventName
    mysqlEventSchedule mysqlEventCompletionClause? mysqlEventStatusClause? mysqlEventCommentClause? mysqlEventActionClause;
alterEventStatement: ALTER mysqlEventDefiner? mysqlEventKeyword mysqlEventName
    mysqlEventSchedule? mysqlEventCompletionClause? mysqlEventRenameClause? mysqlEventStatusClause?
    mysqlEventCommentClause? mysqlEventActionClause?;
dropEventStatement: DROP mysqlEventKeyword ifExistsSpec? mysqlEventName;
mysqlEventKeyword: EVENT;
mysqlEventDefiner: mysqlDefiner;
mysqlEventName: identifier (Period identifier)?;

mysqlEventSchedule: ON SCHEDULE
    (mysqlEventAtSchedule | mysqlEventEverySchedule mysqlEventStartsClause? mysqlEventEndsClause?);
mysqlEventAtSchedule: AT valueExpression;
mysqlEventEverySchedule: EVERY
    (unsignedNumericLiteral | StringLiteralContent) mysqlEventIntervalUnit;
mysqlEventIntervalUnit: datetimeField
    | (WEEK | QUARTER | YEAR_MONTH | DAY_HOUR | DAY_MINUTE | DAY_SECOND | HOUR_MINUTE | HOUR_SECOND | MINUTE_SECOND);
mysqlEventStartsClause: STARTS valueExpression;
mysqlEventEndsClause: ENDS valueExpression;

mysqlEventCompletionClause: ON COMPLETION NOT? PRESERVE;
mysqlEventRenameClause: RENAME TO mysqlEventName;
mysqlEventStatusClause: ENABLE
    | DISABLE (ON (SLAVE | REPLICA))?;
mysqlEventCommentClause: COMMENT StringLiteralContent;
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
createTableTablespace: TABLESPACE identifier;
createTablePopulationClause: WITH NO? DATA;
createTableUnlogged: UNLOGGED;
createTableExtraHead: OF identifier createTableTypeNamePart*;
createTableTypeNamePart: Period identifier;
typedTableElementList: LeftParen typedTableElement (Comma typedTableElement)* RightParen;
typedTableElement: tableConstraintDefinition[false] | createTableLikeClause | typedTableColumnOverride;
typedTableColumnOverride: columnName (WITH OPTIONS)? columnAttribute*;
createTablePartitionOfClause: PARTITION OF tableName;
partitionTableColumnList: LeftParen columnName (Comma columnName)* RightParen;
tablePartitionBound: DEFAULT | FOR VALUES (partitionListBound | partitionRangeBound | partitionHashBound);
partitionListBound: IN LeftParen valueExpression (Comma valueExpression)* RightParen;
partitionRangeBound: FROM partitionRangeTuple TO partitionRangeTuple;
partitionRangeTuple: LeftParen partitionRangeItem (Comma partitionRangeItem)* RightParen;
partitionRangeItem: partitionRangeMarker | valueExpression;
partitionRangeMarker: (MINVALUE | MAXVALUE);
partitionHashBound: WITH LeftParen partitionModulus Comma partitionRemainder RightParen;
partitionModulus: MODULUS valueExpression;
partitionRemainder: REMAINDER valueExpression;
tableElementList[boolean trailingCommaAllowed]: LeftParen tableElement (Comma tableElement)*
    ({$trailingCommaAllowed && _input.LA(2) == RightParen}? tsqlTableTrailingComma)? RightParen;
tsqlTableTrailingComma: Comma;
tableElement: (tableConstraintDefinition[false]|columnDefinition|createTableLikeClause) anyUnexpected??;
createTableLikeClause: LIKE (LeftParen tableName RightParen | tableName createTableLikeColumns?) createTableLikeOption*;
createTableLikeColumns: LeftParen selectList RightParen;
createTableLikeOption: (INCLUDING | EXCLUDING)
    (ALL | CONSTRAINTS | GENERATED
    | (COMMENTS | COMPRESSION | DEFAULTS | IDENTITY | INDEXES | STATISTICS | STORAGE));
createTableTail: spannerTablePrimaryKey? mysqlTableOptions? createTablePartitioning?
    createTableRowMovement? spannerInterleaveClause? ddlStatementTail?;
createTableRowMovement: (ENABLE | DISABLE) ROW
    MOVEMENT;
spannerTablePrimaryKey: PRIMARY KEY LeftParen spannerPrimaryKeyColumn (Comma spannerPrimaryKeyColumn)* RightParen;
spannerPrimaryKeyColumn: columnName orderingSpecification?;
spannerInterleaveClause: Comma INTERLEAVE IN
    PARENT tableName (ON DELETE (CASCADE | NO ACTION))?;

mysqlTableOptions: mysqlTableOption (Comma? mysqlTableOption)*;
// Keep engine calls such as ClickHouse's MergeTree() together in the existing tail fallback.
mysqlTableOption:
      {_input.LA(_input.LA(2) == EqualsOperator ? 4 : 3) != LeftParen}? mysqlStorageEngineOption
    | mysqlTableCharacterSetOption
    | mysqlTableCollationOption
    | mysqlStorageCommentOption
    | AUTO_INCREMENT EqualsOperator? UnsignedInteger;
mysqlStorageEngineOption: ENGINE EqualsOperator? mysqlTableOptionName;
mysqlStorageCommentOption: COMMENT EqualsOperator? StringLiteralContent;
mysqlTableCharacterSetOption: DEFAULT?
    (CHARACTER SET | CHAR SET | CHARSET) EqualsOperator? mysqlTableOptionName;
mysqlTableCollationOption: DEFAULT? COLLATE EqualsOperator? mysqlTableOptionName;
mysqlTableOptionName: identifier | StringLiteralContent;

createTablePartitioning: PARTITION BY createTablePartitionMethod mysqlPartitionCount?
    mysqlSubpartitioning? mysqlPartitionDefinitions?;
createTablePartitionMethod:
      (RANGE | LIST) (mysqlPartitionColumns | mysqlPartitionExpressions)
    | mysqlHashOrKeyPartitionMethod;
mysqlPartitionColumns: COLUMNS partitionTableColumnList;
mysqlPartitionExpressions: LeftParen valueExpression (Comma valueExpression)* RightParen;
mysqlHashOrKeyPartitionMethod: (LINEAR)?
    (HASH mysqlPartitionExpressions
    | KEY mysqlPartitionKeyAlgorithm? LeftParen (columnName (Comma columnName)*)? RightParen);
mysqlPartitionKeyAlgorithm: ALGORITHM EqualsOperator? UnsignedInteger;
mysqlPartitionCount: PARTITIONS UnsignedInteger;
mysqlSubpartitioning: SUBPARTITION BY mysqlHashOrKeyPartitionMethod mysqlSubpartitionCount?;
mysqlSubpartitionCount: SUBPARTITIONS UnsignedInteger;

mysqlPartitionDefinitions: LeftParen mysqlPartitionDefinition (Comma mysqlPartitionDefinition)* RightParen;
mysqlPartitionDefinition: PARTITION identifier mysqlPartitionBound? mysqlPartitionOption* mysqlSubpartitionDefinitions?;
mysqlPartitionBound: VALUES (
      LESS THAN
          (mysqlPartitionMaxValue | mysqlPartitionValues)
    | IN mysqlPartitionValues
);
mysqlPartitionValues: LeftParen mysqlPartitionValue (Comma mysqlPartitionValue)* RightParen;
mysqlPartitionValue: mysqlPartitionMaxValue | valueExpression;
mysqlPartitionMaxValue: MAXVALUE;
mysqlSubpartitionDefinitions: LeftParen mysqlSubpartitionDefinition (Comma mysqlSubpartitionDefinition)* RightParen;
mysqlSubpartitionDefinition: SUBPARTITION identifier mysqlPartitionOption*;
mysqlPartitionOption:
      (STORAGE)? mysqlStorageEngineOption
    | mysqlStorageCommentOption
    | mysqlPartitionDirectoryOption
    | (MIN_ROWS | MAX_ROWS) EqualsOperator? UnsignedInteger
    | TABLESPACE EqualsOperator? identifier;
mysqlPartitionDirectoryOption: (DATA | INDEX)
    DIRECTORY EqualsOperator? StringLiteralContent;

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
viewForceOption: NO? FORCE;
viewSecureModifier: SECURE;
viewTemporaryModifier: TEMP | TEMPORARY | VOLATILE;
viewIfNotExists: IF NOT EXISTS;
viewBackupOption: BACKUP viewYesNo;
viewAutoRefreshOption: AUTO REFRESH viewYesNo;
viewYesNo: NO | YES;
viewColumnList: (columnName Comma)* viewColumnWithComment (Comma (viewColumnWithComment | columnName))* | columnNameList;
viewColumnWithComment: columnName COMMENT StringLiteralContent;
viewComment: COMMENT EqualsOperator? StringLiteralContent;
viewAccessMethod: USING identifier;
viewStorageParameters: WITH LeftParen createIndexOption (Comma createIndexOption)* RightParen;
viewOptions: WITH LeftParen viewOption (Comma viewOption)* RightParen;
viewOption: identifier (EqualsOperator valueExpressionPrimary)?;
viewTablespace: TABLESPACE identifier;
levelsClause: (CASCADED|LOCAL);
viewReadOnlyClause: WITH READ ONLY;
viewDataClause: WITH NO? DATA;
createPolicyStatement: CREATE POLICY identifier ON tableName
    policyMode? policyCommand? policyRoles? policyUsingClause? policyWithCheckClause?;
policyMode: AS (PERMISSIVE | RESTRICTIVE);
policyCommand: FOR (ALL | SELECT | INSERT | UPDATE | DELETE);
policyRoles: TO authorizationIdentifier (Comma authorizationIdentifier)*;
policyUsingClause: USING LeftParen valueExpression RightParen;
policyWithCheckClause: WITH CHECK LeftParen valueExpression RightParen;

// schema ddl
createIndexStatement: CREATE (OR REPLACE)? (mysqlStandaloneIndexKind | UNIQUE? (createIndexClustering | createIndexNullFilter)?)
    INDEX CONCURRENTLY? (IF NOT EXISTS)? qualifiedName?
    (createIndexMethod ON ONLY? tableName | ON ONLY? tableName createIndexMethod?) createIndexDefinition?
    indexAlgorithmOrLockOption* ddlStatementTail?;
createIndexClustering: (CLUSTERED | NONCLUSTERED);
createIndexNullFilter: NULL_FILTERED;
mysqlStandaloneIndexKind: (FULLTEXT | SPATIAL);
indexAlgorithmOrLockOption: indexAlgorithmOption | indexLockOption;
indexAlgorithmOption: ALGORITHM EqualsOperator? (DEFAULT | identifier);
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
createIndexIncludeClause: INCLUDE LeftParen columnName (Comma columnName)* RightParen;
createIndexNullsClause: NULLS NOT? DISTINCT;
createIndexStorageClause: WITH LeftParen createIndexOption (Comma createIndexOption)* RightParen;
createIndexOption: identifier EqualsOperator? (DEFAULT | ON | OFF | valueExpression);
createIndexTablespaceClause: TABLESPACE identifier;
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
    | NOT IDENTIFIED
    | IDENTIFIED (
          BY (identifier | StringLiteralContent)
          | USING qualifiedName
          | (EXTERNALLY | GLOBALLY));
alterNamedObjectStatement: ALTER kind=alterObjectKind ifExistsSpec? qualifiedName routineSignature? setTableSchemaAction?
    ({$kind.ctx.SEQUENCE() != null}? sequenceOptions | routineDefinition | ddlStatementTail)?;
alterObjectKind: VIEW|MATERIALIZED VIEW|INDEX|FUNCTION|PROCEDURE|PROC|SEQUENCE|SYNONYM;
publicSynonymModifier: {_input.LA(2) == SYNONYM}? PUBLIC;
synonymTarget: FOR qualifiedName synonymDatabaseLink?;
synonymDatabaseLink: (BatchVariableName | At identifier) (Period identifier)*;
sequenceCreateOptions: AS identifier sequenceOptions? | sequenceOptions;
sequenceOptions: sequenceOption+ sequenceOwnership? | sequenceOwnership;
sequenceOption:
      INCREMENT BY? sequenceOptionValue
    | START WITH? sequenceOptionValue
    | RESTART (WITH sequenceOptionValue)?
    | (MINVALUE | MAXVALUE | CACHE) sequenceOptionValue
    | NO (MINVALUE | MAXVALUE | CYCLE)
    | ORDER | KEEP | SESSION | GLOBAL
    | (NOMINVALUE | NOMAXVALUE | CYCLE | NOCYCLE | NOCACHE | NOORDER | NOKEEP);
sequenceOptionValue: sign? UnsignedInteger;
sequenceOwnership: OWNED BY (sequenceOwnedByNone | qualifiedName);
sequenceOwnedByNone: NONE;
dropIndexStatement: DROP INDEX CONCURRENTLY? ifExistsSpec? qualifiedName (ON tableName)?
    indexAlgorithmOrLockOption* ddlStatementTail?;
dropNamedObjectStatement: DROP dropObjectKind ifExistsSpec? qualifiedName routineSignature? (Comma qualifiedName routineSignature?)* ddlStatementTail?;
dropObjectKind: FUNCTION|PROC|SEQUENCE|SYNONYM|ROLE|MATERIALIZED VIEW|identifier;
renameNamedObjectStatement: RENAME renameObjectKind? ifExistsSpec? qualifiedName renameObjectWait? TO qualifiedName
    (Comma qualifiedName TO qualifiedName)* ddlStatementTail?;
renameObjectKind: TABLE|VIEW|INDEX|SCHEMA|DATABASE|CATALOG|FUNCTION|PROCEDURE|SEQUENCE|SYNONYM
    | {_input.LA(2) != TO && !(_input.LA(2) == WAIT && _input.LA(3) == UnsignedInteger)
        && !(_input.LA(2) == NOWAIT && _input.LA(3) == TO)}? identifier;
renameObjectWait: NOWAIT | WAIT UnsignedInteger;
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
    && !tokenAt(2, DOMAIN, EXTENSION, PUBLICATION, SUBSCRIPTION, EVENT)}?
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
alterTableCharacterSetKeyword: (CHARACTER|CHAR) SET | CHARSET;
alterTableCollationAction: DEFAULT? alterTableCollation;
alterTableCollation: COLLATE EqualsOperator? identifier;
alterTableStorageOption:
      {_input.LA(_input.LA(2) == EqualsOperator ? 4 : 3) != LeftParen}? mysqlStorageEngineOption
    | mysqlStorageCommentOption
    | ROW_FORMAT EqualsOperator? (DEFAULT | identifier)
    | (KEY_BLOCK_SIZE | AUTO_INCREMENT) EqualsOperator? alterTableIntegerOptionValue
    | ENCRYPTION EqualsOperator? characterStringLiteral;
alterTableIntegerOptionValue: UnsignedInteger;
alterTableKeysAction: alterEnableDisable KEYS;
alterTableForceAction: {alterActionBoundaryAt(2)}? FORCE;
alterTableIndexVisibilityAction: ALTER INDEX identifier alterVisibilityMode;
alterVisibilityMode: (VISIBLE | INVISIBLE);
alterTableConstraintEnforcementAction: ALTER (CONSTRAINT|CHECK) constraintName alterConstraintEnforcementMode;
alterConstraintEnforcementMode: NOT? ENFORCED;
// In DROP KEY CASCADE, KEY can be an implicit column name and CASCADE is its drop behavior.
dropTableIndexAction: {_input.LA(3) != CASCADE && _input.LA(3) != RESTRICT}? DROP (INDEX|KEY) identifier;
dropTableKeyAction: DROP (
    PRIMARY KEY dropBehaviour?
    | UNIQUE alterTableKeyColumnList dropBehaviour?
    | FOREIGN KEY (constraintName | alterTableKeyColumnList) dropBehaviour?
);
alterTableKeyColumnList: LeftParen columnName (Comma columnName)* RightParen;
alterTableTablespaceAction: (DISCARD | IMPORT)
    (PARTITION (alterAllPartitions | alterPartitionNameList))? TABLESPACE;
alterAddPartitionAction: ADD PARTITION mysqlPartitionDefinitions;
alterDropPartitionAction: DROP PARTITION alterTrailingPartitionNames;
alterPartitionMaintenanceAction: alterPartitionMaintenanceOperation PARTITION (alterAllPartitions | alterTrailingPartitionNames);
alterPartitionMaintenanceOperation: TRUNCATE | CHECK | OPTIMIZE | (ANALYZE | REBUILD | REPAIR);
alterCoalescePartitionAction: COALESCE PARTITION alterPartitionCount;
alterPartitionCount: UnsignedInteger;
alterReorganizePartitionAction: REORGANIZE PARTITION alterPartitionNameList
    INTO mysqlPartitionDefinitions;
alterExchangePartitionAction: EXCHANGE PARTITION alterPartitionName
    WITH TABLE tableName alterExchangePartitionValidation?;
alterExchangePartitionValidation: (WITH|WITHOUT) VALIDATION;
alterPartitionByAction: createTablePartitioning;
alterRemovePartitioningAction: REMOVE PARTITIONING;
alterAllPartitions: ALL;
alterPartitionName: actualIdentifier;
alterPartitionNameList: alterPartitionName (Comma alterPartitionName)*;
// Prefer partition names at a comma, except for complete actions such as the single-word FORCE.
alterTrailingPartitionNames: alterPartitionName
    ({alterActionBoundaryAt(3) && !(_input.LA(2) == FORCE)}? Comma alterPartitionName)*;
validateTableConstraintAction: VALIDATE CONSTRAINT constraintName;
cockroachAlterPrimaryKey: ALTER PRIMARY KEY USING COLUMNS
    LeftParen cockroachPrimaryKeyColumn (Comma cockroachPrimaryKeyColumn)* RightParen
    cockroachPrimaryKeyHash? createIndexStorageClause?;
cockroachPrimaryKeyColumn: columnName orderingSpecification?;
cockroachPrimaryKeyHash: USING HASH cockroachPrimaryKeyBuckets?;
cockroachPrimaryKeyBuckets: WITH BUCKET_COUNT EqualsOperator valueExpression;
alterAttachPartitionAction: ATTACH PARTITION tableName tablePartitionBound;
alterDetachPartitionAction: DETACH PARTITION tableName alterDetachPartitionMode?;
alterDetachPartitionMode: CONCURRENTLY | FINALIZE;
alterRowLevelSecurityAction: alterRowLevelSecurityMode ROW LEVEL SECURITY;
alterRowLevelSecurityMode:
      (ENABLE | DISABLE | FORCE)
    | NO FORCE;
setTableSchemaAction: SET SCHEMA schemaName;
addColumnDefinition: ADD COLUMN? alterColumnExistence? columnDefinition;
renameColumnDefinition: RENAME (COLUMN)? columnName TO identifier;
renameTableConstraintAction: RENAME CONSTRAINT constraintName TO identifier;
renameTableIndexAction: RENAME (INDEX|KEY) identifier TO identifier;
renameTableAction: RENAME (TO|AS)? qualifiedName;
alterColumnDefinition: ALTER COLUMN? alterColumnExistence? columnName alterColumnAction;
alterColumnExistence: IF NOT? EXISTS;
changeColumnDefinition: CHANGE COLUMN? alterColumnExistence?
    columnName alterTypedColumnSpec;
modifyColumnDefinition: MODIFY COLUMN? alterColumnExistence?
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
restartColumnIdentity: RESTART (WITH sequenceOptionValue)?;
dropColumnIdentity: DROP columnIdentityKeyword ifExistsSpec?;
setColumnDefaultClause: SET defaultClause;
dropColumnDefaultClause: DROP DEFAULT;
setColumnTypeClause: (SET DATA)? TYPE castTarget alterColumnUsingClause?;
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
selectOutfileTarget: OUTFILE StringLiteralContent
    selectFileCharacterSet? selectFileFields? selectFileLines?;
selectDumpfileTarget: DUMPFILE StringLiteralContent;
selectFileCharacterSet: CHARACTER SET (BINARY | identifier);
selectFileFields: (FIELDS | COLUMNS) (
      selectFieldsTerminated selectFieldsEnclosed? selectFieldsEscaped?
    | selectFieldsEnclosed selectFieldsEscaped?
    | selectFieldsEscaped
)?;
selectFieldsTerminated: TERMINATED BY StringLiteralContent;
selectFieldsEnclosed: (OPTIONALLY)?
    ENCLOSED BY StringLiteralContent;
selectFieldsEscaped: ESCAPED BY StringLiteralContent;
selectFileLines: LINES selectLinesStarting? selectLinesTerminated?;
selectLinesStarting: STARTING BY StringLiteralContent;
selectLinesTerminated: TERMINATED BY StringLiteralContent;
selectTempIntoClause: INTO TEMP tableName selectTempNoLogClause?;
selectTempNoLogClause: WITH NO LOG;
procedureAnalyseClause: PROCEDURE ANALYSE
    LeftParen (UnsignedInteger (Comma UnsignedInteger)?)? RightParen;
deleteStatement: DELETE deletePriority? deleteQuick? IGNORE?
    (
        FROM (joinedTable deleteUsingClause? | deleteTarget? forPortionClause? dmlOutputClause? deleteUsingClause?
            | deleteNamedTargets deleteUsingClause)
        | deleteNamedTargets dmlOutputClause? fromClause
        | deleteTarget forPortionClause?
    )
    whereClause? preferringClause? orderByClause? limitClause? queryOptionClause? dmlReturningClause?;
deletePriority: LOW_PRIORITY;
deleteQuick: QUICK;
deleteNamedTargets: deleteNamedTarget (Comma deleteNamedTarget)*;
deleteNamedTarget: qualifiedName (Period Asterisk)?;
deleteTarget: tableName ({validCorrelationNameFollows() && !preferringClauseAhead()}? AS? correlationName)?;
deleteUsingClause: USING tableReference (Comma fromClauseTerm)*;
forPortionClause: FOR PORTION OF identifier FROM valueExpression TO valueExpression;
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
    | ROWS_PER_BATCH EqualsOperator UnsignedInteger
    | (CHECK_CONSTRAINTS | FIRE_TRIGGERS | KEEP_NULLS | TABLOCK | ALLOW_ENCRYPTED_VALUE_MODIFICATIONS);
insertBulkOrderColumn: columnName orderingSpecification?;
insertPriority: (LOW_PRIORITY | DELAYED | HIGH_PRIORITY);
insertDestination: INTO TABLE? | OVERWRITE TABLE;
insertPartition: PARTITION LeftParen insertPartitionItem (Comma insertPartitionItem)* RightParen;
insertPartitionItem: columnName (EqualsOperator valueExpression)?;
insertTargetAlias: AS correlationName
    | {validCorrelationNameFollows() && !(_input.LA(1) == OVERRIDING) && _input.LA(1) != VALUE}? correlationName;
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
insertOverrideClause: OVERRIDING
    (SYSTEM | USER) VALUE;
insertConflictClause:
    ON CONFLICT insertConflictTarget? DO
        ( NOTHING | UPDATE SET setClauseList whereClause? )
    | ON DUPLICATE KEY UPDATE
        ( NOTHING | setClauseList whereClause? );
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
updatePriority: {updateModifierTargetAhead()}? LOW_PRIORITY;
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
mergeMatchSide: BY (SOURCE | TARGET);
mergeBranchPredicate: AND valueExpression?;
mergeUpdate: UPDATE SET setClauseList mergeActionWhere? mergeDeleteWhere?;
mergeDelete: DELETE;
mergeDeleteWhere: DELETE mergeActionWhere;
mergeInsert: INSERT (LeftParen insertColumnList RightParen)? (tableValueConstructor | DEFAULT VALUES)? mergeActionWhere?;
mergeActionWhere: WHERE valueExpression?;
mergeDoNothing: DO NOTHING;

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
rollbackForce: FORCE StringLiteralContent;
savepointStatement: SAVEPOINT identifier;
releaseSavepointStatement: RELEASE SAVEPOINT identifier;
lockTableStatement: LOCK TABLE tableName (Comma tableName)* IN tableLockMode MODE tableLockWait?;
tableLockMode:
      ROW (tableLockShare | tableLockExclusive)
    | tableLockShare (ROW tableLockExclusive | UPDATE tableLockExclusive?)?
    | tableLockExclusive
    | ACCESS (tableLockShare | tableLockExclusive);
tableLockShare: SHARE;
tableLockExclusive: EXCLUSIVE;
tableLockWait: NOWAIT | WAIT UnsignedInteger;

// session
sqlSessionStatement: (setCatalogStatement|setSchemaStatement|setNamesStatement|setSessionAuthorizationIdentifierStatement|
    setLocalTimeZoneStatement|setScopedTimeZoneStatement|setScopedSettingStatement|setIdentityInsertStatement|
    setTsqlToggleStatement|resetStatement|useStatement|alterSessionStatement|alterSystemStatement|branchSessionStatement|
    setBareSettingStatement|setBareListSettingStatement);
branchSessionStatement: (SESSION | BRANCH)
    branchSessionAction branchSessionName? branchSessionOptions?;
branchSessionAction: DROP | (START | APPLY | SHOW | DESCRIBE);
branchSessionName: branchSessionNamePart (Period branchSessionNamePart)?;
branchSessionNamePart: setIdentifier | StringLiteralContent | UnsignedInteger;
branchSessionOptions: WITH branchSessionOption (Comma branchSessionOption)*;
branchSessionOption: (setIdentifier | KEEP) EqualsOperator
    (setIdentifier | StringLiteralContent | UnsignedInteger | TRUE | FALSE | ON | NO);
alterSessionStatement: ALTER SESSION (
      SET alterParameterAssignment
    | ADVISE (COMMIT | ROLLBACK | NOTHING)
    | CLOSE DATABASE LINK qualifiedName
    | alterEnableDisable (
          COMMIT IN PROCEDURE
        | GUARD
        | alterParallelMode
    )
    | FORCE alterParallelMode
        (PARALLEL UnsignedInteger)?
    | alterResumableMode
);
alterEnableDisable: (ENABLE | DISABLE);
alterParallelMode: PARALLEL
    (QUERY | (DML | DDL));
alterResumableMode:
      ENABLE RESUMABLE
          (TIMEOUT UnsignedInteger)? (NAME characterStringLiteral)?
    | DISABLE RESUMABLE;
alterSystemStatement: ALTER SYSTEM (
      SET alterParameterAssignment alterSystemParameterOption*
    | RESET (ALL | setScopedSettingTarget) alterSystemParameterOption*
    | alterEnableDisable (
          RESTRICTED SESSION
        | DISTRIBUTED RECOVERY
    )
    | CHECKPOINT (GLOBAL | LOCAL)?
    | ARCHIVE LOG
        (ALL | (CURRENT | NEXT) | (SEQUENCE | GROUP) UnsignedInteger)?
    | DUMP ACTIVE SESSION
        HISTORY
    | FLUSH (BUFFER_CACHE | SHARED_POOL | FLASH_CACHE)
    | (DISCONNECT | KILL) SESSION characterStringLiteral
        (IMMEDIATE | POST_TRANSACTION)?
    | SWITCH LOGFILE
    | QUIESCE RESTRICTED
    | (SUSPEND | RESUME | UNQUIESCE | SHUTDOWN | REGISTER)
);
alterParameterAssignment: setScopedSettingTarget (TO | EqualsOperator)
    (DEFAULT | setScopedSettingValue (Comma setScopedSettingValue)*);
alterSystemParameterOption:
      SCOPE EqualsOperator
          (BOTH | (MEMORY | SPFILE))
    | (SID | COMMENT) EqualsOperator characterStringLiteral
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

setIdentityInsertStatement: SET IDENTITY_INSERT setIdentityInsertTarget setTsqlToggleMode;
setIdentityInsertTarget:
    (database=setIdentifier (Period schema=setIdentifier? Period | DoublePeriod) | schema=setIdentifier Period)?
    table=setIdentifier;
setIdentifier: bareIdentifier | DelimitedIdentifier | Quotted;

setTsqlToggleStatement: {isTsqlProceduralSyntax()}? SET setTsqlToggleOption (Comma setTsqlToggleOption)* setTsqlToggleMode;
// SQL Server's option names as recognized by JSqlParser 5.4 SetStatement.OnOffOption.
setTsqlToggleOption: (QUOTED_IDENTIFIER | CONCAT_NULL_YIELDS_NULL | CURSOR_CLOSE_ON_COMMIT | ARITHABORT | ARITHIGNORE | FMTONLY | NOCOUNT | NOEXEC | NUMERIC_ROUNDABORT | PARSEONLY | ANSI_DEFAULTS | ANSI_NULL_DFLT_OFF | ANSI_NULL_DFLT_ON | ANSI_NULLS | ANSI_PADDING | ANSI_WARNINGS | FORCEPLAN | SHOWPLAN_ALL | SHOWPLAN_TEXT | SHOWPLAN_XML | IMPLICIT_TRANSACTIONS | REMOTE_PROC_TRANSACTIONS | XACT_ABORT);
// The mode ends the command; the root's trailing-word recovery must not accept a second mode.
setTsqlToggleMode: (ON | OFF)
    {_input.LA(1) == Semicolon || _input.LA(1) == Token.EOF}?;

resetStatement: RESET (TIME ZONE | ALL | qualifiedName);
useStatement: USE SCHEMA? qualifiedName;

// utility statements
sqlUtilityStatement: truncateStatement | commentOnStatement | refreshMaterializedViewStatement | analyzeStatement
    | describeStatement | purgeStatement | showStatement | summarizeStatement | exasolImportStatement | exasolExportStatement;
truncateStatement: TRUNCATE TABLE? truncateTarget (Comma truncateTarget)* truncateIdentityMode? (CASCADE | RESTRICT)?;
truncateTarget: ONLY? tableName Asterisk?;
truncateIdentityMode: (RESTART | CONTINUE) IDENTITY;
commentOnStatement: COMMENT ON commentOnTarget IS (StringLiteralContent | NULL);
commentOnTarget: (TABLE | VIEW) tableName | COLUMN qualifiedName;
refreshMaterializedViewStatement: REFRESH MATERIALIZED VIEW
    (CONCURRENTLY tableName (WITH refreshDataKeyword)? | tableName (WITH NO? refreshDataKeyword)?);
refreshDataKeyword: DATA;
analyzeStatement: ANALYZE analyzeModifier? TABLE? tableName (Comma tableName)* analyzeHistogramClause?;
analyzeModifier: LOCAL | NO_WRITE_TO_BINLOG;
analyzeHistogramClause: (UPDATE | DROP) HISTOGRAM ON
    qualifiedName (Comma qualifiedName)* analyzeHistogramBuckets?;
analyzeHistogramBuckets: WITH UnsignedInteger BUCKETS;
describeStatement: (DESC | DESCRIBE) tableName;
purgeStatement: PURGE purgeTarget;
purgeTarget:
      TABLE tableName
    | INDEX qualifiedName
    | (RECYCLEBIN | DBA_RECYCLEBIN)
    | TABLESPACE qualifiedName (USER authorizationIdentifier)?;
showStatement: SHOW (showTables | showColumns | showIndex | showNamespaces | showCreate | showGrants | showSetting);
showTables: showExtended? FULL? TABLES showDatabase? showTableFilter?;
showExtended: EXTENDED;
showDatabase: (FROM | IN) qualifiedName;
showTableFilter: LIKE pattern | WHERE valueExpression;
showColumns: FULL? COLUMNS (FROM | IN) tableName showTableFilter?;
showIndex: INDEX (FROM | IN) tableName;
showNamespaces: (DATABASES | SCHEMAS) showTableFilter?;
showCreate: CREATE (TABLE | VIEW) tableName;
showGrants: GRANTS (FOR authorizationIdentifier)?;
showSetting: {_input.LA(1) != INDEX && _input.LA(1) != CREATE && !tokenAt(1, COLUMNS, TABLES, EXTENDED)
    && (!tokenAt(1, DATABASES, SCHEMAS, GRANTS) || _input.LA(2) == Period)}?
    (ALL | qualifiedName);
summarizeStatement: SUMMARIZE (directSubqueryExpression | tableName);

// Exasol data transfer: these spellings remain ordinary identifiers outside the transfer rules.
exasolImportStatement: exasolImportKeyword
    (INTO (exasolTransferTableName exasolTransferColumnList? | exasolImportInlineTarget))?
    exasolImportSource;
exasolImportFromItem: LeftParen exasolImportKeyword (INTO exasolImportInlineTarget)? exasolImportSource RightParen;
exasolImportKeyword: IMPORT;
exasolImportInlineTarget: LeftParen exasolImportColumn (Comma exasolImportColumn)* RightParen;
exasolImportColumn: columnName dataType typeModifier* columnAttribute* | exasolImportLikeClause;
exasolImportLikeClause: LIKE exasolTransferTableName
    (LeftParen exasolImportLikeColumn (Comma exasolImportLikeColumn)* RightParen)? createTableLikeOption*;
exasolImportLikeColumn: exasolTransferColumnReference (AS? columnName)?
    | Asterisk | qualifiedSelectStar | derivedColumn;
exasolExportStatement: EXPORT
    (exasolTransferTableName exasolTransferColumnList? | subquery) exasolExportDestination;
exasolTransferTableName: qualifiedName;
exasolTransferColumnReference: qualifiedName;
exasolTransferColumnList: LeftParen exasolTransferColumnReference (Comma exasolTransferColumnReference)* RightParen;

exasolImportSource: FROM (exasolDbmsImportSource | exasolFileImportSource | exasolTransferScript) exasolTransferErrors?;
exasolExportDestination: INTO (exasolDbmsExportDestination | exasolFileExportDestination | exasolTransferScript) exasolTransferErrors?;
exasolDbmsImportSource: exasolTransferDbmsType exasolTransferConnection
    (exasolTransferRemoteTable | exasolTransferSqlStatement+);
exasolDbmsExportDestination: exasolTransferDbmsType exasolTransferConnection
    (exasolTransferRemoteTable exasolDbmsDestinationOption* | exasolTransferSqlStatement);
exasolTransferDbmsType:
      (EXA | ORA)
    | JDBC (DRIVER EqualsOperator StringLiteralContent)?;
exasolTransferRemoteTable: TABLE exasolTransferTableName exasolTransferColumnList?;
exasolTransferSqlStatement: STATEMENT StringLiteralContent;
exasolDbmsDestinationOption: REPLACE | TRUNCATE | CREATED BY StringLiteralContent;

exasolTransferConnection: AT exasolTransferConnectionAddress exasolTransferCredentials? exasolCertificateVerification?;
exasolTransferCloudConnection: AT CLOUD exasolTransferCloudStorage
    exasolTransferConnectionAddress exasolTransferCredentials?;
exasolTransferCloudStorage:
      NONE
    | AZURE BLOBSTORAGE;
exasolTransferConnectionAddress: identifier | StringLiteralContent;
exasolTransferCredentials: USER StringLiteralContent IDENTIFIED BY StringLiteralContent;
exasolCertificateVerification:
      (IGNORE | VERIFY) CERTIFICATE exasolTransferPublicKey?
    | exasolTransferPublicKey;
exasolTransferPublicKey: PUBLIC KEY StringLiteralContent;

exasolFileImportSource: exasolTransferFileLocation
    (LeftParen (exasolCsvImportColumn (Comma exasolCsvImportColumn)* | exasolFbvImportColumn (Comma? exasolFbvImportColumn)*) RightParen)?
    exasolFileImportOption* exasolCertificateVerification?;
exasolFileExportDestination: exasolTransferFileLocation
    (LeftParen (exasolCsvExportColumn (Comma exasolCsvExportColumn)* | exasolFbvColumn (Comma? exasolFbvColumn)*) RightParen)?
    exasolFileExportOption* exasolCertificateVerification?;
exasolTransferFileLocation:
      exasolLocalTransfer exasolTransferFileType exasolTransferFile+
    | exasolTransferFileType exasolConnectionFileGroup+;
exasolTransferFileType: exasolCsvFileType | FBV;
exasolCsvFileType: CSV;
exasolLocalTransfer: LOCAL (SECURE)?;
exasolConnectionFileGroup: (exasolTransferCloudConnection | exasolTransferConnection) exasolTransferFile+;
exasolTransferFile: FILE StringLiteralContent;
exasolCsvImportColumn: exasolCsvColumnRange | UnsignedInteger exasolTransferFormat?;
exasolCsvExportColumn: exasolCsvColumnRange | UnsignedInteger exasolTransferFormat? exasolTransferDelimit?;
exasolCsvColumnRange:
      UnsignedInteger DoublePeriod UnsignedInteger
    | {exasolCompactCsvRangeAhead()}? DecimalLiteral (DecimalTrailingLiteral | Period UnsignedInteger);
exasolFbvImportColumn: exasolFbvColumn | START EqualsOperator UnsignedInteger;
exasolFbvColumn:
      SIZE EqualsOperator UnsignedInteger
    | exasolTransferFormat
    | PADDING EqualsOperator StringLiteralContent
    | ALIGN EqualsOperator (LEFT | RIGHT);
exasolTransferFormat: FORMAT EqualsOperator StringLiteralContent;
exasolTransferDelimit: DELIMIT EqualsOperator
    (ALWAYS | NEVER | AUTO);
exasolFileImportOption:
      (TRIM | (LTRIM | RTRIM))
    | SKIP_WORD EqualsOperator UnsignedInteger
    | ROW SIZE EqualsOperator UnsignedInteger
    | exasolFileCommonOption;
exasolFileExportOption:
      REPLACE | TRUNCATE | WITH COLUMN NAMES | BOOLEAN EqualsOperator StringLiteralContent
    | exasolTransferDelimit | exasolFileCommonOption;
exasolFileCommonOption:
      (NULL | ENCODING) EqualsOperator StringLiteralContent
    | ROW SEPARATOR EqualsOperator StringLiteralContent
    | COLUMN (SEPARATOR | DELIMITER) EqualsOperator StringLiteralContent;

exasolTransferScript: SCRIPT exasolTransferTableName exasolTransferConnection?
    (WITH exasolTransferScriptProperty+)?;
exasolTransferScriptProperty: identifier EqualsOperator StringLiteralContent;
exasolTransferErrors:
      ERRORS INTO exasolTransferErrorDestination
      (LeftParen valueExpression RightParen)? (REPLACE | TRUNCATE)? exasolTransferRejectLimit?
    | exasolTransferRejectLimit;
exasolTransferErrorDestination:
      (exasolLocalTransfer exasolCsvFileType | exasolCsvFileType (exasolTransferCloudConnection | exasolTransferConnection))
      exasolTransferFile
    | exasolTransferTableName;
exasolTransferRejectLimit: REJECT LIMIT
    (UnsignedInteger | UNLIMITED) (ERRORS)?;

callStatement:
      CALL ((qualifiedName | callOmittedSchemaName) (callStatementParams | {_input.LA(1) != LeftParen}? executeArgumentList)?
            | callStatementParams)?
    | (EXEC | EXECUTE) (FUNCTION | PROCEDURE)? (qualifiedName | callOmittedSchemaName)?
        (callStatementParams | executeArgumentList)?;
// The omitted schema is part of the name; a colon instead starts a bind argument.
callOmittedSchemaName: identifier (Period identifier)* DoublePeriod identifier (Period identifier)*;
callStatementParams: LeftParen (rowValueConstructorElement (Comma rowValueConstructorElement)*)? RightParen?;
executeArgumentList: executeArgument (Comma executeArgument)*;
// Check the full operand after any named assignment and keep an invalid or repeated suffix out of tail recovery.
executeArgument: (BatchVariableName EqualsOperator)? operand=rowValueConstructorElement
    ({isExecuteOutputOperand($operand.start)}? executeOutputMode)? {!executeOutputModeAhead()}?;
executeOutputMode: OUTPUT | OUT;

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
    (COUNT LeftParen Asterisk inCallFilterClause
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
   |RETURNING|RETURN|OUTPUT|OPTION|PREFERRING|FOR|OPTIMIZE|EMIT|PROCEDURE|LATERAL|GLOBAL|Identifier|FINAL|PREWHERE|SETTINGS
))|({!clickHouseSelectBoundaryAhead()}? (Identifier|FINAL|PREWHERE|SETTINGS))|({!queryTailKeywordAhead()}? (FOR|OPTIMIZE))
   |({!emitClauseAhead()}? EMIT)|({!procedureAnalyseAhead()}? PROCEDURE)
   |({_input.LA(2) != VIEW}? LATERAL)
   |({!clickHouseGlobalJoinAhead()}? GLOBAL)
  |(identifier Period)|(LeftParen anyUnexpected* RightParen))+;

tableHintKeywords: WITH | UPDATE | IN | KEY | JOIN | ORDER BY | GROUP BY;

nonReserved: expressionKeyword | typeNameKeyword | callModeKeyword | COMMITTED | REPEATABLE | SERIALIZABLE | TYPE | UNCOMMITTED |
    contextualWord |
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
     !((_input.LA(1) == PUBLIC) && _input.LA(2) == SYNONYM) &&
      !tokenAt(1, EXTENSION, PUBLICATION, SUBSCRIPTION)}? anyWord;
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
        constraintTriggerTarget triggerConstraintFromClause? constraintAttributes?
        triggerConstraintRowOrientation triggerWhenClause?
        constraintTriggerBody
    | (CREATE (OR (REPLACE|ALTER))?|RECREATE)
        (mysqlTriggerDefiner | {_input.LA(1) != DEFINER || _input.LA(2) != EqualsOperator}? routineCreateModifier)*
        TRIGGER (IF NOT EXISTS)? qualifiedName triggerHeaderPart* triggerBody?;
alterTriggerStatement: ALTER TRIGGER ifExistsSpec? qualifiedName triggerHeaderPart* (triggerBody|ddlStatementTail)?;
dropTriggerStatement: DROP TRIGGER ifExistsSpec? qualifiedName (ON tableName)? (Comma qualifiedName (ON tableName)?)* dropBehaviour?;
triggerHeaderPart: (BEFORE|AFTER|INSTEAD OF) triggerEventList?
    | ON tableName
    | FOR (EACH ROW mysqlTriggerOrder? | ROW | EACH? triggerStatementOrientation
        | {_input.LA(2) == Period || (_input.LA(1) != ROW && !(_input.LA(1) == STATEMENT))}? tableName)
    | REFERENCING triggerTransition+ | triggerWhenClause | anyWord | routineSignature;
triggerEventList: triggerEvent (OR triggerEvent)*;
triggerEvent: INSERT|UPDATE (OF columnNameList)?|DELETE|TRUNCATE|TRIGGER|anyWord;
triggerTransition: (NEW|OLD) (ROW|TABLE)? AS? identifier;
triggerConstraintFromClause: FROM tableName;
triggerConstraintRowOrientation: FOR EACH? ROW;
triggerStatementOrientation: STATEMENT;
triggerWhenClause: WHEN LeftParen valueExpression RightParen;

mysqlTriggerDefiner: mysqlDefiner;
mysqlDefiner: DEFINER EqualsOperator (CURRENT_USER LeftParen RightParen | triggerDefinerAccountPart triggerDefinerHost?);
triggerDefinerAccountPart: qualifiedName | StringLiteralContent;
// The lexer already combines @ and a bare host name into a single token.
triggerDefinerHost: At triggerDefinerAccountPart | BatchVariableName;
mysqlTriggerOrder: (FOLLOWS | PRECEDES) qualifiedName;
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
// Recover orphan commas only at list entry or after a consumed semicolon, not after a potentially incomplete SELECT.
proceduralStatements: proceduralStrayComma* (proceduralStatement (Semicolon proceduralStrayComma*)?)*;
proceduralStatement: proceduralTryCatch|proceduralBlock|proceduralIf|proceduralCase|proceduralLoop|proceduralRepeat|localRoutineDeclaration
    |cursorDeclaration|cursorOperation|localRelationDeclaration|declaredLocalVariable
    |createTableStatement|dropTableStatement|selectStatementSingleRow|directSqlDataStatement
    |callStatement|variableAssignmentStatement|oracleBlockStatement|proceduralStatementTokens;
oracleBlockStatement: oracleBlockAssignment | oracleBlockNullStatement
    | {oracleBlockStatementsSupported}? oracleBlockImplicitCall;
oracleBlockAssignment: (qualifiedName | namedParameter) Colon EqualsOperator valueExpression;
oracleBlockNullStatement: NULL;
oracleBlockImplicitCall: {_input.LA(1) != RETURN && !tokenAt(1, RAISE, GOTO, EXIT, CONTINUE)}?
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
proceduralStatementTokens: ~(Semicolon|Period|Comma|BEGIN|DECLARE|END|ELSE|ELSEIF|ELSIF|THEN|WHEN|IF|CASE|LOOP|WHILE|FOR|REPEAT|UNTIL|EXCEPTION|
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
localVariableDeclaration: DECLARE? localVariableDeclarationContents;
// Native conditions have no permissive anyUnexpected tail: otherwise BEGIN/SELECT can become part of the condition.
nativeProceduralCondition: valueExpression;
firebirdBlock: {isFirebirdProceduralSyntax()}?
    (declaredLocalVariable Semicolon)* proceduralBlock;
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
oracleConstantKeyword: CONSTANT;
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
      VERBOSE explainJsonFormatName
    | (ANALYZE | VERBOSE | COSTS | BUFFERS | TIMING | SUMMARY | SETTINGS | WAL | GENERIC_PLAN | MEMORY) explainBooleanValue?
    | FORMAT EqualsOperator? explainFormatName?
    | SERIALIZE (BINARY | (NONE | TEXT))?;
explainFormatName: (TEXT | XML | explainJsonFormatName | YAML);
explainBooleanValue:
      TRUE | FALSE | ON | OFF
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
    | qualifiedName googleSqlTypeParameters?;
googleSqlTypeParameters: LeftParen UnsignedInteger (Comma UnsignedInteger)? RightParen;

// Positions that accept ordinary names but not other non-reserved keyword tokens.
plainIdentifier: Identifier | contextualWord;
contextualWord: ACCESS | ACTIVE | ADMIN | ADVISE | AGGREGATE | ALGORITHM | ALIGN | ALLOW
    | ALLOW_ENCRYPTED_VALUE_MODIFICATIONS | ALWAYS | ANALYSE | ANALYZE | ANSI_DEFAULTS | ANSI_NULLS
    | ANSI_NULL_DFLT_OFF | ANSI_NULL_DFLT_ON | ANSI_PADDING | ANSI_WARNINGS | APPEND_ONLY | APPLY | ARCHIVE
    | ARITHABORT | ARITHIGNORE | ASOF | ATTACH | ATTRIBUTE | AUTO | AZURE | BACKUP | BASE64 | BERNOULLI | BLOB
    | BLOBSTORAGE | BRANCH | BREADTH | BROADCAST | BROWSE | BUCKETS | BUCKET_COUNT | BUFFERS | BUFFER_CACHE
    | BYPASSRLS | BYTE | CACHE | CANONICAL | CERTIFICATE | CHANGE | CHARSET | CHECKPOINT | CHECK_CONSTRAINTS
    | CLASS | CLOB | CLOUD | CLUSTERED | COLLATION | COLUMNS | COMMENT | COMMENTS | COMPLETION | COMPRESSION
    | CONCAT_NULL_YIELDS_NULL | CONDITIONAL | CONFIGURATION | CONFLICT | CONNECT | CONNECTION | CONSTANT
    | CONTINUE | CONVERSION | COSTS | CREATED | CREATEDB | CREATEROLE | CS | CSV | CURRENT_ROLE
    | CURSOR_CLOSE_ON_COMMIT | CYCLE | DATA | DATABASES | DAYS | DAY_HOUR | DAY_MINUTE | DAY_SECOND | DBA_RECYCLEBIN | DDL
    | DEFAULTS | DELAYED | DELIMIT | DELIMITER | DEPTH | DESCRIBE | DETACH | DICTIONARY | DIRECTORY | DISABLE
    | DISALLOW | DISCARD | DISCONNECT | DISTINCTROW | DISTRIBUTED | DML | DOMAIN | DRIVER | DUMP | DUMPFILE
    | DUPLICATE | ELEMENTS | ENABLE | ENCLOSED | ENCODING | ENCRYPTED | ENCRYPTION | ENDS | ENFORCED | ENGINE
    | ENUM | ERRORS | ESCAPED | EVENT | EVERY | EXA | EXCHANGE | EXCLUDING | EXCLUSIVE | EXIT | EXPLICIT
    | EXPORT | EXTEND | EXTENDED | EXTENSION | EXTERNALLY | FAMILY | FBV | FIELDS | FILE | FILL | FINAL
    | FINALIZE | FIRE_TRIGGERS | FLASH_CACHE | FLUSH | FMTONLY | FOLLOWS | FORCE | FORCEPLAN | FULLTEXT
    | FUNCTIONS | G_WORD | GENERIC_PLAN | GLOBALLY | GOTO | GRACE | GRANT | GRANTED | GRANTS | GUARD | HASH | HIGH
    | HIGH_PRIORITY | HISTOGRAM | HISTORY | HOURS | HOUR_MINUTE | HOUR_SECOND | IDENTIFIED | IDENTITY
    | IDENTITY_INSERT | IMPLICIT_TRANSACTIONS | IMPORT | INCLUDE | INCLUDE_NULL_VALUES | INCLUDING | INCREMENT
    | INDEXES | INFORMATION | INHERIT | INOUT | INTERLEAVE | INTERPOLATE | INVERSE | INVISIBLE | JDBC | JSON
    | JSON_TABLE | K_WORD | KEEP_NULLS | KEYS | KEY_BLOCK_SIZE | KILL | LAX | LESS | LINEAR | LINES | LINK | LIST
    | LOCKED | LOG | LOGFILE | LOGIN | LOW | LOW_PRIORITY | LTRIM | M_WORD | MAINTAIN | MATCHING | MAXVALUE
    | MAX_ROWS | MEMORY | METHOD | MILLISECOND | MILLISECONDS | MINUTES | MINUTE_SECOND | MINVALUE | MIN_ROWS
    | MODIFY | MODULUS | MOVEMENT | MULTIRANGE_TYPE_NAME | NCLOB | NESTED | NEVER | NOBYPASSRLS | NOCACHE
    | NOCOUNT | NOCREATEDB | NOCREATEROLE | NOCYCLE | NOEXEC | NOINHERIT | NOKEEP | NOLOCK | NOLOGIN
    | NOMAXVALUE | NOMINVALUE | NONCLUSTERED | NONE | NOORDER | NOREPLICATION | NOSUPERUSER | NOTHING
    | NOVALIDATE | NOWAIT | NO_WRITE_TO_BINLOG | NULL_FILTERED | NUMERIC_ROUNDABORT | OBJECTS | OFF | OMIT
    | OPERATOR | OPTIONALLY | OPTIONS | ORA | ORDINALITY | OUT | OUTFILE | OVERRIDING | OVERWRITE | OWNED
    | OWNER | PADDING | PARALLEL | PARAMETER | PARENT | PARSEONLY | PARSER | PARTITIONING | PARTITIONS
    | PASSWORD | PATH | PERIOD | PERMISSIVE | PIVOT | PLUS | POLICY | PORTION | POST_TRANSACTION | PRECEDES
    | PREWHERE | PRIVILEGES | PROCEDURAL | PROCEDURES | PUBLIC | PUBLICATION | PURGE | QUARTER | QUICK
    | QUIESCE | QUOTED_IDENTIFIER | QUOTES | RAISE | RANDOM | RAW | REBUILD | RECOVERY | RECYCLEBIN | REFRESH
    | REGISTER | REJECT | REMAINDER | REMOTE | REMOTE_PROC_TRANSACTIONS | REMOVE | REORGANIZE | REPAIR
    | REPLICA | REPLICATION | RESTART | RESTRICTED | RESTRICTIVE | RESUMABLE | RESUME | REVOKE | ROOT | ROUTINE
    | ROUTINES | ROWS_PER_BATCH | ROW_FORMAT | RR | RS | RTRIM | SAMPLE | SCALAR | SCALARS | SCHEDULE | SCHEMAS
    | SCOPE | SCRIPT | SEARCH | SECONDS | SECURE | SECURITY | SEED | SEMI | SEQUENCES | SERIAL | SERIALIZE
    | SERVER | SETTINGS | SHARE | SHARED_POOL | SHOW | SHOWPLAN_ALL | SHOWPLAN_TEXT | SHOWPLAN_XML | SHUFFLE
    | SHUTDOWN | SIBLINGS | SID | SIMPLE | SKIP_WORD | SLAVE | SOURCE | SPATIAL | SPFILE | SQL_CACHE
    | SQL_CALC_FOUND_ROWS | SQL_NO_CACHE | STALENESS | START | STARTING | STARTS | STATEMENT | STATISTICS
    | STEP | STORAGE | STREAM | STRICT | STRING | SUBPARTITION | SUBPARTITIONS | SUBSCRIPTION | SUBTYPE
    | SUBTYPE_DIFF | SUBTYPE_OPCLASS | SUMMARIZE | SUMMARY | SUPERUSER | SUSPEND | SWITCH | SYSID | SYSTEM
    | SYSTEM_TIME | SYSTEM_VERSION | TABLES | TABLESAMPLE | TABLESPACE | TABLOCK | TARGET | TEMPLATE
    | TERMINATED | TEXT | THAN | TIMEOUT | TIMING | TRANSFORM | TUMBLING | TYPES | UNCONDITIONAL | UNLIMITED
    | UNLOGGED | UNPIVOT | UNQUIESCE | UR | USAGE | UTF16 | UTF32 | UTF8 | VALID | VALIDATE | VALIDATION
    | VARCHAR2 | VARIADIC | VERBOSE | VERIFY | VERSION | VISIBLE | VOLATILE | WAIT | WAL | WEEK
    | WITHOUT_ARRAY_WRAPPER | WRAPPER | XACT_ABORT | XML | XMLDATA | XMLSCHEMA | XMLTABLE | XSINIL | YAML
    | YEAR_MONTH | YES;

joinOnSpecification: joinCondition additionalJoinCondition*;
constraintTriggerTarget: ON tableName;
constraintTriggerBody: EXECUTE (FUNCTION | PROCEDURE) (qualifiedName | callOmittedSchemaName)?
    (callStatementParams | executeArgumentList)?;
declaredLocalVariable: DECLARE localVariableDeclarationContents;
localVariableDeclarationContents: VARIABLE? (
    localTypedVariable (Comma localTypedVariable)*
    | identifier (Comma identifier)+ localVariableType? (DEFAULT valueExpression)?
    | identifier (DEFAULT valueExpression)?
);
explainJsonFormatName: JSON;
proceduralStrayComma: bad=Comma {notifyErrorListeners($bad, "Unexpected comma between procedural statements", null);};
