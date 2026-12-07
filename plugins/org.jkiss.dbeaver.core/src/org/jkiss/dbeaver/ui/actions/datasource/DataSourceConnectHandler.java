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
package org.jkiss.dbeaver.ui.actions.datasource;

import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.registry.DataSourceDescriptor;
import org.jkiss.dbeaver.ui.actions.AbstractDataSourceHandler;
import org.jkiss.dbeaver.ui.editors.ILazyEditor;

public class DataSourceConnectHandler extends AbstractDataSourceHandler
{

    @Nullable
    @Override
    public Object execute(@NotNull ExecutionEvent event) throws ExecutionException
    {
        if (HandlerUtil.getActivePart(event) instanceof ILazyEditor lazyEditor && lazyEditor.loadEditorInput()) {
            return null;
        }
        final DataSourceDescriptor dataSourceContainer = (DataSourceDescriptor) getActiveDataSourceContainer(event, false);
        if (dataSourceContainer != null) {
            DataSourceHandler.connectToDataSource(null, dataSourceContainer, null);
        }
        return null;
    }

}
