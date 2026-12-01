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
package org.jkiss.dbeaver.tools.transfer;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferConsumer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.file.Path;
import java.util.List;

class DataTransferSettingsTest {

    @Test
    void collectsActualOutputFilesFromAllStreamConsumers() {
        StreamTransferConsumer first = new StreamTransferConsumer();
        Path firstFile = Path.of("exports", "renamed-export.csv.zip");
        Path secondFile = Path.of("exports", "export-2.csv.zip");
        first.getOutputFiles().addAll(List.of(firstFile, secondFile));
        StreamTransferConsumer second = new StreamTransferConsumer();
        Path thirdFile = Path.of("fallback", "export.csv");
        second.getOutputFiles().add(thirdFile);

        DataTransferSettings settings = settingsWithPipes(List.of(
            new DataTransferPipe(null, first),
            new DataTransferPipe(null, second)
        ));

        Assertions.assertEquals(List.of(firstFile, secondFile, thirdFile), settings.getOutputFiles());
    }

    @Test
    void returnsNoFilesForStreamWithoutFileOutput() {
        DataTransferSettings settings = settingsWithPipes(List.of(new DataTransferPipe(null, new StreamTransferConsumer())));

        Assertions.assertTrue(settings.getOutputFiles().isEmpty());
    }

    @Test
    void ignoresDatabaseAndMissingConsumers() {
        DataTransferSettings settings = settingsWithPipes(List.of(
            new DataTransferPipe(null, new DatabaseTransferConsumer()),
            new DataTransferPipe(null, null)
        ));

        Assertions.assertTrue(settings.getOutputFiles().isEmpty());
    }

    @Test
    void returnsNoFilesWithoutPipes() {
        Assertions.assertTrue(settingsWithPipes(List.of()).getOutputFiles().isEmpty());
    }

    @NotNull
    private DataTransferSettings settingsWithPipes(@NotNull List<DataTransferPipe> pipes) {
        DataTransferSettings settings = Mockito.mock(DataTransferSettings.class);
        Mockito.when(settings.getDataPipes()).thenReturn(pipes);
        Mockito.when(settings.getOutputFiles()).thenCallRealMethod();
        return settings;
    }
}
