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
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;

import java.util.List;

/**
 * Removes column histograms
 */
public class MySQLToolHistogramDrop extends MySQLToolHistogramBase<MySQLToolHistogramDropSettings> {

    @NotNull
    @Override
    public MySQLToolHistogramDropSettings createToolSettings() {
        return new MySQLToolHistogramDropSettings();
    }

    @Override
    protected void generateTableQueries(
        @NotNull MySQLToolHistogramDropSettings settings,
        @NotNull List<DBEPersistAction> queries,
        @NotNull String analyzeTable,
        @NotNull String columnList
    ) {
        queries.add(new SQLDatabasePersistAction(analyzeTable + " DROP HISTOGRAM ON " + columnList));
    }
}
