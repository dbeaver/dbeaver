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
package org.jkiss.dbeaver.model.websocket.event.permissions;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.security.SMSubjectType;
import org.jkiss.dbeaver.model.websocket.WSConstants;
import org.jkiss.dbeaver.model.websocket.event.WSAbstractEvent;

public class WSSubjectPermissionEvent extends WSAbstractEvent {

    public enum ChangeReason {
        GLOBAL_DEFAULTS,
        TEAM_GLOBAL_PERMISSIONS
    }

    private final SMSubjectType subjectType;
    private final String subjectId;
    // Missing for older servers and for permission changes outside global/team settings.
    @Nullable
    private final ChangeReason changeReason;

    protected WSSubjectPermissionEvent(
        @NotNull SMSubjectType subjectType,
        @NotNull String subjectId,
        @Nullable String sessionId,
        @Nullable String userId
    ) {
        this(subjectType, subjectId, sessionId, userId, null);
    }

    protected WSSubjectPermissionEvent(
        @NotNull SMSubjectType subjectType,
        @NotNull String subjectId,
        @Nullable String sessionId,
        @Nullable String userId,
        @Nullable ChangeReason changeReason
    ) {
        super("cb_subject_permissions_updated", WSConstants.TOPIC_SUBJECT_PERMISSIONS, sessionId, userId);
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.changeReason = changeReason;
    }

    @NotNull
    public static WSSubjectPermissionEvent update(
        @Nullable String sessionId,
        @Nullable String userId,
        @NotNull SMSubjectType subjectType,
        @NotNull String subjectId
    ) {
        return update(sessionId, userId, subjectType, subjectId, null);
    }

    @NotNull
    public static WSSubjectPermissionEvent update(
        @Nullable String sessionId,
        @Nullable String userId,
        @NotNull SMSubjectType subjectType,
        @NotNull String subjectId,
        @Nullable ChangeReason changeReason
    ) {
        return new WSSubjectPermissionEvent(
            subjectType,
            subjectId,
            sessionId,
            userId,
            changeReason
        );
    }

    @NotNull
    public String getSubjectId() {
        return subjectId;
    }

    @NotNull
    public SMSubjectType getSubjectType() {
        return subjectType;
    }

    @Nullable
    public ChangeReason getChangeReason() {
        return changeReason;
    }
}
