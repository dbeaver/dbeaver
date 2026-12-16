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
package org.jkiss.dbeaver.model.ai.engine;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.ai.AIConfigurationProfile;

import java.util.List;

public interface AIEngineProperties {

    int DEFAULT_TIMEOUT = 30;

    boolean isGlobal();

    void setGlobal(boolean global);

    @Nullable
    String getModel();

    @Nullable
    default String getEffectiveModel() {
        return getModel();
    }

    default boolean isUseEnvVariables() {
        return false;
    }

    default void setUseEnvVariables(boolean useEnvVariables) {
    }

    @NotNull
    default List<String> getEnvironmentVariables() {
        return List.of();
    }

    @Nullable
    default String getModelDisplayName() {
        return getEffectiveModel();
    }

    default boolean isModelSelectionSupported() {
        return true;
    }

    /**
     * The public catalog provider for model suggestions in the profile editor, or {@code null} if none is available.
     */
    @Nullable
    default String getProfileModelCatalogProviderId() {
        return null;
    }

    /**
     * Whether the profile editor may explicitly request models from a saved endpoint instead of the public catalog.
     */
    default boolean supportsProfileModelDiscoveryFromEndpoint() {
        return false;
    }

    default void setModel(@NotNull String model) throws DBException {
        throw new DBException("This AI engine does not support model selection");
    }

    default void selectModel(@NotNull AIModel model) throws DBException {
        setModel(model.name());
    }

    @Nullable
    Integer getContextWindowSize();

    @Nullable
    default Integer getEffectiveContextWindowSize() {
        return getContextWindowSize();
    }

    double getTemperature();

    @Nullable
    default Double getRequestTemperature() {
        return getTemperature();
    }

    // Checks that properties have all required values
    boolean isValidConfiguration();

    boolean isLoggingEnabled();

    void setLoggingEnabled(boolean loggingEnabled);

    int getTimeout();

    void setTimeout(int timeout);

    default void clearUserCredentials() {
    }

    void resolveSecrets(@NotNull AIConfigurationProfile profile) throws DBException;

    void saveSecrets(@NotNull AIConfigurationProfile profile) throws DBException;

    void deleteSecrets(@NotNull AIConfigurationProfile profile) throws DBException;

}
