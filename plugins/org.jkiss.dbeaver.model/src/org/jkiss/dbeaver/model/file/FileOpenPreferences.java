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
package org.jkiss.dbeaver.model.file;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * A missing or unavailable saved action means that the user must choose an action.
 */
public class FileOpenPreferences {
    private static final String ACTION_PREFIX = "file.open.action.";
    private static final String ASK_ACTION = "ASK";

    private final DBPPreferenceStore store;
    private final String preferenceKey;
    @Nullable
    private final String legacyPreferenceKey;

    public FileOpenPreferences(@NotNull DBPPreferenceStore store, @NotNull String handlerId) {
        this(store, handlerId, null);
    }

    public FileOpenPreferences(@NotNull DBPPreferenceStore store, @NotNull FileTypeHandlerDescriptor handler) {
        this(store, handler.getId(), handler.getLegacyHandlerId());
    }

    public FileOpenPreferences(
        @NotNull DBPPreferenceStore store,
        @NotNull String handlerId,
        @Nullable String legacyHandlerId
    ) {
        this.store = store;
        this.preferenceKey = ACTION_PREFIX + handlerId;
        this.legacyPreferenceKey = legacyHandlerId == null || legacyHandlerId.isEmpty() ? null : ACTION_PREFIX + legacyHandlerId;
    }

    @Nullable
    public FileTypeAction getSavedAction(@NotNull Collection<FileTypeAction> availableActions) {
        String savedAction = store.getString(preferenceKey);
        if (!store.contains(preferenceKey) && legacyPreferenceKey != null) {
            savedAction = store.getString(legacyPreferenceKey);
        }
        for (FileTypeAction action : availableActions) {
            if (action.name().equals(savedAction)) {
                return action;
            }
        }
        return null;
    }

    public void setSavedAction(@Nullable FileTypeAction action) {
        if (action == null) {
            if (legacyPreferenceKey == null) {
                store.setToDefault(preferenceKey);
            } else {
                // An explicit prompt must not fall back to the old handler's remembered action.
                store.setValue(preferenceKey, ASK_ACTION);
            }
        } else {
            store.setValue(preferenceKey, action.name());
        }
    }

    @NotNull
    public static List<FileTypeAction> getAvailableActions(@NotNull Set<FileTypeAction> actions) {
        return actions.stream()
            .sorted()
            .toList();
    }
}
