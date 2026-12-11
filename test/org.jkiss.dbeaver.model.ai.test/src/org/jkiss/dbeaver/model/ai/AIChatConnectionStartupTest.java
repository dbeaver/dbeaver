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
import org.jkiss.dbeaver.model.ai.functions.ListConnectionsFunction;
import org.jkiss.dbeaver.model.ai.qm.AIChatStorage;
import org.jkiss.dbeaver.model.ai.qm.QMAIChatHistoryMapper;
import org.jkiss.dbeaver.model.ai.qm.QMAIContext;
import org.jkiss.dbeaver.model.ai.quota.QuotaStatus;
import org.jkiss.dbeaver.model.ai.quota.UserTokenQuotaService;
import org.jkiss.dbeaver.model.ai.registry.AIEngineDescriptor;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

public class AIChatConnectionStartupTest extends DBeaverUnitTest {
    private final DBPProject project = Mockito.mock(DBPProject.class);
    private final DBPDataSourceRegistry registry = Mockito.mock(DBPDataSourceRegistry.class);
    private final Map<String, DBPDataSourceContainer> containers = new HashMap<>();
    private final Map<String, AtomicBoolean> connected = new HashMap<>();
    private final Map<String, Boolean> consent = new HashMap<>();
    private final DBRProgressMonitor progress = Mockito.mock(DBRProgressMonitor.class);
    private final AIChatResponseConsumer listener = Mockito.mock(AIChatResponseConsumer.class);
    private MockedConstruction<AIContextSettingsDataSource> settings;
    private MockedStatic<DBWorkbench> workbench;
    private DBPDataSourceContainer primary;
    private DBPDataSourceContainer additional;
    private DBPDataSourceContainer another;
    private AIChatConversation conversation;
    private AIChatSession session;
    private AIAssistant assistant;
    private final DBPWorkspace workspace = Mockito.mock(DBPWorkspace.class);
    private final AIChatContextProvider provider = Mockito.mock(AIChatContextProvider.class);

    @BeforeEach
    public void setUp() throws DBException {
        Mockito.when(workspace.getActiveProject()).thenReturn(project);
        Mockito.when(project.getId()).thenReturn("project");
        Mockito.when(project.getDataSourceRegistry()).thenReturn(registry);
        Mockito.when(registry.getDataSource(Mockito.anyString())).thenAnswer(invocation -> containers.get(invocation.getArgument(0)));
        Mockito.doReturn(List.of(project)).when(workspace).getVisibleProjects();
        Mockito.when(project.isOpen()).thenReturn(true);
        Mockito.when(registry.getDataSources()).thenAnswer(invocation -> List.copyOf(containers.values()));
        Mockito.when(workspace.getProjectById("project")).thenReturn(project);
        primary = container("primary");
        additional = container("additional");
        another = container("another");
        AIPromptGenerator prompt = Mockito.mock(AIPromptGenerator.class);
        Mockito.when(prompt.configureDatabaseContext(Mockito.any())).thenAnswer(invocation -> invocation.getArgument(0));
        AIConfigurationProfile profile = Mockito.mock(AIConfigurationProfile.class);
        Mockito.when(profile.getEngineId()).thenReturn("engine");
        conversation = new AIChatConversation(UUID.randomUUID(), "Chat", prompt, List.of(), primary, 0, profile);
        conversation.addDataSource(additional);
        conversation.addDataSource(another);
        UserTokenQuotaService quota = Mockito.mock(UserTokenQuotaService.class);
        Mockito.when(quota.getUserQuotaStatus("session", "engine")).thenReturn(QuotaStatus.EMPTY);
        Mockito.when(provider.getExecutionContext(Mockito.any())).thenAnswer(ignored -> Mockito.mock(DBCExecutionContext.class));
        session = Mockito.spy(new AIChatSession(workspace, provider,
            Mockito.mock(AIChatStorage.class), monitor -> "session", quota));
        assistant = Mockito.mock(AIAssistant.class);
        Mockito.doReturn(assistant).when(session).getAssistant();
        settings = Mockito.mockConstruction(AIContextSettingsDataSource.class, (mock, construction) -> {
            DBPDataSourceContainer container = (DBPDataSourceContainer) construction.arguments().getFirst();
            Mockito.when(mock.getDataSourceContainer()).thenReturn(container);
            Mockito.when(mock.getScope()).thenReturn(AIDatabaseScope.CURRENT_DATASOURCE);
            Mockito.when(mock.isMetaTransferConfirmed()).thenAnswer(invocation -> consent.get(container.getId()));
        });
        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        Mockito.when(platform.getWorkspace()).thenReturn(workspace);
        Mockito.when(platform.getPreferenceStore()).thenReturn(Mockito.mock(DBPPreferenceStore.class));
        workbench = Mockito.mockStatic(DBWorkbench.class);
        workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
    }

    @AfterEach
    public void tearDown() {
        workbench.close();
        settings.close();
    }

    @Test
    public void connectsAllAdditionalDatabases() throws DBException {
        session.connectAdditionalDataSources(progress, conversation, listener);
        Assertions.assertTrue(additional.isConnected());
        Assertions.assertTrue(another.isConnected());
        Mockito.verify(additional).connect(progress, true, true);
        Mockito.verify(another).connect(progress, true, true);
        Mockito.verify(primary, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Mockito.verifyNoInteractions(listener);
    }

    @Test
    public void reusesAlreadyOpenConnections() throws DBException {
        connected.get("additional").set(true);
        session.connectAdditionalDataSources(progress, conversation, listener);
        Mockito.verify(additional, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Mockito.verify(another).connect(progress, true, true);
    }

    @Test
    public void failedConnectionDoesNotPreventOtherConnections() throws DBException {
        Mockito.doReturn(false).when(additional).connect(progress, true, true);
        Mockito.when(additional.getConnectionError()).thenReturn("Server unavailable");
        session.connectAdditionalDataSources(progress, conversation, listener);
        Assertions.assertFalse(additional.isConnected());
        Assertions.assertTrue(another.isConnected());
        Mockito.verify(listener).warning(Mockito.argThat(message ->
            message.contains("additional") && message.contains("Server unavailable")));
        Mockito.verify(listener, Mockito.never()).error(Mockito.any());
        Mockito.verify(listener, Mockito.never()).complete(Mockito.anyList(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void skipsConnectionsWithoutMetadataConsent() throws DBException {
        consent.put("additional", false);
        session.connectAdditionalDataSources(progress, conversation, listener);
        Mockito.verify(additional, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Mockito.verify(another).connect(progress, true, true);
        Mockito.verifyNoInteractions(listener);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    public void snapshotWithoutToolsAsksForPrimaryMetadataConsent(boolean engineSupportsFunctions) throws DBException {
        configureFunctions(engineSupportsFunctions, false);
        consent.put("primary", false);
        Mockito.when(provider.confirmMetaTransfer(Mockito.any())).thenReturn(true);
        Assertions.assertSame(conversation, processAndCheckConnections(true));
        Mockito.verify(provider).confirmMetaTransfer(Mockito.argThat(settings -> settings.getDataSourceContainer() == primary));
    }

    @Test
    public void decliningSnapshotConsentStopsSubmissionWithoutOpeningConnections() throws DBException {
        consent.put("primary", false);
        session.processAICompletion(progress, conversation, listener, new AIContextSettingsDataSource(primary), null).join();
        Mockito.verify(listener).complete(List.of(), true, false);
        Mockito.verify(assistant, Mockito.never()).generateTextStream(Mockito.any(), Mockito.any(), Mockito.any(),
            Mockito.any(), Mockito.any());
        Assertions.assertFalse(primary.isConnected());
        Assertions.assertFalse(additional.isConnected());
    }

    @Test
    public void conversationOverrideCannotRestoreRevokedConsent() throws DBException {
        AIContextSettingsChatConversation override = Mockito.mock(AIContextSettingsChatConversation.class);
        Mockito.when(override.isMetaTransferConfirmed()).thenReturn(true);
        conversation.setCustomSettings(additional, override);
        consent.put("additional", false);
        session.connectAdditionalDataSources(progress, conversation, listener);
        Mockito.verify(additional, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Assertions.assertTrue(another.isConnected());
    }

    @Test
    public void deletedConnectionIsNotOpened() throws DBException {
        containers.remove("additional");
        session.connectAdditionalDataSources(progress, conversation, listener);
        Mockito.verify(additional, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Mockito.verify(listener).warning(Mockito.argThat(message -> message.contains("no longer available")));
        Assertions.assertTrue(another.isConnected());
    }

    @Test
    public void cancelledRequestDoesNotOpenConnections() throws DBException {
        Mockito.when(progress.isCanceled()).thenReturn(true);
        session.connectAdditionalDataSources(progress, conversation, listener);
        Mockito.verify(additional, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Mockito.verify(another, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void allConnectionsAreReadyBeforeTheFirstModelRequest() throws DBException {
        Assertions.assertSame(conversation, processAndCheckConnections(true));
    }

    @Test
    public void firstModelRequestContinuesWhenOneAdditionalDatabaseFails() throws DBException {
        Mockito.doReturn(false).when(additional).connect(progress, true, true);
        Assertions.assertSame(conversation, processAndCheckConnections(false));
        Mockito.verify(listener).warning(Mockito.anyString());
        Mockito.verify(listener, Mockito.never()).error(Mockito.any());
    }

    @Test
    public void listsCurrentProjectConnectionsWithoutOpeningThemOrAskingForConsent() throws DBException {
        AIChatConversation all = projectConversation();
        AIFunctionContext context = session.createFunctionContext(progress, all, null);
        var list = new ListConnectionsFunction();
        var descriptor = Mockito.mock(AIFunctionDescriptor.class);
        Assertions.assertEquals(AIFunctionVerifier.FunctionState.APPLICABLE, list.getFunctionState(context, descriptor));
        Assertions.assertEquals(AIFunctionVerifier.FunctionState.NOT_APPLICABLE,
            list.getFunctionState(session.createFunctionContext(progress, conversation, null), descriptor));
        consent.put("additional", false);
        Mockito.when(another.isTemporary()).thenReturn(true);
        String result = list.callFunction(context, Map.of()).getValue().toString();
        Assertions.assertTrue(result.contains("additional"));
        Assertions.assertFalse(result.contains("another"));
        containers.remove("additional");
        Assertions.assertFalse(list.callFunction(context, Map.of()).getValue().toString().contains("additional"));
        Assertions.assertThrows(DBException.class, () -> context.withConnection("additional"));
        Assertions.assertThrows(DBException.class, () -> context.withConnection(null));
        Mockito.doReturn(List.of()).when(workspace).getVisibleProjects();
        Assertions.assertEquals("[]", list.callFunction(context, Map.of()).getValue());
        Assertions.assertThrows(DBException.class, () -> context.withConnection("primary"));
        Mockito.verifyNoInteractions(provider);
        Mockito.verify(primary, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void catalogSkipsLockedProjectsAndAppliesTheCallerFilter() {
        var locked = Mockito.mock(DBPProject.class);
        Mockito.when(locked.isOpen()).thenReturn(true);
        Mockito.when(locked.isPasswordProtected()).thenReturn(true);
        Mockito.doReturn(List.of(locked, project)).when(workspace).getVisibleProjects();

        var connections = AIConnectionCatalog.getVisibleConnections(workspace, null, connection -> connection == additional);

        Assertions.assertEquals(List.of(additional), connections);
        Mockito.verify(locked, Mockito.never()).getDataSourceRegistry();
    }

    @Test
    public void allConnectionsFollowsTheActiveProjectInAnExistingConversation() throws DBException {
        DBPProject ce = Mockito.mock(DBPProject.class);
        DBPDataSourceRegistry ceRegistry = Mockito.mock(DBPDataSourceRegistry.class);
        Mockito.when(ce.getId()).thenReturn("CE");
        Mockito.when(ce.isOpen()).thenReturn(true);
        Mockito.when(ce.getDataSourceRegistry()).thenReturn(ceRegistry);
        Mockito.when(workspace.getProjectById("CE")).thenReturn(ce);
        Mockito.doReturn(List.of(project, ce)).when(workspace).getVisibleProjects();

        DBPDataSourceContainer ceConnection = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(ceConnection.getProject()).thenReturn(ce);
        Mockito.when(ceConnection.getId()).thenReturn("additional");
        Mockito.when(ceConnection.getName()).thenReturn("CE database");
        Mockito.when(ceConnection.isConnected()).thenReturn(true);
        Mockito.doReturn(List.of(ceConnection)).when(ceRegistry).getDataSources();
        Mockito.when(ceRegistry.getDataSource("additional")).thenReturn(ceConnection);

        AIChatConversation all = projectConversation();
        all.setAllConnectionsProjectId("CE");
        AIFunctionContext context = session.createFunctionContext(progress, all, null);
        ListConnectionsFunction list = new ListConnectionsFunction();
        Mockito.when(workspace.getActiveProject()).thenReturn(ce);
        Assertions.assertTrue(list.callFunction(context, Map.of()).getValue().toString().contains("CE database"));
        Assertions.assertSame(ceConnection, context.withConnection("additional").getContext().getDataSource().getDataSourceContainer());

        Mockito.when(workspace.getActiveProject()).thenReturn(project);
        container("new-postgres");
        String result = list.callFunction(context, Map.of()).getValue().toString();
        Assertions.assertTrue(result.contains("new-postgres"));
        Assertions.assertFalse(result.contains("CE database"));
        Assertions.assertSame(additional, context.withConnection("additional").getContext().getDataSource().getDataSourceContainer());

        Mockito.when(workspace.getActiveProject()).thenReturn(null);
        Assertions.assertEquals("[]", list.callFunction(context, Map.of()).getValue());
        Assertions.assertThrows(DBException.class, () -> context.withConnection("additional"));
    }

    @Test
    public void firstToolUseAsksForItsConnectionAndReusesPersistedConsent() throws DBException {
        AIChatConversation all = projectConversation();
        AIFunctionContext context = session.createFunctionContext(progress, all, null);
        consent.put("additional", false);
        Assertions.assertThrows(DBException.class, () -> context.inspectConnection("additional"));
        Mockito.verifyNoInteractions(provider);
        Mockito.when(provider.confirmMetaTransfer(Mockito.any())).thenAnswer(invocation -> {
            AIContextSettings requested = invocation.getArgument(0);
            Assertions.assertSame(additional, requested.getDataSourceContainer());
            Assertions.assertFalse(additional.isConnected());
            consent.put("additional", true);
            return true;
        });
        Assertions.assertSame(additional, context.withConnection("additional").getContext().getDataSource().getDataSourceContainer());
        session.createFunctionContext(progress, all, null).withConnection("additional");
        Mockito.verify(provider).confirmMetaTransfer(Mockito.any());
        Mockito.verify(another, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void sendingAPromptDoesNotAskForPendingConnectionConsent() throws DBException {
        configureFunctions(true, true);
        consent.put("primary", false);
        consent.put("additional", false);
        Mockito.when(primary.isTemporary()).thenReturn(true);
        Mockito.when(assistant.generateTextStream(Mockito.same(progress), Mockito.same(session), Mockito.same(conversation),
            Mockito.any(), Mockito.same(listener))).thenAnswer(invocation -> {
                AIChatRequest request = invocation.getArgument(3);
                Assertions.assertNull(request.context());
                return CompletableFuture.completedFuture(conversation);
            });
        session.processAICompletion(progress, conversation, listener, new AIContextSettingsDataSource(primary), null).join();
        Mockito.verify(provider, Mockito.never()).confirmMetaTransfer(Mockito.any());
        Mockito.verify(primary, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
        Mockito.verify(additional, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void declinedPrimaryToolUseLeavesDatabaseDisconnected() throws DBException {
        consent.put("primary", false);
        var context = session.createFunctionContext(progress, conversation, null);
        Assertions.assertThrows(DBException.class, () -> context.withConnection(null));
        Mockito.verify(provider).confirmMetaTransfer(Mockito.any());
        Mockito.verifyNoMoreInteractions(provider);
        Mockito.verify(primary, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    @Test
    public void projectModeRoundTripsWithoutSavingEnumeratedConnections() {
        AIChatConversation all = projectConversation();
        var history = QMAIChatHistoryMapper.toQMAIChatHistory(all, null, null);
        var restored = new QMAIContext(history.getContext().getContextJson(), Set.of());
        Assertions.assertEquals("project", restored.getAllConnectionsProjectId());
        Assertions.assertTrue(restored.getAdditionalDataSources().isEmpty());
        Assertions.assertNull(new QMAIContext("{}", Set.of()).getAllConnectionsProjectId());
        Assertions.assertEquals("project", all.createEmptyCopy("Copy").getAllConnectionsProjectId());
        AIChatConversation reopened = QMAIChatHistoryMapper.toAIChatConversation(assistant, history, null);
        Assertions.assertEquals("project", reopened.getAllConnectionsProjectId());
        Assertions.assertNull(reopened.getDataSource());
    }

    private void configureFunctions(boolean engineSupportsFunctions, boolean functionsEnabled) throws DBException {
        AIConfigurationProfile profile = conversation.getProfile();
        var descriptor = Mockito.mock(AIEngineDescriptor.class);
        var toolbox = Mockito.mock(AIToolboxManager.class);
        Mockito.when(assistant.isFunctionSupported(profile)).thenReturn(engineSupportsFunctions);
        Mockito.when(profile.getEngineDescriptor()).thenReturn(descriptor);
        Mockito.when(descriptor.isSupportsFunctions()).thenReturn(engineSupportsFunctions);
        Mockito.when(assistant.getToolboxManager()).thenReturn(toolbox);
        var functionSettings = Mockito.mock(AIFunctionSettings.class);
        Mockito.when(functionSettings.isFunctionsEnabled()).thenReturn(functionsEnabled);
        Mockito.when(toolbox.getFunctionSettings()).thenReturn(functionSettings);
    }

    @NotNull
    private AIChatConversation projectConversation() {
        AIChatConversation all = new AIChatConversation(UUID.randomUUID(), "Project", conversation.getPromptGenerator(),
            List.of(), null, 0, null);
        all.setAllConnectionsProjectId("project");
        return all;
    }

    @NotNull
    private AIChatConversation processAndCheckConnections(boolean additionalAvailable) throws DBException {
        Mockito.when(primary.isTemporary()).thenReturn(true);
        Mockito.when(assistant.generateTextStream(Mockito.same(progress), Mockito.same(session), Mockito.same(conversation),
            Mockito.any(), Mockito.same(listener))).thenAnswer(invocation -> {
                Assertions.assertTrue(primary.isConnected());
                Assertions.assertEquals(additionalAvailable, additional.isConnected());
                Assertions.assertTrue(another.isConnected());
                AIChatRequest request = invocation.getArgument(3);
                Assertions.assertSame(primary, request.context().getDataSource().getDataSourceContainer());
                return CompletableFuture.completedFuture(conversation);
            });
        var result = session.processAICompletion(progress, conversation, listener, new AIContextSettingsDataSource(primary), null).join();
        Mockito.verify(assistant).generateTextStream(Mockito.same(progress), Mockito.same(session), Mockito.same(conversation),
            Mockito.any(), Mockito.same(listener));
        return result;
    }

    @NotNull
    private DBPDataSourceContainer container(@NotNull String id) throws DBException {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        containers.put(id, container);
        AtomicBoolean state = new AtomicBoolean();
        connected.put(id, state);
        consent.put(id, true);
        Mockito.when(container.getId()).thenReturn(id);
        Mockito.when(container.getName()).thenReturn(id);
        Mockito.when(container.getProject()).thenReturn(project);
        Mockito.when(container.isConnected()).thenAnswer(invocation -> state.get());
        Mockito.when(container.connect(Mockito.any(), Mockito.eq(true), Mockito.eq(true))).thenAnswer(invocation -> {
            state.set(true);
            return true;
        });
        return container;
    }
}
