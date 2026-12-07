/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2026 DBeaver Corp and others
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

import org.eclipse.core.runtime.Platform;
import org.jkiss.dbeaver.data.office.export.DataExporterXLSX;
import org.jkiss.dbeaver.tools.transfer.DTConstants;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferRegistry;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.osgi.framework.FrameworkUtil;

class DataExporterXLSXRegistrationTest extends DBeaverUnitTest {
    @Test
    void registersXlsxExporterInDataTransferBundle() {
        var processor = DataTransferRegistry.getInstance().getProcessor("stream_consumer:stream.xlsx");
        Assertions.assertNotNull(processor);
        Assertions.assertInstanceOf(DataExporterXLSX.class, processor.getInstance());
        Assertions.assertTrue(processor.isBinaryFormat());
        Assertions.assertEquals("xlsx", processor.getAppFileExtension());
        Assertions.assertEquals("Excel", processor.getAppName());
        Assertions.assertNotNull(processor.getProperty("sheetNamePattern"));
        Assertions.assertNotNull(processor.getProperty("appendStrategy"));
    }

    @Test
    void packagesXlsxIconAndTranslationsWithDataTransfer() {
        var bundle = FrameworkUtil.getBundle(DataExporterXLSX.class);
        Assertions.assertNotNull(bundle);
        Assertions.assertEquals(DTConstants.PLUGIN_ID, bundle.getSymbolicName());
        Assertions.assertNotNull(bundle.getEntry("icons/formats/excel.svg"));
        Assertions.assertTrue(Platform.getResourceBundle(bundle).containsKey("dataTransfer.processor.xlsx.description"));
    }
}
