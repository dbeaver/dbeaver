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
package org.jkiss.dbeaver.tools.transfer.database;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPNamedObject2;
import org.jkiss.dbeaver.model.edit.DBEObjectMaker;
import org.jkiss.dbeaver.model.edit.DBETransientObjectContext;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSDataManipulator;
import org.jkiss.dbeaver.model.struct.DBSDocumentContainer;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;

public class DatabaseTransferDynamicTargetTest extends DBeaverUnitTest {
    private interface Target extends DBSEntity, DBSDataManipulator, DBPNamedObject2 {
    }

    private interface DocumentTarget extends Target, DBSDocumentContainer {
    }

    @Mock
    private DBEObjectMaker<DBSEntity, ?> maker;
    @Mock
    private DBETransientObjectContext context;
    @Mock
    private DBSObjectContainer schema;
    private final VoidProgressMonitor progress = new VoidProgressMonitor();
    private final DatabaseMappingContainer mapping = new DatabaseMappingContainer(Mockito.mock(DatabaseConsumerSettings.class), null);

    @BeforeEach
    public void setUp() {
        Mockito.when(schema.getDataSource()).thenReturn(Mockito.mock(DBPDataSource.class));
        mapping.setMappingType(DatabaseMappingType.create);
        mapping.setTargetName("fruit");
    }

    private void mockCreation(@NotNull Target target) throws DBException {
        Mockito.when(maker.createNewObject(
            Mockito.eq(progress), Mockito.eq(context), Mockito.eq(schema), Mockito.isNull(), Mockito.anyMap()
        )).thenReturn(target);
    }

    @Test
    public void usesDeferredTargetWithoutSavingOrLookingItUp() throws DBException {
        Target target = Mockito.mock(Target.class);
        Mockito.when(maker.getMakerOptions(schema.getDataSource())).thenReturn(DBEObjectMaker.FEATURE_CREATE_ON_INSERT);
        mockCreation(target);

        DBSDataManipulator result = DatabaseTransferUtils.createTargetDynamicTable(progress, context, schema, mapping, false, maker);

        Assertions.assertSame(target, result);
        Mockito.verify(target).setName("fruit");
        Mockito.verify(context, Mockito.never()).saveChanges(Mockito.any(), Mockito.anyMap());
        Mockito.verify(schema, Mockito.never()).getChild(Mockito.any(), Mockito.anyString());
        DatabaseTransferUtils.setMappingTarget(mapping, result);
        Assertions.assertSame(target, mapping.getTarget());
        Assertions.assertEquals(DatabaseMappingType.existing, mapping.getMappingType());
    }

    @Test
    public void keepsDirectDocumentTargetAfterSaving() throws DBException {
        Target target = Mockito.mock(DocumentTarget.class);
        mockCreation(target);

        Assertions.assertSame(target, DatabaseTransferUtils.createTargetDynamicTable(progress, context, schema, mapping, false, maker));
        Mockito.verify(context).saveChanges(Mockito.eq(progress), Mockito.anyMap());
    }

    @Test
    public void normalTargetStillRequiresMetadataRefresh() throws DBException {
        mockCreation(Mockito.mock(Target.class));

        Assertions.assertNull(DatabaseTransferUtils.createTargetDynamicTable(progress, context, schema, mapping, false, maker));
        Mockito.verify(context).saveChanges(Mockito.eq(progress), Mockito.anyMap());
    }

    @Test
    public void doesNotDeleteExistingDeferredTargetOnRecreate() throws DBException {
        mapping.setTarget(Mockito.mock(Target.class));
        mapping.setMappingType(DatabaseMappingType.recreate);
        Mockito.when(maker.getMakerOptions(schema.getDataSource())).thenReturn(DBEObjectMaker.FEATURE_CREATE_ON_INSERT);

        Assertions.assertThrows(DBException.class,
            () -> DatabaseTransferUtils.createTargetDynamicTable(progress, context, schema, mapping, true, maker));
        Mockito.verify(maker, Mockito.never()).deleteObject(Mockito.any(), Mockito.any(), Mockito.anyMap());
    }
}
