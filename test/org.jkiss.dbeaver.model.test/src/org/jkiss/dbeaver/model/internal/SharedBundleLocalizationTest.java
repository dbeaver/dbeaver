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

import org.eclipse.core.runtime.ContributorFactorySimple;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.eclipse.core.runtime.RegistryFactory;
import org.eclipse.osgi.service.localization.BundleLocalization;
import org.jkiss.code.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleEvent;
import org.osgi.framework.Version;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.ListResourceBundle;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SharedBundleLocalizationTest {
    private final BundleContext context = mock(BundleContext.class);
    private final BundleLocalization delegate = mock(BundleLocalization.class);
    private final Bundle source = mock(Bundle.class);
    private final Bundle target = bundle("shared.bundle", "1.0.0", 1, Bundle.RESOLVED);
    private final SharedBundleLocalization localization = new SharedBundleLocalization(context, delegate);

    @BeforeEach
    void setUp() {
        when(context.getBundles()).thenReturn(new Bundle[] {target});
    }

    @Test
    void preservesLocalKeysIncludingLiteralCrossBundleKeys() {
        ResourceBundle local = resources(Map.of("settings", "Local settings", "shared.bundle/settings", "Local override"));
        when(delegate.getLocalization(source, null)).thenReturn(local);

        ResourceBundle result = localization.getLocalization(source, null);
        assertEquals("Local settings", result.getString("settings"));
        assertEquals("Local override", result.getString("shared.bundle/settings"));
        assertEquals(local.keySet(), result.keySet());
        verify(delegate, never()).getLocalization(target, null);
        verifyNoInteractions(context);
    }

    @Test
    void resolvesSharedKeysWithoutLocalPropertiesAndPreservesLocale() {
        for (String locale : new String[] {null, "", "pt_BR"}) {
            when(delegate.getLocalization(target, locale)).thenReturn(resources(Map.of("settings", "Shared " + locale)));
            ResourceBundle result = localization.getLocalization(source, locale);
            assertEquals("Shared " + locale, result.getString("shared.bundle/settings"));
            assertTrue(result.containsKey("shared.bundle/settings"));
            assertTrue(Collections.list(result.getKeys()).isEmpty());
            verify(delegate, atLeastOnce()).getLocalization(target, locale);
        }
    }

    @Test
    void fallsBackToSharedKeysAfterLocalMiss() {
        when(delegate.getLocalization(source, "de")).thenReturn(resources(Map.of("local", "Local")));
        when(delegate.getLocalization(target, "de")).thenReturn(resources(Map.of("settings", "Einstellungen")));

        ResourceBundle result = localization.getLocalization(source, "de");
        assertEquals("Local", result.getString("local"));
        assertEquals("Einstellungen", result.getString("shared.bundle/settings"));
    }

    @Test
    void missingAndMalformedKeysRetainMissingResourceSemantics() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Settings")));
        ResourceBundle result = localization.getLocalization(source, null);

        for (String key : new String[] {"", "settings", "/settings", "shared.bundle/", "absent.bundle/settings", "shared.bundle/absent"}) {
            assertFalse(result.containsKey(key), key);
            assertThrows(MissingResourceException.class, () -> result.getString(key), key);
        }
    }

    @Test
    void targetWithoutLocalizationIsAMissingResource() {
        ResourceBundle result = localization.getLocalization(source, null);
        assertThrows(MissingResourceException.class, () -> result.getString("shared.bundle/settings"));
    }

    @Test
    void selectsHighestResolvedVersionAndUsesBundleIdToBreakTies() {
        Bundle newer = bundle("shared.bundle", "2.0.0", 3, Bundle.RESOLVED);
        Bundle sameVersion = bundle("shared.bundle", "2.0.0", 2, Bundle.ACTIVE);
        Bundle installed = bundle("shared.bundle", "3.0.0", 4, Bundle.INSTALLED);
        Bundle uninstalled = bundle("shared.bundle", "4.0.0", 5, Bundle.UNINSTALLED);
        when(context.getBundles()).thenReturn(new Bundle[] {installed, newer, target, sameVersion, uninstalled});
        when(delegate.getLocalization(sameVersion, null)).thenReturn(resources(Map.of("settings", "Selected")));

        assertEquals("Selected", localization.getLocalization(source, null).getString("shared.bundle/settings"));
        verify(delegate, never()).getLocalization(newer, null);
        verify(delegate, never()).getLocalization(installed, null);
        verify(delegate, never()).getLocalization(uninstalled, null);
    }

    @Test
    void doesNotActivateTargetOrRecursivelyExpandPropertyValues() throws Exception {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "%shared.bundle/settings")));

        assertEquals("%shared.bundle/settings", localization.getLocalization(source, null).getString("shared.bundle/settings"));
        verify(target, never()).start();
        verify(target, never()).start(anyInt());
    }

    @Test
    void resolvesSharedConfirmationWithoutUiBundleInstalled() throws Exception {
        Bundle model = bundle("org.jkiss.dbeaver.model", "1.0.0", 2, Bundle.RESOLVED);
        when(context.getBundles()).thenReturn(new Bundle[] {model});
        when(delegate.getLocalization(model, "ru")).thenReturn(resources(Map.of("confirm.dontAskAgain", "Больше не спрашивать")));

        assertEquals("Больше не спрашивать", localization.getLocalization(source, "ru").getString(
            "org.jkiss.dbeaver.model/confirm.dontAskAgain"
        ));
        verify(model, never()).start();
        verify(model, never()).start(anyInt());
    }

    @Test
    void allowsSlashInTargetMessageKey() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("section/settings", "Settings")));
        assertEquals("Settings", localization.getLocalization(source, null).getString("shared.bundle/section/settings"));
    }

    @Test
    void invalidatesCachedBundleWhenItBecomesUnresolved() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Settings")));
        ResourceBundle result = localization.getLocalization(source, null);
        assertEquals("Settings", result.getString("shared.bundle/settings"));

        when(context.getBundles()).thenReturn(new Bundle[0]);
        localization.bundleChanged(new BundleEvent(BundleEvent.UNRESOLVED, target));
        assertFalse(result.containsKey("shared.bundle/settings"));
    }

    @Test
    void scansOnlyOnceForThousandsOfSharedReferencesAcrossResourceBundlesAndLocales() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Settings")));
        when(delegate.getLocalization(target, "de")).thenReturn(resources(Map.of("settings", "Einstellungen")));
        ResourceBundle result = localization.getLocalization(source, null);
        for (int i = 0; i < 1000; i++) {
            assertEquals("Settings", result.getString("shared.bundle/settings"));
        }
        assertEquals("Einstellungen", localization.getLocalization(source, "de").getString("shared.bundle/settings"));
        verify(context).getBundles();
    }

    @Test
    void cachesMissesUntilMatchingBundleIsResolved() {
        when(context.getBundles()).thenReturn(new Bundle[0]);
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Settings")));
        ResourceBundle result = localization.getLocalization(source, null);
        for (int i = 0; i < 1000; i++) {
            assertFalse(result.containsKey("shared.bundle/settings"));
        }
        verify(context).getBundles();

        when(context.getBundles()).thenReturn(new Bundle[] {target});
        localization.bundleChanged(new BundleEvent(BundleEvent.RESOLVED, target));
        assertEquals("Settings", result.getString("shared.bundle/settings"));
        verify(context, times(2)).getBundles();
    }

    @Test
    void ignoresLifecycleEventsForUnrelatedBundles() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Settings")));
        ResourceBundle result = localization.getLocalization(source, null);
        assertEquals("Settings", result.getString("shared.bundle/settings"));

        Bundle other = bundle("other.bundle", "1.0.0", 2, Bundle.RESOLVED);
        localization.bundleChanged(new BundleEvent(BundleEvent.RESOLVED, other));
        assertEquals("Settings", result.getString("shared.bundle/settings"));
        localization.bundleChanged(new BundleEvent(BundleEvent.STARTED, target));
        assertEquals("Settings", result.getString("shared.bundle/settings"));
        verify(context).getBundles();
    }

    @Test
    void selectsNewerVersionWhenItIsResolved() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Original")));
        ResourceBundle result = localization.getLocalization(source, null);
        assertEquals("Original", result.getString("shared.bundle/settings"));

        Bundle newer = bundle("shared.bundle", "2.0.0", 2, Bundle.RESOLVED);
        when(context.getBundles()).thenReturn(new Bundle[] {target, newer});
        when(delegate.getLocalization(newer, null)).thenReturn(resources(Map.of("settings", "Newer")));
        localization.bundleChanged(new BundleEvent(BundleEvent.RESOLVED, newer));
        assertEquals("Newer", result.getString("shared.bundle/settings"));

        when(context.getBundles()).thenReturn(new Bundle[] {target});
        localization.bundleChanged(new BundleEvent(BundleEvent.UNINSTALLED, newer));
        assertEquals("Original", result.getString("shared.bundle/settings"));
    }

    @Test
    void updatesInvalidateOldAndNewSymbolicNames() {
        when(delegate.getLocalization(target, null)).thenReturn(resources(Map.of("settings", "Settings")));
        ResourceBundle result = localization.getLocalization(source, null);
        assertEquals("Settings", result.getString("shared.bundle/settings"));
        assertFalse(result.containsKey("renamed.bundle/settings"));

        when(target.getSymbolicName()).thenReturn("renamed.bundle");
        localization.bundleChanged(new BundleEvent(BundleEvent.UPDATED, target));
        assertFalse(result.containsKey("shared.bundle/settings"));
        assertEquals("Settings", result.getString("renamed.bundle/settings"));
    }

    @Test
    void extensionRegistryResolvesSharedAttributeAndExtensionPointLabels() {
        when(delegate.getLocalization(target, "de")).thenReturn(resources(Map.of("settings", "Einstellungen")));
        Object token = new Object();
        IExtensionRegistry registry = RegistryFactory.createRegistry(null, token, token);
        String xml = """
            <plugin>
                <extension-point id="pages" name="%shared.bundle/settings"/>
                <extension point="test.pages" id="settings">
                    <page name="%shared.bundle/settings"/>
                </extension>
            </plugin>
            """;
        try {
            assertTrue(registry.addContribution(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                ContributorFactorySimple.createContributor("test"),
                false,
                "plugin.xml",
                localization.getLocalization(source, "de"),
                token
            ));
            assertEquals("Einstellungen", registry.getExtensionPoint("test.pages").getLabel());
            assertEquals("Einstellungen", registry.getConfigurationElementsFor("test.pages")[0].getAttribute("name"));
        } finally {
            registry.stop(token);
        }
    }

    @NotNull
    private static Bundle bundle(@NotNull String name, @NotNull String version, long id, int state) {
        Bundle bundle = mock(Bundle.class);
        when(bundle.getSymbolicName()).thenReturn(name);
        when(bundle.getVersion()).thenReturn(Version.parseVersion(version));
        when(bundle.getBundleId()).thenReturn(id);
        when(bundle.getState()).thenReturn(state);
        return bundle;
    }

    @NotNull
    private static ResourceBundle resources(@NotNull Map<String, String> values) {
        return new ListResourceBundle() {
            @NotNull
            @Override
            protected Object[][] getContents() {
                return values.entrySet().stream().map(entry -> new Object[] {entry.getKey(), entry.getValue()}).toArray(Object[][]::new);
            }
        };
    }
}
