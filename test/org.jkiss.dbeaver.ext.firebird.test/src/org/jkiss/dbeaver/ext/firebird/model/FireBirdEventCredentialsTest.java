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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdDataSourceProvider;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Map;

public class FireBirdEventCredentialsTest extends DBeaverUnitTest {

    private final DBPConnectionConfiguration configuration = new DBPConnectionConfiguration();
    private FireBirdDataSource dataSource;

    @BeforeEach
    public void setUp() throws DBException {
        DBPDriver driver = Mockito.mock(DBPDriver.class);
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        FireBirdDataSourceProvider provider = Mockito.mock(FireBirdDataSourceProvider.class);
        DBPAuthModelDescriptor authDescriptor = Mockito.mock(DBPAuthModelDescriptor.class);
        Mockito.when(container.getDriver()).thenReturn(driver);
        Mockito.doReturn(provider).when(driver).getDataSourceProvider();
        Mockito.when(provider.detectConnectionAuthModel(driver, configuration)).thenReturn(authDescriptor);
        Mockito.doReturn(new AuthModelDatabaseNative<>()).when(authDescriptor).getInstance();
        Mockito.when(driver.getConnectionProperties()).thenReturn(Map.of(DBConstants.DATA_SOURCE_PROPERTY_PASSWORD, "driver-default"));
        dataSource = new FireBirdDataSource(
            Mockito.mock(DBRProgressMonitor.class),
            container,
            Mockito.mock(GenericMetaModel.class)
        ) {
            @Override
            protected void initializeRemoteInstance(@NotNull DBRProgressMonitor monitor) {
                // Credential resolution does not need a connection to a database.
            }
        };
    }

    @Test
    public void usesDriverDefaultsWhenConnectionHasNoPassword() throws DBException {
        Assertions.assertEquals("driver-default", dataSource.getEventCredentials(configuration, null).getUserPassword());
    }

    @Test
    public void connectionDriverPropertyOverridesDriverDefault() throws DBException {
        configuration.setUserPassword("");
        configuration.setProperty(DBConstants.DATA_SOURCE_PROPERTY_PASSWORD, "connection-property");
        Assertions.assertEquals("connection-property", dataSource.getEventCredentials(configuration, null).getUserPassword());
    }

    @Test
    public void authenticationFieldOverridesDriverPropertiesAndUrlOverridesBoth() throws DBException {
        configuration.setProperty(DBConstants.DATA_SOURCE_PROPERTY_PASSWORD, "connection-property");
        configuration.setUserPassword("authentication-field");
        Assertions.assertEquals("authentication-field", dataSource.getEventCredentials(configuration, null).getUserPassword());
        Assertions.assertEquals(
            "url-property",
            dataSource.getEventCredentials(configuration, "jdbc:firebirdsql://db.example/demo?password=url-property").getUserPassword()
        );
    }
}
