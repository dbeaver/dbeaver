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
package org.jkiss.dbeaver.ext.databricks;

import org.jkiss.dbeaver.ext.databricks.model.DatabricksConnectionValidator;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Properties;

public class DatabricksConnectionValidatorTest {
    private static final String URL = "jdbc:databricks://example.com:443/default;httpPath=/sql/1.0/warehouses/example";
    private final DatabricksConnectionValidator validator = new DatabricksConnectionValidator();

    @Test
    public void rejectsLocalPathsInProperties() {
        Properties properties = new Properties();
        properties.setProperty("VolumeOperationAllowedLocalPaths", "/data");
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(URL, properties));
    }

    @Test
    public void rejectsStagingPaths() {
        Properties properties = new Properties();
        properties.setProperty("StagingAllowedLocalPaths", "/data");
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(URL, properties));
        String url = URL + ";StagingAllowedLocalPaths=/data";
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(url, new Properties()));
    }

    @Test
    public void rejectsLocalPathsInUrlIgnoringCase() {
        String url = URL + ";volumeoperationallowedlocalpaths=/data;SSL=1";
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(url, new Properties()));
    }

    @Test
    public void rejectsEncodedLocalPathsParameter() {
        String url = URL + ";%56olumeOperationAllowedLocalPaths=/data";
        Assertions.assertThrows(DBCException.class, () -> validator.validateConnectionProperties(url, new Properties()));
    }

    @Test
    public void acceptsRegularConnection() {
        Properties properties = new Properties();
        properties.setProperty("AuthMech", "3");
        Assertions.assertDoesNotThrow(() -> validator.validateConnectionProperties(URL + ";SSL=1", properties));
    }
}
