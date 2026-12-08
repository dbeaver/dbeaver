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
package org.jkiss.dbeaver.model.file;

import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IContributor;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class FileTypeHandlerDescriptorTest {
    @Test
    void usesConfiguredName() {
        Assertions.assertEquals("Flat files", createDescriptor("Flat files").getName());
    }

    @Test
    void missingNameFallsBackToHandlerId() {
        Assertions.assertEquals("test", createDescriptor(null).getName());
    }

    @Test
    void emptyNameFallsBackToHandlerId() {
        Assertions.assertEquals("test", createDescriptor("").getName());
    }

    @Test
    void legacyHandlerIsOptional() {
        Assertions.assertNull(createDescriptor("CSV").getLegacyHandlerId());
    }

    @Test
    void usesConfiguredLegacyHandler() {
        Assertions.assertEquals("ff", createDescriptor("CSV", "ff").getLegacyHandlerId());
    }

    @NotNull
    private FileTypeHandlerDescriptor createDescriptor(@Nullable String name) {
        return createDescriptor(name, null);
    }

    @NotNull
    private FileTypeHandlerDescriptor createDescriptor(@Nullable String name, @Nullable String legacyHandlerId) {
        IContributor contributor = Mockito.mock(IContributor.class);
        Mockito.when(contributor.getName()).thenReturn("org.jkiss.dbeaver.test.platform");
        IConfigurationElement config = Mockito.mock(IConfigurationElement.class);
        Mockito.when(config.getContributor()).thenReturn(contributor);
        Mockito.when(config.getAttribute("id")).thenReturn("test");
        Mockito.when(config.getAttribute("name")).thenReturn(name);
        Mockito.when(config.getAttribute("legacyHandlerId")).thenReturn(legacyHandlerId);
        Mockito.when(config.getAttribute("class")).thenReturn(FileOpenHandler.class.getName());
        Mockito.when(config.getChildren("extension")).thenReturn(new IConfigurationElement[0]);
        return new FileTypeHandlerDescriptor(config);
    }
}
