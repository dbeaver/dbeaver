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
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
    public void legacyObjectPathsSurviveJsonAndMapRoundTrips() {
        AIContextSettings settings = new TestContextSettings();
        String[] objects = {
            "com_clickhouse-test/database",
            "connection/schema/table with spaces",
            "connection/schema/table,part",
            "connection/schema/table[1]#;=\"\\"
        };

        settings.loadSettingsFromString("{confirmed=true, mcpEnabled=true, datadamMcpEnabled=true, "
            + "scope=CURRENT_DATABASE, objects=" + List.of(objects) + "}");

        Assertions.assertTrue(settings.isMetaTransferConfirmed());
        Assertions.assertTrue(settings.isMcpEnabled());
        Assertions.assertTrue(settings.isDatadamMcpEnabled());
        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATABASE, settings.getScope());
        Assertions.assertArrayEquals(objects, settings.getCustomObjectIds());

        AIContextSettings reloaded = new TestContextSettings();
        reloaded.loadSettingsFromString(settings.saveSettingsToString());
        Assertions.assertTrue(settings.equalsSettings(reloaded));
        reloaded.loadSettingsFromMap(settings.saveSettingsToMap());
        Assertions.assertTrue(settings.equalsSettings(reloaded));
    }

    @Test
    public void legacyObjectsCanBeEmptyOrPrecedeOtherSettings() {
        AIContextSettings settings = new TestContextSettings();
        settings.loadSettingsFromString("{objects=[connection/schema/table], confirmed=true, scope=CUSTOM}");
        Assertions.assertArrayEquals(new String[] {"connection/schema/table"}, settings.getCustomObjectIds());
        Assertions.assertTrue(settings.isMetaTransferConfirmed());
        Assertions.assertEquals(AIDatabaseScope.CUSTOM, settings.getScope());

        settings.loadSettingsFromString("{confirmed=true, objects=[], mcpEnabled=true}");
        Assertions.assertArrayEquals(new String[0], settings.getCustomObjectIds());
        Assertions.assertTrue(settings.isMetaTransferConfirmed());
        Assertions.assertTrue(settings.isMcpEnabled());
    }

    @Test
    public void jsonObjectPathsAreNotInterpretedAsLegacySettings() {
        AIContextSettings settings = new TestContextSettings();
        settings.setMetaTransferConfirmed(true);
        settings.setScope(AIDatabaseScope.CUSTOM);
        settings.setCustomObjectIds(new String[] {"connection/schema/table, objects=[name]"});

        AIContextSettings reloaded = new TestContextSettings();
        reloaded.loadSettingsFromString(settings.saveSettingsToString());

        Assertions.assertTrue(settings.equalsSettings(reloaded));
    }

    @Test
    public void datasourceLoadsAndSavesLegacyObjectPathsWithoutGenericExtensionParsing() {
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        String legacy = "{confirmed=true, mcpEnabled=true, scope=CURRENT_DATABASE, "
            + "objects=[com_clickhouse-test/database, connection/schema/table]}";
        Mockito.when(container.getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION)).thenReturn(legacy);

        AIContextSettingsDataSource settings = new AIContextSettingsDataSource(container);

        Assertions.assertTrue(settings.isMetaTransferConfirmed());
        Assertions.assertTrue(settings.isMcpEnabled());
        Assertions.assertEquals(AIDatabaseScope.CURRENT_DATABASE, settings.getScope());
        Assertions.assertArrayEquals(
            new String[] {"com_clickhouse-test/database", "connection/schema/table"}, settings.getCustomObjectIds());
        AIContextSettingsDataSource readAgain = new AIContextSettingsDataSource(container);
        Assertions.assertTrue(settings.equalsSettings(readAgain));
        Mockito.verify(container, Mockito.never()).getExtensionModel(Mockito.anyString(), Mockito.any());
        Mockito.verify(container, Mockito.never()).setExtensionModel(Mockito.anyString(), Mockito.any());
        Mockito.verify(container, Mockito.never()).persistConfiguration();

        settings.saveSettings();

        ArgumentCaptor<AIContextSettings.PersistentSettings> saved = ArgumentCaptor.forClass(AIContextSettings.PersistentSettings.class);
        Mockito.verify(container).setExtensionModel(Mockito.eq(AIContextSettingsDataSource.AI_DS_EXTENSION), saved.capture());
        Mockito.verify(container).persistConfiguration();
        Map<String, Object> savedConfig = JSONUtils.convertObjectToMap(saved.getValue());
        Mockito.when(container.getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION)).thenReturn(savedConfig);
        Mockito.when(container.getExtensionModel(
            AIContextSettingsDataSource.AI_DS_EXTENSION, AIContextSettings.PersistentSettings.class))
            .thenReturn(JSONUtils.convertMapToObject(savedConfig, AIContextSettings.PersistentSettings.class));
        AIContextSettingsDataSource reloaded = new AIContextSettingsDataSource(container);
        Assertions.assertTrue(settings.equalsSettings(reloaded));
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

    @Test
    public void conversationScopeChangesPreserveConnectionSettings() throws Exception {
        AIContextSettingsDataSource dataSourceSettings = createDataSourceSettings(Map.of(
            "confirmed", true,
            "mcpEnabled", true,
            "datadamMcpEnabled", true,
            "dataReadingAllowed", false,
            "scope", "CUSTOM",
            "objects", List.of("schema/table")
        ));
        AIChatSession session = Mockito.mock(AIChatSession.class);
        AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
        Mockito.when(conversation.getDataSource()).thenReturn(dataSourceSettings.getDataSourceContainer());
        AIContextSettingsChatConversation settings = new AIContextSettingsChatConversation(session, conversation);
        Assertions.assertTrue(settings.isMetaTransferConfirmed());
        settings.setScope(dataSourceSettings.getScope());
        settings.setCustomObjectIds(dataSourceSettings.getCustomObjectIds());

        for (AIDatabaseScope scope : AIDatabaseScope.values()) {
            settings.setScope(scope);
            settings.saveSettings();
            Assertions.assertTrue(dataSourceSettings.equalsSettings(
                new AIContextSettingsDataSource(dataSourceSettings.getDataSourceContainer())));
        }

        Mockito.verify(dataSourceSettings.getDataSourceContainer(), Mockito.never())
            .setExtensionModel(Mockito.anyString(), Mockito.any());
        Mockito.verify(dataSourceSettings.getDataSourceContainer(), Mockito.never()).persistConfiguration();
        Mockito.verify(session, Mockito.times(AIDatabaseScope.values().length))
            .saveConversationSettings(Mockito.any(), Mockito.same(conversation));
    }

    @Test
    public void conversationScopeSavesDoNotOverwriteNewerConnectionConfirmation() throws Exception {
        for (boolean confirmed : new boolean[] {false, true}) {
            AIContextSettingsDataSource dataSourceSettings = createDataSourceSettings(Map.of("confirmed", confirmed));
            AIContextSettingsChatConversation settings = createConversationSettings(dataSourceSettings);
            settings.loadDataSourceDefaults();
            DBPDataSourceContainer connection = dataSourceSettings.getDataSourceContainer();
            AIContextSettings.PersistentSettings updated = new AIContextSettings.PersistentSettings();
            updated.confirmed = !confirmed;
            Mockito.when(connection.getExtensionModel(
                AIContextSettingsDataSource.AI_DS_EXTENSION, AIContextSettings.PersistentSettings.class)).thenReturn(updated);

            settings.setScope(AIDatabaseScope.CURRENT_SCHEMA);
            settings.saveSettings();

            Assertions.assertEquals(!confirmed, new AIContextSettingsDataSource(connection).isMetaTransferConfirmed());
            Mockito.verify(connection, Mockito.never()).setExtensionModel(Mockito.anyString(), Mockito.any());
            Mockito.verify(connection, Mockito.never()).persistConfiguration();
        }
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
            Assertions.assertTrue(AIContextSettings.isDataReadingAllowedByDefault());
            Assertions.assertTrue(settings.isDataReadingAllowed());
            store.setValue(AIConstants.AI_ALLOW_DATA_READING, false);
            Assertions.assertFalse(settings.isDataReadingAllowed());
            Assertions.assertNull(settings.getDataReadingAllowed());
            settings.setDataReadingAllowed(true);
            Assertions.assertFalse(AIContextSettings.isDataReadingAllowedByDefault());
            Assertions.assertTrue(settings.isDataReadingAllowed());
            store.setValue(AIConstants.AI_ALLOW_DATA_READING, true);
            settings.setDataReadingAllowed(false);
            Assertions.assertTrue(AIContextSettings.isDataReadingAllowedByDefault());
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
        settings.setMetaTransferConfirmed(false);
        settings.saveSettings();
        Assertions.assertFalse(new AIContextSettingsDataSource(connection).isMetaTransferConfirmed());
        settings.setMetaTransferConfirmed(true);
        settings.saveSettings();
        Assertions.assertTrue(new AIContextSettingsDataSource(connection).isMetaTransferConfirmed());
        // Changing only data-reading permission must not restore a revoked AI confirmation.
        config.put("confirmed", false);
        settings.setDataReadingAllowed(false);
        settings.saveSettings();
        Assertions.assertFalse(new AIContextSettingsDataSource(connection).isMetaTransferConfirmed());
        Assertions.assertEquals(false, new AIContextSettingsDataSource(connection).getDataReadingAllowed());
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
