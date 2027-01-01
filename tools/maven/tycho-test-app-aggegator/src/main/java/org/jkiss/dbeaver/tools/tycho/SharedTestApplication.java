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

import org.eclipse.equinox.app.IApplication;
import org.eclipse.equinox.app.IApplicationContext;
import org.eclipse.tycho.surefire.osgibooter.OsgiSurefireBooter;
import org.jkiss.code.NotNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Runs as a fragment of Tycho's booter. Each invocation gets its own Surefire provider,
 * test bundle class loader and reports, while the Equinox application stays alive.
 */
public class SharedTestApplication implements IApplication {
    private volatile boolean stopped;

    @Override
    @NotNull
    public Object start(@NotNull IApplicationContext context) throws Exception {
        Path work = Path.of(System.getProperty("dbeaver.test.work"));
        var plans = Files.readAllLines(work.resolve("modules.txt"));
        if (plans.isEmpty()) {
            throw new IllegalStateException("Empty test plan");
        }
        int result = 0;
        var timings = new LinkedHashMap<String, Long>();
        for (String file : plans) {
            if (stopped) {
                return 1;
            }
            var properties = new Properties();
            try (var input = Files.newInputStream(Path.of(file))) {
                properties.load(input);
            }
            String bundle = properties.getProperty("testpluginname");
            long start = System.nanoTime();
            int code = OsgiSurefireBooter.run(new String[0], properties);
            timings.put(bundle, System.nanoTime() - start);
            if (code != 0) {
                result = code;
            }
        }
        System.getLogger(SharedTestApplication.class.getName()).log(
            System.Logger.Level.INFO, timingSummary(work.getFileName().toString(), timings));
        return result;
    }

    @NotNull
    static String timingSummary(@NotNull String applicationId, @NotNull Map<String, Long> elapsedNanos) {
        return elapsedNanos.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
            .map(entry -> String.format(Locale.ROOT, "%9.3f s  %s", entry.getValue() / 1_000_000_000.0, entry.getKey()))
            .collect(Collectors.joining("\n", applicationId + " test bundle timings (including Surefire setup):\n", ""));
    }

    @Override
    public void stop() {
        stopped = true;
    }
}
