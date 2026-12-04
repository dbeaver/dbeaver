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
import org.jkiss.dbeaver.Log;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

public final class ExtensionLocalizationUtils {
    private static final Log log = Log.getLog(ExtensionLocalizationUtils.class);
    private static final String SHARED_TEXT_PREFIX = "@common.";
    private static final String SHARED_TEXT_BUNDLE = "OSGI-INF.l10n.bundle";

    private ExtensionLocalizationUtils() {
    }

    /**
     * Ordinary Eclipse NLS keys belong to the contributing bundle.
     * {@code @common.*} references explicitly use the model bundle's shared connection text.
     */
    @Nullable
    public static String readDisplayAttribute(
        @NotNull IConfigurationElement element,
        @NotNull String attribute,
        @Nullable String locale
    ) {
        String value = element.getAttribute(attribute);
        if (value != null && value.startsWith(SHARED_TEXT_PREFIX)) {
            Locale displayLocale = locale == null ? Locale.getDefault() : Locale.forLanguageTag(locale.replace('_', '-'));
            try {
                return ResourceBundle.getBundle(
                    SHARED_TEXT_BUNDLE,
                    displayLocale,
                    ExtensionLocalizationUtils.class.getClassLoader(),
                    ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
                ).getString(value.substring(1));
            } catch (MissingResourceException e) {
                log.warn("Missing shared connection text: " + value, e);
                return value;
            }
        }
        return locale != null && isMultiLanguage() ? element.getAttribute(attribute, locale) : value;
    }

    private static boolean isMultiLanguage() {
        var registry = RegistryFactory.getRegistry();
        return registry != null && registry.isMultiLanguage();
    }
}
