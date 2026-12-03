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

package org.jkiss.dbeaver.ui;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBIconComposite;
import org.jkiss.dbeaver.model.DBPImage;
import org.osgi.framework.FrameworkUtil;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Selects exported menu artwork without changing the icon used in other contexts.
 */
final class MenuIcons {
    private static final Log log = Log.getLog(MenuIcons.class);
    private static final String ROLE_MAPPING = "/icons/menu-icons.properties";
    private static final Map<String, String> replacements = loadReplacements();

    private MenuIcons() {
    }

    static boolean hasReplacement(@Nullable String location) {
        return location != null && replacements.containsKey(location);
    }

    @NotNull
    static DBPImage resolve(@NotNull DBPImage icon) {
        if (icon instanceof DBIconComposite composite) {
            DBPImage main = resolve(composite.getMain());
            if (main == composite.getMain()) {
                return icon;
            }
            // Only the base role changes. Runtime decorations keep their original colors and positions.
            return new DBIconComposite(main, composite.isDisabled(), composite.getTopLeft(), composite.getTopRight(),
                composite.getBottomLeft(), composite.getBottomRight());
        }
        String location = replacements.get(icon.getLocation());
        return location == null ? icon : new DBIcon(location);
    }

    @NotNull
    private static Map<String, String> loadReplacements() {
        Properties properties = new Properties();
        // Development classpaths can omit the bundle root. Resolve packaged resources through the bundle itself.
        var bundle = FrameworkUtil.getBundle(MenuIcons.class);
        var resource = bundle == null ? MenuIcons.class.getResource(ROLE_MAPPING) : bundle.getEntry(ROLE_MAPPING);
        if (resource == null) {
            log.warn("Menu icon role mapping is missing");
            return Map.of();
        }
        try (var stream = resource.openStream()) {
            properties.load(stream);
        } catch (IOException e) {
            log.warn("Error reading menu icon roles", e);
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        for (String source : properties.stringPropertyNames()) {
            result.put(source, properties.getProperty(source));
        }
        return Map.copyOf(result);
    }
}
