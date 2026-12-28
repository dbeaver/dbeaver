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
package org.jkiss.dbeaver.model.impl.jdbc;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.access.DBAAuthCredentials;
import org.jkiss.dbeaver.model.access.DBAAuthModel;
import org.jkiss.dbeaver.model.access.DBAuthUtils;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.preferences.DBPPropertyDescriptor;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Connection;
import java.sql.Driver;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public class JDBCConnectionValidationTest {
    private final DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class, Mockito.RETURNS_DEEP_STUBS);
    private final DBPDriver driver = container.getDriver();
    private final DBPConnectionConfiguration configuration = new DBPConnectionConfiguration();
    @SuppressWarnings("unchecked")
    private final DBAAuthModel<DBAAuthCredentials> authModel = Mockito.mock(DBAAuthModel.class);
    private final VoidProgressMonitor monitor = new VoidProgressMonitor();
    private TestDataSource dataSource;

    @BeforeEach
    public void setUp() {
        Mockito.when(container.getDataSource()).thenReturn(null);
        Mockito.when(container.getDriverSubstitution()).thenReturn(null);
        configuration.setUrl("jdbc:h2:mem:test");
        DBPAuthModelDescriptor authDescriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        Mockito.when(driver.getDataSourceProvider().detectConnectionAuthModel(driver, configuration)).thenReturn(authDescriptor);
        Mockito.when(authDescriptor.isApplicableTo(driver)).thenReturn(true);
        Mockito.when(authDescriptor.getInstance()).thenReturn(authModel);
        dataSource = Mockito.mock(TestDataSource.class, Mockito.withSettings()
            .useConstructor(container, Mockito.mock(SQLDialect.class)).defaultAnswer(Mockito.CALLS_REAL_METHODS));
    }

    @Test
    public void remoteNativeCredentialsOverrideDriverLoginProperties() throws Exception {
        configuration.setRuntimeAttribute(DBAuthUtils.RUNTIME_ATTR_REMOTE_CREDENTIALS, true);
        configuration.setProperty(DBConstants.DATA_SOURCE_PROPERTY_USER, "configured-user");
        configuration.setProperty(DBConstants.DATA_SOURCE_PROPERTY_PASSWORD, "configured-password");
        configuration.setProperty("vendor.route", "configured");
        configuration.setUserName("submitted-user");
        configuration.setUserPassword("submitted-password");
        var descriptor = driver.getDataSourceProvider().detectConnectionAuthModel(driver, configuration);
        Mockito.when(descriptor.getId()).thenReturn(AuthModelDatabaseNative.ID);
        Mockito.doReturn(AuthModelDatabaseNative.INSTANCE).when(descriptor).getInstance();
        Mockito.when(driver.getMainPropertyDescriptors()).thenReturn(new DBPPropertyDescriptor[0]);
        Mockito.doAnswer(call -> {
            Properties properties = call.getArgument(1);
            Assertions.assertEquals("submitted-user", properties.getProperty(DBConstants.DATA_SOURCE_PROPERTY_USER));
            Assertions.assertEquals("submitted-password", properties.getProperty(DBConstants.DATA_SOURCE_PROPERTY_PASSWORD));
            Assertions.assertEquals("configured", properties.getProperty("vendor.route"));
            throw new DBCException("Reached validation");
        }).when(dataSource).validateConnectionProperties(Mockito.anyString(), Mockito.any());

        var failure = Assertions.assertThrows(DBCException.class,
            () -> dataSource.openConnection(monitor, null, configuration, "test"));
        Assertions.assertEquals("Reached validation", failure.getMessage());
        Assertions.assertEquals("configured-user", configuration.getProperty(DBConstants.DATA_SOURCE_PROPERTY_USER));
        Assertions.assertEquals("configured-password", configuration.getProperty(DBConstants.DATA_SOURCE_PROPERTY_PASSWORD));
    }

    @Test
    public void remoteSignInPreservesDriverSettingsAndAllowsNewCredentials() throws Exception {
        configuration.setRuntimeAttribute(DBAuthUtils.RUNTIME_ATTR_REMOTE_CREDENTIALS, true);
        configuration.setProperty("vendor.route", "configured");
        Mockito.when(driver.getConnectionProperties()).thenReturn(Map.of("cluster", "configured"));
        Mockito.when(driver.getDefaultConnectionProperties()).thenReturn(Map.of("region", "default"));
        var main = Mockito.mock(DBPPropertyDescriptor.class);
        Mockito.when(main.getId()).thenReturn("instance");
        Mockito.when(driver.getMainPropertyDescriptors()).thenReturn(new DBPPropertyDescriptor[] { main });
        Mockito.doThrow(new DBCException("Reached validation")).when(dataSource)
            .validateConnectionProperties(Mockito.anyString(), Mockito.any());
        for (String key : List.of("vendor.route", "cluster", "CLUSTER", "region", "instance", "token")) {
            Mockito.doAnswer(invocation -> {
                Properties properties = invocation.getArgument(4);
                properties.setProperty(key, "new");
                return null;
            }).when(authModel).initAuthentication(Mockito.eq(monitor), Mockito.eq(dataSource), Mockito.any(),
                Mockito.eq(configuration), Mockito.any());

            var failure = Assertions.assertThrows(DBCException.class,
                () -> dataSource.openConnection(monitor, null, configuration, "test"));
            Assertions.assertEquals("token".equals(key) ? "Reached validation" : "Database connection settings changed",
                failure.getMessage(), key);
        }
        Mockito.verify(authModel, Mockito.times(6)).endAuthentication(Mockito.eq(container), Mockito.eq(configuration), Mockito.any());
        Mockito.verify(dataSource, Mockito.never()).createDriverInstance(Mockito.any(), Mockito.any());
    }

    @Test
    public void rejectsBeforeDriverConnectAndFinishesAuthentication() throws Exception {
        Driver jdbcDriver = Mockito.mock(Driver.class);
        Mockito.doReturn(jdbcDriver).when(dataSource).createDriverInstance(monitor, driver);
        Mockito.doAnswer(invocation -> {
            DBPConnectionConfiguration actualConfiguration = invocation.getArgument(3);
            actualConfiguration.setDatabaseName("changed");
            actualConfiguration.setUrl("jdbc:h2:mem:changed");
            Properties properties = invocation.getArgument(4);
            properties.setProperty("INIT", "CALL 2");
            return null;
        }).when(authModel).initAuthentication(Mockito.eq(monitor), Mockito.eq(dataSource), Mockito.any(),
            Mockito.eq(configuration), Mockito.any());
        Mockito.doAnswer(invocation -> {
            Properties properties = invocation.getArgument(3);
            Assertions.assertEquals("CALL 2", properties.getProperty("INIT"));
            properties.setProperty("INIT", "CALL 3");
            return null;
        }).when(dataSource).fixupConnectionProperties(Mockito.eq(monitor), Mockito.eq(configuration),
            Mockito.eq("jdbc:h2:mem:changed"), Mockito.any());
        Mockito.doAnswer(invocation -> {
            Properties properties = invocation.getArgument(1);
            Assertions.assertEquals("CALL 3", properties.getProperty("INIT"));
            properties.setProperty("INIT", "CALL 4");
            return null;
        }).when(dataSource).validateConnectionProperties(Mockito.eq("jdbc:h2:mem:changed"), Mockito.any());
        Mockito.doAnswer(invocation -> {
            Assertions.assertEquals("jdbc:h2:mem:changed", invocation.getArgument(1));
            Properties properties = invocation.getArgument(2);
            Assertions.assertEquals("CALL 4", properties.getProperty("INIT"));
            throw new DBCException("Not approved");
        }).when(dataSource).validateConnectionParameters(Mockito.eq(monitor), Mockito.anyString(), Mockito.any());

        DBCException exception = Assertions.assertThrows(DBCException.class,
            () -> dataSource.openConnection(monitor, null, configuration, "test"));

        Assertions.assertEquals("Not approved", exception.getMessage());
        Mockito.verify(dataSource, Mockito.never()).createDriverInstance(Mockito.any(), Mockito.any());
        Mockito.verify(jdbcDriver, Mockito.never()).connect(Mockito.anyString(), Mockito.any());
        Mockito.verify(authModel).endAuthentication(Mockito.eq(container), Mockito.eq(configuration), Mockito.any());
    }

    public abstract static class TestDataSource extends JDBCDataSource {
        public TestDataSource(@NotNull DBPDataSourceContainer container, @NotNull SQLDialect dialect) {
            super(container, dialect);
        }

        @Nullable
        @Override
        public Driver createDriverInstance(@NotNull DBRProgressMonitor monitor, @NotNull DBPDriver driver) throws DBCException {
            return super.createDriverInstance(monitor, driver);
        }

        @Override
        public void fixupConnectionProperties(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBPConnectionConfiguration connectionInfo,
            @NotNull String connectionUrl,
            @NotNull Properties connectionProperties
        ) throws DBException {
            super.fixupConnectionProperties(monitor, connectionInfo, connectionUrl, connectionProperties);
        }

        @Override
        public void validateConnectionProperties(@Nullable String url, @NotNull Properties connectProps) throws DBCException {
            super.validateConnectionProperties(url, connectProps);
        }

        @Override
        public void validateConnectionParameters(
            @NotNull DBRProgressMonitor monitor,
            @Nullable String url,
            @NotNull Properties connectProps
        ) throws DBCException {
            super.validateConnectionParameters(monitor, url, connectProps);
        }

        @NotNull
        @Override
        public Connection openConnection(
            @NotNull DBRProgressMonitor monitor,
            @Nullable JDBCExecutionContext context,
            @NotNull DBPConnectionConfiguration connectionInfo,
            @NotNull String purpose
        ) throws DBCException {
            return super.openConnection(monitor, context, connectionInfo, purpose);
        }
    }
}
