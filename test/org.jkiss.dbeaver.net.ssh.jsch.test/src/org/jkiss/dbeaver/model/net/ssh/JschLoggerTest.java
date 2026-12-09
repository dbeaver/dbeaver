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
package org.jkiss.dbeaver.model.net.ssh;

import com.jcraft.jsch.Logger;
import com.jcraft.jsch.Session;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.List;

public class JschLoggerTest extends DBeaverUnitTest {
    private static final String MESSAGE = "Caught an exception, leaving main loop due to Socket closed";

    @Test
    public void debugLoggingIsDisabledButInfoAndHigherLevelsRemainEnabled() {
        JSCHSessionController.JschLogger logger = new JSCHSessionController.JschLogger();

        Assertions.assertFalse(logger.isEnabled(Logger.DEBUG));
        Assertions.assertTrue(logger.isEnabled(Logger.INFO));
        Assertions.assertTrue(logger.isEnabled(Logger.WARN));
        Assertions.assertTrue(logger.isEnabled(Logger.ERROR));
        Assertions.assertTrue(logger.isEnabled(Logger.FATAL));
    }

    @Test
    public void debugExceptionIsNotLogged() {
        RecordingLogger logger = new RecordingLogger(session(true));

        logger.log(Logger.DEBUG, "Debug failure", new IOException("Debug details"));

        Assertions.assertTrue(logger.messages.isEmpty());
    }

    @Test
    public void disconnectedSessionDoesNotLogExpectedSocketException() {
        RecordingLogger logger = new RecordingLogger(session(false));

        logger.log(Logger.INFO, MESSAGE, new SocketException("Socket closed"));

        Assertions.assertTrue(logger.messages.isEmpty());
    }

    @Test
    public void connectedSessionRetainsSocketExceptionAndStackTrace() {
        RecordingLogger logger = new RecordingLogger(session(true));

        logger.log(Logger.INFO, MESSAGE, new SocketException("Socket closed"));

        assertSocketExceptionLogged(logger);
    }

    @Test
    public void disconnectedSessionRetainsOtherExceptions() {
        RecordingLogger logger = new RecordingLogger(session(false));

        logger.log(Logger.INFO, "Unexpected failure", new IOException("Unexpected EOF"));

        Assertions.assertEquals(1, logger.messages.size());
        Assertions.assertTrue(logger.messages.getFirst().contains("java.io.IOException: Unexpected EOF"));
    }

    @Test
    public void disconnectedSessionRetainsWarningsAndErrors() {
        RecordingLogger logger = new RecordingLogger(session(false));

        logger.log(Logger.WARN, MESSAGE, new SocketException("Socket closed"));
        logger.log(Logger.ERROR, MESSAGE, new SocketException("Socket closed"));

        Assertions.assertEquals(2, logger.messages.size());
    }

    @Test
    public void loggerWithoutSessionRetainsSocketExceptions() {
        RecordingLogger logger = new RecordingLogger(null);

        logger.log(Logger.INFO, MESSAGE, new SocketException("Socket closed"));

        assertSocketExceptionLogged(logger);
    }

    @Test
    public void disconnectedSessionRetainsMessagesWithoutException() {
        RecordingLogger logger = new RecordingLogger(session(false));

        logger.log(Logger.INFO, "Disconnected", null);

        Assertions.assertEquals(List.of("Disconnected"), logger.messages);
    }

    @Test
    public void disconnectingOneSessionDoesNotSilenceAnother() {
        RecordingLogger disconnected = new RecordingLogger(session(false));
        RecordingLogger connected = new RecordingLogger(session(true));

        disconnected.log(Logger.INFO, MESSAGE, new SocketException("Socket closed"));
        connected.log(Logger.INFO, MESSAGE, new SocketException("Socket closed"));

        Assertions.assertTrue(disconnected.messages.isEmpty());
        assertSocketExceptionLogged(connected);
    }

    @NotNull
    private Session session(boolean connected) {
        Session session = Mockito.mock(Session.class);
        Mockito.when(session.isConnected()).thenReturn(connected);
        return session;
    }

    private void assertSocketExceptionLogged(@NotNull RecordingLogger logger) {
        Assertions.assertEquals(1, logger.messages.size());
        Assertions.assertTrue(logger.messages.getFirst().startsWith(MESSAGE));
        Assertions.assertTrue(logger.messages.getFirst().contains("java.net.SocketException: Socket closed"));
        Assertions.assertTrue(logger.messages.getFirst().contains("\tat "));
    }

    private static class RecordingLogger extends JSCHSessionController.JschLogger {
        private final List<String> messages = new ArrayList<>();

        RecordingLogger(@Nullable Session session) {
            super(session);
        }

        @Override
        public void log(int level, @NotNull String message) {
            messages.add(message);
        }
    }
}
