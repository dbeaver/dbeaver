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
package org.jkiss.dbeaver.ext.postgresql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPReferentialIntegrityController;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBStructUtils;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTablePartition;

import java.sql.ResultSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PostgreTablePartition extends PostgreTable implements DBSTablePartition, DBPReferentialIntegrityController {

    public static final String CAT_PARTITIONING = "Partitioning";

    private String partitionExpression;
    private PostgreTable partitionOf;

    public PostgreTablePartition(PostgreTable container) {
        super(container);
        this.partitionExpression = "FOR VALUES ";
        this.setPartition(true);
        this.setName("newpartition");
        this.partitionOf = container;
    }

    public PostgreTablePartition(PostgreTableContainer container, ResultSet dbResult) {
        super(container, dbResult);
        this.setPartition(true);
        this.partitionExpression = JDBCUtils.safeGetString(dbResult, "partition_expr");
    }

    @NotNull
    @Override
    public DBSTable getParentTable() {
        return partitionOf;
    }

    @Override
    public boolean needFullPath() {
        // Postgres tables can be queried directly without a parent table.
        return false;
    }

    /**
     * Partitions are directly addressable in their schema, but the navigator shows them
     * under the parent table (or parent partition), so the parent is used as structural parent once known.
     */
    @Nullable
    @Override
    public DBSObject getStructuralParent() {
        return partitionOf != null ? partitionOf : getParentObject();
    }

    @Property(viewable = true, editable = true, updatable = true, order = 60)
    @Nullable
    public String getPartitionExpression() {
        return partitionExpression;
    }

    public void setPartitionExpression(String expr) {
        this.partitionExpression = expr;
    }


    @NotNull
    @Override
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        options = new HashMap<>(options);
        if (!hasPartitions()) {
            options.put(DBPScriptObject.OPTION_DDL_SKIP_FOREIGN_KEYS, true);
        }
        options.put(OPTION_DDL_SEPARATE_FOREIGN_KEYS_STATEMENTS, false);
        options.put(OPTION_INCLUDE_NESTED_OBJECTS, false);
        options.put(OPTION_INCLUDE_PERMISSIONS, false);
        return DBStructUtils.generateTableDDL(monitor, this, options, false);
    }

    public PostgreTable getPartitionOf() {
        return partitionOf;
    }

    @Override
    void refreshInheritanceReferences(@NotNull PostgreTableBase previous, @Nullable PostgreTableBase replacement) {
        super.refreshInheritanceReferences(previous, replacement);
        if (partitionOf == previous) {
            partitionOf = replacement instanceof PostgreTable table ? table : null;
        }
    }

    /**
     * Resolves the parent table (and, for subpartitions, the whole parent chain) from inheritance metadata.
     * Partitions read from the schema table list do not know their parent table.
     */
    void resolveParentTable(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (partitionOf == null) {
            List<PostgreTableInheritance> inheritance = getSuperInheritance(monitor);
            if (inheritance != null && !inheritance.isEmpty()
                && inheritance.getFirst().getAssociatedEntity() instanceof PostgreTable table) {
                partitionOf = table;
            }
        }
        if (partitionOf instanceof PostgreTablePartition parentPartition && parentPartition != this) {
            parentPartition.resolveParentTable(monitor);
        }
    }

    @Override
    public boolean isSubPartition() {
        return partitionOf instanceof PostgreTablePartition;
    }

    @Nullable
    @Override
    public DBSTablePartition getPartitionParent() {
        if (partitionOf instanceof PostgreTablePartition) {
            return (PostgreTablePartition) partitionOf;
        }
        return null;
    }
}
