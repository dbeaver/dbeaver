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

import com.google.gson.annotations.SerializedName;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;

import java.util.*;

/**
 * AI function settings.
 * Stores function-related configuration: enabled/disabled states,
 * initialized categories tracking.
 */
public final class AIFunctionSettings {
    private static final Map<String, String> LEGACY_FUNCTION_NAMES = Map.of(
        "readTableSampleRows", "readTableData",
        "executeSQL", "executeDQL"
    );

    @SerializedName("enabled")
    private boolean functionsEnabled = true;
    @SerializedName("mcpEncrypted")
    private boolean mcpConfigEncrypted = false;
    private final Map<String, ToolboxSettings> functions = new LinkedHashMap<>();

    /**
     * Keeps information about function which were explicitly enabled or disabled for the particular toolbox.
     * User can modify enabled/disable functions set.
     */
    public static class ToolboxSettings {
        @SerializedName("enabled")
        private boolean enabled = true;
        @SerializedName("ef")
        private Set<String> enabledFunctions;
        @SerializedName("df")
        private Set<String> disabledFunctions;
        @SerializedName("aaf")
        private Set<String> alwaysAllowedFunctions;
        @SerializedName("qf")
        private Set<String> askFunctions;

        public ToolboxSettings() {
            this.enabledFunctions = new LinkedHashSet<>();
            this.disabledFunctions = new LinkedHashSet<>();
            this.alwaysAllowedFunctions = new LinkedHashSet<>();
            this.askFunctions = new LinkedHashSet<>();
        }

        public ToolboxSettings(@NotNull ToolboxSettings src) {
            this.enabled = src.enabled;
            this.enabledFunctions = new LinkedHashSet<>(src.getEnabledFunctions());
            this.disabledFunctions = new LinkedHashSet<>(src.getDisabledFunctions());
            this.alwaysAllowedFunctions = new LinkedHashSet<>(src.getAlwaysAllowedFunctions());
            this.askFunctions = new LinkedHashSet<>(src.getAskFunctions());
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            if (AISettingsPolicy.isLocked()) {
                return;
            }
            this.enabled = enabled;
        }

        @NotNull
        public Set<String> getEnabledFunctions() {
            return enabledFunctions;
        }

        public void setEnabledFunctions(@NotNull Collection<String> enabledFunctions) {
            if (AISettingsPolicy.isLocked()) {
                return;
            }
            this.enabledFunctions = new LinkedHashSet<>(enabledFunctions);
        }

        @NotNull
        public Set<String> getDisabledFunctions() {
            return disabledFunctions;
        }

        public void setDisabledFunctions(@NotNull Collection<String> disabledFunctions) {
            if (AISettingsPolicy.isLocked()) {
                return;
            }
            this.disabledFunctions = new LinkedHashSet<>(disabledFunctions);
        }

        public boolean isFunctionEnabled(@NotNull AIFunctionDescriptor function) {
            if (function.isEnabledByDefault()) {
                return functionIds(function).stream().noneMatch(disabledFunctions::contains);
            } else {
                return functionIds(function).stream().anyMatch(enabledFunctions::contains);
            }
        }

        public void setFunctionEnabled(@NotNull AIFunctionDescriptor function, boolean enabled) {
            if (AISettingsPolicy.isLocked()) {
                return;
            }
            Set<String> functionIds = functionIds(function);
            enabledFunctions.removeAll(functionIds);
            disabledFunctions.removeAll(functionIds);
            if (function.isEnabledByDefault()) {
                if (!enabled) {
                    disabledFunctions.add(function.getId());
                }
            } else {
                if (enabled) {
                    enabledFunctions.add(function.getId());
                }
            }
        }

        @NotNull
        public Set<String> getAlwaysAllowedFunctions() {
            return alwaysAllowedFunctions;
        }

        public void setAlwaysAllowedFunctions(@NotNull Collection<String> alwaysAllowedFunctions) {
            if (AISettingsPolicy.isLocked()) {
                return;
            }
            this.alwaysAllowedFunctions = new LinkedHashSet<>(alwaysAllowedFunctions);
        }

        @NotNull
        public Set<String> getAskFunctions() {
            return askFunctions;
        }

        public void setAskFunctions(@NotNull Collection<String> askFunctions) {
            if (AISettingsPolicy.isLocked()) {
                return;
            }
            this.askFunctions = new LinkedHashSet<>(askFunctions);
        }

        @NotNull
        public AIFunctionAllowMode getFunctionAllowMode(@NotNull AIFunctionDescriptor function) {
            Set<String> functionIds = functionIds(function);
            if (function.isOmitConfirmation()) {
                return AIFunctionAllowMode.ALWAYS_ALLOW;
            }
            if (functionIds.stream().anyMatch(askFunctions::contains)) {
                return AIFunctionAllowMode.ASK;
            }
            if (functionIds.stream().anyMatch(alwaysAllowedFunctions::contains)) {
                return AIFunctionAllowMode.ALWAYS_ALLOW;
            }
            return function.getDefaultAllowMode();
        }

        public void setFunctionAllowMode(
            @NotNull AIFunctionDescriptor function,
            @NotNull AIFunctionAllowMode allowMode
        ) {
            if (AISettingsPolicy.isLocked() || function.isOmitConfirmation()) {
                return;
            }
            Set<String> functionIds = functionIds(function);
            alwaysAllowedFunctions.removeAll(functionIds);
            askFunctions.removeAll(functionIds);

            if (allowMode != function.getDefaultAllowMode()) {
                switch (allowMode) {
                    case ALWAYS_ALLOW -> getAlwaysAllowedFunctions().add(function.getId());
                    case ASK -> getAskFunctions().add(function.getId());
                }
            }
        }

        @NotNull
        private static Set<String> functionIds(@NotNull AIFunctionDescriptor function) {
            Set<String> ids = new LinkedHashSet<>();
            ids.add(function.getId());
            String legacyId = function.getLegacyId();
            if (legacyId != null) {
                ids.add(legacyId);
            }
            return ids;
        }
    }

    public static boolean isEnabledFor(@NotNull AIAssistant assistant, @NotNull AIConfigurationProfile profile) throws DBException {
        return assistant.isFunctionSupported(profile)
            && profile.getEngineDescriptor().isSupportsFunctions()
            && assistant.getToolboxManager().getFunctionSettings().isFunctionsEnabled();
    }

    public boolean isFunctionsEnabled() {
        return functionsEnabled;
    }

    public void setFunctionsEnabled(boolean functionsEnabled) {
        if (AISettingsPolicy.isLocked()) {
            return;
        }
        this.functionsEnabled = functionsEnabled;
    }

    public boolean isMcpConfigEncrypted() {
        return mcpConfigEncrypted;
    }

    public void setMcpConfigEncrypted(boolean mcpConfigEncrypted) {
        this.mcpConfigEncrypted = mcpConfigEncrypted;
    }

    public void finishSettingsLoading() {
        ToolboxSettings internalSettings = functions.get(AIConstants.INTERNAL_TOOLBOX_ID);
        if (internalSettings != null) {
            migrateFunctionNames(internalSettings.getEnabledFunctions());
            migrateFunctionNames(internalSettings.getDisabledFunctions());
            migrateFunctionNames(internalSettings.getAlwaysAllowedFunctions());
            migrateFunctionNames(internalSettings.getAskFunctions());
        }
    }

    private static void migrateFunctionNames(@NotNull Set<String> functionNames) {
        for (Map.Entry<String, String> entry : LEGACY_FUNCTION_NAMES.entrySet()) {
            if (functionNames.remove(entry.getKey())) {
                functionNames.add(entry.getValue());
            }
        }
    }

    @NotNull
    public ToolboxSettings getToolboxSettings(@NotNull AIToolbox toolbox) {
        return functions.computeIfAbsent(toolbox.getToolboxId(), s -> new ToolboxSettings());
    }

    public void removeToolboxSettings(@NotNull String toolboxId) {
        functions.remove(toolboxId);
    }

}
