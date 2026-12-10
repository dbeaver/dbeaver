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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.prompt.AIPromptGenerateSql;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.StringUtils;
import org.jkiss.utils.UUIDv7;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI chat conversation.
 */
public class AIChatConversation {


    public enum State {
        NONE, // Initial state
        STARTED, // Processing prompt
        IDLE, // Waiting for function calls
        FINISHED, // Finished
        CANCELED, // Canceled
    }

    private static final int MAX_CAPTION_LENGTH = 64;
    private static final int PENDING_MESSAGE_ID = -1;

    @NotNull
    private final UUID uuid;
    @NotNull
    private String caption;
    @NotNull
    private final AIPromptGenerator promptGenerator;
    @NotNull
    private final List<AIChatMessage> messages;
    @NotNull
    private final Object persistenceLock = new Object();
    @Nullable
    private final DBPDataSourceContainer container;
    @Nullable
    private String allConnectionsProjectId;
    private final List<DBPDataSourceContainer> additionalDataSources = new CopyOnWriteArrayList<>();
    @NotNull
    private final LocalDateTime time;
    @Nullable
    private AIContextSettingsChatConversation customSettings;
    private final Map<String, AIContextSettingsChatConversation> additionalSettings = new ConcurrentHashMap<>();
    @Nullable
    private AIConfigurationProfile profile;

    /**
     * Sequence number of the next message.
     */
    private int nextMessageId;
    private volatile State state = State.NONE;
    // Late stream callbacks and queued saves must not recreate a deleted conversation.
    private volatile boolean removed;
    private volatile boolean imagesLoaded = true;
    private CompletableFuture<AIChatConversation> finishFuture;

    public AIChatConversation(
        @NotNull String caption,
        @NotNull AIPromptGenerator promptGenerator,
        @Nullable DBPDataSourceContainer container
    ) {
        this(caption, promptGenerator, List.of(), container);
    }

    public AIChatConversation(
        @NotNull String caption,
        @NotNull AIPromptGenerator promptGenerator,
        @NotNull List<AIChatMessage> messages,
        @Nullable DBPDataSourceContainer container
    ) {
        this(
            UUIDv7.randomUUID(),
            caption,
            promptGenerator,
            messages,
            container,
            0,
            AISettingsManager.getInstance().getSettings().getDefaultConfigurationOrNull()
        );
    }

    public AIChatConversation(
        @NotNull UUID uuid,
        @NotNull String caption,
        @NotNull AIPromptGenerator promptGenerator,
        @NotNull List<AIChatMessage> messages,
        @Nullable DBPDataSourceContainer container,
        int nextMessageId,
        @Nullable AIConfigurationProfile profile
    ) {
        this.uuid = uuid;
        this.caption = StringUtils.truncateToSpace(caption, MAX_CAPTION_LENGTH);
        this.promptGenerator = promptGenerator;
        this.container = container;
        this.messages = new CopyOnWriteArrayList<>(messages);
        this.time = messages.isEmpty() ? LocalDateTime.now() : messages.getFirst().message().getTime();
        this.nextMessageId = nextMessageId;
        this.profile = profile;
    }

    @NotNull
    public UUID getId() {
        return uuid;
    }

    @NotNull
    public String getCaption() {
        return caption;
    }

    public void setCaption(@NotNull String caption) {
        this.caption = StringUtils.truncateToSpace(caption, MAX_CAPTION_LENGTH);
    }

    @NotNull
    public AIPromptGenerator getPromptGenerator() {
        return promptGenerator;
    }

    @NotNull
    public List<AIChatMessage> getMessages() {
        return messages.stream().filter(message -> !message.pending()).toList();
    }

    @NotNull
    Object getPersistenceLock() {
        return persistenceLock;
    }

    public boolean areImagesLoaded() {
        return imagesLoaded;
    }

    public void setImagesLoaded(boolean imagesLoaded) {
        this.imagesLoaded = imagesLoaded;
    }

    public void restoreImages(@NotNull Map<Integer, List<AIImageAttachment>> images) {
        // replaceAll publishes one snapshot and leaves history intact if validation fails
        messages.replaceAll(message -> {
            List<AIImageAttachment> attachments = images.get(message.id());
            return attachments == null ? message
                : new AIChatMessage(message.id(), message.message().withImages(attachments), message.pending());
        });
        imagesLoaded = true;
    }

    @Nullable
    public AIChatMessage getMessage(@NotNull String messageId) {
        int intId = CommonUtils.toInt(messageId);
        for (int i = messages.size(); i > 0; i--) {
            AIChatMessage message = messages.get(i - 1);
            if (!message.pending() && message.id() == intId) {
                return message;
            }
        }
        return null;
    }

    @NotNull
    public AIChatMessage addMessage(@NotNull AIMessage message) {
        if (getMessages().isEmpty() && promptGenerator instanceof AIPromptGenerateSql) {
            // First message - set conversation title
            String newCaption;
            String displayMessage = message.getRawDisplayMessage();
            if (!CommonUtils.isEmpty(displayMessage)) {
                newCaption = displayMessage;
            } else {
                newCaption = message.getContent();
            }
            if (newCaption.isBlank() && !message.getImages().isEmpty()) {
                newCaption = message.getImages().getFirst().name();
            }
            this.caption = StringUtils.truncateToSpace(newCaption, MAX_CAPTION_LENGTH);
        }
        AIChatMessage chatMessage = new AIChatMessage(nextMessageId, message);
        nextMessageId++;

        this.messages.add(chatMessage);

        return chatMessage;
    }

    public boolean removeMessage(@NotNull AIChatMessage message) {
        return messages.removeIf(current -> sameMessage(current, message));
    }

    public void clearMessages() {
        this.messages.clear();
    }

    public void clearMessagesAfter(@NotNull AIChatMessage message) {
        AtomicBoolean removing = new AtomicBoolean();
        messages.removeIf(current -> {
            if (sameMessage(current, message)) {
                removing.set(true);
            }
            return removing.get();
        });
    }

    private static boolean sameMessage(@NotNull AIChatMessage current, @NotNull AIChatMessage target) {
        return current == target || !current.pending() && !target.pending() && current.id() == target.id();
    }

    public void addPendingDeclinedFunctionCallMessages(@NotNull List<AIMessage> messages) {
        for (AIMessage message : messages) {
            this.messages.add(new AIChatMessage(PENDING_MESSAGE_ID, message, true));
        }
    }

    @NotNull
    public List<AIMessage> getPendingDeclinedFunctionCallMessages() {
        return messages.stream()
            .filter(AIChatMessage::pending)
            .map(AIChatMessage::message)
            .toList();
    }

    public void clearPendingDeclinedFunctionCallMessages() {
        messages.removeIf(AIChatMessage::pending);
    }

    @NotNull
    public AIExtendedUsage computeUsage() {
        List<AIMessageMeta> messageMetas = getMessages().stream()
            .map(AIChatMessage::message)
            .map(AIMessage::getMeta)
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .toList();

        return AIExtendedUsage.from(messageMetas);
    }

    @Nullable
    public String getAllConnectionsProjectId() {
        return allConnectionsProjectId;
    }

    public void setAllConnectionsProjectId(@NotNull String projectId) {
        if (container != null) {
            throw new IllegalStateException("A project conversation cannot have a primary connection");
        }
        this.allConnectionsProjectId = projectId;
    }

    @Nullable
    public DBPDataSourceContainer getDataSource() {
        return container;
    }

    @Nullable
    public DBPDataSourceContainer getDataSource(@Nullable String connectionId) throws DBException {
        if (CommonUtils.isEmptyTrimmed(connectionId)) {
            return container;
        }
        for (DBPDataSourceContainer dataSource : getDataSources()) {
            if (dataSource.getId().equals(connectionId)) {
                return dataSource;
            }
        }
        throw new DBException("Connection '" + connectionId + "' is not attached to this conversation. Access restricted.");
    }

    @NotNull
    public List<DBPDataSourceContainer> getDataSources() {
        if (container == null) {
            return List.of();
        }
        List<DBPDataSourceContainer> dataSources = new ArrayList<>();
        dataSources.add(container);
        dataSources.addAll(additionalDataSources);
        return List.copyOf(dataSources);
    }

    record ConnectionsState(
        @NotNull List<DBPDataSourceContainer> dataSources,
        @NotNull String connectionId,
        @Nullable AIContextSettingsChatConversation settings
    ) {
    }

    @NotNull
    ConnectionsState snapshotConnections(@NotNull String connectionId) {
        return new ConnectionsState(List.copyOf(additionalDataSources), connectionId, additionalSettings.get(connectionId));
    }

    void restoreConnections(@NotNull ConnectionsState snapshot) {
        additionalDataSources.clear();
        additionalDataSources.addAll(snapshot.dataSources());
        if (snapshot.settings() == null) {
            additionalSettings.remove(snapshot.connectionId());
        } else {
            additionalSettings.put(snapshot.connectionId(), snapshot.settings());
        }
    }

    @Nullable
    public DBPProject getAdditionalConnectionsProject() {
        return container == null ? null : container.getProject();
    }

    public boolean addDataSource(@NotNull DBPDataSourceContainer dataSource) throws DBException {
        synchronized (persistenceLock) {
            if (isActive()) {
                throw new DBException("Cannot change connections while the conversation is active");
            }
            DBPProject project = getAdditionalConnectionsProject();
            if (project == null) {
                throw new DBException("A primary connection is required");
            }
            if (!project.getId().equals(dataSource.getProject().getId())) {
                throw new DBException("Additional connections must belong to the primary connection's project");
            }
            if (getDataSources().stream().anyMatch(current -> current.getId().equals(dataSource.getId()))) {
                return false;
            }
            additionalDataSources.add(dataSource);
            return true;
        }
    }

    public boolean removeDataSource(@NotNull String connectionId) throws DBException {
        synchronized (persistenceLock) {
            if (isActive()) {
                throw new DBException("Cannot change connections while the conversation is active");
            }
            boolean removed = additionalDataSources.removeIf(dataSource -> dataSource.getId().equals(connectionId));
            if (removed) {
                additionalSettings.remove(connectionId);
            }
            return removed;
        }
    }



    @NotNull
    public synchronized AIChatConversation createEmptyCopy(@NotNull String name) {
        AIChatConversation copy = new AIChatConversation(
            UUIDv7.randomUUID(), name, promptGenerator, List.of(), container, 0, profile);
        copy.allConnectionsProjectId = allConnectionsProjectId;
        copy.additionalDataSources.addAll(additionalDataSources);
        return copy;
    }

    public int getNextMessageId() {
        return nextMessageId;
    }

    @NotNull
    public LocalDateTime getTime() {
        return time;
    }

    @Nullable
    public AIContextSettingsChatConversation getCustomSettings() {
        return customSettings;
    }

    @Nullable
    public AIContextSettingsChatConversation getCustomSettings(@NotNull DBPDataSourceContainer dataSource) {
        return dataSource == container ? customSettings : additionalSettings.get(dataSource.getId());
    }

    public void setCustomSettings(@Nullable AIContextSettingsChatConversation customSettings) {
        this.customSettings = customSettings;
    }

    public void setCustomSettings(
        @NotNull DBPDataSourceContainer dataSource,
        @Nullable AIContextSettingsChatConversation settings
    ) {
        if (dataSource == container) {
            customSettings = settings;
        } else if (settings == null) {
            additionalSettings.remove(dataSource.getId());
        } else {
            additionalSettings.put(dataSource.getId(), settings);
        }
    }

    @Nullable
    public AIConfigurationProfile getProfile() {
        return profile;
    }

    public void setProfile(@Nullable AIConfigurationProfile profile) {
        this.profile = profile;
    }

    @NotNull
    public LocalDateTime getLastMessageTime() {
        List<AIChatMessage> messages = getMessages();
        return messages.isEmpty() ? LocalDateTime.MIN : messages.getLast().message().getTime();
    }

    public boolean isTemporary() {
        return getDataSource() != null && getDataSource().isTemporary();
    }

    @NotNull
    public State getState() {
        return state;
    }

    public boolean isActive() {
        return switch (state) {
            case IDLE, STARTED -> true;
            default -> false;
        };
    }

    @NotNull
    public synchronized CompletableFuture<AIChatConversation> startConversation() {
        if (removed) {
            return CompletableFuture.completedFuture(this);
        }
        if (this.finishFuture == null) {
            this.finishFuture = new CompletableFuture<>();
        }
        this.state = State.STARTED;
        return finishFuture;
    }

    public synchronized void promptProcessed(boolean finishConversation) {
        if (state == State.CANCELED) {
            return;
        }
        this.state = finishConversation ? State.FINISHED : State.IDLE;
        if (finishConversation && finishFuture != null) {
            this.finishFuture.complete(this);
            this.finishFuture = null;
        }
    }

    public synchronized void cancelConversation() {
        this.state = State.CANCELED;
        if (finishFuture != null) {
            this.finishFuture.cancel(true);
            this.finishFuture = null;
        }
    }

    boolean isRemoved() {
        return removed;
    }

    void markRemoved() {
        removed = true;
    }

    @Override
    public String toString() {
        return "AIChatConversation[" +
            "uuid=" + uuid + ", " +
            "caption=" + caption + ", " +
            "promptGenerator=" + promptGenerator.generatorId() + ", " +
            "messages=" + messages + ", " +
            "container=" + container + ']';
    }

}
