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
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;

import java.util.List;

/**
 * Creates or rebuilds column histograms
 */
public class MySQLToolHistogramUpdate extends MySQLToolHistogramBase<MySQLToolHistogramUpdateSettings> {

    @NotNull
    @Override
    public MySQLToolHistogramUpdateSettings createToolSettings() {
        return new MySQLToolHistogramUpdateSettings();
    }

    @Override
    protected void generateTableQueries(
        @NotNull MySQLToolHistogramUpdateSettings settings,
        @NotNull List<DBEPersistAction> queries,
        @NotNull String analyzeTable,
        @NotNull String columnList
    ) {
        long samplingMemory = settings.getSamplingMemory();
        if (samplingMemory > 0) {
            // Session variable limits the memory used for sampling, so it defines the sampling rate
            queries.add(new SQLDatabasePersistAction(
                "Set histogram sampling memory",
                "SET SESSION " + MySQLConstants.VAR_HISTOGRAM_GENERATION_MAX_MEM_SIZE + " = " + samplingMemory,
                DBEPersistAction.ActionType.INITIALIZER));
        }
        String sql = analyzeTable + " UPDATE HISTOGRAM ON " + columnList + " WITH " + settings.getBucketCount() + " BUCKETS";
        if (settings.isAutoUpdateSupported()) {
            sql += settings.isAutoUpdate() ? " AUTO UPDATE" : " MANUAL UPDATE";
        }
        queries.add(new SQLDatabasePersistAction(sql));
        if (samplingMemory > 0) {
            queries.add(new SQLDatabasePersistAction(
                "Restore histogram sampling memory",
                "SET SESSION " + MySQLConstants.VAR_HISTOGRAM_GENERATION_MAX_MEM_SIZE + " = DEFAULT",
                DBEPersistAction.ActionType.FINALIZER));
        }
    }
}
