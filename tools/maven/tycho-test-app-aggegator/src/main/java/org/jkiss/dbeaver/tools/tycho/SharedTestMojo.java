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

import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.cli.CommandLineUtils;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.eclipse.aether.SessionData;
import org.eclipse.sisu.equinox.launching.BundleReference;
import org.eclipse.sisu.equinox.launching.BundleStartLevel;
import org.eclipse.sisu.equinox.launching.DefaultEquinoxInstallationDescription;
import org.eclipse.tycho.ArtifactKey;
import org.eclipse.tycho.ArtifactType;
import org.eclipse.tycho.TargetEnvironment;
import org.eclipse.tycho.core.TychoProjectManager;
import org.eclipse.tycho.core.osgitools.DefaultReactorProject;
import org.jkiss.code.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

/**
 * The first contributor starts Equinox. The last supplies the complete set of fragments
 * before their hosts resolve and waits for the test result. Other Maven workers stay free.
 */
@Mojo(name = "test", defaultPhase = LifecyclePhase.INTEGRATION_TEST, threadSafe = true)
public class SharedTestMojo extends AbstractMojo {
    private static final String RUNNER = "org.jkiss.dbeaver.tycho.test";
    private static final Set<String> HARNESS = Set.of(
        "org.eclipse.tycho.surefire.osgibooter", "org.eclipse.tycho.surefire.junit6"
    );

    @Parameter(defaultValue = "${session}", readonly = true)
    private MavenSession session;
    @Parameter(defaultValue = "${project}", readonly = true)
    private MavenProject project;
    @Parameter(defaultValue = "${plugin}", readonly = true)
    private PluginDescriptor plugin;
    @Parameter(defaultValue = "${test.applicationId}", required = true)
    private String applicationId;
    @Parameter(property = "skipTests")
    private boolean skipTests;
    @Parameter(property = "maven.test.skip")
    private boolean skip;
    @Parameter(property = "test")
    private String test;
    @Parameter(property = "tycho.testTimeout", defaultValue = "900")
    private int timeout;
    @Component
    private TychoProjectManager projects;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip || skipTests || !isHeadlessTest(project)) {
            return;
        }
        if (test != null) {
            throw new MojoExecutionException("Remove -Paggregate-tests when selecting tests with -Dtest");
        }
        List<MavenProject> modules = session.getProjects().stream()
            .filter(p -> applicationId.equals(p.getProperties().getProperty("test.applicationId")))
            .filter(SharedTestMojo::isHeadlessTest)
            .sorted(Comparator.comparingInt(SharedTestMojo::applicationOrder))
            .toList();
        if (!modules.contains(project)) {
            throw new MojoExecutionException("Missing test.applicationId for " + project.getArtifactId());
        }
        try {
            writeProperties(project);
            var data = session.getRepositorySession().getData();
            var work = Path.of(project.getParent().getBuild().getDirectory(), applicationId);
            var process = application(data, modules, work);
            if (!register(data, applicationId, project.getId(), modules.size())) {
                return;
            }
            try {
                getLog().info("Running " + modules.size() + " bundles in " + applicationId);
                runTests(modules, work, process);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        } catch (MojoFailureException | MojoExecutionException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Interrupted while preparing " + applicationId, e);
        } catch (Exception e) {
            throw new MojoExecutionException("Cannot run " + applicationId, e);
        }
    }

    private static int applicationOrder(@NotNull MavenProject module) {
        return Integer.parseInt(module.getProperties().getProperty("test.applicationOrder", "0"));
    }

    private static boolean isHeadlessTest(@NotNull MavenProject module) {
        if (!"eclipse-test-plugin".equals(module.getPackaging())) {
            return false;
        }
        var harness = surefire(module).getChild("useUIHarness");
        return harness == null || !Boolean.parseBoolean(harness.getValue());
    }

    @NotNull
    private static Xpp3Dom surefire(@NotNull MavenProject module) {
        return (Xpp3Dom) module.getPlugin("org.eclipse.tycho:tycho-surefire-plugin").getConfiguration();
    }

    static boolean register(
        @NotNull SessionData data,
        @NotNull String applicationId,
        @NotNull String module,
        int total
    ) throws MojoExecutionException {
        synchronized (data) {
            String key = RUNNER + "." + applicationId;
            @SuppressWarnings("unchecked")
            var ready = (Set<String>) data.get(key);
            if (ready == null) {
                ready = new HashSet<>();
                data.set(key, ready);
            }
            if (!ready.add(module)) {
                throw new MojoExecutionException("Duplicate test module: " + module);
            }
            return ready.size() == total;
        }
    }

    @NotNull
    private Process application(
        @NotNull SessionData data,
        @NotNull List<MavenProject> modules,
        @NotNull Path work
    ) throws Exception {
        // Maven clones sessions for -T builds, but shares repository session data.
        String key = RUNNER + ".process." + applicationId;
        synchronized (data) {
            var process = (Process) data.get(key);
            if (process == null) {
                getLog().info("Starting " + applicationId + " for " + project.getArtifactId());
                process = startApplication(modules, work);
                data.set(key, process);
            }
            if (!process.isAlive()) {
                throw new MojoExecutionException(applicationId + " exited before receiving the test plan");
            }
            return process;
        }
    }

    @NotNull
    private DefaultEquinoxInstallationDescription createRuntime(
        @NotNull List<MavenProject> modules
    ) throws Exception {
        var runtime = new DefaultEquinoxInstallationDescription();
        var environment = TargetEnvironment.getRunningEnvironment();
        Set<String> ids = new HashSet<>();
        for (MavenProject module : modules) {
            var reactorProject = DefaultReactorProject.adapt(module);
            var dependencies = projects.getTychoProject(module).orElseThrow()
                .getDependencyArtifacts(reactorProject, environment);
            for (var artifact : dependencies.getArtifacts(ArtifactType.TYPE_ECLIPSE_PLUGIN)) {
                ArtifactKey key = artifact.getKey();
                if (!ids.add(key.getId())) {
                    continue;
                }
                var producer = artifact.getMavenProject();
                File file = producer == null
                    ? artifact.fetchArtifact().get()
                    : producer.getArtifact(artifact.getClassifier());
                if (file == null || !file.exists()) {
                    throw new MojoExecutionException("Missing runtime dependency " + key + " for " + module.getId());
                }
                runtime.addBundle(key.getId(), key.getVersion(), file);
            }
            if (ids.add(module.getArtifactId())) {
                addBundle(runtime, module.getArtifact().getFile());
            }
        }
        var target = projects.getTargetPlatform(project).orElseThrow();
        for (String id : List.of("org.eclipse.equinox.launcher", "org.eclipse.osgi", "org.eclipse.core.runtime")) {
            if (ids.add(id)) {
                ArtifactKey key = target.resolveArtifact(ArtifactType.TYPE_ECLIPSE_PLUGIN, id, null);
                runtime.addBundle(id, key.getVersion(), target.getArtifactLocation(key));
            }
        }
        for (Artifact artifact : plugin.getArtifacts()) {
            if (HARNESS.contains(artifact.getArtifactId())) {
                addBundle(runtime, artifact.getFile());
            }
        }
        addBundle(runtime, plugin.getPluginArtifact().getFile());
        return runtime;
    }

    @NotNull
    private static List<BundleStartLevel> startLevels(@NotNull MavenProject module) {
        var levels = new ArrayList<BundleStartLevel>();
        levels.add(new BundleStartLevel("org.eclipse.equinox.common", 2, true));
        levels.add(new BundleStartLevel("org.eclipse.core.runtime", 4, true));
        for (var bundle : surefire(module).getChild("bundleStartLevel").getChildren("bundle")) {
            levels.add(new BundleStartLevel(
                bundle.getChild("id").getValue(),
                Integer.parseInt(bundle.getChild("level").getValue()),
                Boolean.parseBoolean(bundle.getChild("autoStart").getValue())
            ));
        }
        return levels;
    }

    @NotNull
    private static Set<String> argumentLines(@NotNull List<MavenProject> modules, @NotNull String name) {
        Set<String> lines = new LinkedHashSet<>();
        for (var module : modules) {
            var line = surefire(module).getChild(name);
            if (line != null && line.getValue() != null) {
                lines.add(line.getValue());
            }
        }
        return lines;
    }

    @NotNull
    private Process startApplication(@NotNull List<MavenProject> modules, @NotNull Path work) throws Exception {
        var environment = TargetEnvironment.getRunningEnvironment();
        var target = projects.getTargetPlatform(project).orElseThrow();
        var framework = target.resolveArtifact(ArtifactType.TYPE_ECLIPSE_PLUGIN, "org.eclipse.osgi", null);
        var classpath = target.getArtifactLocation(framework) + File.pathSeparator + plugin.getPluginArtifact().getFile();
        var config = surefire(modules.getFirst());
        Files.createDirectories(work);
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-Dosgi.noShutdown=false", "-Dosgi.clean=true", "-Ddbeaver.test.work=" + work,
            "-Dosgi.os=" + environment.getOs(), "-Dosgi.ws=" + environment.getWs(), "-Dosgi.arch=" + environment.getArch()));
        for (String line : argumentLines(modules, "argLine")) {
            command.addAll(List.of(CommandLineUtils.translateCommandline(line)));
        }
        command.addAll(List.of("-cp", classpath, EquinoxTestLauncher.class.getName(),
            "-data", work.resolve("data").toString(),
            "-install", work.toString(),
            "-configuration", work.resolve("configuration").toString(),
            "-application", RUNNER + ".application",
            "-testApplication", config.getChild("application").getValue(),
            "-product", config.getChild("product").getValue(), "-consoleLog"));
        for (String line : argumentLines(modules, "appArgLine")) {
            command.addAll(List.of(CommandLineUtils.translateCommandline(line)));
        }
        // The child's stdin closes if Maven exits before all contributors arrive.
        return new ProcessBuilder(command).directory(work.getParent().toFile())
            .redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    }

    private void runTests(@NotNull List<MavenProject> modules, @NotNull Path work, @NotNull Process process) throws Exception {
        var plans = modules.stream().map(SharedTestMojo::propertiesFile).toList();
        validateTestClasses(plans);
        Files.write(work.resolve("modules.txt"), plans.stream().map(Path::toString).toList());
        var runtime = createRuntime(modules);
        // Vendor-specific object manager lookup can depend on extension registration order.
        Files.write(work.resolve("bundles.txt"), runtime.getBundles().stream()
            .sorted(Comparator.comparing(BundleReference::getId))
            // Match Tycho's file:C:/... locations. DriverLibraryBundle resolves the suffix as a native path.
            .map(bundle -> bundle.getId() + " file:" + bundle.getLocation().getAbsolutePath().replace(File.separatorChar, '/'))
            .toList());
        Files.write(work.resolve("start.txt"), startLevels(project).stream()
            .filter(BundleStartLevel::isAutoStart)
            .sorted(Comparator.comparingInt(BundleStartLevel::getLevel))
            .map(BundleStartLevel::getId).toList());
        Path timings = work.resolve("timings.txt");
        Files.deleteIfExists(timings);
        try (var input = process.getOutputStream()) {
            input.write(1);
        }
        if (timeout > 0 && !process.waitFor(timeout, TimeUnit.SECONDS)) {
            throw new MojoFailureException(applicationId + " exceeded the test timeout of " + timeout + " seconds");
        }
        int exitCode = process.waitFor();
        if (Files.isRegularFile(timings)) {
            getLog().info(Files.readString(timings));
        }
        if (exitCode != 0) {
            throw new MojoFailureException(applicationId + " tests failed. Check each test module's target/surefire-reports");
        }
    }

    static void validateTestClasses(@NotNull List<Path> plans) throws IOException {
        // A required bundle can shadow a local class with the same name, silently running the wrong tests.
        Map<String, String> owners = new HashMap<>();
        for (Path plan : plans) {
            var properties = new Properties();
            try (var input = Files.newInputStream(plan)) {
                properties.load(input);
            }
            String module = properties.getProperty("testpluginname");
            for (String key : properties.stringPropertyNames()) {
                if (key.startsWith("__provider.tc.")) {
                    String name = properties.getProperty(key);
                    String previous = owners.putIfAbsent(name, module);
                    if (previous != null) {
                        throw new IOException("Duplicate test class " + name + " in " + previous + " and " + module);
                    }
                }
            }
        }
    }

    private static void addBundle(
        @NotNull DefaultEquinoxInstallationDescription runtime,
        @NotNull File file
    ) throws IOException {
        try (JarFile jar = new JarFile(file)) {
            var manifest = jar.getManifest().getMainAttributes();
            String id = manifest.getValue("Bundle-SymbolicName").split(";")[0];
            runtime.addBundle(id, manifest.getValue("Bundle-Version"), file);
        }
    }

    @NotNull
    private static Path propertiesFile(@NotNull MavenProject module) {
        return Path.of(module.getBuild().getDirectory(), "surefire.properties");
    }

    @NotNull
    static Path writeProperties(@NotNull MavenProject module) throws IOException {
        Path classes = Path.of(module.getBuild().getOutputDirectory());
        Properties properties = new Properties();
        properties.setProperty("testpluginname", module.getArtifactId());
        properties.setProperty("testprovider", "org.apache.maven.surefire.junitplatform.JUnitPlatformProvider");
        // Match the **/*Test.java include used by both headless test parents.
        int index = 0;
        try (var files = Files.walk(classes)) {
            for (Path file : files.filter(p -> p.toString().endsWith("Test.class")).sorted().toList()) {
                String path = classes.relativize(file).toString();
                if (!path.contains("$")) {
                    String name = path.substring(0, path.length() - ".class".length()).replace(File.separatorChar, '.');
                    properties.setProperty("__provider.tc." + index++, name);
                }
            }
        }
        if (index == 0) {
            throw new IOException("No test classes in " + classes);
        }
        properties.setProperty("testclassesdirectory", classes.toString());
        Path work = Path.of(module.getBuild().getDirectory());
        properties.setProperty("reportsdirectory", Files.createDirectories(work.resolve("surefire-reports")).toString());
        properties.setProperty("runOrder", "filesystem");
        properties.setProperty("rerunFailingTestsCount", "0");
        properties.setProperty("skipAfterFailureCount", "0");
        Path path = propertiesFile(module);
        try (var output = Files.newOutputStream(path)) {
            properties.store(output, null);
        }
        return path;
    }
}
