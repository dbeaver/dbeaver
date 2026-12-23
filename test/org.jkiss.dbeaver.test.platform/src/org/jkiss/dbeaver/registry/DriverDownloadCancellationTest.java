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

import org.eclipse.core.runtime.NullProgressMonitor;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.app.DBPApplication;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DefaultProgressMonitor;
import org.jkiss.dbeaver.registry.driver.DriverLoaderDescriptor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class DriverDownloadCancellationTest {
    @Test
    void canceledDownloadStopsConnectionAndAllowsRetry() throws Exception {
        DBPPlatform platform = Mockito.mock(DBPPlatform.class);
        DBPApplication application = Mockito.mock(DBPApplication.class);
        Mockito.when(platform.getApplication()).thenReturn(application);

        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            TestDataSourceDescriptor dataSource = Mockito.mock(TestDataSourceDescriptor.class);
            DBPDriver driver = Mockito.mock(DBPDriver.class);
            DriverLoaderDescriptor loader = Mockito.mock(DriverLoaderDescriptor.class);
            DefaultProgressMonitor monitor = new DefaultProgressMonitor(new NullProgressMonitor());
            Mockito.when(dataSource.getDriver()).thenReturn(driver);
            Mockito.when(dataSource.getRegistry()).thenReturn(Mockito.mock(DBPDataSourceRegistry.class));
            Mockito.doCallRealMethod().when(dataSource).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
            Mockito.doCallRealMethod().when(dataSource).isConnecting();
            Mockito.doCallRealMethod().when(loader).validateFilesPresence(monitor);
            Mockito.doAnswer(invocation -> loader.validateFilesPresence(monitor))
                .when(driver).validateFilesPresence(monitor, dataSource);

            Assertions.assertFalse(dataSource.connect(monitor, true, true));
            Assertions.assertTrue(monitor.isCanceled());
            Assertions.assertFalse(dataSource.isConnecting());
            Mockito.verify(loader).downloadDriverLibraries(monitor, false, false);
            Mockito.verify(dataSource, Mockito.never()).openConnectionDetached(Mockito.any(), Mockito.anyBoolean());

            // A fresh connection attempt must not inherit cancellation from the previous download.
            DefaultProgressMonitor retryMonitor = new DefaultProgressMonitor(new NullProgressMonitor());
            DBPDataSource connection = Mockito.mock(DBPDataSource.class);
            Mockito.doReturn(connection).when(dataSource).openConnectionDetached(retryMonitor, false);

            Assertions.assertTrue(dataSource.connect(retryMonitor, true, true));
            Assertions.assertFalse(retryMonitor.isCanceled());
            Assertions.assertFalse(dataSource.isConnecting());
            Mockito.verify(driver).validateFilesPresence(retryMonitor, dataSource);
        }
    }

    // Expose the hook publicly because test and production bundles have separate class loaders.
    public abstract static class TestDataSourceDescriptor extends DataSourceDescriptor {
        protected TestDataSourceDescriptor(@NotNull DataSourceDescriptor source, @NotNull DBPDataSourceRegistry registry) {
            super(source, registry);
        }

        @Nullable
        @Override
        public abstract DBPDataSource openConnectionDetached(
            @NotNull DBRProgressMonitor monitor,
            boolean detachedProcess
        ) throws DBException;
    }
}
