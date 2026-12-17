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
package org.jkiss.dbeaver.model.lsm.sql.dialect;

import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerImpl;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.stm.*;
import org.jkiss.utils.Pair;


public class SQLStandardAnalyzer extends LSMAnalyzerImpl<SQLStandardLexer, SQLStandardParser> {

    public SQLStandardAnalyzer(LSMAnalyzerParameters parameters) {
        super(parameters);
    }

    @NotNull
    @Override
    protected Pair<SQLStandardLexer, SQLStandardParser> createParser(@NotNull STMSource source, @NotNull LSMAnalyzerParameters parameters) {
        SQLStandardLexer lexer = createLexer(source, parameters);
        SQLStandardParser parser = new SQLStandardParser(new CommonTokenStream(lexer), parameters);
        return new Pair<>(lexer, parser);
    }

    @Nullable
    @Override
    protected SQLStandardParser createParser(
        @NotNull TokenStream tokenStream,
        @NotNull LSMAnalyzerParameters parameters
    ) {
        if (getClass() != SQLStandardAnalyzer.class) {
            // Subclasses may customize createParser(STMSource) or prepareParser(STMSource, ...). Reusing tokens
            // through the inherited implementation would bypass those overrides in the LL fallback.
            return null;
        }
        return new SQLStandardParser(tokenStream, parameters);
    }
    
    public static SQLStandardLexer createLexer(@NotNull STMSource source, @NotNull LSMAnalyzerParameters parameters) {
        SQLStandardLexer lexer = new SQLStandardLexer(source.getStream(), parameters);
        return lexer;
    }

    @NotNull
    @Override
    protected STMTreeRuleNode parseSqlQueryImpl(@NotNull SQLStandardParser parser) {
        STMTreeRuleNode root = parser.sqlQuery();
        TokenStream tokens = parser.getInputStream();
        for (int i = tokens.index(); i < tokens.size() && tokens.get(i).getType() != SQLStandardLexer.EOF; i++) {
            root.addErrorNode(new STMTreeTermErrorNode(tokens.get(i)));
        }
        return root;
    }

    /**
     * Subclasses that customize {@link #parseSqlQueryImpl(SQLStandardParser)} must keep this {@code false}
     * so the tentative SLL pass uses their query parsing logic.
     */
    protected boolean usesStandardSllParsing() {
        return getClass() == SQLStandardAnalyzer.class;
    }

    @NotNull
    @Override
    protected STMTreeRuleNode parseSqlQueryImplForSll(@NotNull SQLStandardParser parser) {
        if (!usesStandardSllParsing()) {
            return super.parseSqlQueryImplForSll(parser);
        }
        return parser.sqlQuery();
    }

    @NotNull
    @Override
    protected SllResultDecision evaluateSllResult(
        @NotNull SQLStandardParser parser,
        @NotNull STMTreeRuleNode result
    ) {
        if (!usesStandardSllParsing()) {
            return super.evaluateSllResult(parser, result);
        }
        if (result.hasErrorChildren()) {
            return SllResultDecision.REUSE_TOKENS;
        }
        TokenStream tokens = parser.getInputStream();
        int bufferedIndex = tokens.index();
        int bufferedSize = tokens.size();
        int nextTokenType = tokens.LA(1);
        if (nextTokenType == Token.EOF) {
            return SllResultDecision.ACCEPT;
        }
        if (nextTokenType == SQLStandardLexer.Semicolon) {
            if (tokens.LA(2) == Token.EOF) {
                // Match the LL path: it scans already buffered tokens from the statement end before
                // the delimiter. Lookahead performed by this check must not add extra buffered tokens.
                for (int i = bufferedIndex; i < bufferedSize && tokens.get(i).getType() != Token.EOF; i++) {
                    result.addErrorNode(new STMTreeTermErrorNode(tokens.get(i)));
                }
                return SllResultDecision.ACCEPT;
            }
            // Extra lookahead may have changed the token buffer; recreate the parser from source on fallback.
            return SllResultDecision.RECREATE_PARSER;
        }
        return SllResultDecision.REUSE_TOKENS;
    }
}
