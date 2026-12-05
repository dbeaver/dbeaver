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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link MySQLDataSource#getProgramNameAttribute(String)}.
 */
public class MySQLConnectionAttributesTest extends DBeaverUnitTest {

    @Test
    public void programNameIsTheApplicationName() {
        Assertions.assertEquals(
            "program_name:DBeaver 26.3.1 - Main <ddltest>",
            MySQLDataSource.getProgramNameAttribute("DBeaver 26.3.1 - Main <ddltest>"));
    }

    @Test
    public void pairSeparatorsAreReplaced() {
        // ',' would start a new attribute and ':' would split the value
        Assertions.assertEquals(
            "program_name:DBeaver - SQLEditor  a b c",
            MySQLDataSource.getProgramNameAttribute("DBeaver - SQLEditor: a,b,c"));
    }
}
