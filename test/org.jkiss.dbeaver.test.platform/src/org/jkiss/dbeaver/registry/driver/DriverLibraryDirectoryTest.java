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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.connection.DBPDriverLibrary;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

class DriverLibraryDirectoryTest {
    @TempDir
    Path storage;

    @Test
    void expandsCustomDirectoryAndReplacesStaleDirectoryEntry() throws Exception {
        Path folder = Files.createDirectories(storage.resolve("drivers/waffle"));
        Path jar = Files.write(folder.resolve("waffle-jna.jar"), new byte[]{1, 2, 3});
        Path nested = Files.createDirectory(folder.resolve("lib"));
        final Path dependency = Files.write(nested.resolve("dependency.jar"), new byte[]{4, 5, 6});
        Files.writeString(folder.resolve("readme.txt"), "Not a library");
        DriverDescriptor driver = Mockito.mock(DriverDescriptor.class);
        DriverLibraryLocal library = new DriverLibraryLocal(driver, DBPDriverLibrary.FileType.jar, "drivers/waffle");
        DriverLoaderDescriptor loader = createLoader(driver, library);
        loader.addLibraryFile(library, new DriverFileInfo(
            library.getId(), null, library.getType(), Path.of(library.getPath()), library.getPath()
        ));

        Assertions.assertTrue(loader.resolveDriverFiles(storage));

        List<DriverFileInfo> files = loader.getResolvedFiles().get(library);
        Assertions.assertEquals(
            Set.of(storage.relativize(jar), storage.relativize(dependency)),
            files.stream().map(DriverFileInfo::getFile).collect(Collectors.toSet())
        );
        for (DriverFileInfo file : files) {
            Assertions.assertTrue(Files.isRegularFile(storage.resolve(file.getFile())));
            Assertions.assertEquals(DriverUtils.calculateFileCRC(storage.resolve(file.getFile())), file.getFileCRC());
            Assertions.assertEquals(file.getFile().getFileName().toString(), file.getId());
        }
        Mockito.verify(driver).setModified(true);
    }

    @Test
    void doesNotAdvertiseEmptyCustomDirectoryAsFile() throws Exception {
        Files.createDirectories(storage.resolve("drivers/waffle"));
        DriverDescriptor driver = Mockito.mock(DriverDescriptor.class);
        DriverLibraryLocal library = new DriverLibraryLocal(driver, DBPDriverLibrary.FileType.jar, "drivers/waffle");
        DriverLoaderDescriptor loader = createLoader(driver, library);
        loader.addLibraryFile(library, new DriverFileInfo(
            library.getId(), null, library.getType(), Path.of(library.getPath()), library.getPath()
        ));

        Assertions.assertFalse(loader.resolveDriverFiles(storage));
        Assertions.assertTrue(loader.getResolvedFiles().isEmpty());
    }

    @Test
    void preservesCustomFileResolution() throws Exception {
        Path folder = Files.createDirectories(storage.resolve("drivers/custom"));
        Path jar = Files.write(folder.resolve("driver.jar"), new byte[]{1, 2, 3});
        DriverDescriptor driver = Mockito.mock(DriverDescriptor.class);
        DriverLibraryLocal library = new DriverLibraryLocal(
            driver, DBPDriverLibrary.FileType.jar, storage.relativize(jar).toString()
        );
        DriverLoaderDescriptor loader = createLoader(driver, library);

        Assertions.assertTrue(loader.resolveDriverFiles(storage));

        List<DriverFileInfo> files = loader.getResolvedFiles().get(library);
        Assertions.assertEquals(1, files.size());
        Assertions.assertEquals(storage.relativize(jar), files.getFirst().getFile());
        Assertions.assertEquals(library.getId(), files.getFirst().getId());
    }

    @NotNull
    private static DriverLoaderDescriptor createLoader(
        @NotNull DriverDescriptor driver,
        @NotNull DriverLibraryLocal library
    ) {
        Mockito.doReturn(List.of(library)).when(driver).getDriverLibraries();
        return new TestDriverLoader(driver);
    }

    private static class TestDriverLoader extends DriverLoaderDescriptor {
        private TestDriverLoader(@NotNull DriverDescriptor driver) {
            super(DEFAULT_LOADER_ID, driver);
        }
    }
}
