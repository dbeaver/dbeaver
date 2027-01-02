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
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Request;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.DBPDataSourceProvider;
import org.jkiss.dbeaver.model.DBPEvent;
import org.jkiss.dbeaver.model.access.DBAAuthCredentials;
import org.jkiss.dbeaver.model.access.DBAAuthModel;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverConfigurationType;
import org.jkiss.dbeaver.model.connection.DBPDriverLoader;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNativeCredentials;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.runtime.properties.PropertyCollector;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

class DDMcpDatabaseSessionsTest {
    @Test
    void retryDoesNotExtendTheSignInDeadline() throws Exception {
        var source = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(source.getId()).thenReturn("source");
        var config = nativeConfiguration();
        Mockito.when(source.getConnectionConfiguration()).thenReturn(config);
        var now = new AtomicLong();
        try (var sessions = new DDMcpDatabaseSessions(new DDMcpDatabaseSessions.BrowserSignIns(), now::get)) {
            var requestId = sessions.request("client", "query", "project", source);
            Assertions.assertNotNull(requestId);
            now.set(TimeUnit.MINUTES.toNanos(4));
            Assertions.assertEquals(requestId, sessions.request("client", "metadata", "project", source));

            now.set(TimeUnit.MINUTES.toNanos(5));
            var request = Request.submit("query", requestId, "native", Map.of("userName", "user", "userPassword", "test"));
            var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(request, catalog).status());
            Mockito.verifyNoInteractions(catalog);
            Assertions.assertFalse(sessions.requiresBrowserSignIn("client", "project", "source"));

            var fresh = sessions.request("client", "query", "project", source);
            Assertions.assertNotNull(fresh);
            Assertions.assertNotEquals(requestId, fresh);
        }
    }

    @Test
    void usesTheOriginalConnectionOnlyForTheClientThatRequestedAuthentication() throws Exception {
        var source = Mockito.mock(DBPDataSourceContainer.class);
        var registry = Mockito.mock(DBPDataSourceRegistry.class);
        var original = nativeConfiguration();
        Mockito.when(source.getId()).thenReturn("source");
        Mockito.when(source.getName()).thenReturn("Test connection");
        Mockito.when(source.getRegistry()).thenReturn(registry);
        var driver = Mockito.mock(DBPDriver.class);
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        var authModel = original.getAuthModelDescriptor();
        Mockito.when(authModel.isApplicableTo(driver)).thenReturn(true);
        Mockito.doReturn(AuthModelDatabaseNative.INSTANCE).when(authModel).getInstance();
        Mockito.when(provider.detectConnectionAuthModel(driver, original)).thenReturn(authModel);
        Mockito.when(source.getDriver()).thenReturn(driver);
        var loader = Mockito.mock(DBPDriverLoader.class);
        Mockito.when(driver.getDriverLoader(source)).thenReturn(loader);
        Mockito.when(loader.isDriverInstalled()).thenReturn(true);
        Mockito.when(source.getConnectionConfiguration()).thenReturn(original);
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        var project = Mockito.mock(DBPProject.class);
        Mockito.when(catalog.getAllowedConnection("project", "source")).thenReturn(
            new DDMcpConnectionCatalog.AvailableConnection(project, source, true));

        var browserSignIns = new DDMcpDatabaseSessions.BrowserSignIns();
        var now = new AtomicLong();
        try (var sessions = new DDMcpDatabaseSessions(browserSignIns, now::get)) {
            var requestId = sessions.request("client-a", "query", "project", source);
            Assertions.assertNotNull(requestId);
            Assertions.assertEquals(requestId, sessions.request("client-a", "metadata", "project", source));
            Mockito.when(source.connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.eq(requestId)))
                .thenReturn(false, false).thenAnswer(invocation -> {
                    DBPAuthInfo submitted = invocation.getArgument(1);
                    Assertions.assertEquals("test-user", submitted.getUserName());
                    Assertions.assertEquals("${literal-password}", submitted.getUserPassword());
                    // The driver completes ten seconds after the on-time submission.
                    now.addAndGet(TimeUnit.SECONDS.toNanos(10));
                    Assertions.assertEquals(requestId, sessions.request("client-a", "metadata", "project", source));
                    Mockito.when(source.isConnected()).thenReturn(true);
                    Mockito.when(source.getConnectionAuthId()).thenReturn(requestId);
                    return true;
                });
            var nativeCredentials = Map.of("userName", "test-user", "userPassword", "${literal-password}");
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(
                Request.submit("other-tool", requestId, "native", nativeCredentials), catalog).status());
            var lookup = Request.describe("query", requestId);
            var pending = sessions.authenticate(lookup, catalog);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.PENDING, pending.status());
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Authentication.nativeForm(null, true), pending.authentication());
            var empty = Request.submit("query", requestId, "native", Map.of("userName", "test-user", "userPassword", ""));
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.FAILED, sessions.authenticate(empty, catalog).status());
            Mockito.verify(source, Mockito.never()).connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.any());
            Mockito.when(driver.isAllowsEmptyPassword()).thenReturn(true);
            Mockito.when(driver.getDefaultUser()).thenReturn("driver-user");
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Authentication.nativeForm("driver-user", false),
                sessions.authenticate(lookup, catalog).authentication());
            var credentials = Request.submit("query", requestId, pending.authentication().modelId(), nativeCredentials);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.FAILED, sessions.authenticate(empty, catalog).status());
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.FAILED, sessions.authenticate(credentials, catalog).status());
            Assertions.assertFalse(sessions.wasAuthorizedInBrowser("project", "source"));
            var otherRequest = sessions.request("client-b", "query", "project", source);
            Assertions.assertNotNull(otherRequest);
            now.set(TimeUnit.SECONDS.toNanos(295));
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.CONNECTED, sessions.authenticate(credentials, catalog).status());
            Assertions.assertTrue(sessions.wasAuthorizedInBrowser("project", "source"));
            Assertions.assertFalse(sessions.wasAuthorizedInBrowser("other-project", "source"));
            Assertions.assertFalse(sessions.wasAuthorizedInBrowser("project", "other-source"));
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.CONNECTED, sessions.authenticate(
                Request.describe("query", requestId), catalog).status());

            Assertions.assertNull(sessions.find("client-b", source, null));
            Assertions.assertTrue(sessions.find("client-a", source, null).isCurrent());
            Assertions.assertTrue(sessions.requiresBrowserSignIn("client-a", "project", source.getId()));
            Assertions.assertTrue(sessions.requiresBrowserSignIn("client-b", "project", source.getId()));
            Assertions.assertNull(original.getUserPassword());
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.CONNECTED, sessions.authenticate(
                Request.submit("metadata", requestId, "native", Map.of("userName", "other-user", "userPassword", "other-password")),
                catalog).status());
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(
                Request.submit("query", otherRequest, "native", nativeCredentials), catalog).status());
            Assertions.assertFalse(sessions.requiresBrowserSignIn("client-b", "project", source.getId()));
            Mockito.verify(source, Mockito.times(3)).connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.eq(requestId));
            original.getBootstrap().setDefaultTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            original.setHostName("different-host");
            Assertions.assertFalse(sessions.find("client-a", source, null).isCurrent());
            original.setHostName(null);
            Mockito.when(source.getModifyPermission()).thenReturn(List.of(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS));
            Assertions.assertFalse(sessions.find("client-a", source, null).isCurrent());
            Mockito.when(source.getModifyPermission()).thenReturn(List.of());
            Assertions.assertTrue(sessions.find("client-a", source, null).isCurrent());
            Mockito.when(source.isConnectionReadOnly()).thenReturn(true);
            Assertions.assertFalse(sessions.find("client-a", source, null).isCurrent());
            Mockito.verify(registry, Mockito.never()).createDataSource(source);
            Mockito.verify(source, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
            Mockito.verify(registry, Mockito.never()).updateDataSource(Mockito.any());
            Mockito.when(source.isConnectionReadOnly()).thenReturn(false);
            now.addAndGet(TimeUnit.DAYS.toNanos(1));
            var session = sessions.find("client-a", source, requestId);
            Assertions.assertNotNull(session);
            Mockito.verify(registry).addDataSourceListener(session);
            session.handleDataSourceEvent(new DBPEvent(DBPEvent.Action.OBJECT_UPDATE, source, true));
            Assertions.assertTrue(session.isCurrent());
            Assertions.assertSame(session, sessions.find("client-a", source, null));
            Assertions.assertNull(sessions.find("client-b", source, requestId));
            Mockito.when(source.isConnected()).thenReturn(false);
            Mockito.when(source.getConnectionAuthId()).thenReturn(null);
            Assertions.assertNull(sessions.find("client-a", source, requestId));
            session.handleDataSourceEvent(new DBPEvent(DBPEvent.Action.OBJECT_UPDATE, source, false));
            Mockito.verify(registry).removeDataSourceListener(session);
            Assertions.assertFalse(session.isCurrent());
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(lookup, catalog).status());
            var pendingLogin = sessions.request("manual", "query", "project", source);
            Assertions.assertNotNull(pendingLogin);
            // Desktop connected manually while the browser was waiting. Do not replace that connection.
            Mockito.when(source.isConnected()).thenReturn(true);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(
                Request.submit("query", pendingLogin, "native", nativeCredentials), catalog).status());
            Mockito.when(source.isConnected()).thenReturn(false);
            var removed = sessions.request("removed", "query", "project", source);
            Assertions.assertNotNull(removed);
            Mockito.when(loader.needsExternalDependencies()).thenReturn(true);
            var submitted = Request.submit("query", removed, "native", nativeCredentials);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(submitted, catalog).status());
            Mockito.verify(source, Mockito.times(3)).connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.any());

            Assertions.assertNotNull(sessions.request("abandoned", "query", "project", source));
            Assertions.assertTrue(sessions.requiresBrowserSignIn("abandoned", "project", "source"));
        }

        Mockito.verify(source, Mockito.never()).disconnect(Mockito.any());
        Mockito.verify(source, Mockito.never()).dispose();
        try (var reconnected = new DDMcpDatabaseSessions(browserSignIns)) {
            Assertions.assertFalse(reconnected.requiresBrowserSignIn("abandoned", "project", "source"));
            Assertions.assertTrue(reconnected.requiresBrowserSignIn("client-a", "project", "source"));
            Assertions.assertTrue(reconnected.wasAuthorizedInBrowser("project", "source"));
        }
    }

    @NotNull
    private static DBPDataSourceContainer manualSource(
        @NotNull DBPAuthModelDescriptor descriptor,
        @NotNull DBPConnectionConfiguration configuration
    ) {
        var source = Mockito.mock(DBPDataSourceContainer.class);
        var driver = Mockito.mock(DBPDriver.class);
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        configuration.setAuthModelId("example");
        configuration.setRuntimeAttribute("cached", "private");
        Mockito.when(source.getId()).thenReturn("source");
        Mockito.when(source.getDriver()).thenReturn(driver);
        Mockito.when(source.getRegistry()).thenReturn(Mockito.mock(DBPDataSourceRegistry.class));
        Mockito.when(source.getConnectionConfiguration()).thenReturn(configuration);
        var loader = Mockito.mock(DBPDriverLoader.class);
        Mockito.when(driver.getDriverLoader(source)).thenReturn(loader);
        Mockito.when(loader.isDriverInstalled()).thenReturn(true);
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        Mockito.when(provider.detectConnectionAuthModel(driver, configuration)).thenReturn(descriptor);
        Mockito.when(descriptor.getId()).thenReturn("example");
        Mockito.when(descriptor.isApplicableTo(driver)).thenReturn(true);
        return source;
    }

    @Test
    void tokenOnlySignInIgnoresTheDatabasePassword() {
        var descriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        var configuration = new DBPConnectionConfiguration();
        var source = manualSource(descriptor, configuration);
        var model = new AuthModelDatabaseNative<TokenCredentials>() {
            @Override
            public boolean isUserPasswordApplicable(@NotNull DBPConnectionConfiguration config) {
                return !"automatic".equals(config.getAuthProperty("login"));
            }
        };
        Mockito.doReturn(model).when(descriptor).getInstance();
        var credentials = new TokenCredentials();
        credentials.setUserName("configured");
        var properties = new PropertyCollector(credentials, false);
        properties.collectProperties(false);
        Mockito.when(descriptor.createCredentialsSource(Mockito.eq(source), Mockito.any())).thenReturn(properties);

        configuration.setAuthProperty("login", "automatic");
        var prompt = DDMcpCredentialForm.describe(source);
        Assertions.assertTrue(prompt.missingRequiredInput());
        Assertions.assertTrue(prompt.authentication().accepts(Map.of("userName", "", "token", "value")));
        Assertions.assertFalse(prompt.authentication().accepts(Map.of("userName", "", "token", "value", "userPassword", "")));
        credentials.setToken("saved");
        Assertions.assertFalse(DDMcpCredentialForm.describe(source).missingRequiredInput());
        configuration.setAuthProperty("login", "password");
        Assertions.assertTrue(DDMcpCredentialForm.describe(source).missingRequiredInput());
    }

    public static class TokenCredentials extends AuthModelDatabaseNativeCredentials {
        private String token;

        @Nullable
        @Property(password = true)
        public String getToken() {
            return token;
        }

        public void setToken(@Nullable String token) {
            this.token = token;
        }
    }

    @Test
    void derivesAndRevalidatesTheManualFormWithoutExposingSavedSecrets() throws Exception {
        var descriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        var configuration = new DBPConnectionConfiguration();
        var source = manualSource(descriptor, configuration);
        var model = Mockito.mock(DBAAuthModel.class);
        Mockito.when(descriptor.getInstance()).thenReturn(model);
        Mockito.when(model.supportsManualSignIn(configuration)).thenReturn(true);
        Mockito.when(descriptor.createCredentialsSource(Mockito.eq(source), Mockito.any())).thenAnswer(call -> {
            DBPConnectionConfiguration copy = call.getArgument(1);
            Assertions.assertNotSame(configuration, copy);
            Assertions.assertTrue(copy.getRuntimeAttribute().isEmpty());
            var credentials = new ClientCredentials(copy.getAuthProperty("id"), copy.getAuthProperty("secret"));
            var properties = new PropertyCollector(credentials, false);
            properties.collectProperties();
            return properties;
        });
        Assertions.assertTrue(DDMcpCredentialForm.describe(source).missingRequiredInput());
        configuration.setAuthProperty("secret", "private-secret");
        var incomplete = DDMcpCredentialForm.describe(source);
        Assertions.assertTrue(incomplete.missingRequiredInput());
        Assertions.assertFalse(incomplete.authentication().fields().getFirst().accepts(" "));
        configuration.setAuthProperty("id", "private-id");
        Assertions.assertTrue(DDMcpCredentialForm.describe(source).authentication().fields().getFirst().accepts(""));
        Assertions.assertFalse(DDMcpCredentialForm.describe(source).missingRequiredInput());
        var catalog = Mockito.mock(DDMcpConnectionCatalog.class);
        Mockito.when(catalog.getAllowedConnection("project", "source")).thenReturn(
            new DDMcpConnectionCatalog.AvailableConnection(Mockito.mock(DBPProject.class), source, true));
        try (var sessions = new DDMcpDatabaseSessions(new DDMcpDatabaseSessions.BrowserSignIns())) {
            var id = sessions.request("client", "query", "project", source);
            var response = sessions.authenticate(Request.describe("query", id), catalog);
            var form = response.authentication();
            Assertions.assertEquals("properties:example", form.modelId());
            Assertions.assertEquals(List.of("applicationIdentity", "clientSecret", "flag", "httpPath", "issuer", "mode", "host"),
                form.fields().stream().map(DDMcpDatabaseAuthentication.Field::id).toList());
            Assertions.assertFalse(response.toString().contains("private"));
            Assertions.assertEquals("private", configuration.getRuntimeAttribute("cached"));
            var values = Map.of(
                "applicationIdentity", "app", "clientSecret", "new-secret", "httpPath", "/warehouse",
                "issuer", "custom", "flag", "true", "mode", "WEST", "host", "identity"
            );
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(
                Request.submit("query", id, "properties:other", values), catalog).status());
            for (String setting : List.of(
                "hostName", "port", "database", "url", "strategy", "authType", "mechanism", "alias", "tenantId", "readOnly", "hidden"
            )) {
                var invalid = new java.util.HashMap<>(values);
                invalid.put(setting, "INTERACTIVE");
                Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.FAILED, sessions.authenticate(
                    Request.submit("query", id, form.modelId(), invalid), catalog).status(), setting);
            }
            Mockito.verify(source, Mockito.never()).connectWithCredentials(Mockito.any(), Mockito.any(), Mockito.any());

            var submit = Request.submit("query", id, form.modelId(), values);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.FAILED, sessions.authenticate(submit, catalog).status());
            Mockito.verify(source).connectWithCredentials(Mockito.any(), Mockito.argThat(input ->
                input instanceof DBPAuthInfo.Model properties && properties.getModelId().equals("example")
                    && properties.getProperties().equals(values)), Mockito.eq(id));
            Mockito.when(model.supportsManualSignIn(configuration)).thenReturn(false);
            Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.EXPIRED, sessions.authenticate(submit, catalog).status());
        }
    }

    public static class ClientCredentials implements DBAAuthCredentials {
        private final String id;
        private final String secret;

        ClientCredentials(@Nullable String id, @Nullable String secret) {
            this.id = id;
            this.secret = secret;
        }

        public enum Mode {
            FIRST, INTERACTIVE;

            @NotNull
            @Override
            public String toString() {
                return "Localized mode";
            }
        }

        @Nullable
        @Property(name = "Client ID", order = 1, required = true)
        public String getApplicationIdentity() {
            return id;
        }

        @Nullable
        @Property(name = "Client secret", order = 2, password = true, hideExpr = "object.strategy != 'FIRST'")
        public String getClientSecret() {
            return secret;
        }

        @NotNull
        @Property(name = "Sign-in method", order = 3, authMode = true)
        public Mode getStrategy() {
            return Mode.FIRST;
        }

        @Property(name = "Flag", order = 4)
        public boolean isFlag() {
            return false;
        }

        @NotNull
        @Property(name = "HTTP path", order = 5)
        public String getHttpPath() {
            return "private-path";
        }

        @NotNull
        @Property(name = "Tenant", nonSecuredProperty = true)
        public String getTenantId() {
            return "private-tenant";
        }

        @NotNull
        @Property(name = "Read only", readOnlyExpr = "object.strategy == 'FIRST'")
        public String getReadOnly() {
            return "private-setting";
        }

        @NotNull
        @Property(name = "Issuer", order = 6)
        public String getIssuer() {
            return "private-issuer";
        }

        public enum Region { EAST, WEST }

        @NotNull
        @Property(name = "Region", order = 7)
        public Region getMode() {
            return Region.EAST;
        }

        @NotNull
        @Property(name = "Identity provider", order = 8, keyName = "hostName")
        public String getHost() {
            return "private-identity";
        }

        @NotNull
        @Property(name = "Protected", authMode = true)
        public String getAuthType() {
            return "configured";
        }

        @NotNull
        @Property(name = "Protected", authMode = true)
        public String getMechanism() {
            return "configured";
        }

        @NotNull
        @Property(name = "Hidden", password = true, hidden = true)
        public String getHidden() {
            return "private-hidden";
        }

        @Override
        public boolean isComplete() {
            return true;
        }
    }

    @Test
    void excludesDesktopOnlyAndExternallyManagedModelsBeforeCreatingTheForm() {
        var source = Mockito.mock(DBPDataSourceContainer.class);
        var driver = Mockito.mock(DBPDriver.class);
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        var configuration = new DBPConnectionConfiguration();
        var descriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        Mockito.when(source.getConnectionConfiguration()).thenReturn(configuration);
        Mockito.when(source.getRegistry()).thenReturn(Mockito.mock(DBPDataSourceRegistry.class));
        Mockito.when(source.getDriver()).thenReturn(driver);
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        Mockito.when(provider.detectConnectionAuthModel(driver, configuration)).thenReturn(descriptor);
        Mockito.when(descriptor.isApplicableTo(driver)).thenReturn(true);
        Mockito.when(descriptor.isDesktopModel()).thenReturn(true);
        Assertions.assertNull(DDMcpCredentialForm.describe(source));
        Mockito.when(descriptor.isDesktopModel()).thenReturn(false);
        Mockito.when(source.getRequiredExternalAuth()).thenReturn("external");
        Assertions.assertNull(DDMcpCredentialForm.describe(source));
        Mockito.verify(descriptor, Mockito.never()).getInstance();
        Mockito.verify(descriptor, Mockito.never()).createCredentialsSource(Mockito.any(), Mockito.any());
    }

    @Test
    void offersNativeBrowserSignInOnlyForHostBasedConnections() {
        var source = Mockito.mock(DBPDataSourceContainer.class);
        var registry = Mockito.mock(DBPDataSourceRegistry.class);
        var driver = Mockito.mock(DBPDriver.class);
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        var configuration = nativeConfiguration();
        Mockito.when(source.getConnectionConfiguration()).thenReturn(configuration);
        Mockito.when(source.getRegistry()).thenReturn(registry);
        Mockito.when(source.getDriver()).thenReturn(driver);
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        var authModel = configuration.getAuthModelDescriptor();
        Mockito.when(authModel.isApplicableTo(driver)).thenReturn(true);
        Mockito.doReturn(AuthModelDatabaseNative.INSTANCE).when(authModel).getInstance();
        Mockito.when(provider.detectConnectionAuthModel(driver, configuration)).thenReturn(authModel);

        Assertions.assertNotNull(DDMcpCredentialForm.describe(source));
        configuration.setConfigurationType(DBPDriverConfigurationType.URL);
        Assertions.assertNull(DDMcpCredentialForm.describe(source));
    }

    @NotNull
    private static DBPConnectionConfiguration nativeConfiguration() {
        var model = Mockito.mock(DBPAuthModelDescriptor.class);
        Mockito.when(model.getId()).thenReturn(AuthModelDatabaseNative.ID);
        var properties = new PropertyCollector(AuthModelDatabaseNative.INSTANCE.createCredentials(), false);
        properties.collectProperties();
        Mockito.when(model.createCredentialsSource(null, null)).thenReturn(properties);
        var configuration = Mockito.spy(new DBPConnectionConfiguration());
        Mockito.doReturn(model).when(configuration).getAuthModelDescriptor();
        return configuration;
    }
}
