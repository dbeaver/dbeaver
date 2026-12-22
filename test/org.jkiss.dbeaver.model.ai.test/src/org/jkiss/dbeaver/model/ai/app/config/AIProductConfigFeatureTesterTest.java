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
package org.jkiss.dbeaver.model.ai.app.config;

import org.jkiss.dbeaver.model.ai.AISettings;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.app.DBPApplication;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.config.ProductConfigFeatureDescriptor;
import org.jkiss.dbeaver.model.config.ProductConfigRegistry;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.impl.config.ProductConfigUtils;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import java.util.List;

public class AIProductConfigFeatureTesterTest {

    @ParameterizedTest
    @CsvSource({
        "false, true,  false, false",
        "true,  true,  false, true",
        "true,  false, false, false",
        "true,  true,  true,  false"
    })
    public void testEffectiveAiEnablement(
        boolean productEnabled,
        boolean userEnabled,
        boolean globallyDisabled,
        boolean expected
    ) {
        var inline = Mockito.withSettings().mockMaker("mock-maker-inline");
        var registry = Mockito.mock(ProductConfigRegistry.class, inline);
        var feature = Mockito.mock(ProductConfigFeatureDescriptor.class, inline);
        Mockito.when(feature.getId()).thenReturn("ai");
        Mockito.when(registry.getFeatures()).thenReturn(List.of(feature));
        Mockito.when(registry.isFeatureEnabled(feature)).thenReturn(productEnabled);

        var platform = Mockito.mock(DBPPlatform.class);
        var preferences = Mockito.mock(DBPPreferenceStore.class);
        Mockito.when(platform.getApplication()).thenReturn(Mockito.mock(DBPApplication.class));
        Mockito.when(platform.getPreferenceStore()).thenReturn(preferences);
        Mockito.when(preferences.getString("ai.disabled")).thenReturn(Boolean.toString(globallyDisabled));

        try (var workbench = Mockito.mockStatic(DBWorkbench.class, inline);
             var productConfig = Mockito.mockStatic(ProductConfigUtils.class, inline);
             var registries = Mockito.mockStatic(ProductConfigRegistry.class, inline)) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            productConfig.when(ProductConfigUtils::isAvailable).thenReturn(true);
            registries.when(ProductConfigRegistry::getInstance).thenReturn(registry);

            var settings = JSONUtils.GSON.fromJson("{\"aiDisabled\":" + !userEnabled + "}", AISettings.class);

            try (var settingsManager = Mockito.mockStatic(AISettingsManager.class, inline)) {
                settingsManager.when(AISettingsManager::getStaticSettings).thenReturn(settings);

                Assertions.assertEquals(!userEnabled, settings.isAiDisabled());
                Assertions.assertEquals(productEnabled && !globallyDisabled, AIProductConfigFeatureTester.isEnabledByPolicy());
                Assertions.assertEquals(expected, AIUtils.isAiEnabled());
            }
        }
    }
}
