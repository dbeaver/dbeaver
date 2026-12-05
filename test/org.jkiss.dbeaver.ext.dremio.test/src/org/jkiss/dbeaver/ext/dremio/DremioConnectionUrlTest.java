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

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class DremioConnectionUrlTest extends DBeaverUnitTest {

    @Test
    public void buildsUrlWithHostPortAndProjectId() {
        Assertions.assertEquals(
            "jdbc:arrow-flight-sql://data.eu.dremio.cloud:443/?catalog=12345678-1234-1234-1234-1234567890ab",
            DremioDataSourceProvider.buildFlightSqlUrl(
                "data.eu.dremio.cloud",
                "443",
                "443",
                "12345678-1234-1234-1234-1234567890ab"
            )
        );
    }

    @Test
    public void buildsUrlWithoutProjectIdAndStripsScheme() {
        Assertions.assertEquals(
            "jdbc:arrow-flight-sql://data.dremio.cloud:443/",
            DremioDataSourceProvider.buildFlightSqlUrl(
                "https://data.dremio.cloud/",
                "",
                "443",
                ""
            )
        );
    }

    @Test
    public void extractsEmbeddedPortWhenPortFieldEmpty() {
        Assertions.assertEquals(
            "jdbc:arrow-flight-sql://dremio.internal:32010/",
            DremioDataSourceProvider.buildFlightSqlUrl(
                "dremio.internal:32010",
                "",
                "443",
                null
            )
        );
    }

    @Test
    public void stripsQueryParametersFromHost() {
        Assertions.assertEquals(
            "jdbc:arrow-flight-sql://data.dremio.cloud:443/?catalog=proj-1",
            DremioDataSourceProvider.buildFlightSqlUrl(
                "data.dremio.cloud?useEncryption=false",
                "443",
                "443",
                "proj-1"
            )
        );
    }
}
