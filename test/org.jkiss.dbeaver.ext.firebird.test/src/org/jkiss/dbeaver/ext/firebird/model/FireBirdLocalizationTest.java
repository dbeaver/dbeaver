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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.firebird.internal.FireBirdMessages;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.runtime.properties.ObjectAttributeDescriptor;
import org.jkiss.dbeaver.runtime.properties.ObjectPropertyDescriptor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

public class FireBirdLocalizationTest extends DBeaverUnitTest {
    private static final List<String> LOCALES = List.of(
        "", "ar", "de", "es", "fr", "it", "ja", "ko", "pl", "pt_BR", "ro", "ru", "tw", "uk", "zh");
    private static final List<String> BUNDLES = List.of(
        "/OSGI-INF/l10n/bundle",
        "/org/jkiss/dbeaver/ext/firebird/internal/FireBirdMessages",
        "/org/jkiss/dbeaver/ext/firebird/internal/FireBirdDependencyMessages");
    private static final List<Class<?>> OBJECT_CLASSES = List.of(
        FireBirdCharacterSet.class, FireBirdCollation.class, FireBirdDependency.class, FireBirdException.class,
        FireBirdPackage.class, FireBirdPackageRoutine.class, FireBirdRole.class, FireBirdRoleMember.class, FireBirdUser.class);

    @Test
    public void allSupportedLocalesContainEveryEnglishKeyWithoutFallback() throws IOException {
        for (String bundle : BUNDLES) {
            Properties english = loadProperties(FireBirdMessages.class, bundle + ".properties");
            for (String locale : LOCALES) {
                String resource = bundle + (locale.isEmpty() ? "" : "_" + locale) + ".properties";
                Properties localized = loadProperties(FireBirdMessages.class, resource);
                for (String key : english.stringPropertyNames()) {
                    String value = localized.getProperty(key);
                    Assertions.assertNotNull(value, resource + ": missing " + key);
                    Assertions.assertFalse(value.isBlank(), resource + ": empty " + key);
                }
            }
        }
    }

    @Test
    public void commonPropertiesUseSharedTranslationsForEveryLocale() throws IOException {
        for (String locale : LOCALES) {
            String suffix = locale.isEmpty() ? "" : "_" + locale;
            Properties common = loadProperties(DBSObject.class, "/OSGI-INF/l10n/bundle" + suffix + ".properties");
            for (Class<?> objectClass : OBJECT_CLASSES) {
                List<ObjectPropertyDescriptor> properties = ObjectAttributeDescriptor.extractAnnotations(
                    null, objectClass, null, locale.isEmpty() ? "en" : locale);
                Assertions.assertTrue(properties.stream().anyMatch(property -> "name".equals(property.getId())), objectClass.getName());
                for (ObjectPropertyDescriptor property : properties) {
                    String id = property.getId();
                    Assertions.assertNotEquals(id, property.getDisplayName(), objectClass.getName() + ": untranslated " + id);
                    if ("name".equals(id) || "description".equals(id)) {
                        String expected = common.getProperty("meta." + DBSObject.class.getName() + "." + id + ".name");
                        Assertions.assertNotNull(expected, locale + ": missing shared " + id);
                        Assertions.assertEquals(expected, property.getDisplayName(), objectClass.getName() + ": " + locale + ": " + id);
                    }
                }
            }
        }
    }

    @NotNull
    private static Properties loadProperties(@NotNull Class<?> owner, @NotNull String resource) throws IOException {
        Properties properties = new Properties();
        try (InputStream stream = owner.getResourceAsStream(resource)) {
            Assertions.assertNotNull(stream, resource);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
        }
        return properties;
    }
}
