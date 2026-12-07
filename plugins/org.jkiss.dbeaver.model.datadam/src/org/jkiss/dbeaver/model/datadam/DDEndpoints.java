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
package org.jkiss.dbeaver.model.datadam;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamProtocol;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;

import java.net.URI;

/**
 * Remote DataDam endpoints used for login, project synchronization and tracking.
 */
public final class DDEndpoints {
    public static final String BASE_DD_HOST = /*<DD-PROD-URL*/"datadam.cloud"/*/>*/;
    public static final String DATADAM_DOCS_URL = "https://docs." + BASE_DD_HOST + "/";
    public static final String SHARED_PROJECTS_PATH = "/shared-projects";
    private static final String ACCOUNT_URL = System.getProperty(
        "dbeaver.datadam.account.url", "https://account." + BASE_DD_HOST);
    private static final String SSO_URL = System.getProperty(
        "dbeaver.datadam.sso.url", "https://sso." + BASE_DD_HOST);
    private static final String STORAGE_URL = System.getProperty(
        "dbeaver.datadam.storage.url", "https://dbeaver-storage." + BASE_DD_HOST);
    private static final String AI_URL = System.getProperty(
        "dbeaver.datadam.ai.url", "https://ai." + BASE_DD_HOST + "/v1/");
    private static final String REMOTE_DAM_URL = System.getProperty(
        "dbeaver.datadam.remote.url", "wss://dam." + BASE_DD_HOST + DDRemoteDamProtocol.WEBSOCKET_PATH);

    private DDEndpoints() {
    }

    @NotNull
    public static String getAccountBaseUrl() {
        return ACCOUNT_URL;
    }

    @NotNull
    public static String getSsoBaseUrl() {
        return SSO_URL;
    }

    @NotNull
    public static String getStorageBaseUrl() {
        return STORAGE_URL;
    }

    @NotNull
    public static String getAiBaseUrl() {
        return AI_URL;
    }

    @NotNull
    public static String getRemoteDamWebSocketUrl() {
        return REMOTE_DAM_URL;
    }

    public static void requireSecureWebSocketTransport(@NotNull URI url) throws DBException {
        if (url.getHost() == null || url.getUserInfo() != null || url.getRawQuery() != null || url.getRawFragment() != null
            || url.getPort() == 0 || url.getPort() > 65535 || url.getRawAuthority().endsWith(":")
            || !DDRemoteDamProtocol.WEBSOCKET_PATH.equals(url.getRawPath())
            || !("wss".equalsIgnoreCase(url.getScheme()) || "ws".equalsIgnoreCase(url.getScheme())
                && ("localhost".equalsIgnoreCase(url.getHost()) || "127.0.0.1".equals(url.getHost())))) {
            throw new DBException("Expected a WSS DataDam /ws URL (WS is allowed on loopback only)");
        }
    }

    public static void requireSecureTransport(@NotNull URI url) throws DBException {
        if (url.getHost() == null || url.getUserInfo() != null
            || !("https".equals(url.getScheme()) || "http".equals(url.getScheme())
                && ("localhost".equals(url.getHost()) || "127.0.0.1".equals(url.getHost())))) {
            throw new DBException("Expected an HTTPS DataDam URL (HTTP is allowed on loopback only)");
        }
    }
}
