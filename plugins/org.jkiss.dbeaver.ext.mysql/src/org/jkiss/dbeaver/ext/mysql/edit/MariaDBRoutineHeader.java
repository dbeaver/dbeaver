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
package org.jkiss.dbeaver.ext.mysql.edit;

import org.antlr.v4.runtime.BailErrorStrategy;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

/**
 * The parts of a MariaDB routine declaration needed to rewrite its header without touching the body.
 */
record MariaDBRoutineHeader(
    int createEnd,
    boolean orReplace,
    @NotNull String kind,
    boolean ifNotExists,
    @Nullable Name catalog,
    @NotNull Name name
) {
    record Name(@NotNull String text, int start, int end) {
    }

    /**
     * Without a session SQL mode, accept only quoting that can be parsed independently of that mode.
     */
    @Nullable
    static MariaDBRoutineHeader parse(@NotNull String declaration, @Nullable String sqlMode) {
        var lexer = new MariaDBRoutineHeaderSyntaxLexer(CharStreams.fromString(declaration));
        lexer.configureSqlMode(sqlMode);

        var parser = new MariaDBRoutineHeaderSyntaxParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.setErrorHandler(new BailErrorStrategy());

        try {
            var header = parser.routineHeader();
            return new MariaDBRoutineHeader(
                declaration.offsetByCodePoints(0, header.create.getStopIndex() + 1),
                header.replace != null,
                header.kind.getText(),
                header.ifNotExists != null,
                header.catalog == null ? null : toName(declaration, header.catalog.getStart()),
                toName(declaration, header.name.getStart())
            );
        } catch (ParseCancellationException e) {
            return null;
        }
    }

    @NotNull
    private static Name toName(@NotNull String declaration, @NotNull Token token) {
        int start = declaration.offsetByCodePoints(0, token.getStartIndex());
        var text = token.getText();
        return new Name(text, start, start + text.length());
    }
}
