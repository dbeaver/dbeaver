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
package org.jkiss.dbeaver.model.lsm.test.parity;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.RuleNode;
import org.antlr.v4.runtime.tree.Trees;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.junit.jupiter.api.Assertions;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class SQLStandardParityAssertions {
    private static final Set<String> FALLBACK_RULES = Set.of(
        "anyUnexpected", "ddlStatementTail", "containerStatementTail", "routineBodyTokens", "proceduralStatementTokens"
    );

    private SQLStandardParityAssertions() {
    }

    @NotNull
    static SQLStandardParser.SqlQueryContext parse(@NotNull String sql) {
        return parse(sql, null);
    }

    @NotNull
    static SQLStandardParser.SqlQueryContext parse(@NotNull String sql, @Nullable LSMAnalyzerParameters parameters) {
        List<String> errors = new ArrayList<>();
        var input = CharStreams.fromString(sql);
        var lexer = parameters == null ? new SQLStandardLexer(input) : new SQLStandardLexer(input, parameters);
        lexer.removeErrorListeners();
        lexer.addErrorListener(errorCollector("lexer", errors));
        var tokens = new CommonTokenStream(lexer);
        tokens.fill();
        var parser = parameters == null ? new SQLStandardParser(tokens) : new SQLStandardParser(tokens, parameters);
        parser.removeErrorListeners();
        parser.addErrorListener(errorCollector("parser", errors));
        var query = parser.sqlQuery();
        Assertions.assertTrue(errors.isEmpty(), () -> sql + "\n" + String.join("\n", errors));
        Assertions.assertEquals(Token.EOF, tokens.LA(1), () -> "Unconsumed input in " + sql);
        assertNoFallback(query);
        return query;
    }

    @NotNull
    static ParseTree onlyRule(@NotNull ParseTree tree, int rule) {
        var matches = Trees.findAllRuleNodes(tree, rule);
        Assertions.assertEquals(1, matches.size(), () -> SQLStandardParser.ruleNames[rule] + " in " + tree.getText());
        return matches.iterator().next();
    }

    static void assertRuleSpan(@NotNull ParseTree scope, @NotNull String tokenText) {
        // Check a structured span without assuming the name of a rule still under development.
        Assertions.assertTrue(hasRuleSpan(scope, tokenText),
            () -> "No structured rule for " + tokenText + " in " + scope.getText());
    }

    private static boolean hasRuleSpan(@NotNull ParseTree tree, @NotNull String tokenText) {
        if (tree instanceof RuleNode rule) {
            if (ruleName(rule).startsWith("any")) {
                return false;
            }
            if (tokenText.equals(tree.getText())) {
                return true;
            }
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (hasRuleSpan(tree.getChild(i), tokenText)) {
                return true;
            }
        }
        return false;
    }

    private static void assertNoFallback(@NotNull ParseTree tree) {
        Assertions.assertFalse(tree instanceof ErrorNode, () -> "Recovered token: " + tree.getText());
        if (tree instanceof RuleNode rule) {
            String name = ruleName(rule);
            Assertions.assertFalse(
                FALLBACK_RULES.contains(name) ||
                    name.equals("anyWord") && tree.getParent() instanceof SQLStandardParser.SqlQueryContext,
                () -> name + " consumed " + tree.getText()
            );
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            assertNoFallback(tree.getChild(i));
        }
    }

    @NotNull
    private static String ruleName(@NotNull RuleNode rule) {
        return SQLStandardParser.ruleNames[rule.getRuleContext().getRuleIndex()];
    }

    @NotNull
    private static BaseErrorListener errorCollector(@NotNull String stage, @NotNull List<String> errors) {
        return new BaseErrorListener() {
            @Override
            public void syntaxError(
                @NotNull Recognizer<?, ?> recognizer,
                @Nullable Object offendingSymbol,
                int line,
                int charPositionInLine,
                @NotNull String message,
                @Nullable RecognitionException exception
            ) {
                errors.add(stage + " " + line + ":" + charPositionInLine + ": " + message);
            }
        };
    }
}
