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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDataSource;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseConsumerSettings;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseMappingAttribute;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseMappingContainer;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseMappingType;
import org.jkiss.dbeaver.tools.transfer.stream.IStreamDataImporterSite;
import org.jkiss.dbeaver.tools.transfer.stream.StreamDataImporterColumnInfo;
import org.jkiss.dbeaver.tools.transfer.stream.StreamEntityMapping;
import org.jkiss.dbeaver.tools.transfer.stream.StreamProducerSettings;
import org.jkiss.dbeaver.tools.transfer.stream.importer.DataImporterCSV;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CSVImporterTest  extends DBeaverUnitTest {

    private static final Path DUMMY_FILE = Path.of("dummy");
    private final DataImporterCSV importer = new DataImporterCSV();
    private final StreamProducerSettings settings = new StreamProducerSettings();
    private StreamEntityMapping mapping;
    private final Map<String, Object> properties = new HashMap<>();

    @Mock
    private IStreamDataImporterSite site;

    @BeforeEach
    public void init() throws DBException {
        mapping = new StreamEntityMapping(DUMMY_FILE);
        importer.init(site);
        Mockito.when(site.getSettings()).thenReturn(settings);
        Mockito.when(site.getSourceObject()).thenReturn(mapping);
        Mockito.when(site.getProcessorProperties()).thenReturn(properties);
    }

    @Test
    public void generateColumnNames() throws DBException, IOException {
        List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo("a,b,c,d", false);
        Assertions.assertEquals(4, columnsInfo.size());
        Assertions.assertEquals("Column1", columnsInfo.get(0).getName());
        Assertions.assertEquals("Column2", columnsInfo.get(1).getName());
        Assertions.assertEquals("Column3", columnsInfo.get(2).getName());
        Assertions.assertEquals("Column4", columnsInfo.get(3).getName());
    }

    @Test
    public void readColumnNames() throws DBException, IOException {
        List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo("a,b,c,d", true);
        Assertions.assertEquals(4, columnsInfo.size());
        Assertions.assertEquals("a", columnsInfo.get(0).getName());
        Assertions.assertEquals("b", columnsInfo.get(1).getName());
        Assertions.assertEquals("c", columnsInfo.get(2).getName());
        Assertions.assertEquals("d", columnsInfo.get(3).getName());
    }

    @Test
    public void guessColumnTypes() throws DBException, IOException {
        List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo("1,2.0,abc,false", false);
        Assertions.assertEquals(4, columnsInfo.size());
        Assertions.assertEquals(DBPDataKind.NUMERIC, columnsInfo.get(0).getDataKind());
        Assertions.assertEquals("INTEGER", columnsInfo.get(0).getTypeName());
        Assertions.assertEquals(DBPDataKind.NUMERIC, columnsInfo.get(1).getDataKind());
        Assertions.assertEquals("REAL", columnsInfo.get(1).getTypeName());
        Assertions.assertEquals(DBPDataKind.STRING, columnsInfo.get(2).getDataKind());
        Assertions.assertEquals(DBPDataKind.BOOLEAN, columnsInfo.get(3).getDataKind());
    }
  
    @Test
    public void guessColumnTypesWithLongData() throws DBException, IOException {
    	List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo("2147483648,-9223372036854775808,1", false);
    	Assertions.assertEquals(3,  columnsInfo.size());
    	Assertions.assertEquals(DBPDataKind.NUMERIC, columnsInfo.get(0).getDataKind());
    	Assertions.assertEquals("BIGINT", columnsInfo.get(0).getTypeName());
    	Assertions.assertEquals(DBPDataKind.NUMERIC, columnsInfo.get(1).getDataKind());
    	Assertions.assertEquals("BIGINT", columnsInfo.get(1).getTypeName());
        Assertions.assertEquals(DBPDataKind.NUMERIC, columnsInfo.get(2).getDataKind());
        Assertions.assertEquals("INTEGER", columnsInfo.get(2).getTypeName());
    }
    
    @Test
    public void returnsEmptyListWithEmptyFile() throws DBException, IOException {
    	List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo("", false);
    	Assertions.assertEquals(0,  columnsInfo.size());
    }
    

    @Test
    public void mapSampledStringsToPostgreSQLText() throws DBException, IOException {
        properties.put("columnTypeSamplesCount", 1);
        properties.put("columnTypeMinimalLength", 50);
        List<DatabaseMappingAttribute> columns = mapColumns(
            "short,текст,1,true\n" + "x".repeat(100) + ",value,2,false"
        );
        PostgreDataSource postgres = new PostgreDataSource(configureTestContainer("postgres-jdbc"), "PG Test", "postgres");

        Assertions.assertEquals(50, mapping.getStreamColumns().getFirst().getMaxLength());
        Assertions.assertEquals("text", columns.getFirst().getTargetType(postgres, true));
        Assertions.assertEquals("text", columns.get(1).getTargetType(postgres, false));
        Assertions.assertEquals("text", columns.get(1).getTargetType(postgres, true));
        Assertions.assertEquals("INTEGER", columns.get(2).getTargetType(postgres, true));
        Assertions.assertEquals("BOOLEAN", columns.get(3).getTargetType(postgres, true));

        columns.getFirst().setTargetType("varchar(200)");
        Assertions.assertEquals("varchar(200)", columns.getFirst().getTargetType(postgres, true));
    }

    @Test
    public void mapLongStringsToPostgreSQLText() throws DBException, IOException {
        DatabaseMappingAttribute column = mapColumns("x".repeat(DTConstants.DEFAULT_MAX_TYPE_LENGTH + 1)).getFirst();
        PostgreDataSource postgres = new PostgreDataSource(configureTestContainer("postgres-jdbc"), "PG Test", "postgres");

        Assertions.assertEquals("text", column.getTargetType(postgres, true));
    }

    @Test
    public void retainSampledLengthForOtherServersAndExistingMappings() throws DBException, IOException {
        properties.put("columnTypeMinimalLength", 50);
        DatabaseMappingAttribute column = mapColumns("short").getFirst();
        PostgreDataSource cockroach = new PostgreDataSource(configureTestContainer("postgres-cockroach-jdbc"), "Test", "defaultdb");
        Assertions.assertEquals("VARCHAR(50)", column.getTargetType(cockroach, true));

        column.setMappingType(DatabaseMappingType.existing);
        PostgreDataSource postgres = new PostgreDataSource(configureTestContainer("postgres-jdbc"), "PG Test", "postgres");
        Assertions.assertEquals("VARCHAR(50)", column.getTargetType(postgres, true));
    }

    @NotNull
    private List<DatabaseMappingAttribute> mapColumns(@NotNull String data) throws DBException, IOException {
        mapping.getStreamColumns().addAll(readColumnsInfo(data, false));
        DatabaseMappingContainer container = new DatabaseMappingContainer(new DatabaseConsumerSettings(), mapping);
        return List.copyOf(container.getAttributeMappings(monitor));
    }

    @Test
    public void guessColumnTypesOverSamples() throws DBException, IOException {
        List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo("1\n\n2\n3\ntest", false);
        Assertions.assertEquals(1, columnsInfo.size());
        Assertions.assertEquals(DBPDataKind.STRING, columnsInfo.get(0).getDataKind());
    }

    @Test
    public void guessColumnTypesDefault() throws DBException, IOException {
        List<StreamDataImporterColumnInfo> columnsInfo = readColumnsInfo(",", false);
        Assertions.assertEquals(2, columnsInfo.size());
        Assertions.assertEquals(DBPDataKind.STRING, columnsInfo.get(0).getDataKind());
        Assertions.assertEquals(DBPDataKind.STRING, columnsInfo.get(1).getDataKind());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void trimWhitespacesInRowWithMissingTrailingColumn() throws DBException, IOException {
        String data = "ID,TEXT_VALUE\n14\n";
        properties.put("trimWhitespaces", true);
        mapping.getStreamColumns().addAll(readColumnsInfo(data, true));

        List<Object[]> rows = new ArrayList<>();
        IDataTransferConsumer<?, ?> consumer = Mockito.mock(IDataTransferConsumer.class);
        Mockito.doAnswer(invocation -> {
            DBCResultSet resultSet = invocation.getArgument(1);
            rows.add(new Object[] {resultSet.getAttributeValue(0), resultSet.getAttributeValue(1)});
            return null;
        }).when(consumer).fetchRow(Mockito.any(), Mockito.any());

        try (ByteArrayInputStream input = new ByteArrayInputStream(data.getBytes())) {
            importer.runImport(new VoidProgressMonitor(), mapping.getDataSource(), input, consumer);
        }

        Assertions.assertEquals(1, rows.size());
        Assertions.assertEquals("14", rows.getFirst()[0]);
        Assertions.assertNull(rows.getFirst()[1]);
    }

    @Test
    public void customEscapePreservesLiteralBackslashBeforeQuote() throws DBException, IOException {
        String data = """
            "id","text_value"
            4,"value\\""test"
            5,"one and two"
            """;
        properties.put("delimiter", ",");
        properties.put("quoteChar", "\"");
        properties.put("escapeChar", "~");
        mapping.getStreamColumns().addAll(readColumnsInfo(data, true));

        List<Object[]> rows = new ArrayList<>();
        IDataTransferConsumer<?, ?> consumer = Mockito.mock(IDataTransferConsumer.class);
        Mockito.doAnswer(invocation -> {
            DBCResultSet resultSet = invocation.getArgument(1);
            rows.add(new Object[] {resultSet.getAttributeValue(0), resultSet.getAttributeValue(1)});
            return null;
        }).when(consumer).fetchRow(Mockito.any(), Mockito.any());

        try (ByteArrayInputStream input = new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8))) {
            importer.runImport(new VoidProgressMonitor(), mapping.getDataSource(), input, consumer);
        }

        Assertions.assertEquals(2, rows.size());
        Assertions.assertArrayEquals(new Object[] {"4", "value\\\"test"}, rows.get(0));
        Assertions.assertArrayEquals(new Object[] {"5", "one and two"}, rows.get(1));
    }

    @NotNull
    private List<StreamDataImporterColumnInfo> readColumnsInfo(
        @NotNull String data,
        boolean isHeaderPresent
    ) throws DBException, IOException {
        properties.put("header", isHeaderPresent ? DataImporterCSV.HeaderPosition.top : DataImporterCSV.HeaderPosition.none);
        try (ByteArrayInputStream is = new ByteArrayInputStream(data.getBytes())) {
            return importer.readColumnsInfo(mapping, is);
        }
    }
}
