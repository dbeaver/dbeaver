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
package org.jkiss.dbeaver.model.task;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;

import java.util.Map;

/**
 * Optional capability of a task handler for tracking resource moves within the task's project.
 * Implementations must not resolve database objects or execute tasks.
 */
public interface DBTTaskResourceUpdater {

    /**
     * Updates only resource references understood by this task type, preserving unrelated state.
     * Moving a folder must also update references to its descendants.
     *
     * @param state mutable persisted task properties
     * @param oldPath original project-relative resource path, using forward slashes
     * @param newPath destination project-relative resource path, using forward slashes
     * @return whether the state changed
     */
    boolean updateResourceReferences(
        @NotNull Map<String, Object> state,
        @NotNull String oldPath,
        @NotNull String newPath
    ) throws DBException;
}
