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
package org.jkiss.dbeaver.ext.hsqldb;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.hsqldb.model.HSQLDataSource;
import org.jkiss.dbeaver.ext.hsqldb.model.HsqlServerConnectionValidator;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConnectionValidator;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockMakers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

public class HsqlConnectionValidationTest {
    private final HsqlServerConnectionValidator validator = new HsqlServerConnectionValidator();

    private final DBPPlatform platform = Mockito.mock(DBPPlatform.class, Mockito.RETURNS_DEEP_STUBS);
    private MockedStatic<DBWorkbench> workbench;

    @BeforeEach
    public void setUp() {
        workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker(MockMakers.INLINE));
        workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(true);
    }

    @AfterEach
    public void tearDown() {
        workbench.close();
    }

    @Test
    public void allowsNetworkModes() {
        for (String protocol : List.of("hsql", "hsqls", "http", "https")) {
            String url = "jdbc:hsqldb:" + protocol + "://db.example:9001/catalog;readonly=true";
            Assertions.assertDoesNotThrow(() -> validator.validateConnectionProperties(url, new Properties()), protocol);
        }
        Assertions.assertDoesNotThrow(() -> validator.validateConnectionProperties("jdbc:hsqldb:HSQL://[::1]/", new Properties()));
    }

    @Test
    public void rejectsLocalAndUnrecognizedModes() {
        for (String target : List.of("", ".", "db", "file:db", "MEM:db", "res:db", "unknown://host/db", "hsql://", "http:///db")) {
            String url = "jdbc:hsqldb:" + target;
            Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(url, new Properties()), target);
        }
    }

    @Test
    public void checksEffectiveURLBeforeOpeningDatabase(@NotNull @TempDir Path directory) throws IOException {
        String local = "jdbc:hsqldb:" + directory.resolve("db");
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(local, new Properties()));
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(null, new Properties()));
        try (var files = Files.list(directory)) {
            Assertions.assertTrue(files.findAny().isEmpty());
        }
    }

    @Test
    public void providesFallbackOnlyForNonEmbeddedDrivers() {
        var container = Mockito.mock(DBPDataSourceContainer.class, Mockito.RETURNS_DEEP_STUBS);
        var dataSource = Mockito.mock(HSQLDataSource.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doReturn(container).when(dataSource).getContainer();
        Assertions.assertInstanceOf(HsqlServerConnectionValidator.class, dataSource.getAdapter(JDBCConnectionValidator.class));

        Mockito.when(container.getDriver().isEmbedded()).thenReturn(true);
        Assertions.assertNull(dataSource.getAdapter(JDBCConnectionValidator.class));
    }

    @Test
    public void preservesStandaloneConnections() {
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(false);
        Assertions.assertDoesNotThrow(() -> validator.validateConnectionProperties("jdbc:hsqldb:mem:test", new Properties()));
    }
}
