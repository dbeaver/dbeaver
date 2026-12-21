/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2013-2015 Denis Forveille (titou10.titou10@gmail.com)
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
package org.jkiss.dbeaver.ext.db2.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.db2.DB2Constants;
import org.jkiss.dbeaver.ext.db2.model.dict.DB2OwnerType;
import org.jkiss.dbeaver.ext.db2.model.dict.DB2YesNo;
import org.jkiss.dbeaver.ext.db2.model.module.DB2Module;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSTypedObjectEx;
import org.jkiss.dbeaver.model.struct.rdb.DBSVariable;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.Timestamp;

/**
 * DB2 Variable (Global or Module)
 * 
 * @author Denis Forveille
 */
public class DB2Variable extends DB2Object<DBSObject> implements DBSVariable, DBSTypedObjectEx {

    private static final Log log = Log.getLog(DB2Variable.class);

    @Nullable
    private final String typeSchemaName;
    @Nullable
    private final String typeModuleName;
    @Nullable
    private final String typeName;

    @Nullable
    private volatile DB2DataType dataType;

    @NotNull
    private final DB2Schema db2Schema;
    @Nullable
    private final DB2Module module;

    private Integer id;
    private String owner;
    private DB2OwnerType ownerType;
    private Timestamp createTime;
    private Timestamp lastRegenTime;
    private Boolean valid;
    private Boolean published;

    private String remarks;

    // -----------------------
    // Constructors
    // -----------------------

    public DB2Variable(@NotNull DB2Schema owner, @NotNull ResultSet dbResult) {
        this(owner, owner, null, dbResult);
    }

    public DB2Variable(@NotNull DB2Module owner, @NotNull ResultSet dbResult) {
        this(owner, owner.getSchema(), owner, dbResult);
    }

    private DB2Variable(
        @NotNull DBSObject owner,
        @NotNull DB2Schema schema,
        @Nullable DB2Module module,
        @NotNull ResultSet dbResult
    ) {
        super(owner, JDBCUtils.safeGetString(dbResult, "VARNAME"), true);

        this.db2Schema = schema;
        this.module = module;
        this.typeSchemaName = JDBCUtils.safeGetStringTrimmed(dbResult, "TYPESCHEMA");
        this.typeModuleName = JDBCUtils.safeGetStringTrimmed(dbResult, "TYPEMODULENAME");
        this.typeName = JDBCUtils.safeGetString(dbResult, "TYPENAME");
        this.id = JDBCUtils.safeGetInteger(dbResult, "VARID");
        this.owner = JDBCUtils.safeGetString(dbResult, DB2Constants.SYSCOLUMN_OWNER);
        this.ownerType = CommonUtils.valueOf(DB2OwnerType.class, JDBCUtils.safeGetString(dbResult, DB2Constants.SYSCOLUMN_OWNER_TYPE));
        this.createTime = JDBCUtils.safeGetTimestamp(dbResult, DB2Constants.SYSCOLUMN_CREATE_TIME);
        this.lastRegenTime = JDBCUtils.safeGetTimestamp(dbResult, "LAST_REGEN_TIME");
        this.valid = JDBCUtils.safeGetBoolean(dbResult, DB2Constants.SYSCOLUMN_VALID, DB2YesNo.Y.name());
        this.published = JDBCUtils.safeGetBoolean(dbResult, "PUBLISHED", DB2YesNo.Y.name());
        this.remarks = JDBCUtils.safeGetString(dbResult, DB2Constants.SYSCOLUMN_REMARKS);
    }

    @Nullable
    @Override
    public String getDescription()
    {
        return remarks;
    }

    @Nullable
    @Override
    public DB2DataType getDataType() {
        DB2DataType resolvedType = this.dataType;
        if (resolvedType == null && this.typeName != null && this.typeSchemaName != null && this.typeModuleName == null) {
            DB2DataSource dataSource = this.getDataSource();
            if (DB2Constants.SYSTEM_DATATYPE_SCHEMA.equals(this.typeSchemaName)) {
                resolvedType = dataSource.getDataTypeCache().getCachedObject(this.typeName);
            } else {
                DB2Schema typeSchema = dataSource.getSchemaCache().getCachedObject(this.typeSchemaName);
                resolvedType = typeSchema == null ? null : typeSchema.getUdtCache().getCachedObject(this.typeName);
            }
            if (resolvedType != null) {
                this.dataType = resolvedType;
            }
        }
        return resolvedType;
    }

    public void cacheDataType(@NotNull DBRProgressMonitor monitor) {
        // Built-in types are loaded during data source initialization.
        if (this.dataType == null
            && this.typeName != null
            && this.typeSchemaName != null
            && this.typeModuleName == null
            && !DB2Constants.SYSTEM_DATATYPE_SCHEMA.equals(this.typeSchemaName)
            && !monitor.isForceCacheUsage()
            && this.getDataSource().getContainer().isExtraMetadataReadEnabled()
            && this.getDataType() == null
        ) {
            try {
                DB2Schema typeSchema = this.getDataSource().getSchema(monitor, this.typeSchemaName);
                if (typeSchema != null) {
                    DB2DataType resolvedType = typeSchema.getUDT(monitor, this.typeName);
                    if (resolvedType != null) {
                        this.dataType = resolvedType;
                    }
                }
            } catch (DBException e) {
                log.debug("Error loading Db2 variable type metadata", e);
            }
        }
    }

    // -----------------------
    // Properties
    // -----------------------

    @NotNull
    @Override
    @Property(viewable = true, order = 1)
    public String getName()
    {
        return name;
    }

    @NotNull
    @Property(viewable = true, order = 2)
    public DB2Schema getSchema() {
        return this.db2Schema;
    }

    @Nullable
    public DB2Module getModule() {
        return this.module;
    }

    @Property(viewable = true, order = 3)
    public Integer getId()
    {
        return id;
    }

    @Property(viewable = true, order = 4, category = DB2Constants.CAT_OWNER)
    public String getOwner()
    {
        return owner;
    }

    @Property(viewable = true, order = 5, category = DB2Constants.CAT_OWNER)
    public DB2OwnerType getOwnerType()
    {
        return ownerType;
    }

    @Property(viewable = true, order = 6)
    public Boolean getValid()
    {
        return valid;
    }

    @Property(viewable = true, order = 7)
    public Boolean getPublished()
    {
        return published;
    }

    @Property(viewable = false, order = 8, category = DB2Constants.CAT_DATETIME)
    public Timestamp getCreateTime()
    {
        return createTime;
    }

    @Property(viewable = false, order = 9, category = DB2Constants.CAT_DATETIME)
    public Timestamp getLastRegenTime()
    {
        return lastRegenTime;
    }

}
