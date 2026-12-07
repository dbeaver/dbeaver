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
package org.jkiss.dbeaver.ext.sqlite.model;

import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.ForeignKeysCache;
import org.jkiss.dbeaver.ext.generic.model.GenericStructContainer;
import org.jkiss.dbeaver.ext.generic.model.GenericUniqueKey;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSForeignKeyDeferability;
import org.jkiss.dbeaver.model.struct.rdb.DBSForeignKeyModifyRule;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

public class SQLiteTableTest extends DBeaverUnitTest {

    @Test
    public void incomingReferencesSkipImplicitIndexes() throws DBException {
        SQLiteDataSource dataSource = Mockito.mock(SQLiteDataSource.class);
        DBPDataSourceInfo info = Mockito.mock(DBPDataSourceInfo.class);
        GenericStructContainer container = Mockito.mock(GenericStructContainer.class);
        ForeignKeysCache foreignKeysCache = Mockito.mock(ForeignKeysCache.class);
        Mockito.when(dataSource.getInfo()).thenReturn(info);
        Mockito.when(info.supportsReferentialIntegrity()).thenReturn(true);
        Mockito.when(dataSource.getMetaModel()).thenReturn(new SQLiteMetaModel());
        Mockito.when(container.getDataSource()).thenReturn(dataSource);
        Mockito.when(container.getForeignKeysCache()).thenReturn(foreignKeysCache);

        SQLiteTable parent = new SQLiteTable(container, "parent", "TABLE", null);
        parent.setPersisted(true);
        SQLiteTable child = new SQLiteTable(container, "child", "TABLE", null);
        SQLiteTable autoIndex = new SQLiteTable(container, "sqlite_autoindex_parent_1", "SYSTEM TABLE", null);
        GenericUniqueKey primaryKey = new GenericUniqueKey(parent, "pk_parent", null, DBSEntityConstraintType.PRIMARY_KEY, true);
        SQLiteTableForeignKey foreignKey = new SQLiteTableForeignKey(
            child, "fk_parent", null, primaryKey, DBSForeignKeyModifyRule.NO_ACTION, DBSForeignKeyModifyRule.NO_ACTION,
            DBSForeignKeyDeferability.NOT_DEFERRABLE, true);

        Mockito.doReturn(List.of(autoIndex, parent, child)).when(dataSource).getTables(monitor);
        Mockito.when(foreignKeysCache.getObjects(monitor, container, autoIndex))
            .thenThrow(new AssertionError("Foreign keys must not be loaded for an implicit index"));
        Mockito.when(foreignKeysCache.getObjects(monitor, container, child)).thenReturn(List.of(foreignKey));

        Assertions.assertEquals(List.of(foreignKey), parent.getReferences(monitor));
    }
}
