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
package org.jkiss.dbeaver.ext.postgresql.model.sql.generator;

import org.jkiss.dbeaver.ext.postgresql.model.sql.generator.SQLGeneratorUpdateFrom;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityAttribute;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;

public class SQLGeneratorUpdateFromTest extends DBeaverUnitTest {

    @Test
    public void tableWithoutUniqueKeyUsesSeparateWhereClause() throws Exception {
        //given
        SQLGeneratorUpdateFrom generator = new SQLGeneratorUpdateFrom() {
            @Override
            protected Collection<? extends DBSEntityAttribute> getKeyAttributes(
                DBRProgressMonitor progressMonitor,
                DBSEntity object
            ) {
                return List.of();
            }

            @Override
            protected Collection<? extends DBSEntityAttribute> getAllAttributes(
                DBRProgressMonitor progressMonitor,
                DBSEntity object
            ) {
                return List.of();
            }

            @Override
            protected String getEntityName(DBSEntity entity) {
                return "public.qa_without_pk"; //$NON-NLS-1$
            }
        };

        //when
        StringBuilder sql = new StringBuilder();
        generator.generateSQL(monitor, sql, null);
        String text = sql.toString();

        //then
        Assertions.assertFalse(text.contains("srcON"), text); //$NON-NLS-1$
        Assertions.assertFalse(text.contains("ON ("), text); //$NON-NLS-1$
        Assertions.assertTrue(text.contains("\nWHERE ("), text); //$NON-NLS-1$
        Assertions.assertTrue(text.contains("insert attributes equality here"), text); //$NON-NLS-1$
    }
}
