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
package org.jkiss.dbeaver.ui.browser;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record BrowserProfile(
    @NotNull String id,
    @NotNull String name,
    @NotNull String executable,
    @NotNull String arguments
) {
    public BrowserProfile {
        Objects.requireNonNull(arguments);
        if (id.isBlank() || name.isBlank() || executable.isBlank()) {
            throw new IllegalArgumentException("A browser profile needs an ID, a name and an executable");
        }
    }

    /**
     * Splits arguments on unquoted whitespace. Single and double quotes can group part of an argument.
     * Backslashes are literal; arguments are not shell expressions.
     */
    @NotNull
    public static List<String> parseArguments(@NotNull String arguments) {
        return List.copyOf(RuntimeUtils.splitCommandLine(arguments, false, true));
    }

    @NotNull
    public List<String> command(@NotNull String url) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.addAll(parseArguments(arguments));
        command.add(url);
        return List.copyOf(command);
    }
}
