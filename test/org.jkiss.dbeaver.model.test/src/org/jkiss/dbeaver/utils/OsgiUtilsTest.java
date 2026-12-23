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

import org.jkiss.code.NotNull;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Version;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OsgiUtilsTest {
    @Test
    void findsHighestResolvedVersionWithoutActivatingIt() throws Exception {
        BundleContext context = mock(BundleContext.class);
        Bundle older = bundle("shared.bundle", "1.0.0", 1, Bundle.ACTIVE);
        Bundle newer = bundle("shared.bundle", "2.0.0", 2, Bundle.RESOLVED);
        Bundle installed = bundle("shared.bundle", "3.0.0", 3, Bundle.INSTALLED);
        Bundle uninstalled = bundle("shared.bundle", "4.0.0", 4, Bundle.UNINSTALLED);
        when(context.getBundles()).thenReturn(new Bundle[] {older, newer, installed, uninstalled});

        assertSame(newer, OsgiUtils.findBundle(context, "shared.bundle"));
        verify(newer, never()).start();
        verify(newer, never()).start(anyInt());
    }

    @Test
    void usesLowestBundleIdToBreakVersionTies() {
        BundleContext context = mock(BundleContext.class);
        Bundle first = bundle("shared.bundle", "1.0.0", 1, Bundle.RESOLVED);
        Bundle second = bundle("shared.bundle", "1.0.0", 2, Bundle.RESOLVED);
        when(context.getBundles()).thenReturn(new Bundle[] {second, first});

        assertSame(first, OsgiUtils.findBundle(context, "shared.bundle"));
    }

    @Test
    void returnsNullWhenNoResolvedBundleMatches() {
        BundleContext context = mock(BundleContext.class);
        Bundle unrelated = bundle("other.bundle", "1.0.0", 1, Bundle.RESOLVED);
        Bundle installed = bundle("shared.bundle", "1.0.0", 2, Bundle.INSTALLED);
        when(context.getBundles()).thenReturn(new Bundle[] {unrelated, installed});

        assertNull(OsgiUtils.findBundle(context, "shared.bundle"));
    }

    @Test
    void doesNotCacheFrameworkState() {
        BundleContext context = mock(BundleContext.class);
        Bundle bundle = bundle("shared.bundle", "1.0.0", 1, Bundle.RESOLVED);
        when(context.getBundles()).thenReturn(new Bundle[0], new Bundle[] {bundle});

        assertNull(OsgiUtils.findBundle(context, "shared.bundle"));
        assertSame(bundle, OsgiUtils.findBundle(context, "shared.bundle"));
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
}
