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
package org.jkiss.dbeaver.model.datadam.sync.project;

import com.dbeaver.datadam.share.api.model.DDSharedProjectRevision;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.datadam.sync.DDSyncChange;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

public final class DDProjectSyncUtils {

    private static final Log log = Log.getLog(DDProjectSyncUtils.class);

    private DDProjectSyncUtils() {
    }

    /** Detects a stale project handle; this check does not lock workspace resource changes. */
    public static void validateProject(@NotNull DBPProject project) throws DBException {
        if (project.getWorkspace().getProject(project.getName()) != project) {
            throw new DBException("Project was renamed or removed during synchronization: " + project.getName());
        }
    }

    /** Finds a free local name, allowing the project being renamed to keep its own name. */
    @NotNull
    public static String uniqueProjectName(
        @NotNull DBPWorkspace workspace, @Nullable String remoteName, @Nullable DBPProject currentProject
    ) throws DBException {
        String base = CommonUtils.isEmpty(remoteName) ? "DataDam Project" : remoteName;
        try {
            if (base.isBlank()) {
                throw new DBException("Project name cannot consist only of whitespace");
            }
            GeneralUtils.validateResourceNameUnconditionally(base);
        } catch (DBException e) {
            throw new DBException("DataDam project name '" + base + "' cannot be used as a local project name: "
                + e.getMessage(), e);
        }
        String name = base;
        for (int suffix = 1; workspace.getProject(name) != null; suffix++) {
            if (currentProject != null && name.equals(currentProject.getName())) {
                break;
            }
            name = base + " (" + suffix + ")";
        }
        return name;
    }

    @NotNull
    public static DDSyncChange classify(
        @NotNull DDSharedProjectRevision lastSyncedRevision,
        @NotNull DDSharedProjectRevision serverRevision,
        @NotNull String localFingerprint
    ) {
        String lastKnownRevisionFingerprint = lastSyncedRevision.configurationFingerprint();
        String serverFingerprint = serverRevision.configurationFingerprint();
        DDSyncChange change = classify(localFingerprint, lastKnownRevisionFingerprint, serverFingerprint);
        log.debug("Classified project sync change as " + change + ": lastKnownRevision=" + lastKnownRevisionFingerprint +
            ", local=" + localFingerprint + ", server=" + serverFingerprint);
        return change;
    }

    @NotNull
    public static DDSyncChange classify(
        @NotNull String localFingerprint,
        @NotNull String lastKnownRevisionFingerprint,
        @NotNull String serverFingerprint
    ) {
        boolean localChanged = !lastKnownRevisionFingerprint.equals(localFingerprint);
        boolean serverChanged = !lastKnownRevisionFingerprint.equals(serverFingerprint);
        DDSyncChange change;
        if (localFingerprint.equals(serverFingerprint)) {
            // Case when local and server have the same file state for some reason; then we must pull and update last sync.
            change = serverChanged ? DDSyncChange.SERVER : DDSyncChange.UNCHANGED;
        } else if (localChanged && serverChanged) {
            change = DDSyncChange.CONFLICT;
        } else if (localChanged) {
            change = DDSyncChange.LOCAL;
        } else {
            change = DDSyncChange.SERVER;
        }
        return change;
    }
}
