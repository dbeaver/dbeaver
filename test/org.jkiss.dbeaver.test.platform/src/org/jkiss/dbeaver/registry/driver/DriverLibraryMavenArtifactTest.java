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
package org.jkiss.dbeaver.registry.driver;

import org.eclipse.core.runtime.IConfigurationElement;
import org.jkiss.dbeaver.registry.RegistryConstants;
import org.jkiss.dbeaver.registry.maven.MavenArtifact;
import org.jkiss.dbeaver.registry.maven.MavenArtifactVersion;
import org.jkiss.dbeaver.registry.maven.MavenRegistry;
import org.jkiss.dbeaver.registry.maven.MavenRepository;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.jkiss.utils.xml.XMLUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.StringReader;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

class DriverLibraryMavenArtifactTest extends DBeaverUnitTest {
    @Test
    void unresolvedVersionHasNoLocalFile() {
        TestDriverLibrary library = new TestDriverLibrary();
        MavenArtifactVersion version = Mockito.spy(MavenArtifactVersion.createInvalidVersion(
            Mockito.mock(MavenArtifact.class), "{26\\..*}"));
        library.setVersion(version);
        Mockito.doThrow(new InvalidPathException("cdata/box-jdbc-{26\\..*}.jar", "Illegal char <*>"))
            .when(version).getCacheFile();

        Assertions.assertTrue(library.isInvalidLibrary());
        Assertions.assertNull(library.getLocalFile());
    }

    @Test
    void resolvedVersionReturnsCacheFile() {
        TestDriverLibrary library = new TestDriverLibrary();
        MavenArtifactVersion version = Mockito.mock(MavenArtifactVersion.class);
        library.setVersion(version);
        Path cacheFile = Path.of("cdata", "box-jdbc-26.0.0.jar");
        Mockito.when(version.getCacheFile()).thenReturn(cacheFile);

        Assertions.assertFalse(library.isInvalidLibrary());
        Assertions.assertEquals(cacheFile, library.getLocalFile());
    }

    @Test
    void missingVersionHasNoLocalFile() {
        Assertions.assertNull(new TestDriverLibrary().getLocalFile());
    }

    @Test
    void savesSnapshotRepositoryWithScopes() throws Exception {
        var registry = MavenRegistry.getInstance();
        var repositories = registry.getRepositories();
        var originalRepositories = new ArrayList<>(repositories);
        var configuration = DBWorkbench.getPlatform().getConfigurationController();
        String configPath = MavenRegistry.MAVEN_REPOSITORIES_CONFIG;
        String originalConfiguration = configuration.loadConfigurationFile(configPath);

        var repository = new MavenRepository("scoped", "Scoped", "https://example.com/maven/", MavenRepository.RepositoryType.CUSTOM);
        repository.setIsSnapshot(true);
        repository.setScopes(List.of("qa.group", "qa.other"));
        try {
            repositories.clear();
            repositories.add(repository);
            registry.saveConfiguration();

            String saved = configuration.loadConfigurationFile(configPath);
            Assertions.assertNotNull(saved);
            var document = XMLUtils.parseDocument(new StringReader(saved));
            var element = XMLUtils.getChildElementList(document.getDocumentElement(), "repository").getFirst();
            Assertions.assertEquals("true", element.getAttribute(RegistryConstants.ATTR_SNAPSHOT));
            Assertions.assertEquals(List.of("qa.group", "qa.other"),
                XMLUtils.getChildElementList(element, "scope").stream().map(scope -> scope.getAttribute("group")).toList());
        } finally {
            repositories.clear();
            repositories.addAll(originalRepositories);
            configuration.saveConfigurationFile(configPath, Objects.requireNonNullElse(originalConfiguration, ""));
        }
    }

    private static class TestDriverLibrary extends DriverLibraryMavenArtifact {
        private TestDriverLibrary() {
            super(null, createConfiguration());
        }

        private void setVersion(MavenArtifactVersion version) {
            localVersion = version;
        }

        private static IConfigurationElement createConfiguration() {
            IConfigurationElement config = Mockito.mock(IConfigurationElement.class);
            Mockito.when(config.getAttribute(RegistryConstants.ATTR_TYPE)).thenReturn("jar");
            Mockito.when(config.getAttribute(RegistryConstants.ATTR_PATH)).thenReturn("maven:/cdata:box-jdbc:{26\\..*}");
            return config;
        }
    }
}
