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
grammar MariaDBRoutineHeaderSyntax;

options { caseInsensitive = true; }

@header {
package org.jkiss.dbeaver.ext.mysql.edit;
}

@lexer::members {
    private boolean sqlModeKnown;
    private boolean backslashEscapes;
    private boolean ansiQuotes;

    void configureSqlMode(String sqlMode) {
        this.sqlModeKnown = sqlMode != null;
        this.backslashEscapes = sqlMode != null && !sqlMode.contains("NO_BACKSLASH_ESCAPES");
        this.ansiQuotes = sqlMode != null && sqlMode.contains("ANSI_QUOTES");
    }
}

// Check the signature/body marker without consuming it or parsing the rest of the declaration.
routineHeader: create=CREATE (OR replace=REPLACE)? (DEFINER '=' definer)?
    (kind=PROCEDURE | AGGREGATE? kind=FUNCTION) (ifNotExists=IF NOT EXISTS)?
    (catalog=identifier '.')? name=identifier
    {this._input.LA(1) == LeftParen || this._input.LA(1) == AS || this._input.LA(1) == IS}?;
definer: (CURRENT_USER | CURRENT_ROLE) LeftParen ')'
    | account ('@' account)?;
account: identifier | AccountString | EmptyQuotedIdentifier;
identifier: Identifier | QuotedIdentifier | CURRENT_USER | CURRENT_ROLE | AGGREGATE
    | REPLACE | DEFINER | PROCEDURE | FUNCTION;

CREATE: 'CREATE';
OR: 'OR';
REPLACE: 'REPLACE';
DEFINER: 'DEFINER';
CURRENT_USER: 'CURRENT_USER';
CURRENT_ROLE: 'CURRENT_ROLE';
AGGREGATE: 'AGGREGATE';
PROCEDURE: 'PROCEDURE';
FUNCTION: 'FUNCTION';
IF: 'IF';
NOT: 'NOT';
EXISTS: 'EXISTS';
AS: 'AS';
IS: 'IS';
LeftParen: '(';

Identifier: [a-z0-9_$\u0080-\uFFFF]+;
QuotedIdentifier
    : '`' ('``' | ~[`])+ '`'
    | {ansiQuotes}? '"' ('""' | ~["])+ '"'
    ;
EmptyQuotedIdentifier: '``' | {ansiQuotes}? '""';
AccountString
    : '\'' ('\'\'' | ~['\\] | StringBackslash)* '\''
    | {!ansiQuotes}? '"' ('""' | ~["\\] | StringBackslash)* '"'
    ;
fragment StringBackslash
    : {backslashEscapes}? '\\' .
    | {sqlModeKnown && !backslashEscapes}? '\\'
    ;

// Keep executable comments and hints visible: the rewrite must not interpret them as whitespace.
ExecutableComment: ('/*!' | '/*M!' | '/*+') .*? '*/';
OrdinaryComment: '/*' .*? '*/' -> channel(HIDDEN);
LineComment: ('--' {this._input.LA(1) > 0 && this._input.LA(1) <= ' '}? | '#') ~[\r\n]* -> channel(HIDDEN);
Whitespace: [ \t\r\n\f\u000B]+ -> channel(HIDDEN);
Unexpected: .;
