/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2026 DBeaver Corp and others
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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.eclipse.core.runtime.Platform;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.connection.DBPDriverConstants;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCConnectionValidator;
import org.jkiss.dbeaver.registry.DataSourceProviderRegistry;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ClickhouseConnectionValidatorTest extends DBeaverUnitTest {
    private static final String URL = "jdbc:clickhouse://localhost:8123/default";

    private JDBCConnectionValidator validator;

    @BeforeEach
    public void loadDriverValidator() throws Exception {
        var driver = DataSourceProviderRegistry.getInstance().getDataSourceProvider("clickhouse").getDriver("com_clickhouse");
        Object validatorId = driver.getDriverParameter(DBPDriverConstants.PARAM_CONNECTION_VALIDATOR);
        var declaration = Arrays.stream(Platform.getExtensionRegistry()
                .getConfigurationElementsFor("org.jkiss.dbeaver.connectionValidator"))
            .filter(element -> element.getAttribute("id").equals(validatorId))
            .findFirst()
            .orElseThrow();
        validator = (JDBCConnectionValidator) declaration.createExecutableExtension("class");
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "false"})
    public void rejectsLocalFileInDriverProperties(@NotNull String value) {
        Properties properties = new Properties();
        properties.setProperty("localFile", value);

        assertThrows(DBCException.class, () -> validator.validateConnectionProperties(URL, properties));
    }

    @ParameterizedTest
    @ValueSource(strings = {"localFile=true", "localFile=false", "local%46ile=false"})
    public void rejectsLocalFileInUrl(@NotNull String options) {
        assertThrows(DBCException.class, () -> validator.validateConnectionProperties(URL + "?" + options, new Properties()));
    }

    @Test
    public void allowsStandardConnection() {
        Properties properties = new Properties();
        properties.setProperty("user", "default");

        assertDoesNotThrow(() -> validator.validateConnectionProperties(URL + "?compress=true&password=one%25%2Btwo", properties));
        assertDoesNotThrow(() -> validator.validateConnectionProperties("jdbc:ch:https://localhost:8443/default?compress=true", properties));
    }

    @Test
    public void allowsLegacyDriverWithoutLocalFileAccess() {
        assertDoesNotThrow(() -> validator.validateConnectionProperties(URL + "?clickhouse.jdbc.v1=true", new Properties()));
    }
}
