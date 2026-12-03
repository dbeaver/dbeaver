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
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.impl.preferences.BundlePreferenceStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@ResourceLock(AIConstants.POLICY_AI_SETTINGS_LOCKED)
class AISettingsPolicyTest {
    private String previousPolicy;

    @BeforeEach
    void setUp() {
        previousPolicy = System.getProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED);
        System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "false");
    }

    @AfterEach
    void tearDown() {
        if (previousPolicy == null) {
            System.clearProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED);
        } else {
            System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, previousPolicy);
        }
    }

    @Test
    void readsPolicyThroughApplicationPolicyProvider() {
        assertFalse(AISettingsPolicy.isLocked());
        System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "true");
        assertTrue(AISettingsPolicy.isLocked());
    }

    @Test
    void preservesConfiguredToolRestrictionsButAllowsEncryptionChanges() {
        AIToolbox toolbox = Mockito.mock(AIToolbox.class);
        Mockito.when(toolbox.getToolboxId()).thenReturn(AIConstants.INTERNAL_TOOLBOX_ID);
        AIFunctionDescriptor function = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(function.getId()).thenReturn("readTableData");
        Mockito.when(function.isEnabledByDefault()).thenReturn(true);
        Mockito.when(function.getDefaultAllowMode()).thenReturn(AIFunctionAllowMode.ASK);
        System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "true");
        AIFunctionSettings loaded = JSONUtils.GSON.fromJson("""
            {"enabled":false,"functions":{"db":{"enabled":false,"df":["readTableSampleRows"]}}}
            """, AIFunctionSettings.class);
        loaded.finishSettingsLoading();
        AIFunctionSettings.ToolboxSettings settings = loaded.getToolboxSettings(toolbox);

        loaded.setFunctionsEnabled(true);
        settings.setEnabled(true);
        settings.setFunctionEnabled(function, true);
        settings.setFunctionAllowMode(function, AIFunctionAllowMode.ALWAYS_ALLOW);
        settings.setEnabledFunctions(Set.of("readTableData"));
        settings.setDisabledFunctions(Set.of());
        settings.setAlwaysAllowedFunctions(Set.of("readTableData"));
        settings.setAskFunctions(Set.of("anotherFunction"));
        loaded.setMcpConfigEncrypted(true);

        assertFalse(loaded.isFunctionsEnabled());
        assertFalse(settings.isEnabled());
        assertFalse(settings.isFunctionEnabled(function));
        assertEquals(Set.of("readTableData"), settings.getDisabledFunctions());
        assertTrue(settings.getEnabledFunctions().isEmpty());
        assertTrue(settings.getAlwaysAllowedFunctions().isEmpty());
        assertTrue(settings.getAskFunctions().isEmpty());
        assertEquals(AIFunctionAllowMode.ASK, settings.getFunctionAllowMode(function));
        assertTrue(loaded.isMcpConfigEncrypted());

        System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "false");
        loaded.setFunctionsEnabled(true);
        settings.setEnabled(true);
        settings.setFunctionEnabled(function, true);
        settings.setFunctionAllowMode(function, AIFunctionAllowMode.ALWAYS_ALLOW);
        assertTrue(loaded.isFunctionsEnabled());
        assertTrue(settings.isEnabled());
        assertTrue(settings.isFunctionEnabled(function));
        assertEquals(AIFunctionAllowMode.ALWAYS_ALLOW, settings.getFunctionAllowMode(function));
    }

    @Test
    void preservesConnectionRestrictionsWhileSavingDatadamMcp() {
        try (var preferences = Mockito.mockConstruction(BundlePreferenceStore.class)) {
            DBPDataSourceContainer connection = restrictedConnection();
            System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "true");
            AIContextSettingsDataSource settings = new AIContextSettingsDataSource(connection);
            assertFalse(settings.isMetaTransferConfirmed());
            assertFalse(settings.isDataReadingAllowed());
            assertEquals(AIDatabaseScope.CUSTOM, settings.getScope());
            assertArrayEquals(new String[] {"safe"}, settings.getCustomObjectIds());

            settings.setMetaTransferConfirmed(true);
            settings.setDataReadingAllowed(true);
            settings.setMcpEnabled(true);
            settings.setDatadamMcpEnabled(true);
            settings.setScope(AIDatabaseScope.CURRENT_DATASOURCE);
            settings.setCustomObjectIds(new String[] {"other"});
            settings.saveSettings();
            var saved = ArgumentCaptor.forClass(AIContextSettings.PersistentSettings.class);
            Mockito.verify(connection).setExtensionModel(Mockito.eq(AIContextSettingsDataSource.AI_DS_EXTENSION), saved.capture());
            assertFalse(saved.getValue().confirmed);
            assertFalse(saved.getValue().dataReadingAllowed);
            assertFalse(saved.getValue().mcpEnabled);
            assertTrue(saved.getValue().datadamMcpEnabled);
            assertEquals(AIDatabaseScope.CUSTOM, saved.getValue().scope);
            assertArrayEquals(new String[] {"safe"}, saved.getValue().objects);
            Mockito.verify(connection).persistConfiguration();

            System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "false");
            settings.saveSettingsToDataSource();
            Mockito.verify(connection, Mockito.times(2)).setExtensionModel(
                Mockito.eq(AIContextSettingsDataSource.AI_DS_EXTENSION), saved.capture());
            assertTrue(saved.getValue().confirmed);
            assertTrue(saved.getValue().dataReadingAllowed);
            assertTrue(saved.getValue().mcpEnabled);
            assertEquals(AIDatabaseScope.CURRENT_DATASOURCE, saved.getValue().scope);
        }
    }

    @Test
    void lockedSessionUsesConnectionPermissionsInsteadOfConversationOverrides() {
        try (var preferences = Mockito.mockConstruction(BundlePreferenceStore.class)) {
            DBPDataSourceContainer connection = restrictedConnection();
            AIChatConversation conversation = Mockito.mock(AIChatConversation.class);
            Mockito.when(conversation.getDataSource()).thenReturn(connection);
            AIChatSession session = Mockito.mock(AIChatSession.class, Mockito.CALLS_REAL_METHODS);
            AIContextSettingsChatConversation custom = new AIContextSettingsChatConversation(session, conversation);
            custom.setMetaTransferConfirmed(true);
            custom.setDataReadingAllowed(true);
            custom.setScope(AIDatabaseScope.CURRENT_DATASOURCE);
            Mockito.when(conversation.getCustomSettings()).thenReturn(custom);
            assertSame(custom, session.getConversationSettings(conversation));

            System.setProperty(AIConstants.POLICY_AI_SETTINGS_LOCKED, "true");
            AIContextSettings effective = session.getConversationSettings(conversation);
            assertInstanceOf(AIContextSettingsDataSource.class, effective);
            assertFalse(effective.isMetaTransferConfirmed());
            assertFalse(effective.isDataReadingAllowed());
            assertEquals(AIDatabaseScope.CUSTOM, effective.getScope());
            assertArrayEquals(new String[] {"safe"}, effective.getCustomObjectIds());
        }
    }
    @NotNull
    private DBPDataSourceContainer restrictedConnection() {
        DBPDataSourceContainer connection = Mockito.mock(DBPDataSourceContainer.class);
        AIContextSettings.PersistentSettings configured = new AIContextSettings.PersistentSettings();
        configured.dataReadingAllowed = false;
        configured.scope = AIDatabaseScope.CUSTOM;
        configured.objects = new String[] {"safe"};
        Mockito.when(connection.getExtensionModel(AIContextSettingsDataSource.AI_DS_EXTENSION,
            AIContextSettings.PersistentSettings.class)).thenReturn(configured);
        return connection;
    }
}
