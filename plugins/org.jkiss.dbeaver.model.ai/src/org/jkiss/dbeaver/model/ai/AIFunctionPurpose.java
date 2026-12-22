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

package org.jkiss.dbeaver.model.ai;

import org.jkiss.code.NotNull;

/**
 * AI function purpose
 */
public enum AIFunctionPurpose {
    TOOL,
    MCP,
    /** Functions available only through DataDam MCP. */
    DAM,
    ALL;

    public boolean isAvailableFor(@NotNull AIFunctionPurpose requested) {
        if (isDataDamOnly()) {
            return requested == DAM;
        }
        return this == requested || this == ALL || requested == ALL || this == MCP && requested == DAM;
    }

    public boolean isDataDamOnly() {
        return this == DAM;
    }

    public boolean includesExternalTools() {
        return this != MCP;
    }
}
