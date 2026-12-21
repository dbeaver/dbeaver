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

import org.eclipse.core.expressions.PropertyTester;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.config.ProductConfigFeatureAvailabilityTester;
import org.jkiss.dbeaver.model.config.ProductConfigFeatureTester;
import org.jkiss.dbeaver.model.config.ProductConfigRegistry;
import org.jkiss.dbeaver.model.impl.GlobalPropertyTester;
import org.jkiss.dbeaver.model.impl.config.ProductConfigUtils;

public final class AIProductConfigFeatureTester extends PropertyTester
    implements ProductConfigFeatureTester, ProductConfigFeatureAvailabilityTester {
    private static final Log log = Log.getLog(AIProductConfigFeatureTester.class);
    private static final String AI_FEATURE_ID = "ai";
    private static final String AI_DISABLED_PROPERTY = "ai.disabled";
    private static final String AI_DISABLED_ENV_VARIABLE = "DBEAVER_AI_DISABLED";
    private static final GlobalPropertyTester GLOBAL_PROPERTY_TESTER = new GlobalPropertyTester();

    @NotNull
    @Override
    public Enablement isFeatureEnabled() {
        try {
            if (AISettingsManager.isConfigExists() &&
                AISettingsManager.getInstance().getSettings().isAiDisabled()
            ) {
                return Enablement.EXPLICITLY_DISABLED;
            }
        } catch (DBException e) {
            log.error("Error checking AI feature enablement", e);
        }
        return Enablement.UNDEFINED;
    }

    public static boolean isEnabledByPolicy() {
        if (!isAllowedByGlobalSettings()) {
            return false;
        }
        if (!ProductConfigUtils.isAvailable()) {
            return true;
        }
        var registry = ProductConfigRegistry.getInstance();
        return registry.getFeatures().stream()
            .anyMatch(feature -> AI_FEATURE_ID.equals(feature.getId()) && registry.isFeatureEnabled(feature));
    }

    @Override
    public boolean test(
        @Nullable Object receiver,
        @NotNull String property,
        @NotNull Object[] args,
        @Nullable Object expectedValue
    ) {
        return "enabledByPolicy".equals(property) && isEnabledByPolicy();
    }

    @Override
    public boolean isFeatureAvailable() {
        return isAllowedByGlobalSettings();
    }

    private static boolean isAllowedByGlobalSettings() {
        return !GLOBAL_PROPERTY_TESTER.test(
            null,
            GlobalPropertyTester.PROP_HAS_PREFERENCE,
            new Object[0],
            AI_DISABLED_PROPERTY
        ) && !GLOBAL_PROPERTY_TESTER.test(
            null,
            GlobalPropertyTester.PROP_HAS_ENV_VARIABLE,
            new Object[0],
            AI_DISABLED_ENV_VARIABLE
        );
    }
}
