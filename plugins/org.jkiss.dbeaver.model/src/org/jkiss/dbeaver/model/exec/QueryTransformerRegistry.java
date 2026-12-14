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
package org.jkiss.dbeaver.model.exec;

import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.Platform;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceProvider;
import org.jkiss.dbeaver.model.connection.DBPDriver;

import java.util.HashMap;
import java.util.Map;

public final class QueryTransformerRegistry {
    private static final Log log = Log.getLog(QueryTransformerRegistry.class);
    private static final String EXTENSION_ID = "org.jkiss.dbeaver.queryTransformer";

    private final Map<Key, IConfigurationElement> registrations = new HashMap<>();

    private QueryTransformerRegistry() {
        for (IConfigurationElement element : Platform.getExtensionRegistry().getConfigurationElementsFor(EXTENSION_ID)) {
            try {
                Key key = readKey(element);
                if (registrations.putIfAbsent(key, element) != null) {
                    log.warn("Duplicate query transformer registration for " + key);
                }
            } catch (IllegalArgumentException e) {
                log.warn("Invalid query transformer registration from " + element.getContributor().getName(), e);
            }
        }
    }

    @NotNull
    private static Key readKey(@NotNull IConfigurationElement element) {
        String type = element.getAttribute("type");
        String className = element.getAttribute("class");
        if (type == null || className == null || className.isBlank()) {
            throw new IllegalArgumentException("Query transformer type and class are required");
        }
        Key key = null;
        DBCQueryTransformType transformType = DBCQueryTransformType.valueOf(type);
        for (Target target : Target.values()) {
            String attribute = element.getAttribute(target.attribute);
            if (attribute != null && !attribute.isBlank()) {
                if (key != null) {
                    throw new IllegalArgumentException("Only one query transformer target may be specified");
                }
                key = new Key(transformType, target, attribute);
            }
        }
        if (key == null) {
            throw new IllegalArgumentException("No query transformer target specified");
        }
        return key;
    }

    private static final class Holder {
        private static final QueryTransformerRegistry INSTANCE = new QueryTransformerRegistry();
    }

    @NotNull
    public static QueryTransformerRegistry getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Checks for a registration without opening a connection or creating a transformer.
     * The transformer can still decline an individual query at execution time.
     */
    public boolean supports(@NotNull DBPDriver driver, @NotNull DBCQueryTransformType type) {
        if (findByDriver(driver.getFullId(), type) != null) {
            return true;
        }
        DBPDataSourceProvider<?> provider = driver.getDataSourceProvider();
        return findByClass(type, Target.DATA_SOURCE, provider.getDataSourceClass()) != null ||
            findByClass(type, Target.META_MODEL, provider.getQueryTransformerMetaModelClass(driver)) != null;
    }

    @Nullable
    public DBCQueryTransformer create(@NotNull DBPDataSource dataSource, @NotNull DBCQueryTransformType type) {
        String driverId = dataSource.getQueryTransformerDriverId();
        IConfigurationElement element = findByDriver(driverId, type);
        if (element == null) {
            element = findByClass(type, Target.DATA_SOURCE, dataSource.getClass());
        }
        if (element == null) {
            element = findByClass(type, Target.META_MODEL, dataSource.getQueryTransformerMetaModelClass());
        }
        if (element != null) {
            try {
                return (DBCQueryTransformer) element.createExecutableExtension("class");
            } catch (CoreException | ClassCastException e) {
                log.warn("Can't create query transformer for " + driverId + " (" + type + ")", e);
            }
        }
        return null;
    }

    @Nullable
    private IConfigurationElement findByDriver(@NotNull String driverId, @NotNull DBCQueryTransformType type) {
        return registrations.get(new Key(type, Target.DRIVER, driverId));
    }

    @Nullable
    private IConfigurationElement findByClass(
        @NotNull DBCQueryTransformType type,
        @NotNull Target target,
        @Nullable Class<?> scope
    ) {
        for (Class<?> current = scope; current != null; current = current.getSuperclass()) {
            IConfigurationElement element = registrations.get(new Key(type, target, current.getName()));
            if (element != null) {
                return element;
            }
        }
        return null;
    }

    private enum Target {
        DRIVER("driver"),
        DATA_SOURCE("dataSource"),
        META_MODEL("metaModel");

        private final String attribute;

        Target(@NotNull String attribute) {
            this.attribute = attribute;
        }
    }

    private record Key(@NotNull DBCQueryTransformType type, @NotNull Target target, @NotNull String identifier) {
    }
}
