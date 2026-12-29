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
lexer grammar SQLStandardLexer;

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
    import org.jkiss.dbeaver.model.sql.*;
    import org.jkiss.dbeaver.model.lsm.*;
}

@lexer::members {
    private Map<String, String> knownIdentifierQuotes = Collections.emptyMap();
    private int[] knownIdentifierQuoteHeads = new int[0];
    private int knownIdentifierLongestHead = 0;
    private int lastIdentifierStart = 0;
    private int lastIdentifierEnd = 0;
    private int lastIdentifierLength = 0;

    private boolean isAnonymousParametersEnabled;
    private boolean isNamedParametersEnabled;
    private boolean hashLineCommentsEnabled = true;
    private boolean slashLineCommentsEnabled;
    private boolean nestedBlockCommentsSupported;
    private boolean postgreSQLSymbolicOperatorsSupported;

    private boolean useCustomAnonymousParamMark;
    private char customAnonymousParamMark;

    private boolean useCustomNamedParamPrefix;
    private List<Map.Entry<Integer, Set<String>>> customNamedParamPrefixes;

    public SQLStandardLexer(CharStream input, LSMAnalyzerParameters parameters) {
        this(input);
        this.knownIdentifierQuotes = parameters.knownIdentifierQuotes();
        this.knownIdentifierLongestHead = this.knownIdentifierQuotes.size() < 1 ? 0 : knownIdentifierQuotes.keySet().stream().mapToInt(k -> k.length()).max().getAsInt();
        this.knownIdentifierQuoteHeads = this.knownIdentifierQuotes.keySet().stream().mapToInt(s -> s.charAt(0)).toArray();

        this.isAnonymousParametersEnabled = parameters.isAnonymousSqlParametersEnabled();
        this.isNamedParametersEnabled = parameters.isSqlParametersEnabled();
        this.hashLineCommentsEnabled = parameters.hashLineCommentsEnabled();
        this.slashLineCommentsEnabled = parameters.slashLineCommentsEnabled();
        this.nestedBlockCommentsSupported = parameters.supportsNestedBlockComments();
        this.postgreSQLSymbolicOperatorsSupported = parameters.supportsPostgreSQLSymbolicOperators();

        this.useCustomAnonymousParamMark = parameters.isAnonymousSqlParametersEnabled() && Character.compare(parameters.anonymousParameterMark(), SQLConstants.DEFAULT_PARAMETER_MARK) != 0;
        this.customAnonymousParamMark = parameters.anonymousParameterMark();

        this.useCustomNamedParamPrefix = parameters.isSqlParametersEnabled() && parameters.namedParameterPrefixes().stream().map(e -> e.getValue()).anyMatch(
            ss -> ss.contains(String.valueOf(SQLConstants.DEFAULT_PARAMETER_PREFIX)) ? ss.size() > 1 : ss.size() > 0
        );
        this.customNamedParamPrefixes = parameters.namedParameterPrefixes();
    }

    private void consumeNestedBlockComment() {
        int depth = 1;
        while (depth > 0 && _input.LA(1) != EOF) {
            int current = _input.LA(1);
            int following = _input.LA(2);
            if (current == '/' && following == '*') {
                depth++;
                getInterpreter().consume(_input);
            } else if (current == '*' && following == '/') {
                depth--;
                getInterpreter().consume(_input);
            }
            getInterpreter().consume(_input);
        }
        if (depth != 0) {
            notifyListeners(new LexerNoViableAltException(this, _input, _tokenStartCharIndex, null));
        }
    }

    private class QuottedIdentifierConsumer {
        private final CharStream input;
        private int pos;
        private StringBuilder captured = new StringBuilder();
        private String expectedTail;

        public QuottedIdentifierConsumer(final CharStream input) {
            this.input = input;
            this.pos = 0;
        }

        public String captured() {
            return this.captured.toString();
        }

        public boolean isEscapeable() {
            return captured.equals(expectedTail);
        }

        public boolean tryConsumeHead() {
            do {
                int c = input.LA(++pos);
                if (c == EOF) {
                    return false;
                }
                captured.append((char) c);
                if (pos > knownIdentifierLongestHead) {
                    return false;
                }
                expectedTail = knownIdentifierQuotes.get(captured.toString());
            } while (expectedTail == null);
            return true;
        }

        public boolean tryConsumeEscapedEntry() {
            StringBuilder follow = new StringBuilder();
            while (follow.length() < expectedTail.length()) {
                int c = input.LA(++pos);
                if (c == EOF) {
                    return false;
                }
                follow.append((char) c);
            }
            if (follow.toString().equals(expectedTail)) {
                captured.append(follow);
                return true;
            } else {
                return false;
            }
        }

        public boolean tryConsumeBody() {
            do {
                int c = input.LA(++pos);
                if (c == EOF) {
                    return false;
                }
                captured.append((char) c);
            } while (!captured.toString().endsWith(expectedTail));
            return true;
        }
    }

    private boolean tryConsumeQuottedIdentifier(final CharStream input) {
        if (input.index() < 1) {
            return false;
        }
        if (!org.jkiss.utils.ArrayUtils.contains(knownIdentifierQuoteHeads, input.LA(1))) {
            return false;
        }

        var c = new QuottedIdentifierConsumer(input);
        if (!c.tryConsumeHead()) {
            return false;
        }
        if (!c.tryConsumeBody()) {
            return false;
        }
        if (c.isEscapeable()) {
            while (c.tryConsumeEscapedEntry()) {
                if (!c.tryConsumeBody()) {
                    return false;
                }
            }
        }

        lastIdentifierStart = input.index();
        lastIdentifierLength = c.captured().length();
        lastIdentifierEnd = input.index() + c.captured().length();
        return true;
    }

    private boolean isIdentifierEndReached(final CharStream input) {
        return _input.index() < lastIdentifierEnd;
    }

    int lastNamedParameterPrefixEnd = -1;

    // PostgreSQL's dollar-quote delimiters take precedence over dollar-prefixed parameters.
    private boolean isDollarQuoteDelimiter(final CharStream input) {
        if (input.LA(1) != '$') {
            return false;
        }
        int next = input.LA(2);
        if (next == '$') {
            return true;
        }
        if (!Character.isLetter(next) && next != '_') {
            return false;
        }
        for (int i = 3; ; i++) {
            int c = input.LA(i);
            if (c == '$') {
                return true;
            }
            if (c == EOF || !Character.isLetterOrDigit(c) && c != '_') {
                return false;
            }
        }
    }

    private boolean closesDollarQuoteDelimiter(final CharStream input) {
        if (input.LA(1) != '$' || input.index() < 2) {
            return false;
        }
        int i = -1;
        int c = input.LA(i);
        if (!Character.isLetterOrDigit(c) && c != '_') {
            return false;
        }
        do {
            c = input.LA(--i);
        } while (Character.isLetterOrDigit(c) || c == '_');
        return c == '$';
    }

    private boolean tryConsumeNamedParameterPrefix(final CharStream input) {
        if (input.index() < 1 || isDollarQuoteDelimiter(input) || closesDollarQuoteDelimiter(input)) {
            lastNamedParameterPrefixEnd = -1;
            return false;
        }

        int pos = 0;
        String captured = "";
        for (Map.Entry<Integer, Set<String>> e: this.customNamedParamPrefixes) {
            int prefixLength = e.getKey();
            while (captured.length() < prefixLength) {
                int c = input.LA(++pos);
                if (c == EOF) {
                    lastNamedParameterPrefixEnd = -1;
                    return false;
                } else {
                    captured += (char)c;
                }
            }
            // The default prefix already has its own token, also used by SQL expressions.
            if (e.getValue().contains(captured)
                && !(captured.length() == 1 && captured.charAt(0) == SQLConstants.DEFAULT_PARAMETER_PREFIX)) {
                lastNamedParameterPrefixEnd = input.index() + captured.length();
                return true;
            }
        }

        lastNamedParameterPrefixEnd = -1;
        return false;
    }

    private boolean isNamedParameterPrefixEndReached(final CharStream input) {
        return _input.index() < lastNamedParameterPrefixEnd;
    }

}

DelimitedIdentifier: { tryConsumeQuottedIdentifier(_input) }? ({isIdentifierEndReached(_input)}? .)+;

CustomAnonymousParameterMark: { useCustomAnonymousParamMark && _input.index() >=0 && (char)_input.LA(1) == customAnonymousParamMark }? . ;
CustomNamedParameterPrefix: { useCustomNamedParamPrefix && tryConsumeNamedParameterPrefix(_input) }? ({isNamedParameterPrefixEndReached(_input)}? .)+;
BatchVariableName: At Identifier;
ClientVariableName: Dollar LeftBrace Identifier RightBrace;

// letters to support case-insensitivity for keywords
fragment A:[aA];
fragment B:[bB];
fragment C:[cC];
fragment D:[dD];
fragment E:[eE];
fragment F:[fF];
fragment G:[gG];
fragment H:[hH];
fragment I:[iI];
fragment J:[jJ];
fragment K:[kK];
fragment L:[lL];
fragment M:[mM];
fragment N:[nN];
fragment O:[oO];
fragment P:[pP];
fragment Q:[qQ];
fragment R:[rR];
fragment S:[sS];
fragment T:[tT];
fragment U:[uU];
fragment V:[vV];
fragment W:[wW];
fragment X:[xX];
fragment Y:[yY];
fragment Z:[zZ];


// keywords
ACTION: A C T I O N ;
ADD: A D D ;
AFTER: A F T E R ;
ALL: A L L ;
ALTER: A L T E R ;
AND: A N D ;
ANY: A N Y ;
ARRAY: A R R A Y;
AS: A S ;
ASC: A S C ;
ATOMIC: A T O M I C ;
AUTHORIZATION: A U T H O R I Z A T I O N ;
AUTO_INCREMENT: A U T O '_' I N C R E M E N T ;
BEFORE: B E F O R E ;
BETWEEN: B E T W E E N ;
BEGIN: B E G I N ;
BLOCK: B L O C K ;
BY: B Y ;
CALL: C A L L;
CASCADE: C A S C A D E ;
CASCADED: C A S C A D E D ;
CASE: C A S E ;
CAST: C A S T ;
CATALOG: C A T A L O G ;
CHARACTER: C H A R A C T E R ;
CHECK: C H E C K ;
COALESCE: C O A L E S C E ;
COLUMN: C O L U M N ;
COMMIT: C O M M I T ;
COMMITTED: C O M M I T T E D ;
CATCH: C A T C H ;
CLOSE: C L O S E ;
CONCURRENTLY: C O N C U R R E N T L Y ;
CONSTRAINT: C O N S T R A I N T ;
CONSTRAINTS: C O N S T R A I N T S ;
CORRESPONDING: C O R R E S P O N D I N G ;
COUNT: C O U N T ;
CREATE: C R E A T E ;
CUBE: C U B E ;
CURSOR: C U R S O R ;
CROSS: C R O S S ;
CURRENT_USER: C U R R E N T '_' U S E R ;
CURRENT: C U R R E N T ;
DATE: D A T E ;
DATABASE: D A T A B A S E ;
DAY: D A Y ;
DECLARE: D E C L A R E ;
DEALLOCATE: D E A L L O C A T E ;
DEFAULT: D E F A U L T ;
DEFINER: D E F I N E R ;
DEFERRABLE: D E F E R R A B L E ;
DEFERRED: D E F E R R E D ;
DENSE_RANK: D E N S E '_' R A N K ;
DELETE: D E L E T E ;
DESC: D E S C ;
DISTINCT: D I S T I N C T ;
DROP: D R O P ;
DO: D O ;
EACH: E A C H ;
FETCH: F E T C H ;
ELSE: E L S E ;
ELSEIF: E L S E I F ;
ELSIF: E L S I F ;
END: E N D ;
ERROR: E R R O R ;
EXCEPTION: E X C E P T I O N ;
EXPLAIN: E X P L A I N ;
ESCAPE: E S C A P E ;
EXCEPT: E X C E P T ;
EXCLUDE: E X C L U D E ;
EXEC: E X E C;
EXECUTE: E X E C U T E;
EXISTS: E X I S T S ;
EXTRACT: E X T R A C T ;
FALSE: F A L S E ;
FIRST: F I R S T ;
FILTER: F I L T E R ;
FOLLOWING: F O L L O W I N G ;
FOREIGN: F O R E I G N ;
FOR: F O R ;
FROM: F R O M ;
FULL: F U L L ;
FUNCTION: F U N C T I O N ;
GENERATED: G E N E R A T E D;
GLOBAL: G L O B A L ;
GROUP: G R O U P ;
GROUPING: G R O U P I N G ;
GROUPS: G R O U P S ;
HAVING: H A V I N G ;
HANDLER: H A N D L E R ;
HOUR: H O U R ;
IF: I F ;
IGNORE: I G N O R E ;
ILIKE: I L I K E ;
IMMEDIATE: I M M E D I A T E ;
IN: I N ;
INSTEAD: I N S T E A D ;
INDICATOR: I N D I C A T O R ;
INITIALLY: I N I T I A L L Y ;
INNER: I N N E R ;
INDEX: I N D E X ;
INSERT: I N S E R T ;
INTERSECT: I N T E R S E C T ;
INTERVAL: I N T E R V A L ;
INTO: I N T O ;
IS: I S ;
ISOLATION: I S O L A T I O N ;
JOIN: J O I N ;
KEY: K E Y ;
KEEP: K E E P ;
LATERAL: L A T E R A L;
LEFT: L E F T ;
LEVEL: L E V E L ;
LANGUAGE: L A N G U A G E ;
LAST: L A S T ;
LIKE: L I K E ;
LIMIT: L I M I T ;
LOCAL: L O C A L ;
LOOP: L O O P ;
MATCH: M A T C H ;
MATERIALIZED: M A T E R I A L I Z E D ;
MINUTE: M I N U T E ;
MONTH: M O N T H ;
NAMES: N A M E S ;
NATURAL: N A T U R A L ;
NEW: N E W ;
NEXT: N E X T ;
NO: N O ;
NOT: N O T ;
NOTNULL: N O T N U L L;
NULL: N U L L ;
NULLIF: N U L L I F ;
NULLS: N U L L S ;
OF: O F;
OLD: O L D ;
OPEN: O P E N ;
OFFSET: O F F S E T;
ON: O N ;
ONLY: O N L Y ;
OPTION: O P T I O N ;
OPTIMIZE: O P T I M I Z E ;
OR: O R ;
ORDER: O R D E R ;
OTHERS: O T H E R S ;
OUTER: O U T E R ;
OVER: O V E R ;
OVERFLOW: O V E R F L O W ;
OVERLAPS: O V E R L A P S ;
PARTIAL: P A R T I A L ;
PARTITION: P A R T I T I O N ;
PRECEDING: P R E C E D I N G ;
PRESERVE: P R E S E R V E ;
PLAN: P L A N ;
PROCEDURE: P R O C E D U R E ;
PRIOR: P R I O R ;
PROC: P R O C ;
PRIMARY: P R I M A R Y ;
QUALIFY: Q U A L I F Y ;
QUERY: Q U E R Y ;
RANGE: R A N G E ;
RELATIVE: R E L A T I V E ;
READ: R E A D ;
RECREATE: R E C R E A T E ;
RECURSIVE: R E C U R S I V E;
REFERENCING: R E F E R E N C I N G ;
REFERENCES: R E F E R E N C E S ;
REGEXP: R E G E X P;
RENAME : R E N A M E;
REPEATABLE: R E P E A T A B L E ;
REPEAT: R E P E A T ;
REPLACE: R E P L A C E ;
RESPECT: R E S P E C T ;
RETURN: R E T U R N ;
RETURNS: R E T U R N S ;
RESTRICT: R E S T R I C T ;
RIGHT: R I G H T ;
ROLE: R O L E ;
ROLLBACK: R O L L B A C K ;
ROLLUP: R O L L U P ;
ROW: R O W ;
ROWS: R O W S ;
SCHEMA: S C H E M A ;
SECOND: S E C O N D ;
SELECT: S E L E C T ;
SEPARATOR: S E P A R A T O R ;
SEQUENCE: S E Q U E N C E ;
SERIALIZABLE: S E R I A L I Z A B L E ;
SESSION: S E S S I O N ;
SESSION_USER: S E S S I O N '_'U S E R ;
SET: S E T ;
SETS: S E T S ;
SIGNAL: S I G N A L ;
SOME: S O M E ;
STRAIGHT_JOIN: S T R A I G H T '_' J O I N ;
SYNONYM: S Y N O N Y M ;
SYSTEM_USER: S Y S T E M '_'U S E R ;
TABLE: T A B L E ;
TEMP: T E M P ;
TEMPORARY: T E M P O R A R Y ;
THEN: T H E N ;
TRIGGER: T R I G G E R ;
TRY: T R Y ;
TIME: T I M E ;
TIMESTAMP: T I M E S T A M P ;
TIMEZONE_HOUR: T I M E Z O N E '_'H O U R ;
TIMEZONE_MINUTE: T I M E Z O N E '_'M I N U T E ;
TO: T O ;
TRANSACTION: T R A N S A C T I O N ;
TRUNCATE: T R U N C A T E ;
TRUE: T R U E ;
TYPE: T Y P E ;
UNBOUNDED: U N B O U N D E D ;
UNCOMMITTED: U N C O M M I T T E D ;
UNION: U N I O N ;
UNIQUE: U N I Q U E ;
UNKNOWN: U N K N O W N ;
UNTIL: U N T I L ;
UPDATE: U P D A T E ;
USER: U S E R ;
USING: U S I N G ;
VALUE: V A L U E ;
VALUES: V A L U E S ;
VAR: V A R ;
VARIABLE: V A R I A B L E ;
VIEW: V I E W ;
WHEN: W H E N ;
WHERE: W H E R E ;
WHILE: W H I L E ;
WITH: W I T H ;
WITHIN: W I T H I N ;
WINDOW: W I N D O W ;
WITHOUT: W I T H O U T ;
WORK: W O R K ;
WRITE: W R I T E ;
YEAR: Y E A R ;
ZONE: Z O N E ;
TOP: T O P ;
PERCENT: P E R C E N T ;
TIES: T I E S ;

// Non-reserved words used in type names.
BIT: B I T;
DATETIME: D A T E T I M E;
DOUBLE: D O U B L E;
PRECISION: P R E C I S I O N;
VARYING: V A R Y I N G;

// Call modifiers that also remain usable as ordinary identifiers.
CONTENT: C O N T E N T;
DOCUMENT: D O C U M E N T;
CONNECT_BY_ROOT: C O N N E C T '_' B Y '_' R O O T;
BINARY: B I N A R Y;
CHAR: C H A R;
NCHAR: N C H A R;
NATIONAL: N A T I O N A L;
LARGE: L A R G E;
OBJECT: O B J E C T;
MAX: M A X;
MIN: M I N;

// Contextual expression keywords are also accepted as identifiers by the parser.
ABSENT: A B S E N T;
APPROXIMATE: A P P R O X I M A T E;
AT: A T;
BOTH: B O T H;
COLLATE: C O L L A T E;
CONVERT: C O N V E R T;
DIV: D I V;
EMPTY: E M P T Y;
FN: F N;
FORMAT: F O R M A T;
INTERPRET: I N T E R P R E T;
JSON_ARRAY: J S O N '_' A R R A Y;
JSON_ARRAYAGG: J S O N '_' A R R A Y A G G;
JSON_EXISTS: J S O N '_' E X I S T S;
JSON_OBJECT: J S O N '_' O B J E C T;
JSON_OBJECTAGG: J S O N '_' O B J E C T A G G;
JSON_QUERY: J S O N '_' Q U E R Y;
JSON_VALUE: J S O N '_' V A L U E;
LEADING: L E A D I N G;
OVERLAY: O V E R L A Y;
PASSING: P A S S I N G;
PLACING: P L A C I N G;
RETURNING: R E T U R N I N G;
SAFE_CAST: S A F E '_' C A S T;
SUBSTRING: S U B S T R I N G;
TRAILING: T R A I L I N G;
TRIM: T R I M;
TRY_CAST: T R Y '_' C A S T;
XMLFOREST: X M L F O R E S T;
XMLPARSE: X M L P A R S E;
XMLELEMENT: X M L E L E M E N T;
NAME: N A M E;
STRUCT: S T R U C T;
MAP: M A P;
XMLSERIALIZE: X M L S E R I A L I Z E;
AGAINST: A G A I N S T;
ASYMMETRIC: A S Y M M E T R I C;
BOOLEAN: B O O L E A N;
EXPANSION: E X P A N S I O N;
ISNULL: I S N U L L;
MODE: M O D E;
SIMILAR: S I M I L A R;
SYMMETRIC: S Y M M E T R I C;

// symbols
At: '@';
DoubleDollar: '$$';
Dollar: '$';
EqualsOperator: '=';
NotEqualsOperator: '<>' | '!=' | '^=';
RightParen: ')';
LeftParen: '(';
SingleQuote: '\'';
BackQuote: '`';
Comma: ',';
TypeCast: '::';
Colon: ':';
Semicolon: ';';
Ampersand: '&';
DoubleAmpersand: '&&';
Asterisk: '*';
Solidus: '/';
ConcatenationOperator: '|' OperatorWhitespace* '|';
Percent: '%';
Period: '.';
DoublePeriod: '..';
DoubleQuote: '"';
GreaterThanOperator: '>';
GreaterThanOrEqualsOperator: '>=';
LessThanOperator: '<';
LessThanOrEqualsOperator: '<=';
LeftBracket: '[';
RightBracket: ']';
LeftBrace: '{';
RightBrace: '}';
MinusSign: '-';
PlusSign: '+';
QuestionMark: '?';
Underscore: '_';
PipeArrow: '|>';
VerticalBar: '|';
Tilda: '~';
Hashtag: '#';
// Keep the competing spellings for "<@name", unary "!~", and "<#..." in other dialects.
PostgreSQLContainmentOperator: '@>' | {postgreSQLSymbolicOperatorsSupported}? '<@';
PostgreSQLRegexOperator: '~*' | '!~*' | {postgreSQLSymbolicOperatorsSupported}? '!~';
PostgreSQLDistanceOperator: '<->' | '<+>' | {!hashLineCommentsEnabled}? '<#>';
SpaceshipOperator: '<=>';
// These can start with a bind parameter or a system variable instead.
PostgreSQLJsonExistenceOperator: {postgreSQLSymbolicOperatorsSupported}? ('?|' | '?&');
PostgreSQLTextSearchOperator: {postgreSQLSymbolicOperatorsSupported}? '@@';
PostgreSQLRangeGeometryOperator: '&<' | '&>' | '-|-' | '<<|' | '|>>' | '&<|' | '|&>' | '~=';
ExclamationMark: '!';
JsonTextArrow: '->>';
JsonArrow: '->';
JsonTextPathArrow: {!hashLineCommentsEnabled}? '#>>';
JsonPathArrow: {!hashLineCommentsEnabled}? '#>';
NamedArgumentArrow: '=>';
ShiftLeft: '<<';
ShiftRight: '>>';
Caret: '^';
fragment OperatorWhitespace: [ \t\r\n];


// characters
fragment SimpleLatinLetter: (SimpleLatinUpperCaseLetter|SimpleLatinLowerCaseLetter);
fragment SimpleLatinUpperCaseLetter: ('A'|'B'|'C'|'D'|'E'|'F'|'G'|'H'|'I'|'J'|'K'|'L'|'M'|'N'|'O'|'P'|'Q'|'R'|'S'|'T'|'U'|'V'|'W'|'X'|'Y'|'Z');
fragment SimpleLatinLowerCaseLetter: ('a'|'b'|'c'|'d'|'e'|'f'|'g'|'h'|'i'|'j'|'k'|'l'|'m'|'n'|'o'|'p'|'q'|'r'|'s'|'t'|'u'|'v'|'w'|'x'|'y'|'z');


// numeric fragments
fragment Digit: ('0'|'1'|'2'|'3'|'4'|'5'|'6'|'7'|'8'|'9');
fragment Hexit: (Digit|'A'|'B'|'C'|'D'|'E'|'F'|'a'|'b'|'c'|'d'|'e'|'f');
fragment Bit: ('0'|'1');


// numeric literals
DecimalLiteral: UnsignedInteger Period UnsignedInteger?;
DecimalTrailingLiteral: Period UnsignedInteger;
NegativeTupleOrdinal: Period MinusSign UnsignedInteger;
UnsignedInteger: (Digit)+;
ApproximateNumericLiteral: (UnsignedInteger|DecimalLiteral|DecimalTrailingLiteral) E SignedInteger;
HexadecimalLiteral: '0' X Hexit+;
// A malformed contiguous literal must not become an integer with an implicit alias.
InvalidHexadecimalLiteral: '0' X IdentifierPart*;
fragment SignedInteger: (PlusSign|MinusSign)? UnsignedInteger;


// special characters and character sequences
fragment NonquoteCharacter: ~'\'';
fragment QuoteSymbol: SingleQuote SingleQuote;
Introducer: Underscore;
fragment NewLine: ([\r][\n])|[\n]|[\r];
Separator: (NewLine|Space)+ -> channel(HIDDEN);
Space: [ \t]+;


NestedComment: {nestedBlockCommentsSupported}? '/*' {consumeNestedBlockComment();} -> type(Comment), channel(HIDDEN);
Comment: (LineComment | MultilineComment) -> channel (HIDDEN);
LineComment : LineCommentPrefix ~ [\r\n]*;
fragment LineCommentPrefix: '--' | {hashLineCommentsEnabled}? '#' | {slashLineCommentsEnabled}? '//';
MultilineComment: {!nestedBlockCommentsSupported}? '/*' .*? '*/';

// Contextual expression keywords remain available to identifier rules.
XOR: X O R;
RLIKE: R L I K E;
MEMBER: M E M B E R;
MATCH_ANY: M A T C H '_' A N Y;
MATCH_ALL: M A T C H '_' A L L;
MATCH_PHRASE: M A T C H '_' P H R A S E;
MATCH_PHRASE_PREFIX: M A T C H '_' P H R A S E '_' P R E F I X;
MATCH_PHRASE_EDGE: M A T C H '_' P H R A S E '_' E D G E;
MATCH_REGEXP: M A T C H '_' R E G E X P;
INCLUDES: I N C L U D E S;
EXCLUDES: E X C L U D E S;

// Query-specific keywords remain available to identifier rules.
DISTRIBUTE: D I S T R I B U T E;
SORT: S O R T;
HOPPING: H O P P I N G;
SIZE: S I Z E;
ADVANCE: A D V A N C E;
EMIT: E M I T;
CHANGES: C H A N G E S;

MERGE: M E R G E;
MATCHED: M A T C H E D;
OUTPUT: O U T P U T;
UPSERT: U P S E R T;
BULK: B U L K;
MINUS: M I N U S;
SAVEPOINT: S A V E P O I N T;
RELEASE: R E L E A S E;
LOCK: L O C K;
RESET: R E S E T;
USE: U S E;
PREFERRING: P R E F E R R I N G;

Identifier: IdentifierBody;
fragment IdentifierBody:  IdentifierStart IdentifierPart*;
fragment IdentifierStart: SimpleLatinLetter|Underscore|Hashtag;
fragment IdentifierPart:  SimpleLatinLetter|Underscore|Digit;

// string literals
fragment CharacterRepresentation: (NonquoteCharacter|QuoteSymbol);
NationalCharacterStringLiteral: 'N' SingleQuote CharacterRepresentation* SingleQuote ((Separator)+ SingleQuote CharacterRepresentation* SingleQuote)*;
BitStringLiteral: 'B' SingleQuote Bit* SingleQuote ((Separator)+ SingleQuote Bit* SingleQuote)*;
HexStringLiteral: 'X' SingleQuote Hexit* SingleQuote ((Separator)+ SingleQuote Hexit* SingleQuote)*;
StringLiteralContent: SingleQuote CharacterRepresentation* SingleQuote ((Separator)+ SingleQuote CharacterRepresentation* SingleQuote)*;

WS: Separator;


// quotted something
Quotted: Quotted1|Quotted2;
fragment Quotted1: DoubleQuote ((~["])|(DoubleQuote DoubleQuote))+ DoubleQuote;
fragment Quotted2: BackQuote ((~[`])|(BackQuote BackQuote))+ BackQuote;

