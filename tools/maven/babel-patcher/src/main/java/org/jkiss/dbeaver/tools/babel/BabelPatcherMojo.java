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
package org.jkiss.dbeaver.tools.babel;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Adds the checked-out Eclipse translations to materialized desktop products.
 */
@Mojo(name = "patch", defaultPhase = LifecyclePhase.PREPARE_PACKAGE, threadSafe = true)
public class BabelPatcherMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project.basedir}", readonly = true, required = true)
    private File projectDirectory;

    @Parameter(property = "babel.productsDirectory", defaultValue = "${project.build.directory}/products", required = true)
    private File productsDirectory;

    @Nullable
    @Parameter(property = "babel.translationsDirectory")
    private File translationsDirectory;

    @Parameter(defaultValue = "${session.request.degreeOfConcurrency}", readonly = true, required = true)
    private int parallelism;

    @Override
    public void execute() throws MojoExecutionException {
        try {
            // The profile is inherited by bundles and p2 repositories as well as desktop products.
            try (Stream<Path> files = Files.list(projectDirectory.toPath())) {
                if (files.noneMatch(path -> path.getFileName().toString().endsWith(".product") && Files.isRegularFile(path))) {
                    getLog().debug("Skipping Babel patching: no desktop product in " + projectDirectory);
                    return;
                }
            }
            Path translations = findTranslationsDirectory();
            int workers = Math.max(1, parallelism);
            int patched = new BabelPatcher(getLog(), workers).patch(productsDirectory.toPath(), translations);
            getLog().info("Patched " + patched + " Eclipse bundles with translations from " + translations
                + " using up to " + workers + " workers");
        } catch (IOException e) {
            throw new MojoExecutionException("Cannot patch Eclipse Babel translations: " + e.getMessage(), e);
        }
    }

    @NotNull
    private Path findTranslationsDirectory() throws IOException {
        if (translationsDirectory != null) {
            return translationsDirectory.toPath();
        }
        // CE and EE builds have different aggregate roots, but share the same sibling repositories.
        for (Path directory = projectDirectory.toPath().toAbsolutePath(); directory != null; directory = directory.getParent()) {
            Path translations = directory.resolve("dbeaver-eclipse-babel/l10n");
            if (Files.isDirectory(translations)) {
                return translations;
            }
        }
        throw new IOException(
            "dbeaver-eclipse-babel/l10n was not found; check out the sibling repository "
                + "or set -Dbabel.translationsDirectory=/path/to/l10n"
        );
    }
}
