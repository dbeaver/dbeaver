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
package org.jkiss.dbeaver.model.ai.impl;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.ai.AIChatContextProvider;
import org.jkiss.dbeaver.model.ai.AIChatConversation;
import org.jkiss.dbeaver.model.ai.AIChatRequest;
import org.jkiss.dbeaver.model.ai.AIChatResponseConsumer;
import org.jkiss.dbeaver.model.ai.AIChatSession;
import org.jkiss.dbeaver.model.ai.AIConfigurationProfile;
import org.jkiss.dbeaver.model.ai.AIFunctionCall;
import org.jkiss.dbeaver.model.ai.AIFunctionCallConfirmation;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionDescriptor;
import org.jkiss.dbeaver.model.ai.AIFunctionResult;
import org.jkiss.dbeaver.model.ai.AIFunctionSettings;
import org.jkiss.dbeaver.model.ai.AIFunctionType;
import org.jkiss.dbeaver.model.ai.AIMessage;
import org.jkiss.dbeaver.model.ai.AIMessageType;
import org.jkiss.dbeaver.model.ai.AIPromptGenerator;
import org.jkiss.dbeaver.model.ai.AIToolbox;
import org.jkiss.dbeaver.model.ai.AIToolboxManager;
import org.jkiss.dbeaver.model.ai.engine.AIEngine;
import org.jkiss.dbeaver.model.ai.functions.AIFunctionParams;
import org.jkiss.dbeaver.model.ai.qm.QMAIChatStorageInMemory;
import org.jkiss.dbeaver.model.ai.quota.UserTokenQuotaService;
import org.jkiss.dbeaver.model.ai.registry.AIEngineDescriptor;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class AIAssistantFunctionErrorTest extends DBeaverUnitTest {
    @Test
    public void disabledFunctionCannotReadDataAfterModelRequestsIt() throws DBException {
        AIAssistantImpl assistant = Mockito.spy(new AIAssistantImpl(Mockito.mock(DBPWorkspace.class)));
        AIToolboxManager toolboxManager = Mockito.mock(AIToolboxManager.class);
        AIToolbox toolbox = Mockito.mock(AIToolbox.class);
        AIFunctionDescriptor function = Mockito.mock(AIFunctionDescriptor.class);
        AIFunctionSettings settings = new AIFunctionSettings();
        Mockito.when(toolboxManager.getFunctionSettings()).thenReturn(settings);
        Mockito.when(function.getToolbox()).thenReturn(toolbox);
        Mockito.when(function.isEnabledByDefault()).thenReturn(true);
        Mockito.when(function.getId()).thenReturn("readTableSampleRows");
        Mockito.when(toolbox.isEnabled()).thenReturn(true);
        Mockito.when(toolbox.isAccessible()).thenReturn(true);
        settings.getToolboxSettings(toolbox).setFunctionEnabled(function, false);
        Mockito.doReturn(toolboxManager).when(assistant).getToolboxManager();
        AIFunctionCall call = new AIFunctionCall("readTableSampleRows", Map.of());
        call.setFunction(function);

        Assertions.assertThrows(DBException.class, () -> assistant.callFunction(
            new AIFunctionContext(new VoidProgressMonitor(), null, Mockito.mock(AIPromptGenerator.class)), call));
        Mockito.verify(toolbox, Mockito.never()).callFunction(Mockito.any(), Mockito.any(), Mockito.any());
    }

    @Test
    public void failedActionSelectionIsReturnedToModelWithoutExecutingAction() throws Exception {
        assertUnavailableConnectionReturnsToModel(AIFunctionType.ACTION);
    }

    @Test
    public void failedInformationSelectionIsReturnedToModelWithoutReadingData() throws Exception {
        assertUnavailableConnectionReturnsToModel(AIFunctionType.INFORMATION);
    }

    @Test
    public void functionValidationFailureIsReturnedToModel() throws Exception {
        AIAssistantImpl assistant = assistant();
        AIFunctionCall call = call(AIFunctionType.INFORMATION);
        DBException failure = new DBException("Function is disabled");
        Mockito.doThrow(failure).when(assistant).callFunction(Mockito.any(), Mockito.eq(call));
        CompletableFuture<AIChatRequest> followUp = captureFollowUp(assistant);
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);

        processCalls(assistant, listener, List.of(call));

        AIChatRequest request = followUp.get(5, TimeUnit.SECONDS);
        Assertions.assertSame(failure, request.messages().getFirst().getError());
        Assertions.assertTrue(request.messages().getFirst().getContent().contains("Function is disabled"));
        Mockito.verify(listener, Mockito.never()).error(Mockito.any());
    }

    @Test
    public void unexpectedRuntimeFailureStillFinishesRequest() throws Exception {
        AIAssistantImpl assistant = assistant();
        AIFunctionCall call = call(AIFunctionType.INFORMATION);
        IllegalStateException failure = new IllegalStateException("Unexpected implementation failure");
        Mockito.doThrow(failure).when(assistant).callFunction(Mockito.any(), Mockito.eq(call));
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);
        CompletableFuture<Void> finished = new CompletableFuture<>();
        Mockito.doAnswer(invocation -> {
            finished.complete(null);
            return null;
        }).when(listener).complete(Mockito.anyList(), Mockito.eq(true), Mockito.eq(false));

        processCalls(assistant, listener, List.of(call));

        finished.get(5, TimeUnit.SECONDS);
        Mockito.verify(listener).error(failure);
        Mockito.verify(assistant, Mockito.never()).generateTextStream(Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.any(), Mockito.any());
    }

    private void assertUnavailableConnectionReturnsToModel(@NotNull AIFunctionType type) throws Exception {
        AIAssistantImpl assistant = assistant();
        AIFunctionCall call = call(type);
        call.setArguments(Map.of(AIFunctionParams.CONNECTION_ID_PARAM, "unavailable"));
        CompletableFuture<AIChatRequest> followUp = captureFollowUp(assistant);
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);

        processCalls(assistant, listener, List.of(call));

        AIChatRequest request = followUp.get(5, TimeUnit.SECONDS);
        Assertions.assertInstanceOf(DBException.class, request.messages().getFirst().getError());
        Assertions.assertTrue(request.messages().getFirst().getContent().contains("unavailable"));
        Mockito.verify(assistant, Mockito.never()).callFunction(Mockito.any(), Mockito.any());
        Mockito.verify(listener).processFunctionCall(Mockito.argThat(message -> message.getError() != null));
        Mockito.verify(listener, Mockito.never()).error(Mockito.any());
        Mockito.verify(listener, Mockito.never()).complete(Mockito.anyList(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @ParameterizedTest
    @EnumSource(value = AIFunctionType.class, names = {"INFORMATION", "ACTION"})
    public void failedFunctionReturnsErrorToModelAndContinuesBatch(@NotNull AIFunctionType nextType) throws Exception {
        AIFunctionType type = AIFunctionType.INFORMATION;
        AIAssistantImpl assistant = assistant();
        AIFunctionCall failedCall = functionCall("read_data", type);
        AIFunctionCall nextCall = functionCall("next_function", nextType);
        DBException failure = new DBException("Data reading with AI is disabled for this connection");
        Mockito.doReturn(new AIFunctionResult(type, failure.getMessage(), null, failure))
            .when(assistant).callFunction(Mockito.any(), Mockito.eq(failedCall));
        Mockito.doReturn(new AIFunctionResult(nextType, "Next result"))
            .when(assistant).callFunction(Mockito.any(), Mockito.eq(nextCall));
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);
        CompletableFuture<AIChatRequest> followUp = new CompletableFuture<>();
        Mockito.doAnswer(invocation -> {
            AIChatRequest request = invocation.getArgument(3);
            if (request.confirmation() != null) {
                return invocation.callRealMethod();
            }
            followUp.complete(request);
            return CompletableFuture.completedFuture(invocation.getArgument(2));
        }).when(assistant).generateTextStream(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any());
        Mockito.doAnswer(invocation -> {
            followUp.completeExceptionally(invocation.getArgument(0));
            return null;
        }).when(listener).error(Mockito.any());

        AIChatConversation conversation = conversation();
        AIMessage prompt = AIMessage.userMessage("Export data");
        assistant.generateTextStream(new VoidProgressMonitor(), session(), conversation,
            new AIChatRequest(null, List.of(prompt), new AIFunctionCallConfirmation(List.of(failedCall, nextCall))), listener);

        List<AIMessage> messages = followUp.get(2, TimeUnit.SECONDS).messages();
        Assertions.assertEquals(3, messages.size());
        Assertions.assertSame(prompt, messages.getFirst());
        AIMessage error = messages.get(1);
        Assertions.assertEquals(AIMessageType.FUNCTION, error.getRole());
        Assertions.assertSame(failedCall, error.getFunctionCall());
        Assertions.assertSame(failure, error.getError());
        Assertions.assertEquals(failure.getMessage(), error.getContent());
        Assertions.assertSame(nextCall, messages.getLast().getFunctionCall());
        var events = Mockito.inOrder(listener);
        events.verify(listener).processFunctionCall(error);
        events.verify(listener).processFunctionCall(messages.getLast());
        Mockito.verify(listener, Mockito.never()).error(Mockito.any());
        Mockito.verify(listener, Mockito.never()).complete(Mockito.anyList(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Assertions.assertTrue(conversation.isActive());
    }

    @Test
    public void failedFollowUpRequestFinishesConversation() throws Exception {
        AIAssistantImpl assistant = assistant();
        AIFunctionCall call = functionCall("test_function", AIFunctionType.INFORMATION);
        Mockito.doReturn(new AIFunctionResult(AIFunctionType.INFORMATION, "Function succeeded"))
            .when(assistant).callFunction(Mockito.any(), Mockito.eq(call));
        DBException failure = new DBException("Authentication expired");
        Mockito.doAnswer(invocation -> {
            AIChatRequest request = invocation.getArgument(3);
            if (request.confirmation() != null) {
                return invocation.callRealMethod();
            }
            throw failure;
        }).when(assistant).generateTextStream(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any());
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);
        CompletableFuture<Void> finished = new CompletableFuture<>();
        Mockito.doAnswer(invocation -> {
            finished.complete(null);
            return null;
        }).when(listener).complete(Mockito.anyList(), Mockito.eq(true), Mockito.eq(false));

        assistant.generateTextStream(new VoidProgressMonitor(), session(), conversation(),
            new AIChatRequest(null, List.of(), new AIFunctionCallConfirmation(List.of(call))), listener);

        finished.get(2, TimeUnit.SECONDS);
        Mockito.verify(listener).error(failure);
    }

    @NotNull
    private static AIChatSession session() {
        var storage = new QMAIChatStorageInMemory();
        return new AIChatSession(Mockito.mock(DBPWorkspace.class), Mockito.mock(AIChatContextProvider.class),
            storage, monitor -> "session", new UserTokenQuotaService(Clock.systemUTC(), storage));
    }

    @NotNull
    private AIAssistantImpl assistant() throws DBException {
        AIAssistantImpl assistant = Mockito.spy(new AIAssistantImpl(Mockito.mock(DBPWorkspace.class)));
        Mockito.doNothing().when(assistant).checkAiEnablement();
        Mockito.doReturn(false).when(assistant).isLoggingEnabled();
        Mockito.doReturn(Mockito.mock(AIToolboxManager.class)).when(assistant).getToolboxManager();
        return assistant;
    }

    @NotNull
    private AIChatConversation conversation() throws DBException {
        AIConfigurationProfile profile = Mockito.mock(AIConfigurationProfile.class);
        AIEngineDescriptor descriptor = Mockito.mock(AIEngineDescriptor.class);
        Mockito.when(profile.getEngineDescriptor()).thenReturn(descriptor);
        Mockito.doReturn(Mockito.mock(AIEngine.class)).when(descriptor).createEngineInstance(profile);
        return new AIChatConversation(UUID.randomUUID(), "Chat", Mockito.mock(AIPromptGenerator.class),
            List.of(), null, 0, profile);
    }

    @NotNull
    private AIFunctionCall functionCall(@NotNull String name, @NotNull AIFunctionType type) {
        AIFunctionDescriptor function = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(function.getType()).thenReturn(type);
        AIFunctionCall call = new AIFunctionCall(name, Map.of());
        call.setFunction(function);
        return call;
    }

    @NotNull
    private static AIFunctionCall call(@NotNull AIFunctionType type) {
        AIFunctionDescriptor descriptor = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(descriptor.supportsConnectionRouting()).thenReturn(true);
        Mockito.when(descriptor.getType()).thenReturn(type);
        Mockito.when(descriptor.getId()).thenReturn("test_function");
        Mockito.when(descriptor.getFullId()).thenReturn("test_function");
        AIFunctionCall call = new AIFunctionCall("test_function", Map.of());
        call.setFunction(descriptor);
        return call;
    }

    @NotNull
    private static CompletableFuture<AIChatRequest> captureFollowUp(@NotNull AIAssistantImpl assistant) throws DBException {
        CompletableFuture<AIChatRequest> followUp = new CompletableFuture<>();
        Mockito.doAnswer(invocation -> {
            followUp.complete(invocation.getArgument(3));
            return CompletableFuture.completedFuture(invocation.getArgument(2));
        }).when(assistant).generateTextStream(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any());
        return followUp;
    }

    private static void processCalls(
        @NotNull AIAssistantImpl assistant,
        @NotNull AIChatResponseConsumer listener,
        @NotNull List<AIFunctionCall> calls
    ) throws Exception {
        final AIChatSession session = Mockito.mock(AIChatSession.class);
        AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
        Mockito.when(conversation.isActive()).thenReturn(true);
        try (var runtime = Mockito.mockStatic(RuntimeUtils.class)) {
            runtime.when(() -> RuntimeUtils.scheduleJob(Mockito.anyString(), Mockito.any())).thenAnswer(invocation -> {
                DBRRunnableWithProgress runnable = invocation.getArgument(1);
                runnable.run(Mockito.mock(DBRProgressMonitor.class));
                return null;
            });
            assistant.processFunctionCalls(session, conversation, listener,
                new AIFunctionContext(new VoidProgressMonitor(), null, Mockito.mock(AIPromptGenerator.class)),
                new AIChatRequest(null, List.of(), null), calls);
        }
    }

}
