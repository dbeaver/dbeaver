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

    private boolean mariaDbSqlModeKnown;
    private boolean mariaDbBackslashEscapes;
    private boolean mariaDbAnsiQuotes;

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

        this.useCustomAnonymousParamMark = parameters.isAnonymousSqlParametersEnabled() && Character.compare(parameters.anonymousParameterMark(), SQLConstants.DEFAULT_PARAMETER_MARK) != 0;
        this.customAnonymousParamMark = parameters.anonymousParameterMark();

        this.useCustomNamedParamPrefix = parameters.isSqlParametersEnabled() && parameters.namedParameterPrefixes().stream().map(e -> e.getValue()).anyMatch(
            ss -> ss.contains(String.valueOf(SQLConstants.DEFAULT_PARAMETER_PREFIX)) ? ss.size() > 1 : ss.size() > 0
        );
        this.customNamedParamPrefixes = parameters.namedParameterPrefixes();
    }

    public void configureMariaDbRoutineHeader(String sqlMode) {
        this.mariaDbSqlModeKnown = sqlMode != null;
        this.mariaDbBackslashEscapes = sqlMode != null && !sqlMode.contains("NO_BACKSLASH_ESCAPES");
        this.mariaDbAnsiQuotes = sqlMode != null && sqlMode.contains("ANSI_QUOTES");
        this.mode(MARIADB_ROUTINE_HEADER);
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
            if (e.getValue().contains(captured)) {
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


// symbols
At: '@';
DoubleDollar: '$$';
Dollar: '$';
EqualsOperator: '=';
NotEqualsOperator: '<>' | '!=';
RightParen: ')';
LeftParen: '(';
SingleQuote: '\'';
BackQuote: '`';
Comma: ',';
TypeCast: '::';
Colon: ':';
Semicolon: ';';
Ampersand: '&';
Asterisk: '*';
Solidus: '/';
ConcatenationOperator: '||';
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
VerticalBar: '|';
Tilda: '~';
Hashtag: '#';


// characters
fragment SimpleLatinLetter: (SimpleLatinUpperCaseLetter|SimpleLatinLowerCaseLetter);
fragment SimpleLatinUpperCaseLetter: ('A'|'B'|'C'|'D'|'E'|'F'|'G'|'H'|'I'|'J'|'K'|'L'|'M'|'N'|'O'|'P'|'Q'|'R'|'S'|'T'|'U'|'V'|'W'|'X'|'Y'|'Z');
fragment SimpleLatinLowerCaseLetter: ('a'|'b'|'c'|'d'|'e'|'f'|'g'|'h'|'i'|'j'|'k'|'l'|'m'|'n'|'o'|'p'|'q'|'r'|'s'|'t'|'u'|'v'|'w'|'x'|'y'|'z');


// numeric fragments
fragment Digit: ('0'|'1'|'2'|'3'|'4'|'5'|'6'|'7'|'8'|'9');
fragment Hexit: (Digit|'A'|'B'|'C'|'D'|'E'|'F'|'a'|'b'|'c'|'d'|'e'|'f');
fragment Bit: ('0'|'1');


// numeric literals
DecimalLiteral: (UnsignedInteger Period UnsignedInteger)|(UnsignedInteger Period)|(Period UnsignedInteger);
UnsignedInteger: (Digit)+;
ApproximateNumericLiteral: (UnsignedInteger|DecimalLiteral) 'E' SignedInteger;
fragment SignedInteger: (PlusSign|MinusSign)? UnsignedInteger;


// special characters and character sequences
fragment NonquoteCharacter: ~'\'';
fragment QuoteSymbol: SingleQuote SingleQuote;
Introducer: Underscore;
fragment NewLine: ([\r][\n])|[\n]|[\r];
Separator: (NewLine|Space)+ -> channel(HIDDEN);
Space: [ \t]+;


Comment: (LineComment | MultilineComment) -> channel (HIDDEN);
LineComment : LineCommentPrefix ~ [\r\n]*;
fragment LineCommentPrefix: '--' | {hashLineCommentsEnabled}? '#';
MultilineComment: ('/*' .*? '*/');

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

// Restrict this mode to the source rewrite. The normal lexer remains tolerant for editor analysis.
mode MARIADB_ROUTINE_HEADER;

MariaDbCreate: CREATE -> type(CREATE);
MariaDbOr: OR -> type(OR);
MariaDbReplace: REPLACE -> type(REPLACE);
MariaDbDefiner: DEFINER -> type(DEFINER);
MariaDbCurrentUser: CURRENT_USER -> type(CURRENT_USER);
MariaDbCurrentRole: C U R R E N T '_' R O L E;
MariaDbAggregate: A G G R E G A T E;
MariaDbProcedure: PROCEDURE -> type(PROCEDURE);
MariaDbFunction: FUNCTION -> type(FUNCTION);
MariaDbIf: IF -> type(IF);
MariaDbNot: NOT -> type(NOT);
MariaDbExists: EXISTS -> type(EXISTS);
MariaDbAs: AS -> type(AS);
MariaDbIs: IS -> type(IS);
MariaDbAt: At -> type(At);
MariaDbEquals: EqualsOperator -> type(EqualsOperator);
MariaDbLeftParen: LeftParen -> type(LeftParen);
MariaDbRightParen: RightParen -> type(RightParen);
MariaDbPeriod: Period -> type(Period);

MariaDbIdentifier: [a-zA-Z0-9_$\u0080-\uFFFF]+ -> type(Identifier);
MariaDbQuotedIdentifier
    : '`' ('``' | ~[`])+ '`'
    | {mariaDbAnsiQuotes}? '"' ('""' | ~["])+ '"'
    ;
MariaDbEmptyQuotedIdentifier: '``' | {mariaDbAnsiQuotes}? '""';
MariaDbAccountString
    : '\'' ('\'\'' | ~['\\] | MariaDbStringBackslash)* '\''
    | {!mariaDbAnsiQuotes}? '"' ('""' | ~["\\] | MariaDbStringBackslash)* '"'
    ;
fragment MariaDbStringBackslash
    : {mariaDbBackslashEscapes}? '\\' .
    | {mariaDbSqlModeKnown && !mariaDbBackslashEscapes}? '\\'
    ;

// Keep executable comments and hints visible: the rewrite must not interpret them as whitespace.
MariaDbExecutableComment: ('/*!' | '/*' M '!' | '/*+') .*? '*/';
MariaDbOrdinaryComment: '/*' .*? '*/' -> channel(HIDDEN);
MariaDbLineComment: ('--' {this._input.LA(1) > 0 && this._input.LA(1) <= ' '}? | '#') ~[\r\n]* -> channel(HIDDEN);
MariaDbWhitespace: [ \t\r\n\f\u000B]+ -> channel(HIDDEN);
MariaDbUnexpected: .;

