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

import org.eclipse.core.runtime.RegistryFactory;
import org.eclipse.osgi.service.localization.BundleLocalization;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceReference;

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
