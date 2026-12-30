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
package org.jkiss.dbeaver.model.lsm.test;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.dialect.SQLStandardAnalyzer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.stm.STMErrorListener;
import org.jkiss.dbeaver.model.stm.STMSource;

import java.util.ArrayList;
import java.util.List;

public final class SQLStandardTestAnalyzer extends SQLStandardAnalyzer {
    public SQLStandardTestAnalyzer(@NotNull LSMAnalyzerParameters parameters) {
        super(parameters);
    }

    @NotNull
    public static LSMAnalyzerParameters genericParameters() {
        var dialect = new BasicSQLDialect() {
            @NotNull
            @Override
            public String[][] getIdentifierQuoteStrings() {
                return new String[0][];
            }

            @NotNull
            @Override
            public String[] getSingleLineComments() {
                return new String[]{"#"};
            }
        };
        var preferences = new SimplePreferenceStore() {
            @Override
            public void save() {
                // In-memory test preferences.
            }
        };
        var syntaxManager = new SQLSyntaxManager(preferences);
        syntaxManager.init(dialect, preferences);
        return LSMAnalyzerParameters.forDialect(dialect, syntaxManager);
    }

    // Strict grammar tests need the token cursor and sometimes a different entry rule.
    @NotNull
    public SQLStandardParser prepare(@NotNull String sql, @Nullable STMErrorListener errors) {
        var parser = prepareParser(STMSource.fromString(sql), errors);
        if (errors == null) {
            parser.removeErrorListeners();
            ((Lexer) parser.getInputStream().getTokenSource()).removeErrorListeners();
        }
        return parser;
    }

    public static final class Errors extends BaseErrorListener implements STMErrorListener {
        private final List<String> messages = new ArrayList<>();

        @Override
        public void syntaxError(
            @NotNull Recognizer<?, ?> recognizer,
            @Nullable Object offendingSymbol,
            int line,
            int column,
            @NotNull String message,
            @Nullable RecognitionException exception
        ) {
            String stage = recognizer instanceof Lexer ? "lexer" : "parser";
            messages.add(stage + " " + line + ":" + column + ": " + message);
        }

        public boolean isEmpty() {
            return messages.isEmpty();
        }

        @NotNull
        public String describe() {
            return String.join("\n", messages);
        }
    }
}
