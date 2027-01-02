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
package org.jkiss.dbeaver.ext.oracle.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

/**
 * Unit in which the length of a character column is declared.
 */
public enum OracleLengthUnit {
    BYTE("B"),
    CHAR("C");

    private final String charUsedCode;

    OracleLengthUnit(@NotNull String charUsedCode) {
        this.charUsedCode = charUsedCode;
    }

    /**
     * @param code value of the CHAR_USED dictionary column
     */
    @Nullable
    public static OracleLengthUnit fromCharUsed(@Nullable String code) {
        for (OracleLengthUnit unit : values()) {
            if (unit.charUsedCode.equals(code)) {
                return unit;
            }
        }
        return null;
    }
}
