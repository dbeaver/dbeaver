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
package org.jkiss.dbeaver.model.sql.parser;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Read-only window over a forward-only script reader. Offsets are absolute
 * character positions in the decoded script and do not change as chunks are
 * discarded.
 *
 * <p>The window starts empty. {@link #fillThrough(int)} appends chunks from
 * the end of the loaded prefix until the requested character is available or
 * the reader reaches EOF. It does not reread earlier chunks or seek in the
 * source. Until EOF, {@link #getLength()} reports only the length loaded so far.
 *
 * <pre>
 *                              earlier                       later
 * Initially:                   | unread input ... >
 * fillThrough(end(C) - 1):     | [A][B][C] | unread input ... >
 * discardBefore(start(C)):     | ...[B][C] | unread input ... >
 * fillThrough(end(D) - 1):     | ...[B][C][D] | unread input ... >
 * </pre>
 *
 * <p>Chunk ends are exclusive, so {@code end(C) - 1} is the last character
 * in C. When the parser no longer needs text before {@code start(C)}, it
 * calls {@link #discardBefore(int)}. In the example, A is released and B is
 * retained for line-boundary look-behind, including CRLF. Each retained
 * chunk carries the line-start and whitespace-prefix information needed
 * to answer line queries without rereading discarded text. Eligible
 * character buffers can be reused by subsequent reads.
 *
 * <p>{@link #clear()} releases the window and reusable buffers. The caller
 * owns the reader and is responsible for closing it.
 */
final class SQLScriptReaderDocument extends Document {
    private static final int CHUNK_SIZE = 8192;
    private static final int MAX_REUSABLE_CHUNKS = 4;

    private final NavigableMap<Integer, Chunk> chunks = new TreeMap<>();
    private final Deque<char[]> reusableChunks = new ArrayDeque<>(MAX_REUSABLE_CHUNKS);
    @Nullable
    private Reader reader;
    @Nullable
    private Chunk lastAccess;
    private int length;
    private int lineStart;
    private boolean whitespaceOnCurrentLine = true;
    private boolean eof;

    SQLScriptReaderDocument(@NotNull Reader reader) {
        this.reader = reader;
    }

    @Override
    public int getLength() {
        // Only the loaded prefix is known until EOF; the scanner does not use this as a limit.
        return this.length;
    }

    boolean isEof() {
        return this.eof;
    }

    @Override
    public char getChar(int offset) throws BadLocationException {
        Chunk chunk = this.chunkAt(offset);
        return chunk.text[offset - chunk.start];
    }

    @NotNull
    @Override
    public String get(int offset, int count) throws BadLocationException {
        if (offset < 0 || count < 0 || count > Integer.MAX_VALUE - offset) {
            throw new BadLocationException();
        }
        if (count == 0) {
            return "";
        }
        this.fillThrough(offset + count - 1);
        if (offset + count > this.length) {
            throw new BadLocationException();
        }
        Chunk chunk = this.chunkAt(offset);
        int firstCount = Math.min(count, chunk.end() - offset);
        if (firstCount == count) {
            return new String(chunk.text, offset - chunk.start, count);
        }
        StringBuilder text = new StringBuilder(count);
        while (count > 0) {
            chunk = this.chunkAt(offset);
            int take = Math.min(count, chunk.end() - offset);
            text.append(chunk.text, offset - chunk.start, take);
            offset += take;
            count -= take;
        }
        return text.toString();
    }

    @NotNull
    @Override
    public String get() {
        throw new UnsupportedOperationException("Streaming SQL document does not expose its full text");
    }

    @Override
    public void set(@NotNull String text) {
        throw new UnsupportedOperationException("Streaming SQL document is read-only");
    }

    @Override
    public void replace(int offset, int count, @NotNull String text) {
        throw new UnsupportedOperationException("Streaming SQL document is read-only");
    }

    int getLineStart(int offset) throws BadLocationException {
        if (offset == 0) {
            return 0;
        }
        Chunk chunk = this.chunkAt(offset - 1);
        for (int i = offset - 1 - chunk.start; i >= 0; i--) {
            char ch = chunk.text[i];
            if (ch == '\r' || ch == '\n') {
                int start = chunk.start + i + 1;
                // Eclipse treats the two characters of CRLF as part of the same delimiter.
                if (ch == '\r' && start == offset) {
                    this.fillThrough(offset);
                    if (offset < this.length && this.getChar(offset) == '\n') {
                        return this.getLineStart(offset - 1);
                    }
                }
                return start;
            }
        }
        return chunk.lineStart;
    }

    boolean hasOnlyWhitespaceBeforeOnLine(int offset) throws BadLocationException {
        if (offset == 0) {
            return true;
        }
        Chunk chunk = this.chunkAt(offset - 1);
        for (int i = offset - 1 - chunk.start; i >= 0; i--) {
            char ch = chunk.text[i];
            if (ch == '\r' || ch == '\n') {
                return true;
            }
            if (!Character.isWhitespace(ch)) {
                return false;
            }
        }
        return chunk.whitespaceBefore;
    }

    void discardBefore(int offset) {
        // Keep the preceding characters for line-boundary queries (including CRLF). Earlier line information
        // is summarized in the remaining chunks, even when a line spans many chunks.
        while (!this.chunks.isEmpty() && this.chunks.firstEntry().getValue().end() < offset - 1) {
            Chunk discarded = this.chunks.pollFirstEntry().getValue();
            if (this.lastAccess == discarded) {
                this.lastAccess = null;
            }
            this.recycle(discarded.text);
        }
    }

    void clear() {
        this.reader = null;
        this.chunks.clear();
        this.reusableChunks.clear();
        this.lastAccess = null;
    }

    @NotNull
    private Chunk chunkAt(int offset) throws BadLocationException {
        if (offset < 0) {
            throw new BadLocationException();
        }
        if (this.lastAccess != null && offset >= this.lastAccess.start && offset < this.lastAccess.end()) {
            return this.lastAccess;
        }
        this.fillThrough(offset);
        if (offset >= this.length) {
            throw new BadLocationException();
        }
        var entry = this.chunks.floorEntry(offset);
        if (entry == null) {
            throw new IllegalStateException("SQL script offset has already been evicted: " + offset);
        }
        return this.lastAccess = entry.getValue();
    }

    private void fillThrough(int offset) {
        Reader source = this.reader;
        if (source == null) {
            throw new IllegalStateException("SQL script document is closed");
        }
        while (!this.eof && offset >= this.length) {
            char[] text = this.reusableChunks.pollFirst();
            if (text == null) {
                text = new char[CHUNK_SIZE];
            }
            int count;
            try {
                count = source.read(text);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            if (count < 0) {
                this.eof = true;
                return;
            }
            if (count >= Integer.MAX_VALUE - this.length - 1) {
                throw new UncheckedIOException(new IOException("SQL script exceeds the supported character offset range"));
            }
            char[] storedText = count < CHUNK_SIZE / 2 ? Arrays.copyOf(text, count) : text;
            this.chunks.put(this.length, new Chunk(this.length, count, this.lineStart, this.whitespaceOnCurrentLine, storedText));
            boolean whitespace = true;
            int previousLineStart = this.lineStart;
            for (int i = count - 1; i >= 0; i--) {
                if (text[i] == '\r' || text[i] == '\n') {
                    this.lineStart = this.length + i + 1;
                    break;
                }
                whitespace &= Character.isWhitespace(text[i]);
            }
            this.whitespaceOnCurrentLine = whitespace && (previousLineStart != this.lineStart || this.whitespaceOnCurrentLine);
            this.length += count;
            if (storedText != text) { // Compare array references: recycle only if the chunk holds a copy.
                this.recycle(text);
            }
        }
    }

    private void recycle(@NotNull char[] text) {
        if (text.length == CHUNK_SIZE && this.reusableChunks.size() < MAX_REUSABLE_CHUNKS) {
            this.reusableChunks.addFirst(text);
        }
    }

    private record Chunk(int start, int count, int lineStart, boolean whitespaceBefore, @NotNull char[] text) {
        int end() {
            return this.start + this.count;
        }
    }
}
