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
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverConfigurationType;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.secret.DBSSecretValue;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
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
    public void testRemovingLastPersonalFilterSerializesEmptyArray() throws Exception {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        DBSObjectFilter personal = new DBSObjectFilter("personal%", null);
        personal.setUserFilter(true);
        dataSource.setObjectFilter(DBSTable.class, null, personal);
        dataSource.setObjectFilter(DBSTable.class, null, null);
        Assertions.assertEquals("[]", new FilterSerializer<DataSourceDescriptor>().serializeCustomUserFilters(dataSource));
    }

    @Test
    public void testUserFilterDoesNotMutateConnectionMask() throws Exception {
        DataSourceDescriptor source = createDataSource(new DBPConnectionConfiguration());
        DBSObjectFilter shared = new DBSObjectFilter("shared%", null);
        source.setConnectionFilter(DBSTable.class, null, shared);
        source.setUserFilter(DBSTable.class, null, shared);
        DBSObjectFilter personal = source.getUserFilter(DBSTable.class, null);
        Assertions.assertNotSame(shared, personal);
        Assertions.assertTrue(personal.isUserFilter());
        Assertions.assertFalse(shared.isUserFilter());
        personal.setInclude(List.of("personal%"));
        Assertions.assertEquals(List.of("shared%"), shared.getInclude());
        Assertions.assertSame(personal, source.getObjectFilter(DBSTable.class, null, false));

        DataSourceDescriptor copy = new DataSourceDescriptor(source, source.getRegistry(), false);
        source.setUserFilter(DBSTable.class, null, null);
        Assertions.assertSame(shared, source.getObjectFilter(DBSTable.class, null, false));
        Assertions.assertFalse(UserDBSObjectFilterUtils.hasUserFilters(source));
        Assertions.assertTrue(UserDBSObjectFilterUtils.hasUserFilters(copy));
        Assertions.assertNotSame(personal, copy.getUserFilter(DBSTable.class, null));
        Assertions.assertEquals(List.of("personal%"), copy.getUserFilter(DBSTable.class, null).getInclude());
        Assertions.assertEquals("[]", new FilterSerializer<DataSourceDescriptor>().serializeCustomUserFilters(source));
    }

    @Test
    public void testToggleSharedFilterWithPersonalFilterOnAnotherNode() {
        DataSourceDescriptor source = createDataSource(new DBPConnectionConfiguration());
        source.setObjectFilter(DBSTable.class, null, new DBSObjectFilter("shared%", null));
        DBSObjectFilter personal = new DBSObjectFilter("personal%", null);
        personal.setUserFilter(true);
        source.setObjectFilter(DBSSchema.class, null, personal);

        DataSourceDescriptor copy = new DataSourceDescriptor(source, source.getRegistry(), false);
        source.getObjectFilter(DBSTable.class, null, true).setEnabled(false);
        Assertions.assertFalse(source.getConnectionFilter(DBSTable.class, null).isEnabled());
        Assertions.assertTrue(copy.getConnectionFilter(DBSTable.class, null).isEnabled());
        copy.getObjectFilter(DBSTable.class, null, true).setEnabled(false);
        Assertions.assertFalse(copy.getConnectionFilter(DBSTable.class, null).isEnabled());
    }

    @Test
    public void testSharedFilterEditsAfterPersonalOverride() {
        DataSourceDescriptor dataSource = createDataSource(new DBPConnectionConfiguration());
        DBSObjectFilter personal = new DBSObjectFilter("personal%", null);
        personal.setUserFilter(true);
        dataSource.setObjectFilter(DBSTable.class, null, new DBSObjectFilter("original%", null));
        dataSource.setObjectFilter(DBSTable.class, null, personal);
        Assertions.assertSame(personal, dataSource.getObjectFilter(DBSTable.class, null, true));
        Assertions.assertEquals(List.of("original%"), dataSource.getConnectionFilter(DBSTable.class, null).getInclude());

        dataSource.setConnectionFilter(DBSTable.class, null, new DBSObjectFilter("edited%", null));
        Assertions.assertSame(personal, dataSource.getObjectFilter(DBSTable.class, null, true));
        Assertions.assertEquals(List.of("edited%"), dataSource.getConnectionFilter(DBSTable.class, null).getInclude());

        DataSourceDescriptor copy = new DataSourceDescriptor(dataSource, dataSource.getRegistry(), false);
        dataSource.setConnectionFilter(DBSTable.class, null, null);
        Assertions.assertSame(personal, dataSource.getObjectFilter(DBSTable.class, null, true));
        Assertions.assertNull(dataSource.getConnectionFilter(DBSTable.class, null));
        Assertions.assertEquals(List.of("edited%"), copy.getConnectionFilter(DBSTable.class, null).getInclude());
        copy.copyFrom(createDataSource(new DBPConnectionConfiguration()));
        Assertions.assertNull(copy.getConnectionFilter(DBSTable.class, null));
    }

    @Test
    public void testExplicitCredentialsConnectTheNavigatorSourceWithoutChangingSavedSettings() throws DBException {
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
        Mockito.when(driver.getConnectionURL(Mockito.any())).thenReturn("jdbc:test");
        Mockito.when(database.getInfo()).thenReturn(Mockito.mock(DBPDataSourceInfo.class));
        Mockito.when(provider.openDataSource(monitor, source)).thenReturn(database);
        // Use the normal provider opening path without initializing a real metadata session.
        Mockito.doAnswer(call -> {
            source.openDataSource(monitor, false);
            return null;
        }).when(source).openDataSource(monitor, true);
        var authId = UUID.randomUUID();
        var credentials = new DBPAuthInfo("browser-user", "browser-password", false);
        Assertions.assertTrue(source.connectWithCredentials(monitor, credentials, authId));
        Assertions.assertSame(database, source.getDataSource());
        Assertions.assertEquals(DBSObjectState.ACTIVE, source.getObjectState());
        Assertions.assertEquals(authId, source.getConnectionAuthId());
        Assertions.assertEquals("browser-user", source.getActualConnectionConfiguration().getUserName());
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
