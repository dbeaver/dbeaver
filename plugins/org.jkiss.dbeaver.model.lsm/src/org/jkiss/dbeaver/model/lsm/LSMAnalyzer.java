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
package org.jkiss.dbeaver.model.lsm;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.stm.STMErrorListener;
import org.jkiss.dbeaver.model.stm.STMSource;
import org.jkiss.dbeaver.model.stm.STMTreeRuleNode;

public interface LSMAnalyzer {

    /**
     * Parses a SQL query into a syntax tree.
     * <p>
     * Implementations may try a fast prediction pass before falling back to full-context parsing. Syntax errors
     * from the fast pass are not reported to {@code errorListener}. When the fallback reuses the already lexed
     * token stream, lexer syntax errors from the fast pass are replayed before the fallback parse and with the
     * original recognizer, whose stream may already be advanced by lookahead. Non-syntax ANTLR diagnostics are
     * not guaranteed to be reported when the fast pass succeeds.
     */
    @Nullable
    STMTreeRuleNode parseSqlQueryTree(@NotNull STMSource source, @Nullable STMErrorListener errorListener);

}
