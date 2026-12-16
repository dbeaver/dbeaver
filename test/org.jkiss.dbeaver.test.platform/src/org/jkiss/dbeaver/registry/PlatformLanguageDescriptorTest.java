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

import org.eclipse.core.runtime.ContributorFactorySimple;
import org.eclipse.core.runtime.IConfigurationElement;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.registry.language.PlatformLanguageDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

class PlatformLanguageDescriptorTest {
    @ParameterizedTest
    @CsvSource({"tw, zh-TW, zh-TW", "pt_BR, , pt_BR"})
    void resolvesLanguageTagWithoutChangingCode(@NotNull String code, @Nullable String languageTag, @NotNull String expected) {
        var config = Mockito.mock(IConfigurationElement.class);
        Mockito.when(config.getContributor()).thenReturn(ContributorFactorySimple.createContributor("org.jkiss.dbeaver.registry"));
        Mockito.when(config.getChildren("objectType")).thenReturn(new IConfigurationElement[0]);
        Mockito.when(config.getAttribute(RegistryConstants.ATTR_CODE)).thenReturn(code);
        Mockito.when(config.getAttribute("languageTag")).thenReturn(languageTag);

        var language = new PlatformLanguageDescriptor(config);
        Assertions.assertEquals(expected, language.getLanguageTag());
        Assertions.assertEquals(code, language.getCode());
    }
}
