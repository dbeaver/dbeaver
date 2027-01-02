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
package org.jkiss.dbeaver.registry.driver;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.connection.DBPNativeClientLocation;

import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Snapshot of configured and detected client homes before editing.
 */
public final class NativeClientHomes {
    private final List<DBPNativeClientLocation> locations;
    private final Set<DBPNativeClientLocation> localLocations = new LinkedHashSet<>();

    public NativeClientHomes(
        @NotNull Collection<DBPNativeClientLocation> driverLocations,
        @NotNull Collection<DBPNativeClientLocation> detectedLocations
    ) {
        // Local locations compare by path. Keep the configured instance and its name on a match.
        Set<DBPNativeClientLocation> homes = new LinkedHashSet<>(driverLocations);
        for (DBPNativeClientLocation home : homes) {
            if (!(home instanceof RemoteNativeClientLocation)) {
                localLocations.add(home);
            }
        }
        homes.addAll(detectedLocations);
        locations = List.copyOf(homes);
    }

    @NotNull
    public List<DBPNativeClientLocation> getLocations() {
        return locations;
    }

    public boolean isProvided(@NotNull DBPNativeClientLocation location) {
        return !localLocations.contains(location);
    }

    public boolean hasChanges(@NotNull Collection<DBPNativeClientLocation> editedLocations) {
        if (localLocations.size() != editedLocations.size()) {
            return true;
        }
        Iterator<DBPNativeClientLocation> originals = localLocations.iterator();
        for (DBPNativeClientLocation edited : editedLocations) {
            DBPNativeClientLocation original = originals.next();
            if (!original.getName().equals(edited.getName())
                || !original.getPath().equals(edited.getPath())
                || !original.getDisplayName().equals(edited.getDisplayName())) {
                return true;
            }
        }
        return false;
    }
}
