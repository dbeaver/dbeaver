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

// Contextual words also remain available to the parser as unquoted names.
ANALYSE: A N A L Y S E;
CONFLICT: C O N F L I C T;
DISTINCTROW: D I S T I N C T R O W;
DUMPFILE: D U M P F I L E;
DUPLICATE: D U P L I C A T E;
LOCKED: L O C K E D;
NOWAIT: N O W A I T;
OUTFILE: O U T F I L E;
SHARE: S H A R E;
SKIP_WORD: S K I P;
SQL_CACHE: S Q L '_' C A C H E;
SQL_CALC_FOUND_ROWS: S Q L '_' C A L C '_' F O U N D '_' R O W S;
SQL_NO_CACHE: S Q L '_' N O '_' C A C H E;
WAIT: W A I T;

ACCESS: A C C E S S;
ACTIVE: A C T I V E;
ADMIN: A D M I N;
ADVISE: A D V I S E;
AGGREGATE: A G G R E G A T E;
ALGORITHM: A L G O R I T H M;
ALIGN: A L I G N;
ALLOW: A L L O W;
ALLOW_ENCRYPTED_VALUE_MODIFICATIONS: A L L O W '_' E N C R Y P T E D '_' V A L U E '_' M O D I F I C A T I O N S;
ALWAYS: A L W A Y S;
ANALYZE: A N A L Y Z E;
ANSI_DEFAULTS: A N S I '_' D E F A U L T S;
ANSI_NULLS: A N S I '_' N U L L S;
ANSI_NULL_DFLT_OFF: A N S I '_' N U L L '_' D F L T '_' O F F;
ANSI_NULL_DFLT_ON: A N S I '_' N U L L '_' D F L T '_' O N;
ANSI_PADDING: A N S I '_' P A D D I N G;
ANSI_WARNINGS: A N S I '_' W A R N I N G S;
APPEND_ONLY: A P P E N D '_' O N L Y;
APPLY: A P P L Y;
ARCHIVE: A R C H I V E;
ARITHABORT: A R I T H A B O R T;
ARITHIGNORE: A R I T H I G N O R E;
ASOF: A S O F;
ATTACH: A T T A C H;
ATTRIBUTE: A T T R I B U T E;
AUTO: A U T O;
AZURE: A Z U R E;
BACKUP: B A C K U P;
BASE64: B A S E '6' '4';
BERNOULLI: B E R N O U L L I;
BLOB: B L O B;
BLOBSTORAGE: B L O B S T O R A G E;
BRANCH: B R A N C H;
BREADTH: B R E A D T H;
BROADCAST: B R O A D C A S T;
BROWSE: B R O W S E;
BUCKETS: B U C K E T S;
BUCKET_COUNT: B U C K E T '_' C O U N T;
BUFFERS: B U F F E R S;
BUFFER_CACHE: B U F F E R '_' C A C H E;
BYPASSRLS: B Y P A S S R L S;
BYTE: B Y T E;
CACHE: C A C H E;
CANONICAL: C A N O N I C A L;
CERTIFICATE: C E R T I F I C A T E;
CHANGE: C H A N G E;
CHARSET: C H A R S E T;
CHECKPOINT: C H E C K P O I N T;
CHECK_CONSTRAINTS: C H E C K '_' C O N S T R A I N T S;
CLASS: C L A S S;
CLOB: C L O B;
CLOUD: C L O U D;
CLUSTERED: C L U S T E R E D;
COLLATION: C O L L A T I O N;
COLUMNS: C O L U M N S;
COMMENT: C O M M E N T;
COMMENTS: C O M M E N T S;
COMPLETION: C O M P L E T I O N;
COMPRESSION: C O M P R E S S I O N;
CONCAT_NULL_YIELDS_NULL: C O N C A T '_' N U L L '_' Y I E L D S '_' N U L L;
CONDITIONAL: C O N D I T I O N A L;
CONFIGURATION: C O N F I G U R A T I O N;
CONNECT: C O N N E C T;
CONNECTION: C O N N E C T I O N;
CONSTANT: C O N S T A N T;
CONTINUE: C O N T I N U E;
CONVERSION: C O N V E R S I O N;
COSTS: C O S T S;
CREATED: C R E A T E D;
CREATEDB: C R E A T E D B;
CREATEROLE: C R E A T E R O L E;
CS: C S;
CSV: C S V;
CURRENT_ROLE: C U R R E N T '_' R O L E;
CURSOR_CLOSE_ON_COMMIT: C U R S O R '_' C L O S E '_' O N '_' C O M M I T;
CYCLE: C Y C L E;
DATA: D A T A;
DATABASES: D A T A B A S E S;
DAYS: D A Y S;
DAY_HOUR: D A Y '_' H O U R;
DAY_MINUTE: D A Y '_' M I N U T E;
DAY_SECOND: D A Y '_' S E C O N D;
DBA_RECYCLEBIN: D B A '_' R E C Y C L E B I N;
DDL: D D L;
DEFAULTS: D E F A U L T S;
DELAYED: D E L A Y E D;
DELIMIT: D E L I M I T;
DELIMITER: D E L I M I T E R;
DEPTH: D E P T H;
DESCRIBE: D E S C R I B E;
DETACH: D E T A C H;
DICTIONARY: D I C T I O N A R Y;
DIRECTORY: D I R E C T O R Y;
DISABLE: D I S A B L E;
DISALLOW: D I S A L L O W;
DISCARD: D I S C A R D;
DISCONNECT: D I S C O N N E C T;
DISTRIBUTED: D I S T R I B U T E D;
DML: D M L;
DOMAIN: D O M A I N;
DRIVER: D R I V E R;
DUMP: D U M P;
ELEMENTS: E L E M E N T S;
ENABLE: E N A B L E;
ENCLOSED: E N C L O S E D;
ENCODING: E N C O D I N G;
ENCRYPTED: E N C R Y P T E D;
ENCRYPTION: E N C R Y P T I O N;
ENDS: E N D S;
ENFORCED: E N F O R C E D;
ENGINE: E N G I N E;
ENUM: E N U M;
ERRORS: E R R O R S;
ESCAPED: E S C A P E D;
EVENT: E V E N T;
EVERY: E V E R Y;
EXA: E X A;
EXCHANGE: E X C H A N G E;
EXCLUDING: E X C L U D I N G;
EXCLUSIVE: E X C L U S I V E;
EXIT: E X I T;
EXPLICIT: E X P L I C I T;
EXPORT: E X P O R T;
EXTEND: E X T E N D;
EXTENDED: E X T E N D E D;
EXTENSION: E X T E N S I O N;
EXTERNALLY: E X T E R N A L L Y;
FAMILY: F A M I L Y;
FBV: F B V;
FIELDS: F I E L D S;
FILE: F I L E;
FILL: F I L L;
FINAL: F I N A L;
FINALIZE: F I N A L I Z E;
FIRE_TRIGGERS: F I R E '_' T R I G G E R S;
FLASH_CACHE: F L A S H '_' C A C H E;
FLUSH: F L U S H;
FMTONLY: F M T O N L Y;
FOLLOWS: F O L L O W S;
FORCE: F O R C E;
FORCEPLAN: F O R C E P L A N;
FULLTEXT: F U L L T E X T;
FUNCTIONS: F U N C T I O N S;
G_WORD: G;
GENERIC_PLAN: G E N E R I C '_' P L A N;
GLOBALLY: G L O B A L L Y;
GOTO: G O T O;
GRACE: G R A C E;
GRANT: G R A N T;
GRANTED: G R A N T E D;
GRANTS: G R A N T S;
GUARD: G U A R D;
HASH: H A S H;
HIGH: H I G H;
HIGH_PRIORITY: H I G H '_' P R I O R I T Y;
HISTOGRAM: H I S T O G R A M;
HISTORY: H I S T O R Y;
HOURS: H O U R S;
HOUR_MINUTE: H O U R '_' M I N U T E;
HOUR_SECOND: H O U R '_' S E C O N D;
IDENTIFIED: I D E N T I F I E D;
IDENTITY: I D E N T I T Y;
IDENTITY_INSERT: I D E N T I T Y '_' I N S E R T;
IMPLICIT_TRANSACTIONS: I M P L I C I T '_' T R A N S A C T I O N S;
IMPORT: I M P O R T;
INCLUDE: I N C L U D E;
INCLUDE_NULL_VALUES: I N C L U D E '_' N U L L '_' V A L U E S;
INCLUDING: I N C L U D I N G;
INCREMENT: I N C R E M E N T;
INDEXES: I N D E X E S;
INFORMATION: I N F O R M A T I O N;
INHERIT: I N H E R I T;
INOUT: I N O U T;
INTERLEAVE: I N T E R L E A V E;
INTERPOLATE: I N T E R P O L A T E;
INVERSE: I N V E R S E;
INVISIBLE: I N V I S I B L E;
JDBC: J D B C;
JSON: J S O N;
JSON_TABLE: J S O N '_' T A B L E;
K_WORD: K;
KEEP_NULLS: K E E P '_' N U L L S;
KEYS: K E Y S;
KEY_BLOCK_SIZE: K E Y '_' B L O C K '_' S I Z E;
KILL: K I L L;
LAX: L A X;
LESS: L E S S;
LINEAR: L I N E A R;
LINES: L I N E S;
LINK: L I N K;
LIST: L I S T;
LOG: L O G;
LOGFILE: L O G F I L E;
LOGIN: L O G I N;
LOW: L O W;
LOW_PRIORITY: L O W '_' P R I O R I T Y;
LTRIM: L T R I M;
M_WORD: M;
MAINTAIN: M A I N T A I N;
MATCHING: M A T C H I N G;
MAXVALUE: M A X V A L U E;
MAX_ROWS: M A X '_' R O W S;
MEMORY: M E M O R Y;
METHOD: M E T H O D;
MILLISECOND: M I L L I S E C O N D;
MILLISECONDS: M I L L I S E C O N D S;
MINUTES: M I N U T E S;
MINUTE_SECOND: M I N U T E '_' S E C O N D;
MINVALUE: M I N V A L U E;
MIN_ROWS: M I N '_' R O W S;
MODIFY: M O D I F Y;
MODULUS: M O D U L U S;
MOVEMENT: M O V E M E N T;
MULTIRANGE_TYPE_NAME: M U L T I R A N G E '_' T Y P E '_' N A M E;
NCLOB: N C L O B;
NESTED: N E S T E D;
NEVER: N E V E R;
NOBYPASSRLS: N O B Y P A S S R L S;
NOCACHE: N O C A C H E;
NOCOUNT: N O C O U N T;
NOCREATEDB: N O C R E A T E D B;
NOCREATEROLE: N O C R E A T E R O L E;
NOCYCLE: N O C Y C L E;
NOEXEC: N O E X E C;
NOINHERIT: N O I N H E R I T;
NOKEEP: N O K E E P;
NOLOCK: N O L O C K;
NOLOGIN: N O L O G I N;
NOMAXVALUE: N O M A X V A L U E;
NOMINVALUE: N O M I N V A L U E;
NONCLUSTERED: N O N C L U S T E R E D;
NONE: N O N E;
NOORDER: N O O R D E R;
NOREPLICATION: N O R E P L I C A T I O N;
NOSUPERUSER: N O S U P E R U S E R;
NOTHING: N O T H I N G;
NOVALIDATE: N O V A L I D A T E;
NO_WRITE_TO_BINLOG: N O '_' W R I T E '_' T O '_' B I N L O G;
NULL_FILTERED: N U L L '_' F I L T E R E D;
NUMERIC_ROUNDABORT: N U M E R I C '_' R O U N D A B O R T;
OBJECTS: O B J E C T S;
OFF: O F F;
OMIT: O M I T;
OPERATOR: O P E R A T O R;
OPTIONALLY: O P T I O N A L L Y;
OPTIONS: O P T I O N S;
ORA: O R A;
ORDINALITY: O R D I N A L I T Y;
OUT: O U T;
OVERRIDING: O V E R R I D I N G;
OVERWRITE: O V E R W R I T E;
OWNED: O W N E D;
OWNER: O W N E R;
PADDING: P A D D I N G;
PARALLEL: P A R A L L E L;
PARAMETER: P A R A M E T E R;
PARENT: P A R E N T;
PARSEONLY: P A R S E O N L Y;
PARSER: P A R S E R;
PARTITIONING: P A R T I T I O N I N G;
PARTITIONS: P A R T I T I O N S;
PASSWORD: P A S S W O R D;
PATH: P A T H;
PERIOD: P E R I O D;
PERMISSIVE: P E R M I S S I V E;
PIVOT: P I V O T;
PLUS: P L U S;
POLICY: P O L I C Y;
PORTION: P O R T I O N;
POST_TRANSACTION: P O S T '_' T R A N S A C T I O N;
PRECEDES: P R E C E D E S;
PREWHERE: P R E W H E R E;
PRIVILEGES: P R I V I L E G E S;
PROCEDURAL: P R O C E D U R A L;
PROCEDURES: P R O C E D U R E S;
PUBLIC: P U B L I C;
PUBLICATION: P U B L I C A T I O N;
PURGE: P U R G E;
QUARTER: Q U A R T E R;
QUICK: Q U I C K;
QUIESCE: Q U I E S C E;
QUOTED_IDENTIFIER: Q U O T E D '_' I D E N T I F I E R;
QUOTES: Q U O T E S;
RAISE: R A I S E;
RANDOM: R A N D O M;
RAW: R A W;
REBUILD: R E B U I L D;
RECOVERY: R E C O V E R Y;
RECYCLEBIN: R E C Y C L E B I N;
REFRESH: R E F R E S H;
REGISTER: R E G I S T E R;
REJECT: R E J E C T;
REMAINDER: R E M A I N D E R;
REMOTE: R E M O T E;
REMOTE_PROC_TRANSACTIONS: R E M O T E '_' P R O C '_' T R A N S A C T I O N S;
REMOVE: R E M O V E;
REORGANIZE: R E O R G A N I Z E;
REPAIR: R E P A I R;
REPLICA: R E P L I C A;
REPLICATION: R E P L I C A T I O N;
RESTART: R E S T A R T;
RESTRICTED: R E S T R I C T E D;
RESTRICTIVE: R E S T R I C T I V E;
RESUMABLE: R E S U M A B L E;
RESUME: R E S U M E;
REVOKE: R E V O K E;
ROOT: R O O T;
ROUTINE: R O U T I N E;
ROUTINES: R O U T I N E S;
ROWS_PER_BATCH: R O W S '_' P E R '_' B A T C H;
ROW_FORMAT: R O W '_' F O R M A T;
RR: R R;
RS: R S;
RTRIM: R T R I M;
SAMPLE: S A M P L E;
SCALAR: S C A L A R;
SCALARS: S C A L A R S;
SCHEDULE: S C H E D U L E;
SCHEMAS: S C H E M A S;
SCOPE: S C O P E;
SCRIPT: S C R I P T;
SEARCH: S E A R C H;
SECONDS: S E C O N D S;
SECURE: S E C U R E;
SECURITY: S E C U R I T Y;
SEED: S E E D;
SEMI: S E M I;
SEQUENCES: S E Q U E N C E S;
SERIAL: S E R I A L;
SERIALIZE: S E R I A L I Z E;
SERVER: S E R V E R;
SETTINGS: S E T T I N G S;
SHARED_POOL: S H A R E D '_' P O O L;
SHOW: S H O W;
SHOWPLAN_ALL: S H O W P L A N '_' A L L;
SHOWPLAN_TEXT: S H O W P L A N '_' T E X T;
SHOWPLAN_XML: S H O W P L A N '_' X M L;
SHUFFLE: S H U F F L E;
SHUTDOWN: S H U T D O W N;
SIBLINGS: S I B L I N G S;
SID: S I D;
SIMPLE: S I M P L E;
SLAVE: S L A V E;
SOURCE: S O U R C E;
SPATIAL: S P A T I A L;
SPFILE: S P F I L E;
STALENESS: S T A L E N E S S;
START: S T A R T;
STARTING: S T A R T I N G;
STARTS: S T A R T S;
STATEMENT: S T A T E M E N T;
STATISTICS: S T A T I S T I C S;
STEP: S T E P;
STORAGE: S T O R A G E;
STREAM: S T R E A M;
STRICT: S T R I C T;
STRING: S T R I N G;
SUBPARTITION: S U B P A R T I T I O N;
SUBPARTITIONS: S U B P A R T I T I O N S;
SUBSCRIPTION: S U B S C R I P T I O N;
SUBTYPE: S U B T Y P E;
SUBTYPE_DIFF: S U B T Y P E '_' D I F F;
SUBTYPE_OPCLASS: S U B T Y P E '_' O P C L A S S;
SUMMARIZE: S U M M A R I Z E;
SUMMARY: S U M M A R Y;
SUPERUSER: S U P E R U S E R;
SUSPEND: S U S P E N D;
SWITCH: S W I T C H;
SYSID: S Y S I D;
SYSTEM: S Y S T E M;
SYSTEM_TIME: S Y S T E M '_' T I M E;
SYSTEM_VERSION: S Y S T E M '_' V E R S I O N;
TABLES: T A B L E S;
TABLESAMPLE: T A B L E S A M P L E;
TABLESPACE: T A B L E S P A C E;
TABLOCK: T A B L O C K;
TARGET: T A R G E T;
TEMPLATE: T E M P L A T E;
TERMINATED: T E R M I N A T E D;
TEXT: T E X T;
THAN: T H A N;
TIMEOUT: T I M E O U T;
TIMING: T I M I N G;
TRANSFORM: T R A N S F O R M;
TUMBLING: T U M B L I N G;
TYPES: T Y P E S;
UNCONDITIONAL: U N C O N D I T I O N A L;
UNLIMITED: U N L I M I T E D;
UNLOGGED: U N L O G G E D;
UNPIVOT: U N P I V O T;
UNQUIESCE: U N Q U I E S C E;
UR: U R;
USAGE: U S A G E;
UTF16: U T F '1' '6';
UTF32: U T F '3' '2';
UTF8: U T F '8';
VALID: V A L I D;
VALIDATE: V A L I D A T E;
VALIDATION: V A L I D A T I O N;
VARCHAR2: V A R C H A R '2';
VARIADIC: V A R I A D I C;
VERBOSE: V E R B O S E;
VERIFY: V E R I F Y;
VERSION: V E R S I O N;
VISIBLE: V I S I B L E;
VOLATILE: V O L A T I L E;
WAL: W A L;
WEEK: W E E K;
WITHOUT_ARRAY_WRAPPER: W I T H O U T '_' A R R A Y '_' W R A P P E R;
WRAPPER: W R A P P E R;
XACT_ABORT: X A C T '_' A B O R T;
XML: X M L;
XMLDATA: X M L D A T A;
XMLSCHEMA: X M L S C H E M A;
XMLTABLE: X M L T A B L E;
XSINIL: X S I N I L;
YAML: Y A M L;
YEAR_MONTH: Y E A R '_' M O N T H;
YES: Y E S;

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
