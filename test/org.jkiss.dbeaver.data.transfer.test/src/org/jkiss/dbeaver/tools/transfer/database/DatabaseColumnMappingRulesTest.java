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
package org.jkiss.dbeaver.tools.transfer.database;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.impl.preferences.SimplePreferenceStore;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSDataManipulator;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityAttribute;
import org.jkiss.dbeaver.tools.transfer.DataTransferSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DatabaseColumnMappingRulesTest {
    private final VoidProgressMonitor monitor = new VoidProgressMonitor();
    private final DatabaseConsumerSettings settings = new DatabaseConsumerSettings();
    private final DBSEntityAttribute objectId = column("objectid");
    private final DBSEntityAttribute fid = column("fid");

    @Test
    void defaultsAreCopiedForEachNewTransferAndSavedTasksKeepTheirSnapshot() {
        var preferences = new SimplePreferenceStore() {
            @Override
            public void save() {
            }
        };
        class TestConsumerSettings extends DatabaseConsumerSettings {
            @NotNull
            @Override
            DatabaseColumnRules readDefaultColumnRules() {
                return DatabaseColumnRules.readDefaults(preferences);
            }
        }
        var firstDefaults = new DatabaseColumnRules(true, Map.of("objectid", "fid", "shape", "geom"));
        firstDefaults.writeDefaults(preferences);
        var fresh = mock(DataTransferSettings.class);
        when(fresh.isNewDatabaseTransfer()).thenReturn(true);
        var context = mock(DBRRunnableContext.class);
        var first = new TestConsumerSettings();
        first.loadSettings(context, fresh, Map.of());
        var second = new TestConsumerSettings();
        second.loadSettings(context, fresh, Map.of());
        assertEquals(firstDefaults.renames(), first.getColumnRenames());
        assertTrue(second.isSkipMissingColumns());
        assertEquals(firstDefaults.renames(), second.getColumnRenames());

        Map<String, Object> snapshot = new LinkedHashMap<>();
        first.saveSettings(snapshot);
        DatabaseColumnRules.EMPTY.writeDefaults(preferences);
        second.loadSettings(context, fresh, Map.of());
        assertFalse(second.hasColumnRules());

        var existing = mock(DataTransferSettings.class);
        first.loadSettings(context, existing, snapshot);
        assertEquals(firstDefaults.renames(), first.getColumnRenames());
        firstDefaults.writeDefaults(preferences);
        second.loadSettings(context, existing, Map.of());
        assertFalse(second.hasColumnRules());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void explicitRenameWinsInEitherSourceOrder(boolean reversed) throws DBException {
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        var source = table(reversed ? List.of(fid, objectId) : List.of(objectId, fid));
        var targetColumn = column("fid");
        var mapping = new DatabaseMappingContainer(monitor, settings, source, table(List.of(targetColumn)));
        assertSame(targetColumn, mapping.getAttributeMapping(objectId).getTarget());
        assertEquals(DatabaseMappingType.skip, mapping.getAttributeMapping(fid).getMappingType());
    }

    @Test
    void rejectRenamesResolvingToTheSameColumnUnlessOverridden() throws DBException {
        settings.setColumnRules(false, Map.of("objectid", "FID", "fid", "fid"));
        var mapping = new DatabaseMappingContainer(monitor, settings, table(List.of(objectId, fid)), table(List.of(column("fid"))));
        assertThrows(DBException.class, () -> mapping.validateColumnRules(monitor));
        mapping.getAttributeMapping(objectId).setMappingType(DatabaseMappingType.skip);
        mapping.refreshColumnRules(monitor);
        mapping.validateColumnRules(monitor);
        assertEquals(DatabaseMappingType.existing, mapping.getAttributeMapping(fid).getMappingType());
    }

    @Test
    void missingRenamedTargetNeverFallsBackToOriginal() throws DBException {
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        var mapping = new DatabaseMappingContainer(monitor, settings, table(List.of(objectId)), table(List.of(objectId)));
        assertEquals(DatabaseMappingType.skip, mapping.getAttributeMapping(objectId).getMappingType());

        settings.setColumnRules(false, Map.of("objectid", "fid"));
        mapping.refreshColumnRules(monitor);
        assertEquals(DatabaseMappingType.create, mapping.getAttributeMapping(objectId).getMappingType());
        assertEquals("fid", mapping.getAttributeMapping(objectId).getTargetName());
    }

    @Test
    void createAndRecreateIncludeMissingColumns() throws DBException {
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        var source = table(List.of(objectId, column("shape")));
        var mapping = new DatabaseMappingContainer(settings, source);
        mapping.refreshMappingType(monitor, DatabaseMappingType.create, false, false);
        for (var attr : mapping.getAttributeMappings()) {
            assertEquals(DatabaseMappingType.create, attr.getMappingType());
        }
        assertEquals("fid", mapping.getAttributeMapping(objectId).getTargetName());
        mapping.setTarget(table(List.of(column("other"))));
        mapping.refreshMappingType(monitor, DatabaseMappingType.recreate, false, false);
        for (var attr : mapping.getAttributeMappings()) {
            assertEquals(DatabaseMappingType.create, attr.getMappingType());
        }
    }

    @Test
    void manualChoiceSurvivesReloadAndRuleChanges() throws DBException {
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        var source = table(List.of(objectId, fid));
        var destination = table(List.of(column("fid"), column("other")));
        var mapping = new DatabaseMappingContainer(monitor, settings, source, destination);
        var manual = mapping.getAttributeMapping(fid);
        manual.setMappingType(DatabaseMappingType.existing);
        manual.setTargetName("fid");
        mapping.refreshColumnRules(monitor);
        assertEquals(DatabaseMappingType.skip, mapping.getAttributeMapping(objectId).getMappingType());

        Map<String, Object> task = new LinkedHashMap<>();
        settings.saveSettings(task);
        var restoredSettings = new DatabaseConsumerSettings();
        restoredSettings.loadSettings(mock(DBRRunnableContext.class), mock(DataTransferSettings.class), task);
        assertEquals(settings.getColumnRenames(), restoredSettings.getColumnRenames());
        assertTrue(restoredSettings.isSkipMissingColumns());

        Map<String, Object> columns = new LinkedHashMap<>();
        mapping.saveSettings(columns);
        var restored = new DatabaseMappingContainer(monitor, restoredSettings, source, destination);
        restored.loadSettings(mock(DBRRunnableContext.class), columns);
        assertEquals(DatabaseMappingType.skip, restored.getAttributeMapping(objectId).getMappingType());
        restoredSettings.setColumnRules(false, Map.of("fid", "other", "objectid", "other2"));
        restored.refreshColumnRules(monitor);
        assertEquals("fid", restored.getAttributeMapping(fid).getTarget().getName());
        assertEquals("other2", restored.getAttributeMapping(objectId).getTargetName());
    }

    @Test
    void removingRulesRestoresSkippedColumns() throws DBException {
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        var mapping = new DatabaseMappingContainer(monitor, settings, table(List.of(fid, objectId)), table(List.of(fid)));
        settings.setColumnRules(false, Map.of());
        mapping.refreshColumnRules(monitor);
        assertEquals(DatabaseMappingType.existing, mapping.getAttributeMapping(fid).getMappingType());
        assertEquals("objectid", mapping.getAttributeMapping(objectId).getTargetName());
    }

    @Test
    void savedRulesUseCurrentTargetSchema() throws DBException {
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        var source = table(List.of(objectId));
        var original = new DatabaseMappingContainer(monitor, settings, source, table(List.of(objectId)));
        assertEquals(DatabaseMappingType.skip, original.getAttributeMapping(objectId).getMappingType());
        Map<String, Object> saved = new LinkedHashMap<>();
        original.saveSettings(saved);

        var current = new DatabaseMappingContainer(monitor, settings, source, table(List.of(fid)));
        current.loadSettings(mock(DBRRunnableContext.class), saved);
        assertSame(fid, current.getAttributeMapping(objectId).getTarget());
        var otherTable = new DatabaseMappingContainer(monitor, settings, table(List.of(fid)), table(List.of(fid)));
        assertSame(fid, otherTable.getAttributeMapping(fid).getTarget());
    }

    @Test
    void legacyManualRenameAndSkipSurviveAddingTaskRules() throws DBException {
        var source = table(List.of(objectId, fid));
        var mapping = new DatabaseMappingContainer(monitor, settings, source, table(List.of(fid, column("custom"))));
        mapping.loadSettings(mock(DBRRunnableContext.class), Map.of("mappingType", "existing", "attributes", Map.of(
            "objectid", Map.of("mappingType", "existing", "targetName", "custom"),
            "fid", Map.of("mappingType", "skip")
        )));
        settings.setColumnRules(true, Map.of("objectid", "fid"));
        mapping.refreshColumnRules(monitor);
        assertEquals("custom", mapping.getAttributeMapping(objectId).getTarget().getName());
        assertEquals(DatabaseMappingType.skip, mapping.getAttributeMapping(fid).getMappingType());
    }

    @NotNull
    private static DBSDataManipulator table(@NotNull List<DBSEntityAttribute> columns) throws DBException {
        var table = mock(DBSDataManipulator.class, withSettings().extraInterfaces(DBSEntity.class));
        doReturn(columns).when((DBSEntity) table).getAttributes(any());
        DBPDataSource dataSource = mock(DBPDataSource.class);
        when(dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
        when(table.getDataSource()).thenReturn(dataSource);
        when(table.getName()).thenReturn("table");
        return table;
    }

    @NotNull
    private static DBSEntityAttribute column(@NotNull String name) {
        var attr = mock(DBSEntityAttribute.class);
        when(attr.getName()).thenReturn(name);
        return attr;
    }
}
