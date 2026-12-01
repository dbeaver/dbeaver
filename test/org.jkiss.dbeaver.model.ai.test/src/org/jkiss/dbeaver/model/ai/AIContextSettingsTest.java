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
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.preferences.BundlePreferenceStore;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AIContextSettingsTest extends DBeaverUnitTest {
    @Test
    public void loadsSettingsFlattenedByLegacyDataSourceSerializer() {
        AIContextSettings settings = new TestContextSettings();

        settings.loadSettingsFromString("{confirmed=true, mcpEnabled=false}");

        Assertions.assertTrue(settings.isMetaTransferConfirmed());
        Assertions.assertFalse(settings.isMcpEnabled());
    }

    @Test
    public void datasourceDefaultsToCurrentDatasourceWithoutConnecting() {
        AIContextSettingsDataSource settings = createDataSourceSettings(Map.of());

        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATASOURCE, settings.getScope());
        Assertions.assertFalse(settings.isMetaTransferConfirmed());
        Assertions.assertFalse(settings.isMcpEnabled());
        Mockito.verify(settings.getDataSourceContainer(), Mockito.never()).getDataSource();
        Assertions.assertNull(settings.saveSettingsToMap().get("scope"));
    }

    @Test
    public void datasourceEditsDoNotModifyCachedSettings() {
        AIContextSettings.PersistentSettings cached = new AIContextSettings.PersistentSettings();
        cached.confirmed = true;
        cached.mcpEnabled = true;
        cached.datadamMcpEnabled = true;
        cached.scope = AIDatabaseScope.CUSTOM;
        cached.objects = new String[] {"schema/table", ""};
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(container.getExtensionModel(
            AIContextSettingsDataSource.AI_DS_EXTENSION, AIContextSettings.PersistentSettings.class)).thenReturn(cached);
        AIContextSettingsDataSource settings = new AIContextSettingsDataSource(container);
        Assertions.assertArrayEquals(new String[] {"schema/table"}, settings.getCustomObjectIds());

        settings.setMetaTransferConfirmed(false);
        settings.setMcpEnabled(false);
        settings.setDatadamMcpEnabled(false);
        settings.setScope(AIDatabaseScope.CURRENT_SCHEMA);
        settings.getCustomObjectIds()[0] = "other/table";

        AIContextSettingsDataSource reloaded = new AIContextSettingsDataSource(container);
        Assertions.assertTrue(reloaded.isMetaTransferConfirmed());
        Assertions.assertTrue(reloaded.isMcpEnabled());
        Assertions.assertTrue(reloaded.isDatadamMcpEnabled());
        Assertions.assertEquals(AIDatabaseScope.CUSTOM, reloaded.getScope());
        Assertions.assertArrayEquals(new String[] {"schema/table"}, reloaded.getCustomObjectIds());
        Mockito.verify(container, Mockito.never()).setExtensionModel(Mockito.anyString(), Mockito.any());
    }

    @Test
    public void datasourceSavesTypedSettingsWithoutPersistingUntilRequested() {
        AIContextSettingsDataSource settings = createDataSourceSettings(Map.of("confirmed", true));
        DBPDataSourceContainer container = settings.getDataSourceContainer();

        settings.saveSettingsToDataSource();

        Mockito.verify(container).setExtensionModel(AIContextSettingsDataSource.AI_DS_EXTENSION, settings.settings);
        Mockito.verify(container, Mockito.never()).persistConfiguration();
        settings.saveSettings();
        Mockito.verify(container).persistConfiguration();
    }

    @Test
    public void datasourceSavesToCurrentWizardTargetInsteadOfWorkingCopy() {
        AIContextSettingsDataSource settings = createDataSourceSettings(Map.of());
        DBPDataSourceContainer workingCopy = settings.getDataSourceContainer();
        DBPDataSourceContainer comparisonCopy = Mockito.mock(DBPDataSourceContainer.class);
        DBPDataSourceContainer original = Mockito.mock(DBPDataSourceContainer.class);
        settings.setMetaTransferConfirmed(true);
        settings.setMcpEnabled(true);
        settings.setScope(AIDatabaseScope.CUSTOM);
        settings.setCustomObjectIds(new String[] {"schema/table"});

        for (DBPDataSourceContainer target : List.of(comparisonCopy, original)) {
            settings.saveSettingsToDataSource(target);
            Mockito.verify(target).setExtensionModel(AIContextSettingsDataSource.AI_DS_EXTENSION, settings.settings);
            Mockito.verify(target, Mockito.never()).persistConfiguration();
        }

        Mockito.verify(workingCopy, Mockito.never()).setExtensionModel(Mockito.anyString(), Mockito.any());
        Mockito.verify(workingCopy, Mockito.never()).persistConfiguration();
    }

    @Test
    public void datasourceDefaultsAfterResetAndExplicitNullScope() {
        AIContextSettingsDataSource settings = createDataSourceSettings(Map.of("scope", "CURRENT_SCHEMA"));

        settings.loadSettingsFromMap(Map.of());
        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATASOURCE, settings.getScope());

        settings.loadSettingsFromMap(Collections.singletonMap("scope", null));
        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATASOURCE, settings.getScope());
    }

    @Test
    public void datasourcePreservesExplicitScopes() {
        for (AIDatabaseScope scope : AIDatabaseScope.values()) {
            AIContextSettingsDataSource settings = createDataSourceSettings(Map.of("scope", scope.name()));

            Assertions.assertEquals(scope, settings.getScope());
        }
    }

    @Test
    public void initializesUnsetScopeWithoutInspectingConnectionOrExecutionContext() {
        AIContextSettings settings = new TestContextSettings();
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        DBCExecutionContext executionContext = Mockito.mock(DBCExecutionContext.class);
        Assertions.assertNull(settings.getScope());

        AIUtils.updateScopeSettingsIfNeeded(settings, container, executionContext);

        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATASOURCE, settings.getScope());
        Mockito.verifyNoInteractions(container, executionContext);
    }

    @Test
    public void defaultInitializationPreservesExplicitScopesAndCustomObjects() {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        for (AIDatabaseScope scope : AIDatabaseScope.values()) {
            AIContextSettings settings = new TestContextSettings();
            settings.setScope(scope);
            settings.setCustomObjectIds(new String[] {"schema/table"});

            AIUtils.updateScopeSettingsIfNeeded(settings, container, null);

            Assertions.assertEquals(scope, settings.getScope());
            Assertions.assertArrayEquals(new String[] {"schema/table"}, settings.getCustomObjectIds());
        }
    }

    @Test
    public void conversationInheritsCustomDatasourceScope() {
        AIContextSettingsDataSource dataSourceSettings = createDataSourceSettings(Map.of(
            "scope", "CUSTOM",
            "objects", List.of("schema/table")
        ));
        AIContextSettingsChatConversation settings = createConversationSettings(dataSourceSettings);
        Assertions.assertNull(settings.getScope());

        settings.loadDataSourceDefaults();

        Assertions.assertEquals(AIDatabaseScope.CUSTOM, settings.getScope());
        Assertions.assertArrayEquals(new String[] {"schema/table"}, settings.getCustomObjectIds());
    }

    @Test
    public void conversationInheritsGlobalDefaultButPreservesExplicitScope() {
        AIContextSettingsDataSource dataSourceSettings = createDataSourceSettings(Map.of());
        AIContextSettingsChatConversation settings = createConversationSettings(dataSourceSettings);

        settings.loadDataSourceDefaults();
        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATASOURCE, settings.getScope());

        settings.setScope(AIDatabaseScope.CURRENT_SCHEMA);
        settings.loadDataSourceDefaults();
        Assertions.assertEquals(AIDatabaseScope.CURRENT_SCHEMA, settings.getScope());
    }

    @NotNull
    private AIContextSettingsDataSource createDataSourceSettings(@NotNull Map<String, Object> config) {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(container.getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION)).thenReturn(config);
        Mockito.when(container.getExtensionModel(
            AIContextSettingsDataSource.AI_DS_EXTENSION, AIContextSettings.PersistentSettings.class))
            .thenReturn(JSONUtils.convertMapToObject(config, AIContextSettings.PersistentSettings.class));
        return new AIContextSettingsDataSource(container);
    }

    @NotNull
    private AIContextSettingsChatConversation createConversationSettings(@NotNull AIContextSettingsDataSource dataSourceSettings) {
        AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
        Mockito.when(conversation.getDataSource()).thenReturn(dataSourceSettings.getDataSourceContainer());
        return new AIContextSettingsChatConversation(Mockito.mock(AIChatSession.class), conversation);
    }

    @Test
    public void dataReadingPermissionIsCopiedWithoutChangingCachedSettings() {
        try (var preferences = Mockito.mockConstruction(BundlePreferenceStore.class)) {
            AIContextSettings.PersistentSettings cached = new AIContextSettings.PersistentSettings();
            cached.dataReadingAllowed = false;
            DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
            Mockito.when(container.getExtensionModel(
                AIContextSettingsDataSource.AI_DS_EXTENSION, AIContextSettings.PersistentSettings.class)).thenReturn(cached);
            AIContextSettingsDataSource settings = new AIContextSettingsDataSource(container);
            Assertions.assertEquals(false, settings.getDataReadingAllowed());
            settings.setDataReadingAllowed(true);
            Assertions.assertEquals(false, cached.dataReadingAllowed);
            Assertions.assertEquals(false, new AIContextSettingsDataSource(container).getDataReadingAllowed());
        }
    }

    @Test
    public void dataReadingInheritsLiveGlobalPreferenceUnlessOverridden() {
        AIContextSettings settings = new TestContextSettings();
        var store = new SimplePreferenceStore() {
            @Override
            public void save() {
            }
        };
        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        Mockito.when(platform.getPreferenceStore()).thenReturn(store);
        try (MockedStatic<DBWorkbench> workbench = Mockito.mockStatic(
            DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            Assertions.assertNull(settings.getDataReadingAllowed());
            Assertions.assertTrue(settings.isDataReadingAllowed());
            store.setValue(AIConstants.AI_ALLOW_DATA_READING, false);
            Assertions.assertFalse(settings.isDataReadingAllowed());
            settings.setDataReadingAllowed(true);
            Assertions.assertTrue(settings.isDataReadingAllowed());
            store.setValue(AIConstants.AI_ALLOW_DATA_READING, true);
            settings.setDataReadingAllowed(false);
            Assertions.assertFalse(settings.isDataReadingAllowed());
            settings.setDataReadingAllowed(null);
            Assertions.assertTrue(settings.isDataReadingAllowed());
            store.setValue(AIConstants.AI_ALLOW_DATA_READING, false);
            Assertions.assertFalse(settings.isDataReadingAllowed());
        }
    }

    @Test
    public void dataReadingPermissionSurvivesBothSerializationFormats() {
        for (Boolean allowed : new Boolean[] {null, true, false}) {
            AIContextSettings original = new TestContextSettings();
            original.setDataReadingAllowed(allowed);
            original.setMetaTransferConfirmed(true);
            AIContextSettings copy = new TestContextSettings();
            copy.loadSettingsFromMap(original.saveSettingsToMap());
            Assertions.assertEquals(allowed, copy.getDataReadingAllowed());
            Assertions.assertTrue(original.equalsSettings(copy));
            copy.loadSettingsFromString(original.saveSettingsToString());
            Assertions.assertEquals(allowed, copy.getDataReadingAllowed());
            Assertions.assertTrue(copy.isMetaTransferConfirmed());
            copy.setDataReadingAllowed(Boolean.TRUE.equals(allowed) ? false : true);
            Assertions.assertFalse(original.equalsSettings(copy));
        }
        AIContextSettings legacy = new TestContextSettings();
        legacy.loadSettingsFromMap(Map.of("confirmed", true));
        Assertions.assertNull(legacy.getDataReadingAllowed());
    }

    @Test
    public void confirmationSavesPermissionToConnectionWithoutStaleConversationOverwrites() throws Exception {
        try (var preferences = Mockito.mockConstruction(BundlePreferenceStore.class)) {
            DBPDataSourceContainer connection = Mockito.mock(DBPDataSourceContainer.class);
            Map<String, Object> config = new HashMap<>(Map.of("dataReadingAllowed", true));
            Mockito.when(connection.getExtensionModel(
                Mockito.eq(AIContextSettingsDataSource.AI_DS_EXTENSION), Mockito.any()))
                .thenAnswer(invocation -> JSONUtils.convertMapToObject(config, invocation.getArgument(1)));
            Mockito.doAnswer(invocation -> {
                Map<String, Object> updated = JSONUtils.convertObjectToMap(invocation.getArgument(1));
                config.clear();
                config.putAll(updated);
                return null;
            }).when(connection).setExtensionModel(Mockito.eq(AIContextSettingsDataSource.AI_DS_EXTENSION), Mockito.any());
            AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
            Mockito.when(conversation.getDataSource()).thenReturn(connection);
            AIContextSettingsChatConversation settings = new AIContextSettingsChatConversation(
                Mockito.mock(AIChatSession.class), conversation);
            Assertions.assertEquals(true, settings.getDataReadingAllowed());
            settings.loadDataSourceDefaults();
            settings.setMetaTransferConfirmed(true);
            settings.setDataReadingAllowed(false);
            settings.saveSettings();
            Assertions.assertEquals(false, new AIContextSettingsDataSource(connection).getDataReadingAllowed());
            // A later connection change must survive an unrelated conversation save.
            config.put("dataReadingAllowed", true);
            settings.saveSettings();
            Assertions.assertEquals(true, new AIContextSettingsDataSource(connection).getDataReadingAllowed());
            // Explicitly returning to inheritance must also be persisted.
            settings.setDataReadingAllowed(null);
            settings.saveSettings();
            Assertions.assertNull(new AIContextSettingsDataSource(connection).getDataReadingAllowed());
        }
    }

    private static class TestContextSettings extends AIContextSettings {
        @Nullable
        @Override
        public DBPDataSourceContainer getDataSourceContainer() {
            return null;
        }

        @Override
        public void saveSettings() {
        }
    }
}
