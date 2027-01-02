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
package org.jkiss.dbeaver.model.struct.rdb;

import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPQualifiedObject;
import org.jkiss.dbeaver.model.connection.DBPDriverConstants;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.utils.CommonUtils;

/**
 * Database view.
 */
public interface DBSView extends DBSEntity, DBPQualifiedObject {

    /**
     * Whether to allow this view as an INSERT target when suggesting import destinations.
     * Allow INSERT when support is unknown. Use only cached metadata because the check can run on the UI thread.
     */
    default boolean isInsertSupported() {
        DBPDataSource dataSource = getDataSource();
        return dataSource == null || !CommonUtils.toBoolean(
            dataSource.getContainer().getDriver().getDriverParameter(DBPDriverConstants.PARAM_READ_ONLY_VIEWS)
        );
    }
}
