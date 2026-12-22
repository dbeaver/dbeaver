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
package org.jkiss.dbeaver.model.ai.engine;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.ai.AIContextSettingsDataSource;
import org.jkiss.dbeaver.model.ai.AIDatabaseScope;
import org.jkiss.dbeaver.model.ai.AISchemaGenerationOptions;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityAssociation;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.DBStructUtils;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps configuration for database context generation.
 * When interacting with AI engine database snapshot will be generated according to this configuration.
 */
public class AIDatabaseContext {
    private final DBSLogicalDataSource dataSource;
    private final AIDatabaseScope scope;
    private final List<DBSObject> customEntities;
    private final Set<DBSCatalog> customCatalogs;
    private final Set<DBSSchema> customSchemas;
    private final boolean dataSourceCustomScope;
    private final Set<String> dataSourceCustomObjectIds;
    private final DBCExecutionContext executionContext;
    @Nullable
    private final String reportedDataSourceId;

    private final AISchemaGenerationOptions schemaGenerationOptions;

    private AIDatabaseContext(
        @NotNull DBSLogicalDataSource dataSource,
        @NotNull AIDatabaseScope scope,
        @Nullable List<DBSObject> customEntities,
        boolean dataSourceCustomScope,
        @NotNull Set<String> dataSourceCustomObjectIds,
        @NotNull DBCExecutionContext executionContext,
        @Nullable String reportedDataSourceId,
        @NotNull AISchemaGenerationOptions schemaGenerationOptions
    ) {
        this.dataSource = dataSource;
        this.scope = scope;
        this.customEntities = customEntities;
        this.dataSourceCustomScope = dataSourceCustomScope;
        this.dataSourceCustomObjectIds = dataSourceCustomObjectIds;

        if (customEntities != null) {
            // Calculate custom catalogs and schemas
            Set<DBSCatalog> catalogs = new LinkedHashSet<>();
            for (DBSObject object : customEntities) {
                DBSCatalog catalog = DBStructUtils.getObjectCatalog(object);
                if (catalog != null) {
                    catalogs.add(catalog);
                }
            }
            this.customCatalogs = catalogs;

            Set<DBSSchema> schemas = new LinkedHashSet<>();
            for (DBSObject object : customEntities) {
                DBSSchema schema = DBStructUtils.getObjectSchema(object);
                if (schema != null) {
                    schemas.add(schema);
                }
            }
            this.customSchemas = schemas;

        } else {
            this.customCatalogs = Set.of();
            this.customSchemas = Set.of();
        }
        this.executionContext = executionContext;
        this.reportedDataSourceId = reportedDataSourceId;

        // Preserve requested DDL features and filter individual entities and relationship endpoints instead.
        this.schemaGenerationOptions = (dataSourceCustomScope || scope != AIDatabaseScope.CURRENT_DATASOURCE)
            ? schemaGenerationOptions.toBuilder()
                .withObjectFilter((monitor, object) -> schemaGenerationOptions.includesObject(monitor, object)
                    && isDDLInScope(monitor, object))
                .build()
            : schemaGenerationOptions;
    }

    @NotNull
    public DBSLogicalDataSource getDataSource() {
        return dataSource;
    }

    private boolean isDDLInScope(@NotNull DBRProgressMonitor monitor, @NotNull DBSObject object) throws DBException {
        if (object instanceof DBSEntityAssociation association) {
            if (!AIUtils.isObjectInScope(this, executionContext, association.getParentObject())) {
                return false;
            }
            DBSEntity target = DBStructUtils.getAssociatedEntity(monitor, association);
            return target != null && AIUtils.isObjectInScope(this, executionContext, target);
        }
        // Columns, indexes and constraints belong to the selected entity even in a table-level custom scope.
        DBSObject owner = object;
        while (owner != null && !(owner instanceof DBSEntity)) {
            owner = owner.getParentObject();
        }
        return AIUtils.isObjectInScope(this, executionContext, owner == null ? object : owner);
    }

    @NotNull
    public AIDatabaseScope getScope() {
        return scope;
    }

    @Nullable
    public List<DBSObject> getCustomEntities() {
        return customEntities;
    }

    @NotNull
    public Set<DBSCatalog> getCustomCatalogs() {
        return customCatalogs;
    }

    @NotNull
    public Set<DBSSchema> getCustomSchemas() {
        return customSchemas;
    }

    @NotNull
    public Set<String> getDataSourceCustomObjectIds() {
        return dataSourceCustomObjectIds;
    }

    public boolean hasDataSourceCustomScope() {
        return dataSourceCustomScope;
    }

    public boolean isObjectAllowed(@NotNull DBSObject object) {
        if (!dataSourceCustomScope) {
            return true;
        }
        String objectId = DBUtils.getObjectFullId(object);
        for (String allowedObjectId : dataSourceCustomObjectIds) {
            if (isSameOrDescendant(objectId, allowedObjectId) || isSameOrDescendant(allowedObjectId, objectId)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSameOrDescendant(@NotNull String objectId, @NotNull String parentId) {
        return objectId.equals(parentId) || objectId.startsWith(parentId + "/");
    }

    @NotNull
    public AISchemaGenerationOptions getSchemaGenerationOptions() {
        return schemaGenerationOptions;
    }

    @NotNull
    public DBCExecutionContext getExecutionContext() {
        return executionContext;
    }

    @NotNull
    public String getReportedDataSourceId() {
        return reportedDataSourceId == null ? getExecutionContext().getDataSource().getContainer().getId() : reportedDataSourceId;
    }

    public static class Builder {
        private final DBSLogicalDataSource dataSource;
        private AIDatabaseScope scope;
        private List<DBSObject> customEntities;
        private final boolean dataSourceCustomScope;
        private final Set<String> dataSourceCustomObjectIds;
        private DBCExecutionContext executionContext;
        @Nullable
        private String reportedDataSourceId;
        private AISchemaGenerationOptions schemaGenerationOptions;

        public Builder(@NotNull DBSLogicalDataSource dataSource) {
            this(dataSource, new AIContextSettingsDataSource(dataSource.getDataSourceContainer()));
        }

        /** Use the source connection's scope snapshot for an isolated connection without persisting its settings. */
        public Builder(@NotNull DBSLogicalDataSource dataSource, @NotNull AIContextSettingsDataSource dataSourceSettings) {
            this.dataSource = dataSource;
            this.dataSourceCustomScope = dataSourceSettings.getScope() == AIDatabaseScope.CUSTOM;
            String[] customObjectIds = dataSourceSettings.getCustomObjectIds();
            this.dataSourceCustomObjectIds = customObjectIds == null
                ? Set.of()
                : new LinkedHashSet<>(List.of(customObjectIds));
            this.schemaGenerationOptions = AISchemaGenerationOptions.builder().build();
        }

        @NotNull
        public Builder setScope(@NotNull AIDatabaseScope scope) {
            this.scope = scope;
            return this;
        }

        @NotNull
        public Builder setCustomEntities(@NotNull List<DBSObject> customEntities) {
            this.customEntities = customEntities;
            return this;
        }

        @NotNull
        public Builder setSchemaGenerationOptions(@NotNull AISchemaGenerationOptions schemaGenerationOptions) {
            this.schemaGenerationOptions = schemaGenerationOptions;
            return this;
        }

        @NotNull
        public Builder setExecutionContext(@NotNull DBCExecutionContext executionContext) {
            this.executionContext = executionContext;
            return this;
        }

        @NotNull
        public Builder setReportedDataSourceId(@NotNull String dataSourceId) {
            this.reportedDataSourceId = dataSourceId;
            return this;
        }

        @NotNull
        public AIDatabaseContext build() throws DBException {
            if (scope == null) {
                throw new DBException("Scope must be specified");
            }
            if (scope == AIDatabaseScope.CUSTOM && (customEntities == null || customEntities.isEmpty())) {
                throw new DBException(
                    "Custom scope is empty. Add database objects or select a non-custom scope in the AI context settings.");
            }
            if (executionContext == null) {
                throw new DBException("Execution context must be specified");
            }
            DBCExecutionContextDefaults<?, ?> contextDefaults = executionContext.getContextDefaults();
            if (dataSource.getCurrentCatalog() == null && contextDefaults != null) {
                DBSCatalog defaultCatalog = contextDefaults.getDefaultCatalog();
                dataSource.setCurrentCatalog(defaultCatalog == null ? null : defaultCatalog.getName());
            }
            if (dataSource.getCurrentSchema() == null && contextDefaults != null) {
                DBSSchema defaultSchema = contextDefaults.getDefaultSchema();
                dataSource.setCurrentSchema(defaultSchema == null ? null : defaultSchema.getName());
            }

            return new AIDatabaseContext(
                dataSource,
                scope,
                customEntities,
                dataSourceCustomScope,
                dataSourceCustomObjectIds,
                executionContext,
                reportedDataSourceId,
                schemaGenerationOptions
            );
        }
    }

    @Nullable
    public DBSObjectContainer getScopeObject() {
        DBCExecutionContextDefaults<?, ?> contextDefaults = executionContext.getContextDefaults();
        if (contextDefaults == null) {
            if (executionContext.getDataSource() instanceof DBSObjectContainer oc) {
                return oc;
            }
            return null;
        }

        DBSObjectContainer scoped = switch (getScope()) {
            case CURRENT_SCHEMA:
                if (contextDefaults.getDefaultSchema() != null) {
                    yield contextDefaults.getDefaultSchema();
                } else {
                    yield contextDefaults.getDefaultCatalog();
                }
            case CURRENT_DATABASE:
                yield contextDefaults.getDefaultCatalog();
            default:
                yield null;
        };

        return scoped != null ? scoped : (DBSObjectContainer) executionContext.getDataSource();
    }
}
