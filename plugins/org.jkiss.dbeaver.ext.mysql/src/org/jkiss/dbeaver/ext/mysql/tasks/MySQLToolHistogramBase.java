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
package org.jkiss.dbeaver.ext.mysql.tasks;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTable;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableBase;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableColumn;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.sql.task.SQLToolExecuteSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Base for column histogram tools (ANALYZE TABLE ... UPDATE/DROP HISTOGRAM).
 * <p>
 * The tool runs per selected column, but MySQL builds or drops histograms of several columns of one table
 * in a single statement (and a single table scan). So all selected columns of a table are processed
 * when the first of them comes, and the other ones produce no queries.
 */
public abstract class MySQLToolHistogramBase<SETTINGS extends SQLToolExecuteSettings<MySQLTableColumn>>
    extends MySQLToolWithStatus<MySQLTableColumn, SETTINGS> {

    @Override
    public void generateObjectQueries(DBCSession session, SETTINGS settings, List<DBEPersistAction> queries, MySQLTableColumn object) {
        List<MySQLTableColumn> tableColumns = getSelectedTableColumns(settings, object.getTable());
        if (tableColumns.isEmpty() || tableColumns.get(0) != object) {
            // Already processed with the first selected column of this table
            return;
        }
        String columnList = tableColumns.stream()
            .map(column -> DBUtils.getQuotedIdentifier(column))
            .collect(Collectors.joining(", "));
        generateTableQueries(
            settings,
            queries,
            "ANALYZE TABLE " + object.getTable().getFullyQualifiedName(DBPEvaluationContext.DDL),
            columnList);
    }

    /**
     * Adds queries for all selected columns of one table.
     *
     * @param analyzeTable "ANALYZE TABLE table_name" clause
     * @param columnList   comma-separated quoted names of the selected columns of this table
     */
    protected abstract void generateTableQueries(
        @NotNull SETTINGS settings,
        @NotNull List<DBEPersistAction> queries,
        @NotNull String analyzeTable,
        @NotNull String columnList);

    @NotNull
    @Override
    public List<ToolStatus> getExecuteStatistics(
        @NotNull MySQLTableColumn object,
        @NotNull SETTINGS settings,
        @NotNull DBEPersistAction action,
        @NotNull DBCSession session,
        @NotNull DBCStatement dbStat
    ) throws DBException {
        MySQLTableBase table = object.getTable();
        if (table instanceof MySQLTable mySQLTable) {
            // Histograms were changed, re-read them next time
            mySQLTable.resetColumnHistograms();
        }
        List<MySQLTableColumn> tableColumns = getSelectedTableColumns(settings, table);
        List<ToolStatus> result = new ArrayList<>();
        // The statement returns one row per column; assign each row to the column named in its message
        for (ToolStatus status : super.getExecuteStatistics(object, settings, action, session, dbStat)) {
            MySQLTableColumn column = findMessageColumn(tableColumns, status.getMessageText());
            result.add(column == null || column == object
                ? status
                : new ToolStatus(column, status.getMessageType(), status.getMessageText()));
        }
        return result;
    }

    @NotNull
    private static List<MySQLTableColumn> getSelectedTableColumns(
        @NotNull SQLToolExecuteSettings<MySQLTableColumn> settings,
        @NotNull MySQLTableBase table
    ) {
        return settings.getObjectList().stream()
            .filter(column -> column.getTable() == table)
            .toList();
    }

    /**
     * Messages look like "Histogram statistics created for column 'name'." - finds the column between the quotes.
     */
    @Nullable
    private static MySQLTableColumn findMessageColumn(@NotNull List<MySQLTableColumn> columns, @Nullable String message) {
        if (message == null) {
            return null;
        }
        int start = message.indexOf('\'');
        int end = message.lastIndexOf('\'');
        if (start < 0 || end <= start) {
            return null;
        }
        String columnName = message.substring(start + 1, end);
        for (MySQLTableColumn column : columns) {
            if (column.getName().equalsIgnoreCase(columnName)) {
                return column;
            }
        }
        return null;
    }
}
