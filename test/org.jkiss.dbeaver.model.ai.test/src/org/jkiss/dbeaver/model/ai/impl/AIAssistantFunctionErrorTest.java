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

import org.jkiss.dbeaver.DBException;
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
import org.jkiss.dbeaver.model.ai.registry.AIEngineDescriptor;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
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
    public void failedFunctionIsSentToProviderAsToolResult() throws Exception {
        AIAssistantImpl assistant = Mockito.spy(new AIAssistantImpl(Mockito.mock(DBPWorkspace.class)));
        Mockito.doNothing().when(assistant).checkAiEnablement();
        Mockito.doReturn(false).when(assistant).isLoggingEnabled();
        Mockito.doReturn(Mockito.mock(AIToolboxManager.class)).when(assistant).getToolboxManager();
        AIFunctionDescriptor function = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(function.getType()).thenReturn(AIFunctionType.INFORMATION);
        AIFunctionCall call = new AIFunctionCall("test_function", Map.of());
        call.setFunction(function);
        DBException failure = new DBException("Function failed");
        Mockito.doReturn(new AIFunctionResult(AIFunctionType.INFORMATION, "Function failed", null, failure))
            .when(assistant).callFunction(Mockito.any(), Mockito.eq(call));

        AIChatSession session = Mockito.mock(AIChatSession.class);
        AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
        AIConfigurationProfile profile = Mockito.mock(AIConfigurationProfile.class);
        AIEngineDescriptor descriptor = Mockito.mock(AIEngineDescriptor.class);
        Mockito.when(conversation.getProfile()).thenReturn(profile);
        Mockito.when(conversation.getPromptGenerator()).thenReturn(Mockito.mock(AIPromptGenerator.class));
        Mockito.when(conversation.startConversation()).thenReturn(new CompletableFuture<>());
        Mockito.when(conversation.isActive()).thenReturn(true);
        Mockito.when(profile.getEngineDescriptor()).thenReturn(descriptor);
        Mockito.doReturn(Mockito.mock(AIEngine.class)).when(descriptor).createEngineInstance(profile);
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);
        CompletableFuture<AIChatRequest> followUp = new CompletableFuture<>();
        Mockito.doAnswer(invocation -> {
            followUp.complete(invocation.getArgument(3));
            return new CompletableFuture<>();
        }).when(assistant).generateTextStream(Mockito.any(), Mockito.same(session), Mockito.same(conversation),
            Mockito.argThat(request -> request.confirmation() == null), Mockito.same(listener));

        AIMessage prompt = AIMessage.userMessage("Export data");
        assistant.generateTextStream(new VoidProgressMonitor(), session, conversation,
            new AIChatRequest(null, List.of(prompt), new AIFunctionCallConfirmation(List.of(call))), listener);

        List<AIMessage> messages = followUp.get(5, TimeUnit.SECONDS).messages();
        Assertions.assertEquals(2, messages.size());
        Assertions.assertSame(prompt, messages.getFirst());
        AIMessage result = messages.getLast();
        Assertions.assertEquals(AIMessageType.FUNCTION, result.getRole());
        Assertions.assertSame(call, result.getFunctionCall());
        Assertions.assertSame(failure, result.getError());
        Assertions.assertEquals("Function failed", result.getContent());
        Mockito.verify(listener).processFunctionCall(result);
        Mockito.verify(listener, Mockito.never()).error(Mockito.any());
        Mockito.verify(listener, Mockito.never()).complete(Mockito.anyList(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void failedFollowUpRequestFinishesConversation() throws Exception {
        AIAssistantImpl assistant = Mockito.spy(new AIAssistantImpl(Mockito.mock(DBPWorkspace.class)));
        Mockito.doReturn(Mockito.mock(AIToolboxManager.class)).when(assistant).getToolboxManager();
        AIFunctionDescriptor function = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(function.getType()).thenReturn(AIFunctionType.INFORMATION);
        AIFunctionCall call = new AIFunctionCall("test_function", Map.of());
        call.setFunction(function);
        Mockito.doReturn(new AIFunctionResult(AIFunctionType.INFORMATION, "Function succeeded"))
            .when(assistant).callFunction(Mockito.any(), Mockito.eq(call));
        DBException failure = new DBException("Authentication expired");
        Mockito.doThrow(failure).when(assistant).generateTextStream(Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.any(), Mockito.any());

        AIChatSession session = Mockito.mock(AIChatSession.class);
        AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
        Mockito.when(conversation.isActive()).thenReturn(true);
        AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);
        CompletableFuture<Void> finished = new CompletableFuture<>();
        Mockito.doAnswer(invocation -> {
            finished.complete(null);
            return null;
        }).when(listener).complete(Mockito.anyList(), Mockito.eq(true), Mockito.eq(false));

        Method processFunctionCalls = AIAssistantImpl.class.getDeclaredMethod("processFunctionCalls",
            AIChatSession.class, AIChatConversation.class, AIChatResponseConsumer.class,
            AIFunctionContext.class, AIChatRequest.class, List.class);
        processFunctionCalls.setAccessible(true);
        processFunctionCalls.invoke(assistant, session, conversation, listener,
            new AIFunctionContext(new VoidProgressMonitor(), null, Mockito.mock(AIPromptGenerator.class)),
            new AIChatRequest(null, List.of(), null), List.of(call));

        finished.get(5, TimeUnit.SECONDS);
        Mockito.verify(listener).error(failure);
    }
}
