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
import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleException;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceReference;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.service.FindHook;

import java.util.Hashtable;

/**
 * Installs cross-bundle localization before the Eclipse extension registry starts.
 */
public final class ModelActivator implements BundleActivator {
    private static final int SERVICE_RANKING = 1000;

    private ServiceReference<BundleLocalization> delegateReference;
    private ServiceRegistration<BundleLocalization> registration;
    private ServiceRegistration<FindHook> hookRegistration;
    private SharedBundleLocalization localization;

    @Override
    public void start(@NotNull BundleContext context) throws BundleException {
        // Capture Equinox's service before registering ours, so delegation cannot resolve back to ourselves.
        ServiceReference<BundleLocalization> reference = context.getServiceReference(BundleLocalization.class);
        BundleLocalization delegate = reference == null ? null : context.getService(reference);
        if (delegate == null) {
            throw new BundleException("Equinox bundle localization service is unavailable", BundleException.ACTIVATOR_ERROR);
        }
        delegateReference = reference;
        try {
            localization = new SharedBundleLocalization(context, delegate);
            context.addBundleListener(localization);
            Hashtable<String, Object> properties = new Hashtable<>();
            properties.put(Constants.SERVICE_RANKING, SERVICE_RANKING);
            registration = context.registerService(
                BundleLocalization.class,
                localization,
                properties
            );
            // Equinox pins its service at Integer.MAX_VALUE. Ranking alone cannot replace it.
            // Hide only that original reference from lookups, including RuntimeUtils in this bundle.
            // The decorator already holds the original service, so delegation needs no further lookups.
            FindHook hook = (lookupContext, name, filter, allServices, references) -> references.remove(reference);
            hookRegistration = context.registerService(FindHook.class, hook, null);
        } catch (RuntimeException | Error e) {
            stop(context);
            throw e;
        }
    }

    @Override
    public void stop(@NotNull BundleContext context) {
        try {
            if (hookRegistration != null) {
                hookRegistration.unregister();
                hookRegistration = null;
            }
        } finally {
            try {
                if (registration != null) {
                    registration.unregister();
                    registration = null;
                }
            } finally {
                try {
                    if (localization != null) {
                        context.removeBundleListener(localization);
                        localization = null;
                    }
                } finally {
                    if (delegateReference != null) {
                        context.ungetService(delegateReference);
                        delegateReference = null;
                    }
                }
            }
        }
    }
}
