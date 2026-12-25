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
package org.jkiss.dbeaver.registry;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.utils.CommonUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * Filter mapping
 */
public class FilterMapping {
    public final String typeName;
    DBSObjectFilter globalFilter;
    Map<String, DBSObjectFilter> customFilters = new HashMap<>();

    FilterMapping(String typeName) {
        this.typeName = typeName;
    }

    FilterMapping(@NotNull FilterMapping mapping) {
        this.typeName = mapping.typeName;
        this.globalFilter = mapping.globalFilter == null ? null : new DBSObjectFilter(mapping.globalFilter);
        mapping.customFilters.forEach((id, filter) -> customFilters.put(id, new DBSObjectFilter(filter)));
    }

    @NotNull
    static FilterMapping overlay(@NotNull FilterMapping connection, @NotNull FilterMapping user) {
        FilterMapping result = new FilterMapping(connection.typeName);
        result.globalFilter = user.globalFilter == null ? connection.globalFilter : user.globalFilter;
        result.customFilters.putAll(connection.customFilters);
        result.customFilters.putAll(user.customFilters);
        return result;
    }

    @Nullable
    DBSObjectFilter getFilter(@Nullable DBSObject parentObject, boolean firstMatch, @Nullable FilterMapping fallback) {
        // Resolve each slot before applying inheritance. An inactive personal entry still masks
        // the connection entry for that parent; TE handles disabled filters separately.
        DBSObjectFilter global = globalFilter == null && fallback != null ? fallback.globalFilter : globalFilter;
        if (parentObject == null) {
            return global;
        }
        if (!customFilters.isEmpty() || fallback != null && !fallback.customFilters.isEmpty()) {
            String objectID = getFilterContainerUniqueID(parentObject);
            DBSObjectFilter filter = customFilters.get(objectID);
            if (filter == null && fallback != null) {
                filter = fallback.customFilters.get(objectID);
            }
            if ((filter != null && !filter.isNotApplicable()) || firstMatch) {
                return filter;
            }
        }

        return firstMatch ? null : global;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof FilterMapping)) {
            return false;
        }
        FilterMapping source = (FilterMapping) obj;
        return CommonUtils.equalObjects(typeName, source.typeName)
            && CommonUtils.equalObjects(globalFilter, source.globalFilter)
            && CommonUtils.equalObjects(customFilters, source.customFilters);
    }

    @Override
    public int hashCode() {
        return CommonUtils.hashCode(typeName) +
            CommonUtils.hashCode(globalFilter) +
            CommonUtils.hashCode(customFilters);
    }

    public static String getFilterContainerUniqueID(@Nullable DBSObject parentObject) {
        String objectFullName = DBUtils.getObjectFullName(parentObject, DBPEvaluationContext.UI);
        DBSInstance ownerInstance = DBUtils.getObjectOwnerInstance(parentObject);
        if (!CommonUtils.equalObjects(ownerInstance.getName(), parentObject.getDataSource().getName())) {
            return ownerInstance.getName() + ":" + objectFullName;
        } else {
            return objectFullName;
        }
    }

}
