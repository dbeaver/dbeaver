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
package org.jkiss.dbeaver.model.impl.struct;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * Abstract database object type.
 * Used by structure assistants
 */
public class AbstractObjectType implements DBSObjectType {

    @NotNull
    private final String id;
    @NotNull
    private final String typeName;
    @Nullable
    private final String description;
    @Nullable
    private final DBPImage image;
    @NotNull
    private final Class<? extends DBSObject> objectClass;

    public AbstractObjectType(
        @NotNull String typeName,
        @Nullable String description,
        @Nullable DBPImage image,
        @NotNull Class<? extends DBSObject> objectClass
    ) {
        this(typeName, typeName, description, image, objectClass);
    }

    protected AbstractObjectType(
        @NotNull String id,
        @NotNull String typeName,
        @Nullable String description,
        @Nullable DBPImage image,
        @NotNull Class<? extends DBSObject> objectClass
    ) {
        this.id = id;
        this.typeName = typeName;
        this.description = description;
        this.image = image;
        this.objectClass = objectClass;
    }

    /** Stable driver identifier, distinct from the display name for types such as SQL Server's U (Table). */
    @NotNull
    public String name() {
        return id;
    }

    @NotNull
    @Override
    public String getTypeName() {
        return typeName;
    }

    @Nullable
    @Override
    public String getDescription() {
        return description;
    }

    @Nullable
    @Override
    public DBPImage getImage() {
        return image;
    }

    @NotNull
    @Override
    public Class<? extends DBSObject> getTypeClass() {
        return objectClass;
    }

    @NotNull
    @Override
    public String toString() {
        return "Type(" + typeName + ")";
    }

    /** Each driver registers its constants in declaration order during class initialization. */
    protected static final class Registry<T extends AbstractObjectType> {
        private final Map<String, T> types = new LinkedHashMap<>();
        private final IntFunction<T[]> arrayFactory;

        public Registry(@NotNull IntFunction<T[]> arrayFactory) {
            this.arrayFactory = arrayFactory;
        }

        public void register(@NotNull T type) {
            if (types.putIfAbsent(type.name(), type) != null) {
                throw new IllegalArgumentException("Duplicate object type: " + type.name());
            }
        }

        @Nullable
        public T get(@Nullable String id) {
            return types.get(id);
        }

        @NotNull
        public T valueOf(@NotNull String id) {
            T type = types.get(id);
            if (type == null) {
                throw new IllegalArgumentException("Unknown object type: " + id);
            }
            return type;
        }

        @NotNull
        public T[] values() {
            return types.values().toArray(arrayFactory);
        }

        @NotNull
        public List<T> getTypesForClass(@NotNull Class<?> typeClass) {
            List<T> result = new ArrayList<>();
            for (T type : types.values()) {
                if (type.getTypeClass() == typeClass) {
                    result.add(type);
                }
            }
            return result;
        }
    }
}
