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
package org.jkiss.dbeaver.model.impl.sql;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.parser.Trie;
import org.jkiss.dbeaver.model.sql.parser.TrieLookupComparator;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.IntFunction;

/** Base implementation with a lazily cached lookup for dialect-known values. */
public abstract class AbstractSQLDialectFeatures implements SQLDialectFeatures {

    private volatile KnownValues knownValues;

    @NotNull
    @Override
    public final KnownValues getKnownValues() {
        KnownValues values = this.knownValues;
        if (values == null) {
            synchronized (this) {
                values = this.knownValues;
                if (values == null) {
                    this.knownValues = values = new TrieBackedKnownValues(this.getGlobalVariables());
                }
            }
        }
        return values;
    }

    private static final class TrieBackedKnownValues implements KnownValues {
        private final Trie<String, GlobalVariableInfo> trie = new Trie<>(String.CASE_INSENSITIVE_ORDER,
            TrieLookupComparator.exact(String.CASE_INSENSITIVE_ORDER));
        private final int maxWordCount;

        private TrieBackedKnownValues(@NotNull GlobalVariableInfo[] values) {
            int maxWords = 0;
            for (GlobalVariableInfo value : values) {
                if (value.precision() == null && value.name().indexOf(' ') < 0) {
                    continue;
                }
                List<String> words = List.of(value.name().split(" "));
                this.trie.add(words, value);
                maxWords = Math.max(maxWords, words.size());
            }
            this.maxWordCount = maxWords;
        }

        @Override
        public boolean isEmpty() {
            return this.maxWordCount == 0;
        }

        @Nullable
        @Override
        public Match findLongest(@NotNull IntFunction<String> wordAt) {
            // Adapting wordAt takes only one temporary object, without stream pipeline objects or a token buffer.
            Iterator<String> wordsSource = new Iterator<>() {
                private int index;
                @Nullable
                private String nextWord;

                @Override
                public boolean hasNext() {
                    if (this.nextWord == null && this.index < maxWordCount) {
                        this.nextWord = wordAt.apply(this.index++);
                        if (this.nextWord == null) {
                            this.index = maxWordCount;
                        }
                    }
                    return this.nextWord != null;
                }

                @NotNull
                @Override
                public String next() {
                    if (!this.hasNext()) {
                        throw new NoSuchElementException();
                    }
                    String word = this.nextWord;
                    this.nextWord = null;
                    return word;
                }
            };
            Trie.LongestMatch<GlobalVariableInfo> match = this.trie.findLongestMatch(wordsSource);
            return match == null ? null : new Match(match.values().iterator().next(), match.depth());
        }
    }
}
