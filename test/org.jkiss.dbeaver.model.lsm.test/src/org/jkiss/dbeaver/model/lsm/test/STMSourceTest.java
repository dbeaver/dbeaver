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

import org.antlr.v4.runtime.Token;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.stm.STMSource;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class STMSourceTest extends DBeaverUnitTest {

    // U+1F7EA (large purple square) takes two UTF-16 chars
    private static final String EMOJI = "\uD83D\uDFEA";
    private static final List<String> TEXTS = List.of(
        "select '" + EMOJI + " %', a from t",
        "select \"a" + EMOJI + "b\", c from t"
    );

    @Test
    public void stringSourceTokenOffsetsMatchTextAfterEmoji() {
        for (String text : TEXTS) {
            assertTokenOffsetsMatchText(text, STMSource.fromString(text));
        }
    }

    @Test
    public void readerSourceTokenOffsetsMatchTextAfterEmoji() throws IOException {
        for (String text : TEXTS) {
            assertTokenOffsetsMatchText(text, STMSource.fromReader(new StringReader(text)));
        }
    }

    @Test
    public void readerSourceClosesReader() throws IOException {
        AtomicBoolean closed = new AtomicBoolean();
        Reader reader = new StringReader("select 1") {
            @Override
            public void close() {
                closed.set(true);
                super.close();
            }
        };
        STMSource.fromReader(reader);
        Assertions.assertTrue(closed.get());
    }

    private static void assertTokenOffsetsMatchText(@NotNull String text, @NotNull STMSource source) {
        SQLStandardLexer lexer = new SQLStandardLexer(source.getStream());
        for (Token token : lexer.getAllTokens()) {
            Assertions.assertEquals(
                token.getText(),
                text.substring(token.getStartIndex(), token.getStopIndex() + 1),
                () -> "Token offsets must point at the token text in: " + text
            );
        }
    }
}
