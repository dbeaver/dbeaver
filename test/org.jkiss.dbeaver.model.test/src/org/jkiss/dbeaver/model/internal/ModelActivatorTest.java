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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleException;
import org.osgi.framework.Constants;
import org.osgi.framework.ServiceReference;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.service.FindHook;

import java.util.ArrayList;
import java.util.Dictionary;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.ResourceBundle;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ModelActivatorTest {
    @Test
    @SuppressWarnings("unchecked")
    void registersRankedDecoratorAndReleasesOriginalServiceOnStop() throws Exception {
        BundleContext context = mock(BundleContext.class);
        BundleLocalization delegate = mock(BundleLocalization.class);
        ServiceReference<BundleLocalization> reference = mock(ServiceReference.class);
        ServiceRegistration<BundleLocalization> registration = mock(ServiceRegistration.class);
        ServiceRegistration<FindHook> hookRegistration = mock(ServiceRegistration.class);
        when(context.getServiceReference(BundleLocalization.class)).thenReturn(reference);
        when(context.getService(reference)).thenReturn(delegate);
        when(context.registerService(eq(BundleLocalization.class), any(BundleLocalization.class), any(Dictionary.class)))
            .thenReturn(registration);
        when(context.registerService(eq(FindHook.class), any(FindHook.class), isNull())).thenReturn(hookRegistration);
        ModelActivator activator = new ModelActivator();
        activator.start(context);

        ArgumentCaptor<BundleLocalization> service = ArgumentCaptor.forClass(BundleLocalization.class);
        ArgumentCaptor<Dictionary<String, ?>> properties = ArgumentCaptor.forClass(Dictionary.class);
        verify(context).registerService(eq(BundleLocalization.class), service.capture(), properties.capture());
        SharedBundleLocalization localization = assertInstanceOf(SharedBundleLocalization.class, service.getValue());
        verify(context).addBundleListener(localization);
        assertTrue((Integer) properties.getValue().get(Constants.SERVICE_RANKING) > 0);

        ArgumentCaptor<FindHook> hook = ArgumentCaptor.forClass(FindHook.class);
        verify(context).registerService(eq(FindHook.class), hook.capture(), isNull());
        ServiceReference<BundleLocalization> otherReference = mock(ServiceReference.class);
        List<ServiceReference<?>> references = new ArrayList<>(List.of(reference, otherReference));
        hook.getValue().find(mock(BundleContext.class), BundleLocalization.class.getName(), null, false, references);
        assertEquals(List.of(otherReference), references);

        references = new ArrayList<>(List.of(reference, otherReference));
        hook.getValue().find(context, null, null, true, references);
        assertEquals(List.of(otherReference), references);

        Bundle source = mock(Bundle.class);
        ResourceBundle local = new ListResourceBundle() {
            @NotNull
            @Override
            protected Object[][] getContents() {
                return new Object[][] {{"settings", "Settings"}};
            }
        };
        when(delegate.getLocalization(source, null)).thenReturn(local);
        assertEquals("Settings", service.getValue().getLocalization(source, null).getString("settings"));

        activator.stop(context);
        activator.stop(context);
        verify(registration).unregister();
        verify(hookRegistration).unregister();
        verify(context).removeBundleListener(localization);
        verify(context).ungetService(reference);
    }

    @Test
    void reportsUnavailableDelegate() {
        BundleContext context = mock(BundleContext.class);
        ModelActivator activator = new ModelActivator();

        BundleException exception = assertThrows(BundleException.class, () -> activator.start(context));
        assertEquals(BundleException.ACTIVATOR_ERROR, exception.getType());
        activator.stop(context);
        verify(context, never()).registerService(eq(BundleLocalization.class), any(BundleLocalization.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void handlesDisappearingDelegate() {
        BundleContext context = mock(BundleContext.class);
        ServiceReference<BundleLocalization> reference = mock(ServiceReference.class);
        when(context.getServiceReference(BundleLocalization.class)).thenReturn(reference);

        assertThrows(BundleException.class, () -> new ModelActivator().start(context));
        verify(context, never()).registerService(eq(BundleLocalization.class), any(BundleLocalization.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void releasesDelegateIfRegistrationFails() {
        BundleContext context = mock(BundleContext.class);
        ServiceReference<BundleLocalization> reference = mock(ServiceReference.class);
        when(context.getServiceReference(BundleLocalization.class)).thenReturn(reference);
        when(context.getService(reference)).thenReturn(mock(BundleLocalization.class));
        when(context.registerService(eq(BundleLocalization.class), any(BundleLocalization.class), any(Dictionary.class)))
            .thenThrow(new IllegalStateException("Registration failed"));

        assertThrows(IllegalStateException.class, () -> new ModelActivator().start(context));
        verify(context).removeBundleListener(any(SharedBundleLocalization.class));
        verify(context).ungetService(reference);
    }

    @Test
    @SuppressWarnings("unchecked")
    void unregistersDecoratorIfHookRegistrationFails() {
        BundleContext context = mock(BundleContext.class);
        ServiceReference<BundleLocalization> reference = mock(ServiceReference.class);
        ServiceRegistration<BundleLocalization> registration = mock(ServiceRegistration.class);
        when(context.getServiceReference(BundleLocalization.class)).thenReturn(reference);
        when(context.getService(reference)).thenReturn(mock(BundleLocalization.class));
        when(context.registerService(eq(BundleLocalization.class), any(BundleLocalization.class), any(Dictionary.class)))
            .thenReturn(registration);
        when(context.registerService(eq(FindHook.class), any(FindHook.class), isNull()))
            .thenThrow(new IllegalStateException("Hook registration failed"));

        assertThrows(IllegalStateException.class, () -> new ModelActivator().start(context));
        verify(registration).unregister();
        verify(context).removeBundleListener(any(SharedBundleLocalization.class));
        verify(context).ungetService(reference);
    }
}
