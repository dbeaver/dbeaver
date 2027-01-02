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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdUtils;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericTable;
import org.jkiss.dbeaver.ext.generic.model.GenericTableColumn;
import org.jkiss.dbeaver.ext.generic.model.GenericTableIndex;
import org.jkiss.dbeaver.model.DBPNamedObject2;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.util.*;

public class FireBirdTable extends GenericTable implements FireBirdTableBase, DBPNamedObject2 {

    private int keyLength;
    private String externalFile;
    private String ownerName;
    private Map<String, FireBirdColumnDomain> columnDomains;

    public FireBirdTable(GenericStructContainer container, @Nullable String tableName, @Nullable String tableType, @Nullable JDBCResultSet dbResult) {
        super(container, tableName, tableType, dbResult);

        if (dbResult != null) {
            keyLength = JDBCUtils.safeGetInt(dbResult, "RDB$DBKEY_LENGTH");
            externalFile = JDBCUtils.safeGetStringTrimmed(dbResult, "RDB$EXTERNAL_FILE");
            ownerName = JDBCUtils.safeGetStringTrimmed(dbResult, "RDB$OWNER_NAME");
        }
    }

    @Property(viewable = true, order = 20)
    public String getOwnerName() {
        return ownerName;
    }

    @Property(viewable = true, order = 21)
    public int getKeyLength() {
        return keyLength;
    }

    @Property(viewable = true, order = 22)
    public String getExternalFile() {
        return externalFile;
    }

    @Override
    protected boolean isTruncateSupported() {
        return false;
    }

    @Override
    public synchronized List<FireBirdTableColumn> getAttributes(@NotNull DBRProgressMonitor monitor) throws DBException {
        Collection<? extends GenericTableColumn> childColumns = super.getAttributes(monitor);
        if (childColumns == null) {
            return Collections.emptyList();
        }
        List<FireBirdTableColumn> columns = new ArrayList<>();
        for (GenericTableColumn gtc : childColumns) {
            columns.add((FireBirdTableColumn) gtc);
        }
        columns.sort(DBUtils.orderComparator());
        return columns;
    }

    @Nullable
    @Override
    public List<GenericTableIndex> getIndexes(@NotNull DBRProgressMonitor monitor) throws DBException {
        FireBirdIndexCache cache = ((FireBirdDataSource) getDataSource()).getFireBirdIndexCache();
        if (cache.isFullyCached()) {
            // Rebuilding the cache after a rename omits tables without indexes.
            return CommonUtils.safeList(cache.getCachedObjects(this));
        }
        return cache.getObjects(monitor, getContainer(), this);
    }

    @Nullable
    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        ((FireBirdDataSource) getDataSource()).getFireBirdIndexCache().clearObjectCache(this);
        return super.refreshObject(monitor);
    }

    @Nullable
    @Override
    public FireBirdColumnDomain getColumnDomain(@NotNull DBRProgressMonitor monitor, @NotNull FireBirdTableColumn column) throws DBException {
        if (columnDomains == null) {
            columnDomains = FireBirdUtils.readColumnDomains(monitor, this);
        }
        return columnDomains.get(column.getName());
    }

    @Override
    public void setColumnDomains(@NotNull Map<String, FireBirdColumnDomain> columnDomains) {
        this.columnDomains = columnDomains;
    }

    /**
     * Objects that use this table, from RDB$DEPENDENCIES
     */
    @NotNull
    public List<FireBirdDependency> getDependents(@NotNull DBRProgressMonitor monitor) throws DBException {
        return FireBirdDependency.readDependencies(monitor, this, FireBirdDependency.RELATION_TYPES, true);
    }

    /**
     * The precise element type lets the navigator find {@code FireBirdTriggerManager} to create triggers.
     */
    @Nullable
    @Override
    @SuppressWarnings("unchecked")
    public List<FireBirdTableTrigger> getTriggers(@NotNull DBRProgressMonitor monitor) throws DBException {
        return (List<FireBirdTableTrigger>) super.getTriggers(monitor);
    }
}
