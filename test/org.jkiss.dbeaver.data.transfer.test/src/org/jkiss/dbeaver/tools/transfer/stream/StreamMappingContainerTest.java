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
package org.jkiss.dbeaver.tools.transfer.stream;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPAdaptable;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDResultSetModel;
import org.jkiss.dbeaver.model.exec.DBCAttributeMetaData;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.data.AttributeMetaDataProxy;
import org.jkiss.dbeaver.model.impl.local.LocalResultSetColumn;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.sql.data.SQLQueryDataContainer;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

class StreamMappingContainerTest extends DBeaverUnitTest {

    @Test
    void duplicateQueryLabelsKeepSeparateSelectionsThroughSettingsRoundTrip() throws DBException {
        DBSDataContainer source = Mockito.mock(DBSDataContainer.class, Mockito.withSettings().extraInterfaces(DBPAdaptable.class));
        DBPAdaptable adaptable = (DBPAdaptable) source;
        SQLQueryContainer query = Mockito.mock(SQLQueryContainer.class);
        Mockito.when(adaptable.getAdapter(SQLQueryContainer.class)).thenReturn(query);
        DBDResultSetModel model = Mockito.mock(DBDResultSetModel.class);
        Mockito.when(adaptable.getAdapter(DBDResultSetModel.class)).thenReturn(model);
        var first = new LocalResultSetColumn(null, 0, "duplicate_label", DBPDataKind.NUMERIC);
        var second = new LocalResultSetColumn(null, 1, "duplicate_label", DBPDataKind.NUMERIC);
        DBDAttributeBinding[] resultColumns = {binding(first), binding(second)};
        Mockito.when(model.getAttributes()).thenReturn(resultColumns);

        var monitor = new VoidProgressMonitor();
        var mapping = new StreamMappingContainer(source);
        mapping.loadAttributes(monitor);
        mapping.getLoadedAttributes().get(0).setMappingType(StreamMappingType.skip);
        mapping.getLoadedAttributes().get(1).setMappingType(StreamMappingType.export);

        Map<String, Object> settings = new LinkedHashMap<>();
        mapping.saveSettings(settings);
        var restored = new StreamMappingContainer(source);
        restored.loadSettings(monitor, settings);
        Assertions.assertTrue(restored.isComplete());
        Assertions.assertEquals(StreamMappingType.skip, restored.getAttribute(first).getMappingType());
        Assertions.assertEquals(StreamMappingType.export, restored.getAttribute(second).getMappingType());

        // When only the second column is visible its local ordinal is zero, but it is still the second query column.
        var renumbered = new AttributeMetaDataProxy(second) {
            @Override
            public int getOrdinalPosition() {
                return 0;
            }
        };
        Assertions.assertEquals(StreamMappingType.export, restored.getAttribute(binding(renumbered)).getMappingType());
        Mockito.verify(source, Mockito.never()).readData(
            Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyLong(), Mockito.anyLong(),
            Mockito.anyLong(), Mockito.anyInt());
    }

    @Test
    void savedSelectionRejectsReorderedOrResizedProjection() throws DBException {
        DBSDataContainer source = Mockito.mock(DBSDataContainer.class, Mockito.withSettings().extraInterfaces(DBPAdaptable.class));
        DBPAdaptable adaptable = (DBPAdaptable) source;
        SQLQueryContainer query = Mockito.mock(SQLQueryContainer.class);
        DBDResultSetModel model = Mockito.mock(DBDResultSetModel.class);
        Mockito.when(adaptable.getAdapter(SQLQueryContainer.class)).thenReturn(query);
        Mockito.when(adaptable.getAdapter(DBDResultSetModel.class)).thenReturn(model);
        var first = binding(new LocalResultSetColumn(null, 0, "col_a", DBPDataKind.NUMERIC));
        var second = binding(new LocalResultSetColumn(null, 1, "col_b", DBPDataKind.NUMERIC));
        Mockito.when(model.getAttributes()).thenReturn(new DBDAttributeBinding[]{first, second});
        var monitor = new VoidProgressMonitor();
        var mapping = new StreamMappingContainer(source);
        mapping.loadAttributes(monitor);
        mapping.getLoadedAttributes().get(0).setMappingType(StreamMappingType.skip);
        mapping.getLoadedAttributes().get(1).setMappingType(StreamMappingType.export);
        Map<String, Object> settings = new LinkedHashMap<>();
        mapping.saveSettings(settings);

        var reorderedFirst = binding(new LocalResultSetColumn(null, 0, "col_b", DBPDataKind.NUMERIC));
        var reorderedSecond = binding(new LocalResultSetColumn(null, 1, "col_a", DBPDataKind.NUMERIC));
        var added = binding(new LocalResultSetColumn(null, 2, "col_c", DBPDataKind.NUMERIC));
        for (DBDAttributeBinding[] projection : List.of(
            new DBDAttributeBinding[]{reorderedFirst, reorderedSecond},
            new DBDAttributeBinding[]{first, second, added},
            new DBDAttributeBinding[]{first}
        )) {
            Mockito.when(model.getAttributes()).thenReturn(projection);
            var restored = new StreamMappingContainer(source);
            restored.loadSettings(monitor, settings);
            Assertions.assertTrue(restored.isComplete());
            restored.validateQueryColumns(new DBDAttributeBinding[]{first, second});
            Assertions.assertThrows(DBCException.class, () -> restored.validateQueryColumns(projection));
            Map<String, Object> savedAgain = new LinkedHashMap<>();
            restored.saveSettings(savedAgain);
            Assertions.assertEquals(settings, savedAgain);
        }
        Mockito.verify(model).getAttributes();
    }

    @Test
    void savedCursorLabelSurvivesRestoringAnUnaliasedExpression() throws DBException {
        DBSDataContainer source = Mockito.mock(DBSDataContainer.class, Mockito.withSettings().extraInterfaces(DBPAdaptable.class));
        DBPAdaptable adaptable = (DBPAdaptable) source;
        SQLQueryContainer query = Mockito.mock(SQLQueryContainer.class);
        DBDResultSetModel model = Mockito.mock(DBDResultSetModel.class);
        Mockito.when(adaptable.getAdapter(SQLQueryContainer.class)).thenReturn(query);
        Mockito.when(adaptable.getAdapter(DBDResultSetModel.class)).thenReturn(model);
        var expression = binding(new LocalResultSetColumn(null, 0, "?column?", DBPDataKind.NUMERIC));
        var alias = binding(new LocalResultSetColumn(null, 1, "retained", DBPDataKind.NUMERIC));
        var cursorColumns = new DBDAttributeBinding[]{expression, alias};
        Mockito.when(model.getAttributes()).thenReturn(cursorColumns);
        var monitor = new VoidProgressMonitor();
        var original = new StreamMappingContainer(source);
        original.loadAttributes(monitor);
        original.getLoadedAttributes().get(0).setMappingType(StreamMappingType.skip);
        original.getLoadedAttributes().get(1).setMappingType(StreamMappingType.export);
        Map<String, Object> settings = new LinkedHashMap<>();
        original.saveSettings(settings);

        DBCExecutionContext context = executionContext();
        var restoredSource = new SQLQueryDataContainer(
            () -> context, new SQLQuery(context.getDataSource(), "SELECT 1 + 1, 3 AS retained"), null, Log.getLog(getClass()));
        Mockito.clearInvocations(context);
        var restored = new StreamMappingContainer(restoredSource);
        restored.loadSettings(monitor, settings);
        Assertions.assertTrue(restored.isComplete());
        Mockito.verifyNoInteractions(context);
        Assertions.assertEquals(StreamMappingType.skip, restored.getAttribute(expression).getMappingType());
        restored.validateQueryColumns(cursorColumns);

        var changed = binding(new LocalResultSetColumn(null, 0, "different_column", DBPDataKind.NUMERIC));
        Assertions.assertThrows(DBCException.class, () -> restored.validateQueryColumns(new DBDAttributeBinding[]{changed, alias}));
        Map<String, Object> savedAgain = new LinkedHashMap<>();
        restored.saveSettings(savedAgain);
        Assertions.assertEquals(settings, savedAgain);
    }

    @Test
    void editedQueryProjectionIsInferredWithoutOpeningAStatement() throws DBException {
        DBCExecutionContext context = executionContext();
        SQLQueryDataContainer source = new SQLQueryDataContainer(
            () -> context, new SQLQuery(context.getDataSource(), "SELECT 1 AS before_edit"), null, Log.getLog(getClass()));
        var original = new StreamMappingContainer(source);
        original.loadAttributes(new VoidProgressMonitor());
        Assertions.assertEquals(List.of("before_edit"), columnNames(original));

        source.setQuery(new SQLQuery(context.getDataSource(), "SELECT 2 AS new_value, 3 AS other_value"));
        var edited = new StreamMappingContainer(source);
        edited.loadAttributes(new VoidProgressMonitor());
        Assertions.assertEquals(List.of("new_value", "other_value"), columnNames(edited));
        var first = binding(new LocalResultSetColumn(null, 0, "new_value", DBPDataKind.NUMERIC));
        var second = binding(new LocalResultSetColumn(null, 1, "other_value", DBPDataKind.NUMERIC));
        edited.validateQueryColumns(new DBDAttributeBinding[]{first, second});
        var reorderedFirst = binding(new LocalResultSetColumn(null, 0, "other_value", DBPDataKind.NUMERIC));
        var reorderedSecond = binding(new LocalResultSetColumn(null, 1, "new_value", DBPDataKind.NUMERIC));
        Assertions.assertThrows(DBCException.class,
            () -> edited.validateQueryColumns(new DBDAttributeBinding[]{reorderedFirst, reorderedSecond}));
        Mockito.verify(context, Mockito.never()).openSession(Mockito.any(), Mockito.any(), Mockito.anyString());
    }

    @Test
    void writeStatementsAndScriptsAreNotExecutedForColumns() throws DBException {
        DBCExecutionContext context = executionContext();
        for (String sql : List.of(
            "UPDATE sample_data SET col_a = 2",
            "INSERT INTO sample_data (col_a) VALUES (2)",
            "SELECT 1; UPDATE sample_data SET col_a = 2"
        )) {
            SQLQueryDataContainer source = new SQLQueryDataContainer(
                () -> context, new SQLQuery(context.getDataSource(), sql), null, Log.getLog(getClass()));
            var mapping = new StreamMappingContainer(source);
            mapping.loadAttributes(new VoidProgressMonitor());
            Assertions.assertTrue(mapping.getLoadedAttributes().isEmpty(), sql);
        }
        Mockito.verify(context, Mockito.never()).openSession(Mockito.any(), Mockito.any(), Mockito.anyString());
    }

    @NotNull
    private static DBDAttributeBinding binding(@NotNull DBCAttributeMetaData attribute) {
        DBDAttributeBinding binding = Mockito.mock(DBDAttributeBinding.class);
        Mockito.when(binding.getTopParent()).thenReturn(binding);
        Mockito.when(binding.getMetaAttribute()).thenReturn(attribute);
        return binding;
    }

    @NotNull
    private static List<String> columnNames(@NotNull StreamMappingContainer mapping) {
        return mapping.getLoadedAttributes().stream()
            .map(attribute -> attribute.getName().toLowerCase(Locale.ROOT))
            .toList();
    }

    @NotNull
    private static DBCExecutionContext executionContext() {
        DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);
        DBPDataSource dataSource = Mockito.mock(DBPDataSource.class);
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(context.getDataSource()).thenReturn(dataSource);
        Mockito.when(dataSource.getContainer()).thenReturn(container);
        Mockito.when(dataSource.getSQLDialect()).thenReturn(BasicSQLDialect.INSTANCE);
        Mockito.when(container.getPreferenceStore()).thenReturn(DBWorkbench.getPlatform().getPreferenceStore());
        return context;
    }
}
