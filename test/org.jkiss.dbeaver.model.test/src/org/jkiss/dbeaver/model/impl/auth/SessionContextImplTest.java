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
package org.jkiss.dbeaver.model.impl.auth;

import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.auth.SMSession;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

@Isolated
public class SessionContextImplTest extends DBeaverUnitTest {
    private final SessionContextImpl context = new SessionContextImpl(null);
    private final List<Object> messages = new ArrayList<>();
    private final Log.Listener listener = (message, exception) -> messages.add(message);

    @BeforeEach
    public void addLogListener() {
        Log.addListener(listener);
    }

    @AfterEach
    public void removeLogListener() {
        Log.removeListener(listener);
    }

    @Test
    public void removingAbsentSessionIsSilent() {
        SMSession session = Mockito.mock(SMSession.class);

        Assertions.assertFalse(context.removeSession(session));
        context.addSession(session);
        Assertions.assertTrue(context.removeSession(session));
        Assertions.assertFalse(context.removeSession(session));

        Assertions.assertTrue(messages.isEmpty(), messages.toString());
        Mockito.verify(session, Mockito.never()).close();
    }

    @Test
    public void disposeAllowsSessionsToUnregisterThemselves() {
        SMSession firstSession = Mockito.mock(SMSession.class);
        SMSession secondSession = Mockito.mock(SMSession.class);
        for (SMSession session : List.of(firstSession, secondSession)) {
            Mockito.doAnswer(invocation -> {
                Assertions.assertFalse(context.removeSession(session));
                return null;
            }).when(session).close();
            context.addSession(session);
        }

        context.dispose();
        context.dispose();

        Mockito.verify(firstSession).close();
        Mockito.verify(secondSession).close();
        Assertions.assertTrue(messages.isEmpty(), messages.toString());
    }
}
