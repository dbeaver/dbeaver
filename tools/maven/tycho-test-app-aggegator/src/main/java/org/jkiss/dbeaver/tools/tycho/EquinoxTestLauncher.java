/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.tools.tycho;

import org.eclipse.core.runtime.adaptor.EclipseStarter;
import org.jkiss.code.NotNull;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.wiring.FrameworkWiring;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Start the framework while the reactor is still packaging fragments. Defer host resolution
 * and registry startup until the complete application is installed in its configured order.
 */
public final class EquinoxTestLauncher {
    public static void main(@NotNull String[] args) throws Exception {
        int result;
        // Like the Equinox launcher, use a loader that can attach framework extensions
        // (e.g. org.eclipse.equinox.spi) after the framework has started.
        try (var loader = new FrameworkLoader()) {
            var launcher = loader.loadClass(EquinoxTestLauncher.class.getName());
            result = (Integer) launcher.getMethod("run", String[].class).invoke(null, (Object) args);
        }
        System.exit(result);
    }

    public static final class FrameworkLoader extends URLClassLoader {
        FrameworkLoader() {
            super(new URL[] {
                EclipseStarter.class.getProtectionDomain().getCodeSource().getLocation(),
                EquinoxTestLauncher.class.getProtectionDomain().getCodeSource().getLocation()
            }, ClassLoader.getPlatformClassLoader());
        }

        @Override
        public void addURL(@NotNull URL url) {
            super.addURL(url);
        }
    }

    public static int run(@NotNull String[] args) throws Exception {
        EclipseStarter.setInitialProperties(Map.of(EclipseStarter.PROP_BUNDLES, ""));
        try {
            var context = EclipseStarter.startup(args, null);
            // Maven closes the pipe without sending a plan if the build is abandoned.
            if (System.in.read() == 1) {
                installBundles(context, Path.of(System.getProperty("dbeaver.test.work")));
                return (Integer) EclipseStarter.run(null);
            }
            return 1;
        } finally {
            EclipseStarter.shutdown();
        }
    }

    private static void installBundles(@NotNull BundleContext context, @NotNull Path work) throws Exception {
        var bundles = new HashMap<String, Bundle>();
        for (String line : Files.readAllLines(work.resolve("bundles.txt"))) {
            int space = line.indexOf(' ');
            String id = line.substring(0, space);
            if (!id.equals(context.getBundle(0).getSymbolicName())) {
                bundles.put(id, context.installBundle("reference:" + line.substring(space + 1)));
            }
        }
        var wiring = context.getBundle(0).adapt(FrameworkWiring.class);
        if (!wiring.resolveBundles(bundles.values())) {
            throw new IllegalStateException("Unresolved test dependencies: " + bundles.values().stream()
                .filter(b -> b.getState() == Bundle.INSTALLED).map(Bundle::getSymbolicName).toList());
        }
        for (String id : Files.readAllLines(work.resolve("start.txt"))) {
            bundles.get(id).start(Bundle.START_TRANSIENT);
        }
    }
}
