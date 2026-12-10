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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.model.GenericDataType;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;

import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class ClickhouseDataTypeCacheTest extends DBeaverUnitTest {
    private final GenericStructContainer owner = mock(GenericStructContainer.class);

    @Test
    public void removesCaseOnlyAliasesAndTheirDuplicateArrays() throws Exception {
        GenericDataType bool = type("Bool", Types.BOOLEAN);
        GenericDataType enumeration = type("Enum", Types.NULL);
        ClickhouseDataTypeCache cache = cache(
            bool, type("bool", Types.NULL), enumeration, type("ENUM", Types.NULL));

        assertUniqueNames(cache);
        assertSame(bool, cache.getCachedObject("BOOL"));
        assertSame(enumeration, cache.getCachedObject("enum"));
        assertSame(bool, cache.getCachedObject("ARRAY(BOOL)").getComponentType(monitor));
        assertSame(enumeration, cache.getCachedObject("Array(ENUM)").getComponentType(monitor));
    }

    @Test
    public void prefersLaterAliasesWithUsableMetadata() throws Exception {
        GenericDataType bool = type("Bool", Types.BOOLEAN);
        ClickhouseDataTypeCache cache = cache(type("bool", Types.NULL), bool);

        assertUniqueNames(cache);
        assertSame(bool, cache.getCachedObject("bool"));
        assertSame(bool, cache.getCachedObject("Array(bool)").getComponentType(monitor));
    }

    @Test
    public void doesNotAddFallbackTypesForDifferentCaseSpellings() {
        GenericDataType bool = type("bool", Types.BOOLEAN);
        GenericDataType decimal = type("decimal", Types.DECIMAL);
        GenericDataType timestamp = type("datetime64", Types.TIMESTAMP);
        ClickhouseDataTypeCache cache = cache(bool, decimal, timestamp);

        assertUniqueNames(cache);
        assertSame(bool, cache.getCachedObject("Bool"));
        assertSame(decimal, cache.getCachedObject("Decimal"));
        assertSame(timestamp, cache.getCachedObject("DateTime64"));
        assertNotNull(cache.getCachedObject("Int128"));
        assertNotNull(cache.getCachedObject("UInt256"));
    }

    @Test
    public void keepsDistinctAliases() throws Exception {
        GenericDataType bool = type("Bool", Types.BOOLEAN);
        GenericDataType booleanAlias = type("Boolean", Types.BOOLEAN);
        ClickhouseDataTypeCache cache = cache(bool, booleanAlias);

        assertUniqueNames(cache);
        assertSame(bool, cache.getCachedObject("Bool"));
        assertSame(booleanAlias, cache.getCachedObject("Boolean"));
        assertSame(booleanAlias, cache.getCachedObject("Array(Boolean)").getComponentType(monitor));
    }

    @NotNull
    private GenericDataType type(@NotNull String name, int typeId) {
        return new GenericDataType(owner, typeId, name, null, false, false, 0, 0, 0);
    }

    @NotNull
    private ClickhouseDataTypeCache cache(@NotNull GenericDataType... types) {
        var cache = new ClickhouseDataTypeCache(owner);
        var objects = new ArrayList<>(Arrays.asList(types));
        cache.addCustomObjects(monitor, owner, objects);
        cache.setCache(objects);
        return cache;
    }

    private void assertUniqueNames(@NotNull ClickhouseDataTypeCache cache) {
        assertEquals(cache.getCachedObjects().size(), cache.getCachedObjects().stream()
            .map(type -> type.getName().toUpperCase(Locale.ROOT)).distinct().count());
    }
}
