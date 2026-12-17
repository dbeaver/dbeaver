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
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableColumn;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.meta.IPropertyValueValidator;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.sql.task.SQLToolExecuteSettings;

import java.util.Map;

/**
 * Column histogram update settings
 */
public class MySQLToolHistogramUpdateSettings extends SQLToolExecuteSettings<MySQLTableColumn> {

    public static final int MIN_BUCKET_COUNT = 1;
    public static final int MAX_BUCKET_COUNT = 1024;
    public static final int DEFAULT_BUCKET_COUNT = 100;

    private static final String CONFIG_BUCKET_COUNT = "bucketCount";
    private static final String CONFIG_AUTO_UPDATE = "autoUpdate";
    private static final String CONFIG_SAMPLING_MEMORY = "samplingMemory";

    private int bucketCount = DEFAULT_BUCKET_COUNT;
    private boolean autoUpdate;
    private long samplingMemory;

    @Property(viewable = true, editable = true, updatable = true, order = 1)
    public int getBucketCount() {
        return bucketCount;
    }

    public void setBucketCount(int bucketCount) {
        this.bucketCount = Math.clamp(bucketCount, MIN_BUCKET_COUNT, MAX_BUCKET_COUNT);
    }

    @Property(viewable = true, editable = true, updatable = true, order = 2, visibleIf = AutoUpdateSupportedValidator.class)
    public boolean isAutoUpdate() {
        return autoUpdate;
    }

    public void setAutoUpdate(boolean autoUpdate) {
        this.autoUpdate = autoUpdate;
    }

    /**
     * Value of histogram_generation_max_mem_size for this run, in bytes. 0 means the server setting.
     */
    @Property(viewable = true, editable = true, updatable = true, order = 3)
    public long getSamplingMemory() {
        return samplingMemory;
    }

    public void setSamplingMemory(long samplingMemory) {
        this.samplingMemory = Math.max(samplingMemory, 0);
    }

    /**
     * AUTO UPDATE can be used only if all selected columns belong to servers that support it.
     */
    public boolean isAutoUpdateSupported() {
        return !getObjectList().isEmpty() &&
            getObjectList().stream().allMatch(column -> column.getDataSource().supportsHistogramAutoUpdate());
    }

    @Override
    public void loadConfiguration(@NotNull DBRRunnableContext runnableContext, @NotNull Map<String, Object> config, @NotNull DBPProject project) {
        super.loadConfiguration(runnableContext, config, project);
        setBucketCount(JSONUtils.getInteger(config, CONFIG_BUCKET_COUNT, DEFAULT_BUCKET_COUNT));
        autoUpdate = JSONUtils.getBoolean(config, CONFIG_AUTO_UPDATE);
        setSamplingMemory(JSONUtils.getLong(config, CONFIG_SAMPLING_MEMORY, 0));
    }

    @Override
    public void saveConfiguration(Map<String, Object> config) {
        super.saveConfiguration(config);
        config.put(CONFIG_BUCKET_COUNT, bucketCount);
        config.put(CONFIG_AUTO_UPDATE, autoUpdate);
        config.put(CONFIG_SAMPLING_MEMORY, samplingMemory);
    }

    public static class AutoUpdateSupportedValidator implements IPropertyValueValidator<MySQLToolHistogramUpdateSettings, Object> {
        @Override
        public boolean isValidValue(@NotNull MySQLToolHistogramUpdateSettings object, @Nullable Object value) {
            return object.isAutoUpdateSupported();
        }
    }
}
