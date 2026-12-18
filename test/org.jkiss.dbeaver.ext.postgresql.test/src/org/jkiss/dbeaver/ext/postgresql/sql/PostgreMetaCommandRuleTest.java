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

import org.eclipse.jface.text.Document;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.postgresql.PostgreConstants;
import org.jkiss.dbeaver.model.sql.parser.tokens.SQLControlToken;
import org.jkiss.dbeaver.model.text.parser.TPRuleBasedScanner;
import org.jkiss.dbeaver.model.text.parser.TPToken;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class PostgreMetaCommandRuleTest extends DBeaverUnitTest {

    private static final SQLControlToken CONNECT_TOKEN = new SQLControlToken(PostgreConstants.SQL_COMMAND_CONNECT);

    @Test
    public void matchesCommandUpToLineEnd() {
        assertMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "\\c mydb\nselect 1", 0, 8);
        assertMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT, "\\connect mydb\nselect 1", 0, 14);
    }

    @Test
    public void matchesCommandAtTextEnd() {
        // The end offset is not checked here: line rules also consume the end-of-text marker
        assertMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "\\c mydb", 0, -1);
        assertMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "\\c", 0, -1);
    }

    @Test
    public void matchesCommandAtLineStartOnly() {
        assertMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "select 1;\n\\c mydb\n", 10, 18);
        assertNoMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "select '\\c mydb'", 8);
    }

    @Test
    public void ignoresLongerCommandNames() {
        assertNoMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "\\copy t from 'f.csv'", 0);
        assertNoMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "\\conninfo", 0);
        assertNoMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT, "\\connectx mydb", 0);
    }

    @Test
    public void isCaseSensitive() {
        assertNoMatch(PostgreConstants.PSQL_META_COMMAND_CONNECT_SHORT, "\\C mydb", 0);
    }

    private static void assertMatch(@NotNull String command, @NotNull String text, int offset, int expectedEndOffset) {
        TPRuleBasedScanner scanner = createScanner(text, offset);
        TPToken token = new PostgreMetaCommandRule(command, CONNECT_TOKEN).evaluate(scanner);
        Assertions.assertSame(CONNECT_TOKEN, token);
        if (expectedEndOffset >= 0) {
            Assertions.assertEquals(expectedEndOffset, scanner.getOffset());
        }
    }

    private static void assertNoMatch(@NotNull String command, @NotNull String text, int offset) {
        TPRuleBasedScanner scanner = createScanner(text, offset);
        Assertions.assertTrue(new PostgreMetaCommandRule(command, CONNECT_TOKEN).evaluate(scanner).isUndefined());
        Assertions.assertEquals(offset, scanner.getOffset());
    }

    @NotNull
    private static TPRuleBasedScanner createScanner(@NotNull String text, int offset) {
        TPRuleBasedScanner scanner = new TPRuleBasedScanner();
        scanner.setRange(new Document(text), offset, text.length() - offset);
        return scanner;
    }
}
