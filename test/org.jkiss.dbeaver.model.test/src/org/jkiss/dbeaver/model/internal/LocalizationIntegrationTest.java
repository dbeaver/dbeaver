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
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.RegistryFactory;
import org.eclipse.core.runtime.spi.RegistryStrategy;
import org.eclipse.osgi.service.localization.BundleLocalization;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.utils.OsgiUtils;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceReference;

import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.*;

class LocalizationIntegrationTest {
    @Test
    void modelRetainsLazyActivationAndBundleContextForExistingLaunches() {
        Bundle model = FrameworkUtil.getBundle(ModelActivator.class);
        Assumptions.assumeTrue(model != null, "Requires the OSGi test runtime");
        assertEquals(Constants.ACTIVATION_LAZY, model.getHeaders("").get(Constants.BUNDLE_ACTIVATIONPOLICY));
        assertNotNull(model.getBundleContext());
    }

    @Test
    void sqlConfirmationsUseDefaultLabelWithoutTheSharedRegistryDecorator() throws Exception {
        Bundle model = FrameworkUtil.getBundle(ModelActivator.class);
        Assumptions.assumeTrue(model != null, "Requires the OSGi test runtime");
        Bundle sql = OsgiUtils.findBundle(model.getBundleContext(), "org.jkiss.dbeaver.model.sql");
        assertNotNull(sql);
        Object token = new Object();
        // An Eclipse IDE may have populated its registry before the model is installed or activated.
        // Use an ordinary registry and raw local properties, with no shared-localization decorator.
        var registry = RegistryFactory.createRegistry(new RegistryStrategy(null, null) {
            @NotNull
            @Override
            public String translate(@NotNull String key, @Nullable ResourceBundle resources) {
                return Platform.getResourceString(sql, key, resources);
            }
        }, token, token);
        try {
            assertTrue(registry.addContribution(
                new ByteArrayInputStream("<plugin><extension-point id=\"confirmations\" name=\"Confirmations\"/></plugin>"
                    .getBytes(StandardCharsets.UTF_8)),
                ContributorFactorySimple.createContributor("org.jkiss.dbeaver"), false, "plugin.xml", null, token
            ));
            try (
                var xml = sql.getEntry("plugin.xml").openStream();
                var properties = new InputStreamReader(
                    sql.getEntry("OSGI-INF/l10n/bundle.properties").openStream(), StandardCharsets.UTF_8
                )
            ) {
                assertTrue(registry.addContribution(
                    xml, ContributorFactorySimple.createContributor(sql.getSymbolicName()),
                    false, "plugin.xml", new PropertyResourceBundle(properties), token
                ));
            }
            var confirmations = registry.getConfigurationElementsFor("org.jkiss.dbeaver.confirmations");
            assertEquals(5, confirmations.length);
            for (var confirmation : confirmations) {
                assertEquals("default", confirmation.getAttribute("toggleMessage"), confirmation.getAttribute("id"));
            }
            // The dialog can read the canonical model label at display time without cross-bundle translation.
            try (var properties = new InputStreamReader(
                model.getEntry("OSGI-INF/l10n/bundle_ru.properties").openStream(), StandardCharsets.UTF_8
            )) {
                assertEquals("Больше не спрашивать", new PropertyResourceBundle(properties).getString("confirm.dontAskAgain"));
            }
        } finally {
            registry.stop(token);
        }
    }

    @Test
    void startupServiceTranslatesActualPluginXmlBeforeRegistryLoads() {
        Bundle bundle = FrameworkUtil.getBundle(LocalizationIntegrationTest.class);
        Assumptions.assumeTrue(bundle != null, "Requires the OSGi test runtime");
        BundleContext context = bundle.getBundleContext();
        ServiceReference<BundleLocalization> reference = context.getServiceReference(BundleLocalization.class);
        assertNotNull(reference);
        // Equinox's original service has maximum ranking; a ranked decorator alone cannot pass this assertion.
        assertEquals("org.jkiss.dbeaver.model", reference.getBundle().getSymbolicName());
        BundleContext modelContext = FrameworkUtil.getBundle(ModelActivator.class).getBundleContext();
        assertEquals(reference, modelContext.getServiceReference(BundleLocalization.class));
        BundleLocalization localization = context.getService(reference);
        try {
            assertInstanceOf(SharedBundleLocalization.class, localization);
            assertEquals("Date", localization.getLocalization(bundle, "en").getString(
                "org.jkiss.dbeaver.model/DateFormatter.date.label"
            ));
            assertEquals("Редактор данных", localization.getLocalization(bundle, "ru").getString(
                "org.jkiss.dbeaver.model/propertyGroup.dataEditor.label"
            ));

            var registry = RegistryFactory.getRegistry();
            assertNotNull(registry);
            String extensionPoint = "org.jkiss.dbeaver.model.test.sharedLocalization";
            assertEquals("Date", registry.getExtensionPoint(extensionPoint).getLabel());
            var label = registry.getConfigurationElementsFor(extensionPoint)[0];
            assertEquals("Date", label.getAttribute("value"));
            assertEquals("Data Editor", label.getAttribute("dataEditor"));
            assertEquals("Do not ask me again", label.getAttribute("dontAskAgain"));
            assertEquals("Fallback text", label.getAttribute("fallback"));
            assertEquals("%org.jkiss.dbeaver.model/nonexistent.localization.test.key", label.getAttribute("missing"));
            assertEquals("%org.jkiss.dbeaver.model/DateFormatter.date.label", label.getAttribute("escaped"));
        } finally {
            context.ungetService(reference);
        }
    }
}
