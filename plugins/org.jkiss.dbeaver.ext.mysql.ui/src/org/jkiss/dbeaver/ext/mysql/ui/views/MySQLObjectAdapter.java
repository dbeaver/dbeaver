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
package org.jkiss.dbeaver.ext.mysql.ui.views;

import org.eclipse.core.runtime.IAdapterFactory;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.mysql.model.MySQLCatalog;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLProcedure;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableBase;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.struct.DBSObject;

/**
 * Adapts navigator nodes to MySQL model objects for command enablement expressions.
 */
public class MySQLObjectAdapter implements IAdapterFactory {

    @Override
    @Nullable
    public <T> T getAdapter(@NotNull Object adaptableObject, @NotNull Class<T> adapterType) {
        if (adaptableObject instanceof DBNDatabaseNode node
            && node.getObject() instanceof DBSObject object
            && adapterType.isInstance(object)
            && object.isPersisted()
            && object.getDataSource() instanceof MySQLDataSource dataSource
            && dataSource.supportsUserManagement()
        ) {
            return adapterType.cast(object);
        }
        return null;
    }

    @Override
    public @NotNull Class<?>[] getAdapterList() {
        return new Class<?>[]{MySQLCatalog.class, MySQLTableBase.class, MySQLProcedure.class};
    }
}
