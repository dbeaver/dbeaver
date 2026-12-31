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
package org.jkiss.dbeaver.tools.transfer.stream.exporter;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.data.DBDDisplayFormat;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporter;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataExporterSite;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Map;
import java.util.stream.Stream;

class StreamExporterNumberFormatTest {

    @NotNull
    static Stream<IStreamDataExporter> exporters() {
        return Stream.of(new DataExporterTXT(), new DataExporterHTML(), new DataExporterXML());
    }

    @ParameterizedTest
    @MethodSource("exporters")
    void copyUsesNativeFormatOnlyForNumbers(@NotNull IStreamDataExporter exporter) throws DBException, IOException {
        String output = exportRow(exporter, Map.of(ModelPreferences.RESULT_NATIVE_NUMERIC_FORMAT, true));
        Assertions.assertTrue(output.contains("2024"), output);
        Assertions.assertFalse(output.contains("2,024"), output);
        Assertions.assertTrue(output.contains("label"), output);
    }

    @ParameterizedTest
    @MethodSource("exporters")
    void normalExportKeepsNumberFormatting(@NotNull IStreamDataExporter exporter) throws DBException, IOException {
        String output = exportRow(exporter, Map.of());
        Assertions.assertTrue(output.contains("2,024"), output);
    }

    @NotNull
    private static String exportRow(
        @NotNull IStreamDataExporter exporter,
        @NotNull Map<String, Object> properties
    ) throws DBException, IOException {
        StringWriter writer = new StringWriter();
        IStreamDataExporterSite site = ExporterTestsUtils.getIStreamDataExporterSiteMockForColumns(
            "data", new String[]{"year", "name"}, writer, "UTF-8"
        );
        Mockito.when(site.getProperties()).thenReturn(properties);
        Mockito.when(site.getExportFormat()).thenReturn(DBDDisplayFormat.UI);
        var year = site.getAttributes()[0];
        var name = site.getAttributes()[1];
        DBDValueHandler handler = Mockito.mock(DBDValueHandler.class);
        Mockito.when(year.getValueHandler()).thenReturn(handler);
        Mockito.when(name.getValueHandler()).thenReturn(handler);
        Mockito.when(handler.getValueDisplayString(year, 2024, DBDDisplayFormat.NATIVE)).thenReturn("2024");
        Mockito.when(handler.getValueDisplayString(year, 2024, DBDDisplayFormat.UI)).thenReturn("2,024");
        Mockito.when(handler.getValueDisplayString(name, "label", DBDDisplayFormat.UI)).thenReturn("label");

        DBCSession session = Mockito.mock(DBCSession.class);
        exporter.init(site);
        try {
            exporter.exportHeader(session);
            exporter.exportRow(session, Mockito.mock(DBCResultSet.class), new Object[]{2024, "label"});
            exporter.exportFooter(session.getProgressMonitor());
            return writer.toString();
        } finally {
            exporter.dispose();
        }
    }
}
