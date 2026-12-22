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
package org.jkiss.dbeaver.utils;

import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.RegistryFactory;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

public final class ExtensionLocalizationUtils {
    private ExtensionLocalizationUtils() {
    }

    /**
     * Let the extension registry resolve both local and cross-bundle messages.
     */
    @Nullable
    public static String readDisplayAttribute(
        @NotNull IConfigurationElement element,
        @NotNull String attribute,
        @Nullable String locale
    ) {
        return locale != null && isMultiLanguage() ? element.getAttribute(attribute, locale) : element.getAttribute(attribute);
    }

    private static boolean isMultiLanguage() {
        var registry = RegistryFactory.getRegistry();
        return registry != null && registry.isMultiLanguage();
    }
}
