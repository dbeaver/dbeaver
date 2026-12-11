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
package org.jkiss.utils;

import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

class CommandTemplateTest {
    @Test
    public void testCommandTemplateKeepsFilePathInOneArgument() {
        String path = "/tmp/Q4 \"final\" $draft `notes` \\ archive/${other}.txt";

        Assertions.assertEquals(
            List.of("open", "-R", path),
            RuntimeUtils.splitCommandTemplate(
                "open -R \"${selected_resource_loc}\"",
                Map.of("selected_resource_loc", path, "other", "unexpected")
            )
        );
    }

    @Test
    public void testCommandTemplateKeepsQuotedExecutableAndArgumentPrefix() {
        String uri = "file:/tmp/Q4%20$draft%2Cfinal.txt";

        Assertions.assertEquals(
            List.of("/opt/File Manager/bin/open", "array:string:" + uri, "string:"),
            RuntimeUtils.splitCommandTemplate(
                "\"/opt/File Manager/bin/open\" array:string:\"${selected_resource_uri}\" string:\"\"",
                Map.of("selected_resource_uri", uri)
            )
        );
    }

    @Test
    public void testCommandTemplateDoesNotExpandExecutable() {
        Assertions.assertEquals(
            List.of("${path}", "/tmp/Quarter Four.txt"),
            RuntimeUtils.splitCommandTemplate("${path} ${path}", Map.of("path", "/tmp/Quarter Four.txt"))
        );
    }
}
