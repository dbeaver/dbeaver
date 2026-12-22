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
package org.jkiss.dbeaver.data.office.ui.handlers;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.ActionUtils;

import java.util.Map;

@Deprecated
public class OpenSpreadsheetHandler extends AbstractHandler {
    private static final String CMD_OPEN_WITH = "org.jkiss.dbeaver.core.resultset.openWith";
    private static final String PARAM_PROCESSOR_ID = "processorId";
    private static final String XLSX_PROCESSOR_ID = "stream_consumer:stream.xlsx";

    @Nullable
    @Override
    public Object execute(@NotNull ExecutionEvent event) {
        // Delegate to the data editor without a circular dependency on its result-set classes.
        ActionUtils.runCommand(
            CMD_OPEN_WITH,
            null,
            Map.of(PARAM_PROCESSOR_ID, XLSX_PROCESSOR_ID),
            HandlerUtil.getActiveWorkbenchWindow(event));
        return null;
    }
}
