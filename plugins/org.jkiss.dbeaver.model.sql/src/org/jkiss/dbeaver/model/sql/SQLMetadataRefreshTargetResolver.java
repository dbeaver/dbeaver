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
package org.jkiss.dbeaver.model.sql;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPRefreshableObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;

import java.util.List;
import java.util.function.Consumer;

/** Resolves the narrowest metadata container affected by a SQL object operation. */
public final class SQLMetadataRefreshTargetResolver {
    private static final Log log = Log.getLog(SQLMetadataRefreshTargetResolver.class);

    private SQLMetadataRefreshTargetResolver() {
    }

    /** Includes connection-local objects alongside the catalog or schema affected by each completed operation. */
    public static void collectTargets(
        @NotNull DBCSession session,
        @NotNull List<SQLObjectOperation> operations,
        @NotNull List<? extends DBPRefreshableObject> sessionObjects,
        @NotNull Consumer<RefreshTarget> collector
    ) {
        for (var object : sessionObjects) {
            collector.accept(new RefreshTarget.SessionObject(object));
        }
        for (var operation : operations) {
            collector.accept(createTarget(session.getProgressMonitor(), session.getExecutionContext(), operation));
        }
    }

    @NotNull
    public static RefreshTarget createTarget(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull SQLObjectOperation operation
    ) {
        return createTarget(monitor, executionContext, operation, DBUtils::refreshContextDefaultsAndReflect);
    }

    @NotNull
    public static RefreshTarget createTarget(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull SQLObjectOperation operation,
        @NotNull ContextDefaultsRefresher defaultsRefresher
    ) {
        try {
            return doCreateTarget(monitor, executionContext, operation, defaultsRefresher);
        } catch (DBException e) {
            log.debug("Error resolving metadata refresh target", e);
            return new RefreshTarget.DataSource();
        }
    }

    @NotNull
    private static RefreshTarget doCreateTarget(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull SQLObjectOperation operation,
        @NotNull ContextDefaultsRefresher defaultsRefresher
    ) throws DBException {
        SQLDialect dialect = executionContext.getDataSource().getSQLDialect();
        List<String> nameParts = operation.qualifiedNameParts().stream()
            .map(name -> SQLUtils.identifierToCanonicalForm(dialect, name, true, false))
            .toList();
        DBCExecutionContextDefaults<?, ?> defaults = executionContext.getContextDefaults();
        DBSCatalog defaultCatalog = defaults == null ? null : defaults.getDefaultCatalog();
        DBSSchema defaultSchema = defaults == null ? null : defaults.getDefaultSchema();

        if (operation.objectKind() == SQLObjectOperation.ObjectKind.DATABASE ||
            operation.objectKind() == SQLObjectOperation.ObjectKind.CATALOG) {
            if (operation.operation() != SQLObjectOperation.Operation.ALTER) {
                return new RefreshTarget.DataSource();
            }
            return nameParts.isEmpty()
                ? new RefreshTarget.DataSource()
                : new RefreshTarget.Catalog(nameParts.getLast());
        }
        if (operation.objectKind() == SQLObjectOperation.ObjectKind.SCHEMA) {
            if (nameParts.size() < 2 && defaults != null && defaults.supportsCatalogChange()) {
                defaultsRefresher.refresh(monitor, defaults, executionContext);
                defaultCatalog = defaults.getDefaultCatalog();
            }
            String catalogName = nameParts.size() > 1 ? nameParts.get(nameParts.size() - 2) :
                defaultCatalog == null ? null : defaultCatalog.getName();
            if (operation.operation() != SQLObjectOperation.Operation.ALTER) {
                return catalogName == null
                    ? new RefreshTarget.DataSource()
                    : new RefreshTarget.Catalog(catalogName);
            }
            return nameParts.isEmpty()
                ? new RefreshTarget.DataSource()
                : new RefreshTarget.Schema(catalogName, nameParts.getLast());
        }
        if (operation.objectKind() == SQLObjectOperation.ObjectKind.OTHER) {
            return new RefreshTarget.DataSource();
        }

        String catalogName = null;
        String schemaName = null;
        if (nameParts.size() >= 3) {
            catalogName = nameParts.get(nameParts.size() - 3);
            schemaName = nameParts.get(nameParts.size() - 2);
        } else if (nameParts.size() == 2) {
            if (defaults != null && !defaults.supportsSchemaChange() && defaults.supportsCatalogChange()) {
                catalogName = nameParts.getFirst();
            } else {
                schemaName = nameParts.getFirst();
            }
        }
        if (defaults != null &&
            ((catalogName == null && defaults.supportsCatalogChange()) ||
                (schemaName == null && defaults.supportsSchemaChange()))) {
            defaultsRefresher.refresh(monitor, defaults, executionContext);
            defaultCatalog = defaults.getDefaultCatalog();
            defaultSchema = defaults.getDefaultSchema();
        }
        catalogName = catalogName != null ? catalogName : defaultCatalog == null ? null : defaultCatalog.getName();
        schemaName = schemaName != null ? schemaName : defaultSchema == null ? null : defaultSchema.getName();
        if (schemaName != null) {
            return new RefreshTarget.Schema(catalogName, schemaName);
        }
        if (catalogName != null) {
            return new RefreshTarget.Catalog(catalogName);
        }
        return new RefreshTarget.DataSource();
    }

    /**
     * Identifies the narrowest metadata container affected by an SQL object operation.
     * The permitted states have the following interpretations:
     * <ul>
     *     <li>{@link DataSource} refreshes the entire data source and carries no object names;</li>
     *     <li>{@link Catalog} refreshes one catalog identified by its required name;</li>
     *     <li>{@link Schema} refreshes one schema identified by its required name and optional catalog name.</li>
     * </ul>
     */
    public sealed interface RefreshTarget {
        /** Refreshes an object visible only in the originating database session. */
        record SessionObject(@NotNull DBPRefreshableObject object) implements RefreshTarget {
        }

        /** Refreshes the entire data source when no narrower container can be identified. */
        record DataSource() implements RefreshTarget {
        }

        /** Refreshes the catalog identified by the required {@code catalogName}. */
        record Catalog(@NotNull String catalogName) implements RefreshTarget {
        }

        /**
         * Refreshes the schema identified by the required {@code schemaName}. The {@code catalogName} is absent when
         * the data source has no catalog level or the containing catalog cannot be determined.
         */
        record Schema(@Nullable String catalogName, @NotNull String schemaName) implements RefreshTarget {
        }
    }

    @FunctionalInterface
    public interface ContextDefaultsRefresher {
        void refresh(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBCExecutionContextDefaults<?, ?> defaults,
            @NotNull DBCExecutionContext executionContext
        ) throws DBException;
    }
}
