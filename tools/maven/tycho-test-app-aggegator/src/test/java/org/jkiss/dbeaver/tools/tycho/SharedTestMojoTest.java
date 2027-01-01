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

import org.apache.maven.model.Build;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.eclipse.aether.DefaultSessionData;
import org.jkiss.code.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

class SharedTestMojoTest {
    @Test
    void showsSlowestTestBundlesFirst() {
        String summary = SharedTestApplication.timingSummary("dbeaver-ce", Map.of(
            "last.test", 391_000_000L,
            "slow.test", 65_125_000_000L
        ));
        Assertions.assertEquals(List.of(
            "dbeaver-ce test bundle timings (including Surefire setup):",
            "65.125 s  slow.test",
            "0.391 s  last.test"
        ), summary.lines().map(String::strip).toList());
    }

    @Test
    void testPlanUsesModuleOutputsAndTopLevelTestClasses(@TempDir @NotNull Path directory) throws Exception {
        var module = new MavenProject();
        module.setArtifactId("sample.test");
        var build = new Build();
        build.setDirectory(directory.toString());
        var classes = Files.createDirectories(directory.resolve("classes/org/example"));
        build.setOutputDirectory(directory.resolve("classes").toString());
        module.setBuild(build);
        Files.createFile(classes.resolve("Helper.class"));
        Files.createFile(classes.resolve("Outer$NestedTest.class"));
        Assertions.assertThrows(IOException.class, () -> SharedTestMojo.writeProperties(module));
        Files.createFile(classes.resolve("OuterTest.class"));
        var properties = new Properties();
        try (var input = Files.newInputStream(SharedTestMojo.writeProperties(module))) {
            properties.load(input);
        }
        Assertions.assertEquals("sample.test", properties.getProperty("testpluginname"));
        Assertions.assertEquals("org.example.OuterTest", properties.getProperty("__provider.tc.0"));
        Assertions.assertNull(properties.getProperty("__provider.tc.1"));
        Assertions.assertEquals(directory.resolve("surefire-reports").toString(), properties.getProperty("reportsdirectory"));
    }

    @Test
    void rejectsShadowedTestClasses(@TempDir @NotNull Path directory) throws Exception {
        var first = directory.resolve("first.properties");
        var second = directory.resolve("second.properties");
        Files.writeString(first, "testpluginname=platform\n__provider.tc.0=example.TransferTest");
        Files.writeString(second, "testpluginname=transfer\n__provider.tc.0=other.TransferTest");
        SharedTestMojo.validateTestClasses(List.of(first, second));
        Files.writeString(second, "testpluginname=transfer\n__provider.tc.0=example.TransferTest");
        var error = Assertions.assertThrows(IOException.class, () -> SharedTestMojo.validateTestClasses(List.of(first, second)));
        Assertions.assertTrue(error.getMessage().contains("example.TransferTest"));
    }

    @Test
    void applicationIdsAndMavenSessionsAreIndependent() throws Exception {
        var session = new DefaultSessionData();
        Assertions.assertFalse(SharedTestMojo.register(session, "ce", "a", 2));
        Assertions.assertTrue(SharedTestMojo.register(session, "ee", "a", 1));
        Assertions.assertThrows(MojoExecutionException.class, () -> SharedTestMojo.register(session, "ce", "a", 2));
        Assertions.assertTrue(SharedTestMojo.register(session, "ce", "b", 2));
        Assertions.assertFalse(SharedTestMojo.register(new DefaultSessionData(), "ce", "a", 2));
    }

    @Test
    void parallelContributorsLaunchOnlyOnce() throws Exception {
        var session = new DefaultSessionData();
        try (var workers = Executors.newFixedThreadPool(4)) {
            var results = IntStream.range(0, 35)
                .mapToObj(i -> workers.submit(() -> SharedTestMojo.register(session, "ce", "bundle" + i, 35)))
                .toList();
            int launches = 0;
            for (var result : results) {
                if (result.get()) {
                    launches++;
                }
            }
            Assertions.assertEquals(1, launches);
        }
    }
}
