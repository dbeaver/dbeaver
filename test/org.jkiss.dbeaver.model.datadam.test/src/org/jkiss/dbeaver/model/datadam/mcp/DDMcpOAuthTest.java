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
package org.jkiss.dbeaver.model.datadam.mcp;

import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Operation;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Request;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Status;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.ai.AIFunctionDescriptor;
import org.jkiss.dbeaver.model.ai.AIFunctionPurpose;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverLoader;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpAiFunctionCatalog;
import org.jkiss.utils.oauth.code.OAuthBrowserSession;
import org.jkiss.utils.oauth.code.OAuthCodeHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

class DDMcpOAuthTest {
    @Test
    void oauthUsesConfiguredClientAndBindsTheConnectedSession() throws Exception {
        var source = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(source.getId()).thenReturn("source");
        Mockito.when(source.getRegistry()).thenReturn(Mockito.mock(DBPDataSourceRegistry.class));
        Mockito.when(source.getConnectionConfiguration()).thenReturn(new DBPConnectionConfiguration());
        var driver = Mockito.mock(DBPDriver.class);
        var loader = Mockito.mock(DBPDriverLoader.class);
        Mockito.when(source.getDriver()).thenReturn(driver);
        Mockito.when(driver.getDriverLoader(source)).thenReturn(loader);
        Mockito.when(loader.isDriverInstalled()).thenReturn(true);
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        Mockito.when(catalog.getAllowedConnection("project", "source")).thenReturn(
            new DDMcpConnectionCatalog.AvailableConnection(Mockito.mock(DBPProject.class), source, true));
        var handler = OAuthCodeHandler.builder().withClientId("configured-client").withSecretId("configured-secret")
            .withAuthUrl("https://provider.example.org/login").withTokenUrl("https://provider.example.org/token").build();
        Mockito.when(source.isCredentialsSaved()).thenReturn(true);
        Mockito.when(source.connect(Mockito.any(), Mockito.eq(true), Mockito.eq(false))).thenAnswer(call -> {
            Assertions.assertNotNull(OAuthBrowserSession.current());
            try {
                handler.authorize();
                throw new AssertionError("The first connection must request browser authorization");
            } catch (IOException e) {
                throw new DBException("Driver requested OAuth", e);
            }
        });
        var function = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(function.getPurpose()).thenReturn(AIFunctionPurpose.ALL);
        var tools = Mockito.mock(DDMcpAiFunctionCatalog.class);
        Mockito.when(tools.getFunction("query")).thenReturn(function);
        try (var catalogs = Mockito.mockStatic(DDMcpConnectionCatalog.class);
             var functions = Mockito.mockStatic(DDMcpAiFunctionCatalog.class)) {
            catalogs.when(DDMcpConnectionCatalog::getInstance).thenReturn(catalog);
            functions.when(DDMcpAiFunctionCatalog::getInstance).thenReturn(tools);
            try (var service = new DDMcpDesktopFunctionService()) {
                var tool = new DDMcpFunctionCall("query", Map.of("projectId", "project", "datasourceId", "source"),
                    null, "client", null);
                var challenge = DDMcpDatabaseAuthentication.readChallenge(service.callFunction(tool));
                Assertions.assertNotNull(challenge);
                Assertions.assertTrue(challenge.authenticatedResume());
                Assertions.assertNull(OAuthBrowserSession.current());
                Assertions.assertEquals(challenge, DDMcpDatabaseAuthentication.readChallenge(service.callFunction(tool)));
                Mockito.verify(source).connect(Mockito.any(), Mockito.eq(true), Mockito.eq(false));
                var id = challenge.databaseAuthenticationRequestId();
                var lookup = Request.describe("query", id);
                var auth = service.authenticateDatabase(lookup).authentication();
                Assertions.assertEquals(DDMcpDatabaseAuthentication.Authentication.redirect("provider.example.org", null), auth);
                Assertions.assertEquals(Status.EXPIRED, service.authenticateDatabase(Request.submit("query", id, "native",
                    Map.of("userName", "user", "userPassword", "password"))).status());
                String state = UUID.randomUUID().toString();
                String callback = "https://account.example.org/callback";
                var start = new Request(null, "query", id, Map.of("state", state, "redirectUri", callback), Operation.START_OAUTH);
                var url = service.authenticateDatabase(start).authentication().authorizationUrl();
                var cancel = new Request(null, "query", id, Map.of("state", UUID.randomUUID().toString()), Operation.CANCEL_OAUTH);
                Assertions.assertEquals(Status.EXPIRED, service.authenticateDatabase(cancel).status());
                Assertions.assertTrue(url.contains("client_id=configured-client"));
                Assertions.assertFalse(url.contains("configured-secret"));
                Mockito.when(source.connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.eq(id))).thenAnswer(call -> {
                    var oauth = Assertions.assertInstanceOf(DBPAuthInfo.OAuth.class, call.getArgument(1));
                    try (var ignored = OAuthBrowserSession.bind(oauth.getBrowser())) {
                        Assertions.assertEquals("code", handler.authorize((code, verifier, uri) -> code, () -> false));
                    }
                    Mockito.when(source.isConnected()).thenReturn(true);
                    Mockito.when(source.getConnectionAuthId()).thenReturn(id);
                    return true;
                });
                var finish = new Request(null, "query", id, Map.of("state", state, "code", "code"), Operation.COMPLETE_OAUTH);
                Assertions.assertEquals(Status.CONNECTED, service.authenticateDatabase(finish).status());
                Assertions.assertEquals(Status.CONNECTED, service.authenticateDatabase(lookup).status());
                Mockito.verify(source).connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.eq(id));
                Assertions.assertNull(OAuthBrowserSession.current());
            }
        }
    }
}
