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
package org.jkiss.dbeaver.model.sql;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;

public class SQLDialectKnownValueTrieTest extends DBeaverUnitTest {
    @Test
    void cachesAndReturnsTheLongestCompleteName() {
        SQLDialectFeatures.GlobalVariableInfo shortValue = new SQLDialectFeatures.GlobalVariableInfo("SESSION TIME", null, DBPDataKind.STRING);
        SQLDialectFeatures.GlobalVariableInfo longValue = new SQLDialectFeatures.GlobalVariableInfo("SESSION TIME ZONE", null, DBPDataKind.STRING);
        SQLDialectFeatures features = new SQLDialectFeatures() {
            @NotNull
            @Override
            public GlobalVariableInfo[] getGlobalVariables() {
                return new GlobalVariableInfo[] { shortValue, longValue };
            }
        };
        SQLDialectFeatures.KnownValueTrie trie = features.getKnownValueTrie();
        Assertions.assertSame(trie, features.getKnownValueTrie());
        Assertions.assertEquals(new SQLDialectFeatures.KnownValueTrie.Match(longValue, 3),
            trie.findLongest(List.of("session", "time", "zone")::get));
        Assertions.assertEquals(new SQLDialectFeatures.KnownValueTrie.Match(shortValue, 2),
            trie.findLongest(List.of("session", "time", "zonex")::get));
        Assertions.assertEquals(new SQLDialectFeatures.KnownValueTrie.Match(shortValue, 2),
            trie.findLongest(i -> switch (i) {
                case 0 -> "session";
                case 1 -> "time";
                case 2 -> null;
                default -> throw new AssertionError("Read past end of input");
            }));
    }
}
