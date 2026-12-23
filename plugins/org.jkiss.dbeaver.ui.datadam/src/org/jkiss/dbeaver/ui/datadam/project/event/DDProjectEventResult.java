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
package org.jkiss.dbeaver.ui.datadam.project.event;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

/** Execution outcome; a domain-level conflict is a successful operation's value, not a queue failure. */
public record DDProjectEventResult<R>(
    @NotNull DDProjectEvent<R> event,
    @NotNull Status status,
    @Nullable R value,
    @Nullable Throwable error
) {
    public enum Status { SUCCESS, FAILED, CANCELED }
}
