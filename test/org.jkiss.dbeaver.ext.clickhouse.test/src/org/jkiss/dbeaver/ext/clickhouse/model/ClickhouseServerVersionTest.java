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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.Nullable;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.osgi.framework.Version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ClickhouseServerVersionTest extends DBeaverUnitTest {

    @ParameterizedTest
    @CsvSource({
        // Upstream builds
        "'26.8.51.4', 26, 8, 51",
        "'24.10.0.11693', 24, 10, 0",
        "'23.8', 23, 8, 0",
        "'25', 25, 0, 0",
        // Vendor builds (e.g. Altinity) append a dotted suffix
        "'26.8.39.20001.altinityantalya', 26, 8, 39",
        "'26.6.8.20004.altinityantalya', 26, 6, 8",
        "'25.3.8.23.altinitystable', 25, 3, 8",
        "' 26.8.39.20001.altinityantalya ', 26, 8, 39",
    })
    public void parsesNumericVersionPrefix(@Nullable String versionString, int major, int minor, int micro) {
        assertEquals(new Version(major, minor, micro), ClickhouseDataSource.parseServerVersion(versionString));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "altinityantalya", "invalid.version"})
    public void returnsNullForNonVersionStrings(@Nullable String versionString) {
        assertNull(ClickhouseDataSource.parseServerVersion(versionString));
    }

    @Test
    public void returnsNullForNullAndOverflowingVersions() {
        assertNull(ClickhouseDataSource.parseServerVersion(null));
        assertNull(ClickhouseDataSource.parseServerVersion("99999999999999999999.1.1"));
    }

    @Test
    public void vendorSuffixDoesNotAffectJsonSerializationSupport() {
        Version minVersion = new Version(24, 10, 0);
        assertTrue(ClickhouseDataSource.parseServerVersion("26.8.39.20001.altinityantalya").compareTo(minVersion) >= 0);
        assertTrue(ClickhouseDataSource.parseServerVersion("24.10.0").compareTo(minVersion) >= 0);
        assertTrue(ClickhouseDataSource.parseServerVersion("24.9.9.9999").compareTo(minVersion) < 0);
    }
}