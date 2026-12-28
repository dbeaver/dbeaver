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

package org.jkiss.dbeaver.ui.editors.sql;

import org.jkiss.code.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Maps offsets in the original text to the same places in the formatted text.
 * The formatter mostly changes whitespace and letter case, but it may also add or remove
 * tokens (e.g. statement delimiters), so the non-whitespace characters of both texts are
 * matched with a diff. An offset is placed relative to the matched characters around it:
 * right before a token it stays before that token, inside whitespace it keeps its distance
 * from the start of the whitespace run, limited by the length of the formatted run.
 * Where the formatter replaced or removed characters, the offset keeps its distance from
 * the start of those characters, and whitespace before them is handled as above.
 * Offsets keep their order and never end up inside a CRLF line delimiter.
 * If the formatter left the text unchanged, offsets are kept as they are.
 */
final class SQLFormatOffsetMapper {
    // Diffs with more inserted and removed characters fall back to matching by position
    private static final int MAX_DIFF = 500;

    private final String formatted;
    private final int[] originalPos;
    private final int[] formattedPos;
    private final int[] matches;

    SQLFormatOffsetMapper(@NotNull String original, @NotNull String formatted) {
        this.formatted = formatted;
        this.originalPos = nonWhitespacePositions(original);
        this.formattedPos = nonWhitespacePositions(formatted);
        this.matches = matchCharacters(original, formatted, originalPos, formattedPos);
    }

    int map(int offset) {
        int count = Arrays.binarySearch(originalPos, offset);
        boolean beforeToken = count >= 0;
        if (!beforeToken) {
            count = -count - 1;
        }
        // The matched characters around the offset
        int prevIndex = count - 1;
        while (prevIndex >= 0 && matches[prevIndex] < 0) {
            prevIndex--;
        }
        int nextIndex = count;
        while (nextIndex < matches.length && matches[nextIndex] < 0) {
            nextIndex++;
        }
        int prev = prevIndex < 0 ? 0 : formattedPos[matches[prevIndex]] + 1;
        int next = nextIndex < matches.length ? formattedPos[matches[nextIndex]] : formatted.length();
        // Characters added by the formatter before the next token stay before the offset
        int runStart = next;
        while (runStart > prev && Character.isWhitespace(formatted.charAt(runStart - 1))) {
            runStart--;
        }
        if (count == nextIndex) {
            // Right before a matched token or in the whitespace before it
            if (beforeToken) {
                return next;
            }
            int gap = offset - (count == 0 ? 0 : originalPos[count - 1] + 1);
            return outsideLineDelimiter(runStart + Math.min(gap, next - runStart));
        }
        // At characters the formatter replaced or removed, or in the whitespace before them
        int prevOriginal = prevIndex < 0 ? 0 : originalPos[prevIndex] + 1;
        int changedStart = originalPos[prevIndex + 1];
        int formattedStart = prev;
        while (formattedStart < runStart && Character.isWhitespace(formatted.charAt(formattedStart))) {
            formattedStart++;
        }
        if (offset < changedStart) {
            return outsideLineDelimiter(prev + Math.min(offset - prevOriginal, formattedStart - prev));
        }
        return outsideLineDelimiter(Math.min(formattedStart + offset - changedStart, runStart));
    }

    /**
     * Moves an offset that falls between the characters of a CRLF line delimiter
     * to the start of the next line: the text widget rejects such offsets.
     */
    private int outsideLineDelimiter(int offset) {
        if (offset > 0 && offset < formatted.length()
            && formatted.charAt(offset - 1) == '\r' && formatted.charAt(offset) == '\n') {
            return offset + 1;
        }
        return offset;
    }

    @NotNull
    private static int[] nonWhitespacePositions(@NotNull String text) {
        int[] positions = new int[text.length()];
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                positions[count++] = i;
            }
        }
        return Arrays.copyOf(positions, count);
    }

    /**
     * Returns the index of the matching formatted character for each original character,
     * or -1 if it has no match. Uses the Myers diff algorithm, letter case is ignored.
     */
    @NotNull
    private static int[] matchCharacters(
        @NotNull String original,
        @NotNull String formatted,
        @NotNull int[] originalPos,
        @NotNull int[] formattedPos
    ) {
        int n = originalPos.length;
        int m = formattedPos.length;
        int[] matches = new int[n];
        Arrays.fill(matches, -1);
        int limit = Math.min(n + m, MAX_DIFF);
        int shift = limit + 1;
        int[] v = new int[2 * limit + 3];
        List<int[]> trace = new ArrayList<>();
        for (int d = 0; d <= limit; d++) {
            trace.add(v.clone());
            for (int k = -d; k <= d; k += 2) {
                int x = k == -d || (k != d && v[k - 1 + shift] < v[k + 1 + shift])
                    ? v[k + 1 + shift]
                    : v[k - 1 + shift] + 1;
                int y = x - k;
                while (x < n && y < m && sameChar(original.charAt(originalPos[x]), formatted.charAt(formattedPos[y]))) {
                    x++;
                    y++;
                }
                v[k + shift] = x;
                if (x >= n && y >= m) {
                    backtrack(trace, shift, n, m, matches);
                    return matches;
                }
            }
        }
        for (int i = 0; i < Math.min(n, m); i++) {
            matches[i] = i;
        }
        return matches;
    }

    private static void backtrack(@NotNull List<int[]> trace, int shift, int x, int y, @NotNull int[] matches) {
        for (int d = trace.size() - 1; d >= 0; d--) {
            int[] v = trace.get(d);
            int k = x - y;
            int prevK = k == -d || (k != d && v[k - 1 + shift] < v[k + 1 + shift]) ? k + 1 : k - 1;
            int prevX = v[prevK + shift];
            int prevY = prevX - prevK;
            while (x > prevX && y > prevY) {
                x--;
                y--;
                matches[x] = y;
            }
            x = prevX;
            y = prevY;
        }
    }

    private static boolean sameChar(char a, char b) {
        return a == b || Character.toLowerCase(a) == Character.toLowerCase(b);
    }
}
