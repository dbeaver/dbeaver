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
package org.jkiss.dbeaver.ext.doris.edit;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.doris.model.DorisDatabase;
import org.jkiss.dbeaver.ext.doris.model.DorisIndex;
import org.jkiss.dbeaver.ext.doris.model.DorisTable;
import org.jkiss.dbeaver.ext.generic.edit.GenericIndexManager;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.cache.DBSObjectCache;
import org.jkiss.dbeaver.model.struct.rdb.DBSIndexType;

import java.util.Map;

/**
 * Doris index manager
 */
public class DorisIndexManager extends GenericIndexManager {

    private static final Log log = Log.getLog(DorisIndexManager.class);

    @Nullable
    @Override
    public DBSObjectCache<? extends DBSObject, GenericTableIndex> getObjectsCache(GenericTableIndex object) {
        if (object.getTable().getContainer() instanceof DorisDatabase database) {
            return database.getDorisIndexCache();
        }
        return super.getObjectsCache(object);
    }

    @Override
    protected GenericTableIndex createDatabaseObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBECommandContext context,
        @NotNull Object container,
        @Nullable Object from,
        @NotNull Map<String, Object> options
    ) {
        DorisTable table = (DorisTable) container;
        try {
            // Existing indexes must be cached before the new one is added,
            // otherwise the duplicate name check would not see them
            table.getIndexes(monitor);
        } catch (DBException e) {
            log.error("Error reading indexes of table '" + table.getName() + "'", e);
        }
        return new DorisIndex(table, null, DBSIndexType.OTHER, null, false);
    }

    @NotNull
    @Override
    protected String getDropIndexPattern(@NotNull GenericTableIndex index) {
        return "DROP INDEX " + PATTERN_ITEM_INDEX_SHORT + " ON " + PATTERN_ITEM_TABLE;
    }
}
