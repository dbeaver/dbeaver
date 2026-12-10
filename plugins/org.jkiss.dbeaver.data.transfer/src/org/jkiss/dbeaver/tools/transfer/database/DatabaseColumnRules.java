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

import com.google.gson.JsonParseException;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;

import java.io.StringReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record DatabaseColumnRules(boolean skipMissing, @NotNull Map<String, String> renames) {
    public static final DatabaseColumnRules EMPTY = new DatabaseColumnRules(false, Map.of());
    private static final String PREF_DEFAULT_RULES = "database.columnMappingRules";
    private static final Log log = Log.getLog(DatabaseColumnRules.class);

    public DatabaseColumnRules {
        renames = Collections.unmodifiableMap(new LinkedHashMap<>(renames));
    }

    @NotNull
    static DatabaseColumnRules fromSettings(@NotNull Map<String, Object> settings) {
        Map<String, String> renames = new LinkedHashMap<>();
        if (settings.get("renames") instanceof Map<?, ?> entries) {
            entries.forEach((source, target) -> {
                if (source instanceof String name && target instanceof String renamed && !name.isEmpty() && !renamed.isEmpty()) {
                    renames.put(name, renamed);
                }
            });
        }
        return new DatabaseColumnRules(JSONUtils.getBoolean(settings, "skipMissing", false), renames);
    }

    @NotNull
    Map<String, Object> toSettings() {
        return Map.of("skipMissing", skipMissing, "renames", renames);
    }

    @NotNull
    public static DatabaseColumnRules readDefaults(@NotNull DBPPreferenceStore store) {
        String value = store.getString(PREF_DEFAULT_RULES);
        if (value != null && !value.isEmpty()) {
            try {
                return fromSettings(JSONUtils.parseMap(JSONUtils.GSON, new StringReader(value)));
            } catch (JsonParseException e) {
                log.warn("Cannot read default column mapping rules", e);
            }
        }
        return EMPTY;
    }

    public void writeDefaults(@NotNull DBPPreferenceStore store) {
        if (equals(EMPTY)) {
            store.setToDefault(PREF_DEFAULT_RULES);
        } else {
            store.setValue(PREF_DEFAULT_RULES, JSONUtils.GSON.toJson(toSettings()));
        }
    }
}
