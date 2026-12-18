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
package org.jkiss.dbeaver.ext.postgresql.sql;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLFullLineRule;
import org.jkiss.dbeaver.model.text.parser.TPCharacterScanner;
import org.jkiss.dbeaver.model.text.parser.TPToken;

/**
 * Matches a psql meta-command such as {@code \c mydb}: a line which starts with the command name.
 * <p>
 * The name must be followed by whitespace or the end of the text, so {@code \c} does not match
 * {@code \copy} or {@code \conninfo}. Like in psql, the name is case-sensitive.
 */
public class PostgreMetaCommandRule extends SQLFullLineRule {

    public PostgreMetaCommandRule(@NotNull String commandName, @NotNull TPToken token) {
        super(commandName, token);
    }

    @Override
    protected boolean sequenceDetected(TPCharacterScanner scanner, char[] sequence, boolean eofAllowed) {
        if (!super.sequenceDetected(scanner, sequence, eofAllowed)) {
            return false;
        }
        if (sequence != fStartSequence) {
            // End-of-line detection, no word boundary to check
            return true;
        }
        int next = scanner.read();
        scanner.unread();
        if (next == TPCharacterScanner.EOF || Character.isWhitespace(next)) {
            return true;
        }
        // Longer command name: rewind everything but the first character, which the caller unreads
        for (int i = 1; i < sequence.length; i++) {
            scanner.unread();
        }
        return false;
    }
}
