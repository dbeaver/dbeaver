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
package org.jkiss.dbeaver.ext.generic.model;

import org.jkiss.dbeaver.ext.duckdb.model.DuckMetaModel;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.ext.h2.model.H2MetaModel;
import org.jkiss.dbeaver.ext.hana.model.HANAMetaModel;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;
import org.jkiss.dbeaver.model.struct.DBSDataManipulator;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.sql.SQLException;

public class ViewInsertSupportTest extends DBeaverUnitTest {
    @Test
    public void onlyViewsUseTheDriverInsertFlag() throws SQLException {
        GenericDataSource source = Mockito.mock(GenericDataSource.class);
        GenericSchema schema = new GenericSchema(source, null, "S");
        Mockito.when(source.getContainer()).thenReturn(configureTestContainer("h2_embedded_v2"));
        JDBCResultSet row = Mockito.mock(JDBCResultSet.class);
        Mockito.when(row.getString("IS_INSERTABLE")).thenReturn("NO", "YES", null);
        H2MetaModel h2 = new H2MetaModel();
        Mockito.when(source.getMetaModel()).thenReturn(h2);
        for (boolean expected : new boolean[] {false, true, true}) {
            GenericTableBase view = h2.createTableOrViewImpl(schema, "V", "VIEW", row);
            Assertions.assertEquals(expected, view.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        }
        Mockito.when(source.getContainer()).thenReturn(configureTestContainer("h2_server"));
        GenericTableBase legacyView = h2.createTableOrViewImpl(schema, "V", "VIEW", row);
        Assertions.assertTrue(legacyView.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        Mockito.verify(row, Mockito.times(3)).getString("IS_INSERTABLE");
    }

    @Test
    public void readOnlyViewsDoNotAffectTablesOrPlainJdbcViews() throws SQLException {
        GenericDataSource source = Mockito.mock(GenericDataSource.class);
        GenericSchema schema = new GenericSchema(source, null, "S");
        Mockito.when(source.getContainer()).thenReturn(configureTestContainer("h2_embedded_v2"));
        DuckMetaModel duck = new DuckMetaModel();
        Mockito.when(source.getMetaModel()).thenReturn(duck);
        JDBCResultSet row = Mockito.mock(JDBCResultSet.class);
        GenericTableBase view = duck.createTableOrViewImpl(schema, "V", "VIEW", row);
        GenericTableBase table = duck.createTableOrViewImpl(schema, "T", "TABLE", row);
        Assertions.assertFalse(view.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        Assertions.assertTrue(table.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        GenericMetaModel jdbc = new GenericMetaModel();
        Mockito.when(source.getMetaModel()).thenReturn(jdbc);
        GenericTableBase plainView = jdbc.createTableOrViewImpl(schema, "V", "VIEW", row);
        Assertions.assertTrue(plainView.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        Mockito.verify(row, Mockito.never()).getString("IS_INSERTABLE");
        Mockito.verify(row, Mockito.never()).getString("VIEW_DEFINITION");
    }

    @Test
    public void definitionBasedViewsUseOnlyTheCachedDefinition() throws SQLException {
        GenericDataSource source = Mockito.mock(GenericDataSource.class);
        GenericSchema schema = new GenericSchema(source, null, "S");
        Mockito.when(source.getContainer()).thenReturn(configureTestContainer("h2_embedded_v2"));
        Mockito.when(source.getMetaModel()).thenReturn(new GenericMetaModel());
        Mockito.when(source.getSQLDialect()).thenReturn(new GenericSQLDialect());
        JDBCResultSet row = Mockito.mock(JDBCResultSet.class);
        Mockito.when(row.getString("VIEW_DEFINITION")).thenReturn("SELECT DISTINCT id FROM t", "SELECT id FROM t", null);
        for (boolean expected : new boolean[] {false, true, true}) {
            GenericView view = new GenericView.WithDefinition(schema, "V", "VIEW", row);
            Assertions.assertEquals(expected, view.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_INSERT));
        }
        Mockito.verify(row, Mockito.never()).getString("IS_INSERTABLE");
    }

    @Test
    public void legacyH2UsesOnlyAvailableCatalogs() {
        GenericDataSource source = Mockito.mock(GenericDataSource.class);
        GenericSchema schema = new GenericSchema(source, null, "S");
        Mockito.when(source.getContainer()).thenReturn(configureTestContainer("h2_embedded_v2"));
        DBPDataSourceInfo info = Mockito.mock(DBPDataSourceInfo.class);
        Mockito.when(source.getInfo()).thenReturn(info);
        Mockito.when(info.getDatabaseProductVersion()).thenReturn("1.4.196 (2017-06-10)", "1.4.197 (2018-03-18)");
        var model = new H2MetaModel() {
            String query() {
                return useTableQuery(schema) ? getTableQuery(schema) : null;
            }
        };
        String legacy = model.query();
        Assertions.assertTrue(legacy.contains("INFORMATION_SCHEMA.TRIGGERS"));
        Assertions.assertFalse(legacy.contains("INFORMATION_SCHEMA.SYNONYMS"));
        Assertions.assertTrue(model.query().contains("INFORMATION_SCHEMA.SYNONYMS"));
        Mockito.when(source.getContainer()).thenReturn(configureTestContainer("h2_server"));
        Assertions.assertNull(model.query());
    }

    @Test
    public void tableQueryBindsMasksAndExactNamesWithoutAnotherLookup() throws SQLException {
        GenericDataSource source = Mockito.mock(GenericDataSource.class);
        GenericSchema schema = new GenericSchema(source, null, "S");
        JDBCSession session = Mockito.mock(JDBCSession.class);
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(session.getDataSource()).thenReturn(source);
        Mockito.when(source.getContainer()).thenReturn(container);
        DBSObjectFilter filter = new DBSObjectFilter();
        filter.addInclude("V*");
        Mockito.when(container.getObjectFilter(GenericTable.class, schema, false)).thenReturn(filter);
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        Mockito.when(session.prepareStatement(Mockito.anyString())).thenReturn(statement);

        HANAMetaModel model = new HANAMetaModel();
        model.prepareTableLoadStatement(session, schema, null, null);
        model.prepareTableLoadStatement(session, schema, null, "V_1");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        Mockito.verify(session, Mockito.times(2)).prepareStatement(sql.capture());
        Assertions.assertTrue(sql.getAllValues().getFirst().contains("TABLE_NAME LIKE ?"));
        Assertions.assertTrue(sql.getAllValues().getLast().contains("TABLE_NAME = ?"));
        Mockito.verify(statement, Mockito.times(2)).setString(1, "S");
        Mockito.verify(statement).setString(2, "V%");
        Mockito.verify(statement).setString(2, "V_1");
        Mockito.verify(session, Mockito.never()).getMetaData();
    }

    @Test
    public void definitionCheckRespectsTriggerOverrideAndOuterQuery() {
        GenericSQLDialect dialect = new GenericSQLDialect();
        Assertions.assertTrue(SQLSemanticProcessor.isViewInsertable(dialect, null, false));
        String withSubquery = "SELECT id FROM t WHERE id IN (SELECT DISTINCT id FROM u)";
        Assertions.assertTrue(SQLSemanticProcessor.isViewInsertable(dialect, withSubquery, false));
        Assertions.assertFalse(SQLSemanticProcessor.isViewInsertable(dialect, "REPLACE VIEW v AS SELECT DISTINCT id FROM t", false));
        Assertions.assertFalse(SQLSemanticProcessor.isViewInsertable(dialect, "SELECT id FROM t UNION SELECT id FROM u", false));
        Assertions.assertFalse(SQLSemanticProcessor.isViewInsertable(dialect, "CREATE VIEW v AS SELECT count(*) FROM t", false));
        String join = "SELECT t.id FROM t JOIN u ON t.id = u.id";
        Assertions.assertFalse(SQLSemanticProcessor.isViewInsertable(dialect, join, false));
        Assertions.assertTrue(SQLSemanticProcessor.isViewInsertable(dialect, join, true));
    }
}
