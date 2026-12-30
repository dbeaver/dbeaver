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
import org.antlr.v4.runtime.NoViableAltException;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.atn.ParserATNSimulator;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.dfa.DFA;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerImpl;
import org.jkiss.dbeaver.model.lsm.LSMAnalyzerParameters;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.stm.STMSource;
import org.jkiss.dbeaver.model.stm.STMTreeRuleNode;
import org.jkiss.dbeaver.model.stm.STMTreeTermErrorNode;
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
        parser.setInterpreter(new FullContextFirstSimulator(parser));
        return new Pair<>(lexer, parser);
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
            Token token = tokens.get(i);
            // Lookahead can buffer hidden tokens after the statement; they are not syntax errors.
            if (token.getChannel() == Token.DEFAULT_CHANNEL) {
                root.addErrorNode(new STMTreeTermErrorNode(token));
            }
        }
        return root;
    }

    private static final class FullContextFirstSimulator extends ParserATNSimulator {
        private FullContextFirstSimulator(@NotNull SQLStandardParser parser) {
            super(parser, parser.getATN(), parser.getInterpreter().decisionToDFA, parser.getInterpreter().getSharedContextCache());
        }

        @Override
        public int adaptivePredict(@NotNull TokenStream input, int decision, @Nullable ParserRuleContext context) {
            if (this.getPredictionMode() != PredictionMode.LL) {
                return super.adaptivePredict(input, decision, context);
            }

            // SQL editor rules often permit an empty alternative. In SLL this can follow
            // unrelated callers and build large DFA states before the decision resolves.
            ParserRuleContext caller = context == null ? ParserRuleContext.EMPTY : context;
            int startIndex = input.index();
            int marker = input.mark();
            DFA dfa = this.decisionToDFA[decision];
            this._input = input;
            this._startIndex = startIndex;
            this._outerContext = caller;
            this._dfa = dfa;
            try {
                var configs = this.computeStartState(dfa.atnStartState, caller, true);
                // There is no SLL conflict state: no SLL DFA edges were traversed or cached.
                return this.execATNWithFullContext(dfa, null, configs, input, startIndex, caller);
            } catch (NoViableAltException ignored) {
                // Retry stock prediction so incomplete input retains its normal recovery.
            } finally {
                this.mergeCache = null;
                this._dfa = null;
                input.seek(startIndex);
                input.release(marker);
            }
            return super.adaptivePredict(input, decision, context);
        }
    }
}
