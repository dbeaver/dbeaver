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

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.internal.AIChatMessages;
import org.jkiss.dbeaver.model.ai.qm.*;
import org.jkiss.dbeaver.model.ai.quota.QuotaStatus;
import org.jkiss.dbeaver.model.ai.quota.UserTokenQuotaService;
import org.jkiss.dbeaver.model.ai.registry.AIAssistantRegistry;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.qm.QMUnavailableException;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.lang.reflect.InvocationTargetException;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.zip.CRC32;

/**
 * Chat supports conversation and ability to submit new messages into conversations.
 */
public class AIChatSession {
    private static final Log log = Log.getLog(AIChatSession.class);
    private static final String DECLINED_FUNCTION_CALL_MESSAGE = "The user declined this tool call.";
    private static final DateTimeFormatter USER_DATE_TIME_FORMATTER = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
        .withZone(ZoneId.systemDefault());

    private final Map<UUID, Long> conversationToContextChecksum = new WeakHashMap<>();
    private final List<AIChatListener> listeners = new ArrayList<>();
    private final DBPWorkspace workspace;
    private final AIChatContextProvider contextProvider;
    private final BooleanSupplier canUseInMemoryChatStorage;
    private final Object initializationLock = new Object();
    private final Object conversationsLock = new Object();
    private volatile Map<UUID, AIChatConversation> conversations = new LinkedHashMap<>();
    private volatile ChatBackend backend;
    private volatile boolean busy;
    private AIAssistant assistant;
    private volatile boolean initialized = false;
    private volatile boolean isClosed = false;

    public AIChatSession(
        @NotNull DBPWorkspace workspace,
        @NotNull AIChatContextProvider contextProvider,
        @NotNull AIChatStorage storage,
        @NotNull SessionIdProvider sessionIdProvider,
        @NotNull UserTokenQuotaService quotaService
    ) {
        this(workspace, contextProvider, storage, sessionIdProvider, quotaService, () -> false);
    }

    public AIChatSession(
        @NotNull DBPWorkspace workspace,
        @NotNull AIChatContextProvider contextProvider,
        @NotNull AIChatStorage storage,
        @NotNull SessionIdProvider sessionIdProvider,
        @NotNull UserTokenQuotaService quotaService,
        @NotNull BooleanSupplier canUseInMemoryChatStorage
    ) {
        this.workspace = workspace;
        this.contextProvider = contextProvider;
        this.backend = new ChatBackend(storage, sessionIdProvider, quotaService);
        this.canUseInMemoryChatStorage = canUseInMemoryChatStorage;
        this.addListener(new ChatSessionListener());
    }

    public boolean isClosed() {
        return isClosed;
    }

    public void closeSession() {
        isClosed = true;
    }

    private void saveConversation(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation
    ) throws DBException {
        if (conversation.isTemporary()) {
            return;
        }

        loadConversationImages(monitor, conversation);
        AIContextSettings contextSettings = getConversationSettings(conversation);
        // database metadata is captured when preparing an AI request
        ChatBackend currentBackend = backend;
        String sessionId = currentBackend.sessionIdProvider().getSessionId(monitor);
        saveConversation(currentBackend.storage(), sessionId, conversation, contextSettings, null);
    }

    private void saveConversation(
        @NotNull AIChatStorage storage,
        @NotNull String sessionId,
        @NotNull AIChatConversation conversation,
        @Nullable AIContextSettings settings,
        @Nullable AIDatabaseContext context
    ) throws DBException {
        // serialize the history snapshot and storage write with other saves of this conversation
        synchronized (conversation.getPersistenceLock()) {
            if (conversation.isRemoved()) {
                return;
            }
            storage.saveConversation(sessionId, QMAIChatHistoryMapper.toQMAIChatHistory(conversation, settings, context));
        }
    }

    private void saveConnectionChange(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @NotNull AIChatConversation.ConnectionsState snapshot
    ) throws DBException {
        boolean saved = false;
        try {
            saveConversation(monitor, conversation);
            saved = true;
        } finally {
            if (!saved) {
                conversation.restoreConnections(snapshot);
            }
        }
    }

    @NotNull
    public AIChatStorage getStorage() {
        return backend.storage();
    }

    public boolean canUseNotebook(@NotNull AIChatConversation conversation) {
        return !conversation.isTemporary() && !conversation.isRemoved() && !conversation.getMessages().isEmpty()
            && getStorage().supportsConversationNotebooks();
    }

    @Nullable
    public String readNotebook(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation
    ) throws DBException {
        ChatBackend currentBackend = backend;
        String sessionId = currentBackend.sessionIdProvider().getSessionId(monitor);
        synchronized (conversation.getPersistenceLock()) {
            checkNotebookAccess(conversation);
            return currentBackend.storage().readConversationNotebook(sessionId, conversation.getId().toString()).content();
        }
    }

    public void saveNotebook(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @NotNull String content
    ) throws DBException {
        validateNotebook(content);
        ChatBackend currentBackend = backend;
        String sessionId = currentBackend.sessionIdProvider().getSessionId(monitor);
        synchronized (conversation.getPersistenceLock()) {
            checkNotebookAccess(conversation);
            currentBackend.storage().saveConversationNotebook(
                sessionId, conversation.getId().toString(), new AIChatStorage.ConversationNotebook(content));
        }
    }

    private void checkNotebookAccess(@NotNull AIChatConversation conversation) throws DBException {
        if (getConversation(conversation.getId()) != conversation || !canUseNotebook(conversation)) {
            throw new DBException("Conversation notebook is unavailable");
        }
    }

    private static void validateNotebook(@NotNull String content) throws DBException {
        try {
            JsonObject notebook = JSONUtils.GSON.fromJson(content, JsonObject.class);
            if (notebook == null || !notebook.has("nbformat") || !"4".equals(notebook.get("nbformat").toString())
                || !notebook.has("metadata") || !notebook.get("metadata").isJsonObject()
                || !notebook.has("cells") || !notebook.get("cells").isJsonArray()) {
                throw new DBException("Expected a Jupyter v4 notebook");
            }
        } catch (JsonParseException e) {
            throw new DBException("Invalid notebook JSON", e);
        }
    }

    @Nullable
    public AIDatabaseContext createDatabaseContext(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation
    ) throws DBException {
        AIContextSettings contextSettings = getConversationSettings(conversation);
        AIDatabaseContext databaseContext = null;
        if (contextSettings != null) {
            databaseContext = createDatabaseContext(monitor, conversation.getPromptGenerator(), contextSettings);
        }
        return databaseContext;
    }

    @Nullable
    private AIDatabaseContext createDatabaseContext(
        @NotNull DBRProgressMonitor monitor,
        @Nullable AIPromptGenerator promptGenerator,
        @NotNull AIContextSettings settings
    ) throws DBException {
        DBPDataSourceContainer container = settings.getDataSourceContainer();
        if (container == null) {
            return null;
        }
        connectDataSource(monitor, container);
        DBCExecutionContext executionContext = contextProvider.getExecutionContext(container);
        DBSLogicalDataSource lgDataSource = DBSLogicalDataSource.createLogicalDataSource(container, executionContext);

        updateScopeSettingsIfNeeded(settings, container);
        assert settings.getScope() != null;
        AIDatabaseContext.Builder builder = new AIDatabaseContext.Builder(lgDataSource).setScope(settings.getScope());
        if (executionContext != null) {
            builder.setExecutionContext(executionContext);
        }
        if (settings.getScope() == AIDatabaseScope.CUSTOM) {
            DBPDataSource dataSource = container.getDataSource();
            if (dataSource != null) {
                String[] customObjectIds = settings.getCustomObjectIds();
                if (!ArrayUtils.isEmpty(customObjectIds)) {
                    Set<String> idSet = new LinkedHashSet<>();
                    Collections.addAll(idSet, customObjectIds); // Duplicates are allowed - we cannot use Set.of here
                    builder.setCustomEntities(AITextUtils.loadCustomEntities(monitor, dataSource, idSet));
                }
            }
        }
        return (promptGenerator == null ? builder : promptGenerator.configureDatabaseContext(builder)).build();
    }

    @NotNull
    public AIFunctionContext createFunctionContext(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @Nullable AIDatabaseContext primaryContext
    ) {
        Map<DBPDataSourceContainer, AIDatabaseContext> contexts = new IdentityHashMap<>();
        AIFunctionContext.ConnectionContextResolver resolver = (connectionId, allowPrompt) -> {
            DBPDataSourceContainer container;
            if (conversation.getAllConnectionsProjectId() != null) {
                container = AIConnectionCatalog.getActiveProjectConnections(workspace).stream()
                    .filter(source -> source.getId().equals(connectionId)).findFirst()
                    .orElseThrow(() -> new DBException("Select a connectionId returned by listConnections"));
            } else {
                container = conversation.getDataSource(connectionId);
            }
            if (container == null) {
                return null;
            }
            checkDataSourceAvailable(container);
            boolean primary = container == conversation.getDataSource();
            if (primary && primaryContext != null && primaryContext.getDataSource().getDataSourceContainer() != container) {
                throw new DBException("Primary connection context is not available");
            }
            AIContextSettingsDataSource permissions = new AIContextSettingsDataSource(container);
            if (!permissions.isMetaTransferConfirmed() && (!allowPrompt || !contextProvider.confirmMetaTransfer(permissions))) {
                throw new DBException("AI metadata access is not confirmed for connection '" + container.getName() + "'");
            }
            if (primary && primaryContext != null) {
                return primaryContext;
            }
            AIContextSettings settings = getConversationSettings(conversation, container);
            AIDatabaseContext existingContext = contexts.get(container);
            if (existingContext == null) {
                // primary prompt configuration must not override another connection's context or scope
                existingContext = createDatabaseContext(monitor, primary ? conversation.getPromptGenerator() : null, settings);
                if (existingContext != null) {
                    contexts.put(container, existingContext);
                }
            }
            return existingContext;
        };
        return new AIFunctionContext(monitor, primaryContext, conversation.getPromptGenerator(), conversation, resolver,
            container -> new AIContextSettingsDataSource(container).isMetaTransferConfirmed());
    }

    void connectAdditionalDataSources(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @NotNull AIChatResponseConsumer listener
    ) {
        for (DBPDataSourceContainer container : conversation.getDataSources()) {
            if (container == conversation.getDataSource()) {
                continue;
            }
            if (monitor.isCanceled() || conversation.getState() == AIChatConversation.State.CANCELED || isClosed()) {
                return;
            }
            try {
                checkDataSourceAvailable(container);
                if (!new AIContextSettingsDataSource(container).isMetaTransferConfirmed()) {
                    continue;
                }
                connectDataSource(monitor, container);
            } catch (DBException exception) {
                log.debug("Cannot connect an additional AI chat data source", exception);
                listener.warning(NLS.bind(AIChatMessages.ai_chat_connection_failed, container.getName(), exception.getMessage()));
            }
        }
    }

    private void checkDataSourceAvailable(@NotNull DBPDataSourceContainer container) throws DBException {
        if (workspace.getProjectById(container.getProject().getId()) != container.getProject()
            || !container.isTemporary() && container.getProject().getDataSourceRegistry().getDataSource(container.getId()) != container) {
            throw new DBException("Connection '" + container.getId() + "' is no longer available");
        }
    }

    public void addDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @NotNull DBPDataSourceContainer dataSource
    ) throws DBException {
        synchronized (conversation.getPersistenceLock()) {
            AIChatConversation.ConnectionsState snapshot = conversation.snapshotConnections(dataSource.getId());
            if (!conversation.addDataSource(dataSource)) {
                return;
            }
            saveConnectionChange(monitor, conversation, snapshot);
        }
        notifyListeners(AIChatListener::conversationConnectionsChanged, conversation);
    }

    public void removeDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @NotNull String connectionId
    ) throws DBException {
        synchronized (conversation.getPersistenceLock()) {
            AIChatConversation.ConnectionsState snapshot = conversation.snapshotConnections(connectionId);
            if (!conversation.removeDataSource(connectionId)) {
                return;
            }
            saveConnectionChange(monitor, conversation, snapshot);
        }
        notifyListeners(AIChatListener::conversationConnectionsChanged, conversation);
    }

    @Nullable
    public AIContextSettings getConversationSettings(@NotNull AIChatConversation conversation) {
        DBPDataSourceContainer dataSource = conversation.getDataSource();
        if (dataSource == null) {
            return null;
        }
        AIContextSettingsDataSource dataSourceSettings = new AIContextSettingsDataSource(dataSource);
        AIContextSettingsChatConversation customSettings = conversation.getCustomSettings();
        if (!AISettingsPolicy.isLocked() && customSettings != null
            && (customSettings.isConversationScoped() || !dataSourceSettings.equalsSettings(customSettings))) {
            return customSettings;
        }
        return dataSourceSettings;
    }

    @NotNull
    public AIContextSettings getConversationSettings(
        @NotNull AIChatConversation conversation,
        @NotNull DBPDataSourceContainer container
    ) {
        if (container == conversation.getDataSource()) {
            return Objects.requireNonNull(getConversationSettings(conversation));
        }
        AIContextSettingsChatConversation settings = AISettingsPolicy.isLocked() ? null : conversation.getCustomSettings(container);
        return settings == null ? new AIContextSettingsDataSource(container) : settings;
    }

    public void init() throws DBException {
        if (initialized) {
            return;
        }

        RuntimeUtils.runTask(
            monitor -> {
                try {
                    init(monitor);
                } catch (Exception e) {
                    throw new InvocationTargetException(e);
                }
            }, "Initialize AI chat session", 10000
        );
    }

    public void init(@NotNull DBRProgressMonitor monitor) throws DBException {
        synchronized (initializationLock) {
            if (initialized) {
                return;
            }
            Map<UUID, AIChatConversation> loadedConversations = new LinkedHashMap<>();
            List<QMAIConversationHistory> conversationsHistory = loadConversationSummaries(monitor);
            for (QMAIConversationHistory history : conversationsHistory) {
                DBPDataSourceContainer dataSourceContainer = getContainer(history.getDataSource());
                AIChatConversation conversation = QMAIChatHistoryMapper.toAIChatConversation(
                    getAssistant(),
                    history,
                    dataSourceContainer
                );
                for (QMAIDataSource additionalDataSource : history.getContext().getAdditionalDataSources()) {
                    DBPDataSourceContainer additionalContainer = getContainer(additionalDataSource);
                    if (additionalContainer != null && dataSourceContainer != null) {
                        try {
                            conversation.addDataSource(additionalContainer);
                        } catch (DBException exception) {
                            log.warn("Cannot restore additional conversation connection", exception);
                        }
                    }
                }
                String contextJson = history.getContext().getContextJson();
                if (contextJson != null && conversation.getAllConnectionsProjectId() == null) {
                    AIContextSettingsChatConversation convSettings = new AIContextSettingsChatConversation(this, conversation);
                    convSettings.loadSettingsFromString(contextJson);
                    convSettings.loadDataSourceDefaults();
                    conversation.setCustomSettings(convSettings);
                }
                for (var entry : history.getContext().getConnectionSettings().entrySet()) {
                    DBPDataSourceContainer additionalContainer = conversation.getDataSources().stream()
                        .filter(source -> source != dataSourceContainer && source.getId().equals(entry.getKey()))
                        .findFirst().orElse(null);
                    if (additionalContainer != null) {
                        AIContextSettingsChatConversation settings = new AIContextSettingsChatConversation(
                            this, conversation, additionalContainer);
                        settings.loadSettingsFromMap(entry.getValue());
                        settings.loadDataSourceDefaults();
                        conversation.setCustomSettings(additionalContainer, settings);
                    }
                }
                loadedConversations.put(conversation.getId(), conversation);
            }
            synchronized (conversationsLock) {
                // retain conversations added after the legacy initialization wait times out
                loadedConversations.putAll(conversations);
                conversations = loadedConversations;
                initialized = true;
            }
        }
    }

    @NotNull
    private List<QMAIConversationHistory> loadConversationSummaries(@NotNull DBRProgressMonitor monitor) throws DBException {
        ChatBackend currentBackend = backend;
        try {
            return currentBackend.storage().findConversationSummaries(currentBackend.sessionIdProvider().getSessionId(monitor));
        } catch (DBException e) {
            if (monitor.isCanceled() || CommonUtils.getCauseOfType(e, QMUnavailableException.class) == null
                || !canUseInMemoryChatStorage.getAsBoolean()) {
                throw e;
            }
            AIChatStorage fallbackStorage = new QMAIChatStorageInMemory();
            String fallbackSessionId = UUID.randomUUID().toString();
            backend = new ChatBackend(
                fallbackStorage, ignored -> fallbackSessionId, new UserTokenQuotaService(Clock.systemUTC(), fallbackStorage)
            );
            return List.of();
        }
    }

    public void loadConversationImages(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation
    ) throws DBException {
        // prompt submission can hold the conversation monitor while waiting for a save job
        synchronized (conversation.getPersistenceLock()) {
            if (conversation.areImagesLoaded()) {
                return;
            }
            try {
                ChatBackend currentBackend = backend;
                conversation.restoreImages(currentBackend.storage().findConversationImages(
                    currentBackend.sessionIdProvider().getSessionId(monitor), conversation.getId()));
            } catch (IllegalArgumentException exception) {
                throw new DBException("Cannot load image attachments for conversation '" + conversation.getCaption() + "'.", exception);
            }
        }
    }

    @Nullable
    public AIChatConversation getLastConversation(@Nullable DBPDataSourceContainer container) throws DBException {
        init();

        AIChatConversation lastConversation = null;
        for (AIChatConversation conversation : conversations.values()) {
            if (conversation.getDataSource() == container && conversation.getAllConnectionsProjectId() == null) {
                if (lastConversation == null || conversation.getLastMessageTime().isAfter(lastConversation.getLastMessageTime())) {
                    lastConversation = conversation;
                }
            }
        }
        return lastConversation;
    }

    public void addConversation(@NotNull AIChatConversation conversation) throws DBException {
        init();

        synchronized (conversationsLock) {
            conversations.put(conversation.getId(), conversation);
        }
    }

    public void removeConversation(@NotNull AIChatConversation conversation) throws DBException {
        init();

        synchronized (conversation.getPersistenceLock()) {
            if (!conversation.isTemporary()) {
                getStorage().deleteConversation(conversation.getId().toString());
            }
            conversation.markRemoved();
        }
        synchronized (conversationsLock) {
            conversations.remove(conversation.getId());
        }
        conversation.clearPendingDeclinedFunctionCallMessages();
        notifyListeners(AIChatListener::conversationRemoved, conversation);
    }

    public boolean hasConversation(@NotNull UUID id) {
        return conversations != null && conversations.containsKey(id);
    }

    @Nullable
    public AIChatConversation getConversation(@NotNull String id) throws DBException {
        return getConversation(UUID.fromString(id));
    }

    @Nullable
    public AIChatConversation getConversation(@NotNull UUID id) throws DBException {
        init();
        return conversations.get(id);
    }

    @NotNull
    public List<AIChatConversation> getAllConversations() throws DBException {
        init();
        return conversations.values().stream()
            .sorted(Comparator.comparing(AIChatConversation::getLastMessageTime).reversed())
            .toList();
    }

    @NotNull
    public List<AIChatConversation> getAllConversations(@Nullable DBPDataSourceContainer container) throws DBException {
        init();

        return conversations.values().stream()
            .filter(it -> it.getDataSource() == container && it.getAllConnectionsProjectId() == null)
            .sorted(Comparator.comparing(AIChatConversation::getLastMessageTime).reversed())
            .toList();
    }

    @NotNull
    public List<AIChatConversation> getProjectConversations(@NotNull String projectId) throws DBException {
        return getAllConversations().stream().filter(conversation -> projectId.equals(conversation.getAllConnectionsProjectId())).toList();
    }

    @NotNull
    public Set<DBPDataSourceContainer> getAllDataSources() throws DBException {
        init();

        Set<DBPDataSourceContainer> dsList = new LinkedHashSet<>();
        for (AIChatConversation conversation : conversations.values()) {
            if (conversation.getDataSource() != null) {
                dsList.add(conversation.getDataSource());
            }
        }
        return dsList;
    }

    public void addListener(@NotNull AIChatListener listener) {
        listeners.add(listener);
    }

    public void removeListener(@NotNull AIChatListener listener) {
        listeners.remove(listener);
    }

    public <T> void notifyListeners(@NotNull BiConsumer<AIChatListener, T> consumer, @NotNull T payload) {
        for (AIChatListener listener : listeners.toArray(AIChatListener[]::new)) {
            try {
                consumer.accept(listener, payload);
            } catch (Exception e) {
                log.error(e);
            }
        }
    }

    public void notifyMessageChunkReceived(
        @NotNull AIChatConversation conversation,
        @NotNull AIChatMessage message,
        @NotNull String chunk
    ) {
        this.notifyListeners(
            (listener, payload) -> listener.messageChunkReceived(conversation, message, payload),
            chunk
        );
    }

    public void notifyMessageAdd(@NotNull AIChatConversation conversation, @NotNull AIChatMessage message) {
        if (conversation.isRemoved()) {
            return;
        }
        this.notifyListeners(
            (aiChatListener, message1) ->
                aiChatListener.messageAdded(conversation, message1), message
        );
    }

    public void notifyMessageRemove(@NotNull AIChatConversation conversation, @NotNull AIChatMessage message) {
        notifyMessagesRemove(conversation, conversation.getMessages().stream()
            .filter(current -> current.id() == message.id())
            .toList());
        conversation.removeMessage(message);
    }

    public void notifyConversationRenamed(@NotNull AIChatConversation conversation, @NotNull String newName) {
        this.notifyListeners(
            (aiChatListener, message) ->
                aiChatListener.conversationRenamed(conversation, newName), newName
        );
    }

    public void notifyConversationProfileChanged(@NotNull AIChatConversation conversation) {
        this.notifyListeners(
            (aiChatListener, message) ->
                aiChatListener.conversationProfileChanged(conversation), conversation
        );
    }

    public void notifyMessagesRemove(@NotNull AIChatConversation conversation, @NotNull AIChatMessage afterInclusive) {
        notifyMessagesRemove(conversation, conversation.getMessages().stream()
            .dropWhile(current -> current.id() != afterInclusive.id())
            .toList());
    }

    private void notifyMessagesRemove(@NotNull AIChatConversation conversation, @NotNull List<AIChatMessage> view) {
        for (int i = view.size(); i > 0; i--) {
            this.notifyListeners(
                (aiChatListener, message) ->
                    aiChatListener.messageRemoved(conversation, message), view.get(i - 1)
            );
        }
    }

    public boolean isBusy() {
        return busy;
    }

    public void setBusy(boolean busy) {
        if (this.busy != busy) {
            this.busy = busy;
            this.notifyListeners(AIChatListener::busyChanged, busy);
        }
    }

    @NotNull
    public AIAssistant getAssistant() {
        if (assistant == null) {
            assistant = AIAssistantRegistry.getInstance().getAssistant(workspace);
        }
        return assistant;
    }

    public void saveConversationSettings(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation
    ) throws DBException {
        saveConversation(monitor, conversation);
    }

    /**
     * Submits conversation and returns future with string result.
     */
    @NotNull
    public synchronized CompletableFuture<AIChatConversation> submitConversation(
        @NotNull DBRProgressMonitor monitor,
        @Nullable AIContextSettings settings,
        @NotNull AIChatConversation conversation,
        @Nullable AIConfirmation confirmation
    ) throws DBException {
        if (!AIUtils.hasValidConfiguration(conversation.getProfile())) {
            throw new DBException("Invalid AI engine configuration");
        }
        final AIChatResponseConsumer subscriber = new AIChatSessionResponseConsumer(
            this,
            conversation);

        return processAICompletion(monitor, conversation, subscriber, settings, confirmation);
    }

    /**
     * Adds declined function calls to the next model request without mutating the visible conversation.
     */
    public void declineFunctionCalls(
        @NotNull AIChatConversation conversation,
        @NotNull List<AIFunctionCall> declinedCalls
    ) {
        if (declinedCalls.isEmpty()) {
            return;
        }

        conversation.addPendingDeclinedFunctionCallMessages(createDeclinedFunctionCallMessages(declinedCalls));
    }

    /**
     * Send prompt to LLM or confirm previous action
     */
    @NotNull
    public CompletableFuture<AIChatConversation> processAICompletion(
        @NotNull DBRProgressMonitor monitor,
        @NotNull AIChatConversation conversation,
        @NotNull AIChatResponseConsumer chatListener,
        @Nullable AIContextSettings settings,
        @Nullable AIConfirmation confirmation
    ) throws DBException {
        if (conversation.isRemoved() || conversation.getState() == AIChatConversation.State.CANCELED) {
            return CompletableFuture.completedFuture(conversation);
        }
        if (AISettingsPolicy.isLocked()) {
            settings = getConversationSettings(conversation);
            if (settings != null && !settings.isMetaTransferConfirmed()) {
                chatListener.complete(List.of(), true, false);
                return CompletableFuture.completedFuture(conversation);
            }
        }
        try {
            loadConversationImages(monitor, conversation);
        } catch (DBException exception) {
            return finishConversationWithError(conversation, chatListener, exception);
        }
        ChatBackend currentBackend = backend;
        String sessionId = currentBackend.sessionIdProvider().getSessionId(monitor);
        AIConfigurationProfile configurationProfile = conversation.getProfile();
        if (configurationProfile == null) {
            configurationProfile = AISettingsManager.getStaticSettings().getDefaultConfiguration();
        }
        configurationProfile.getEngineDescriptor();
        String engineId = configurationProfile.getEngineId();
        QuotaStatus quotaStatus = currentBackend.quotaService().getUserQuotaStatus(
            sessionId,
            engineId
        );
        if (quotaStatus.exceeded()) {
            throw new DBException(
                "Token quota for " +
                    engineId +
                    " exceeded. The quota will be reset at " +
                    USER_DATE_TIME_FORMATTER
                        .format(quotaStatus.resetAt())
            );
        }

        AIPromptGenerator promptGenerator = conversation.getPromptGenerator();
        AIDatabaseContext context = null;
        try {
            DBPDataSourceContainer primary = settings == null ? null : settings.getDataSourceContainer();
            if (primary != null) {
                AIContextSettingsDataSource permissions = new AIContextSettingsDataSource(primary);
                boolean confirmed = permissions.isMetaTransferConfirmed();
                if (!confirmed && !AISettingsPolicy.isLocked() && !getAssistant().isFunctionSupported(configurationProfile)) {
                    if (!contextProvider.confirmMetaTransfer(permissions)) {
                        chatListener.complete(List.of(), true, false);
                        return CompletableFuture.completedFuture(conversation);
                    }
                    confirmed = true;
                }
                if (confirmed) {
                    context = createDatabaseContext(monitor, promptGenerator, settings);
                }
            }
        } catch (DBException e) {
            return finishConversationWithError(conversation, chatListener, e);
        }
        connectAdditionalDataSources(monitor, conversation, chatListener);
        if (isContextChanged(conversation.getId(), context) && !conversation.isTemporary()) {
            saveConversation(currentBackend.storage(), sessionId, conversation, settings, context);
        }

        List<AIMessage> messages = new ArrayList<>(conversation.getMessages().stream()
            .map(AIChatMessage::message)
            .filter(m -> !m.getRole().isLocal())
            .toList());
        messages.addAll(getDeclinedFunctionCallMessages(conversation, confirmation));
        var request = new AIChatRequest(
            context,
            messages,
            confirmation
        );
        if (conversation.getState() == AIChatConversation.State.CANCELED) {
            return CompletableFuture.completedFuture(conversation);
        }
        try {
            return getAssistant().generateTextStream(
                monitor,
                this,
                conversation,
                request,
                chatListener
            );
        } catch (DBException e) {
            return finishConversationWithError(conversation, chatListener, e);
        }
    }

    @NotNull
    private List<AIMessage> getDeclinedFunctionCallMessages(
        @NotNull AIChatConversation conversation,
        @Nullable AIConfirmation confirmation
    ) {
        List<AIMessage> messages = conversation.getPendingDeclinedFunctionCallMessages();
        if (messages.isEmpty()) {
            return List.of();
        }
        if (shouldConsumeDeclinedFunctionCallMessages(confirmation)) {
            conversation.clearPendingDeclinedFunctionCallMessages();
        }
        return messages;
    }

    private boolean shouldConsumeDeclinedFunctionCallMessages(@Nullable AIConfirmation confirmation) {
        if (confirmation == null) {
            return true;
        }
        if (confirmation instanceof AIFunctionCallConfirmation fcc) {
            return fcc.hasInformationFunctions(getAssistant().getToolboxManager());
        }
        return true;
    }

    @NotNull
    private static List<AIMessage> createDeclinedFunctionCallMessages(@NotNull List<AIFunctionCall> declinedCalls) {
        List<AIMessage> messages = new ArrayList<>(declinedCalls.size() + 1);
        messages.add(AIMessage.systemMessage("The user declined the following function call(s): " +
            String.join(", ", declinedCalls.stream().map(AIFunctionCall::getFunctionName).toList()) +
            ". Continue without requesting them again for the current user request."));
        for (AIFunctionCall functionCall : declinedCalls) {
            messages.add(AIMessage.functionCall(
                functionCall,
                new AIFunctionResult(AIFunctionType.ACTION, DECLINED_FUNCTION_CALL_MESSAGE)
            ));
        }
        return messages;
    }



    private static void connectDataSource(@NotNull DBRProgressMonitor monitor, @NotNull DBPDataSourceContainer container)
            throws DBException {
        if (!container.isConnected()) {
            boolean connected = container.connect(monitor, true, true);
            if (!connected || !container.isConnected()) {
                String connectionError = container.getConnectionError();
                throw new DBException("Error connecting to data source '" + container.getName() + "'"
                    + (connectionError == null || connectionError.isBlank() ? "" : ": " + connectionError));
            }
        }
    }

    @NotNull
    private static CompletableFuture<AIChatConversation> finishConversationWithError(
        @NotNull AIChatConversation conversation,
        @NotNull AIChatResponseConsumer chatListener,
        @NotNull Throwable error
    ) {
        try {
            chatListener.error(error);
        } finally {
            chatListener.complete(List.of(), true, false);
        }
        return CompletableFuture.completedFuture(conversation);
    }

    public void updateScopeSettingsIfNeeded(@NotNull AIContextSettings settings, @NotNull DBPDataSourceContainer container) {
        AIUtils.updateScopeSettingsIfNeeded(settings, container, null);
    }

    private boolean isContextChanged(
        @NotNull UUID conversationId,
        @Nullable AIDatabaseContext context
    ) {
        if (context == null) {
            return false;
        }

        CRC32 crc32 = new CRC32();
        crc32.update(context.getScope().name().getBytes());

        if (context.getScope() == AIDatabaseScope.CUSTOM && context.getCustomEntities() != null) {
            context.getCustomEntities()
                .stream()
                .filter(Objects::nonNull)
                .map(it -> it.getName().getBytes())
                .forEach(crc32::update);
        }

        long checksum = crc32.getValue();
        Long prevChecksum = conversationToContextChecksum.put(conversationId, checksum);
        return prevChecksum == null || prevChecksum != checksum;
    }

    @Nullable
    private DBPDataSourceContainer getContainer(@Nullable QMAIDataSource dataSource) {
        if (dataSource == null) {
            return null;
        }

        DBPProject project = workspace.getProjectById(dataSource.projectId());
        if (project == null) {
            return null;
        }

        return project.getDataSourceRegistry().getDataSource(dataSource.dataSourceId());
    }

    // Chat session provider
    public interface SessionIdProvider {
        @NotNull
        String getSessionId(@NotNull DBRProgressMonitor monitor) throws DBException;
    }

    private record ChatBackend(
        @NotNull AIChatStorage storage,
        @NotNull SessionIdProvider sessionIdProvider,
        @NotNull UserTokenQuotaService quotaService
    ) {
    }

    private static boolean isStatsLoggingEnabled() {
        return AISettingsManager.getInstance()
            .getSettings()
            .getProperty(AIConstants.LOG_STATS_PROPERTY, false);
    }

    private void logConversationStats(@NotNull UUID conversationId) throws DBException {
        List<QMAIMessageMeta> conversationHistoryMeta = getStorage()
            .getConversationHistoryMeta(conversationId);
        if (conversationHistoryMeta.isEmpty()) {
            return;
        }

        int embeddingTokenCount = 0;
        int totalPromptLength = 0;
        int totalInputTokens = 0;
        int totalOutputTokens = 0;
        int totalCachedTokens = 0;
        Duration generatingResponseDuration = Duration.ZERO;
        Duration embeddingDuration = Duration.ZERO;

        for (QMAIMessageMeta qmaiMessageMeta : conversationHistoryMeta) {
            switch (qmaiMessageMeta.type()) {
                case AIMetaTypes.PROMPT -> {
                    totalPromptLength = totalPromptLength + qmaiMessageMeta.systemPromptLength();
                    totalInputTokens = totalInputTokens + qmaiMessageMeta.totalInputTokens();
                    totalOutputTokens = totalOutputTokens + qmaiMessageMeta.totalOutputTokens();
                    totalCachedTokens = totalCachedTokens + qmaiMessageMeta.cachedTokens();
                    generatingResponseDuration = generatingResponseDuration.plus(qmaiMessageMeta.timeSpent());
                }
                case AIMetaTypes.EMBEDDING -> {
                    embeddingTokenCount = embeddingTokenCount + qmaiMessageMeta.totalInputTokens();
                    embeddingDuration = embeddingDuration.plus(qmaiMessageMeta.timeSpent());
                }
                default -> {
                    // Do nothing?
                }
            }
        }

        String template = """
            Conversation Total Stats:
            Embedding tokens: %d
            Embedding duration: %s
            Total prompt length: %d
            Total input tokens: %d
            Total output tokens: %d
            Total cached tokens: %d
            Generating response duration: %s
            
            Last Message Stats:
            %s
            """;

        log.debug(
            String.format(
                template,
                embeddingTokenCount,
                embeddingDuration,
                totalPromptLength,
                totalInputTokens,
                totalOutputTokens,
                totalCachedTokens,
                generatingResponseDuration,
                conversationHistoryMeta.getLast()
            )
        );
    }

    private class ChatSessionListener implements AIChatListener {
        @Override
        public void messageAdded(@NotNull AIChatConversation conversation, @NotNull AIChatMessage message) {
            backend.quotaService().messageAdded(conversation, message);
            RuntimeUtils.runTask(
                monitor -> {
                    try {
                        saveConversation(monitor, conversation);
                        if (isStatsLoggingEnabled()) {
                            logConversationStats(conversation.getId());
                        }
                    } catch (Exception e) {
                        log.error("Error appending message to chat storage", e);
                    }
                }, "Save AI conversation", 10000
            );
        }

        @Override
        public void messageRemoved(@NotNull AIChatConversation conversation, @NotNull AIChatMessage message) {
            if (conversation.isTemporary()) {
                return;
            }

            try {
                getStorage().deleteMessage(conversation.getId().toString(), message.id());
            } catch (DBException e) {
                log.error("Error appending message to chat storage", e);
            }
        }

        @Override
        public void conversationRenamed(@NotNull AIChatConversation conversation, @NotNull String newName) {
            if (conversation.isTemporary()) {
                return;
            }

            try {
                getStorage().renameConversation(conversation.getId().toString(), newName);
            } catch (DBException e) {
                log.error("Error renaming conversation", e);
            }
        }

        @Override
        public void conversationProfileChanged(@NotNull AIChatConversation conversation) {
            if (conversation.isTemporary()) {
                return;
            }

            try {
                getStorage().changeConversationProfile(
                    conversation.getId().toString(),
                    conversation.getProfile() == null ? null : conversation.getProfile().getProfileId(),
                    conversation.getProfile() == null ? null : conversation.getProfile().getEngineId()
                );
            } catch (DBException e) {
                log.error("Error changing conversation profile", e);
            }
        }
    }
}
