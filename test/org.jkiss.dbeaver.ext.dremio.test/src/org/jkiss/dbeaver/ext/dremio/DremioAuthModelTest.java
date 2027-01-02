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
package org.jkiss.dbeaver.ext.dremio;

import org.jkiss.dbeaver.ext.dremio.auth.DremioAuthModelToken;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDataSourceProviderDescriptor;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Properties;

public class DremioAuthModelTest extends DBeaverUnitTest {

    @Test
    public void defaultsToTokenAuthWhenAuthModelUnset() {
        DBPDataSourceProviderDescriptor providerDescriptor = DBWorkbench.getPlatform()
            .getDataSourceProviderRegistry()
            .getDataSourceProvider(DremioConstants.DRIVER_ID_CLOUD);
        Assertions.assertNotNull(providerDescriptor);

        DBPDriver driver = providerDescriptor.getDriver(DremioConstants.DRIVER_ID_CLOUD);
        Assertions.assertNotNull(driver);

        DremioDataSourceProvider provider = new DremioDataSourceProvider();
        DBPConnectionConfiguration newConfig = new DBPConnectionConfiguration();

        DBPAuthModelDescriptor detected = provider.detectConnectionAuthModel(driver, newConfig);
        Assertions.assertEquals(DremioAuthModelToken.ID, detected.getId());
    }

    @Test
    public void preservesExplicitNativeAuthModel() {
        DBPDataSourceProviderDescriptor providerDescriptor = DBWorkbench.getPlatform()
            .getDataSourceProviderRegistry()
            .getDataSourceProvider(DremioConstants.DRIVER_ID_CLOUD);
        Assertions.assertNotNull(providerDescriptor);

        DBPDriver driver = providerDescriptor.getDriver(DremioConstants.DRIVER_ID_CLOUD);
        Assertions.assertNotNull(driver);

        DremioDataSourceProvider provider = new DremioDataSourceProvider();
        DBPConnectionConfiguration nativeConfig = new DBPConnectionConfiguration();
        nativeConfig.setAuthModelId(AuthModelDatabaseNative.ID);

        DBPAuthModelDescriptor detected = provider.detectConnectionAuthModel(driver, nativeConfig);
        Assertions.assertEquals(AuthModelDatabaseNative.ID, detected.getId());
    }

    @Test
    public void collectsTokenPropertyFromCredentials() {
        DremioAuthModelToken authModel = new DremioAuthModelToken();
        DremioAuthModelToken.Credentials credentials = authModel.createCredentials();
        credentials.setUserPassword("test-pat-value");

        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        DBPConnectionConfiguration config = new DBPConnectionConfiguration();
        Properties props = new Properties();

        authModel.collectConnectionProperties(container, credentials, config, props, true);
        Assertions.assertEquals("test-pat-value", props.getProperty(DremioConstants.PROP_TOKEN));
        Assertions.assertFalse(authModel.isUserNameApplicable());
    }
}
