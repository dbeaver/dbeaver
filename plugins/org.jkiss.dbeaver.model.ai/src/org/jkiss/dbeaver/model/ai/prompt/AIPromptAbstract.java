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
package org.jkiss.dbeaver.model.ai.prompt;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.ai.*;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.ai.functions.ListConnectionsFunction;
import org.jkiss.dbeaver.model.ai.impl.AIPromptUtils;
import org.jkiss.dbeaver.model.ai.registry.AIPromptGeneratorDescriptor;
import org.jkiss.dbeaver.model.ai.registry.AIPromptGeneratorRegistry;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * Base class for prompt generators.
 * Each prompt must implement function 'PromptClass create(DBSLogicalDataSourceSupplier)' in order to support
 * prompt usage in chat conversations. It is used on persisted conversation loading.
 */
public abstract class AIPromptAbstract implements AIPromptGenerator {
    private final List<String> instructions = new ArrayList<>();
    private final List<String> examples = new ArrayList<>();
    private final List<String> contexts = new ArrayList<>();
    private final List<String> outputFormats = new ArrayList<>();

    protected AIPromptAbstract() {
    }

    public AIPromptAbstract addExamples(@NotNull String... examples) {
        this.examples.addAll(Arrays.asList(examples));
        return this;
    }

    public AIPromptAbstract addInstructions(@NotNull String... instructions) {
        this.instructions.addAll(Arrays.asList(instructions));
        return this;
    }

    public AIPromptAbstract addContexts(@NotNull String... contexts) {
        this.contexts.addAll(Arrays.asList(contexts));
        return this;
    }

    public AIPromptAbstract addOutputFormats(@NotNull String... outputFormats) {
        this.outputFormats.addAll(Arrays.asList(outputFormats));
        return this;
    }

    protected void clear() {
        this.examples.clear();
        this.instructions.clear();
        this.contexts.clear();
        this.outputFormats.clear();
    }

    @NotNull
    @Override
    public String build(@NotNull AIAssistant assistant, @Nullable AIDatabaseContext context) {
        clear();
        initializePrompt(context);
        return buildPrompt(assistant);
    }

    @NotNull
    @Override
    public String build(
        @NotNull AIAssistant assistant,
        @NotNull AIFunctionContext context,
        @NotNull Collection<AIFunctionDescriptor> supportedFunctions
    ) {
        clear();
        initializePrompt(context.getContext());
        addConversationContext(context, supportedFunctions);
        return buildPrompt(assistant);
    }

    private void addConversationContext(
        @NotNull AIFunctionContext context,
        @NotNull Collection<AIFunctionDescriptor> supportedFunctions
    ) {
        AIChatConversation conversation = context.getConversation();
        if (conversation == null) {
            return;
        }
        if (conversation.getAllConnectionsProjectId() != null) {
            String discoveryId = AIFunctionDescriptor.getFullFunctionId(AIConstants.INTERNAL_TOOLBOX_ID, ListConnectionsFunction.ID);
            if (supportedFunctions.stream().anyMatch(function -> discoveryId.equals(function.getFullId()))) {
                addInstructions("Call " + discoveryId + " to discover the project's connections. " +
                    "Use a returned connectionId for database tools, or sourceConnectionId and targetConnectionId " +
                    "for transfers and comparisons.");
            }
        } else if (conversation.getDataSources().size() > 1) {
            addContexts(AIPromptUtils.describeConnections(context));
            addInstructions("For built-in database tools, use connectionId for one connection, " +
                "or sourceConnectionId and targetConnectionId for transfer and comparison tools. " +
                "These selectors do not apply to external MCP tools; follow their own parameter schemas. " +
                "An omitted or empty connection selector selects the primary connection. " +
                "Only these connections are available. Each connection has its own dialect, scope and access restrictions. " +
                "The primary connection's dialect and namespace defaults do not apply to other connections. " +
                "Call listSchemaNames only for connections that support schemas. " +
                "Omit schema/catalog parameters when the selected connection does not support them. " +
                "Unknown capabilities do not imply support; never guess schema or catalog names.");
        }
    }

    @NotNull
    private String buildPrompt(@NotNull AIAssistant assistant) {
        // Additional function instructions
        AIToolbox internalTB = assistant.getToolboxManager().getToolbox(AIConstants.INTERNAL_TOOLBOX_ID);
        if (internalTB != null) {
            AIFunctionSettings functionSettings = assistant.getToolboxManager().getFunctionSettings();
            AIPromptGeneratorDescriptor gd = AIPromptGeneratorRegistry.getInstance().getPromptGenerator(generatorId());
            if (gd != null) {
                AIFunctionSettings.ToolboxSettings internalFunctions = functionSettings.getToolboxSettings(internalTB);
                for (AIPromptGeneratorDescriptor.Uses use : gd.getUses()) {
                    AIFunctionDescriptor function = internalTB.getFunctionById(use.function());
                    if (function != null && internalFunctions.isFunctionEnabled(function)) {
                        addInstructions(use.instructions());
                    }
                }
            }
        }

        // User custom instructions
        AISettings settings = AISettingsManager.getInstance().getSettings();
        String customInstructions = settings.getCustomInstructions(generatorId());
        if (CommonUtils.isNotEmpty(customInstructions)) {
            addInstructions(customInstructions);
        }

        StringBuilder prompt = new StringBuilder();

        if (!instructions.isEmpty()) {
            prompt.append("Instructions:\n");
            instructions.forEach(instruction -> prompt.append("- ").append(instruction).append("\n"));
        }

        if (!examples.isEmpty()) {
            prompt.append("\nExamples:\n");
            examples.forEach(example -> prompt.append("- ").append(example).append("\n"));
        }

        if (!contexts.isEmpty()) {
            prompt.append("\nContext:\n");
            contexts.forEach(ctx -> prompt.append("- ").append(ctx).append("\n"));
        }

        if (!outputFormats.isEmpty()) {
            prompt.append("\nOutput Format:\n");
            outputFormats.forEach(outputFormat -> prompt.append("- ").append(outputFormat).append("\n"));
        }

        return prompt.toString();
    }

    protected abstract void initializePrompt(@Nullable AIDatabaseContext context);

}
