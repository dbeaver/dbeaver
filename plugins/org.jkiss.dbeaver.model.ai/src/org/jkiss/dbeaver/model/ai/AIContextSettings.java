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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import com.google.gson.ToNumberPolicy;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.CommonUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI context settings.
 * Subset of AI configuration specific for a datasource or conversation.
 * Keep information about database scope and AI/MCP enablement flags.
 */
public abstract class AIContextSettings {

    private static final Gson GSON = new GsonBuilder()
        .setStrictness(Strictness.LENIENT)
        .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE)
        .create();

    private static final Pattern LEGACY_OBJECTS_PATTERN = Pattern.compile(
        "(\\{(?:\\w+=[^,]*, )*objects=)\\[(.*)]((?:, \\w+=[^,]*)*})", Pattern.DOTALL);

    // Persistent settings. Can be saved/loaded from/to some persistent state (e.g. json)
    @NotNull
    protected PersistentSettings settings = new PersistentSettings();

    protected static class PersistentSettings {
        public boolean confirmed;
        public boolean mcpEnabled;
        public boolean datadamMcpEnabled;
        public Boolean dataReadingAllowed;
        public AIDatabaseScope scope;
        public String[] objects;
        public Boolean conversationScope;

        public PersistentSettings() {
        }

        public PersistentSettings(@NotNull PersistentSettings source) {
            confirmed = source.confirmed;
            conversationScope = source.conversationScope;
            mcpEnabled = source.mcpEnabled;
            datadamMcpEnabled = source.datadamMcpEnabled;
            dataReadingAllowed = source.dataReadingAllowed;
            scope = source.scope;
            objects = source.objects == null ? null : Arrays.stream(source.objects)
                .filter(o -> !CommonUtils.isEmpty(o)).toArray(String[]::new);
        }
    }

    @Nullable
    public abstract DBPDataSourceContainer getDataSourceContainer();

    public abstract void saveSettings() throws DBException;

    public boolean isMetaTransferConfirmed() {
        return settings.confirmed;
    }

    public void setMetaTransferConfirmed(boolean metaTransferConfirmed) {
        this.settings.confirmed = metaTransferConfirmed;
    }

    @Nullable
    public Boolean getDataReadingAllowed() {
        return settings.dataReadingAllowed;
    }

    public void setDataReadingAllowed(@Nullable Boolean dataReadingAllowed) {
        settings.dataReadingAllowed = dataReadingAllowed;
    }

    public boolean isDataReadingAllowed() {
        return settings.dataReadingAllowed != null ? settings.dataReadingAllowed : isDataReadingAllowedByDefault();
    }

    public static boolean isDataReadingAllowedByDefault() {
        var store = DBWorkbench.getPlatform().getPreferenceStore();
        return !store.contains(AIConstants.AI_ALLOW_DATA_READING) || store.getBoolean(AIConstants.AI_ALLOW_DATA_READING);
    }

    public boolean isMcpEnabled() {
        return settings.mcpEnabled;
    }

    public void setMcpEnabled(boolean mcpEnabled) {
        this.settings.mcpEnabled = mcpEnabled;
    }

    public boolean isDatadamMcpEnabled() {
        return settings.datadamMcpEnabled;
    }

    public void setDatadamMcpEnabled(boolean datadamMcpEnabled) {
        settings.datadamMcpEnabled = datadamMcpEnabled;
    }

    @Nullable
    public AIDatabaseScope getScope() {
        return settings.scope;
    }

    public void setScope(AIDatabaseScope scope) {
        this.settings.scope = scope;
    }

    @Nullable
    public String[] getCustomObjectIds() {
        return settings.objects;
    }

    public void setCustomObjectIds(String[] customObjectIds) {
        this.settings.objects = customObjectIds;
    }

    public void loadSettingsFromMap(@NotNull Map<String, Object> dsConfig) {
        settings = JSONUtils.convertMapToObject(dsConfig, PersistentSettings.class);
        if (settings.objects != null) {
            settings.objects = Arrays.stream(settings.objects)
                .filter(o -> !CommonUtils.isEmpty(o)).toArray(String[]::new);
        }
    }

    public void loadSettingsFromString(@NotNull String dsConfig) {
        // Map.toString() leaves object IDs unquoted; even lenient JSON rejects '/' in these paths.
        Matcher legacyObjects = LEGACY_OBJECTS_PATTERN.matcher(dsConfig);
        if (legacyObjects.matches()) {
            String objects = legacyObjects.group(2);
            List<String> objectIds = objects.isEmpty() ? List.of() : Arrays.asList(objects.split(", ", -1));
            dsConfig = legacyObjects.group(1) + GSON.toJson(objectIds) + legacyObjects.group(3);
        }
        loadSettingsFromMap(GSON.fromJson(dsConfig, JSONUtils.MAP_TYPE_TOKEN));
    }

    @NotNull
    public Map<String, Object> saveSettingsToMap() {
        return JSONUtils.convertObjectToMap(settings);
    }

    public String saveSettingsToString() {
        return GSON.toJson(saveSettingsToMap());
    }

    public boolean equalsSettings(AIContextSettings that) {
        return settings.confirmed == that.settings.confirmed &&
            settings.mcpEnabled == that.settings.mcpEnabled &&
            settings.datadamMcpEnabled == that.settings.datadamMcpEnabled &&
            Objects.equals(settings.dataReadingAllowed, that.settings.dataReadingAllowed) &&
            settings.scope == that.settings.scope &&
            Objects.deepEquals(settings.objects, that.settings.objects);
    }

}
