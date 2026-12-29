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
package com.dbeaver.jre;

import com.google.gson.JsonParseException;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutionException;

/** Assembles desktop runtime archives for selected targets when customJre.build is enabled. */
@Mojo(name = "build", threadSafe = true)
public class BuildMojo extends AbstractMojo {
    @Parameter(property = "customJre.build", defaultValue = "false")
    private boolean build;

    @Parameter(property = "customJre.javaVersion")
    @Nullable
    private Integer javaVersion;

    @Parameter(property = "customJre.os")
    @Nullable
    private String os;

    @Parameter(property = "customJre.arch")
    @Nullable
    private String arch;

    @Parameter(property = "customJre.downloads", defaultValue = "2")
    private int downloads;

    @Parameter(property = "customJre.cpu")
    private int cpu = Runtime.getRuntime().availableProcessors();

    @Parameter(property = "customJre.io", defaultValue = "2")
    private int io;

    @Parameter(property = "customJre.links", defaultValue = "2")
    private int links;

    @Parameter(defaultValue = "${project.build.directory}", readonly = true)
    @NotNull
    private File directory;

    @Parameter(property = "customJre.outputDirectory", defaultValue = "${project.build.directory}/jre")
    @NotNull
    private File outputDirectory;

    @Override
    public void execute() throws MojoExecutionException {
        if (!build) {
            getLog().info("Skipping runtime generation (enable with -DcustomJre.build=true)");
            return;
        }
        try {
            var plan = Catalog.load().plan(javaVersion, os, arch);
            var limits = new RuntimeBuilder.Limits(downloads, cpu, io, links);
            new RuntimeBuilder(directory.toPath(), outputDirectory.toPath(), limits, getLog()).build(plan);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("Runtime build interrupted", e);
        } catch (ExecutionException e) {
            throw new MojoExecutionException("Runtime build failed: " + e.getCause().getMessage(), e.getCause());
        } catch (IOException | IllegalArgumentException | JsonParseException e) {
            throw new MojoExecutionException("Runtime build failed: " + e.getMessage(), e);
        }
    }
}
