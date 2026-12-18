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
package org.jkiss.dbeaver.model.stm;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CodePointBuffer;
import org.antlr.v4.runtime.CodePointCharStream;
import org.jkiss.code.NotNull;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.CharBuffer;


public class STMSourceImpl implements STMSource {
    
    private final CharStream stream;
    
    public STMSourceImpl(@NotNull Reader reader) throws IOException {
        StringWriter text = new StringWriter();
        // Close the reader as CharStreams.fromReader() did
        try (reader) {
            reader.transferTo(text);
        }
        this.stream = charStreamOf(text.toString());
    }

    /**
     * Create a stream indexed by UTF-16 chars, so token offsets match offsets in the document text.
     * CharStreams.fromString() counts code points, which shifts offsets after supplementary characters such as emoji.
     */
    @NotNull
    static CharStream charStreamOf(@NotNull String text) {
        return CodePointCharStream.fromBuffer(CodePointBuffer.withChars(CharBuffer.wrap(text.toCharArray())));
    }

    @NotNull
    @Override
    public CharStream getStream() {
        return this.stream;
    }    
}
