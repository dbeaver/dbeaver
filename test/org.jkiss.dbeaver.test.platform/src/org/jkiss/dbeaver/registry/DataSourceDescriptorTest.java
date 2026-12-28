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
package org.jkiss.dbeaver.registry;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceConfigurationStorage;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.DBPDataSourceProvider;
import org.jkiss.dbeaver.model.DBPEvent;
import org.jkiss.dbeaver.model.access.DBAAuthCredentials;
import org.jkiss.dbeaver.model.access.DBAAuthModel;
import org.jkiss.dbeaver.model.access.DBAuthUtils;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverConfigurationType;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.secret.DBSSecretValue;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class DataSourceDescriptorTest extends DBeaverUnitTest {
    private static final String TEST_EXTENSION = "test.settings";

    @Test
    public void testExplicitCredentialsConnectTheNavigatorSourceWithoutChangingSavedSettings() throws DBException {
        verifyNativeConnection(new DBPAuthInfo("browser-user", "browser-password", false), "browser-user");
    }

    @Test
    public void testNativeModelCredentialsAreScopedToTheConnection() throws DBException {
        verifyNativeConnection(new DBPAuthInfo.Model(
            AuthModelDatabaseNative.ID, Map.of("userName", "browser-user", "userPassword", "browser-password")), "browser-user");
    }

    @Test
    public void testBlankOptionalUsernameKeepsConfiguredLogin() throws DBException {
        verifyNativeConnection(new DBPAuthInfo.Model(
            "example", Map.of("userName", "", "userPassword", "browser-password")), "saved-user");
    }

    private void verifyNativeConnection(@NotNull DBPAuthInfo credentials, @NotNull String expectedUserName) throws DBException {
        var configuration = new DBPConnectionConfiguration();
        configuration.setUserName("saved-user");
        configuration.setUserPassword("saved-password");
        configuration.setRuntimeAttribute("session", "original");
        var source = Mockito.spy(createDataSource(configuration));
        var driver = source.getDriver();
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        var database = Mockito.mock(DBPDataSource.class);
        Mockito.when(source.getRegistry().getProject()).thenReturn(Mockito.mock(DBPProject.class));
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        Mockito.when(driver.getConnectionURL(Mockito.any())).thenAnswer(call -> {
            DBPConnectionConfiguration target = call.getArgument(0);
            Assertions.assertNull(target.getUserName());
            Assertions.assertNull(target.getUserPassword());
            return "jdbc:test";
        });
        Mockito.when(database.getInfo()).thenReturn(Mockito.mock(DBPDataSourceInfo.class));
        Mockito.when(provider.openDataSource(monitor, source)).thenReturn(database);
        // Use the normal provider opening path without initializing a real metadata session.
        Mockito.doAnswer(call -> {
            source.openDataSource(monitor, false);
            return null;
        }).when(source).openDataSource(monitor, true);
        var authId = UUID.randomUUID();
        var descriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        Mockito.when(provider.detectConnectionAuthModel(Mockito.eq(driver), Mockito.any())).thenReturn(descriptor);
        Mockito.when(descriptor.getId()).thenReturn(
            credentials instanceof DBPAuthInfo.Model model ? model.getModelId() : AuthModelDatabaseNative.ID);
        Mockito.when(descriptor.isApplicableTo(driver)).thenReturn(true);
        Mockito.doReturn(AuthModelDatabaseNative.INSTANCE).when(descriptor).getInstance();
        Assertions.assertTrue(source.connectWithCredentials(monitor, credentials, authId));
        Assertions.assertSame(database, source.getDataSource());
        Assertions.assertEquals(DBSObjectState.ACTIVE, source.getObjectState());
        Assertions.assertEquals(authId, source.getConnectionAuthId());
        Assertions.assertEquals(expectedUserName, source.getActualConnectionConfiguration().getUserName());
        Assertions.assertEquals("browser-password", source.getActualConnectionConfiguration().getUserPassword());
        Assertions.assertSame(configuration, source.getConnectionConfiguration());
        Assertions.assertEquals("saved-user", configuration.getUserName());
        Assertions.assertEquals("saved-password", configuration.getUserPassword());
        Assertions.assertEquals("original", configuration.getRuntimeAttribute("session"));
        Assertions.assertFalse(source.connectWithCredentials(monitor, credentials, UUID.randomUUID()));
        Assertions.assertEquals(authId, source.getConnectionAuthId());
        var events = ArgumentCaptor.forClass(DBPEvent.class);
        Mockito.verify(source.getRegistry(), Mockito.times(3)).notifyDataSourceListeners(events.capture());
        Assertions.assertEquals(
            List.of(DBPEvent.Action.BEFORE_CONNECT, DBPEvent.Action.AFTER_CONNECT, DBPEvent.Action.OBJECT_UPDATE),
            events.getAllValues().stream().map(DBPEvent::getAction).toList());
        Assertions.assertSame(source, events.getValue().getObject());
        Assertions.assertEquals(Boolean.TRUE, events.getValue().getEnabled());
        Assertions.assertTrue(source.disconnect(monitor));
        Assertions.assertNull(source.getConnectionAuthId());
        Assertions.assertSame(configuration, source.getActualConnectionConfiguration());
        Assertions.assertEquals(DBSObjectState.NORMAL, source.getObjectState());
    }

    @Test
    public void testModelCredentialsAreAppliedOnlyToTheResolvedConfiguration() throws DBException {
        var saved = new DBPConnectionConfiguration();
        saved.setAuthModelId("example");
        saved.setAuthProperty("secret", "saved");
        saved.setProperty("vendor.route", "configured");
        saved.setRuntimeAttribute("cache", "saved");
        var source = Mockito.spy(createDataSource(saved));
        Mockito.when(source.getRegistry().getProject()).thenReturn(Mockito.mock(DBPProject.class));
        var driver = source.getDriver();
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        var descriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        var model = Mockito.mock(DBAAuthModel.class);
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        Mockito.when(driver.getConnectionURL(Mockito.any())).thenReturn("jdbc:test");
        Mockito.when(provider.detectConnectionAuthModel(Mockito.eq(driver), Mockito.any())).thenReturn(descriptor);
        Mockito.when(descriptor.getId()).thenReturn("example");
        Mockito.when(descriptor.isApplicableTo(driver)).thenReturn(true);
        Mockito.when(descriptor.getInstance()).thenReturn(model);
        Mockito.when(model.supportsManualSignIn(Mockito.any())).thenAnswer(call -> {
            DBPConnectionConfiguration current = call.getArgument(0);
            return !"interactive".equals(current.getAuthProperty("flow"));
        });
        Mockito.when(model.loadCredentials(Mockito.eq(source), Mockito.any())).thenAnswer(call -> {
            DBPConnectionConfiguration current = call.getArgument(1);
            var credentials = new TokenCredentials();
            credentials.setStrategy(current.getAuthProperties().getOrDefault("vendor.setting", "default"));
            credentials.setIssuer(current.getAuthProperties().getOrDefault("issuer", ""));
            return credentials;
        });
        Mockito.doAnswer(call -> {
            DBPConnectionConfiguration actual = call.getArgument(1);
            TokenCredentials credentials = call.getArgument(2);
            Assertions.assertNotSame(saved, actual);
            Assertions.assertNull(actual.getRuntimeAttribute("cache"));
            actual.setAuthProperty("secret", credentials.getToken());
            actual.setAuthProperty("issuer", credentials.getIssuer());
            switch (credentials.getToken()) {
                case "host" -> actual.setHostName("changed");
                case "port" -> actual.setHostPort("9090");
                case "database" -> actual.setDatabaseName("changed");
                case "url" -> actual.setUrl("jdbc:changed");
                case "server" -> actual.setServerName("changed");
                case "jdbcAdd" -> actual.setProperty("vendor.extra", "changed");
                case "jdbcReplace" -> actual.setProperty("vendor.route", "changed");
                case "jdbcRemove" -> actual.removeProperty("vendor.route");
                case "flow" -> actual.setAuthProperty("flow", "interactive");
                case "type" -> actual.setAuthProperty("vendor.setting", "other");
                case "model" -> actual.setAuthModelId("changed");
                default -> {
                    // Ordinary tokens leave the connection settings unchanged.
                }
            }
            return null;
        }).when(model).provideCredentials(Mockito.eq(source), Mockito.any(), Mockito.any());

        var id = UUID.randomUUID();
        var input = new DBPAuthInfo.Model("example", Map.of("token", "${literal-token}", "issuer", "custom"));
        Mockito.doReturn("external").when(source).getRequiredExternalAuth();
        Assertions.assertThrows(DBException.class, () -> source.connectWithCredentials(monitor, input, id));
        Mockito.doReturn(null).when(source).getRequiredExternalAuth();
        Mockito.when(descriptor.isDesktopModel()).thenReturn(true);
        Assertions.assertThrows(DBException.class, () -> source.connectWithCredentials(monitor, input, id));
        Mockito.when(descriptor.isDesktopModel()).thenReturn(false);
        Mockito.verify(model, Mockito.never()).loadCredentials(Mockito.any(), Mockito.any());
        Assertions.assertThrows(DBException.class, () ->
            source.connectWithCredentials(monitor, new DBPAuthInfo.Model("other", Map.of("token", "wrong")), id));
        Assertions.assertThrows(DBException.class, () ->
            source.connectWithCredentials(monitor, new DBPAuthInfo.Model("example", Map.of("unknown", "wrong")), id));
        for (String setting : List.of("host", "strategy")) {
            var tampered = new DBPAuthInfo.Model("example", Map.of("token", "value", "issuer", "custom", setting, "other"));
            Assertions.assertThrows(DBException.class, () -> source.connectWithCredentials(monitor, tampered, id));
        }
        var indirect = new DBPAuthInfo.Model("example", Map.of("token", "change-strategy", "issuer", "custom"));
        Assertions.assertThrows(DBException.class, () -> source.connectWithCredentials(monitor, indirect, id));
        Mockito.verify(model, Mockito.never()).provideCredentials(Mockito.any(), Mockito.any(), Mockito.any());
        for (String setting : List.of(
            "host", "port", "database", "url", "server", "jdbcAdd", "jdbcReplace", "jdbcRemove", "flow", "type", "model"
        )) {
            var switched = new DBPAuthInfo.Model("example", Map.of("token", setting, "issuer", "custom"));
            Assertions.assertThrows(DBException.class, () -> source.connectWithCredentials(monitor, switched, id), setting);
        }
        Assertions.assertNull(saved.getAuthProperty("flow"));
        Assertions.assertEquals(Map.of("vendor.route", "configured"), saved.getProperties());
        Mockito.verify(provider, Mockito.never()).openDataSource(Mockito.any(), Mockito.any());
        var database = Mockito.mock(DBPDataSource.class);
        Mockito.when(database.getInfo()).thenReturn(Mockito.mock(DBPDataSourceInfo.class));
        Mockito.when(provider.openDataSource(monitor, source)).thenReturn(database);
        Mockito.doAnswer(call -> {
            source.openDataSource(monitor, false);
            return null;
        }).when(source).openDataSource(monitor, true);
        Assertions.assertTrue(source.connectWithCredentials(monitor, input, id));
        Assertions.assertEquals("${literal-token}", source.getActualConnectionConfiguration().getAuthProperty("secret"));
        Assertions.assertEquals("custom", source.getActualConnectionConfiguration().getAuthProperty("issuer"));
        Assertions.assertNull(saved.getAuthProperty("issuer"));
        Assertions.assertEquals("saved", saved.getAuthProperty("secret"));
        Assertions.assertEquals("saved", saved.getRuntimeAttribute("cache"));
        Assertions.assertNull(saved.getRuntimeAttribute(DBAuthUtils.RUNTIME_ATTR_REMOTE_CREDENTIALS));
        var actual = source.getActualConnectionConfiguration();
        Assertions.assertEquals(Boolean.TRUE, actual.getRuntimeAttribute(DBAuthUtils.RUNTIME_ATTR_REMOTE_CREDENTIALS));
        Assertions.assertTrue(source.disconnect(monitor));
        Assertions.assertSame(saved, source.getActualConnectionConfiguration());

        var noOverride = new DBPAuthInfo.Model("example", Map.of("token", "value", "issuer", ""));
        Assertions.assertThrows(DBException.class, () -> source.connectWithCredentials(monitor, noOverride, id));
        saved.setAuthProperty("issuer", "configured");
        Assertions.assertTrue(source.connectWithCredentials(monitor, noOverride, id));
        Assertions.assertEquals("configured", source.getActualConnectionConfiguration().getAuthProperty("issuer"));
        Assertions.assertTrue(source.disconnect(monitor));
    }

    public static class TokenCredentials implements DBAAuthCredentials {
        private String token = "";
        private String issuer = "";
        private String strategy = "default";

        @NotNull
        @Property(authMode = true)
        public String getStrategy() {
            return strategy;
        }

        public void setStrategy(@NotNull String strategy) {
            this.strategy = strategy;
        }

        @NotNull
        @Property(required = true)
        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(@NotNull String issuer) {
            this.issuer = issuer;
        }

        @NotNull
        @Property(password = true)
        public String getToken() {
            return token;
        }

        public void setToken(@NotNull String token) {
            this.token = token;
            if ("change-strategy".equals(token)) {
                strategy = "other";
            }
        }

        @Override
        public boolean isComplete() {
            return !token.isEmpty();
        }
    }

    @Test
    public void testFailedExplicitConnectClearsCredentialsAndNotifiesNavigator() throws DBException {
        var configuration = new DBPConnectionConfiguration();
        var source = createDataSource(configuration);
        Mockito.when(source.getRegistry().getProject()).thenReturn(Mockito.mock(DBPProject.class));
        Mockito.when(source.getDriver().getConnectionURL(Mockito.any())).thenReturn("jdbc:test");
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        Mockito.when(source.getDriver().getDataSourceProvider()).thenReturn(provider);
        Mockito.when(provider.openDataSource(monitor, source)).thenThrow(new DBException("Connection unavailable"));
        Assertions.assertThrows(DBException.class, () ->
            source.connectWithCredentials(monitor, new DBPAuthInfo("test-user", "test-password", false), UUID.randomUUID()));
        Assertions.assertNull(source.getConnectionAuthId());
        Assertions.assertSame(configuration, source.getActualConnectionConfiguration());
        Assertions.assertNull(configuration.getUserPassword());
        Assertions.assertEquals(DBSObjectState.INVALID, source.getObjectState());
        Mockito.verify(source.getRegistry()).notifyDataSourceListeners(Mockito.argThat(event ->
            event.getAction() == DBPEvent.Action.OBJECT_UPDATE && Boolean.FALSE.equals(event.getEnabled())));
    }

    @Test
    public void testExplicitCredentialsRequireHostSettingsAndARequiredPassword() {
        var configuration = new DBPConnectionConfiguration();
        var dataSource = createDataSource(configuration);
        var progress = Mockito.mock(DBRProgressMonitor.class);

        configuration.setConfigurationType(DBPDriverConfigurationType.URL);
        var urlError = Assertions.assertThrows(DBException.class,
            () -> dataSource.connectWithCredentials(progress, new DBPAuthInfo("test-user", "test-password", false), UUID.randomUUID()));
        Assertions.assertEquals("Explicit credentials require a host-based database connection", urlError.getMessage());

        configuration.setConfigurationType(DBPDriverConfigurationType.MANUAL);
        var passwordError = Assertions.assertThrows(DBException.class,
            () -> dataSource.connectWithCredentials(progress, new DBPAuthInfo("test-user", "", false), UUID.randomUUID()));
        Assertions.assertEquals("A password is required for this database connection", passwordError.getMessage());
    }

    @Test
    public void testExtensionModelDoesNotWaitForDatasourceMonitor() throws Exception {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        dataSource.setExtension(TEST_EXTENSION, Map.of("enabled", true));

        try (var executor = Executors.newSingleThreadExecutor()) {
            synchronized (dataSource) {
                ExtensionSettings model = executor.submit(() ->
                    dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class)).get(1, TimeUnit.SECONDS);
                Assertions.assertNotNull(model);
                Assertions.assertTrue(model.enabled);
            }
        }
    }

    @Test
    public void testExtensionModelIsCachedAndInvalidatedOnReplacement() {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        dataSource.setExtension(TEST_EXTENSION, Map.of("enabled", true));

        ExtensionSettings model = dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class);
        Assertions.assertNotNull(model);
        Assertions.assertTrue(model.enabled);
        Assertions.assertSame(model, dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));

        dataSource.setExtension(TEST_EXTENSION, Map.of("enabled", false));
        ExtensionSettings replacement = dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class);
        Assertions.assertNotNull(replacement);
        Assertions.assertNotSame(model, replacement);
        Assertions.assertFalse(replacement.enabled);

        dataSource.setExtension(TEST_EXTENSION, null);
        Assertions.assertNull(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
    }

    @Test
    public void testSetExtensionModelStoresSnapshotInMapFormat() {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        ExtensionSettings settings = new ExtensionSettings();
        settings.enabled = true;
        dataSource.setExtensionModel(TEST_EXTENSION, settings);
        settings.enabled = false;

        Assertions.assertEquals(Map.of("enabled", true), dataSource.getExtension(TEST_EXTENSION));
        ExtensionSettings model = dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class);
        Assertions.assertNotNull(model);
        Assertions.assertTrue(model.enabled);

        dataSource.setExtensionModel(TEST_EXTENSION, settings);
        Assertions.assertFalse(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class).enabled);
        dataSource.setExtensionModel(TEST_EXTENSION, null);
        Assertions.assertNull(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
        Assertions.assertFalse(dataSource.hasExtension(TEST_EXTENSION));
    }

    @Test
    public void testExtensionModelSupportsLegacyStrings() {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        for (String config : new String[] {"{\"enabled\":true}", "{enabled=true}"}) {
            dataSource.setExtension(TEST_EXTENSION, config);
            ExtensionSettings model = dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class);
            Assertions.assertNotNull(model);
            Assertions.assertTrue(model.enabled);
            Assertions.assertSame(model, dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
            Assertions.assertEquals(config, dataSource.getExtension(TEST_EXTENSION));
        }
    }

    @Test
    public void testExtensionModelsAreInvalidatedOnBulkReplacementAndCopy() {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        Assertions.assertNull(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
        dataSource.setExtensions(Map.of(TEST_EXTENSION, Map.of("enabled", true)));
        ExtensionSettings original = dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class);
        Assertions.assertNotNull(original);
        Assertions.assertTrue(original.enabled);

        DataSourceDescriptor copy = new DataSourceDescriptor(dataSource, dataSource.getRegistry(), false);
        Assertions.assertNotSame(original, copy.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
        copy.setExtension(TEST_EXTENSION, Map.of("enabled", false));
        dataSource.copyFrom(copy);
        Assertions.assertFalse(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class).enabled);

        dataSource.setExtensions(Map.of());
        Assertions.assertNull(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
    }

    @Test
    public void testInvalidExtensionModelDoesNotPreventReplacement() {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        dataSource.setExtension(TEST_EXTENSION, "{\"enabled\":");
        Assertions.assertNull(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
        Assertions.assertNull(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class));
        dataSource.setExtension(TEST_EXTENSION, Map.of("enabled", true));
        Assertions.assertTrue(dataSource.getExtensionModel(TEST_EXTENSION, ExtensionSettings.class).enabled);
    }

    public static class ExtensionSettings {
        public boolean enabled;
    }

    @Test
    public void testResetRevokedSharedCredentials() {
        DBPConnectionConfiguration connectionInfo = new DBPConnectionConfiguration();
        connectionInfo.setUserName("shared-user");
        connectionInfo.setUserPassword("shared-password");
        connectionInfo.setAuthProperty("token", "shared-token");

        DataSourceDescriptor dataSource = Mockito.spy(createDataSource(connectionInfo));
        dataSource.setName("Test datasource");
        dataSource.setSharedCredentials(true);
        dataSource.setSavePassword(true);
        String secret = dataSource.saveToSecret();
        Assertions.assertNotNull(secret);
        dataSource.setSelectedSharedCredentials(new DBSSecretValue("test-team", "test-secret", "Test secret", secret));

        Mockito.doReturn(true, false).when(dataSource).isConnected();
        dataSource.resetAllSecrets();

        Assertions.assertAll(
            () -> Assertions.assertEquals("shared-user", connectionInfo.getUserName()),
            () -> Assertions.assertEquals("shared-password", connectionInfo.getUserPassword()),
            () -> Assertions.assertEquals("shared-token", connectionInfo.getAuthProperty("token")),
            () -> Assertions.assertTrue(dataSource.isSavePassword())
        );

        dataSource.setSharedCredentials(false);
        DataSourceDescriptor dataSourceCopy = new DataSourceDescriptor(dataSource, dataSource.getRegistry(), false);

        Assertions.assertAll(
            () -> Assertions.assertNull(dataSourceCopy.getConnectionConfiguration().getUserName()),
            () -> Assertions.assertNull(dataSourceCopy.getConnectionConfiguration().getUserPassword()),
            () -> Assertions.assertTrue(dataSourceCopy.getConnectionConfiguration().getAuthProperties().isEmpty()),
            () -> Assertions.assertFalse(dataSourceCopy.isSavePassword())
        );

        dataSource.resetAllSecrets();

        Assertions.assertAll(
            () -> Assertions.assertNull(connectionInfo.getUserName()),
            () -> Assertions.assertNull(connectionInfo.getUserPassword()),
            () -> Assertions.assertTrue(connectionInfo.getAuthProperties().isEmpty()),
            () -> Assertions.assertFalse(dataSource.isSavePassword()),
            () -> Assertions.assertNull(dataSource.getSelectedSharedCredentials())
        );
    }

    @Test
    public void testRevokedSharedCredentialsAreNotPersistedBeforeDisconnect() {
        DBPConnectionConfiguration connectionInfo = new DBPConnectionConfiguration();
        connectionInfo.setUserName("shared-user");
        connectionInfo.setUserPassword("shared-password");
        connectionInfo.setAuthProperty("token", "shared-token");

        DataSourceDescriptor dataSource = Mockito.spy(createDataSource(connectionInfo));
        dataSource.setSharedCredentials(true);
        dataSource.setSavePassword(true);
        Mockito.doReturn(true).when(dataSource).isConnected();

        dataSource.setSharedCredentials(false);

        SecureCredentials persistedCredentials = new SecureCredentials(dataSource);
        Assertions.assertAll(
            () -> Assertions.assertNull(persistedCredentials.getUserName()),
            () -> Assertions.assertNull(persistedCredentials.getUserPassword()),
            () -> Assertions.assertNull(persistedCredentials.getProperties()),
            () -> Assertions.assertNull(dataSource.saveToSecret()),
            () -> Assertions.assertEquals("shared-user", connectionInfo.getUserName()),
            () -> Assertions.assertEquals("shared-password", connectionInfo.getUserPassword()),
            () -> Assertions.assertEquals("shared-token", connectionInfo.getAuthProperty("token")),
            () -> Assertions.assertTrue(dataSource.isSavePassword())
        );
    }

    @Test
    public void testRevokedSharedCredentialsAreClearedImmediatelyWhenDisconnected() {
        DBPConnectionConfiguration connectionInfo = new DBPConnectionConfiguration();
        connectionInfo.setUserName("shared-user");
        connectionInfo.setUserPassword("shared-password");
        connectionInfo.setAuthProperty("token", "shared-token");

        DataSourceDescriptor dataSource = createDataSource(connectionInfo);
        dataSource.setSharedCredentials(true);
        dataSource.setSavePassword(true);

        dataSource.setSharedCredentials(false);

        Assertions.assertAll(
            () -> Assertions.assertNull(connectionInfo.getUserName()),
            () -> Assertions.assertNull(connectionInfo.getUserPassword()),
            () -> Assertions.assertTrue(connectionInfo.getAuthProperties().isEmpty()),
            () -> Assertions.assertFalse(dataSource.isSavePassword())
        );
    }

    @Test
    public void testForceSetSharedCredentialsKeepsReloadedPrivateCredentials() {
        DBPConnectionConfiguration connectionInfo = new DBPConnectionConfiguration();
        connectionInfo.setUserName("shared-user");
        connectionInfo.setUserPassword("shared-password");
        connectionInfo.setAuthProperty("token", "shared-token");
        DataSourceDescriptor dataSource = createDataSource(connectionInfo);
        dataSource.setSharedCredentials(true);
        dataSource.setSavePassword(true);

        dataSource.forceSetSharedCredentials(false);
        connectionInfo.setUserName("private-user");
        connectionInfo.setUserPassword("private-password");
        connectionInfo.setAuthProperty("token", "private-token");
        dataSource.resetAllSecrets();

        Assertions.assertAll(
            () -> Assertions.assertEquals("private-user", connectionInfo.getUserName()),
            () -> Assertions.assertEquals("private-password", connectionInfo.getUserPassword()),
            () -> Assertions.assertEquals("private-token", connectionInfo.getAuthProperty("token")),
            () -> Assertions.assertTrue(dataSource.isSavePassword())
        );
    }

    @Test
    public void testResetPrivateCredentialsKeepsCredentials() {
        DBPConnectionConfiguration connectionInfo = new DBPConnectionConfiguration();
        connectionInfo.setUserName("private-user");
        connectionInfo.setUserPassword("private-password");
        connectionInfo.setAuthProperty("token", "private-token");
        DataSourceDescriptor dataSource = createDataSource(connectionInfo);
        dataSource.setSavePassword(true);

        dataSource.resetAllSecrets();

        Assertions.assertAll(
            () -> Assertions.assertEquals("private-user", connectionInfo.getUserName()),
            () -> Assertions.assertEquals("private-password", connectionInfo.getUserPassword()),
            () -> Assertions.assertEquals("private-token", connectionInfo.getAuthProperty("token")),
            () -> Assertions.assertTrue(dataSource.isSavePassword())
        );
    }

    @NotNull
    private static DataSourceDescriptor createDataSource(@NotNull DBPConnectionConfiguration connectionInfo) {
        DBPDataSourceRegistry registry = Mockito.mock(DBPDataSourceRegistry.class);
        DBPDataSourceConfigurationStorage storage = Mockito.mock(DBPDataSourceConfigurationStorage.class);
        DBPDriver driver = Mockito.mock(DBPDriver.class);
        Mockito.when(registry.getPreferenceStore()).thenReturn(Mockito.mock(DBPPreferenceStore.class));
        Mockito.when(driver.getDefaultConnectionProperties()).thenReturn(Map.of());
        Mockito.when(driver.getFullId()).thenReturn("test-driver");
        return new DataSourceDescriptor(
            registry,
            storage,
            DataSourceOriginLocal.INSTANCE,
            "test-datasource",
            driver,
            connectionInfo
        );
    }
}
