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

package org.jkiss.dbeaver.ui.internal;

import org.eclipse.jface.internal.provisional.resource.IImageURLModifier;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;

import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Supplies application artwork for selected Eclipse icons without modifying dependency bundles.
 */
final class EclipseIconReplacements implements IImageURLModifier {
    private static final Log log = Log.getLog(EclipseIconReplacements.class);
    private static final String ROLE_MAPPING = "/icons/eclipse-icons.properties";
    private final Map<String, URL> replacements;

    EclipseIconReplacements(@NotNull BundleContext context) {
        replacements = loadReplacements(context);
    }

    @Nullable
    @Override
    public URL modifyURL(@NotNull URL originalURL) {
        // String keys avoid URL.equals(), which can perform DNS lookups on the UI thread.
        return replacements.get(originalURL.toExternalForm());
    }

    @NotNull
    private static Map<String, URL> loadReplacements(@NotNull BundleContext context) {
        Bundle owner = context.getBundle();
        URL mapping = owner.getEntry(ROLE_MAPPING);
        if (mapping == null) {
            log.warn("Eclipse icon role mapping is missing");
            return Map.of();
        }
        Properties roles = new Properties();
        try (var stream = mapping.openStream()) {
            roles.load(stream);
        } catch (IOException e) {
            log.warn("Error reading Eclipse icon roles", e);
            return Map.of();
        }
        Map<String, Bundle> bundles = new HashMap<>();
        for (Bundle bundle : context.getBundles()) {
            bundles.put(bundle.getSymbolicName(), bundle);
        }
        Map<String, URL> result = new HashMap<>();
        for (String source : roles.stringPropertyNames()) {
            int separator = source.indexOf('/');
            Bundle bundle = bundles.get(source.substring(0, separator));
            if (bundle == null) {
                // EGit is optional; do not activate or require it just to replace its artwork.
                continue;
            }
            URL original = bundle.getEntry(source.substring(separator + 1));
            URL replacement = owner.getEntry(roles.getProperty(source));
            if (original == null || replacement == null) {
                log.warn("Cannot resolve Eclipse icon role: " + source);
                continue;
            }
            // FileLocator.find() supplies bundleentry URLs; E4 models can use platform URLs.
            result.put(original.toExternalForm(), replacement);
            result.put("platform:/plugin/" + source, replacement);
        }
        return Map.copyOf(result);
    }
}
