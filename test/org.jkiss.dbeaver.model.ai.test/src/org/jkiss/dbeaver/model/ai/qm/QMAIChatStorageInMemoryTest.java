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
package org.jkiss.dbeaver.model.ai.qm;

import org.jkiss.dbeaver.DBException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

public class QMAIChatStorageInMemoryTest {

    @Test
    public void updatesProfileAndEngineIdSeparately() throws DBException {
        QMAIChatStorageInMemory storage = new QMAIChatStorageInMemory();
        QMAIConversationHistory history = new QMAIConversationHistory(
            "conv-1",
            "Chat",
            null,
            null,
            List.of(),
            new QMAIContext(null, Set.of()),
            "initial-profile",
            "initial-engine",
            0,
            false
        );
        storage.saveConversation("session-1", history);

        storage.changeConversationProfile("conv-1", "custom-profile", "openai");

        QMAIConversationHistory updated = storage.findConversations("session-1").getFirst();
        Assertions.assertEquals("custom-profile", updated.getProfileId());
        Assertions.assertEquals("openai", updated.getEngineId());

        storage.changeConversationProfile("conv-1", null, "anthropic");

        Assertions.assertNull(updated.getProfileId());
        Assertions.assertEquals("anthropic", updated.getEngineId());
    }

    @Test
    public void throwsWhenChangingProfileOfUnknownConversation() {
        QMAIChatStorageInMemory storage = new QMAIChatStorageInMemory();
        Assertions.assertThrows(
            DBException.class,
            () -> storage.changeConversationProfile("missing", "custom-profile", "openai")
        );
    }
}
