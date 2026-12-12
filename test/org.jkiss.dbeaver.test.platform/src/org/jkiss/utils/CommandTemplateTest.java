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
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

class CommandTemplateTest {
    @Test
    public void testFilePathIsPassedToShellLiterally() throws Exception {
        Assumptions.assumeFalse(RuntimeUtils.isWindows());
        String path = "/tmp/Q4 \"final\" $draft `notes` \\ archive/${other}.txt";
        String command = RuntimeUtils.replaceWithShellParameters(
            "printf '%s' \"${selected_resource_loc}\"", "selected_resource_loc");
        Process process = new ProcessBuilder("/bin/sh", "-c", command, "sh", path).start();

        Assertions.assertEquals(path, new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        Assertions.assertEquals(0, process.waitFor());
    }

    @Test
    public void testEachPlaceholderUsesItsOwnShellArgument() {
        Assertions.assertEquals(
            "open -R \"$1\" array:string:\"$2\" \"$3\"",
            RuntimeUtils.replaceWithShellParameters(
                "open -R \"${selected_resource_loc}\" array:string:\"${selected_resource_uri}\" ${selected_resource_parent_loc}",
                "selected_resource_loc", "selected_resource_uri", "selected_resource_parent_loc"
            )
        );
    }
}
