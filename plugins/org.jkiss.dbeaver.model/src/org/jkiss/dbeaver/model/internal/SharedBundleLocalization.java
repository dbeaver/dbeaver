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
package org.jkiss.dbeaver.model.internal;

import org.eclipse.osgi.service.localization.BundleLocalization;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.utils.OsgiUtils;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.SynchronousBundleListener;

import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Adds {@code %bundle.symbolic.name/key} references to Eclipse extension localization.
 * The Equinox translator strips the percent sign before querying the resource bundle.
 */
public final class SharedBundleLocalization implements BundleLocalization, SynchronousBundleListener {
    private static final char BUNDLE_SEPARATOR = '/';

    private final BundleContext context;
    private final BundleLocalization delegate;
    private volatile ConcurrentMap<String, Optional<Bundle>> bundleCache = new ConcurrentHashMap<>();

    public SharedBundleLocalization(@NotNull BundleContext context, @NotNull BundleLocalization delegate) {
        this.context = context;
        this.delegate = delegate;
    }

    @NotNull
    @Override
    public ResourceBundle getLocalization(@NotNull Bundle bundle, @Nullable String locale) {
        // A plug-in with only shared references need not have localization files of its own.
        return new SharedResourceBundle(delegate.getLocalization(bundle, locale), locale);
    }

    @Override
    public void bundleChanged(@NotNull BundleEvent event) {
        switch (event.getType()) {
            case BundleEvent.UPDATED:
                // Updates can change a bundle's symbolic name, so invalidate both old and new names.
                bundleCache = new ConcurrentHashMap<>();
                break;
            case BundleEvent.INSTALLED:
            case BundleEvent.RESOLVED:
            case BundleEvent.UNRESOLVED:
            case BundleEvent.UNINSTALLED:
                String symbolicName = event.getBundle().getSymbolicName();
                if (symbolicName != null) {
                    bundleCache.remove(symbolicName);
                }
                break;
            default:
                break;
        }
    }

    private final class SharedResourceBundle extends ResourceBundle {
        @Nullable
        private final ResourceBundle local;
        @Nullable
        private final String locale;

        private SharedResourceBundle(@Nullable ResourceBundle local, @Nullable String locale) {
            this.local = local;
            this.locale = locale;
        }

        @Nullable
        @Override
        protected Object handleGetObject(@NotNull String key) {
            int separator = key.indexOf(BUNDLE_SEPARATOR);
            boolean sharedKey = separator > 0 && separator < key.length() - 1;
            if (local != null && (!sharedKey || local.containsKey(key))) {
                // Keep the ordinary-key fast path and local slash-key overrides.
                // Shared references should not allocate an exception for every expected local miss.
                return local.getObject(key);
            }
            if (!sharedKey) {
                return null;
            }
            Bundle target = bundleCache.computeIfAbsent(
                key.substring(0, separator),
                symbolicName -> Optional.ofNullable(OsgiUtils.findBundle(context, symbolicName))
            ).orElse(null);
            if (target == null) {
                return null;
            }
            // Use the original service, not this decorator: values are not recursively expanded.
            ResourceBundle resources = delegate.getLocalization(target, locale);
            return resources == null ? null : resources.getObject(key.substring(separator + 1));
        }

        @Override
        public boolean containsKey(@NotNull String key) {
            try {
                getObject(key);
                return true;
            } catch (MissingResourceException e) {
                return false;
            }
        }

        @NotNull
        @Override
        public Enumeration<String> getKeys() {
            // Shared keys are resolved on demand; only the contributing bundle's keys can be enumerated.
            return local == null ? Collections.emptyEnumeration() : local.getKeys();
        }

        @Nullable
        @Override
        public Locale getLocale() {
            return local == null ? null : local.getLocale();
        }

        @Nullable
        @Override
        public String getBaseBundleName() {
            return local == null ? null : local.getBaseBundleName();
        }
    }
}
