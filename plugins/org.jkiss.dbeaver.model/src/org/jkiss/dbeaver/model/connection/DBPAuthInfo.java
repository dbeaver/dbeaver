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
package org.jkiss.dbeaver.model.connection;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNativeCredentials;
import org.jkiss.utils.oauth.code.OAuthBrowserSession;

import java.util.Map;

/**
 * Auth info
 */
public class DBPAuthInfo {
    private String userName;
    private String userPassword;
    private boolean savePassword;

    public DBPAuthInfo() {
    }

    public DBPAuthInfo(String userName, String userPassword, boolean savePassword) {
        this.userName = userName;
        this.userPassword = userPassword;
        this.savePassword = savePassword;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getUserPassword() {
        return userPassword;
    }

    public void setUserPassword(String userPassword) {
        this.userPassword = userPassword;
    }

    public boolean isSavePassword() {
        return savePassword;
    }

    public void setSavePassword(boolean savePassword) {
        this.savePassword = savePassword;
    }

    /** Resume the saved authentication configuration with a single browser authorization. */
    public static final class OAuth extends DBPAuthInfo {
        private final OAuthBrowserSession browser;

        public OAuth(@NotNull OAuthBrowserSession browser) {
            this.browser = browser;
        }

        @NotNull
        public OAuthBrowserSession getBrowser() {
            return browser;
        }
    }

    /** Explicit credentials for a specific authentication model, scoped to a single connection. */
    public static final class Model extends DBPAuthInfo {
        private final String modelId;
        private final Map<String, String> properties;

        public Model(@NotNull String modelId, @NotNull Map<String, String> properties) {
            super(properties.get(AuthModelDatabaseNativeCredentials.PROP_USER_NAME),
                properties.get(AuthModelDatabaseNativeCredentials.PROP_USER_PASSWORD), false);
            this.modelId = modelId;
            this.properties = Map.copyOf(properties);
        }

        @NotNull
        public String getModelId() {
            return modelId;
        }

        @NotNull
        public Map<String, String> getProperties() {
            return properties;
        }
    }
}
