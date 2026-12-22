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
package org.jkiss.dbeaver.model.ai;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.impl.AIFunctionCallConsumer;
import org.jkiss.dbeaver.model.ai.qm.AIChatStorage;
import org.jkiss.dbeaver.model.ai.qm.QMAIChatStorageInMemory;
import org.jkiss.dbeaver.model.ai.qm.QMAIContext;
import org.jkiss.dbeaver.model.ai.qm.QMAIConversationHistory;
import org.jkiss.dbeaver.model.ai.quota.QuotaStatus;
import org.jkiss.dbeaver.model.ai.quota.UserTokenQuotaService;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.qm.QMUnavailableException;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

public class AIChatSessionTest extends DBeaverUnitTest {
    @Test
    public void conversationTimestampUsesItsFirstMessageRatherThanItsLatestMessage() {
        LocalDateTime created = LocalDate.of(2026, 11, 5).atTime(9, 5);
        LocalDateTime latest = created.plusDays(1);
        AIChatConversation conversation = new AIChatConversation(UUID.randomUUID(), "Chat", Mockito.mock(AIPromptGenerator.class),
            List.of(new AIChatMessage(1, new AIMessage(AIMessageType.USER, "First", null, created, null)),
                new AIChatMessage(2, new AIMessage(AIMessageType.ASSISTANT, "Last", null, latest, null))), null, 3, null);
        Assertions.assertEquals(created, conversation.getTime());
        Assertions.assertEquals(latest, conversation.getLastMessageTime());
    }

    @Test
    public void lateCompletionDoesNotReactivateCanceledConversation() {
        AIChatConversation conversation = conversation();
        var completion = conversation.startConversation();
        conversation.cancelConversation();

        new AIChatSessionResponseConsumer(session(new QMAIChatStorageInMemory()), conversation)
            .complete(List.of(), false, false);

        Assertions.assertTrue(completion.isCancelled());
        Assertions.assertEquals(AIChatConversation.State.CANCELED, conversation.getState());
        Assertions.assertFalse(conversation.isActive());
    }

    @Test
    public void canceledConversationDoesNotRequestMoreToolCalls() {
        AIChatConversation conversation = conversation();
        conversation.startConversation();
        conversation.cancelConversation();
        AIChatSession session = Mockito.mock(AIChatSession.class);
        AIChatResponseConsumer consumer = Mockito.mock(AIChatResponseConsumer.class);

        new AIFunctionCallConsumer(session, consumer, conversation, new VoidProgressMonitor()).accept(List.of());

        Mockito.verifyNoInteractions(session, consumer);
    }

    @Test
    public void deletedConversationCannotBeSavedOrRestartedByLateCallbacks() throws DBException {
        QMAIChatStorageInMemory storage = new QMAIChatStorageInMemory();
        AIChatSession session = session(storage);
        session.init(new VoidProgressMonitor());
        AIChatConversation conversation = conversation();
        session.addConversation(conversation);
        session.saveConversationSettings(new VoidProgressMonitor(), conversation);
        var completion = conversation.startConversation();
        conversation.cancelConversation();
        session.removeConversation(conversation);
        AIChatListener listener = Mockito.mock(AIChatListener.class);
        session.addListener(listener);

        AIChatMessage lateMessage = conversation.addMessage(AIMessage.assistantMessage("Late response", List.of()));
        session.notifyMessageAdd(conversation, lateMessage);
        session.saveConversationSettings(new VoidProgressMonitor(), conversation);

        Assertions.assertTrue(completion.isCancelled());
        Assertions.assertTrue(conversation.startConversation().isDone());
        Assertions.assertEquals(AIChatConversation.State.CANCELED, conversation.getState());
        Assertions.assertFalse(session.hasConversation(conversation.getId()));
        Assertions.assertTrue(storage.findConversations("session").isEmpty());
        Mockito.verifyNoInteractions(listener);
    }

    @Test
    public void canceledSubmissionDoesNotStartAnotherRequest() throws DBException {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        AIChatSession session = session(storage);
        AIChatConversation conversation = conversation();
        conversation.startConversation();
        conversation.cancelConversation();
        AIChatResponseConsumer consumer = Mockito.mock(AIChatResponseConsumer.class);

        Assertions.assertSame(conversation,
            session.processAICompletion(new VoidProgressMonitor(), conversation, consumer, null, null).join());
        Mockito.verifyNoInteractions(storage, consumer);
    }

    @NotNull
    private static AIChatConversation conversation() {
        return new AIChatConversation(UUID.randomUUID(), "Chat", Mockito.mock(AIPromptGenerator.class), List.of(), null, 0, null);
    }

    @Test
    public void removesUnsavedEmptyConversationFromInMemorySession() throws DBException {
        QMAIChatStorageInMemory storage = new QMAIChatStorageInMemory();
        AIChatSession session = session(storage);
        session.init(new VoidProgressMonitor());
        AIChatConversation conversation = new AIChatConversation(
            UUID.randomUUID(), "New conversation", Mockito.mock(AIPromptGenerator.class), List.of(), null, 0, null
        );
        session.addConversation(conversation);
        AIChatListener listener = Mockito.mock(AIChatListener.class);
        session.addListener(listener);

        Assertions.assertEquals(List.of(conversation), session.getAllConversations(null));
        Assertions.assertTrue(conversation.getMessages().isEmpty());
        Assertions.assertTrue(storage.findConversations("session").isEmpty());

        session.removeConversation(conversation);

        Assertions.assertTrue(session.getAllConversations(null).isEmpty());
        Assertions.assertFalse(session.hasConversation(conversation.getId()));
        Mockito.verify(listener).conversationRemoved(conversation);
    }

    @Test
    public void removesSavedEmptyConversationFromInMemoryStorage() throws DBException {
        QMAIChatStorageInMemory storage = new QMAIChatStorageInMemory();
        AIChatSession session = session(storage);
        session.init(new VoidProgressMonitor());
        AIChatConversation conversation = new AIChatConversation(
            UUID.randomUUID(), "Saved empty conversation", Mockito.mock(AIPromptGenerator.class), List.of(), null, 0, null
        );
        session.addConversation(conversation);
        session.saveConversationSettings(new VoidProgressMonitor(), conversation);
        Assertions.assertEquals(1, storage.findConversations("session").size());

        session.removeConversation(conversation);

        Assertions.assertTrue(session.getAllConversations(null).isEmpty());
        Assertions.assertTrue(storage.findConversations("session").isEmpty());
    }

    @Test
    public void initializesHistoryWithCallerMonitor() throws DBException {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        VoidProgressMonitor monitor = new VoidProgressMonitor();
        Thread caller = Thread.currentThread();
        Mockito.when(storage.findConversationSummaries("session")).thenAnswer(invocation -> {
            Assertions.assertSame(caller, Thread.currentThread());
            return List.of();
        });
        AIChatSession session = new AIChatSession(
            Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class), storage,
            actualMonitor -> {
                Assertions.assertSame(monitor, actualMonitor);
                return "session";
            }, Mockito.mock(UserTokenQuotaService.class)
        );

        session.init(monitor);
        session.init(monitor);
        Assertions.assertTrue(session.getAllConversations(null).isEmpty());
        Mockito.verify(storage).findConversationSummaries("session");
    }

    @Test
    public void usesInMemoryStorageAndSessionIdWhenQueryManagerIsUnavailable() throws DBException {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        AIChatSession.SessionIdProvider sessionIdProvider = Mockito.mock(AIChatSession.SessionIdProvider.class);
        VoidProgressMonitor monitor = new VoidProgressMonitor();
        Mockito.when(sessionIdProvider.getSessionId(monitor)).thenThrow(new QMUnavailableException());
        AIChatSession session = new AIChatSession(
            Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class), storage,
            sessionIdProvider, Mockito.mock(UserTokenQuotaService.class), () -> true
        );

        session.init(monitor);
        AIChatConversation conversation = conversation();
        session.addConversation(conversation);
        session.saveConversationSettings(monitor, conversation);
        session.saveConversationSettings(monitor, conversation);

        Assertions.assertInstanceOf(QMAIChatStorageInMemory.class, session.getStorage());
        Assertions.assertFalse(session.getStorage().canPersist());
        Assertions.assertEquals(List.of(conversation), session.getAllConversations(null));
        Mockito.verify(sessionIdProvider).getSessionId(monitor);
        Mockito.verifyNoInteractions(storage);
    }

    @Test
    public void keepsStorageWhenInitializationIsCanceled() {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        VoidProgressMonitor monitor = Mockito.mock(VoidProgressMonitor.class);
        Mockito.when(monitor.isCanceled()).thenReturn(true);
        AIChatSession session = new AIChatSession(
            Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class), storage,
            ignored -> {
                throw new QMUnavailableException();
            },
            Mockito.mock(UserTokenQuotaService.class), () -> true
        );

        Assertions.assertThrows(QMUnavailableException.class, () -> session.init(monitor));
        Assertions.assertSame(storage, session.getStorage());
    }

    @Test
    public void concurrentRequestsWaitForInitialHistory() throws Exception {
        DBWorkbench.getPlatform();
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        CountDownLatch historyLoadStarted = new CountDownLatch(1);
        CountDownLatch releaseHistory = new CountDownLatch(1);
        List<QMAIConversationHistory> history = List.of(history("First"), history("Second"));
        Mockito.when(storage.findConversationSummaries("session")).thenAnswer(invocation -> {
            historyLoadStarted.countDown();
            if (!releaseHistory.await(5, TimeUnit.SECONDS)) {
                throw new DBException("Test history load timed out");
            }
            return history;
        });
        AIChatSession session = session(storage);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> first = executor.submit(() -> {
                session.init(new VoidProgressMonitor());
                return null;
            });
            Assertions.assertTrue(historyLoadStarted.await(5, TimeUnit.SECONDS));
            Future<List<AIChatConversation>> second = executor.submit(() -> session.getAllConversations(null));
            try {
                Assertions.assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
            } finally {
                releaseHistory.countDown();
            }
            first.get(5, TimeUnit.SECONDS);
            Assertions.assertEquals(
                Set.of("First", "Second"),
                second.get(5, TimeUnit.SECONDS).stream().map(AIChatConversation::getCaption).collect(Collectors.toSet())
            );
            Mockito.verify(storage).findConversationSummaries("session");
        } finally {
            releaseHistory.countDown();
        }
    }

    @Test
    public void doesNotPublishPartialHistoryAndAllowsRetry() throws DBException {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        QMAIConversationHistory first = history("First");
        QMAIConversationHistory invalid = new QMAIConversationHistory(
            "invalid-id", "Invalid", null, null, List.of(), new QMAIContext(null, Set.of()), null, null, 0, false
        );
        Mockito.when(storage.findConversationSummaries("session"))
            .thenReturn(List.of(first, invalid))
            .thenReturn(List.of(first, history("Second")));
        AIChatSession session = session(storage);

        Assertions.assertThrows(IllegalArgumentException.class, () -> session.init(new VoidProgressMonitor()));
        Assertions.assertFalse(session.hasConversation(UUID.fromString(first.getId())));
        session.init(new VoidProgressMonitor());
        Assertions.assertEquals(2, session.getAllConversations(null).size());
        Mockito.verify(storage, Mockito.times(2)).findConversationSummaries("session");
    }

    @Test
    public void retainsConversationsAddedAfterLegacyInitializationTimeout() throws Exception {
        DBWorkbench.getPlatform();
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        CountDownLatch historyLoadStarted = new CountDownLatch(1);
        CountDownLatch releaseHistory = new CountDownLatch(1);
        Mockito.when(storage.findConversationSummaries("session")).thenAnswer(invocation -> {
            historyLoadStarted.countDown();
            if (!releaseHistory.await(20, TimeUnit.SECONDS)) {
                throw new DBException("Test history load timed out");
            }
            return List.of(history("Saved"));
        });
        AIChatSession session = session(storage);
        AIChatConversation added = new AIChatConversation(
            UUID.randomUUID(), "Added", Mockito.mock(AIPromptGenerator.class), List.of(), null, 0, null
        );

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<?> initialization = executor.submit(() -> {
                session.init(new VoidProgressMonitor());
                return null;
            });
            try {
                Assertions.assertTrue(historyLoadStarted.await(5, TimeUnit.SECONDS));
                session.addConversation(added);
                Assertions.assertTrue(session.hasConversation(added.getId()));
            } finally {
                releaseHistory.countDown();
            }
            initialization.get(5, TimeUnit.SECONDS);
            Assertions.assertSame(added, session.getConversation(added.getId()));
            Assertions.assertEquals(2, session.getAllConversations(null).size());
            Mockito.verify(storage).findConversationSummaries("session");
        } finally {
            releaseHistory.countDown();
        }
    }

    @NotNull
    private AIChatSession session(@NotNull AIChatStorage storage) {
        AIChatSession session = Mockito.spy(new AIChatSession(
            Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class), storage,
            monitor -> "session", Mockito.mock(UserTokenQuotaService.class)
        ));
        Mockito.doReturn(Mockito.mock(AIAssistant.class)).when(session).getAssistant();
        return session;
    }

    @NotNull
    private QMAIConversationHistory history(@NotNull String caption) {
        return new QMAIConversationHistory(
            UUID.randomUUID().toString(), caption, null, null, List.of(), new QMAIContext(null, Set.of()), null, null, 0, false
        );
    }

    @Test
    public void propagatesHistoryLoadFailureAndAllowsRetry() throws DBException {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        QMUnavailableException failure = new QMUnavailableException();
        Mockito.when(storage.findConversationSummaries("session")).thenThrow(failure).thenReturn(List.of());
        AIChatSession session = new AIChatSession(
            Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class), storage,
            monitor -> "session", Mockito.mock(UserTokenQuotaService.class)
        );

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> session.init(new VoidProgressMonitor())));
        session.init(new VoidProgressMonitor());
        Assertions.assertTrue(session.getAllConversations(null).isEmpty());
        Assertions.assertTrue(session.getAllConversations(null).isEmpty());
        Mockito.verify(storage, Mockito.times(2)).findConversationSummaries("session");
    }

    @Test
    public void propagatesSessionProviderFailure() {
        AIChatStorage storage = Mockito.mock(AIChatStorage.class);
        QMUnavailableException failure = new QMUnavailableException();
        AIChatSession session = new AIChatSession(
            Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class), storage,
            monitor -> {
                throw failure;
            }, Mockito.mock(UserTokenQuotaService.class)
        );

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> session.init(new VoidProgressMonitor())));
        Mockito.verifyNoInteractions(storage);
    }

    @Test
    public void reportsEmptyCustomScopeWithoutConnectionWarning() throws DBException {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(container.isConnected()).thenReturn(true);
        AIContextSettings settings = Mockito.mock(AIContextSettings.class);
        Mockito.when(settings.getDataSourceContainer()).thenReturn(container);
        Mockito.when(settings.getScope()).thenReturn(AIDatabaseScope.CUSTOM);

        AIChatContextProvider contextProvider = Mockito.mock(AIChatContextProvider.class);
        Mockito.when(contextProvider.getExecutionContext(container)).thenReturn(Mockito.mock(DBCExecutionContext.class));
        UserTokenQuotaService quotaService = Mockito.mock(UserTokenQuotaService.class);
        Mockito.when(quotaService.getUserQuotaStatus("session", "engine")).thenReturn(QuotaStatus.EMPTY);
        AIChatSession session = new AIChatSession(
            Mockito.mock(DBPWorkspace.class), contextProvider, Mockito.mock(AIChatStorage.class), monitor -> "session", quotaService
        );
        AIConfigurationProfile profile = Mockito.mock(AIConfigurationProfile.class);
        Mockito.when(profile.getEngineId()).thenReturn("engine");
        AIPromptGenerator promptGenerator = Mockito.mock(AIPromptGenerator.class);
        Mockito.when(promptGenerator.configureDatabaseContext(Mockito.any(AIDatabaseContext.Builder.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        AIChatConversation conversation = new AIChatConversation(
            UUID.randomUUID(), "Chat", promptGenerator, List.of(), container, 0, profile
        );
        AIChatResponseConsumer consumer = Mockito.mock(AIChatResponseConsumer.class);

        try (var permissions = Mockito.mockConstruction(AIContextSettingsDataSource.class, (mock, construction) ->
            Mockito.when(mock.isMetaTransferConfirmed()).thenReturn(true))) {
            Assertions.assertSame(
                conversation,
                session.processAICompletion(new VoidProgressMonitor(), conversation, consumer, settings, null).join()
            );
        }

        ArgumentCaptor<Throwable> error = ArgumentCaptor.forClass(Throwable.class);
        Mockito.verify(consumer).error(error.capture());
        Assertions.assertEquals(
            "Custom scope is empty. Add database objects or select a non-custom scope in the AI context settings.",
            error.getValue().getMessage()
        );
        Mockito.verify(consumer, Mockito.never()).warning(Mockito.anyString());
        Mockito.verify(consumer).complete(List.of(), true, false);
    }
}
